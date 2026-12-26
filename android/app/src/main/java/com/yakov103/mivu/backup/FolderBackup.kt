@file:UseSerializers(SwiftUUID::class)

package com.yakov103.mivu.backup

import com.yakov103.mivu.diary.DiaryArchive
import com.yakov103.mivu.diary.DiaryError
import com.yakov103.mivu.diary.DiaryRepository
import com.yakov103.mivu.diary.DiarySnapshot
import com.yakov103.mivu.diary.PhotoSpool
import com.yakov103.mivu.diary.SwiftJson
import com.yakov103.mivu.diary.SwiftUUID
import com.yakov103.mivu.diary.isVerifiedSuccessor
import com.yakov103.mivu.diary.withoutHealthWorkouts
import java.io.File
import java.io.FileOutputStream
import java.io.InputStream
import java.util.UUID
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.UseSerializers

/** One folder the person picked. Every call may block on another app's document provider. */
interface BackupFolder {
    /** The file's contents, or null when the folder has no such file. */
    fun read(name: String): InputStream?
    /** Replaces [name] with [file] by way of [fresh]: once there is a copy, a complete one is there at every moment. */
    fun replace(name: String, fresh: String, file: File)
    fun delete(name: String)
}

/** What Backup & export shows. [savedAt] is the last write that succeeded, and only while the chosen folder still opens. */
data class FolderBackupStatus(val configured: Boolean = false, val savedAt: Long? = null, val problem: Problem? = null, val saving: Boolean = false) {
    enum class Problem { Pending, Conflict }
}

/**
 * iOS `FolderBackup`: keeps each diary's archive in the folder the person chose. A copy that this diary does not descend
 * from is never replaced or deleted, so an old diary cannot overwrite newer data or bring back deletions. One lock runs
 * every operation, and each save reads the diary as it is then, so no older copy can be queued (iOS needs generations and
 * fences for that because its actor is re-entrant).
 *
 * [directory] is excluded from device transfer: a folder permission belongs to one phone. [resolve] opens a folder by its
 * stored address, or returns null when it is gone or no longer allowed.
 */
class FolderBackup(
    private val directory: File,
    private val cache: File,
    private val repository: DiaryRepository,
    private val now: () -> Long = System::currentTimeMillis,
    private val resolve: (String) -> BackupFolder?,
) {
    @Serializable
    private data class Configuration(
        val folder: String? = null,
        /** Earlier folders whose copy is deleted once the current folder is saved. */
        val previous: List<String> = emptyList(),
        val savedAt: Long? = null,
        /** The lineage head of our last write to each folder. */
        val heads: Map<String, UUID> = emptyMap(),
        val problem: FolderBackupStatus.Problem? = null,
    )

    private val lock = Mutex()
    private val version = MutableStateFlow(0)
    private val saving = MutableStateFlow<UUID?>(null)

    /** While a write runs its outcome is unknown, so [FolderBackupStatus.problem] waits for it. */
    fun status(profileID: UUID): Flow<FolderBackupStatus> = combine(version, saving) { _, writing ->
        val configuration = load(profileID)
        FolderBackupStatus(configuration.folder != null, configuration.savedAt?.takeIf { configuration.folder?.let(resolve) != null },
            configuration.problem.takeIf { writing != profileID }, writing == profileID)
    }.flowOn(Dispatchers.IO)

    /** Makes [folder] the backup folder. The former folder's copy goes only after a save here succeeds. */
    suspend fun select(profileID: UUID, folder: String) = exclusively {
        if (resolve(folder) == null) throw DiaryError.NotFound
        val current = load(profileID)
        if (current.folder != folder) store(profileID, current.copy(folder = folder, previous = (current.previous + listOfNotNull(current.folder) - folder).distinct(),
            savedAt = null, problem = FolderBackupStatus.Problem.Pending))
    }

    /** Writes the diary as it is now; unless [force], not when our last write already holds it. Failures are kept in [status], never thrown. */
    suspend fun save(profileID: UUID, force: Boolean = false) = exclusively {
        val configuration = load(profileID)
        val address = configuration.folder ?: return@exclusively
        try {
            val folder = resolve(address) ?: throw DiaryError.NotFound
            val head = repository.database(profileID).head().lineage?.lastOrNull()
            if (!force && configuration.problem == null && head != null && configuration.heads[address] == head) return@exclusively
            // Stays if the process dies mid-write, so an unfinished backup is never shown as done.
            saving.value = profileID
            store(profileID, configuration.copy(problem = FolderBackupStatus.Problem.Pending))
            val saved = withScratch { scratch ->
                val file = File(scratch, "archive.json")
                val snapshot = export(profileID, file)
                folder.copy(profileID, scratch) { prior ->
                    if (prior != null && !mayReplace(prior, snapshot, configuration.heads[address])) throw DiaryError.StaleArchive
                }
                folder.replace(name(profileID), fresh(profileID), file)
                snapshot
            }
            val written = configuration.copy(savedAt = now(), problem = FolderBackupStatus.Problem.Pending.takeIf { configuration.previous.isNotEmpty() },
                heads = configuration.heads + listOfNotNull(saved.lineage?.lastOrNull()?.let { address to it }))
            store(profileID, written)
            for (former in written.previous) remove(profileID, former, written.heads[former])
            store(profileID, written.copy(previous = emptyList(), heads = written.heads.filterKeys { it == address }, problem = null))
        } catch (error: Exception) {
            if (error is CancellationException) throw error
            fail(profileID, error)
        } finally {
            saving.value = null
        }
    }

    /**
     * Stops writing and leaves every file where it is. The heads stay, so choosing the same folder again continues its copy
     * instead of reading it as a conflict.
     */
    suspend fun turnOff(profileID: UUID) = exclusively {
        store(profileID, Configuration(heads = load(profileID).heads))
    }

    /**
     * Deletes the profile's copies before its diary is deleted, then forgets its folders. A copy that is not our last write is
     * kept and stops the deletion with [DiaryError.StaleArchive]; a folder that no longer opens cannot be cleaned and does not.
     * After [turnOff], a copy that is no longer ours is kept without stopping it: nothing in the app could resolve it any more.
     */
    suspend fun removeProfile(profileID: UUID) = exclusively {
        val configuration = load(profileID)
        try {
            var first: Exception? = null
            val inUse = configuration.previous + listOfNotNull(configuration.folder)
            for (address in inUse + (configuration.heads.keys - inUse.toSet())) {
                try { remove(profileID, address, configuration.heads[address]) } catch (error: Exception) {
                    if (address in inUse || error !is DiaryError.StaleArchive) first = first ?: error
                }
            }
            first?.let { throw it }
            metadata(profileID).delete()
            version.update { it + 1 }
        } catch (error: Exception) {
            if (error is CancellationException) throw error
            fail(profileID, error)
            throw error
        }
    }

    private suspend fun <T> exclusively(block: suspend () -> T): T = withContext(Dispatchers.IO) { lock.withLock { block() } }

    private fun mayReplace(prior: DiarySnapshot, next: DiarySnapshot, acknowledged: UUID?): Boolean {
        // The folder still holds this phone's own last write on the same timeline, which only advances here.
        val ownWrite = acknowledged != null && prior.lineage?.lastOrNull() == acknowledged && prior.lineage.firstOrNull() == next.lineage?.firstOrNull()
        return next.revision >= prior.revision && next.meals.none { it.id in prior.deletedMealIDs } && next.deletedMealIDs.containsAll(prior.deletedMealIDs) &&
            (next == prior || next.revision > prior.revision && (next.isVerifiedSuccessor(prior) || ownWrite))
    }

    /** Health workouts stay on the device they came from, as on iOS. */
    private fun export(profileID: UUID, file: File): DiarySnapshot {
        val database = repository.database(profileID)
        fun attempt() = file.outputStream().buffered().use { out ->
            database.withPhotoDigests { snapshot, bytes ->
                snapshot.withoutHealthWorkouts().also { DiaryArchive.encode(it, out, bytes) }
            }
        }
        return try { attempt() } catch (_: DiaryError.StaleRevision) { attempt() } // a photo changed during the encode
    }

    private fun remove(profileID: UUID, address: String, expected: UUID?) {
        val folder = resolve(address) ?: return
        withScratch { scratch ->
            folder.copy(profileID, scratch) { prior ->
                if (prior != null && (expected == null || prior.lineage?.lastOrNull() != expected)) throw DiaryError.StaleArchive
            }
        }
        folder.delete(name(profileID))
        folder.delete(fresh(profileID))
    }

    /**
     * The copy with its photos as digests, as [export] returns them. Without one, an interrupted [BackupFolder.replace] may have
     * left the finished copy under its fresh name; a cut-off first write is nothing.
     */
    private fun BackupFolder.copy(profileID: UUID, scratch: File, check: (DiarySnapshot?) -> Unit) =
        PhotoSpool(File(scratch, "prior")).use { spool ->
            fun decode(name: String) = read(name)?.buffered()?.use { DiaryArchive.decode(it, spool, profileID) }
            check(decode(name(profileID)) ?: try { decode(fresh(profileID)) } catch (_: DiaryError.InvalidData) { null })
        }

    private fun <T> withScratch(body: (File) -> T): T {
        val scratch = File(cache, "backup-${UUID.randomUUID()}").apply { mkdirs() }
        return try { body(scratch) } finally { scratch.deleteRecursively() }
    }

    private fun fail(profileID: UUID, error: Exception) = runCatching {
        store(profileID, load(profileID).copy(problem = if (error is DiaryError.StaleArchive) FolderBackupStatus.Problem.Conflict else FolderBackupStatus.Problem.Pending))
    }

    private fun metadata(profileID: UUID) = File(directory, "${profileID.toString().uppercase()}.json")

    private fun load(profileID: UUID): Configuration =
        metadata(profileID).takeIf { it.isFile }?.let { SwiftJson.decodeFromString(Configuration.serializer(), it.readText()) } ?: Configuration()

    private fun store(profileID: UUID, configuration: Configuration) {
        directory.mkdirs()
        val file = metadata(profileID)
        val fresh = File(directory, "${file.name}.new")
        FileOutputStream(fresh).use {
            it.write(SwiftJson.encodeToString(Configuration.serializer(), configuration).encodeToByteArray())
            it.fd.sync() // before the rename, so losing power leaves the old settings rather than an empty file
        }
        if (!fresh.renameTo(file)) throw DiaryError.InvalidData("backup settings")
        version.update { it + 1 }
    }

    companion object {
        /** iOS `FolderBackup.filename`. */
        fun name(profileID: UUID) = "mivu-${profileID.toString().uppercase()}.json"
        private fun fresh(profileID: UUID) = name(profileID) + ".new"
    }
}

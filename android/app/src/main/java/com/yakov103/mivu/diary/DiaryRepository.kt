package com.yakov103.mivu.diary

import android.content.Context
import android.content.SharedPreferences
import androidx.core.content.edit
import com.yakov103.mivu.R
import java.io.File
import java.io.IOException
import java.time.ZoneId
import java.util.UUID
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

sealed interface Bootstrap {
    data class Ready(val profileID: UUID) : Bootstrap
    data object Failed : Bootstrap
    /** The stored diary is gone or signed out but others exist: the person picks one rather than the app guessing. */
    data class Choose(val profiles: List<DiaryProfile>) : Bootstrap
}

/**
 * The process-wide owner of each profile's single [DiaryDatabase]. Held by `MivuApplication`.
 * [create] is a test seam for forcing a first-launch failure.
 */
class DiaryRepository(
    context: Context,
    private val create: (Context, DiaryProfile) -> DiaryDatabase = DiaryDatabase::create,
) {
    internal val context: Context = context.applicationContext
    /** App preferences ([preferences]): the selection, the day cutoff and the morning check-in state. */
    val preferences: SharedPreferences = preferences(context)
    private val databases = mutableMapOf<UUID, DiaryDatabase>()
    private val deleted = mutableSetOf<UUID>()
    private val bootstrapLock = Mutex()
    private val _bootstrapState = MutableStateFlow<Bootstrap?>(null)
    private val _changes = MutableSharedFlow<Unit>(extraBufferCapacity = 1, onBufferOverflow = BufferOverflow.DROP_OLDEST)

    val timeZones by lazy { TimeZoneFollower(this) }

    /** The last [bootstrap] result; null before the first one finishes and while one runs. */
    val bootstrapState: StateFlow<Bootstrap?> = _bootstrapState

    /** Emits after every committed write to any diary this repository opened. */
    val changes: SharedFlow<Unit> = _changes

    /**
     * Opens the selected diary, or creates "My diary" only when the diary folder is readable and empty. Never touches an existing diary's data, and
     * never silently opens a different diary than the stored selection: when that diary is gone it asks to [choose].
     */
    suspend fun bootstrap(): Bootstrap = publish(::openStored)

    private fun openStored(): Bootstrap {
        val profiles = File(context.filesDir, "profiles")
        // A folder that exists but cannot be listed is unreadable, not empty: never start a second diary next to it.
        val listing = profiles.listFiles() ?: if (profiles.exists()) return Bootstrap.Failed else emptyArray()
        listing.filter { it.name.startsWith(DELETED) }.forEach { it.deleteRecursively() } // a deletion the process died in
        val diaries = listing
            .filter { File(it, DIARY_FILE).isFile }
            .mapNotNull { dir -> runCatching { UUID.fromString(dir.name) }.getOrNull()?.let { it to dir } }
        val selection = preferences.getString(SELECTED_PROFILE, null)
        val stored = selection?.let { runCatching { UUID.fromString(it) }.getOrNull() }
        return when {
            diaries.isEmpty() -> open(createDiary(context.getString(R.string.report_default_diary_name), setUp = true))
            diaries.any { it.first == stored } -> open(stored!!)
            // A device transfer brings files but not preferences: with no selection at all, take the latest diary.
            selection == null -> open(diaries.maxBy { File(it.second, DIARY_FILE).lastModified() }.first)
            else -> profiles().let { if (it.isEmpty()) Bootstrap.Failed else Bootstrap.Choose(it) }
        }
    }

    /** The diaries on this phone that can be read, by name. */
    fun profiles(): List<DiaryProfile> = File(context.filesDir, "profiles").listFiles().orEmpty()
        .filter { File(it, DIARY_FILE).isFile }
        .mapNotNull { dir -> runCatching { database(UUID.fromString(dir.name)).head().profile }.getOrNull() }
        .sortedBy { it.name.lowercase() }

    /**
     * Makes an empty diary and opens it; [setUp] opens setup with Pip over it. When it cannot be made the diary that was
     * open stays open and this throws.
     */
    suspend fun createProfile(name: String, setUp: Boolean) {
        val id = withContext(Dispatchers.IO) { createDiary(name, setUp) }
        choose(id)
    }

    /** Closes the open diary and lists the ones on this phone; its data stays, and the next launch asks again. */
    suspend fun signOut(): Bootstrap = publish {
        preferences.edit(commit = true) { putString(SELECTED_PROFILE, SIGNED_OUT) }
        openStored()
    }

    /**
     * Deletes [profileID]'s diary and what the app keeps beside it, and nothing of any other diary. Deleting the open one
     * leads to the others, or to a new first diary when none is left. True when it was the last one. Throws with the
     * diary still in place when its files cannot be removed.
     */
    suspend fun deleteProfile(profileID: UUID): Boolean {
        val last = bootstrapLock.withLock {
            withContext(Dispatchers.IO) {
                synchronized(databases) {
                    databases.remove(profileID)?.close()
                    // Renamed first: the diary is there whole or gone, never half deleted.
                    val doomed = File(context.filesDir, "profiles/$DELETED${UUID.randomUUID()}")
                    if (!folder(profileID).renameTo(doomed)) throw IOException("diary not deleted")
                    deleted += profileID
                    doomed.deleteRecursively()
                }
                // Whatever is kept per profile, such as Pip's notices, has the ID in its key; the selection has it as a value.
                val kept = preferences.all.keys.filter { it.contains(profileID.toString(), ignoreCase = true) }
                preferences.edit(commit = true) { kept.forEach(::remove) }
                draftPhotos(context, profileID).deleteRecursively()
                !hasDiary()
            }
        }
        if ((bootstrapState.value as? Bootstrap.Ready)?.profileID == profileID) bootstrap()
        return last
    }

    /** Whether any diary file exists; an entry from outside the app checks this so it never creates the first diary. */
    fun hasDiary(): Boolean = File(context.filesDir, "profiles").listFiles().orEmpty().any { File(it, DIARY_FILE).isFile }

    /** Whether [profileID] has a diary on this device. */
    fun hasDiary(profileID: UUID): Boolean = File(folder(profileID), DIARY_FILE).isFile

    /**
     * Makes [incoming] (decoded into [spool]) a new local diary, as iOS `importProfile`: never over an existing one. As
     * iOS `createDatabase`, it is built in `profiles/import-<uuid>` and moved into place whole, so a crash never leaves a
     * half-made diary under the profile's ID. Folders from earlier interrupted imports are removed. The caller selects
     * it with [choose].
     */
    fun importProfile(incoming: DiarySnapshot, spool: PhotoSpool): UUID {
        val id = incoming.profile.id
        if (hasDiary(id)) throw DiaryError.InvalidData("diary exists")
        val profiles = File(context.filesDir, "profiles")
        profiles.listFiles().orEmpty().filter { it.name.startsWith("import-") }.forEach { it.deleteRecursively() }
        val temporary = File(profiles, "import-${UUID.randomUUID()}")
        try {
            DiaryDatabase.open(File(temporary, DIARY_FILE), id).use { db ->
                db.replace(requireEmpty = true, photoBytes = spool::bytes) { incoming }
            }
            if (folder(id).exists() && !folder(id).delete() || !temporary.renameTo(folder(id))) throw DiaryError.InvalidData("diary exists")
        } finally {
            temporary.deleteRecursively()
        }
        synchronized(databases) { deleted -= id }
        preferences.edit(commit = true) { putString(copyName(id), UUID.randomUUID().toString()) }
        database(id).head() // owner and schema check, as `open` does before selecting
        return id
    }

    private fun folder(id: UUID) = File(context.filesDir, "profiles/${id.toString().uppercase()}")

    /**
     * True while setup with Pip is pending for the diary this app created: until it is finished or put off with "Later",
     * so a kill mid-setup brings it back. Once per launch, so a recreated activity does not open it twice.
     */
    fun takeSetup(): Boolean {
        val ready = _bootstrapState.value as? Bootstrap.Ready ?: return false
        return preferences.getBoolean(setupKey(ready.profileID), false) && setupOffered.compareAndSet(false, true)
    }

    fun finishSetup(profileID: UUID) = preferences.edit { remove(setupKey(profileID)) }

    /** Opens [profileID] and stores it as the selection. */
    suspend fun choose(profileID: UUID): Bootstrap = publish { open(profileID) }

    fun database(profileID: UUID): DiaryDatabase = synchronized(databases) {
        // Late work for a deleted diary, such as a Coach reply, must not start an empty one in its place.
        if (profileID in deleted) throw DiaryError.WrongOwner
        databases.getOrPut(profileID) { watched(DiaryDatabase.open(context, profileID)) }
    }

    /** Runs [step] off the main thread, publishing loading (null) and then its result; any error is [Bootstrap.Failed]. */
    private suspend fun publish(step: () -> Bootstrap): Bootstrap = bootstrapLock.withLock {
        _bootstrapState.value = null
        val result = withContext(Dispatchers.IO) {
            try { step() } catch (e: Exception) { Bootstrap.Failed }
        }
        result.also { _bootstrapState.value = it }
    }

    private fun open(id: UUID): Bootstrap {
        database(id).head() // owner and schema check before showing or selecting the diary
        select(id)
        return Bootstrap.Ready(id)
    }

    private val setupOffered = AtomicBoolean(false)

    /**
     * Names this copy of [profileID]'s diary. A deleted diary restored later has the same profile ID but another copy key, so
     * screen state kept by it never shows what was deleted.
     */
    fun copyKey(profileID: UUID): String = preferences.getString(copyName(profileID), null) ?: profileID.toString()

    private fun copyName(id: UUID) = "copy-$id"

    private fun setupKey(id: UUID) = "setupPending-$id"

    private fun watched(db: DiaryDatabase) = db.apply { onCommit = { _changes.tryEmit(Unit) } }

    private fun createDiary(name: String, setUp: Boolean): UUID {
        val profile = DiaryProfile(UUID.randomUUID(), name, "en", ZoneId.systemDefault().id, "")
        val db = try {
            create(context, profile)
        } catch (e: Exception) {
            // Only this attempt's empty file is there; leaving it would look like a broken diary on the next launch.
            folder(profile.id).deleteRecursively()
            throw e
        }
        synchronized(databases) { databases[profile.id] = watched(db) }
        if (setUp) {
            preferences.edit(commit = true) { putBoolean(setupKey(profile.id), true) }
            setupOffered.set(false)
        }
        return profile.id
    }

    private fun select(id: UUID) {
        preferences.edit { putString(SELECTED_PROFILE, id.toString()) }
    }

    companion object {
        private const val SELECTED_PROFILE = "selectedProfile"
        private const val DIARY_FILE = "diary.sqlite"
        /** A stored selection that names no diary, so a launch asks instead of opening the latest one. */
        private const val SIGNED_OUT = "signedOut"
        private const val DELETED = "deleted-"

        /** Photos waiting in the unsent Coach message of [profileID]'s diary. */
        fun draftPhotos(context: Context, profileID: UUID) = File(context.cacheDir, "coach/$profileID")

        /** App preferences; the sharedpref domain is excluded from backup and transfer in data_extraction_rules. */
        fun preferences(context: Context): SharedPreferences =
            context.getSharedPreferences("mivu", Context.MODE_PRIVATE)
    }
}

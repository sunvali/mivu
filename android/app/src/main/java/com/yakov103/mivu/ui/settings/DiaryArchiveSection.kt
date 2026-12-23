package com.yakov103.mivu.ui.settings

import android.content.Context
import android.os.storage.StorageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts.CreateDocument
import androidx.activity.result.contract.ActivityResultContracts.OpenDocument
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.foundation.layout.Row
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.yakov103.mivu.R
import com.yakov103.mivu.diary.DiaryArchive
import com.yakov103.mivu.diary.DiaryError
import com.yakov103.mivu.diary.DiaryRepository
import com.yakov103.mivu.diary.DiarySnapshot
import com.yakov103.mivu.diary.PhotoSpool
import com.yakov103.mivu.diary.exportArchive
import com.yakov103.mivu.diary.restore
import com.yakov103.mivu.ui.today.WhiteCard
import java.io.File
import java.util.UUID
import kotlin.concurrent.thread
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Where a prepared archive waits for the Create document picker; deleted after the copy and on the next screen open. */
internal fun exportsDirectory(context: Context) = File(context.cacheDir, "exports")

fun archiveFileName(): String = "Mivu-private-diary.json"

private const val COULD_NOT_READ = "Could not read this diary archive. Your local diary is preserved."
// iOS DiaryError.staleArchive (DiaryModels.swift).
private const val STALE_ARCHIVE = "This backup conflicts with the diary or contains deleted meals. Keep both copies and choose how to recover."

/** A decoded archive waiting for "Restore diary"; [spool] holds its photo bytes until it is applied or cancelled. */
private class PendingRestore(val incoming: DiarySnapshot, val spool: PhotoSpool, val currentName: String)

/**
 * The diary archive, as iOS `DiaryBackupSettings`: export the diary of [profileID] and restore one from a file.
 * With no diary open ([profileID] null) only restoring is offered, and it always makes a separate diary.
 */
@Composable
fun DiaryArchiveSection(
    profileID: UUID?,
    repository: DiaryRepository,
    /** The diary open now; work for a diary that no longer is open is dropped. */
    currentProfile: () -> UUID?,
    /** Selects a diary made from an archive of another profile. */
    onImported: (UUID) -> Unit,
    /** Runs a confirmed restore; the app passes a scope that outlives this screen so leaving never drops the result. */
    workScope: CoroutineScope,
    /** The update screen offers only an export, under its own title. */
    exportOnly: String? = null,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val exports = remember { exportsDirectory(context) }
    var working by remember { mutableStateOf<String?>(null) }
    var exported by remember { mutableStateOf(false) }
    var archiveError by remember { mutableStateOf<String?>(null) }
    var pendingExport by rememberSaveable { mutableStateOf<String?>(null) }
    var pending by remember { mutableStateOf<PendingRestore?>(null) }

    // A file left by a picker that never returned (the process died) goes when the screen next opens.
    LaunchedEffect(Unit) { if (pendingExport == null) withContext(Dispatchers.IO) { exports.deleteRecursively() } }
    DisposableEffect(Unit) { onDispose { pending?.spool?.let { thread { it.close() } } } }

    val save = rememberLauncherForActivityResult(CreateDocument("application/json")) { uri ->
        val file = pendingExport?.let(::File)
        pendingExport = null
        scope.launch {
            try {
                if (uri != null && file != null) {
                    working = "Saving export"
                    withContext(Dispatchers.IO) {
                        context.contentResolver.openOutputStream(uri, "wt")!!.use { out -> file.inputStream().use { it.copyTo(out) } }
                    }
                    exported = true
                }
            } catch (error: Exception) {
                if (error is CancellationException) throw error
                archiveError = "Export was not saved. Your local diary is preserved."
            } finally {
                withContext(NonCancellable + Dispatchers.IO) { exports.deleteRecursively() }
                working = null
            }
        }
    }

    fun export() {
        working = "Preparing…"
        exported = false
        archiveError = null
        scope.launch {
            try {
                val file = withContext(Dispatchers.IO) {
                    val db = repository.database(profileID!!)
                    val dir = File(exports, UUID.randomUUID().toString()).apply { mkdirs() }
                    // iOS checkCapacity (available for important usage): the diary file five times over, plus journal room.
                    val storage = context.getSystemService(StorageManager::class.java)
                    if (storage.getAllocatableBytes(storage.getUuidForPath(dir)) < db.file.length() * 5 + 65_536) throw DiaryError.QuotaExceeded
                    val file = File(dir, "archive.json")
                    // A photo that changed during the encode (StaleRevision) restarts the export once.
                    try {
                        file.outputStream().buffered().use { db.exportArchive(it) }
                    } catch (_: DiaryError.StaleRevision) {
                        file.outputStream().buffered().use { db.exportArchive(it) }
                    }
                    file
                }
                if (currentProfile() != profileID) {
                    withContext(Dispatchers.IO) { exports.deleteRecursively() }
                    return@launch
                }
                pendingExport = file.path
                save.launch(archiveFileName())
            } catch (error: Exception) {
                if (error is CancellationException) throw error
                withContext(NonCancellable + Dispatchers.IO) { exports.deleteRecursively() }
                archiveError = "Could not prepare an export. Your local diary is preserved."
            } finally {
                working = null
            }
        }
    }

    val open = rememberLauncherForActivityResult(OpenDocument()) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        working = "Reading archive"
        exported = false
        archiveError = null
        scope.launch {
            val spool = PhotoSpool(File(context.cacheDir, "archive-${UUID.randomUUID()}"))
            var kept = false
            try {
                val (incoming, otherLocal, currentName) = withContext(Dispatchers.IO) {
                    val incoming = context.contentResolver.openInputStream(uri)!!.buffered().use { DiaryArchive.decode(it, spool) }
                    Triple(incoming, incoming.profile.id != profileID && repository.hasDiary(incoming.profile.id),
                        profileID?.let { repository.database(it).head().profile.name }.orEmpty())
                }
                when {
                    currentProfile() != profileID -> Unit
                    otherLocal -> archiveError = "This archive belongs to another local profile. Select that profile before restoring."
                    else -> { pending = PendingRestore(incoming, spool, currentName); kept = true }
                }
            } catch (error: Exception) {
                if (error is CancellationException) throw error
                archiveError = COULD_NOT_READ
            } finally {
                if (!kept) withContext(NonCancellable + Dispatchers.IO) { spool.close() }
                working = null
            }
        }
    }

    fun restore(chosen: PendingRestore) {
        pending = null
        working = "Restoring diary"
        workScope.launch {
            try {
                // As iOS: a diary selected meanwhile is never the one replaced.
                if (currentProfile() != profileID) return@launch
                val imported = withContext(Dispatchers.IO) {
                    if (chosen.incoming.profile.id == profileID) {
                        repository.database(profileID!!).restore(chosen.incoming, chosen.spool); null
                    } else repository.importProfile(chosen.incoming, chosen.spool)
                }
                imported?.let(onImported)
            } catch (error: Exception) {
                if (error is CancellationException) throw error
                // A stale or resurrecting archive is refused and the diary is unchanged.
                archiveError = if (error is DiaryError.StaleArchive) STALE_ARCHIVE else COULD_NOT_READ
            } finally {
                withContext(NonCancellable + Dispatchers.IO) { chosen.spool.close() }
                working = null
            }
        }
    }

    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        WhiteCard {
            Column {
                val busy = working != null
                if (profileID != null) SettingsRow(exportOnly ?: "Export diary and photos", R.drawable.ic_arrow_upward, onClick = (::export).takeUnless { busy },
                    trailing = { if (working == "Preparing…" || working == "Saving export") Progress(working!!) })
                if (exportOnly == null) SettingsRow("Restore from diary archive", R.drawable.ic_history,
                    onClick = { open.launch(arrayOf("application/json", "application/octet-stream")) }.takeUnless { busy },
                    trailing = { if (working == "Reading archive" || working == "Restoring diary") Progress(working!!) })
            }
        }
        if (exported) {
            Row(Modifier.padding(horizontal = 4.dp).semantics(mergeDescendants = true) { liveRegion = LiveRegionMode.Polite },
                verticalAlignment = Alignment.CenterVertically) {
                Icon(painterResource(R.drawable.ic_check_circle), contentDescription = null, Modifier.size(18.dp),
                    tint = MaterialTheme.colorScheme.primary)
                Text("Export saved", Modifier.padding(start = 8.dp), style = MaterialTheme.typography.bodyMedium)
            }
        }
        archiveError?.let {
            Text(it, Modifier.padding(horizontal = 4.dp).semantics { liveRegion = LiveRegionMode.Polite },
                style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.error)
        }
    }

    pending?.let { p ->
        val name = p.incoming.profile.name
        val meals = p.incoming.meals.size
        AlertDialog(
            onDismissRequest = { pending = null; scope.launch(Dispatchers.IO) { p.spool.close() } },
            title = { Text("Restore $name?") },
            text = {
                Text(if (p.incoming.profile.id == profileID) "Replace ${p.currentName} with $name ($meals meals). Older or deleted records cannot overwrite newer changes."
                    else "Import $name ($meals meals) as a separate private local diary. The selected profile is preserved.")
            },
            confirmButton = {
                TextButton({ restore(p) }, Modifier.heightIn(min = 48.dp)) { Text("Restore diary", color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = {
                TextButton({ pending = null; scope.launch(Dispatchers.IO) { p.spool.close() } }, Modifier.heightIn(min = 48.dp)) { Text("Cancel") }
            },
        )
    }
}

@Composable
internal fun Progress(label: String) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
        Text(label, Modifier.padding(start = 8.dp), style = MaterialTheme.typography.bodyMedium)
    }
}

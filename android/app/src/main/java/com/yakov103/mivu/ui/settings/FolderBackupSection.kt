package com.yakov103.mivu.ui.settings

import android.text.format.DateFormat
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts.OpenDocumentTree
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.ui.platform.LocalResources
import com.yakov103.mivu.date
import com.yakov103.mivu.R
import com.yakov103.mivu.backup.DocumentFolder
import com.yakov103.mivu.backup.FolderBackup
import com.yakov103.mivu.backup.FolderBackupStatus
import com.yakov103.mivu.ui.today.WhiteCard
import java.time.Instant
import java.time.ZoneId
import java.util.UUID
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

/** iOS `DiaryBackupSettings`, the folder part: what the chosen folder holds, retry, and the system folder picker. */
@Composable
fun FolderBackupSection(profileID: UUID, backup: FolderBackup, workScope: CoroutineScope) {
    val context = LocalContext.current
    val status by remember(backup, profileID) { backup.status(profileID) }.collectAsStateWithLifecycle(null)
    var chooseFailed by remember { mutableStateOf(false) }
    val picker = rememberLauncherForActivityResult(OpenDocumentTree()) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        chooseFailed = false
        workScope.launch {
            try {
                DocumentFolder.keep(context, uri)
                backup.select(profileID, uri.toString())
                backup.save(profileID)
            } catch (error: Exception) {
                if (error is CancellationException) throw error
                chooseFailed = true
            }
        }
    }
    val shown = status ?: return
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        WhiteCard {
            Column {
                // Unlike iOS, an earlier save does not read as "Saved" once a later one failed.
                val savedAt = shown.savedAt.takeIf { shown.problem == null && !shown.saving }
                SettingsRow(
                    stringResource(if (!shown.configured) R.string.backup_none else if (savedAt != null) R.string.backup_saved else R.string.backup_pending),
                    if (savedAt != null) R.drawable.ic_check_circle else R.drawable.ic_schedule, modifier = Modifier.testTag("backupStatus"),
                    trailing = if (shown.saving) { { Progress(stringResource(R.string.backup_saving)) } } else savedAt?.let { { Text(
                        LocalResources.current.date(Instant.ofEpochMilli(it).atZone(ZoneId.systemDefault()).toLocalDate().toString(), R.string.date_month_day) +
                            ", " + DateFormat.getTimeFormat(context).format(it),
                        style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant) } },
                )
                if (shown.configured) SettingsRow(stringResource(R.string.backup_retry), R.drawable.ic_history,
                    onClick = { workScope.launch { backup.save(profileID, force = true) }; Unit }.takeUnless { shown.saving })
                SettingsRow(stringResource(R.string.backup_choose), R.drawable.ic_add, onClick = { picker.launch(null) })
                if (shown.configured) SettingsRow(stringResource(R.string.backup_turn_off), R.drawable.ic_close,
                    onClick = { workScope.launch { backup.turnOff(profileID) }; Unit }.takeUnless { shown.saving })
            }
        }
        val problem = when {
            chooseFailed -> R.string.backup_choose_failed
            shown.problem == FolderBackupStatus.Problem.Conflict -> R.string.backup_conflict
            shown.problem == FolderBackupStatus.Problem.Pending -> R.string.backup_problem
            else -> null
        }
        problem?.let {
            Text(stringResource(it), Modifier.padding(horizontal = 4.dp).semantics { liveRegion = LiveRegionMode.Polite },
                style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.error)
        }
        Footnote(stringResource(R.string.backup_note))
        if (shown.configured) Footnote(stringResource(R.string.backup_turn_off_note))
    }
}

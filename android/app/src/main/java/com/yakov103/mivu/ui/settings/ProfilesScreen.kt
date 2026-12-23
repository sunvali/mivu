package com.yakov103.mivu.ui.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.yakov103.mivu.R
import com.yakov103.mivu.diary.DiaryError
import com.yakov103.mivu.diary.DiaryProfile
import com.yakov103.mivu.diary.DiaryRepository
import com.yakov103.mivu.ui.today.WhiteCard
import com.yakov103.mivu.ui.typedTextStyle
import java.util.UUID
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

// Port of the Local profiles page in ios/Mivu/Diary/SettingsView.swift and of DiarySetupView in TodayView.swift.

/** The diaries on this phone: open, add, sign out of or delete one. [delete] also handles what goes with the last one. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ProfilesScreen(
    profileID: UUID,
    repository: DiaryRepository,
    delete: suspend (UUID) -> Unit,
    onBack: () -> Unit,
    /** Outlives this screen, which a switch to another diary replaces. */
    workScope: CoroutineScope,
) {
    var deletions by remember { mutableIntStateOf(0) }
    val profiles by produceState(emptyList<DiaryProfile>(), deletions) { value = withContext(Dispatchers.IO) { repository.profiles() } }
    var creating by rememberSaveable { mutableStateOf(false) }
    var createFailed by remember { mutableStateOf(false) }
    var doomed by remember { mutableStateOf<DiaryProfile?>(null) }
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.profiles_title), Modifier.semantics { heading() }) },
                navigationIcon = { BackButton(onBack) },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.background),
            )
        },
        containerColor = MaterialTheme.colorScheme.background,
    ) { padding ->
        Column(
            Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(padding).padding(horizontal = 16.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            if (profiles.isNotEmpty()) WhiteCard {
                Column {
                    profiles.forEach { profile ->
                        ProfileRow(profile, selected = profile.id == profileID, onDelete = { doomed = profile }) {
                            if (profile.id != profileID) workScope.launch { repository.choose(profile.id) }
                        }
                    }
                }
            }
            Footnote(stringResource(R.string.profiles_about))
            WhiteCard {
                Column {
                    SettingsRow(stringResource(R.string.profiles_create), R.drawable.ic_add, onClick = { creating = true })
                    SettingsRow(stringResource(R.string.profiles_sign_out), R.drawable.ic_person, onClick = { workScope.launch { repository.signOut() } })
                }
            }
            if (createFailed) Text(stringResource(R.string.profiles_create_failed), Modifier.padding(horizontal = 4.dp)
                .semantics { liveRegion = LiveRegionMode.Polite }, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.error)
        }
    }
    if (creating) CreateProfileDialog(onDismiss = { creating = false }) { name ->
        creating = false
        createFailed = false
        workScope.launch {
            try { repository.createProfile(name, setUp = false) } catch (e: CancellationException) { throw e } catch (_: Exception) { createFailed = true }
        }
    }
    DeleteProfileDialog(doomed, delete, workScope, onDone = { doomed = null; deletions++ })
}

@Composable
private fun ProfileRow(profile: DiaryProfile, selected: Boolean, onDelete: () -> Unit, onSelect: () -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Row(Modifier.weight(1f).heightIn(min = 56.dp).selectable(selected, role = Role.RadioButton, onClick = onSelect).padding(start = 16.dp, top = 8.dp, bottom = 8.dp),
            verticalAlignment = Alignment.CenterVertically) {
            Text(profile.name, Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge, fontWeight = if (selected) FontWeight.SemiBold else null)
            // The row itself says "selected" to TalkBack.
            if (selected) Icon(painterResource(R.drawable.ic_check), contentDescription = null, tint = MaterialTheme.colorScheme.primary)
        }
        IconButton(onDelete, Modifier.padding(horizontal = 4.dp)) {
            Icon(painterResource(R.drawable.ic_delete), stringResource(R.string.profiles_delete_named, profile.name),
                tint = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun CreateProfileDialog(onDismiss: () -> Unit, onCreate: (String) -> Unit) {
    var name by rememberSaveable { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.profiles_create)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
                Text(stringResource(R.string.profiles_create_note))
                OutlinedTextField(name, { name = it }, Modifier.fillMaxWidth().testTag("profileName"), textStyle = typedTextStyle(), singleLine = true,
                    label = { Text(stringResource(R.string.profiles_name)) })
            }
        },
        confirmButton = {
            TextButton({ onCreate(name.trim()) }, Modifier.heightIn(min = 48.dp), enabled = name.isNotBlank()) {
                Text(stringResource(R.string.profiles_create_confirm))
            }
        },
        dismissButton = { TextButton(onDismiss, Modifier.heightIn(min = 48.dp)) { Text(stringResource(R.string.cancel)) } },
    )
}

/** Asks before deleting [profile], for Settings and its Local profiles page, and says so when it could not be deleted. */
@Composable
fun DeleteProfileDialog(profile: DiaryProfile?, delete: suspend (UUID) -> Unit, scope: CoroutineScope, onDone: () -> Unit) {
    var failure by remember { mutableStateOf<Int?>(null) }
    failure?.let { message -> AlertDialog(
        onDismissRequest = { failure = null },
        text = { Text(stringResource(message)) },
        confirmButton = { TextButton({ failure = null }, Modifier.heightIn(min = 48.dp)) { Text(stringResource(R.string.ok)) } },
    ) }
    if (profile != null) AlertDialog(
        onDismissRequest = onDone,
        title = { Text(stringResource(R.string.profiles_delete_title, profile.name)) },
        text = { Text(stringResource(R.string.profiles_delete_message, profile.name), Modifier.verticalScroll(rememberScrollState())) },
        confirmButton = {
            TextButton({
                scope.launch {
                    try { delete(profile.id) } catch (e: CancellationException) { throw e } catch (e: Exception) {
                        failure = if (e is DiaryError.StaleArchive) R.string.profiles_delete_conflict else R.string.profiles_delete_failed
                    }
                    onDone()
                }
            }, Modifier.heightIn(min = 48.dp)) { Text(stringResource(R.string.profiles_delete), color = MaterialTheme.colorScheme.error) }
        },
        dismissButton = { TextButton(onDone, Modifier.heightIn(min = 48.dp)) { Text(stringResource(R.string.cancel)) } },
    )
}

/** No diary is open, after signing out, deleting the open one or losing it: pick one instead of the app guessing. */
@Composable
fun ChooseDiaryScreen(profiles: List<DiaryProfile>, repository: DiaryRepository, workScope: CoroutineScope) {
    var createFailed by remember { mutableStateOf(false) }
    val newName = stringResource(R.string.choose_new_name, profiles.size + 1)
    Column(
        Modifier.fillMaxSize().safeDrawingPadding().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 24.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Icon(painterResource(R.drawable.ic_diary_filled), contentDescription = null, Modifier.size(40.dp), tint = MaterialTheme.colorScheme.primary)
        Text(stringResource(R.string.choose_title), Modifier.semantics { heading() },
            style = MaterialTheme.typography.headlineLarge, fontWeight = FontWeight.Bold)
        Text(stringResource(R.string.choose_message), style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
        GroupHeader(stringResource(R.string.choose_diaries))
        WhiteCard {
            Column {
                profiles.forEach { profile ->
                    SettingsRow(profile.name, R.drawable.ic_person, onClick = { workScope.launch { repository.choose(profile.id) } })
                }
                SettingsRow(stringResource(R.string.choose_new), R.drawable.ic_add, onClick = {
                    createFailed = false
                    workScope.launch {
                        try { repository.createProfile(newName, setUp = true) } catch (e: CancellationException) { throw e } catch (_: Exception) { createFailed = true }
                    }
                })
            }
        }
        if (createFailed) Text(stringResource(R.string.profiles_create_failed), Modifier.semantics { liveRegion = LiveRegionMode.Polite },
            style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.error)
        GroupHeader(stringResource(R.string.choose_backup))
        DiaryArchiveSection(profileID = null, repository, currentProfile = { null }, onImported = { workScope.launch { repository.choose(it) } }, workScope)
    }
}

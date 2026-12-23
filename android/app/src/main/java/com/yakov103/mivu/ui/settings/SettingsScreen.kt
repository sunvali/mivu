package com.yakov103.mivu.ui.settings

import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.compose.ui.platform.LocalResources
import com.yakov103.mivu.locale
import com.yakov103.mivu.ui.coach.rememberCoachPreferences
import androidx.compose.material3.Switch
import androidx.compose.foundation.selection.toggleable
import androidx.annotation.DrawableRes
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExposedDropdownMenuAnchorType
import androidx.compose.material3.ExposedDropdownMenuBox
import androidx.compose.material3.ExposedDropdownMenuDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LargeTopAppBar
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.yakov103.mivu.R
import com.yakov103.mivu.connection.AccountState
import com.yakov103.mivu.connection.CoachProvider
import com.yakov103.mivu.connection.ConnectionNotice
import com.yakov103.mivu.connection.ConnectionState
import com.yakov103.mivu.connection.NanoStatus
import com.yakov103.mivu.ui.today.WhiteCard

/** iOS `SettingsView`, reduced to the rows Android can back: Your day, Setup (goals, setup with Pip, backup, Coach AI) and Support. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(
    state: ConnectionState,
    onOpenConnection: () -> Unit,
    onBack: () -> Unit,
    onOpenGoals: () -> Unit = {},
    onOpenPreferences: () -> Unit = {},
    onRedoSetup: () -> Unit = {},
    onOpenBackup: () -> Unit = {},
    onOpenFeedback: () -> Unit = {},
    profileName: String? = null,
    onOpenProfiles: () -> Unit = {},
    onDeleteProfile: () -> Unit = {},
    /** Opens Google Play; set only while it has a newer version. */
    onUpdate: (() -> Unit)? = null,
    /** The Health Connect section, where the phone and the diary have one. */
    health: @Composable () -> Unit = {},
) {
    val scroll = TopAppBarDefaults.exitUntilCollapsedScrollBehavior()
    val uri = LocalUriHandler.current
    val context = LocalContext.current
    val coach = rememberCoachPreferences()
    var stickers by remember { mutableStateOf(false) }
    if (stickers) PipStickerSheet(onDismiss = { stickers = false })
    Scaffold(
        Modifier.nestedScroll(scroll.nestedScrollConnection),
        topBar = {
            LargeTopAppBar(
                title = { Text(stringResource(R.string.settings_title), Modifier.semantics { heading() }, fontWeight = FontWeight.Bold) },
                navigationIcon = { BackButton(onBack) },
                scrollBehavior = scroll,
                colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.background),
            )
        },
        containerColor = MaterialTheme.colorScheme.background,
    ) { padding ->
        Column(
            Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(padding).padding(horizontal = 16.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            WhiteCard(onClick = onOpenProfiles) {
                ListItem(
                    headlineContent = { Text(profileName ?: stringResource(R.string.profiles_title), fontWeight = FontWeight.SemiBold) },
                    supportingContent = { Text(stringResource(R.string.profiles_private_diary)) },
                    leadingContent = { Icon(painterResource(R.drawable.ic_profile), contentDescription = null, Modifier.size(40.dp),
                        tint = MaterialTheme.colorScheme.primary) },
                    modifier = Modifier.heightIn(min = 72.dp).testTag("localProfiles"),
                    colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                )
            }
            DaySettings()
            GroupHeader(stringResource(R.string.settings_setup))
            WhiteCard {
                Column {
                    SettingsRow(stringResource(R.string.goals), R.drawable.ic_target, onClick = onOpenGoals)
                    SettingsRow(stringResource(R.string.preferences_title), R.drawable.ic_eco, modifier = Modifier.testTag("diaryPreferences"), onClick = onOpenPreferences)
                    SettingsRow(stringResource(R.string.settings_redo_setup), R.drawable.ic_pets, onClick = onRedoSetup)
                    SettingsRow(stringResource(R.string.stickers_title), R.drawable.ic_sticker, modifier = Modifier.testTag("pipStickers"), onClick = { stickers = true })
                    SettingsRow(stringResource(R.string.suggestions_show), R.drawable.ic_lightbulb,
                        modifier = Modifier.toggleable(coach.suggestionsEnabled, role = Role.Switch, onValueChange = coach::enableSuggestions)
                            .testTag("coachSuggestionsSetting"), detail = stringResource(R.string.suggestions_setting_detail)) {
                        Switch(coach.suggestionsEnabled, onCheckedChange = null)
                    }
                    SettingsRow(stringResource(R.string.settings_backup_export), R.drawable.ic_ios_share, onClick = onOpenBackup)
                }
            }
            WhiteCard {
                // Android 13 keeps a language per app; before it Mivu follows the phone's.
                SettingsRow(stringResource(R.string.settings_language), R.drawable.ic_language, modifier = Modifier.testTag("languageSettings"), onClick = {
                    context.tryStart(if (Build.VERSION.SDK_INT >= 33) Intent(Settings.ACTION_APP_LOCALE_SETTINGS, Uri.fromParts("package", context.packageName, null))
                        else Intent(Settings.ACTION_LOCALE_SETTINGS))
                }) {
                    val shown = LocalResources.current.locale
                    Text(shown.getDisplayLanguage(shown).replaceFirstChar { it.titlecase(shown) }, style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            WhiteCard(onClick = onOpenConnection) {
                SettingsRow(stringResource(R.string.settings_coach_ai), R.drawable.ic_auto_awesome) {
                    Text(if (state.provider == CoachProvider.onDevice) "Gemini Nano" else if (state.account == AccountState.connected) "ChatGPT"
                        else stringResource(if (state.account == AccountState.planNotEligible) R.string.settings_plan_unavailable else R.string.settings_connect_chatgpt),
                        style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            health()
            GroupHeader(stringResource(R.string.settings_support))
            WhiteCard {
                Column {
                    if (onUpdate != null) SettingsRow(stringResource(R.string.update_available), R.drawable.ic_arrow_upward,
                        modifier = Modifier.testTag("updateAvailable"), onClick = onUpdate)
                    SettingsRow(stringResource(R.string.feedback_title), R.drawable.ic_feedback, modifier = Modifier.testTag("sendFeedback"), onClick = onOpenFeedback)
                    SettingsRow(stringResource(R.string.settings_privacy), R.drawable.ic_shield, onClick = { uri.openUri(MivuLinks.PRIVACY) }) {
                        Icon(painterResource(R.drawable.ic_open_in_new), contentDescription = null, Modifier.size(20.dp))
                    }
                    SettingsRow(stringResource(R.string.settings_rate), R.drawable.ic_star, modifier = Modifier.testTag("rateMivu"), onClick = { rateMivu(context::tryStart) })
                    // The system share sheet; nothing is prompted elsewhere.
                    SettingsRow(stringResource(R.string.settings_share), R.drawable.ic_share, modifier = Modifier.testTag("shareMivu"),
                        onClick = { context.tryStart(MivuInvite.intent(context.resources)) })
                }
            }
            Footnote(stringResource(R.string.settings_disclaimer))
            Footnote(stringResource(R.string.profiles_keep_backup))
            TextButton(onDeleteProfile, Modifier.heightIn(min = 48.dp).testTag("deleteProfile"),
                colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error)) {
                Icon(painterResource(R.drawable.ic_delete), contentDescription = null, Modifier.size(20.dp))
                Text(stringResource(R.string.profiles_delete), Modifier.padding(start = 8.dp))
            }
        }
    }
}

/** iOS `SettingsView` connection section, without the Apple Intelligence provider picker. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ConnectionScreen(
    state: ConnectionState,
    onAgree: () -> Unit,
    onConnect: () -> Unit,
    onCancel: () -> Unit,
    onSelectModel: (String) -> Unit,
    onDisconnect: () -> Unit,
    onBack: () -> Unit,
    onChoose: (CoachProvider) -> Unit = {},
    onDownloadNano: () -> Unit = {},
    onCheckAgain: () -> Unit = {},
) {
    val uri = LocalUriHandler.current
    val onDevice = state.provider == CoachProvider.onDevice
    val connected = state.account == AccountState.connected
    val notEligible = state.account == AccountState.planNotEligible
    val permissionMissing = state.account == AccountState.planPermissionMissing
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.settings_coach_ai), Modifier.semantics { heading() }) },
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
            // A chosen Gemini Nano that went missing keeps the picker, so ChatGPT stays one tap away.
            if (state.nano != NanoStatus.unavailable || onDevice) {
                WhiteCard { ProviderPicker(state, onChoose, onDownloadNano) }
                Footnote(stringResource(if (onDevice && notEligible) PlanCopy.ON_DEVICE else if (onDevice) R.string.connection_on_device_footer else R.string.connection_chatgpt_footer))
            }
            if (!onDevice || state.registrationID != null) {
                WhiteCard {
                    SettingsRow(stringResource(if (notEligible) R.string.connection_row_unavailable else if (permissionMissing) R.string.connection_row_no_permission
                        else if (connected) R.string.connection_row_connected else R.string.connection_row_connect),
                        if (connected) R.drawable.ic_check else R.drawable.ic_person, bold = true)
                }
                if (state.nano == NanoStatus.unavailable && !onDevice && !notEligible) Footnote(stringResource(R.string.connection_chatgpt_footer))
                // With on-device AI answering, the footnote under the picker already says so.
                if (notEligible) { if (!onDevice) Footnote(stringResource(PlanCopy.BODY)) }
                else Footnote(stringResource(R.string.connection_allowance))
                ChatGPTPlanHint(state, Modifier.padding(horizontal = 4.dp))
            }
            // The missing-permission notice is part of the plan hint above.
            state.notice?.takeUnless { it == ConnectionNotice.permission }?.let { notice ->
                // A finished disconnect is news, not an error.
                val neutral = notice == ConnectionNotice.disconnected
                Surface(Modifier.fillMaxWidth(), shape = RoundedCornerShape(16.dp),
                    color = if (neutral) MaterialTheme.colorScheme.surfaceContainer else MaterialTheme.colorScheme.errorContainer) {
                    Text(stringResource(notice.text), Modifier.padding(16.dp).semantics { liveRegion = LiveRegionMode.Polite },
                        style = MaterialTheme.typography.bodyMedium,
                        color = if (neutral) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.onErrorContainer)
                }
            }
            if (state.isConnecting) {
                Row(Modifier.heightIn(min = 48.dp), horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                    CircularProgressIndicator(Modifier.size(24.dp), strokeWidth = 3.dp)
                    Text(stringResource(R.string.connection_connecting), style = MaterialTheme.typography.bodyLarge)
                }
                OutlinedButton(onCancel, Modifier.fillMaxWidth().heightIn(min = 48.dp)) { Text(stringResource(R.string.connection_cancel)) }
            } else if (state.isCheckingEligibility) {
                Row(Modifier.heightIn(min = 48.dp), horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                    CircularProgressIndicator(Modifier.size(24.dp), strokeWidth = 3.dp)
                    Text(stringResource(R.string.connection_checking), style = MaterialTheme.typography.bodyLarge)
                }
            } else if (notEligible) {
                FilledTonalButton({ if (state.planScopeGranted) onCheckAgain() else onConnect() },
                    Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("checkEligibility"), enabled = !state.isDisconnecting) { Text(stringResource(R.string.connection_check_again)) }
                PlanLearnMore()
            } else if (!onDevice || state.registrationID != null) {
                ChatGPTConnectButton(state, onAgree, onConnect, style = if (connected) ConnectStyle.Outlined else ConnectStyle.Filled)
            }
            if (state.models.isNotEmpty()) ModelPicker(state, onSelectModel)
            if (state.registrationID != null) {
                OutlinedButton(
                    onDisconnect, Modifier.fillMaxWidth().heightIn(min = 48.dp), enabled = !state.isDisconnecting,
                    colors = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.error),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.error.copy(alpha = 0.5f)),
                ) { Text(stringResource(R.string.connection_disconnect)) }
            }
            if (!notEligible) TextButton({ uri.openUri(MivuLinks.USAGE) }, Modifier.heightIn(min = 48.dp)) {
                Icon(painterResource(R.drawable.ic_open_in_new), contentDescription = null, Modifier.size(18.dp))
                Text(stringResource(R.string.manage_usage), Modifier.padding(start = 8.dp))
            }
        }
    }
}

/** iOS inline provider picker: on-device is selectable only once Gemini Nano is ready; the rows below get it there. */
@Composable
private fun ProviderPicker(state: ConnectionState, onChoose: (CoachProvider) -> Unit, onDownload: () -> Unit) {
    val ready = state.nano == NanoStatus.available
    Column(Modifier.selectableGroup()) {
        ProviderOption(stringResource(R.string.connection_option_chatgpt), null, state.provider == CoachProvider.chatGPT, true) { onChoose(CoachProvider.chatGPT) }
        ProviderOption(stringResource(R.string.connection_option_nano), stringResource(R.string.connection_option_nano_note), state.provider == CoachProvider.onDevice, ready) {
            onChoose(CoachProvider.onDevice)
        }
    }
    val progress = state.nanoProgress
    when {
        progress != null -> {
            val label = stringResource(R.string.connection_nano_downloading)
            LinearProgressIndicator({ progress }, Modifier.fillMaxWidth().padding(16.dp).semantics { contentDescription = label })
        }
        state.nano == NanoStatus.downloadable -> {
            TextButton(onDownload, Modifier.padding(horizontal = 8.dp).heightIn(min = 48.dp)) { Text(stringResource(R.string.connection_nano_download)) }
            if (state.nanoFailed) Text(stringResource(R.string.connection_nano_failed), Modifier.padding(horizontal = 16.dp, vertical = 8.dp)
                .semantics { liveRegion = LiveRegionMode.Polite }, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.error)
        }
        state.nano == NanoStatus.preparing || state.nano == NanoStatus.downloading ->
            Text(stringResource(R.string.connection_nano_preparing), Modifier.padding(16.dp), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun ProviderOption(title: String, caption: String?, selected: Boolean, enabled: Boolean, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().heightIn(min = 56.dp).selectable(selected, enabled, Role.RadioButton, onClick = onClick).padding(horizontal = 16.dp, vertical = 8.dp)
            .alpha(if (enabled) 1f else 0.5f),
        horizontalArrangement = Arrangement.spacedBy(16.dp), verticalAlignment = Alignment.CenterVertically,
    ) {
        RadioButton(selected, onClick = null)
        Column {
            Text(title, style = MaterialTheme.typography.bodyLarge)
            caption?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ModelPicker(state: ConnectionState, onSelect: (String) -> Unit) {
    var expanded by remember { mutableStateOf(false) }
    ExposedDropdownMenuBox(expanded, onExpandedChange = { expanded = it }) {
        OutlinedTextField(
            value = state.models.firstOrNull { it.slug == state.selectedModel }?.displayName.orEmpty(),
            onValueChange = {},
            readOnly = true,
            singleLine = true,
            label = { Text(stringResource(R.string.connection_model)) },
            trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded) },
            modifier = Modifier.fillMaxWidth().menuAnchor(ExposedDropdownMenuAnchorType.PrimaryNotEditable),
        )
        ExposedDropdownMenu(expanded, onDismissRequest = { expanded = false }) {
            state.models.forEach { model ->
                DropdownMenuItem(text = { Text(model.displayName) }, onClick = { expanded = false; onSelect(model.slug) },
                    contentPadding = ExposedDropdownMenuDefaults.ItemContentPadding)
            }
        }
    }
}

@Composable
internal fun BackButton(onBack: () -> Unit) {
    IconButton(onBack) { Icon(painterResource(R.drawable.ic_arrow_back), contentDescription = stringResource(R.string.navigate_up)) }
}

@Composable
internal fun GroupHeader(text: String) {
    Text(text, Modifier.padding(start = 4.dp, top = 8.dp).semantics { heading() },
        style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
}

@Composable
internal fun Footnote(text: String) {
    Text(text, Modifier.padding(horizontal = 4.dp), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
}

@Composable
internal fun SettingsRow(
    title: String, @DrawableRes icon: Int, bold: Boolean = false, modifier: Modifier = Modifier, onClick: (() -> Unit)? = null,
    detail: String? = null, trailing: (@Composable () -> Unit)? = null,
) {
    val large = LocalDensity.current.fontScale >= 1.5f
    ListItem(
        headlineContent = { Text(title, fontWeight = if (bold) FontWeight.SemiBold else null) },
        modifier = modifier.then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier).heightIn(min = 56.dp),
        leadingContent = {
            Box(Modifier.size(40.dp).background(MaterialTheme.colorScheme.primaryContainer, CircleShape), contentAlignment = Alignment.Center) {
                Icon(painterResource(icon), contentDescription = null, Modifier.size(20.dp), tint = MaterialTheme.colorScheme.onPrimaryContainer)
            }
        },
        // ListItem measures trailing content first, so at large text the title would wrap letter by letter beside it.
        supportingContent = if (detail == null && !(large && trailing != null)) null else { {
            Column {
                detail?.let { Text(it) }
                if (large) trailing?.invoke()
            }
        } },
        trailingContent = trailing.takeUnless { large },
        colors = ListItemDefaults.colors(containerColor = Color.Transparent),
    )
}

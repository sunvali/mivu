package com.yakov103.mivu.ui.settings

import android.content.Intent
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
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
import androidx.health.connect.client.HealthConnectClient
import androidx.health.connect.client.PermissionController
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.yakov103.mivu.R
import com.yakov103.mivu.health.HealthAvailability
import com.yakov103.mivu.health.HealthConnectReader
import com.yakov103.mivu.health.HealthWorkoutSync
import com.yakov103.mivu.ui.today.WhiteCard
import java.util.UUID
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

/** iOS `HealthSettingsSection`: read workouts, and offer to add their calories to the food budget. Hidden on a phone without Health Connect. */
@Composable
fun HealthSettings(sync: HealthWorkoutSync, profileID: UUID, scope: CoroutineScope) {
    val context = LocalContext.current
    var availability by remember { mutableStateOf(sync.reader.availability()) }
    LifecycleResumeEffect(sync) { availability = sync.reader.availability(); onPauseOrDispose {} } // it may have just been installed
    if (availability == HealthAvailability.Unavailable) return
    val connected = profileID.toString() in sync.connected.collectAsStateWithLifecycle().value
    var asking by rememberSaveable { mutableStateOf(false) }
    var addToBudget by rememberSaveable { mutableStateOf(true) }
    var refused by rememberSaveable { mutableStateOf(false) }
    var failed by rememberSaveable { mutableStateOf(false) }
    val permission = rememberLauncherForActivityResult(PermissionController.createRequestPermissionResultContract()) { granted ->
        asking = false
        refused = !granted.containsAll(HealthConnectReader.PERMISSIONS)
        if (!refused) scope.launch { failed = !sync.connect(profileID, addToBudget) }
    }

    GroupHeader(stringResource(R.string.health_connect))
    WhiteCard {
        if (availability == HealthAvailability.NeedsInstall) {
            SettingsRow(stringResource(R.string.health_install), R.drawable.ic_fitness_center, modifier = Modifier.testTag("healthInstall"),
                onClick = { context.tryStart(Intent(Intent.ACTION_VIEW, Uri.parse(HEALTH_CONNECT_STORE))) }) {
                Icon(painterResource(R.drawable.ic_open_in_new), contentDescription = null, Modifier.size(20.dp))
            }
        } else {
            SettingsRow(stringResource(R.string.health_read), R.drawable.ic_fitness_center, modifier = Modifier.testTag("healthSettingsToggle")
                .toggleable(connected, role = Role.Switch) { on ->
                    refused = false; failed = false
                    if (on) { addToBudget = true; asking = true } else sync.disconnect(profileID)
                }) { Switch(connected, onCheckedChange = null) }
        }
    }
    if (refused) {
        Text(stringResource(R.string.health_refused), Modifier.padding(horizontal = 4.dp).semantics { liveRegion = LiveRegionMode.Polite },
            style = MaterialTheme.typography.bodyMedium)
        TextButton({ context.tryStart(Intent(HealthConnectClient.ACTION_HEALTH_CONNECT_SETTINGS)) },
            Modifier.heightIn(min = 48.dp).testTag("healthOpenSettings"), contentPadding = PaddingValues(horizontal = 4.dp)) { Text(stringResource(R.string.health_open)) }
    }
    if (failed) Text(stringResource(R.string.health_failed), Modifier.padding(horizontal = 4.dp).semantics { liveRegion = LiveRegionMode.Polite },
        style = MaterialTheme.typography.bodyMedium)
    Footnote(stringResource(R.string.health_footer))
    if (connected) Footnote(stringResource(R.string.health_none_yet))
    if (asking) ConnectSheet(addToBudget, { addToBudget = it }, onDismiss = { asking = false }) { permission.launch(HealthConnectReader.PERMISSIONS) }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ConnectSheet(addToBudget: Boolean, onAddToBudget: (Boolean) -> Unit, onDismiss: () -> Unit, onConnect: () -> Unit) {
    ModalBottomSheet(onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(Modifier.verticalScroll(rememberScrollState()).padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(stringResource(R.string.health_read), Modifier.semantics { heading() }, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
            Text(stringResource(R.string.health_what), style = MaterialTheme.typography.bodyLarge)
            Row(Modifier.fillMaxWidth().heightIn(min = 56.dp).toggleable(addToBudget, role = Role.Switch, onValueChange = onAddToBudget).testTag("healthCreditToggle"),
                horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(stringResource(R.string.health_add_to_budget), Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge)
                Switch(addToBudget, onCheckedChange = null)
            }
            Text(stringResource(R.string.health_credit_note), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Button(onConnect, Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("healthConnect")) { Text(stringResource(R.string.health_continue)) }
            TextButton(onDismiss, Modifier.fillMaxWidth().heightIn(min = 48.dp).padding(bottom = 8.dp)) { Text(stringResource(R.string.health_cancel)) }
        }
    }
}

private const val HEALTH_CONNECT_STORE = "https://play.google.com/store/apps/details?id=com.google.android.apps.healthdata"

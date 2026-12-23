package com.yakov103.mivu.ui

import android.view.accessibility.AccessibilityManager
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.yakov103.mivu.R
import com.yakov103.mivu.diary.TimeZoneSwitch
import com.yakov103.mivu.diary.TimeZoneSync
import com.yakov103.mivu.diary.TimeZoneView
import com.yakov103.mivu.locale
import kotlinx.coroutines.delay

/** iOS `timeZoneToast`: "Now on New York time" with "Keep Tel Aviv", for 6 seconds, 10 with a screen reader, or longer when the person asked Android for it. */
@Composable
internal fun TimeZoneToast(notice: TimeZoneSwitch, onKeep: () -> Unit, onShown: () -> Unit, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    LaunchedEffect(notice) {
        val access = context.getSystemService(AccessibilityManager::class.java)
        delay(access.getRecommendedTimeoutMillis(if (access.isTouchExplorationEnabled) 10_000 else 6_000,
            AccessibilityManager.FLAG_CONTENT_TEXT or AccessibilityManager.FLAG_CONTENT_CONTROLS).toLong())
        onShown()
    }
    Surface(modifier.fillMaxWidth().testTag("timeZoneToast"), shape = RoundedCornerShape(28.dp),
        color = MaterialTheme.colorScheme.inverseSurface, contentColor = MaterialTheme.colorScheme.inverseOnSurface, shadowElevation = 6.dp) {
        // One row while both fit; at large text the button goes below.
        FlowRow(Modifier.padding(start = 16.dp, end = 8.dp, top = 4.dp, bottom = 4.dp), horizontalArrangement = Arrangement.SpaceBetween,
            itemVerticalAlignment = Alignment.CenterVertically) {
            Row(Modifier.heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Icon(painterResource(R.drawable.ic_language), contentDescription = null, tint = MaterialTheme.colorScheme.inversePrimary)
                Text(stringResource(R.string.time_zone_now_on, TimeZoneSync.city(notice.to, LocalResources.current.locale)),
                    Modifier.semantics { liveRegion = LiveRegionMode.Polite }, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
            }
            TextButton(onKeep, Modifier.heightIn(min = 48.dp).testTag("timeZoneKeep")) {
                Text(stringResource(R.string.time_zone_keep, TimeZoneSync.city(notice.from, LocalResources.current.locale)), color = MaterialTheme.colorScheme.inversePrimary,
                    fontWeight = FontWeight.SemiBold)
            }
        }
    }
}

/** iOS `pinnedZoneTag`: "Tel Aviv time ›" beside Today's date while the diary's clock differs from the phone's. */
@Composable
internal fun PinnedZoneTag(view: TimeZoneView, onUseDevice: () -> Unit) {
    var choosing by rememberSaveable { mutableStateOf(false) }
    val city = TimeZoneSync.city(view.profileZone, LocalResources.current.locale)
    TextButton({ choosing = true }, Modifier.heightIn(min = 48.dp).testTag("pinnedZoneTag")) {
        Text(stringResource(R.string.time_zone_tag, city), style = MaterialTheme.typography.bodyMedium)
        Icon(painterResource(R.drawable.ic_chevron_right), contentDescription = null, Modifier.size(18.dp))
    }
    if (choosing) AlertDialog(
        onDismissRequest = { choosing = false },
        title = { Text(stringResource(R.string.time_zone_title)) },
        text = { Text(stringResource(R.string.time_zone_stays, city)) },
        confirmButton = {
            TextButton({ choosing = false; onUseDevice() }, Modifier.heightIn(min = 48.dp).testTag("useDeviceZone")) {
                Text(stringResource(R.string.time_zone_use, TimeZoneSync.city(view.deviceZone, LocalResources.current.locale)))
            }
        },
        dismissButton = { TextButton({ choosing = false }, Modifier.heightIn(min = 48.dp)) { Text(stringResource(android.R.string.cancel)) } },
    )
}

package com.yakov103.mivu.ui.settings

import android.icu.util.TimeZone
import androidx.annotation.VisibleForTesting
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.disabled
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.yakov103.mivu.R
import com.yakov103.mivu.diary.TimeZoneMode
import com.yakov103.mivu.diary.TimeZoneSync
import com.yakov103.mivu.diary.TimeZoneView
import com.yakov103.mivu.diary.zoneOrNull
import com.yakov103.mivu.locale
import com.yakov103.mivu.ui.DialogSystemBarIcons
import com.yakov103.mivu.ui.today.WhiteCard
import com.yakov103.mivu.ui.typedTextStyle
import java.text.Collator
import java.time.Instant
import java.util.Locale
import kotlin.math.abs

/** iOS Settings "Time zone": follow the phone, or pick a city to stay on. */
@Composable
internal fun TimeZoneSettings(view: TimeZoneView, onAutomatic: (Boolean) -> Unit, onOpenPicker: () -> Unit) {
    val automatic = view.mode !is TimeZoneMode.Pinned
    GroupHeader(stringResource(R.string.time_zone_title))
    WhiteCard {
        Column {
            SettingsRow(stringResource(R.string.time_zone_automatic), R.drawable.ic_language,
                modifier = Modifier.toggleable(automatic, role = Role.Switch, onValueChange = onAutomatic).testTag("timeZoneAutomatic")) {
                Switch(automatic, onCheckedChange = null)
            }
            SettingsRow(stringResource(R.string.time_zone_title), R.drawable.ic_schedule,
                modifier = Modifier.testTag("timeZoneRow").then(if (automatic) Modifier.alpha(0.6f).semantics { disabled() } else Modifier),
                onClick = onOpenPicker.takeUnless { automatic }) {
                Text(TimeZoneSync.city(view.profileZone, LocalResources.current.locale), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
    Footnote(stringResource(R.string.time_zone_footer))
}

internal data class TimeZoneEntry(val id: String, val city: String, val offset: String)

/** iOS `TimeZoneCatalog`: every city, by name, whose name or zone holds [query]. */
@VisibleForTesting internal fun timeZoneEntries(at: Instant, locale: Locale = Locale.getDefault()): List<TimeZoneEntry> =
    TimeZone.getAvailableIDs(TimeZone.SystemTimeZoneType.CANONICAL_LOCATION, null, null).mapNotNull { id ->
        zoneOrNull(id)?.let { TimeZoneEntry(id, TimeZoneSync.city(id, locale), utcOffset(it.rules.getOffset(at).totalSeconds)) }
    }.sortedWith(compareBy(Collator.getInstance(locale)) { it.city })

internal fun List<TimeZoneEntry>.matching(query: String) = query.trim().let { q -> filter { it.city.contains(q, true) || it.id.contains(q, true) } }

/** "GMT+2", "GMT−5" (a true minus sign), "GMT+5:30". */
internal fun utcOffset(seconds: Int): String {
    val minutes = abs(seconds) / 60
    if (minutes == 0) return "GMT"
    return "GMT" + (if (seconds > 0) "+" else "−") + minutes / 60 + if (minutes % 60 == 0) "" else ":%02d".format(Locale.US, minutes % 60)
}

/** A searchable list of cities; choosing one pins the diary to that zone. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun TimeZonePicker(selected: String?, onChoose: (String) -> Unit, onBack: () -> Unit) {
    var query by rememberSaveable { mutableStateOf("") }
    val locale = LocalResources.current.locale
    val all = remember(locale) { timeZoneEntries(Instant.now(), locale) }
    DialogSystemBarIcons()
    val current = remember(selected) { selected?.let { TimeZone.getCanonicalID(it) ?: it } }
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.time_zone_title), Modifier.semantics { heading() }) },
                navigationIcon = { BackButton(onBack) },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.background),
            )
        },
        containerColor = MaterialTheme.colorScheme.background,
    ) { padding ->
        Column(Modifier.fillMaxSize().padding(padding).consumeWindowInsets(padding).imePadding()) {
            OutlinedTextField(query, { query = it }, Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp).testTag("timeZoneSearch"),
                textStyle = typedTextStyle(), label = { Text(stringResource(R.string.time_zone_search)) }, singleLine = true)
            // Opens at the chosen city; a search starts at its first match.
            val list = key(query) { rememberLazyListState(if (query.isEmpty()) all.indexOfFirst { it.id == current }.coerceAtLeast(0) else 0) }
            LazyColumn(Modifier.fillMaxSize(), list) {
                items(all.matching(query), key = { it.id }) { entry ->
                    ListItem(
                        headlineContent = { Text(entry.city) },
                        supportingContent = { Text(entry.offset) },
                        trailingContent = if (entry.id != current) null else ({
                            Icon(painterResource(R.drawable.ic_check), contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                        }),
                        modifier = Modifier.selectable(entry.id == current, role = Role.RadioButton) { onChoose(entry.id) }.testTag("timeZoneCity"),
                        colors = ListItemDefaults.colors(containerColor = MaterialTheme.colorScheme.background),
                    )
                }
            }
        }
    }
}

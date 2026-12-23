package com.yakov103.mivu.ui.meal

import androidx.annotation.DrawableRes
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.yakov103.mivu.R
import com.yakov103.mivu.diary.FoodCheck
import com.yakov103.mivu.diary.FoodCheck.Level
import com.yakov103.mivu.diary.FoodItem
import com.yakov103.mivu.diary.FoodWatch
import com.yakov103.mivu.diary.shownChecks
import com.yakov103.mivu.ui.theme.MivuTheme

// Port of ios/Mivu/Diary/FoodCheckViews.swift.

/** Each level has its own outlined shape, so the mark stays quiet and never depends on colour alone. */
@get:DrawableRes private val Level.icon get() = when (this) {
    Level.contains -> R.drawable.ic_warning
    Level.may -> R.drawable.ic_help
    Level.notExpected -> R.drawable.ic_check_circle
}
private val Level.tone: Color @Composable get() = when (this) {
    Level.contains -> MaterialTheme.colorScheme.error
    Level.may -> MivuTheme.colors.warning
    Level.notExpected -> MaterialTheme.colorScheme.onSurfaceVariant
}

/** One food check as a quiet caption: a toned icon and plain text. */
@Composable
internal fun FoodCheckMark(check: FoodCheck, modifier: Modifier = Modifier) {
    val label = check.label ?: return
    Row(modifier, horizontalArrangement = Arrangement.spacedBy(5.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(painterResource(check.level.icon), contentDescription = null, Modifier.size(with(LocalDensity.current) { 16.sp.toDp() }), tint = check.level.tone)
        Text(stringResource(label), style = MaterialTheme.typography.labelMedium,
            color = if (check.level == Level.notExpected) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.onSurface)
    }
}

/** What a watched chip switches on, shown where the chips are chosen. Empty without one. */
@Composable
internal fun FoodWatchNote(tags: List<String>) {
    if (FoodWatch.active(tags).isNotEmpty()) Text(stringResource(R.string.food_watch_note), Modifier.testTag("foodWatchNote"),
        style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
}

/** A food's marks as one tap target that opens their reasons. Shows nothing for an unchecked food. */
@Composable
internal fun FoodCheckButton(item: FoodItem, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val checks = item.shownChecks.ifEmpty { return }
    Box(modifier.heightIn(min = 48.dp).clickable(onClickLabel = stringResource(R.string.food_check_open), role = Role.Button, onClick = onClick)
        .testTag("foodCheckMark"), contentAlignment = Alignment.CenterStart) {
        Row(Modifier.background(MivuTheme.colors.summarySurface, CircleShape).padding(horizontal = 12.dp, vertical = 7.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
            checks.forEach { FoodCheckMark(it, Modifier.weight(1f, fill = false)) }
            Icon(painterResource(R.drawable.ic_chevron_right), contentDescription = null, Modifier.size(16.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

/** Why a food got its marks, with two ways to correct them: set the level here, or tell Pip. Failures show in [snackbar]. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun FoodCheckSheet(
    item: FoodItem, saving: Boolean, snackbar: SnackbarHostState, onSet: (FoodCheck, Level) -> Unit, onTellPip: () -> Unit, onDismiss: () -> Unit,
) {
    val secondary = MaterialTheme.colorScheme.onSurfaceVariant
    ModalBottomSheet(onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        SheetColumn {
            SheetTitle(item.name)
            item.shownChecks.forEach { check ->
                Row(Modifier.semantics(mergeDescendants = true) {}, horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Icon(painterResource(check.level.icon), contentDescription = null, tint = check.level.tone)
                    Text(stringResource(check.label!!), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                }
                Text(if (check.confirmed == true) stringResource(R.string.food_check_set_by_you) else check.reason, Modifier.testTag("foodCheckReason"),
                    style = MaterialTheme.typography.bodyLarge)
                Text(stringResource(R.string.food_check_mark_yourself), Modifier.padding(top = 4.dp), style = MaterialTheme.typography.titleSmall, color = secondary)
                Surface(shape = RoundedCornerShape(16.dp), color = MaterialTheme.colorScheme.surface) {
                    Column(Modifier.selectableGroup()) {
                        Level.entries.forEach { level ->
                            if (level != Level.contains) HorizontalDivider(Modifier.padding(horizontal = 16.dp), color = MaterialTheme.colorScheme.outlineVariant)
                            Row(
                                Modifier.fillMaxWidth().heightIn(min = 52.dp)
                                    .selectable(level == check.level, enabled = !saving, role = Role.RadioButton) { if (level == check.level) onDismiss() else onSet(check, level) }
                                    .testTag("foodCheckSet-${level.raw}").padding(horizontal = 16.dp),
                                horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Icon(painterResource(level.icon), contentDescription = null, tint = level.tone)
                                Text(stringResource(check.copy(level = level).label!!), Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge)
                                if (level == check.level) Icon(painterResource(R.drawable.ic_check), contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                            }
                        }
                    }
                }
            }
            Text(stringResource(R.string.food_check_disclaimer), style = MaterialTheme.typography.bodySmall, color = secondary)
            // One row, or two at large text.
            FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, itemVerticalAlignment = Alignment.CenterVertically) {
                FilledTonalButton(onTellPip, Modifier.heightIn(min = 48.dp).testTag("foodCheckTellPip")) {
                    Icon(painterResource(R.drawable.ic_auto_awesome), contentDescription = null, Modifier.size(18.dp))
                    Text(stringResource(R.string.food_check_tell_pip), Modifier.padding(start = 8.dp))
                }
                TextButton(onDismiss, Modifier.heightIn(min = 48.dp)) { Text(stringResource(R.string.done)) }
            }
            SnackbarHost(snackbar)
        }
    }
}

package com.yakov103.mivu.ui.progress

import android.content.res.Resources
import android.text.format.DateFormat
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.yakov103.mivu.R
import com.yakov103.mivu.diary.FoodGroup
import com.yakov103.mivu.diary.GoalRecord
import com.yakov103.mivu.diary.TrackingPlan
import com.yakov103.mivu.locale
import com.yakov103.mivu.ui.CaptureDialog
import com.yakov103.mivu.ui.meal.portionsTitle
import com.yakov103.mivu.ui.meal.sizeTitle
import com.yakov103.mivu.ui.today.isLargeText
import java.text.NumberFormat
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter

/** iOS `GoalEditorView` as an M3 full-screen dialog: the effective date, the daily targets, a weight goal and exercise credit. */
@Composable
fun GoalEditorScreen(model: GoalEditorViewModel, onClose: () -> Unit, onSendPlan: () -> Unit = onClose) {
    LaunchedEffect(model.saved) { if (model.saved) { if (model.sendingPlan) onSendPlan() else onClose() } }
    var picking by rememberSaveable { mutableStateOf(false) }
    val values = model.values
    val editable = model.goalLoaded && !model.saving
    CaptureDialog(
        title = stringResource(R.string.goals), closeTag = "cancelGoals", saveTag = "saveGoals",
        canSave = values.valid && model.goalLoaded && !model.loading, saving = model.saving, dirty = model.dirty,
        discardTitle = stringResource(R.string.goal_discard), discardMessage = null,
        onClose = onClose, onSave = { model.save() }, textSave = true,
    ) {
        EditorSection(stringResource(R.string.goal_effective_date))
        EffectiveDate(values.localDate, enabled = !model.saving) { picking = true }
        EditorNote(stringResource(if (model.loading) R.string.goal_loading_saved else R.string.goal_note_settings))
        model.loadError?.let { LoadError(it, stringResource(R.string.goal_retry_loading), model::loadGoal) }
        History(model)

        EditorSection(stringResource(R.string.tracking_title), Modifier.padding(top = 8.dp))
        Column(Modifier.selectableGroup()) {
            TrackingRow(R.string.tracking_calories, R.string.tracking_calories_detail, "calories", !values.countsPortions, editable) { model.values = model.values.select(TrackingPlan.CALORIES) }
            TrackingRow(R.string.portion_switch_portions, R.string.tracking_portions_detail, "portions", values.countsPortions, editable) { model.values = model.values.select(TrackingPlan.PORTIONS) }
        }

        EditorSection(stringResource(R.string.goal_daily_targets), Modifier.padding(top = 8.dp))
        val positive = stringResource(R.string.goal_positive_or_blank)
        val energy = stringResource(R.string.energy_kcal)
        val field = @Composable { text: String, label: String, tag: String, modifier: Modifier, set: (String) -> Unit ->
            EditorField(text, set, label, tag, modifier, enabled = editable,
                error = positive.takeIf { !validOptional(text) })
        }
        // The gram targets keep their saved values while portions are shown.
        if (values.countsPortions) {
            field(values.kcal, energy, "goalKcal", Modifier.fillMaxWidth()) { v -> model.values = model.values.copy(kcal = v) }
            FoodGroup.entries.forEach { group ->
                val text = values.budget[group].orEmpty()
                EditorField(text, { v -> model.values = model.values.let { it.copy(budget = it.budget + (group to v)) } }, stringResource(group.portionsTitle),
                    "goalPortions-${group.name}", enabled = editable, error = stringResource(R.string.tracking_budget_invalid).takeIf { !GoalEditorValues.validBudget(text) })
            }
        } else {
        FieldPair(
            { field(values.kcal, energy, "goalKcal", it) { v -> model.values = model.values.copy(kcal = v) } },
            { field(values.carbs, stringResource(R.string.carbs_g), "goalCarbs", it) { v -> model.values = model.values.copy(carbs = v) } },
        )
        FieldPair(
            { field(values.protein, stringResource(R.string.protein_g), "goalProtein", it) { v -> model.values = model.values.copy(protein = v) } },
            { field(values.fat, stringResource(R.string.fat_g), "goalFat", it) { v -> model.values = model.values.copy(fat = v) } },
        )
        }
        EditorNote(stringResource(R.string.goal_blank_note))

        if (values.countsPortions) {
            EditorSection(stringResource(R.string.tracking_size_title), Modifier.padding(top = 8.dp))
            FoodGroup.entries.forEach { group ->
                val text = values.sizes[group].orEmpty()
                EditorField(text, { v -> model.values = model.values.let { it.copy(sizes = it.sizes + (group to v)) } }, stringResource(group.sizeTitle),
                    "goalPortionSize-${group.name}", enabled = editable, error = stringResource(R.string.tracking_size_invalid).takeIf { !GoalEditorValues.validSize(text) })
            }
            EditorNote(stringResource(R.string.tracking_size_note))
            FilledTonalButton({ model.save(sendPlan = true) }, Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("sendPlanToPip"),
                enabled = editable && values.valid && !model.loading) {
                Icon(painterResource(R.drawable.ic_auto_awesome), contentDescription = null, Modifier.size(18.dp))
                Text(stringResource(R.string.tracking_send_plan), Modifier.padding(start = 8.dp))
            }
        }

        EditorSection(stringResource(R.string.goal_weight_section), Modifier.padding(top = 8.dp))
        WeightRuler(stringResource(R.string.goal_weight_field), values.weight, { v -> model.values = model.values.copy(weight = v) }, "kg", "goalWeight", 70.0, editable)
        if (!validOptional(values.weight)) Text(positive, Modifier.padding(horizontal = 4.dp).semantics { liveRegion = LiveRegionMode.Polite },
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)

        EditorSection(stringResource(R.string.goal_exercise), Modifier.padding(top = 8.dp))
        Row(
            Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("exerciseCreditEnabled")
                .toggleable(values.exerciseCredit, enabled = editable, role = Role.Switch) { model.values = model.values.copy(exerciseCredit = it) }
                .padding(horizontal = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Text(stringResource(R.string.goal_exercise_credit), Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge)
            Switch(values.exerciseCredit, onCheckedChange = null, enabled = editable)
        }
        EditorNote(stringResource(R.string.goal_exercise_note))
    }

    if (picking) PickDate(values.localDate, onDismiss = { picking = false }) { picking = false; model.requestDate(it) }
    model.pendingDate?.let { date ->
        AlertDialog(
            onDismissRequest = { model.pendingDate = null },
            title = { Text(stringResource(R.string.goal_change_date_title)) },
            text = { Text(stringResource(R.string.goal_change_date_message)) },
            confirmButton = {
                TextButton({ model.loadDate(date) }, Modifier.heightIn(min = 48.dp)) {
                    Text(stringResource(R.string.goal_change_date_confirm), color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = { TextButton({ model.pendingDate = null }, Modifier.heightIn(min = 48.dp)) { Text(stringResource(R.string.keep_editing)) } },
        )
    }
    model.saveError?.let { SaveFailed(stringResource(R.string.goal_save_failed), it) { model.saveError = null } }
}

/** One way of tracking; a later plan is another row. */
@Composable
private fun TrackingRow(title: Int, detail: Int, tag: String, selected: Boolean, enabled: Boolean, onSelect: () -> Unit) {
    Row(Modifier.fillMaxWidth().heightIn(min = 56.dp).testTag("trackingKind-$tag").selectable(selected, enabled = enabled, role = Role.RadioButton, onClick = onSelect)
        .padding(horizontal = 4.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
        RadioButton(selected, onClick = null, enabled = enabled)
        Column(Modifier.weight(1f)) {
            Text(stringResource(title), style = MaterialTheme.typography.bodyLarge)
            Text(stringResource(detail), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

/** Two fields across, as the mockup; one per row at large text so labels keep their width. */
@Composable
private fun FieldPair(first: @Composable (Modifier) -> Unit, second: @Composable (Modifier) -> Unit) {
    if (isLargeText()) { first(Modifier.fillMaxWidth()); second(Modifier.fillMaxWidth()) }
    else Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) { first(Modifier.weight(1f)); second(Modifier.weight(1f)) }
}

/** A read-only field that opens the date picker; spoken as one button with its date. */
@Composable
private fun EffectiveDate(localDate: String, enabled: Boolean, onPick: () -> Unit) {
    val locale = LocalResources.current.locale
    val text = runCatching {
        LocalDate.parse(localDate).format(DateTimeFormatter.ofPattern(DateFormat.getBestDateTimePattern(locale, "yMMMd"), locale))
    }.getOrDefault(localDate)
    val spoken = stringResource(R.string.goal_starting_on_spoken, text)
    val choose = stringResource(R.string.choose_date)
    Box(Modifier.fillMaxWidth()) {
        OutlinedTextField(text, {}, Modifier.fillMaxWidth(), readOnly = true, enabled = enabled, singleLine = true,
            label = { Text(stringResource(R.string.goal_starting_on)) },
            trailingIcon = { Icon(painterResource(R.drawable.ic_calendar), contentDescription = null) })
        Box(Modifier.matchParentSize().testTag("goalDate").clickable(enabled = enabled, onClick = onPick).clearAndSetSemantics {
            contentDescription = spoken
            role = Role.Button
            if (enabled) onClick(choose) { onPick(); true }
        })
    }
}

@Composable
private fun History(model: GoalEditorViewModel) {
    var open by rememberSaveable { mutableStateOf(false) }
    TextButton({ open = !open }, Modifier.heightIn(min = 48.dp).testTag("goalHistory")) {
        Text(stringResource(R.string.goal_history))
        Icon(painterResource(R.drawable.ic_arrow_drop_down), contentDescription = null)
    }
    if (!open) return
    val page = model.history
    when {
        model.historyError != null -> LoadError(model.historyError!!, stringResource(R.string.goal_retry_history)) { model.pageHistory(model.historyBefore) }
        page == null -> EditorNote(stringResource(R.string.goal_loading))
        page.values.isEmpty() -> EditorNote(stringResource(R.string.goal_none))
        else -> Column {
            page.values.sortedByDescending { it.effectiveLocalDate }.forEach { goal ->
                val selected = goal.effectiveLocalDate == model.values.localDate
                ListItem(
                    headlineContent = { Text(stringResource(R.string.goal_effective, goal.effectiveLocalDate)) },
                    supportingContent = { Text(goalHistorySummary(LocalResources.current, goal)) },
                    trailingContent = if (selected) ({ Icon(painterResource(R.drawable.ic_check), contentDescription = stringResource(R.string.goal_selected)) }) else null,
                    modifier = Modifier.heightIn(min = 48.dp).testTag("goalPeriod").semantics { this.selected = selected }
                        .clickable(enabled = !model.saving) { model.requestDate(goal.effectiveLocalDate) },
                    colors = ListItemDefaults.colors(containerColor = MaterialTheme.colorScheme.background),
                )
            }
        }
    }
    if (page?.hasMore == true) TextButton({ model.pageHistory(page.cursor) }, Modifier.heightIn(min = 48.dp)) { Text(stringResource(R.string.goal_older)) }
    if (model.historyBefore != null) TextButton({ model.pageHistory(null) }, Modifier.heightIn(min = 48.dp)) { Text(stringResource(R.string.goal_latest)) }
}

/** iOS `goalHistorySummary`. */
internal fun goalHistorySummary(resources: Resources, goal: GoalRecord): String {
    val number = NumberFormat.getNumberInstance(resources.locale).apply { maximumFractionDigits = 1 }
    val parts = listOf(
        R.string.goal_history_energy to goal.targets.kcal, R.string.manual_carbs_grams to goal.targets.carbs,
        R.string.manual_protein_grams to goal.targets.protein, R.string.manual_fat_grams to goal.targets.fat,
        R.string.goal_history_weight to goal.goalWeightKg,
    ).mapNotNull { (line, value) -> value?.let { resources.getString(line, number.format(it)) } } +
        listOfNotNull(resources.getString(R.string.goal_history_exercise).takeIf { goal.exerciseCreditEnabled })
    return parts.joinToString(" · ").ifEmpty { resources.getString(R.string.goal_history_empty) }
}

/** The M3 date picker; its dates are UTC midnights. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun PickDate(localDate: String, onDismiss: () -> Unit, onChoose: (String) -> Unit) {
    val initial = runCatching { LocalDate.parse(localDate) }.getOrDefault(LocalDate.now())
    val picker = rememberDatePickerState(initialSelectedDateMillis = initial.atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli())
    DatePickerDialog(
        onDismissRequest = onDismiss,
        confirmButton = {
            TextButton(
                { picker.selectedDateMillis?.let { onChoose(Instant.ofEpochMilli(it).atZone(ZoneOffset.UTC).toLocalDate().toString()) } },
                Modifier.testTag("applyGoalDate"), enabled = picker.selectedDateMillis != null,
            ) { Text(stringResource(R.string.ok)) }
        },
        dismissButton = { TextButton(onDismiss) { Text(stringResource(R.string.cancel)) } },
    ) { DatePicker(picker) }
}

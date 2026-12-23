package com.yakov103.mivu.ui.progress

import android.content.res.Resources
import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.yakov103.mivu.R
import com.yakov103.mivu.diary.MealTimePrecision
import com.yakov103.mivu.diary.WorkoutKind
import com.yakov103.mivu.diary.WorkoutSession
import com.yakov103.mivu.locale
import com.yakov103.mivu.ui.CaptureDialog
import com.yakov103.mivu.ui.coach.AskPip
import com.yakov103.mivu.ui.directedBy
import com.yakov103.mivu.ui.today.isLargeText
import java.text.NumberFormat
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle

@get:StringRes internal val WorkoutKind.title get() = when (this) {
    WorkoutKind.strength -> R.string.kind_strength
    WorkoutKind.cardio -> R.string.kind_cardio
    WorkoutKind.other -> R.string.kind_other
}

private val WorkoutKind.tag get() = "workout" + name.replaceFirstChar { it.uppercase() }

/** iOS `setID`: the first exercise's first set has the plain tag; later ones add their indices. */
private fun setTag(prefix: String, exercise: Int, set: Int) = if (exercise == 0) (if (set == 0) prefix else "$prefix$set") else "$prefix${exercise}_$set"

/** iOS `WorkoutEditorView` as an M3 full-screen dialog: kind, duration, exercises with their sets, and an optional estimate. */
@Composable
fun WorkoutEditorScreen(model: WorkoutEditorViewModel, onClose: () -> Unit) {
    LaunchedEffect(model.saved) { if (model.saved) onClose() }
    val form = model.form
    val enabled = model.loaded && !model.saving
    fun edit(next: WorkoutForm) { model.form = next }
    CaptureDialog(
        title = stringResource(if (model.editing) R.string.workout_edit else R.string.add_workout_manually),
        closeTag = "cancelWorkout", saveTag = "saveWorkout",
        canSave = form.valid && model.loaded, saving = model.saving, dirty = model.dirty,
        discardTitle = stringResource(R.string.workout_discard), discardMessage = null,
        onClose = onClose, onSave = model::save, textSave = true,
    ) {
        EditorSection(stringResource(R.string.workout_on_date, model.localDate))
        KindChoice(form.kind, enabled) { edit(form.copy(kind = it)) }
        EditorField(form.duration, { edit(form.copy(duration = it)) }, stringResource(R.string.workout_duration_field), "workoutDuration", enabled = enabled,
            keyboard = KeyboardType.Number,
            error = stringResource(R.string.workout_duration_invalid).takeIf { form.duration.isNotEmpty() && !form.durationValid })

        EditorSection(stringResource(R.string.workout_exercise_details), Modifier.padding(top = 8.dp))
        val large = isLargeText()
        form.exercises.forEachIndexed { e, exercise ->
            fun setExercise(next: WorkoutExerciseFields) = edit(form.copy(exercises = form.exercises.toMutableList().also { it[e] = next }))
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                EditorField(exercise.name, { setExercise(exercise.copy(name = it)) }, stringResource(R.string.workout_exercise), if (e == 0) "workoutExercise" else "workoutExercise$e",
                    enabled = enabled, keyboard = KeyboardType.Text)
                exercise.sets.forEachIndexed { s, set ->
                    fun setSet(next: WorkoutSetFields) = setExercise(exercise.copy(sets = exercise.sets.toMutableList().also { it[s] = next }))
                    val reps = @Composable { m: Modifier ->
                        EditorField(set.repetitions, { setSet(set.copy(repetitions = it)) }, stringResource(R.string.workout_repetitions), setTag("workoutRepetitions", e, s), m,
                            enabled = enabled, keyboard = KeyboardType.Number)
                    }
                    val load = @Composable { m: Modifier ->
                        EditorField(set.load, { setSet(set.copy(load = it)) }, stringResource(R.string.workout_load_field), setTag("workoutLoad", e, s), m,
                            enabled = enabled)
                    }
                    if (large) { reps(Modifier.fillMaxWidth()); load(Modifier.fillMaxWidth()) }
                    else Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) { reps(Modifier.weight(1f)); load(Modifier.weight(1.4f)) }
                    if (exercise.sets.size > 1) {
                        EditorButton(stringResource(R.string.workout_remove_set, s + 1), setTag("removeWorkoutSet", e, s), enabled) {
                            setExercise(exercise.copy(sets = exercise.sets.filterIndexed { i, _ -> i != s }))
                        }
                    }
                }
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    EditorButton(stringResource(R.string.workout_add_set), if (e == 0) "addWorkoutSet" else "addWorkoutSet$e", enabled) {
                        setExercise(exercise.copy(sets = exercise.sets + WorkoutSetFields()))
                    }
                    EditorButton(stringResource(R.string.workout_remove_exercise), "removeWorkoutExercise$e", enabled) {
                        edit(form.copy(exercises = form.exercises.filterIndexed { i, _ -> i != e }))
                    }
                }
                if (!exercise.valid) {
                    ErrorLine(stringResource(R.string.workout_exercise_invalid))
                }
            }
        }
        EditorButton(stringResource(R.string.workout_add_exercise), "addWorkoutExercise", enabled) { edit(form.copy(exercises = form.exercises + WorkoutExerciseFields())) }
        EditorNote(stringResource(R.string.workout_blank_note))

        EditorSection(stringResource(R.string.workout_optional_estimate), Modifier.padding(top = 8.dp))
        EditorField(form.burn, { edit(form.copy(burn = it)) }, stringResource(R.string.workout_burn_field), "workoutBurn", enabled = enabled, last = true,
            error = stringResource(R.string.workout_burn_invalid).takeIf { !validOptionalNonnegative(form.burn) })
        EditorNote(stringResource(R.string.workout_burn_note))
        model.loadError?.let { LoadError(it, stringResource(R.string.workout_reload)) { model.reload() } }
    }
    model.saveError?.let { SaveFailed(stringResource(R.string.workout_save_failed), it) { model.saveError = null } }
}

/** M3 segmented buttons; stacked radio rows from 150% text, where three labels no longer fit across. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun KindChoice(kind: WorkoutKind, enabled: Boolean, onChoose: (WorkoutKind) -> Unit) {
    val kinds = WorkoutKind.entries
    if (LocalDensity.current.fontScale >= 1.5f) {
        Column(Modifier.selectableGroup()) {
            kinds.forEach { option ->
                Row(
                    Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag(option.tag)
                        .selectable(option == kind, enabled = enabled, role = Role.RadioButton) { onChoose(option) },
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    RadioButton(option == kind, onClick = null, enabled = enabled)
                    Text(stringResource(option.title), style = MaterialTheme.typography.bodyLarge)
                }
            }
        }
    } else {
        SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
            kinds.forEachIndexed { i, option ->
                SegmentedButton(option == kind, { onChoose(option) }, SegmentedButtonDefaults.itemShape(i, kinds.size),
                    Modifier.heightIn(min = 48.dp).testTag(option.tag), enabled = enabled) { Text(stringResource(option.title)) }
            }
        }
    }
}

@Composable
private fun EditorButton(text: String, tag: String, enabled: Boolean, onClick: () -> Unit) {
    OutlinedButton(onClick, Modifier.heightIn(min = 48.dp).testTag(tag), enabled = enabled) { Text(text) }
}

@Composable
private fun ErrorLine(text: String) {
    Text(text, Modifier.padding(horizontal = 4.dp).semantics { liveRegion = LiveRegionMode.Polite }, style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.error)
}

/** iOS Ask Pip excerpt: "Strength · 45 min · Fri 23 Oct". */
internal fun workoutExcerpt(resources: Resources, session: WorkoutSession, localDate: String): String = resources.getString(R.string.workout_excerpt,
    resources.getString(session.kind.title), session.durationMinutes, runCatching {
        LocalDate.parse(localDate).format(DateTimeFormatter.ofPattern(resources.getString(R.string.date_weekday_day_month), resources.locale))
    }.getOrDefault(localDate))

/** iOS `WorkoutDetailView`: the session, its exercises, Edit, Delete (after the iOS confirmation) and Ask Pip. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun WorkoutDetailScreen(
    model: WorkoutDetailViewModel,
    onBack: () -> Unit,
    onEdit: (localDate: String, sessionID: java.util.UUID) -> Unit,
    onAskPip: (AskPip) -> Unit,
) {
    LaunchedEffect(model.deleted) { if (model.deleted) onBack() }
    var confirming by rememberSaveable { mutableStateOf(false) }
    val detail = model.detail
    val resources = LocalResources.current
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.workout), Modifier.semantics { heading() }) },
                navigationIcon = { IconButton(onBack) { Icon(painterResource(R.drawable.ic_arrow_back), contentDescription = stringResource(R.string.back)) } },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.background),
            )
        },
        containerColor = MaterialTheme.colorScheme.background,
    ) { padding ->
        Column(
            Modifier.fillMaxSize().padding(padding).verticalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            when {
                detail != null -> {
                    val (session, day) = detail
                    val number = NumberFormat.getNumberInstance(resources.locale)
                    val body = MaterialTheme.typography.bodyLarge
                    Text(stringResource(session.kind.title), style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.SemiBold)
                    Text(pluralStringResource(R.plurals.workout_minutes, session.durationMinutes, session.durationMinutes), style = body)
                    Text(if (session.timePrecision == MealTimePrecision.dateOnly) stringResource(R.string.time_unspecified)
                        else session.performedAt.atZone(ZoneId.of(day.timeZoneID))
                            .format(DateTimeFormatter.ofLocalizedTime(FormatStyle.SHORT).withLocale(resources.locale)), style = body)
                    session.healthSource?.let { Text(stringResource(R.string.health_source, it), style = body) }
                    Text(session.burnLine(resources, number), style = body)
                    model.coveredBy?.let { WorkoutOverlapWarning(session, day.localDate, it, enabled = !model.deleting) { model.delete(session) } }
                    EditorSection(stringResource(R.string.workout_exercises), Modifier.padding(top = 8.dp))
                    if (session.exercises.isEmpty()) Text(stringResource(R.string.workout_no_exercises), style = body)
                    session.exercises.forEach { exercise ->
                        Column(Modifier.semantics(mergeDescendants = true) {}) {
                            Text(exercise.name, style = MaterialTheme.typography.titleMedium.directedBy(exercise.name))
                            exercise.sets.forEachIndexed { i, set ->
                                val load = set.loadKg
                                Text(if (load == null) pluralStringResource(R.plurals.workout_set_bodyweight, set.repetitions, i + 1, set.repetitions)
                                    else pluralStringResource(R.plurals.workout_set_load, set.repetitions, i + 1, set.repetitions, number.format(load)), style = body)
                            }
                        }
                    }
                    if (!session.isFromHealth) Row(Modifier.padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilledTonalButton({ onEdit(day.localDate, session.id) }, Modifier.heightIn(min = 48.dp).testTag("editWorkout"),
                            enabled = !model.deleting) { Text(stringResource(R.string.edit)) }
                        OutlinedButton({ onAskPip(AskPip.Workout(session.id, workoutExcerpt(resources, session, day.localDate))) },
                            Modifier.heightIn(min = 48.dp).testTag("askPipWorkout")) {
                            Icon(painterResource(R.drawable.ic_auto_awesome), contentDescription = null)
                            Text(stringResource(R.string.ask_pip), Modifier.padding(start = 8.dp))
                        }
                    }
                    TextButton({ confirming = true }, Modifier.heightIn(min = 48.dp).testTag("deleteWorkout"), enabled = !model.deleting) {
                        Text(stringResource(R.string.workout_delete), color = MaterialTheme.colorScheme.error)
                    }
                    model.deleteError?.let { ErrorLine(it) }
                    if (confirming) DeleteConfirmation(session, day.localDate, onDismiss = { confirming = false }) {
                        confirming = false; model.delete(session)
                    }
                }
                model.loading -> CircularProgressIndicator(Modifier.align(Alignment.CenterHorizontally).padding(24.dp))
                else -> {
                    Text(model.loadError ?: stringResource(R.string.workout_unavailable), style = MaterialTheme.typography.bodyLarge)
                    TextButton(model::reload, Modifier.heightIn(min = 48.dp)) { Text(stringResource(R.string.workout_reload)) }
                }
            }
        }
    }
}

@Composable
private fun DeleteConfirmation(session: WorkoutSession, date: String, onDismiss: () -> Unit, onDelete: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(stringResource(when (session.kind) {
                WorkoutKind.strength -> R.string.workout_delete_strength_title
                WorkoutKind.cardio -> R.string.workout_delete_cardio_title
                WorkoutKind.other -> R.string.workout_delete_other_title
            }, date))
        },
        text = { Text(stringResource(if (session.isFromHealth) R.string.health_delete_message else R.string.workout_delete_message)) },
        confirmButton = {
            TextButton(onDelete, Modifier.heightIn(min = 48.dp).testTag("confirmDeleteWorkout")) {
                Text(stringResource(R.string.workout_delete), color = MaterialTheme.colorScheme.error)
            }
        },
        dismissButton = { TextButton(onDismiss, Modifier.heightIn(min = 48.dp)) { Text(stringResource(R.string.cancel)) } },
    )
}

/** iOS `WorkoutOverlapWarning`: a hand-entered or Coach workout that an imported one already covers; only the imported one earns calories. [date] names the day in the question. */
@Composable
internal fun WorkoutOverlapWarning(workout: WorkoutSession, date: String, coveredBy: WorkoutSession, enabled: Boolean, onRemove: () -> Unit) {
    val spoken = stringResource(when (workout.kind) {
        WorkoutKind.strength -> R.string.health_overlap_remove_strength
        WorkoutKind.cardio -> R.string.health_overlap_remove_cardio
        WorkoutKind.other -> R.string.health_overlap_remove_other
    })
    var confirming by rememberSaveable { mutableStateOf(false) }
    if (confirming) DeleteConfirmation(workout, date, onDismiss = { confirming = false }) { confirming = false; onRemove() }
    FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, itemVerticalAlignment = Alignment.CenterVertically) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Icon(painterResource(R.drawable.ic_error), contentDescription = null, Modifier.size(18.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(stringResource(R.string.health_overlap, coveredBy.healthSource.orEmpty()), style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        TextButton({ confirming = true }, Modifier.heightIn(min = 48.dp).testTag("workoutOverlapRemove").semantics { contentDescription = spoken }, enabled = enabled) {
            Text(stringResource(R.string.remove))
        }
    }
}

/** iOS `WorkoutDetailPresentation.burnLine`: an imported Health workout reports active calories, not an estimate. */
internal fun WorkoutSession.burnLine(resources: Resources, number: NumberFormat): String = when {
    estimatedBurnKcal == null -> resources.getString(if (isFromHealth) R.string.workout_no_health_calories else R.string.workout_burn_unknown)
    isFromHealth -> resources.getString(R.string.workout_active_calories, number.format(estimatedBurnKcal))
    else -> resources.getString(R.string.workout_estimated_burn, number.format(estimatedBurnKcal))
}

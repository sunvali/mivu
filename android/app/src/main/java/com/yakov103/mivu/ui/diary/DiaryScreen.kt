package com.yakov103.mivu.ui.diary

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.PlainTooltip
import androidx.compose.material3.SelectableDates
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TooltipBox
import androidx.compose.material3.TooltipDefaults
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.material3.rememberTooltipState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.yakov103.mivu.R
import com.yakov103.mivu.diary.WorkoutSession
import com.yakov103.mivu.ui.coach.AskPip
import com.yakov103.mivu.ui.progress.title
import com.yakov103.mivu.ui.theme.MivuTheme
import com.yakov103.mivu.ui.meal.LocalPortions
import com.yakov103.mivu.ui.today.MealCard
import com.yakov103.mivu.ui.today.SavedReceipt
import com.yakov103.mivu.ui.today.WhiteCard
import java.time.LocalDate
import java.time.ZoneOffset
import java.util.UUID
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.pluralStringResource

private val Gutter = 16.dp

/**
 * Port of iOS HistoryView in Material 3 Expressive direction B: a week strip over the selected day's summary, meals and
 * workouts, with manual food, weight and workout entry for that day.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DiaryScreen(
    viewModel: DiaryViewModel,
    onOpenMeal: (UUID) -> Unit,
    onAskPip: (AskPip) -> Unit,
    onEnterNutrition: (dayID: UUID) -> Unit,
    onProfile: () -> Unit,
    onAddWeight: (dayID: UUID) -> Unit = {},
    onAddWorkout: (localDate: String, dayID: UUID) -> Unit = { _, _ -> },
    onOpenWorkout: (UUID) -> Unit = {},
    /** Logging stays at Coach's latest messages, while [onAskPip] goes to the day's conversation. */
    onLogWithPip: (AskPip) -> Unit = onAskPip,
) {
    val state = viewModel.state.collectAsStateWithLifecycle().value
    val snackbar = remember { SnackbarHostState() }
    LaunchedEffect(viewModel) { viewModel.messages.collect { snackbar.showSnackbar(it, withDismissAction = true) } }
    var choosingDate by rememberSaveable { mutableStateOf(false) }
    var addMenu by rememberSaveable { mutableStateOf(false) }

    Column(Modifier.fillMaxSize()) {
        TopAppBar(
            title = {
                Text(stringResource(R.string.diary), Modifier.semantics { heading() }, style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold)
            },
            actions = {
                ToolbarButton(stringResource(R.string.choose_date), R.drawable.ic_calendar, "chooseDiaryDate", enabled = state?.week != null) { choosingDate = true }
                ToolbarButton(stringResource(R.string.ask_pip), R.drawable.ic_auto_awesome, "diaryAskPip", enabled = state != null) {
                    state?.let { onAskPip(AskPip.Day(it.recordedDayID, it.selected.toString())) }
                }
                Box {
                    ToolbarButton(stringResource(R.string.diary_add_to_day), R.drawable.ic_add, "diaryAddMenu", enabled = state?.recordedDayID != null) { addMenu = true }
                    DropdownMenu(addMenu, onDismissRequest = { addMenu = false }, shape = RoundedCornerShape(16.dp)) {
                        // Logging starts with Pip (iOS #186): the recorded day is quoted in Coach.
                        if (!viewModel.sampleMode) DropdownMenuItem(
                            text = { Text(stringResource(R.string.diary_log_with_pip)) },
                            onClick = { addMenu = false; state?.let { onLogWithPip(AskPip.Day(it.recordedDayID, it.selected.toString())) } },
                            leadingIcon = { Icon(painterResource(R.drawable.ic_auto_awesome), contentDescription = null) },
                            modifier = Modifier.testTag("logWithPipForDay"),
                        )
                        DropdownMenuItem(
                            text = { Text(stringResource(R.string.enter_nutrition_manually)) },
                            onClick = { addMenu = false; state?.recordedDayID?.let(onEnterNutrition) },
                            leadingIcon = { Icon(painterResource(R.drawable.ic_numbers), contentDescription = null) },
                            modifier = Modifier.testTag("enterNutritionForDay"),
                        )
                        DropdownMenuItem(
                            text = { Text(stringResource(R.string.add_weight_manually)) },
                            onClick = { addMenu = false; state?.recordedDayID?.let(onAddWeight) },
                            leadingIcon = { Icon(painterResource(R.drawable.ic_monitor_weight), contentDescription = null) },
                            modifier = Modifier.testTag("logWeightForDay"),
                        )
                        DropdownMenuItem(
                            text = { Text(stringResource(R.string.add_workout_manually)) },
                            onClick = { addMenu = false; state?.let { s -> s.recordedDayID?.let { onAddWorkout(s.selected.toString(), it) } } },
                            leadingIcon = { Icon(painterResource(R.drawable.ic_fitness_center), contentDescription = null) },
                            modifier = Modifier.testTag("logWorkoutForDay"),
                        )
                    }
                }
                ToolbarButton(stringResource(R.string.app_profile_and_settings), R.drawable.ic_profile, "profileSettings", onClick = onProfile)
            },
            colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.background),
        )
        Box(Modifier.weight(1f).fillMaxWidth()) {
            // This date's own plan, not today's: a day before the switch to portions stays in grams.
            val portions = state?.details?.firstOrNull().let { LocalPortions.current.copy(plan = it?.goal?.portionPlan, dayID = it?.day?.id) }
            if (state != null) CompositionLocalProvider(LocalPortions provides portions) { DiaryContent(state, viewModel, onOpenMeal, onOpenWorkout) }
            SnackbarHost(snackbar, Modifier.align(Alignment.BottomCenter).padding(horizontal = Gutter))
        }
    }
    if (choosingDate && state != null) {
        ChooseDate(state.selected, state.earliest, state.today, onDismiss = { choosingDate = false }) { date ->
            choosingDate = false
            viewModel.select(date)
        }
    }
}

@Composable
private fun DiaryContent(state: DiaryUiState, viewModel: DiaryViewModel, onOpenMeal: (UUID) -> Unit, onOpenWorkout: (UUID) -> Unit) {
    val receipt = viewModel.receipt.collectAsStateWithLifecycle().value?.takeIf { id -> state.details.any { d -> d.meals.any { it.id == id } } }
    val list = rememberLazyListState()
    val resources = LocalResources.current
    LaunchedEffect(receipt) { if (receipt != null) list.animateScrollToItem(0) }
    LazyColumn(
        Modifier.fillMaxSize(),
        state = list,
        contentPadding = PaddingValues(top = 4.dp, bottom = 16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item(key = "week") {
            WeekStrip(state.selected, state.today, state.earliest, viewModel.firstDay, state.week, state.activeDayID, viewModel::select)
        }
        val padded = Modifier.padding(horizontal = Gutter)
        state.error?.let { error -> item(key = "error") { LoadFailure(error, viewModel::retry, padded) } }
        if (receipt != null) item(key = "receipt") { SavedReceipt(null, { onOpenMeal(receipt) }, padded, "savedDayMealReceipt") }
        when {
            state.error == null && (state.week == null || (state.recordedDayID != null && state.details.isEmpty())) -> item(key = "loading") {
                Box(Modifier.fillMaxWidth().heightIn(min = 120.dp), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
            }
            state.week != null && state.recordedDayID == null -> item(key = "nothing") { NothingLogged(dayTitle(resources, state.selected), padded) }
            // Each of the date's days is whole: its summary, then its own meals and workouts.
            else -> state.details.forEach { detail ->
                val day = detail.day.id
                item(key = "summary-$day") {
                    DaySummaryCard(dayTitle(resources, state.selected), detail, state.activeDayID, { skip -> viewModel.setSkipped(day, skip) }, padded)
                }
                item(key = "mealsHeader-$day") { SectionHeader(stringResource(R.string.meals), padded) }
                if (detail.meals.isEmpty()) item(key = "noMeals-$day") {
                    WhiteCard(padded) {
                        Text(stringResource(R.string.diary_no_meals), Modifier.padding(20.dp), style = MaterialTheme.typography.bodyLarge,
                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
                items(detail.meals, key = { it.id }) { meal ->
                    MealCard(meal, viewModel::photoBytes, { onOpenMeal(meal.id) }, viewModel::deleteMeal, padded.testTag("historyMeal"))
                }
                if (detail.workouts.isNotEmpty()) {
                    item(key = "workoutsHeader-$day") { SectionHeader(stringResource(R.string.workouts), padded) }
                    items(detail.workouts.sortedBy { it.performedAt }, key = { it.id }) { WorkoutRow(it, padded) { onOpenWorkout(it.id) } }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ToolbarButton(label: String, icon: Int, tag: String, enabled: Boolean = true, onClick: () -> Unit) {
    TooltipBox(TooltipDefaults.rememberPlainTooltipPositionProvider(), tooltip = { PlainTooltip { Text(label) } }, state = rememberTooltipState()) {
        IconButton(onClick, Modifier.testTag(tag), enabled = enabled) { Icon(painterResource(icon), contentDescription = label) }
    }
}

@Composable
private fun SectionHeader(text: String, modifier: Modifier) {
    Text(text, modifier.padding(top = 12.dp).semantics { heading() }, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
}

/** A workout; it opens workout detail. */
@Composable
private fun WorkoutRow(workout: WorkoutSession, modifier: Modifier, onClick: () -> Unit) {
    WhiteCard(modifier.testTag("historyWorkout"), onClick = onClick) {
        Row(
            Modifier.heightIn(min = 56.dp).padding(horizontal = 20.dp, vertical = 12.dp).semantics(mergeDescendants = true) {},
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Icon(painterResource(R.drawable.ic_fitness_center), contentDescription = null, tint = MaterialTheme.colorScheme.primary)
            Text(stringResource(workout.kind.title), Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.SemiBold)
            Text(pluralStringResource(R.plurals.diary_workout_minutes, workout.durationMinutes, workout.durationMinutes), style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun NothingLogged(title: String, modifier: Modifier) {
    Surface(modifier.fillMaxWidth(), shape = RoundedCornerShape(28.dp), color = MivuTheme.colors.summarySurface) {
        Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(title, Modifier.semantics { heading() }, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
            Column(
                Modifier.fillMaxWidth().padding(vertical = 24.dp).semantics(mergeDescendants = true) {},
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Icon(painterResource(R.drawable.ic_today), contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                Text(stringResource(R.string.diary_nothing_logged), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                Text(stringResource(R.string.diary_nothing_logged_hint), style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

@Composable
private fun LoadFailure(message: String, onRetry: () -> Unit, modifier: Modifier) {
    WhiteCard(modifier) {
        Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(message, Modifier.semantics { liveRegion = LiveRegionMode.Polite }, style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
            FilledTonalButton(onRetry, Modifier.heightIn(min = 48.dp).testTag("retryDiaryHistory")) { Text(stringResource(R.string.retry)) }
        }
    }
}

/** iOS date sheet: earliest record through today, "Show date" or "Cancel". DatePicker dates are UTC midnights. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ChooseDate(selected: LocalDate, earliest: LocalDate?, today: LocalDate, onDismiss: () -> Unit, onChoose: (LocalDate) -> Unit) {
    fun LocalDate.millis() = atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()
    val first = minOf(earliest ?: today, today)
    val picker = rememberDatePickerState(
        initialSelectedDateMillis = selected.millis(),
        yearRange = first.year..today.year,
        selectableDates = object : SelectableDates {
            override fun isSelectableDate(utcTimeMillis: Long) = utcTimeMillis in first.millis()..today.millis()
            override fun isSelectableYear(year: Int) = year in first.year..today.year
        },
    )
    DatePickerDialog(
        onDismissRequest = onDismiss,
        confirmButton = {
            TextButton(
                onClick = { picker.selectedDateMillis?.let { onChoose(java.time.Instant.ofEpochMilli(it).atZone(ZoneOffset.UTC).toLocalDate()) } },
                modifier = Modifier.testTag("applyDiaryDate"),
                enabled = picker.selectedDateMillis != null,
            ) { Text(stringResource(R.string.show_date)) }
        },
        dismissButton = { TextButton(onDismiss) { Text(stringResource(R.string.cancel)) } },
    ) {
        DatePicker(picker, title = {
            Text(stringResource(R.string.choose_date), Modifier.padding(start = 24.dp, end = 12.dp, top = 16.dp))
        })
    }
}

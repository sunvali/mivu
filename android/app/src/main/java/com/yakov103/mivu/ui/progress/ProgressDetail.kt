package com.yakov103.mivu.ui.progress

import android.content.res.Resources
import androidx.annotation.StringRes
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.yakov103.mivu.R
import com.yakov103.mivu.coach.CoachWeightReference
import com.yakov103.mivu.diary.DayStatus
import com.yakov103.mivu.diary.DiaryDatabase
import com.yakov103.mivu.diary.DiaryRepository
import com.yakov103.mivu.diary.FoodExposure
import com.yakov103.mivu.diary.RecordPage
import com.yakov103.mivu.diary.TopFood
import com.yakov103.mivu.diary.WeightEntry
import com.yakov103.mivu.diary.WorkoutSession
import com.yakov103.mivu.diary.deleteWeight
import com.yakov103.mivu.diary.diaryDateLabel
import com.yakov103.mivu.diary.hasDays
import com.yakov103.mivu.diary.progressRange
import com.yakov103.mivu.diary.shownUnit
import com.yakov103.mivu.diary.topFoods
import com.yakov103.mivu.diary.weightHistory
import com.yakov103.mivu.diary.workoutHistory
import com.yakov103.mivu.locale
import com.yakov103.mivu.progress.ProgressInsights
import com.yakov103.mivu.progress.ProgressRange
import com.yakov103.mivu.progress.ProgressSnapshot
import com.yakov103.mivu.progress.kcal
import com.yakov103.mivu.ui.coach.AskPip
import com.yakov103.mivu.ui.directedBy
import com.yakov103.mivu.ui.meal.FoodCheckMark
import com.yakov103.mivu.ui.today.isLargeText
import com.yakov103.mivu.ui.today.tabular
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.NumberFormat
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.UUID

enum class ProgressDetailKind(@get:StringRes val title: Int) {
    Calendar(R.string.progress_calendar), Calories(R.string.calories), Burn(R.string.progress_estimated_burn), TopFoods(R.string.progress_top_foods),
    Macros(R.string.progress_macros), Weight(R.string.weight), Workouts(R.string.workouts), Gluten(R.string.exposure_title),
}

/** One loaded window of a detail screen: the range ending [end], and whether the diary has older days. */
class DetailWindow(val end: String, val today: String, val snapshot: ProgressSnapshot, val foods: List<TopFood>, val hasEarlier: Boolean,
    val latestWeight: CoachWeightReference?, val exposures: List<FoodExposure> = emptyList())

/** A ledger page with each record's day label (iOS `weightDates` / `workoutDates`). */
class Ledger<T>(val page: RecordPage<T>, val dates: Map<UUID, String>)

/**
 * iOS `ProgressDetail` plus the weight ledger and workout list: the range's window paged back a whole window at a time
 * until [hasDays] says the diary has nothing older, and 30-record ledger pages. Everything reloads on diary changes.
 */
class ProgressDetailViewModel(private val repository: DiaryRepository, private val profileID: UUID, val kind: ProgressDetailKind,
    val range: ProgressRange) : ViewModel() {
    /** Null follows today; otherwise the window's last date. */
    private var endingOn by mutableStateOf<String?>(null)
    var window by mutableStateOf<DetailWindow?>(null); private set
    var windowError by mutableStateOf<String?>(null); private set
    var weights by mutableStateOf<Ledger<WeightEntry>?>(null); private set
    var workouts by mutableStateOf<Ledger<WorkoutSession>?>(null); private set
    var ledgerError by mutableStateOf<String?>(null); private set
    /** Null for the newest page; otherwise the cursor the shown page starts after. */
    var before by mutableStateOf<Long?>(null); private set
    private var loads: Job? = null

    init {
        reload()
        viewModelScope.launch { repository.changes.collect { reload() } }
    }

    /** The window being asked for has loaded; another one shows loading, never stale numbers. */
    val loadedWindow: DetailWindow? get() = window?.takeIf { it.end == (endingOn ?: it.today) }

    fun earlier() { window?.let { shown -> endingOn = shift(shown.end, -range.days); reload() } }
    fun later() { window?.let { shown -> endingOn = minOf(shown.today, shift(shown.end, range.days)).takeIf { it != shown.today }; reload() } }
    fun older() { (weights?.page ?: workouts?.page)?.cursor?.let { before = it; reload() } }
    fun latest() { before = null; reload() }

    /** Reads on IO but publishes on main: a write from IO while the screen's first composition is still open would be lost. */
    fun reload() {
        loads?.cancel()
        val (endingOn, before) = endingOn to before
        loads = viewModelScope.launch {
            if (kind != ProgressDetailKind.Workouts) try {
                window = withContext(Dispatchers.IO) { loadWindow(endingOn) }
                windowError = null
            } catch (e: CancellationException) { throw e } catch (_: Exception) { windowError = string(R.string.progress_range_load_failed) }
            try {
                when (kind) {
                    ProgressDetailKind.Weight -> weights = withContext(Dispatchers.IO) {
                        val db = repository.database(profileID)
                        db.weightHistory(before).let { p -> Ledger(p, p.values.associate { it.id to label(db, it.dayID, it.measuredAt) }) }
                    }
                    ProgressDetailKind.Workouts -> workouts = withContext(Dispatchers.IO) {
                        val db = repository.database(profileID)
                        db.workoutHistory(before).let { p -> Ledger(p, p.values.associate { it.id to label(db, it.dayID, it.performedAt) }) }
                    }
                    else -> Unit
                }
                ledgerError = null
            } catch (e: CancellationException) { throw e } catch (_: Exception) {
                ledgerError = string(if (kind == ProgressDetailKind.Weight) R.string.weight_load_failed else R.string.workout_list_load_failed)
            }
        }
    }

    private fun loadWindow(endingOn: String?): DetailWindow {
        val db = repository.database(profileID)
        val (zone, today) = progressToday(db)
        val end = endingOn ?: today
        val progress = db.progressRange(end, ProgressSnapshot.loadDays(range), includeDailyReports = true)
        val start = ProgressSnapshot.rangeStart(progress, range)
        return DetailWindow(end, today, ProgressSnapshot(progress, range, zone, today),
            if (kind == ProgressDetailKind.TopFoods) db.topFoods(start, progress.endLocalDate, 200) else emptyList(),
            db.hasDays(start), progress.latestWeight, progress.exposuresIn(range))
    }

    private fun label(db: DiaryDatabase, dayID: UUID?, at: java.time.Instant) =
        dayID?.let { id -> db.read { it.day(id) }?.localDate } ?: diaryDateLabel(at, db.head().profile.timeZoneID)

    /** Deletes one weigh-in at the revision on screen; a stale or failed delete says so and keeps the ledger. */
    fun delete(entry: WeightEntry) {
        viewModelScope.launch(Dispatchers.IO) {
            try { repository.database(profileID).deleteWeight(entry.id, entry.revision) }
            catch (e: CancellationException) { throw e } catch (_: Exception) { ledgerError = string(R.string.weight_delete_failed) }
        }
    }

    private fun string(id: Int) = repository.context.resources.getString(id)

    private fun shift(date: String, days: Int) = LocalDate.parse(date).plusDays(days.toLong()).toString()
}

private fun format(resources: Resources, date: String, pattern: Int) = runCatching {
    LocalDate.parse(date).format(DateTimeFormatter.ofPattern(resources.getString(pattern), resources.locale))
}.getOrDefault(date)

private fun number(resources: Resources, value: Double) = NumberFormat.getNumberInstance(resources.locale).format(value)

/** iOS `weightPrompt`: "Weight · 72.5 kg · Fri 23 Oct". */
internal fun weightExcerpt(resources: Resources, entry: WeightEntry, localDate: String): String = resources.getString(R.string.weight_excerpt,
    number(resources, entry.value), resources.shownUnit(entry.unit), format(resources, localDate, R.string.date_weekday_day_month))

/** A detail screen: the card's chart at full width over a window you page by range (buttons or a horizontal swipe). */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ProgressDetailScreen(
    model: ProgressDetailViewModel,
    onBack: () -> Unit,
    onEditWeight: (UUID) -> Unit,
    onAddWeight: () -> Unit,
    onAddWorkout: (localDate: String) -> Unit,
    onOpenWorkout: (UUID) -> Unit,
    onAskPip: (AskPip) -> Unit,
) {
    val resources = LocalResources.current
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(model.kind.title), Modifier.semantics { heading() }) },
                navigationIcon = {
                    IconButton(onBack, Modifier.testTag("progressDetailBack")) { Icon(painterResource(R.drawable.ic_arrow_back), contentDescription = stringResource(R.string.back)) }
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.background),
            )
        },
        containerColor = MaterialTheme.colorScheme.background,
    ) { padding ->
        LazyColumn(
            Modifier.fillMaxSize().padding(padding).testTag("progressDetailList"),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            if (model.kind == ProgressDetailKind.Workouts) {
                workoutList(model, onAddWorkout, onOpenWorkout, onAskPip)
                return@LazyColumn
            }
            item(key = "pager") { Pager(model) }
            val window = model.loadedWindow
            when {
                window != null -> content(resources, model, window, onEditWeight, onAddWeight, onAskPip)
                model.windowError != null -> item(key = "error") {
                    Column {
                        Text(model.windowError!!, color = MaterialTheme.colorScheme.error)
                        TextButton(model::reload, Modifier.heightIn(min = 48.dp)) { Text(stringResource(R.string.retry)) }
                    }
                }
                else -> item(key = "loading") { CircularProgressIndicator(Modifier.padding(24.dp)) }
            }
        }
    }
}

/** iOS's Earlier / dates / Later row; Earlier stops at the diary's first day. */
@Composable
private fun Pager(model: ProgressDetailViewModel) {
    val window = model.loadedWindow
    val shown = model.window
    val resources = LocalResources.current
    val dates = shown?.let {
        val start = LocalDate.parse(it.end).minusDays(model.range.days - 1L).toString()
        val startPattern = if (start.take(4) == it.end.take(4)) R.string.date_month_day else R.string.date_month_day_year
        "${format(resources, start, startPattern)} – ${format(resources, it.end, R.string.date_month_day_year)}"
    }.orEmpty()
    val title = @Composable { m: Modifier ->
        Text(dates, m, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold,
            color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = androidx.compose.ui.text.style.TextAlign.Center)
    }
    val large = isLargeText()
    Column(Modifier.fillMaxWidth()) {
        // Between the two buttons large text would have a letter's width.
        if (large) title(Modifier.fillMaxWidth())
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            TextButton(model::earlier, Modifier.heightIn(min = 48.dp).testTag("progressDetailEarlier"), enabled = window?.hasEarlier == true) {
                Icon(painterResource(R.drawable.ic_chevron_left), contentDescription = null)
                Text(stringResource(R.string.progress_earlier))
            }
            if (large) Spacer(Modifier.weight(1f)) else title(Modifier.weight(1f))
            TextButton(model::later, Modifier.heightIn(min = 48.dp).testTag("progressDetailLater"), enabled = window != null && window.end < window.today) {
                Text(stringResource(R.string.progress_later))
                Icon(painterResource(R.drawable.ic_chevron_right), contentDescription = null)
            }
        }
    }
}

/** A horizontal swipe on a chart pages by one window: right for earlier, left for later. */
private fun Modifier.swipePaging(model: ProgressDetailViewModel) = pointerInput(model) {
    var dx = 0f
    detectHorizontalDragGestures(onDragStart = { dx = 0f }, onDragEnd = {
        val window = model.loadedWindow
        if (dx > 80.dp.toPx() && window?.hasEarlier == true) model.earlier()
        else if (dx < -80.dp.toPx() && window != null && window.end < window.today) model.later()
    }) { _, amount -> dx += amount }
}

private fun LazyListScope.content(
    resources: Resources, model: ProgressDetailViewModel, window: DetailWindow, onEditWeight: (UUID) -> Unit, onAddWeight: () -> Unit, onAskPip: (AskPip) -> Unit,
) {
    val snapshot = window.snapshot
    when (model.kind) {
        ProgressDetailKind.Calories -> {
            item(key = "chart") {
                var selected by remember(window) { mutableStateOf<Int?>(null) }
                Column(Modifier.swipePaging(model)) { CaloriesCard(snapshot, selected) { selected = it } }
            }
            item(key = "daysTitle") { SectionTitle(stringResource(R.string.progress_days)) }
            items(snapshot.days.reversed(), key = { it.localDate }) { day ->
                val resources = LocalResources.current
                DayRow(dayTitle(resources, day), ProgressInsights.plainResult(resources, day), ProgressInsights.band(day), day.isTravelDay == true)
            }
        }
        ProgressDetailKind.Macros -> {
            item(key = "card") { MacrosCard(snapshot, null, large = false) }
            val goal = snapshot.goal?.targets
            val a = snapshot.averages
            items(listOf(Triple(R.string.protein, a.protein, goal?.protein), Triple(R.string.carbs, a.carbs, goal?.carbs),
                Triple(R.string.fat, a.fat, goal?.fat)), key = { it.first }) {
                DayRow(stringResource(it.first), ProgressInsights.plainMacro(LocalResources.current, it.second, it.third))
            }
            item(key = "footer") { Footnote(stringResource(R.string.progress_averages_note)) }
        }
        ProgressDetailKind.Calendar -> {
            items(ProgressInsights.calendarRows(resources, snapshot.days, snapshot.range), key = { it.title }) { CalendarRowView(it) }
            item(key = "footer") { Footnote(stringResource(R.string.progress_calendar_key)) }
        }
        ProgressDetailKind.Burn -> {
            item(key = "card") { BurnCard(snapshot) }
            item(key = "howTitle") { SectionTitle(stringResource(R.string.progress_burn_how)) }
            val complete = snapshot.loadedDays.filter { it.status == DayStatus.Closed }.mapNotNull { it.foodTotals?.kcal }
            item(key = "complete") { DayRow(stringResource(R.string.progress_complete_days), complete.size.toString()) }
            item(key = "intake") {
                DayRow(stringResource(R.string.progress_average_intake), if (complete.isEmpty()) "—" else kcal(LocalResources.current, complete.average()))
            }
            item(key = "weighIns") { DayRow(stringResource(R.string.progress_weigh_ins), snapshot.loadedTrend.size.toString()) }
            ProgressInsights.slopePerDay(snapshot.loadedTrend)?.let { slope ->
                item(key = "change") {
                    val format = NumberFormat.getNumberInstance(LocalResources.current.locale).apply { minimumFractionDigits = 2; maximumFractionDigits = 2 }
                    DayRow(stringResource(R.string.weight_change_title), stringResource(R.string.kg_a_week, stringResource(R.string.signed_figure, format.format(slope * 7))))
                }
            }
            item(key = "footer") { Footnote(stringResource(R.string.progress_burn_formula)) }
        }
        ProgressDetailKind.TopFoods -> {
            if (window.foods.isEmpty()) item(key = "empty") { ProgressPlaceholder(R.drawable.ic_restaurant, stringResource(R.string.progress_no_top_foods)) }
            items(window.foods.withIndex().toList(), key = { it.index }) { (_, food) ->
                val energy = kcal(LocalResources.current, food.kcal)
                DayRow(food.name, if (food.count == 1) stringResource(R.string.progress_food_once, energy)
                    else pluralStringResource(R.plurals.progress_food_times, food.count, food.count, energy))
            }
            item(key = "footer") { Footnote(stringResource(R.string.progress_top_foods_note)) }
        }
        ProgressDetailKind.Gluten -> {
            if (window.exposures.isEmpty()) item(key = "empty") { ProgressPlaceholder(R.drawable.ic_restaurant, stringResource(R.string.exposure_empty)) }
            window.exposures.groupBy { it.localDate }.forEach { (date, foods) ->
                item(key = date) { SectionTitle(format(LocalResources.current, date, R.string.date_weekday_day_month)) }
                items(foods.withIndex().toList(), key = { "$date-${it.index}" }) { (_, food) ->
                    Column(Modifier.fillMaxWidth().heightIn(min = 48.dp).padding(vertical = 6.dp).semantics(mergeDescendants = true) {}, Arrangement.spacedBy(4.dp, Alignment.CenterVertically)) {
                        Text(food.name, style = MaterialTheme.typography.bodyLarge.directedBy(food.name))
                        FoodCheckMark(food.check)
                    }
                }
            }
            item(key = "footer") { Footnote(stringResource(R.string.exposure_footer)) }
        }
        ProgressDetailKind.Weight -> weightDetail(resources, model, window, onEditWeight, onAddWeight, onAskPip)
        ProgressDetailKind.Workouts -> Unit
    }
}

@Composable
private fun Footnote(text: String) =
    Text(text, Modifier.padding(top = 4.dp), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)

/** iOS `weightDetail`: the latest measurement, the window's weigh-ins with a spoken summary, then the measurement ledger. */
private fun LazyListScope.weightDetail(
    resources: Resources, model: ProgressDetailViewModel, window: DetailWindow, onEditWeight: (UUID) -> Unit, onAddWeight: () -> Unit, onAskPip: (AskPip) -> Unit,
) {
    window.latestWeight?.let { latest ->
        item(key = "latest") {
            ProgressCard(color = com.yakov103.mivu.ui.theme.MivuTheme.colors.summarySurface) {
                Column(Modifier.semantics(mergeDescendants = true) {}) {
                    Text(stringResource(R.string.weight_latest), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Text(stringResource(R.string.amount_unit, number(resources, latest.record.value), resources.shownUnit(latest.record.unit)), style = MaterialTheme.typography.displaySmall.tabular(),
                        fontWeight = FontWeight.SemiBold, color = com.yakov103.mivu.ui.theme.MivuTheme.colors.protein)
                    Text(latest.localDate, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
    }
    item(key = "chart") {
        // iOS `weights`: one kilogram value per measured date in the window.
        val weights = window.snapshot.let { s -> s.loadedTrend.filter { it.localDate >= (s.days.firstOrNull()?.localDate ?: "") } }
        var selected by remember(window) { mutableStateOf<Int?>(null) }
        ProgressCard(Modifier.swipePaging(model)) {
            Text(stringResource(R.string.weight_measurements, stringResource(model.range.title)), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
            if (weights.isEmpty()) Text(stringResource(R.string.weight_insufficient))
            else {
                TrendChart(weights.map { it.localDate to it.raw }, weightChartSummary(resources, weights.map { it.localDate to it.raw }, window.snapshot), 180.dp,
                    Modifier.testTag("weightChart"), selected = selected, onSelect = { selected = it })
                if (weights.size < 2) Text(stringResource(R.string.weight_one_measurement))
                selected?.let { weights.getOrNull(it) }?.let {
                    Text(stringResource(R.string.weight_selected, it.localDate, oneDecimal(resources, it.raw)), Modifier.testTag("selectedWeight"))
                }
            }
        }
    }
    ledgerSection(model, R.string.weight_ledger, R.string.weight_older, R.string.weight_newest, R.string.weight_retry_measurements,
        model.weights?.page?.values?.sortedByDescending { it.measuredAt }.orEmpty(), key = { it.id }) { entry ->
        val date = model.weights?.dates?.get(entry.id).orEmpty()
        WeightRow(entry, date, onEdit = { onEditWeight(entry.id) }, onAskPip = { onAskPip(AskPip.Weight(entry.id, weightExcerpt(resources, entry, date))) },
            onDelete = { model.delete(entry) })
    }
    item(key = "addWeight") {
        OutlinedButton(onAddWeight, Modifier.heightIn(min = 48.dp).testTag("logWeight")) {
            Icon(painterResource(R.drawable.ic_add), contentDescription = null)
            Text(stringResource(R.string.add_weight_manually), Modifier.padding(start = 8.dp))
        }
    }
}

/** iOS `weightSummary`: the count, seven-day average and change, then every measured date. */
private fun weightChartSummary(resources: Resources, points: List<Pair<String, Double>>, snapshot: ProgressSnapshot): String {
    val samples = points.joinToString("; ") { resources.getString(R.string.weight_sample, it.first, oneDecimal(resources, it.second)) }
    val trend = snapshot.loadedTrend
    val last = trend.lastOrNull()
    val change = last?.let { l -> trend.lastOrNull { ProgressInsights.days(it.localDate, l.localDate) >= 7 }?.let { l.trend - it.trend } }
    return listOf(
        resources.getQuantityString(R.plurals.weight_chart_dates, points.size, points.size),
        last?.let { resources.getString(R.string.weight_chart_trend, oneDecimal(resources, it.trend), it.localDate) }
            ?: resources.getString(R.string.weight_chart_no_trend),
        change?.let { resources.getString(R.string.weight_chart_change, oneDecimal(resources, it)) } ?: resources.getString(R.string.weight_chart_no_change),
        samples,
    ).joinToString(" ")
}

private fun <T> LazyListScope.ledgerSection(
    model: ProgressDetailViewModel, @StringRes title: Int, @StringRes older: Int, @StringRes latest: Int, @StringRes retry: Int, rows: List<T>, key: (T) -> Any,
    row: @Composable (T) -> Unit,
) {
    item(key = "ledgerTitle") { SectionTitle(stringResource(title)) }
    model.ledgerError?.let { message ->
        item(key = "ledgerError") {
            Column {
                Text(message, color = MaterialTheme.colorScheme.error)
                TextButton(model::reload, Modifier.heightIn(min = 48.dp)) { Text(stringResource(retry)) }
            }
        }
    }
    items(rows, key = key) { row(it) }
    val page = model.weights?.page ?: model.workouts?.page
    if (page?.hasMore == true) item(key = "older") { TextButton(model::older, Modifier.heightIn(min = 48.dp)) { Text(stringResource(older)) } }
    if (model.before != null) item(key = "latest") { TextButton(model::latest, Modifier.heightIn(min = 48.dp)) { Text(stringResource(latest)) } }
}

/** A weigh-in: tap to edit; Ask Pip and Delete beside it, and as TalkBack actions on the row. */
@Composable
private fun WeightRow(entry: WeightEntry, date: String, onEdit: () -> Unit, onAskPip: () -> Unit, onDelete: () -> Unit) {
    var confirming by rememberSaveable { mutableStateOf(false) }
    val resources = LocalResources.current
    val editLabel = stringResource(R.string.weight_edit)
    val askLabel = stringResource(R.string.ask_pip)
    val deleteLabel = stringResource(R.string.weight_delete)
    Row(verticalAlignment = Alignment.CenterVertically) {
        Row(
            Modifier.weight(1f).heightIn(min = 48.dp).clickable(onClickLabel = editLabel, onClick = onEdit).testTag("editWeight")
                .semantics(mergeDescendants = true) {
                    customActions = listOf(CustomAccessibilityAction(askLabel) { onAskPip(); true },
                        CustomAccessibilityAction(deleteLabel) { confirming = true; true })
                },
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(date, Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge)
            Text(stringResource(R.string.amount_unit, number(resources, entry.value), resources.shownUnit(entry.unit)), style = MaterialTheme.typography.bodyLarge.tabular())
        }
        IconButton(onAskPip, Modifier.testTag("askPipWeight")) { Icon(painterResource(R.drawable.ic_auto_awesome), contentDescription = askLabel) }
        IconButton({ confirming = true }, Modifier.testTag("deleteWeight")) { Icon(painterResource(R.drawable.ic_delete), contentDescription = deleteLabel) }
    }
    if (confirming) AlertDialog(
        onDismissRequest = { confirming = false },
        title = { Text(stringResource(R.string.weight_delete_title, date)) },
        text = { Text(stringResource(R.string.weight_delete_message)) },
        confirmButton = {
            TextButton({ confirming = false; onDelete() }, Modifier.heightIn(min = 48.dp)) { Text(deleteLabel, color = MaterialTheme.colorScheme.error) }
        },
        dismissButton = { TextButton({ confirming = false }, Modifier.heightIn(min = 48.dp)) { Text(stringResource(R.string.cancel)) } },
    )
}

/** iOS `workoutList`: add, then every workout newest first (opens its detail; Ask Pip beside it), paged by 30. */
private fun LazyListScope.workoutList(model: ProgressDetailViewModel, onAdd: (String) -> Unit, onOpen: (UUID) -> Unit, onAskPip: (AskPip) -> Unit) {
    item(key = "add") {
        OutlinedButton({ onAdd(model.window?.today ?: LocalDate.now().toString()) }, Modifier.heightIn(min = 48.dp).testTag("logWorkout")) {
            Icon(painterResource(R.drawable.ic_add), contentDescription = null)
            Text(stringResource(R.string.add_workout_manually), Modifier.padding(start = 8.dp))
        }
    }
    val ledger = model.workouts
    if (ledger == null && model.ledgerError == null) item(key = "loading") { CircularProgressIndicator(Modifier.padding(24.dp)) }
    if (ledger != null && ledger.page.values.isEmpty()) item(key = "empty") {
        Text(stringResource(R.string.workout_none), color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
    ledgerSection(model, R.string.workouts, R.string.workout_older, R.string.workout_latest, R.string.workout_retry_list,
        ledger?.page?.values?.sortedByDescending { it.performedAt }.orEmpty(), key = { it.id }) { session ->
        val date = ledger?.dates?.get(session.id).orEmpty()
        val resources = LocalResources.current
        val askLabel = stringResource(R.string.ask_pip)
        val ask = { onAskPip(AskPip.Workout(session.id, workoutExcerpt(resources, session, date))) }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(
                Modifier.weight(1f).heightIn(min = 48.dp).clickable { onOpen(session.id) }.testTag("workoutRow")
                    .semantics(mergeDescendants = true) { if (!session.isFromHealth) customActions = listOf(CustomAccessibilityAction(askLabel) { ask(); true }) },
                verticalArrangement = Arrangement.Center,
            ) {
                Text(stringResource(session.kind.title), style = MaterialTheme.typography.titleMedium)
                Text(pluralStringResource(R.plurals.workout_date_minutes, session.durationMinutes, date, session.durationMinutes), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                session.healthSource?.let {
                    Text(stringResource(R.string.health_source, it), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            // Health workouts never go to Coach, so they offer no Ask Pip.
            if (!session.isFromHealth) IconButton(ask, Modifier.testTag("askPipWorkout")) { Icon(painterResource(R.drawable.ic_auto_awesome), contentDescription = askLabel) }
        }
    }
}

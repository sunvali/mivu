package com.yakov103.mivu.progress

import android.content.res.Resources
import androidx.annotation.StringRes
import com.yakov103.mivu.R
import com.yakov103.mivu.coach.CoachDailyProgress
import com.yakov103.mivu.coach.CoachProgress
import com.yakov103.mivu.coach.CoachWeightReference
import com.yakov103.mivu.diary.DayStatus
import com.yakov103.mivu.diary.GoalRecord
import com.yakov103.mivu.diary.NutritionTotals
import com.yakov103.mivu.diary.NutritionValues
import com.yakov103.mivu.locale
import java.text.NumberFormat
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit
import java.time.temporal.TemporalAdjusters
import kotlin.math.abs
import kotlin.math.pow

// Port of ios/Mivu/Progress/ProgressInsights.swift and ProgressSnapshot (ProgressCards.swift:5). Pure Kotlin: colors and
// symbols stay with the UI. Dates are local-date labels, so buckets and rows need no zone; weeks start on Monday.

/** How far a day's energy landed from that day's own target; over and under share a band. */
enum class ProgressBand(@get:StringRes val title: Int, /** The band inside a sentence. */ @get:StringRes val spoken: Int) {
    Near(R.string.progress_band_near, R.string.progress_band_near_inline), BitOff(R.string.progress_band_bit_off, R.string.progress_band_bit_off_inline),
    Off(R.string.progress_band_off, R.string.progress_band_off_inline), FarOff(R.string.progress_band_far_off, R.string.progress_band_far_off_inline);

    companion object {
        fun of(kcal: Double?, target: Double?): ProgressBand? {
            if (kcal == null || target == null || target <= 0) return null
            // Multiply before dividing so the 10/20/35% edges stay exact.
            val percent = abs(kcal - target) * 100 / target
            return if (percent <= 10) Near else if (percent <= 20) BitOff else if (percent <= 35) Off else FarOff
        }
    }
}

enum class ProgressRange(val days: Int, @get:StringRes val title: Int) {
    Week(7, R.string.progress_range_week), Month(30, R.string.progress_range_month), Quarter(91, R.string.progress_range_quarter),
    Year(365, R.string.progress_range_year)
}

/** One bar of a range chart: a day for Week and Month, a Monday week for 3M, a month for Year. */
data class ProgressBucket(
    val start: LocalDate,
    val averageKcal: Double?,
    val averageTarget: Double?,
    val band: ProgressBand?,
    val loggedDays: Int,
    /** False when the value comes only from partial or pending days: drawn lighter, never banded. */
    val complete: Boolean = true,
)

sealed interface ProgressCalendarDot {
    object Outside : ProgressCalendarDot
    object NoLog : ProgressCalendarDot
    data class Logged(val band: ProgressBand?) : ProgressCalendarDot
}

/** A calendar line: a Monday week of seven dots (Week, Month) or a month's logged share (3M, Year). */
data class ProgressCalendarRow(val title: String, val dots: List<ProgressCalendarDot>?, val logged: Int, val total: Int)

/** One weigh-in in kilograms with its smoothed trend. */
data class TrendPoint(val localDate: String, val raw: Double, val trend: Double)

object WeightTrend {
    /** Exponential moving average weighted by elapsed days, so a gap of weeks moves the trend further than one day does. */
    fun points(weights: List<CoachWeightReference>): List<TrendPoint> {
        val result = mutableListOf<TrendPoint>()
        for (reference in weights.sortedBy { it.localDate }) {
            val kg = if (reference.record.unit == "lb") reference.record.value * 0.45359237 else reference.record.value
            val previous = result.lastOrNull()
            if (previous == null) { result += TrendPoint(reference.localDate, kg, kg); continue }
            val alpha = 1 - 0.9.pow(ProgressInsights.days(previous.localDate, reference.localDate))
            result += TrendPoint(reference.localDate, kg, previous.trend + (kg - previous.trend) * alpha)
        }
        return result
    }
}

sealed class ProgressHeadline(@get:StringRes val title: Int, val celebrates: Boolean = false) {
    object OnTrack : ProgressHeadline(R.string.progress_headline_on_track, true)
    object HoldingSteady : ProgressHeadline(R.string.progress_headline_holding)
    object Drifting : ProgressHeadline(R.string.progress_headline_drifting)
    object AtGoal : ProgressHeadline(R.string.progress_headline_at_goal, true)
    data class CaloriesOnTrack(val near: Int, val logged: Int) : ProgressHeadline(R.string.progress_headline_on_track, true)
    data class CaloriesOff(val near: Int, val logged: Int) : ProgressHeadline(R.string.progress_headline_fresh_start)
    object NotEnoughData : ProgressHeadline(R.string.progress_headline_start)
}

/** [band] is the half-width of the uncertainty band in kcal. */
data class BurnEstimate(val kcalPerDay: Double, val band: Double)

sealed interface BurnProgress {
    data class Estimate(val estimate: BurnEstimate) : BurnProgress
    data class Needs(val days: Int, val weighIns: Int) : BurnProgress
}

/** [symbol] is the iOS SF Symbol name; the UI maps it and [id] to its own icon and color. */
data class ProgressWin(val id: String, val title: String, val detail: String, val symbol: String)

object ProgressInsights {
    /** Only a complete day with nothing still being analyzed is judged against its target. */
    fun band(day: CoachDailyProgress): ProgressBand? =
        if (day.status != DayStatus.Closed) null else ProgressBand.of(day.foodTotals?.kcal, day.goal?.targets?.kcal)

    /** Energy balance: average intake on complete days minus the energy the trend change stored or released (~7,700 kcal per kg). */
    fun burn(days: List<CoachDailyProgress>, trend: List<TrendPoint>): BurnProgress {
        val intake = days.filter { it.status == DayStatus.Closed }.mapNotNull { it.foodTotals?.kcal }
        val span = if (trend.size >= 2) days(trend.first().localDate, trend.last().localDate) else 0
        val daysNeeded = maxOf(0, 14 - intake.size, 14 - span)
        val weighInsNeeded = maxOf(0, 4 - trend.size)
        val slope = slopePerDay(trend)
        if (daysNeeded != 0 || weighInsNeeded != 0 || slope == null) return BurnProgress.Needs(daysNeeded, weighInsNeeded)
        val kcalPerDay = intake.average() - slope * 7_700
        return BurnProgress.Estimate(BurnEstimate(kcalPerDay, 100 + 300 * maxOf(0, 30 - intake.size).toDouble() / 16))
    }

    /** At most three, most notable first; never a lost streak. */
    fun wins(resources: Resources, days: List<CoachDailyProgress>, weighIns: Int, today: String? = null): List<ProgressWin> {
        var run = 0
        for (day in days.sortedByDescending { it.localDate }) {
            // Today is still in progress: it can extend a streak but never break one.
            if (day.localDate == today && (day.foodTotals?.protein ?: 0.0) < (day.goal?.targets?.protein ?: Double.POSITIVE_INFINITY)) continue
            val protein = day.foodTotals?.protein; val target = day.goal?.targets?.protein
            if (protein == null || target == null || protein < target) break
            run += 1
        }
        val logged = days.count { it.status != null && it.foodTotals?.kcal != null }
        return buildList {
            fun win(id: String, title: Int, count: Int, detail: Int, symbol: String) =
                add(ProgressWin(id, resources.getQuantityString(title, count, count), resources.getString(detail), symbol))
            if (run >= 3) win("protein-run", R.plurals.progress_win_protein_run, run, R.string.progress_win_protein_run_detail, "bolt.fill")
            if (logged >= 5) win("logged-days", R.plurals.progress_win_logged_days, logged, R.string.progress_win_logged_days_detail, "checkmark")
            if (weighIns >= 3) win("weigh-ins", R.plurals.progress_win_weigh_ins, weighIns, R.string.progress_win_weigh_ins_detail, "scalemass.fill")
        }
    }

    private fun weekStart(date: LocalDate) = date.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))

    /** Days grouped, in date order, by the start each one maps to; unparseable labels are skipped. */
    private fun group(days: List<CoachDailyProgress>, start: (LocalDate) -> LocalDate): Map<LocalDate, List<Pair<LocalDate, CoachDailyProgress>>> =
        days.sortedBy { it.localDate }.mapNotNull { d -> runCatching { LocalDate.parse(d.localDate) }.getOrNull()?.let { it to d } }
            .groupBy { start(it.first) }

    /** Missing days stay out of every average; a bucket with no logged day has no value at all. */
    fun buckets(days: List<CoachDailyProgress>, range: ProgressRange): List<ProgressBucket> {
        val start: (LocalDate) -> LocalDate = when (range) {
            ProgressRange.Week, ProgressRange.Month -> { d -> d }
            ProgressRange.Quarter -> ::weekStart
            ProgressRange.Year -> { d -> d.withDayOfMonth(1) }
        }
        return group(days, start).map { (start, members) ->
            val logged = members.map { it.second }.filter { it.foodTotals?.kcal != null && it.status != null }
            val judged = logged.filter { it.status == DayStatus.Closed }
            val source = judged.ifEmpty { logged }
            val kcal = source.mapNotNull { it.foodTotals?.kcal }
            val targets = source.mapNotNull { it.goal?.targets?.kcal }
            val average = if (kcal.isEmpty()) null else kcal.average()
            val target = if (targets.isEmpty()) null else targets.average()
            ProgressBucket(start, average, target, if (judged.isEmpty()) null else ProgressBand.of(average, target), logged.size, judged.isNotEmpty())
        }
    }

    private fun whole(resources: Resources, value: Double): String =
        NumberFormat.getNumberInstance(resources.locale).apply { maximumFractionDigits = 0 }.format(value)

    /** "2,420 kcal · 320 over": the day's energy against its own target, in words. */
    fun plainResult(resources: Resources, day: CoachDailyProgress): String {
        val kcal = day.foodTotals?.kcal
        if (day.status == null || kcal == null) return resources.getString(R.string.progress_no_log)
        val energy = kcal(resources, kcal)
        val target = day.goal?.targets?.kcal
        val band = band(day)
        if (target == null || band == null) return energy
        if (band == ProgressBand.Near) return resources.getString(R.string.progress_day_on_target, energy)
        return resources.getString(if (kcal > target) R.string.progress_day_over else R.string.progress_day_under, energy,
            whole(resources, abs(kcal - target)))
    }

    /** "400 over", or "on target" within 10%. */
    fun plainGap(resources: Resources, value: Double, goal: Double): String {
        if (abs(value - goal) <= goal * 0.1) return resources.getString(R.string.progress_on_target)
        return resources.getString(if (value > goal) R.string.progress_over else R.string.progress_under, whole(resources, abs(value - goal)))
    }

    fun plainMacro(resources: Resources, grams: Double?, goal: Double?): String {
        if (grams == null) return resources.getString(R.string.progress_no_complete_days)
        val amount = resources.getString(R.string.progress_grams_a_day, whole(resources, grams))
        if (goal == null || goal <= 0) return amount
        if (abs(grams - goal) <= goal * 0.1) return resources.getString(R.string.progress_macro_on_goal, amount)
        return resources.getString(if (grams > goal) R.string.progress_macro_over_goal else R.string.progress_macro_under_goal, amount,
            whole(resources, abs(grams - goal)))
    }

    private fun format(resources: Resources, date: LocalDate, pattern: Int) =
        date.format(DateTimeFormatter.ofPattern(resources.getString(pattern), resources.locale))

    /** "Nov 30 – Dec 6": a week's first and last day, with the month named once when they share it. */
    fun weekTitle(resources: Resources, first: LocalDate, last: LocalDate): String {
        val oneMonth = first.month == last.month && first.year == last.year
        return format(resources, first, if (oneMonth) R.string.progress_date_week_start else R.string.date_month_day) + " – " +
            format(resources, last, if (oneMonth) R.string.progress_date_day else R.string.date_month_day)
    }

    /** Newest first. Week and Month show Monday weeks as dots; 3M and Year show months as counts. */
    fun calendarRows(resources: Resources, days: List<CoachDailyProgress>, range: ProgressRange): List<ProgressCalendarRow> {
        val byWeek = range == ProgressRange.Week || range == ProgressRange.Month
        fun dot(day: CoachDailyProgress) =
            if (day.status == null || day.foodTotals?.kcal == null) ProgressCalendarDot.NoLog else ProgressCalendarDot.Logged(band(day))
        return group(days, if (byWeek) ::weekStart else { d -> d.withDayOfMonth(1) }).entries.reversed().map { (start, members) ->
            val logged = members.count { dot(it.second) is ProgressCalendarDot.Logged }
            if (!byWeek) return@map ProgressCalendarRow(format(resources, start, R.string.date_month_year), null, logged, members.size)
            val dots = (0L until 7L).map { offset ->
                members.firstOrNull { it.first == start.plusDays(offset) }?.let { dot(it.second) } ?: ProgressCalendarDot.Outside
            }
            ProgressCalendarRow(weekTitle(resources, start, start.plusDays(6)), dots, logged, members.size)
        }
    }

    /** Least-squares kg per day through the raw weigh-ins; the smoothed trend lags about nine days, so it only draws the line. */
    fun slopePerDay(points: List<TrendPoint>): Double? {
        val first = points.firstOrNull() ?: return null
        if (points.size < 2) return null
        val xs = points.map { days(first.localDate, it.localDate).toDouble() }
        val ys = points.map { it.raw }
        val meanX = xs.average(); val meanY = ys.average()
        val spread = xs.sumOf { (it - meanX) * (it - meanX) }
        if (spread <= 0) return null
        return xs.indices.sumOf { (xs[it] - meanX) * (ys[it] - meanY) } / spread
    }

    fun days(from: String, to: String): Int = runCatching { ChronoUnit.DAYS.between(LocalDate.parse(from), LocalDate.parse(to)).toInt() }.getOrDefault(0)

    /** Weight trend first (needs a goal weight and 3 weigh-ins over 7 days); otherwise most logged days near the calorie target. */
    fun headline(trend: List<TrendPoint>, goalWeightKg: Double?, startKg: Double?, days: List<CoachDailyProgress>): ProgressHeadline {
        if (goalWeightKg != null && trend.size >= 3 && days(trend.first().localDate, trend.last().localDate) >= 7) {
            val first = trend.first(); val last = trend.last()
            if (abs(last.trend - goalWeightKg) <= 1) return ProgressHeadline.AtGoal
            val direction = if (goalWeightKg < (startKg ?: first.trend)) -1.0 else 1.0
            val towardPerWeek = (slopePerDay(trend) ?: 0.0) * direction * 7
            return if (towardPerWeek >= 0.1) ProgressHeadline.OnTrack else if (towardPerWeek <= -0.1) ProgressHeadline.Drifting else ProgressHeadline.HoldingSteady
        }
        val bands = days.mapNotNull(::band)
        if (bands.isEmpty()) return ProgressHeadline.NotEnoughData
        val near = bands.count { it == ProgressBand.Near }
        return if (near * 2 > bands.size) ProgressHeadline.CaloriesOnTrack(near, bands.size) else ProgressHeadline.CaloriesOff(near, bands.size)
    }
}

fun kcal(resources: Resources, value: Double): String = resources.getString(R.string.amount_kcal,
    NumberFormat.getNumberInstance(resources.locale).apply { maximumFractionDigits = 0 }.format(value))

/** Everything the Progress cards draw, derived once per load from [CoachProgress]. */
class ProgressSnapshot(progress: CoachProgress, val range: ProgressRange, val zone: String, today: String) {
    /** The whole load (at least 30 days) behind burn and the weight verdict. */
    val loadedDays: List<CoachDailyProgress> = progress.dailyReports.orEmpty()
    val days: List<CoachDailyProgress> = loadedDays.takeLast(range.days)
    val buckets: List<ProgressBucket> = ProgressInsights.buckets(days, range)
    val loadedTrend: List<TrendPoint> = WeightTrend.points(progress.displayWeights.orEmpty())
    val trend: List<TrendPoint> = (days.firstOrNull()?.localDate ?: "").let { start -> loadedTrend.filter { it.localDate >= start } }
    val goal: GoalRecord? = loadedDays.lastOrNull { it.goal != null }?.goal
    // shortcut: the start is the first trend point in the loaded window on or after the goal date, not the first ever weigh-in.
    val startKg: Double? = (loadedTrend.firstOrNull { it.localDate >= (goal?.effectiveLocalDate ?: "") } ?: loadedTrend.firstOrNull())?.trend
    val headline: ProgressHeadline = ProgressInsights.headline(loadedTrend, goal?.goalWeightKg, startKg, days)
    val burn: BurnProgress = ProgressInsights.burn(loadedDays, loadedTrend)
    // Averages use complete days with nothing pending, the same days the bands judge.
    private val judged: List<NutritionTotals> = days.filter { it.status == DayStatus.Closed }.mapNotNull { it.foodTotals }
    val averages: NutritionValues = NutritionValues(mean { it.kcal }, mean { it.carbs }, mean { it.protein }, mean { it.fat })
    /** Complete days with nothing pending: the ones averages and bands use. */
    val judgedDays: Int = judged.count { it.kcal != null }

    private fun mean(field: (NutritionTotals) -> Double?): Double? = judged.mapNotNull(field).let { if (it.isEmpty()) null else it.average() }

    val bands: List<ProgressBand> get() = days.mapNotNull(ProgressInsights::band)
    fun burnSummary(resources: Resources): String = (burn as? BurnProgress.Estimate)
        ?.let { resources.getString(R.string.progress_burn_a_day, kcal(resources, it.estimate.kcalPerDay)) }
        ?: resources.getString(R.string.progress_needs_more_data)
    val loggedDays: Int get() = days.count { it.status != null && it.foodTotals?.kcal != null }
    val averageKcal: Double? get() = averages.kcal
    val target: Double? get() = goal?.targets?.kcal

    /** The hero's one line under the verdict, as short as Today's "Complete day". */
    fun shortEvidence(resources: Resources): String = when (val h = headline) {
        ProgressHeadline.OnTrack, ProgressHeadline.HoldingSteady, ProgressHeadline.Drifting, ProgressHeadline.AtGoal -> {
            val span = if (loadedTrend.size >= 2) ProgressInsights.days(loadedTrend.first().localDate, loadedTrend.last().localDate) else 0
            val change = (ProgressInsights.slopePerDay(loadedTrend) ?: 0.0) * span
            val amount = NumberFormat.getNumberInstance(resources.locale).apply { minimumFractionDigits = 1; maximumFractionDigits = 1 }.format(abs(change))
            resources.getQuantityString(if (change <= 0) R.plurals.progress_down_kg else R.plurals.progress_up_kg, loadedDays.size, amount, loadedDays.size)
        }
        is ProgressHeadline.CaloriesOnTrack -> daysNear(resources, h.near, h.logged)
        is ProgressHeadline.CaloriesOff -> daysNear(resources, h.near, h.logged)
        ProgressHeadline.NotEnoughData ->
            resources.getString(when {
                loggedDays == 0 -> R.string.progress_log_to_begin
                target == null -> R.string.progress_set_calorie_goal
                else -> R.string.progress_first_day_with_goal
            })
    }

    private fun daysNear(resources: Resources, near: Int, logged: Int) =
        resources.getQuantityString(R.plurals.progress_days_near, logged, near, logged)

    companion object {
        /** Loads hold at least 30 days so burn and the weight verdict have data on Week; the cards show only the range. */
        fun loadDays(range: ProgressRange) = maxOf(30, range.days)
        fun rangeStart(progress: CoachProgress, range: ProgressRange): String =
            progress.dailyReports.orEmpty().takeLast(range.days).firstOrNull()?.localDate ?: progress.startLocalDate
    }
}

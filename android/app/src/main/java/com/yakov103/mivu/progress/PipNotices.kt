package com.yakov103.mivu.progress

import android.content.SharedPreferences
import android.content.res.Resources
import androidx.core.content.edit
import com.yakov103.mivu.R
import com.yakov103.mivu.coach.CoachDailyProgress
import com.yakov103.mivu.diary.DayStatus
import com.yakov103.mivu.diary.MealTimePrecision
import com.yakov103.mivu.diary.RecentMeal
import java.time.DayOfWeek
import java.time.Duration
import java.time.LocalDate
import java.time.ZoneId
import java.util.UUID
import kotlin.math.abs
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

// Port of ios/Mivu/Progress/PipNotices.swift.

/** One thing Pip can say about the person's own diary. Every number is a count the detector made, never a model's. */
@Serializable
sealed interface PipNotice {
    @Serializable @SerialName("welcomeBack") data object WelcomeBack : PipNotice
    @Serializable @SerialName("bestWeek") data class BestWeek(val near: Int, val days: Int) : PipNotice
    @Serializable @SerialName("betterWeek") data class BetterWeek(val near: Int, val before: Int) : PipNotice
    @Serializable @SerialName("weekendDrift") data class WeekendDrift(val over: Boolean) : PipNotice
    @Serializable @SerialName("weekdayDrift") data class WeekdayDrift(val weekday: DayOfWeek, val over: Boolean) : PipNotice
    @Serializable @SerialName("lateDinners") data class LateDinners(val count: Int) : PipNotice
    @Serializable @SerialName("lateFirstMeal") data class LateFirstMeal(val count: Int) : PipNotice
    /** Recent days with under half of their calorie target logged. */
    @Serializable @SerialName("halfLogged") data class HalfLogged(val count: Int) : PipNotice
    @Serializable @SerialName("proteinShort") data class ProteinShort(val short: Int, val days: Int) : PipNotice

    val isWin: Boolean get() = this is WelcomeBack || this is BestWeek || this is BetterWeek
}

class PipNoticeInput(
    /** The active waking day, yyyy-MM-dd. */
    val today: String,
    /** Daily reports ending yesterday, oldest first; the last 28 are read. */
    val reports: List<CoachDailyProgress>,
    /** Saved meals of the seven days ending yesterday. */
    val meals: List<RecentMeal>,
    /** Days with a saved meal, all-time. */
    val loggedDays: Int,
    /** The profile's time zone, for meals that carry none of their own. */
    val zone: ZoneId,
    /** The weekend where the person lives. */
    val weekend: Set<DayOfWeek>,
    /** Half-logged days among the last 14 that the person has neither skipped nor called real. */
    val halfLogged: Int = 0,
)

/** Rule-based observations. Pure, so every threshold is pinned by tests and a server worker could run the same rules. */
object PipNotices {
    const val MINIMUM_DAYS = 14

    /** In order of preference; empty when nothing qualifies. Only closed days count, as on Progress. */
    fun candidates(input: PipNoticeInput): List<PipNotice> {
        if (input.loggedDays < MINIMUM_DAYS) return emptyList()
        val today = LocalDate.parse(input.today)
        val dates = (28L downTo 1L).map(today::minusDays)
        val closed = input.reports.filter { it.status == DayStatus.Closed }.associateBy { it.localDate }
        val newest = closed.keys.maxOrNull()
        if (newest == null || ProgressInsights.days(newest, input.today) >= 4) return listOf(PipNotice.WelcomeBack)
        val days = dates.map { closed[it.toString()] }
        val weeks = days.chunked(7).reversed()
        // Half-logged days come ahead of the drifts, which they would bend.
        return listOfNotNull(bestWeek(weeks), betterWeek(weeks), PipNotice.HalfLogged(input.halfLogged).takeIf { it.count >= 3 }, weekendDrift(dates, days, today, input.weekend),
            weekdayDrift(days, today.dayOfWeek), lateDinners(dates, days, input), lateFirstMeal(dates, days, input), proteinShort(days))
    }

    /** Progress's own band, so Pip and the Progress screen never disagree about a day. */
    private fun near(week: List<CoachDailyProgress?>) = week.count { it != null && ProgressInsights.band(it) == ProgressBand.Near }

    private fun closedCount(week: List<CoachDailyProgress?>) = week.count { it != null }

    /** 1 when more than 20% over the target, -1 when more than 20% under, else 0. Multiplies first so the edge stays exact. */
    private fun drift(kcal: Double?, target: Double?): Int = when {
        kcal == null || target == null || target <= 0 || abs(kcal - target) * 100 / target <= 20 -> 0
        kcal > target -> 1
        else -> -1
    }

    /** Not private: Pip's weekly letter judges a day the same way. */
    fun drift(day: CoachDailyProgress?): Int = drift(day?.foodTotals?.kcal, day?.goal?.targets?.kcal)

    /** The shared direction of at least three drifts, if any: true is over. */
    fun over(drifts: List<Int>): Boolean? = if (drifts.count { it == 1 } >= 3) true else if (drifts.count { it == -1 } >= 3) false else null

    private fun bestWeek(weeks: List<List<CoachDailyProgress?>>): PipNotice? {
        val count = near(weeks[0])
        val earlier = weeks.drop(1)
        return PipNotice.BestWeek(count, closedCount(weeks[0]))
            .takeIf { count >= 4 && earlier.all { near(it) < count } && earlier.sumOf(::closedCount) >= 10 }
    }

    private fun betterWeek(weeks: List<List<CoachDailyProgress?>>): PipNotice? {
        val count = near(weeks[0])
        val before = near(weeks[1])
        return PipNotice.BetterWeek(count, before).takeIf { count >= 4 && count >= before + 2 && closedCount(weeks[1]) >= 4 }
    }

    private fun weekendDrift(dates: List<LocalDate>, days: List<CoachDailyProgress?>, today: LocalDate, weekend: Set<DayOfWeek>): PipNotice? {
        if (today.dayOfWeek !in weekend && today.plusDays(1).dayOfWeek !in weekend) return null
        // Consecutive weekend days form one weekend, judged on its closed days together.
        val weekends = mutableListOf<MutableList<CoachDailyProgress>>()
        val weekdays = mutableListOf<CoachDailyProgress>()
        var inWeekend = false
        for ((date, day) in dates.zip(days)) {
            val isWeekend = date.dayOfWeek in weekend
            if (isWeekend && !inWeekend) weekends += mutableListOf<CoachDailyProgress>()
            if (day != null) { if (isWeekend) weekends.last() += day else weekdays += day }
            inWeekend = isWeekend
        }
        val drifts = weekends.takeLast(4).map { days ->
            val judged = days.filter { it.foodTotals?.kcal != null && (it.goal?.targets?.kcal ?: 0.0) > 0 }
            drift(judged.sumOf { it.foodTotals?.kcal ?: 0.0 }, judged.sumOf { it.goal?.targets?.kcal ?: 0.0 })
        }
        val over = over(drifts) ?: return null
        return PipNotice.WeekendDrift(over).takeIf { weekdays.count { drift(it) != 0 } * 3 < weekdays.size }
    }

    /** Today's weekday on its last four turns: [days] ends yesterday, so they sit 7, 14, 21 and 28 back. */
    private fun weekdayDrift(days: List<CoachDailyProgress?>, weekday: DayOfWeek): PipNotice? =
        over(listOf(21, 14, 7, 0).map { drift(days[it]) })?.let { PipNotice.WeekdayDrift(weekday, it) }

    /** Minutes after the waking day's own midnight, so 00:40 the next morning reads 1,480. Null when the time is not real. */
    fun minutes(recent: RecentMeal, zone: ZoneId): Int? {
        val meal = recent.meal
        // Older meals carry no precision; one logged within two hours of eating has a real time.
        val real = meal.timePrecision == MealTimePrecision.exact ||
            meal.timePrecision == null && Duration.between(meal.eatenAt, meal.capturedAt).abs() <= Duration.ofHours(2)
        if (!real) return null
        val local = meal.eatenAt.atZone(meal.timeZoneID?.let { runCatching { ZoneId.of(it, ZoneId.SHORT_IDS) }.getOrNull() } ?: zone)
        return ProgressInsights.days(recent.localDate, local.toLocalDate().toString()) * 1440 + local.hour * 60 + local.minute
    }

    private class MealTimes(val times: List<Int>, val allTimed: Boolean)

    /** Timed meals of each closed day in the last seven, and whether every meal that day had a real time. */
    private fun mealTimes(dates: List<LocalDate>, days: List<CoachDailyProgress?>, input: PipNoticeInput): List<MealTimes> =
        dates.zip(days).takeLast(7).filter { it.second != null }.mapNotNull { (date, _) ->
            val meals = input.meals.filter { it.localDate == date.toString() }
            val times = meals.mapNotNull { minutes(it, input.zone) }
            if (times.isEmpty()) null else MealTimes(times, times.size == meals.size)
        }

    /** A meal after 9:30 pm means the last one was, whatever else that day lacks a time. */
    private fun lateDinners(dates: List<LocalDate>, days: List<CoachDailyProgress?>, input: PipNoticeInput): PipNotice? =
        mealTimes(dates, days, input).count { it.times.max() > 21 * 60 + 30 }.takeIf { it >= 3 }?.let(PipNotice::LateDinners)

    /** A meal without a time may have come first, so only days where every meal is timed can say when eating began. */
    private fun lateFirstMeal(dates: List<LocalDate>, days: List<CoachDailyProgress?>, input: PipNoticeInput): PipNotice? =
        mealTimes(dates, days, input).count { it.allTimed && it.times.min() > 13 * 60 }.takeIf { it >= 4 }?.let(PipNotice::LateFirstMeal)

    private fun proteinShort(days: List<CoachDailyProgress?>): PipNotice? {
        val known = days.takeLast(14).mapNotNull(::shortOfProtein)
        val short = known.count { it }
        return PipNotice.ProteinShort(short, known.size).takeIf { known.size >= 5 && short * 10 >= known.size * 6 }
    }

    /** Whether a day came in under 80% of its protein target; null when either number is unknown. */
    fun shortOfProtein(day: CoachDailyProgress?): Boolean? {
        val protein = day?.foodTotals?.protein ?: return null
        val target = day.goal?.targets?.protein?.takeIf { it > 0 } ?: return null
        return protein < target * 0.8
    }

    /** The first candidate allowed today: a kind rests seven days, and at most two notices that are not wins show in any seven. */
    fun choose(candidates: List<PipNotice>, shown: List<PipNoticeLog.Shown>, today: String): PipNotice? {
        val recent = shown.filter { ProgressInsights.days(it.localDate, today) in 0..6 }.map { it.notice }
        val nudgesLeft = recent.count { !it.isWin } < 2
        return candidates.firstOrNull { c -> (c.isWin || nudgesLeft) && recent.none { it::class == c::class } }
    }
}

/** What Pip has said lately, per profile. Small and disposable, so it lives in preferences and stays out of backups. */
@Serializable
data class PipNoticeLog(
    /** The last waking day the detector ran for, so one day is scanned once even when nothing was found. */
    val scanned: String? = null,
    /** Newest last. */
    val shown: List<Shown> = emptyList(),
) {
    @Serializable data class Shown(val localDate: String, val notice: PipNotice, val offerTapped: Boolean = false)

    /** Keeps the last 30 days, which is more than any rest rule reads. */
    fun trimmed(): PipNoticeLog {
        val latest = scanned ?: shown.lastOrNull()?.localDate ?: return this
        return copy(shown = shown.filter { ProgressInsights.days(it.localDate, latest) <= 30 })
    }
}

class PipNoticeStore(private val preferences: SharedPreferences) {
    fun log(profileID: UUID): PipNoticeLog = preferences.getString(KEY + profileID, null)
        ?.let { runCatching { Json.decodeFromString(PipNoticeLog.serializer(), it) }.getOrNull() } ?: PipNoticeLog()

    fun save(log: PipNoticeLog, profileID: UUID) =
        preferences.edit { putString(KEY + profileID, Json.encodeToString(PipNoticeLog.serializer(), log.trimmed())) }

    companion object {
        /** One switch for all profiles, like the morning check-in; absent means on. It covers the weekly letter too. */
        const val ENABLED = "pipNoticesEnabled"
        const val KEY = "pipNotices."

        fun enabled(preferences: SharedPreferences) = preferences.getBoolean(ENABLED, true)
    }
}

// MARK: Words

/** One short sentence for Pip's bubble. Whole sentences per case, so translations keep their grammar. */
fun PipNotice.text(resources: Resources): String = when (this) {
    PipNotice.WelcomeBack -> resources.getString(R.string.pip_notice_welcome_back)
    is PipNotice.BestWeek -> resources.getQuantityString(R.plurals.pip_notice_best_week, days, near, days)
    is PipNotice.BetterWeek -> resources.getQuantityString(R.plurals.pip_notice_better_week, near, near, before)
    is PipNotice.WeekendDrift -> resources.getString(if (over) R.string.pip_notice_weekend_over else R.string.pip_notice_weekend_under)
    is PipNotice.WeekdayDrift ->
        resources.getStringArray(if (over) R.array.pip_notice_weekday_over else R.array.pip_notice_weekday_under)[weekday.value - 1]
    is PipNotice.LateDinners -> resources.getQuantityString(R.plurals.pip_notice_late_dinners, count, count)
    is PipNotice.LateFirstMeal -> resources.getQuantityString(R.plurals.pip_notice_late_first_meal, count, count)
    is PipNotice.HalfLogged -> resources.getQuantityString(R.plurals.pip_notice_half_logged, count, count)
    is PipNotice.ProteinShort -> resources.getQuantityString(R.plurals.pip_notice_protein_short, days, short, days)
}

/** The one next step Pip offers: a chip title and the message it sends to Coach, in the person's voice. */
data class PipOffer(val title: String, val message: String)

/** Good weeks need no next step. */
fun PipNotice.offer(resources: Resources): PipOffer? {
    val (title, message) = when (this) {
        is PipNotice.BestWeek, is PipNotice.BetterWeek -> return null
        PipNotice.WelcomeBack -> R.string.pip_offer_welcome_back to R.string.pip_offer_welcome_back_message
        is PipNotice.HalfLogged -> R.string.pip_offer_half_logged to R.string.pip_offer_half_logged_message
        is PipNotice.WeekendDrift -> if (over) R.string.pip_offer_weekend_over to R.string.pip_offer_weekend_over_message
            else R.string.pip_offer_weekend_under to R.string.pip_offer_weekend_under_message
        is PipNotice.WeekdayDrift -> if (over) R.string.pip_offer_weekday_over to R.string.pip_offer_weekday_over_message
            else R.string.pip_offer_weekday_under to R.string.pip_offer_weekday_under_message
        is PipNotice.LateDinners -> R.string.pip_offer_late_dinners to R.string.pip_offer_late_dinners_message
        is PipNotice.LateFirstMeal -> R.string.pip_offer_late_first_meal to R.string.pip_offer_late_first_meal_message
        is PipNotice.ProteinShort -> R.string.pip_offer_protein_short to R.string.pip_offer_protein_short_message
    }
    return PipOffer(resources.getString(title), resources.getString(message))
}

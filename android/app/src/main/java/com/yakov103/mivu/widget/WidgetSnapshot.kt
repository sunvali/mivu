package com.yakov103.mivu.widget

import com.yakov103.mivu.diary.DayCompleteness
import com.yakov103.mivu.diary.DayCutoff
import com.yakov103.mivu.diary.DiaryDatabase
import com.yakov103.mivu.diary.dailyProgress
import com.yakov103.mivu.diary.dayNutritionTotals
import com.yakov103.mivu.diary.diaryDateLabel
import com.yakov103.mivu.diary.goalOn
import com.yakov103.mivu.diary.recentMeals
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import kotlinx.serialization.Serializable

// Port of ios/Shared/WidgetSnapshot.swift and ios/Mivu/WidgetSnapshotWriter.swift.

/** Today's calories for the home-screen widgets, written by the app; the widget never opens the diary. Times are epoch ms. */
@Serializable
data class WidgetSnapshot(
    val day: String,
    val eaten: Double,
    val target: Double?,
    val hasDiary: Boolean,
    val rolloverAt: Long,
    val writtenAt: Long,
    // With defaults, so a snapshot stored by an older app still reads.
    /** When today's latest saved meal was logged; Pip reacts to the logging, whenever the meal was eaten. */
    val lastLoggedAt: Long? = null,
    /** Clock times the person usually eats at, in minutes after midnight; null until the diary shows a habit. */
    val usualMealMinutes: List<Int>? = null,
) {
    /** The new waking day has started: nothing eaten yet, same target. */
    fun afterRollover(): WidgetSnapshot = copy(eaten = 0.0, lastLoggedAt = null)

    /** This snapshot as it stands at [now]. */
    fun at(now: Long): WidgetSnapshot = if (now >= rolloverAt) afterRollover() else this

    val ringFraction: Double get() = if (target == null || target <= 0) 0.0 else minOf(eaten / target, 1.0)

    companion object {
        /** The next waking-day start strictly after [afterMillis], in the day's own zone so travel cannot shift it. */
        fun nextRollover(afterMillis: Long, timeZoneID: String, cutoffHour: Int): Long {
            val zone = runCatching { ZoneId.of(timeZoneID, ZoneId.SHORT_IDS) }.getOrDefault(ZoneId.systemDefault())
            val after = Instant.ofEpochMilli(afterMillis)
            val date = after.atZone(zone).toLocalDate()
            // atZone moves a time in a DST gap forward to the next existing one, as iOS `.nextTime`.
            val today = date.atTime(cutoffHour, 0).atZone(zone).toInstant()
            val next = if (today.isAfter(after)) today else date.plusDays(1).atTime(cutoffHour, 0).atZone(zone).toInstant()
            return next.toEpochMilli()
        }
    }
}

/**
 * Bounded reads, as Today's: the head, the active day's meals, the goal for that date and a week of meal times. The rollover counts from the
 * day's start, so a day left open past the cutoff reads as over instead of lasting until tomorrow.
 */
fun DiaryDatabase.widgetSnapshot(now: Instant, cutoffHour: Int = DayCutoff.hour): WidgetSnapshot {
    val snapshot = read { tx ->
        val day = tx.head.activeDayID?.let(tx::day)
        val zone = day?.timeZoneID ?: tx.head.profile.timeZoneID
        val date = day?.localDate ?: diaryDateLabel(now, zone)
        val meals = day?.let { tx.dayMeals(it.id) }.orEmpty()
        val progress = dailyProgress(listOfNotNull(day?.let { dayNutritionTotals(meals, it.completeness == DayCompleteness.complete) }),
            goalOn(date, tx.goals()), day?.let { tx.dayWorkouts(it.id) }.orEmpty())
        // iOS `creditedKcalTarget`: earned workout calories raise the target, matching Today.
        val target = progress.goal?.targets?.kcal?.let { if (progress.goal.exerciseCreditEnabled) it + progress.credit.creditedKcal else it }
        WidgetSnapshot(date, progress.foodTotals?.kcal ?: 0.0, target, hasDiary = true,
            rolloverAt = WidgetSnapshot.nextRollover((day?.startAt ?: now).toEpochMilli(), zone, cutoffHour), writtenAt = now.toEpochMilli(),
            lastLoggedAt = meals.filter { it.revision > 0 }.maxOfOrNull { it.capturedAt }?.toEpochMilli())
    }
    // The seven days before this one; a failed read leaves the default meal times and never stops the calories.
    val usual = runCatching {
        val today = LocalDate.parse(snapshot.day)
        usualMealMinutes(recentMeals(today.minusDays(7).toString(), today.minusDays(1).toString()), ZoneId.of(head().profile.timeZoneID, ZoneId.SHORT_IDS))
    }.getOrNull()
    return snapshot.copy(usualMealMinutes = usual?.ifEmpty { null })
}

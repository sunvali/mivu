package com.yakov103.mivu.progress

import com.yakov103.mivu.diary.DayCompleteness
import com.yakov103.mivu.diary.DiaryDatabase
import com.yakov103.mivu.diary.DiaryMeal
import com.yakov103.mivu.diary.FoodItem
import com.yakov103.mivu.diary.GoalRecord
import com.yakov103.mivu.diary.MealSubmission
import com.yakov103.mivu.diary.MealTimePrecision
import com.yakov103.mivu.diary.NutritionProvenance
import com.yakov103.mivu.diary.NutritionValues
import com.yakov103.mivu.diary.SubmissionState
import com.yakov103.mivu.diary.TrackingDay
import com.yakov103.mivu.diary.WeightEntry
import com.yakov103.mivu.diary.startDay
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.util.UUID

/**
 * A synthetic diary of [closedDays] complete days before [now]'s waking day: one bowl a day on the calorie target, short on
 * protein by default, and three weigh-ins in each of the last two full weeks that average 80 and then 79.5 kg.
 */
object PipObservationFixture {
    fun history(db: DiaryDatabase, now: Instant, closedDays: Long = 21, protein: Double = 50.0): TrackingDay {
        val zone = ZoneId.of(db.head().profile.timeZoneID)
        val active = db.startDay(now, db.head().revision)
        val today = LocalDate.parse(active.localDate)
        val monday = LocalDate.parse(WeeklyLetter.week(active.localDate).first())
        val weights = mapOf(-7L to 80.3, -4L to 79.7, -1L to 80.0, 0L to 79.9, 3L to 79.2, 6L to 79.4).mapKeys { monday.plusDays(it.key) }
        db.transaction(db.head().revision) { tx ->
            tx.putGoal(GoalRecord(UUID.randomUUID(), today.minusDays(40).toString(), zone.id, 1, NutritionValues(2000.0, 200.0, 100.0, 60.0), null, false))
            for (back in closedDays downTo 1) {
                val date = today.minusDays(back)
                fun at(hour: Int) = date.atTime(hour, 0).atZone(zone).toInstant()
                val day = TrackingDay(UUID.randomUUID(), date.toString(), zone.id, at(7), DayCompleteness.complete).also(tx::putDay)
                meal(tx, day, at(9), protein)
                weights[date]?.let { tx.putWeight(WeightEntry(UUID.randomUUID(), day.id, at(7), it, "kg")) }
            }
        }
        return active
    }

    fun meal(tx: DiaryDatabase.Tx, day: TrackingDay, at: Instant, protein: Double = 50.0) = tx.putMeal(DiaryMeal(UUID.randomUUID(), day.id, at, at, 1,
        timePrecision = MealTimePrecision.exact, items = listOf(FoodItem(UUID.randomUUID(), "Synthetic bowl", 1.0, "bowl",
            NutritionValues(2000.0, 200.0, protein, 60.0), NutritionProvenance.user, "Entered manually", false, emptyMap())), photos = emptyList(),
        submissions = listOf(MealSubmission(UUID.randomUUID(), 0, "Synthetic bowl", emptyList(), false, SubmissionState.saved))))
}

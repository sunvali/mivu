package com.yakov103.mivu.diary

import java.time.Instant
import java.util.UUID
import org.junit.Assert.assertEquals
import org.junit.Test

/** The iOS `ExerciseCredit` rule, on synthetic workouts. */
class ExerciseCreditTest {
    private val day = UUID(0, 9)

    private fun workout(id: Long, start: String, minutes: Int, kcal: Double?, source: String? = null, kind: WorkoutKind = WorkoutKind.cardio,
        precision: MealTimePrecision = MealTimePrecision.exact) = WorkoutSession(UUID(0, id), day, Instant.parse("2027-01-15T${start}:00Z"), precision, 1,
        kind, minutes, emptyList(), kcal, if (source == null) WorkoutBurnSource.userEstimate.takeIf { kcal != null } else WorkoutBurnSource.health, source)

    @Test fun twoAppsThatRecordedOneRunCountOnceTheEarliestSaved() {
        val garmin = workout(1, "07:00", 45, 412.0, "Garmin Connect")
        val strava = workout(2, "07:01", 44, 500.0, "Strava")
        assertEquals(ExerciseCredit(412.0, 412.0), ExerciseCredit.daily(listOf(garmin, strava)))
        assertEquals(500.0, ExerciseCredit.daily(listOf(strava, garmin)).creditedKcal, 0.0)
    }

    @Test fun anImportedWorkoutBeatsOneLoggedByHand() {
        val own = workout(1, "07:10", 30, 300.0)
        val garmin = workout(2, "07:00", 45, 412.0, "Garmin Connect")
        assertEquals(ExerciseCredit(412.0, 412.0, 0, mapOf(own.id to garmin)), ExerciseCredit.daily(listOf(own, garmin)))
        // Back to back is not the same session.
        val later = workout(3, "07:45", 30, 100.0)
        assertEquals(ExerciseCredit(512.0, 412.0), ExerciseCredit.daily(listOf(garmin, later)))
    }

    @Test fun anUntimedWorkoutIsCoveredOnlyByTheSameKind() {
        val garmin = workout(1, "07:00", 45, 412.0, "Garmin Connect")
        val ran = workout(2, "12:00", 30, 300.0, precision = MealTimePrecision.dateOnly)
        val lifted = workout(3, "12:00", 30, 150.0, kind = WorkoutKind.strength, precision = MealTimePrecision.dateOnly)
        val credit = ExerciseCredit.daily(listOf(garmin, ran, lifted))
        assertEquals(562.0, credit.creditedKcal, 0.0)
        assertEquals(setOf(ran.id), credit.coveredBy.keys)
    }

    @Test fun unknownCaloriesNeverCancelKnownOnes() {
        val silent = workout(1, "07:00", 45, null, "Samsung Health")
        val own = workout(2, "07:00", 45, 300.0)
        assertEquals(ExerciseCredit(300.0, 0.0, 1), ExerciseCredit.daily(listOf(silent, own)))
        assertEquals(1, ExerciseCredit.daily(listOf(silent, workout(3, "07:00", 45, null))).uncountedCount)
    }

    @Test fun twoDiaryWorkoutsBothCount() =
        assertEquals(500.0, ExerciseCredit.daily(listOf(workout(1, "07:00", 30, 200.0), workout(2, "07:00", 30, 300.0))).creditedKcal, 0.0)
}

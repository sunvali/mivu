package com.yakov103.mivu.health

import androidx.health.connect.client.records.ExerciseSessionRecord
import com.yakov103.mivu.diary.WorkoutKind
import java.time.Instant
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class HealthConnectReaderTest {
    @Test fun exerciseTypesMapToTheThreeKinds() {
        assertEquals(WorkoutKind.cardio, healthWorkoutKind(ExerciseSessionRecord.EXERCISE_TYPE_RUNNING))
        assertEquals(WorkoutKind.strength, healthWorkoutKind(ExerciseSessionRecord.EXERCISE_TYPE_STRENGTH_TRAINING))
        assertEquals(WorkoutKind.other, healthWorkoutKind(ExerciseSessionRecord.EXERCISE_TYPE_YOGA))
    }

    private fun at(minute: Long) = Instant.EPOCH.plusSeconds(minute * 60)
    private fun burn(from: Long, to: Long, kcal: Double, modified: Long = 0) = Burn(at(from), at(to), kcal, at(modified))
    private fun kcal(vararg burns: Burn) = activeKcal(burns.toList(), at(60), at(100))

    @Test fun caloriesCoverOnlyTheWorkoutsOwnTime() {
        assertNull(kcal())
        assertNull(kcal(burn(0, 60, 50.0))) // ends as the workout starts
        assertEquals(400.0, kcal(burn(60, 100, 400.0))!!, 1e-9)
        assertEquals(300.0, kcal(burn(60, 80, 100.0), burn(80, 100, 200.0))!!, 1e-9)
        assertEquals(20.0, kcal(burn(40, 80, 40.0))!!, 1e-9) // half of it is before the workout
    }

    @Test fun overlappingRecordsOfOneAppNeverAddUp() {
        val allDay = burn(0, 1440, 1440.0, modified = 1)
        assertEquals(400.0, kcal(allDay, burn(60, 100, 400.0, modified = 2))!!, 1e-9)
        assertEquals(220.0, kcal(allDay, burn(60, 80, 200.0, modified = 2))!!, 1e-9)
        assertEquals(400.0, kcal(burn(0, 1440, 1440.0, modified = 3), burn(60, 100, 400.0, modified = 2))!!, 1e-9) // rewritten all day
        assertEquals(410.0, kcal(burn(60, 100, 400.0, modified = 1), burn(60, 100, 410.0, modified = 2))!!, 1e-9)
    }
}

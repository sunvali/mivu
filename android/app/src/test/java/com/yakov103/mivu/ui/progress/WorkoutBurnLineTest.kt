package com.yakov103.mivu.ui.progress

import com.yakov103.mivu.diary.MealTimePrecision
import com.yakov103.mivu.diary.WorkoutBurnSource
import com.yakov103.mivu.diary.WorkoutKind
import com.yakov103.mivu.diary.WorkoutSession
import java.text.NumberFormat
import java.time.Instant
import java.util.Locale
import java.util.UUID
import org.junit.Assert.assertEquals
import org.junit.Test

class WorkoutBurnLineTest {
    private val number = NumberFormat.getNumberInstance(Locale.US)
    private fun session(kcal: Double?, source: WorkoutBurnSource?) = WorkoutSession(UUID.randomUUID(), UUID.randomUUID(), Instant.EPOCH,
        MealTimePrecision.exact, 1, WorkoutKind.cardio, 30, emptyList(), kcal, source, "Garmin Connect".takeIf { source == WorkoutBurnSource.health })

    @Test fun healthWorkoutsReportActiveCaloriesAndOthersAnEstimate() {
        assertEquals("Active calories: 1,200 kcal", session(1200.0, WorkoutBurnSource.health).burnLine(number))
        assertEquals("No calories from Health", session(null, WorkoutBurnSource.health).burnLine(number))
        assertEquals("Estimated burn: 250 kcal", session(250.0, WorkoutBurnSource.userEstimate).burnLine(number))
        assertEquals("Estimated burn: unknown", session(null, null).burnLine(number))
    }
}

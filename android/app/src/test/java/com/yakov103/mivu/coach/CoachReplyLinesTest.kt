package com.yakov103.mivu.coach

import com.yakov103.mivu.TestResources
import com.yakov103.mivu.diary.DayStatus
import com.yakov103.mivu.diary.GoalRecord
import com.yakov103.mivu.diary.NutritionTotals
import com.yakov103.mivu.diary.NutritionValues
import java.time.LocalDate
import java.time.ZoneId
import java.util.Locale
import java.util.UUID
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test

class CoachReplyLinesTest {
    private val previous = Locale.getDefault()
    @Before fun us() = Locale.setDefault(Locale.US)
    @After fun restore() = Locale.setDefault(previous)

    /** UTC+14: the profile's today can be the device's tomorrow. */
    @Test fun dayTitleIsRelativeToTheProfileZone() {
        val zone = "Pacific/Kiritimati"
        val today = LocalDate.now(ZoneId.of(zone))
        assertEquals("Today", CoachReplyLines.dayTitle(TestResources.english, today.toString(), zone))
        assertEquals("Yesterday", CoachReplyLines.dayTitle(TestResources.english, today.minusDays(1).toString(), zone))
        assertEquals("Oct 17, 2025", CoachReplyLines.dayTitle(TestResources.english, "2025-10-17", zone))
        assertEquals("2026-13-40", CoachReplyLines.dayTitle(TestResources.english, "2026-13-40", zone))
    }

    @Test fun factLineRoundsEatenCaloriesToWholeNumbers() {
        val progress = CoachProgress(
            "2026-10-29", "2026-10-29",
            CoachDailyProgress(
                "2026-10-29", DayStatus.Open,
                NutritionTotals(1142.4, 0.0, 0.0, 0.0, 0),
                GoalRecord(UUID.randomUUID(), "2026-10-29", "UTC", 1, NutritionValues(kcal = 1600.0), null, false),
                NutritionValues(kcal = 457.6), 0,
            ),
            null, WeightProgress("2026-10-29", null, 0, null, null, PlateauReadiness.InsufficientData),
            emptyList(), emptyList(), 0, 0, false,
        )
        assertEquals(
            "Today: 1,142 of 1,600 kcal, about 460 left.",
            CoachReplyLines.factLine(TestResources.english, listOf(progress), emptyList(), emptyList(), false, "2026-10-29"),
        )
    }
}

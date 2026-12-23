package com.yakov103.mivu.ui.progress

import com.yakov103.mivu.diary.GoalRecord
import com.yakov103.mivu.diary.FoodGroup
import com.yakov103.mivu.diary.NutritionValues
import com.yakov103.mivu.diary.PortionValues
import com.yakov103.mivu.diary.TrackingPlan
import java.util.UUID
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class GoalEditorValuesTest {
    private val saved = GoalRecord(UUID.randomUUID(), "2026-10-01", "UTC", 3, NutritionValues(2100.0, 230.0, 120.5, null), 68.0, true)

    @Test fun blankFieldsAreNoTarget() {
        val values = GoalEditorValues.of(null, "2026-10-24").copy(kcal = "2100", protein = "  ")
        assertTrue(values.valid)
        val record = values.record("UTC")
        assertEquals(NutritionValues(2100.0, null, null, null), record.targets)
        assertNull(record.goalWeightKg)
        assertEquals("2026-10-24", record.effectiveLocalDate)
        assertFalse(record.exerciseCreditEnabled)
    }

    @Test fun negativeOrTextIsInvalid() {
        val blank = GoalEditorValues.of(null, "2026-10-24")
        listOf("-5", "0", "abc", "1.5f", "Infinity", "NaN", "1,2,3").forEach { assertFalse(it, blank.copy(kcal = it).valid) }
        assertFalse(blank.copy(weight = "-1").valid)
        assertNull(progressNumber("1e999"))
    }

    @Test fun commaDecimalIsAccepted() {
        assertEquals(72.5, progressNumber(" 72,5 ")!!, 0.0)
        val values = GoalEditorValues.of(null, "2026-10-24").copy(fat = "65,5")
        assertTrue(values.valid)
        assertEquals(65.5, values.record("UTC").targets.fat!!, 0.0)
    }

    @Test fun recordKeepsTheOriginalID() {
        val values = GoalEditorValues.of(saved, saved.effectiveLocalDate)
        assertEquals("2100", values.kcal)
        assertEquals("120.5", values.protein)
        assertEquals("", values.fat)
        assertEquals(3, values.expectedRevision)
        val record = values.copy(kcal = "1900").record("Europe/Paris")
        assertEquals(saved.id, record.id)
        assertEquals(1900.0, record.targets.kcal!!, 0.0)
        assertEquals("Europe/Paris", record.timeZoneID)
        assertTrue(record.exerciseCreditEnabled)
        assertNull(GoalEditorValues.of(null, "2026-10-24").expectedRevision)
    }

    @Test fun hasEditedTargetsIgnoresUntouchedFields() {
        val values = GoalEditorValues.of(saved, saved.effectiveLocalDate)
        assertFalse(values.hasEditedTargets)
        assertTrue(values.copy(fat = "60").hasEditedTargets)
        assertTrue(values.copy(exerciseCredit = false).hasEditedTargets)
        assertFalse(GoalEditorValues.of(null, "2026-10-24").hasEditedTargets)
    }

    private val grams = GoalRecord(UUID.randomUUID(), "2026-01-01", "UTC", 1, NutritionValues(1800.0, 90.0, 65.0, 15.0), null, false)
    private val plan = TrackingPlan("portions", PortionValues(6.0, 5.0, null), PortionValues(15.0, 7.0, 5.0))

    @Test fun portionsGoalRoundTripsAndACalorieEditKeepsThePlan() {
        val values = GoalEditorValues.of(grams.copy(plan = plan), "2026-01-01")
        assertEquals(listOf("6", "", "7"), listOf(values.budget[FoodGroup.carb], values.budget[FoodGroup.fat], values.sizes[FoodGroup.protein]))
        assertFalse(values.hasEditedTargets)
        val edited = values.copy(kcal = "2000").record("UTC")
        assertEquals("hidden gram targets keep their values", plan to NutritionValues(2000.0, 90.0, 65.0, 15.0), edited.plan to edited.targets)
        val off = values.select("calories")
        assertTrue(off.hasEditedTargets)
        assertEquals("switching off keeps the budget and sizes", plan.copy(kind = "calories"), off.record("UTC").plan)
    }

    @Test fun choosingPortionsSuggestsABudgetOnlyTheFirstTime() {
        val values = GoalEditorValues.of(grams, "2026-01-01")
        assertNull("a person who never chose a plan gets none saved", values.record("UTC").plan)
        val on = values.select("portions")
        assertEquals(TrackingPlan("portions", PortionValues(10.0, 5.0, 6.0)), on.record("UTC").plan)
        val again = on.copy(budget = on.budget + (FoodGroup.carb to "4")).select("calories").select("portions")
        assertEquals("4", again.budget[FoodGroup.carb])
        assertEquals("without a saved budget the suggested one returns", on.budget,
            on.copy(budget = on.budget + (FoodGroup.carb to "200")).select("calories").select("portions").budget)
        assertFalse(on.copy(budget = on.budget + (FoodGroup.carb to "101")).valid)
        assertFalse(on.copy(sizes = on.sizes + (FoodGroup.fat to "0.05")).valid)
    }

    @Test fun switchingNeverLeavesAnUnsavableNumberInAHiddenField() {
        val on = GoalEditorValues.of(grams.copy(plan = plan), "2026-01-01")
        val off = on.copy(budget = on.budget + (FoodGroup.carb to "101"), sizes = on.sizes + (FoodGroup.protein to "0")).select("calories")
        assertTrue(off.valid)
        assertEquals(plan.copy(kind = "calories"), off.record("UTC").plan)
        val back = off.copy(carbs = "1.2.3").select("portions")
        assertTrue(back.valid)
        assertEquals(grams.targets, back.record("UTC").targets)
    }

    @Test fun aNewDateCarriesThePlanInEffect() {
        val portions = GoalEditorValues.of(null, "2026-02-01", grams.copy(plan = plan))
        assertEquals("a portions day starts from the goal in effect", grams.targets to plan, portions.record("UTC").run { targets to plan })
        assertFalse(portions.hasEditedTargets)
        val kept = plan.copy(kind = "calories")
        val calories = GoalEditorValues.of(null, "2026-02-01", grams.copy(plan = kept))
        assertEquals("a grams day starts blank, with the plan kept for later", NutritionValues() to kept, calories.record("UTC").run { targets to plan })
        assertEquals("turning portions on never drops targets", grams.targets, calories.select("portions").record("UTC").targets)
    }
}

package com.yakov103.mivu.ui.coach

import com.yakov103.mivu.TestResources
import com.yakov103.mivu.coach.CoachCommittedItem
import com.yakov103.mivu.coach.CoachCommittedReceipt
import com.yakov103.mivu.diary.AnalysisOutput
import com.yakov103.mivu.diary.CoachReceiptTarget
import com.yakov103.mivu.diary.DiaryMeal
import com.yakov103.mivu.diary.FoodCheck
import com.yakov103.mivu.diary.FoodGroup
import com.yakov103.mivu.diary.FoodItem
import com.yakov103.mivu.diary.MealSubmission
import com.yakov103.mivu.diary.NutritionProvenance
import com.yakov103.mivu.diary.NutritionValues
import com.yakov103.mivu.diary.Portions
import com.yakov103.mivu.diary.SubmissionState
import com.yakov103.mivu.diary.TrackingPlan
import java.time.Instant
import java.util.Locale
import java.util.UUID
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class CoachReceiptPresentationTest {
    private val turnID = UUID.randomUUID()
    private val item = FoodItem(UUID.randomUUID(), "Synthetic toast", 2.0, "slice", NutritionValues(160.0, 28.0, 6.0, 2.5),
        NutritionProvenance.estimate, "", true, emptyMap())

    @Before fun locale() = Locale.setDefault(Locale.US)

    private fun committed(item: FoodItem) = CoachCommittedItem(item.id, item.name, item.quantity, item.unit, item.nutrition, item.provenance, item.uncertain)
    private fun receipt(items: List<CoachCommittedItem> = listOf(committed(item))) = CoachCommittedReceipt("${turnID}/food/2026-10-24", turnID,
        mealID = UUID.randomUUID(), committedRevision = 3, targetLocalDate = "2026-10-24", items = items, submissionState = SubmissionState.saved)
    private fun meal(items: List<FoodItem>) = DiaryMeal(UUID.randomUUID(), UUID.randomUUID(), Instant.EPOCH, Instant.EPOCH, 2, null, null, items,
        emptyList(), listOf(MealSubmission(UUID.randomUUID(), 0, "", emptyList(), false, SubmissionState.saved)))

    @Test fun savedFoodHeaderAndMacros() {
        val p = CoachReceiptPresentation(TestResources.english, receipt(), CoachReceiptTarget.Meal(meal(listOf(item)), "2026-10-24"))
        assertEquals("Saved food", p.committedStatus)
        assertEquals("160 kcal", p.committedNutrition)
        assertEquals("Carbs 28 g · Protein 6 g · Fat 2.5 g", p.committedMacros)
        assertEquals("Estimated nutrition", p.estimateLabel)
        assertEquals(listOf(CoachReceiptPresentation.ItemRow("Synthetic toast", "2 slice", "160", nutrition = NutritionValues(160.0, 28.0, 6.0, 2.5))), p.itemRows)
        assertNull(p.nutritionCompleteness)
        assertNull(p.targetNotice)
        assertNull(p.changeNotice)
    }

    @Test fun labelOnlyMealsSayTheyCameFromThePackage() {
        val label = committed(item.copy(provenance = NutritionProvenance.confirmedLabel))
        assertEquals("From package label", CoachReceiptPresentation(TestResources.english, receipt(listOf(label)), CoachReceiptTarget.Loading).estimateLabel)
        val mixed = receipt(listOf(label, committed(item.copy(id = UUID.randomUUID()))))
        assertEquals("Estimated nutrition", CoachReceiptPresentation(TestResources.english, mixed, CoachReceiptTarget.Loading).estimateLabel)
    }

    @Test fun unknownNutrientLabelled() {
        val partial = item.copy(nutrition = NutritionValues(kcal = 160.0))
        val p = CoachReceiptPresentation(TestResources.english, receipt(listOf(committed(partial))), CoachReceiptTarget.Loading)
        assertEquals("Carbs unknown · Protein unknown · Fat unknown", p.committedMacros)
        assertEquals("Some nutrients unknown", p.nutritionCompleteness)
        assertEquals("Loading current record", p.targetNotice)
        assertEquals("Energy unknown", CoachReceiptPresentation(TestResources.english, receipt(listOf(committed(item.copy(nutrition = NutritionValues())))),
            CoachReceiptTarget.Unavailable).committedNutrition)
    }

    @Test fun committedMacrosAddOnlyKnownValues() {
        val first = committed(item.copy(nutrition = NutritionValues(100.0, 0.0, 10.5, 2.0)))
        val second = committed(item.copy(id = UUID.randomUUID(), nutrition = NutritionValues(50.0, 0.0, 4.5, 3.0)))
        fun present(vararg items: CoachCommittedItem) = CoachReceiptPresentation(TestResources.english, receipt(items.toList()), CoachReceiptTarget.Loading)
        val noProtein = second.copy(nutrition = second.nutrition!!.copy(protein = null))
        var p = present(first, noProtein)
        assertEquals("150 kcal", p.committedNutrition)
        assertEquals("Carbs 0 g · Protein 10.5 g · Fat 5 g", p.committedMacros)
        assertEquals("Some nutrients unknown", p.nutritionCompleteness)
        p = present(first.copy(nutrition = null), noProtein)
        assertEquals("50 kcal", p.committedNutrition)
        assertEquals("Carbs 0 g · Protein unknown · Fat 3 g", p.committedMacros)
        p = present(first.copy(nutrition = null), second.copy(nutrition = null))
        assertEquals("Energy unknown", p.committedNutrition)
        assertEquals("Carbs unknown · Protein unknown · Fat unknown", p.committedMacros)
    }

    @Test fun editedAndMovedNotice() {
        val moved = CoachReceiptPresentation(TestResources.english, receipt(), CoachReceiptTarget.Meal(meal(listOf(item)), "2026-10-23"))
        assertEquals("Moved to Oct 23", moved.changeNotice)
        val edited = meal(listOf(item.copy(quantity = 3.0)))
        assertEquals("Edited · moved to Oct 23", CoachReceiptPresentation(TestResources.english, receipt(), CoachReceiptTarget.Meal(edited, "2026-10-23")).changeNotice)
        assertEquals("Edited later", CoachReceiptPresentation(TestResources.english, receipt(), CoachReceiptTarget.Meal(edited, "2026-10-24")).changeNotice)
    }

    @Test fun weightLabel() {
        val weight = CoachCommittedReceipt("${turnID}/weight/2026-10-24", turnID, weightID = UUID.randomUUID(), committedRevision = 3,
            weightValue = 71.5, weightUnit = "kg")
        assertEquals("Weight saved · 71.5 kg", CoachReceiptPresentation(TestResources.english, weight, CoachReceiptTarget.Unavailable).weightLabel)
        assertEquals("Weight saved", CoachReceiptPresentation(TestResources.english, weight.copy(weightValue = null), CoachReceiptTarget.Unavailable).weightLabel)
        assertNull(CoachReceiptPresentation(TestResources.english, weight.copy(operationKey = "${turnID}/delete_weight/x"), CoachReceiptTarget.Unavailable).weightLabel)
        assertNull(CoachReceiptPresentation(TestResources.english, receipt(), CoachReceiptTarget.Unavailable).weightLabel)
    }

    private fun removal(write: String, mealID: UUID? = null, weightID: UUID? = null, workoutID: UUID? = null) =
        CoachCommittedReceipt("$turnID/$write", turnID, mealID = mealID, weightID = weightID, workoutID = workoutID, committedRevision = 3)

    @Test fun removalsReadRemovedAndOnlyOfferUndo() {
        val meal = removal("delete_meal/${UUID.randomUUID()}", mealID = UUID.randomUUID())
        val weight = removal("delete_weight/${UUID.randomUUID()}", weightID = UUID.randomUUID())
        val workout = removal("delete_workout/${UUID.randomUUID()}", workoutID = UUID.randomUUID())
        for (receipt in listOf(meal, weight, workout)) {
            val p = CoachReceiptPresentation(TestResources.english, receipt, CoachReceiptTarget.Unavailable)
            assertEquals("Removed", p.committedStatus)
            assertTrue(p.isRemoval)
            assertTrue(CoachReceiptPresentation.showsCard(receipt))
        }
        assertEquals("Photo removed", CoachReceiptPresentation(TestResources.english, removal("delete_photo/a/b", mealID = UUID.randomUUID()), CoachReceiptTarget.Loading).committedStatus)
    }

    @Test fun anUndoOfARemovalIsNotLabelledRemoved() {
        val undone = removal("undo/$turnID/delete_meal/${UUID.randomUUID()}", mealID = UUID.randomUUID())
        assertFalse(CoachReceiptPresentation(TestResources.english, undone, CoachReceiptTarget.Loading).isRemoval)
        assertEquals("Recorded operation", CoachReceiptPresentation(TestResources.english, undone, CoachReceiptTarget.Loading).committedStatus)
        assertTrue(CoachReceiptPresentation.showsCard(removal("undo/$turnID/food/2026-10-24")))
    }

    @Test fun ordinaryReceiptsKeepTheirCardRule() {
        assertFalse(CoachReceiptPresentation.showsCard(removal("start_day")))
        assertTrue(CoachReceiptPresentation.showsCard(receipt()))
    }

    @Test fun cardShowsTheMarkAsItIsNowAfterACorrection() {
        val marked = item.copy(checks = listOf(FoodCheck("gluten", FoodCheck.Level.contains, "Synthetic."), FoodCheck("a later allergen", FoodCheck.Level.may, "Synthetic.")))
        val receipt = receipt(listOf(committed(marked).copy(checks = marked.checks)))
        val loading = CoachReceiptPresentation(TestResources.english, receipt, CoachReceiptTarget.Loading)
        assertEquals("an unknown subject shows nothing", listOf(marked.checks!![0]), loading.itemRows.single().checks)
        val fixed = marked.copy(checks = listOf(FoodCheck("gluten", FoodCheck.Level.notExpected, "", confirmed = true)))
        val now = CoachReceiptPresentation(TestResources.english, receipt, CoachReceiptTarget.Meal(meal(listOf(fixed)), "2026-10-24"))
        assertEquals(fixed.checks, now.itemRows.single().checks)
        assertEquals("Edited later", now.changeNotice)
        val dropped = CoachReceiptPresentation(TestResources.english, receipt, CoachReceiptTarget.Meal(meal(listOf(item)), "2026-10-24"))
        assertTrue(dropped.itemRows.single().checks.isEmpty())
        val deletedFood = CoachReceiptPresentation(TestResources.english, receipt, CoachReceiptTarget.Meal(meal(emptyList()), "2026-10-24"))
        assertTrue("a deleted food must not get Pip's old mark back", deletedFood.itemRows.single().checks.isEmpty())
        assertTrue(CoachReceiptPresentation(TestResources.english, receipt, CoachReceiptTarget.Unavailable).itemRows.single().checks.isEmpty())
    }

    @Test fun aDeletedFoodCountsNoPortionsAndAReviewNeverHidesASavedFoodsMark() {
        val mark = FoodCheck("gluten", FoodCheck.Level.contains, "Synthetic.")
        val toast = item.copy(checks = listOf(mark), groups = listOf("carb"))
        val receipt = receipt(listOf(committed(toast).copy(checks = toast.checks, groups = toast.groups)))
        fun row(target: CoachReceiptTarget) = CoachReceiptPresentation(TestResources.english, receipt, target).itemRows.single()
        fun counts(target: CoachReceiptTarget) = row(target).let { Portions.counts(it.groups, it.nutrition, TrackingPlan.DEFAULT_SIZES) }
        val saved = CoachReceiptTarget.Meal(meal(listOf(toast)), "2026-10-24")
        listOf(saved, CoachReceiptTarget.Loading, CoachReceiptTarget.Failed).forEach { assertEquals(mapOf(FoodGroup.carb to "2"), counts(it)) }
        assertNull("deleted from the meal", counts(CoachReceiptTarget.Meal(meal(emptyList()), "2026-10-24")))
        assertNull("the whole meal is gone", counts(CoachReceiptTarget.Unavailable))
        assertNull("the meal's own grouping, never the receipt's", row(CoachReceiptTarget.Meal(meal(listOf(toast.copy(groups = null))), "2026-10-24")).groups)
        val submission = MealSubmission(UUID.randomUUID(), 2, "", emptyList(), true, SubmissionState.awaitingReview)
        val reviewing = saved.meal.copy(submissions = listOf(submission.copy(proposal = AnalysisOutput(1, UUID.randomUUID(), saved.meal.id, submission.id, 2,
            listOf(item.copy(id = UUID.randomUUID()))))))
        val kept = row(CoachReceiptTarget.Meal(reviewing, "2026-10-24"))
        assertEquals("still in the meal until the review is accepted", listOf(mark) to false, kept.checks to kept.removed)
        assertTrue("the row says why it has no mark", row(CoachReceiptTarget.Meal(meal(emptyList()), "2026-10-24")).removed)

        val half = saved.meal.copy(submissions = listOf(submission.copy(proposal = AnalysisOutput(1, UUID.randomUUID(), saved.meal.id, submission.id, 2,
            listOf(toast.copy(nutrition = NutritionValues(80.0, 14.0), checks = null))))))
        val proposal = CoachReceiptPresentation(TestResources.english, receipt.copy(submissionState = SubmissionState.awaitingReview), CoachReceiptTarget.Meal(half, "2026-10-24")).itemRows.single()
        assertEquals("the correction's own card shows what it proposes", emptyList<FoodCheck>() to NutritionValues(80.0, 14.0), proposal.checks to proposal.nutrition)
        val neverSaved = saved.meal.copy(items = emptyList(), revision = 0)
        listOf(CoachReceiptTarget.Meal(half, "2026-10-24") to "a correction not accepted changes nothing",
            CoachReceiptTarget.Meal(neverSaved, "2026-10-24") to "a meal never saved lost no food").forEach { (target, why) ->
            assertEquals(why, Triple(listOf(mark), mapOf(FoodGroup.carb to "2"), false), Triple(row(target).checks, counts(target), row(target).removed))
        }
    }
}

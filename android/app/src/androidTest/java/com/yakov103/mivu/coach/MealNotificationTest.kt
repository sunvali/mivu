package com.yakov103.mivu.coach

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.yakov103.mivu.diary.AnalysisOutput
import com.yakov103.mivu.diary.DiaryMeal
import com.yakov103.mivu.diary.FoodItem
import com.yakov103.mivu.diary.MealSubmission
import com.yakov103.mivu.diary.NutritionValues
import com.yakov103.mivu.diary.SubmissionState
import com.yakov103.mivu.ui.today.TodayFixture
import java.time.Instant
import java.util.UUID
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** iOS `MealNotificationTests`. Synthetic foods only; the posting itself is [CoachReplyFollowTest]. */
class MealNotificationTest {
    private val context: Context = ApplicationProvider.getApplicationContext()
    private fun food(name: String, kcal: Double?, protein: Double? = 14.0) =
        TodayFixture.item(name, 0.0, protein, 58.0, 9.0).let { it.copy(nutrition = NutritionValues(kcal, 58.0, protein, 9.0)) }
    private fun meal(vararg items: FoodItem) =
        DiaryMeal(UUID.randomUUID(), UUID.randomUUID(), Instant.now(), Instant.now(), 1, items = items.toList(), photos = emptyList(), submissions = emptyList())
    private fun text(vararg items: FoodItem) = MealNotification.text(context, meal(*items))

    @Test fun namesTheFoodsAndTheirTotal() {
        assertEquals("Oats logged" to "380 kcal\nProtein 14g · Carbs 58g · Fat 9g", text(food("Oats", 380.0)))
        assertEquals("Oats and Tea logged", text(food("Oats", 380.0), food("Tea", 2.0))!!.first)
        assertEquals("Oats, Tea and 2 more logged", text(food("Oats", 380.0), food("Tea", 2.0), food("Jam", 40.0), food("Fig", 30.0))!!.first)
        assertNull(text())
    }

    /** A food without calories is left out of the sum, so the notification must not state it as the meal's total. */
    @Test fun aFoodWithoutCaloriesMakesTheTotalAFloor() {
        assertEquals("At least 380 kcal\nProtein ≥14g · Carbs 116g · Fat 18g", text(food("Oats", 380.0), food("Jam", null, null))!!.second)
        assertEquals("Calories not known yet\nProtein — · Carbs 58g · Fat 9g", text(food("Jam", null, null))!!.second)
    }

    @Test fun anEstimateAwaitingReviewAsksForIt() {
        fun review(vararg items: FoodItem): Pair<String, String>? {
            val m = meal()
            val output = AnalysisOutput(1, UUID.randomUUID(), m.id, UUID.randomUUID(), 1, items.toList())
            return MealNotification.text(context, m.copy(submissions = listOf(
                MealSubmission(UUID.randomUUID(), 1, "", emptyList(), true, SubmissionState.awaitingReview, output))))
        }
        assertEquals("Oats is ready to review" to "About 380 kcal · Tap to review\nProtein 14g · Carbs 58g · Fat 9g", review(food("Oats", 380.0)))
        assertEquals("At least 380 kcal · Tap to review", review(food("Oats", 380.0), food("Jam", null))!!.second.lines()[0])
        assertEquals("Tap to review", review(food("Jam", null))!!.second.lines()[0])
    }
}

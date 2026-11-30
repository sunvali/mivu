package com.yakov103.mivu.ui.today

import androidx.activity.ComponentActivity
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import com.yakov103.mivu.diary.DiaryMeal
import com.yakov103.mivu.diary.FoodItem
import com.yakov103.mivu.diary.MealSubmission
import com.yakov103.mivu.diary.MealTitle
import com.yakov103.mivu.diary.NutritionProvenance
import com.yakov103.mivu.diary.NutritionValues
import com.yakov103.mivu.diary.SubmissionState
import com.yakov103.mivu.ui.theme.MivuTheme
import java.time.Instant
import java.util.UUID
import org.junit.Rule
import org.junit.Test

/** Synthetic meals only: the Today and Diary row names a mixed meal with the Coach's title while its foods still match. */
class MealTitleRowTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    private fun food(name: String) = FoodItem(UUID.randomUUID(), name, 1.0, "portion", NutritionValues(kcal = 100.0), NutritionProvenance.estimate, "Synthetic", true, emptyMap())
    private fun meal(items: List<FoodItem>, title: MealTitle?) = DiaryMeal(UUID.randomUUID(), UUID.randomUUID(), Instant.EPOCH, Instant.EPOCH, 1, null, null,
        items, emptyList(), listOf(MealSubmission(UUID.randomUUID(), 0, "", emptyList(), false, SubmissionState.saved)), title)

    private fun show(meal: DiaryMeal) = compose.setContent { MivuTheme { MealRow(meal, { _, _ -> null }) } }

    @Test fun titledMealShowsItsTitle() {
        val foods = listOf(food("Eggs"), food("Toast"))
        show(meal(foods, MealTitle.of("Egg breakfast", foods.map { it.name })))
        compose.onNodeWithText("Egg breakfast").assertIsDisplayed()
    }

    @Test fun staleTitleFallsBackToTheFoodNamesAndSpeaksTheCount() {
        val foods = listOf(food("Eggs"), food("Toast"), food("Tea"), food("Jam"))
        show(meal(foods, MealTitle.of("Egg breakfast", listOf("Eggs", "Toast"))))
        compose.onNodeWithText("Eggs, Toast +2").assertIsDisplayed()
        compose.onNode(hasContentDescription("Eggs, Toast and 2 more")).assertExists()
    }
}

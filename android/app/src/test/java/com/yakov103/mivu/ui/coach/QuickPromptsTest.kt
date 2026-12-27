package com.yakov103.mivu.ui.coach

import com.yakov103.mivu.TestResources
import com.yakov103.mivu.R
import com.yakov103.mivu.coach.CoachCommittedItem
import com.yakov103.mivu.diary.DiaryMeal
import com.yakov103.mivu.diary.FoodItem
import com.yakov103.mivu.diary.MealTimePrecision
import com.yakov103.mivu.diary.NutritionProvenance
import com.yakov103.mivu.diary.NutritionValues
import com.yakov103.mivu.diary.RecentMeal
import java.time.LocalDateTime
import java.time.ZoneId
import java.util.UUID
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** The rules iOS pins in QuickPromptsTests, without its notice and open-Duo cases. */
class QuickPromptsTest {
    private val zone = ZoneId.of("Asia/Jerusalem")

    private fun meal(day: Int = 17, hour: Int, foods: List<Triple<String, Double, String>> = listOf(Triple("oats", 1.0, "bowl")), kcal: Double? = 320.0): DiaryMeal {
        val at = LocalDateTime.of(2026, 11, day, hour, 10).atZone(zone).toInstant()
        val items = foods.map { (name, quantity, unit) ->
            FoodItem(UUID.randomUUID(), name, quantity, unit, NutritionValues(kcal?.div(foods.size)), NutritionProvenance.estimate, "", false, emptyMap())
        }
        return DiaryMeal(UUID.randomUUID(), UUID.randomUUID(), at, at, 1, items = items, photos = emptyList(), submissions = emptyList())
    }

    private fun recent(vararg meals: DiaryMeal) = meals.map { RecentMeal(it.eatenAt.atZone(zone).toLocalDate().toString(), it) }

    private fun chips(hour: Int, today: List<DiaryMeal> = emptyList(), recent: List<RecentMeal> = emptyList(),
        targets: NutritionValues? = NutritionValues(kcal = 2000.0), weighed: Boolean = false, latest: QuickPromptLatest? = null,
        card: Boolean = false, limit: Int = 4, hidden: Set<String> = emptySet(), canSuggest: Boolean = true) =
        QuickPrompts.choose(TestResources.english, QuickPromptInput(hour, QuickPromptDiary(UUID.randomUUID(), "2026-11-16", zone, today, recent, targets, weighed),
            latest, card, limit, hidden, canSuggest))

    private fun ids(prompts: List<QuickPrompt>) = prompts.map { it.id }

    private fun logged(meal: DiaryMeal) = QuickPromptLatest.Meal(meal.id, meal.items.map { CoachCommittedItem(it.id, it.name, it.quantity, it.unit) })

    @Test fun yesterdaysMealInThisSlotLeads() {
        val source = meal(16, 8)
        val chips = chips(8, recent = recent(source))
        assertEquals(listOf("relog", "ask.yesterday", "log.slot", "log.weight"), ids(chips))
        assertEquals(R.string.prompt_same_breakfast, chips[0].title)
        assertEquals(320, chips[0].kcal)
        assertEquals(QuickPrompt.Action.Relog(source, "oats 1 bowl", R.string.prompt_breakfast_foods), chips[0].action)
    }

    @Test fun aFrequentMealIsUsedWhenYesterdayHasNone() {
        val older = meal(10, 19, listOf(Triple("Rice", 1.0, "cup"), Triple("chicken", 150.0, "g")))
        val newer = meal(12, 19, listOf(Triple("chicken ", 150.0, "g"), Triple("rice", 1.0, "cup")))
        val other = meal(14, 19, listOf(Triple("pasta", 1.0, "bowl")))
        val chip = chips(20, recent = recent(other, newer, older)).first()
        assertEquals(R.string.prompt_usual_dinner, chip.title)
        assertEquals(newer, (chip.action as QuickPrompt.Action.Relog).meal)
        assertFalse("one time is not usual", "relog" in ids(chips(20, recent = recent(other))))
    }

    @Test fun afterAMealTheFollowUpsLeadUntilItChanges() {
        val lunch = meal(hour = 13)
        val chips = chips(13, listOf(lunch), latest = logged(lunch))
        assertEquals(listOf("ask.calories", "fix.portion", "add.drink"), ids(chips))
        assertEquals(QuickPrompt.Action.Fill(R.string.prompt_lunch_smaller), chips[1].action)
        val edited = lunch.copy(items = lunch.items.map { it.copy(quantity = 2.0) })
        assertEquals(listOf("ask.calories", "log.snack", "log.weight", "ask.better"), ids(chips(13, listOf(edited), latest = logged(lunch))))
        assertEquals("ask.balanced", chips(13, listOf(lunch), targets = null, latest = logged(lunch)).first().id)
    }

    @Test fun aQuestionStaysInTheFirstTwo() {
        val source = recent(meal(16, 13))
        assertEquals(listOf("relog", "ask.calories", "log.slot", "log.weight"), ids(chips(13, recent = source)))
        assertEquals(listOf("relog", "ask.calories"), ids(chips(13, recent = source, limit = 2)))
        assertEquals(listOf("relog", "log.slot", "log.weight", "ask.order"), ids(chips(13, recent = source, hidden = setOf("ask.calories"))))
    }

    @Test fun whatToOrderOpensTheCameraBeforeTheSlotIsLogged() {
        val chip = chips(13).last()
        assertEquals("ask.order", chip.id)
        assertEquals(QuickPrompt.Action.Camera(R.string.prompt_what_to_order_fill), chip.action)
        assertFalse(chip.sends)
        assertFalse("ask.order" in ids(chips(13, listOf(meal(hour = 12)), limit = 9)))
        assertFalse("ask.order" in ids(chips(13, hidden = setOf("ask.order"))))
    }

    /** The on-device model only logs food and says what is left, so nothing else is offered. */
    @Test fun onDeviceCoachOffersOnlyWhatItCanDo() {
        assertEquals(listOf("ask.calories", "log.slot"), ids(chips(13, limit = 9, canSuggest = false)))
        assertEquals(listOf("ask.calories", "log.slot"), ids(chips(9, limit = 9, canSuggest = false)))
        assertEquals(listOf("relog", "ask.calories", "log.slot"), ids(chips(8, recent = recent(meal(16, 8)), limit = 9, canSuggest = false)))
        val dinner = meal(hour = 19)
        assertEquals(
            listOf("ask.calories", "add.drink"),
            ids(chips(19, listOf(dinner), targets = NutritionValues(kcal = 2000.0, protein = 100.0), latest = logged(dinner), limit = 9, canSuggest = false)),
        )
        assertEquals(listOf("add.drink"), ids(chips(19, listOf(dinner), targets = null, latest = logged(dinner), limit = 9, canSuggest = false)))
    }

    @Test fun aNewDiaryWithoutAGoalAsksNothing() {
        val chips = chips(13, targets = null)
        assertEquals(listOf("log.slot", "log.weight", "ask.order", "ask.eat"), ids(chips))
        assertTrue(chips.none { it.sends })
    }

    @Test fun anEveningShortOnProteinAsksForIdeas() {
        val targets = NutritionValues(kcal = 2000.0, protein = 100.0)
        assertTrue("ask.protein" in ids(chips(20, targets = targets)))
        val enough = meal(hour = 13).let { m -> m.copy(items = m.items.map { it.copy(nutrition = NutritionValues(kcal = 500.0, protein = 80.0)) }) }
        assertTrue("ask.calories" in ids(chips(20, listOf(enough), targets = targets)))
    }

    @Test fun weightChipLeavesOnceWeighedOrWhileTheMorningCardAsks() {
        assertFalse("log.weight" in ids(chips(8, weighed = true)))
        assertFalse("log.weight" in ids(chips(8, card = true)))
        assertEquals("ask.trend", chips(8, weighed = true, latest = QuickPromptLatest.Weight).first().id)
        assertEquals("ask.calories", chips(8, latest = QuickPromptLatest.Workout).first().id)
    }

    @Test fun mealsWithoutATimeOrCaloriesAreNotOffered() {
        assertFalse("relog" in ids(chips(8, recent = recent(meal(16, 8).copy(timePrecision = MealTimePrecision.dateOnly)))))
        assertFalse("relog" in ids(chips(8, recent = recent(meal(16, 8, kcal = null)))))
    }
}

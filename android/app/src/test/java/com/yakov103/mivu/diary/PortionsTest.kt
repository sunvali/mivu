package com.yakov103.mivu.diary

import com.yakov103.mivu.coach.CoachCommand
import com.yakov103.mivu.coach.CoachContext
import com.yakov103.mivu.coach.CoachEngine
import com.yakov103.mivu.coach.CoachError
import com.yakov103.mivu.coach.CoachManualEdit
import com.yakov103.mivu.coach.CoachPlanEdit
import com.yakov103.mivu.coach.CoachPortionEdit
import com.yakov103.mivu.coach.CoachPortions
import com.yakov103.mivu.coach.CoachToolCall
import com.yakov103.mivu.coach.CoachTools
import com.yakov103.mivu.coach.CoachWrite
import com.yakov103.mivu.coach.commandFingerprint
import java.time.Instant
import java.util.UUID
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

/** Port of iOS PortionsTests. */
class PortionsTest {
    private val sizes = TrackingPlan.DEFAULT_SIZES
    private fun food(carbs: Double? = 1.0, protein: Double? = 13.0, fat: Double? = 10.0, groups: List<String>? = null) = FoodItem(UUID.randomUUID(),
        "Synthetic eggs", 2.0, "piece", NutritionValues(143.0, carbs, protein, fat), NutritionProvenance.estimate, "Synthetic", true, emptyMap(), groups = groups)
    private fun goal(plan: TrackingPlan? = null) = GoalRecord(UUID.randomUUID(), "2026-11-30", "Asia/Jerusalem", 1, NutritionValues(1800.0), null, false, plan)
    private fun used(vararg foods: FoodItem, sizes: PortionValues = this.sizes) = Portions.used(foods.toList(), sizes)

    @Test fun aFoodCountsOnlyInItsGroups() {
        assertEquals(PortionValues(0.0, 1.0, 0.0), used(food(groups = listOf("protein"))))
        assertEquals("never grouped: from its grams", PortionValues(1.0 / 15, 1.0, 2.0), used(food()))
        assertEquals("free", PortionValues(0.0, 0.0, 0.0), used(food(groups = emptyList())))
        assertEquals("an unknown group counts nothing", PortionValues(2.0, 0.0, 0.0), used(food(carbs = 30.0, groups = listOf("carb", "dairy"))))
        assertEquals("an unknown nutrient counts nothing", 0.0, used(food(carbs = null, groups = listOf("carb"))).carb)
        assertEquals("a missing size never divides by zero", 0.0, used(food(groups = listOf("protein")), sizes = sizes.copy(protein = null)).protein)
        assertEquals("2", Portions.shown(used(food(groups = listOf("protein")), sizes = sizes.copy(protein = 7.0)).protein!!))
    }

    @Test fun portionsShowToTheNearestHalf() {
        assertEquals(listOf("0", "½", "1½", "3"), listOf(0.24, 0.25, 1.5, 3.0).map { Portions.shown(it).filterNot { c -> c in "\u2066\u2069" } })
        val hebrew = "נותרו ${Portions.shown(6.5)}"
        val order = java.text.Bidi(hebrew, java.text.Bidi.DIRECTION_RIGHT_TO_LEFT)
        assertEquals("6½ must not read as ½6 in Hebrew", order.getLevelAt(hebrew.indexOf('6')), order.getLevelAt(hebrew.indexOf('½')))
        val small = food(carbs = 4.5, groups = listOf("carb"))
        assertEquals("totals add before rounding", listOf("½", "½"), listOf(used(small), used(small, small)).map { Portions.shown(it.carb!!) })
        assertEquals(listOf("0", "0"), listOf(Double.POSITIVE_INFINITY, Double.NaN).map { Portions.shown(it) })
        assertTrue(Portions.shown(1e300).isNotEmpty())
    }

    @Test fun whatIsLeftFollowsTheNumberShown() {
        assertEquals(listOf(2.0, 2.0, -0.5, 0.0), listOf(Portions.gap(3.0, 5.0), Portions.gap(3.2, 5.0), Portions.gap(3.5, 3.0), Portions.gap(3.0, 3.0)))
        assertEquals("from the budget shown: 8 of 1½ is 6½ over, 1½ of 1½ is not over", listOf(-6.5, 0.0, 0.0),
            listOf(Portions.gap(8.0, 1.25), Portions.gap(1.5, 1.25), Portions.gap(1.0, 1.2)))
        assertEquals(CoachPortions(PortionValues(1.0, 1.0, 0.0), PortionValues(1.0, 3.5, 0.0), PortionValues(5.0, -0.5, null)),
            CoachPortions.of(PortionValues(1.1, 0.9, 0.1), PortionValues(1.1, 3.4, 0.2), PortionValues(6.0, 3.0, null)))
    }

    @Test fun aFoodsCountsNameWhatItCost() {
        assertEquals(mapOf(FoodGroup.protein to "1"), Portions.counts(listOf("protein"), NutritionValues(null, 1.0, 13.0, 10.0), sizes))
        assertEquals(emptyMap<FoodGroup, String>(), Portions.counts(emptyList(), NutritionValues(carbs = 8.0), sizes))
        assertEquals(mapOf(FoodGroup.carb to "2", FoodGroup.fat to "1"), Portions.counts(null, NutritionValues(null, 30.0, 2.0, 5.0), sizes))
        assertNull("a count that shows as zero has no pill, and is not free", Portions.counts(listOf("carb"), NutritionValues(carbs = 2.0), sizes))
    }

    @Test fun chipsToggleGroupsInOneOrder() {
        assertEquals(listOf("protein"), Portions.toggling(FoodGroup.protein, null))
        assertEquals(listOf("protein", "carb"), Portions.toggling(FoodGroup.protein, listOf("carb")))
        assertEquals("deselecting the last group leaves a free food", emptyList<String>(), Portions.toggling(FoodGroup.protein, listOf("protein")))
    }

    @Test fun suggestedBudgetAddsUpToTheCalorieGoal() {
        assertEquals(PortionValues(10.0, 5.0, 6.0), TrackingPlan.suggestedBudget(NutritionValues(1800.0, 200.0, 130.0, 60.0), sizes))
        assertEquals(PortionValues(8.5, 4.5, 5.0), TrackingPlan.suggestedBudget(NutritionValues(1540.0, 142.0, 128.0, 51.0), sizes))
        assertEquals(10.5, TrackingPlan.suggestedBudget(NutritionValues(1800.0), sizes.copy(protein = 6.5)).protein)
        assertEquals("without calories, grams by size", PortionValues(6.0, 5.0, 3.0), TrackingPlan.suggestedBudget(NutritionValues(null, 90.0, 65.0, 15.0), sizes))
        assertEquals(PortionValues(6.5), TrackingPlan.suggestedBudget(NutritionValues(carbs = 100.0), sizes))
    }

    @Test fun turningOnKeepsAnEarlierBudgetAndFillsAnEmptyOne() {
        val targets = NutritionValues(null, 90.0, 65.0, 15.0)
        val earlier = TrackingPlan("calories", PortionValues(4.0, 4.0, 2.0))
        assertEquals(earlier.copy(kind = "portions"), earlier.turnedOn(targets))
        assertEquals(TrackingPlan("portions", PortionValues(6.0, 5.0, 3.0)), TrackingPlan("calories").turnedOn(targets))
        listOf(null, earlier, TrackingPlan("points")).forEach { assertNull(goal(it).portionPlan) }
    }

    @Test fun storedPlansFromOtherBuildsLoad() {
        val points = SwiftJson.decodeFromString(TrackingPlan.serializer(), """{"kind":"points","budget":{},"sizes":{"carb":15,"protein":13,"fat":5}}""")
        assertTrue("a newer kind loads and reads as calories", validPlan(points) && !points.isPortions)
        assertFalse("plan" in SwiftJson.encodeToString(GoalRecord.serializer(), goal()))
    }

    @Test fun invalidPlansAndGroupsAreRejected() {
        val plan = TrackingPlan("portions", PortionValues(6.0, 5.0, 3.0))
        assertTrue(validPlan(plan))
        listOf(plan.copy(sizes = sizes.copy(protein = 0.0)), plan.copy(sizes = sizes.copy(carb = 1001.0)), plan.copy(sizes = sizes.copy(fat = null)),
            plan.copy(sizes = sizes.copy(fat = 0.05)), plan.copy(budget = PortionValues(carb = -1.0)), plan.copy(budget = PortionValues(fat = 101.0)),
            plan.copy(kind = ""), plan.copy(kind = "k".repeat(41))).forEach { assertFalse(it.toString(), validPlan(it)) }
        validateItems(listOf(food(groups = listOf("carb", "dairy"))))
        listOf(List(9) { "carb" }, listOf("")).forEach { assertThrows(DiaryError.InvalidData::class.java) { validateItems(listOf(food(groups = it))) } }
    }

    // Pip's tools

    private fun parse(name: String, arguments: String, meals: List<CoachContext.Meal> = emptyList()) =
        (CoachTools.parse(CoachToolCall(name, name, name, "mivu", arguments), meals, emptyList(), emptyList(), emptyList()) as CoachCommand.Write).write
    private fun logged(groups: String) = (parse("log_food",
        """{"target_local_date":"2027-01-15","items":[{"name":"Synthetic eggs","quantity":2,"unit":"piece","kcal":143,"carbs":1,"protein":13,"fat":10,"groups":$groups}]}""")
        as CoachWrite.Food).items.single().groups
    private fun goalsWrite(plan: String) = parse("set_goals", """{"effective_local_date":"2027-01-15","targets":[],"plan":$plan}""")
    private fun goalsEdit(plan: String) = ((goalsWrite(plan) as CoachWrite.Manual).edit as CoachManualEdit.Goals).plan

    @Test fun loggedFoodKeepsItsGroupsAndABadValueNeverBlocksIt() {
        assertEquals("stored in one order", listOf("carb", "fat"), logged("""["fat","carb"]"""))
        assertEquals("free", emptyList<String>(), logged("[]"))
        listOf("""["dairy"]""", """"protein"""", """["carb","carb"]""", "null", "7", "[7]").forEach { assertNull(it, logged(it)) }
    }

    @Test fun toolsCarryGroupsOnlyForAPortionsGoal() {
        val base = CoachTools.declarations().toString()
        assertFalse("\"groups\"" in base || "\"plan\"" in base)
        val grams = CoachTools.declarations(checking = emptyList()).toString()
        assertTrue("Pip can switch portions on", "\"groups\"" !in grams && "\"plan\"" in grams)
        val tools = CoachTools.declarations(checking = emptyList(), portions = true)["tools"]!!.jsonArray.map { it.jsonObject }
        fun properties(name: String): JsonObject = tools.first { it["name"]!!.jsonPrimitive.content == name }["parameters"]!!.jsonObject["properties"]!!.jsonObject
        listOf("log_food", "append_food").forEach { assertNotNull(properties(it)["items"]!!.jsonObject["items"]!!.jsonObject["properties"]!!.jsonObject["groups"]) }
        assertNotNull(properties("edit_item")["groups"])
    }

    @Test fun correctingOnlyTheGroupsIsAValidEdit() {
        val cheese = food()
        val meal = CoachContext.Meal(UUID.randomUUID(), UUID.randomUUID(), 3, Instant.EPOCH, MealTimePrecision.dateOnly, listOf(cheese))
        fun edit(extra: String) = ((parse("edit_item", """{"meal_id":"${meal.id}","item_id":"${cheese.id}","expected_revision":3$extra}""", listOf(meal))
            as CoachWrite.Manual).edit as CoachManualEdit.Item).item.groups
        assertEquals(listOf("protein"), edit(""","groups":["protein"]"""))
        assertEquals(emptyList<String>(), edit(""","groups":[]"""))
        listOf("", ""","groups":["dairy"]""").forEach { assertThrows(CoachError.InvalidArguments::class.java) { edit(it) } }
        assertEquals("an amount or name change keeps them", listOf("fat"), edit(""","name":"Synthetic cheddar","groups":["fat"]"""))
    }

    @Test fun goalsEditCarriesAPlanPatch() {
        assertEquals(CoachPlanEdit("portions"), goalsEdit("""{"kind":"portions","budget":null}"""))
        assertEquals(CoachPlanEdit("portions", listOf(CoachPortionEdit(FoodGroup.carb, 6.0), CoachPortionEdit(FoodGroup.fat, null)), listOf(CoachPortionEdit(FoodGroup.protein, 7.0))),
            goalsEdit("""{"kind":"portions","budget":[{"group":"carb","value":6},{"group":"fat","value":null}],"sizes":[{"group":"protein","value":7}]}"""))
        listOf("""{"kind":"points"}""", "{}", """{"sizes":[{"group":"protein","value":0}]}""", """{"sizes":[{"group":"protein","value":null}]}""", """{"sizes":[{"group":"fat","value":1e-320}]}""",
            """{"budget":[{"group":"carb","value":-1}]}""", """{"budget":[{"group":"carb","value":101}]}""", """{"budget":[{"group":"dairy","value":2}]}""",
            """{"budget":[{"group":"carb","value":2},{"group":"carb","value":3}]}""", """{"kind":"portions","extra":1}""").forEach {
            assertThrows(it, CoachError.InvalidArguments::class.java) { goalsEdit(it) }
        }
        assertNotEquals("a different plan is a different command", goalsWrite("""{"kind":"portions"}""").commandFingerprint(), goalsWrite("""{"kind":"calories"}""").commandFingerprint())
    }

    @Test fun onlyAPortionsGoalGetsPortionRules() {
        listOf(null, goal(), goal(TrackingPlan("calories", PortionValues(6.0)))).forEach { assertNull(TrackingPlan.instruction(it)) }
        val rules = TrackingPlan.instruction(goal(TrackingPlan("portions", PortionValues(6.0, 5.5, null))))!!
        assertTrue(rules.startsWith("Portions:"))
        listOf("13 g of protein, 15 g of carbs and 5 g of fat", "protein 5.5, carb 6, fat no number", "insulin", "dayLeft").forEach { assertTrue(it, it in rules) }
        listOf("plan with set_goals", "only after they agree").forEach { assertTrue(it, it in CoachEngine.STABLE_RULES) }
    }
}

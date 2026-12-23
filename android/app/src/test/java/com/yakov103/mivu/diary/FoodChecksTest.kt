package com.yakov103.mivu.diary

import com.yakov103.mivu.R
import com.yakov103.mivu.coach.CoachCommand
import com.yakov103.mivu.coach.CoachContext
import com.yakov103.mivu.coach.CoachError
import com.yakov103.mivu.coach.CoachManualEdit
import com.yakov103.mivu.coach.CoachToolCall
import com.yakov103.mivu.coach.CoachTools
import com.yakov103.mivu.coach.CoachWrite
import com.yakov103.mivu.ui.settings.DiaryPreferencesDraft
import java.time.Instant
import java.util.UUID
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

/** Port of iOS FoodChecksTests, plus the Settings draft from DiaryPreferencesDraft. */
class FoodChecksTest {
    private val gluten = FoodCheck("gluten", FoodCheck.Level.contains, "Bread is usually made with wheat.")
    private fun food(checks: List<FoodCheck>? = null) = FoodItem(UUID.randomUUID(), "Synthetic bread", 2.0, "slice", NutritionValues(kcal = 160.0),
        NutritionProvenance.estimate, "Synthetic reference", true, emptyMap(), checks = checks)
    private val profile = DiaryProfile(UUID.randomUUID(), "Synthetic", "en", "Asia/Jerusalem", "")

    @Test fun checkRoundTripsAndUncheckedFoodEncodesNoKey() {
        val none = food(listOf(gluten.copy(level = FoodCheck.Level.notExpected)))
        val text = SwiftJson.encodeToString(FoodItem.serializer(), none)
        assertTrue(text, "\"level\":\"none\"" in text)
        assertEquals(none, SwiftJson.decodeFromString(FoodItem.serializer(), text))
        assertFalse("checks" in SwiftJson.encodeToString(FoodItem.serializer(), food()))
    }

    @Test fun strictWatchWinsWhenBothChipsAreOn() {
        assertEquals(listOf(FoodWatch("Celiac", "gluten", strict = true)), FoodWatch.active(listOf("Gluten-free", "Vegan", "Celiac")))
        assertEquals(listOf(FoodWatch("Gluten-free", "gluten", strict = false)), FoodWatch.active(listOf("Gluten-free")))
        assertTrue(FoodWatch.active(listOf("Vegan", "Nut allergy")).isEmpty())
    }

    @Test fun anUnknownSubjectShowsNothing() {
        assertEquals(R.string.food_check_may_contain_gluten, gluten.copy(level = FoodCheck.Level.may).label)
        assertEquals(R.string.food_check_no_gluten_expected, gluten.copy(level = FoodCheck.Level.notExpected).label)
        val later = gluten.copy(about = "a later allergen")
        assertNull(later.label)
        assertEquals(listOf(gluten), food(listOf(later, gluten)).shownChecks)
    }

    @Test fun oversizedChecksAreInvalid() {
        validateItems(listOf(food(listOf(gluten))))
        listOf(listOf(gluten.copy(reason = "x".repeat(201))), List(9) { gluten }, listOf(gluten.copy(reason = ""))).forEach {
            assertThrows(DiaryError.InvalidData::class.java) { validateItems(listOf(food(it))) }
        }
    }

    @Test fun chipsLiveBesideMissingOnboardingAnswers() {
        val loose = profile.withDietTags(listOf("Celiac"))
        assertNull(loose.about)
        assertEquals(listOf("Celiac"), SwiftJson.decodeFromString(DiaryProfile.serializer(), SwiftJson.encodeToString(DiaryProfile.serializer(), loose)).dietTags)
        val answered = loose.copy(about = ProfileAbout(170.0, 1990, ProfileAbout.Sex.unspecified, ProfileAbout.Pace.steady, listOf("Vegan"), ""))
        assertEquals("setup answers are the home once they exist", listOf("Vegan"), answered.dietTags)
        val both = answered.withDietTags(listOf("Vegan", "Gluten-free"))
        assertEquals(listOf("Vegan", "Gluten-free"), both.about?.dietTags)
        assertNull(both.looseDietTags)
    }

    private fun parse(name: String, arguments: String, meals: List<CoachContext.Meal> = emptyList()) =
        (CoachTools.parse(CoachToolCall(name, name, name, "mivu", arguments), meals, emptyList(), emptyList(), emptyList()) as CoachCommand.Write).write

    private fun logged(checks: String) = (parse("log_food",
        """{"target_local_date":"2027-01-15","items":[{"name":"Synthetic bread","quantity":2,"unit":"slice","kcal":160,"carbs":30,"protein":6,"fat":2,"checks":$checks}]}""")
        as CoachWrite.Food).items.single()

    @Test fun loggedFoodKeepsItsCheck() {
        assertEquals(listOf(gluten), logged("""[{"about":"gluten","level":"contains","reason":"Bread is usually made with wheat."}]""").checks)
        assertNull(logged("null").checks)
    }

    @Test fun badCheckNeverBlocksLoggingTheFood() {
        listOf("""[{"about":"peanuts","level":"contains","reason":"r"}]""", """[{"about":"gluten","level":"safe","reason":"r"}]""",
            """[{"about":"gluten","level":"may","reason":"  "}]""", """[{"level":"may"}]""", """[7]""", """"gluten"""").forEach {
            assertNull(it, logged(it).checks)
        }
        val long = logged("""[{"about":"gluten","level":"contains","reason":"${"x".repeat(300)}"},{"about":"gluten","level":"none","reason":"second"}]""").checks!!
        assertEquals(FoodCheck.Level.contains to 200, long.single().run { level to reason.length })
    }

    @Test fun toolsCarryChecksOnlyForAWatchedProfile() {
        val base = CoachTools.declarations().toString()
        assertFalse("\"checks\"" in base || "diet_on" in base)
        val unwatched = CoachTools.declarations(checking = emptyList()).toString()
        assertTrue("\"checks\"" !in unwatched && "diet_on" in unwatched)
        val tools = CoachTools.declarations(checking = listOf("gluten"))["tools"]!!.jsonArray.map { it.jsonObject }
        fun properties(name: String): JsonObject = tools.first { it["name"]!!.jsonPrimitive.content == name }["parameters"]!!.jsonObject["properties"]!!.jsonObject
        assertNotNull(properties("log_food")["items"]!!.jsonObject["items"]!!.jsonObject["properties"]!!.jsonObject["checks"])
        assertNotNull(properties("edit_item")["checks"])
        assertTrue("\"Celiac\"" in properties("update_preferences")["diet_on"].toString())
    }

    @Test fun correctingOnlyTheCheckIsAValidEdit() {
        val bread = food(listOf(gluten))
        val meal = CoachContext.Meal(UUID.randomUUID(), UUID.randomUUID(), 3, Instant.EPOCH, MealTimePrecision.dateOnly, listOf(bread))
        fun edit(extra: String) = ((parse("edit_item", """{"meal_id":"${meal.id}","item_id":"${bread.id}","expected_revision":3$extra}""", listOf(meal))
            as CoachWrite.Manual).edit as CoachManualEdit.Item).item
        val same = ""","checks":[{"about":"gluten","level":"contains","reason":"Bread is usually made with wheat."}]"""
        assertEquals(listOf(FoodCheck("gluten", FoodCheck.Level.notExpected, "It was gluten-free bread.")),
            edit(""","checks":[{"about":"gluten","level":"none","reason":"It was gluten-free bread."}]""").checks)
        listOf("", same).forEach { assertThrows(CoachError.InvalidArguments::class.java) { edit(it) } }
        val name = ""","name":"Synthetic rye toast""""
        assertNull("a rename without checks leaves the food unchecked", edit(name).checks)
        assertEquals("checks sent with a rename stand, even unchanged", listOf(gluten), edit(name + same).checks)
    }

    @Test fun chipSwitchNamesOnlyKnownChips() {
        fun switch(fields: String) = (parse("update_preferences", """{"expected_diary_revision":4,$fields}""") as CoachWrite.Manual).edit
        assertEquals(CoachManualEdit.Preferences(null, null, 4, listOf("Celiac"), listOf("Gluten-free")), switch(""""diet_on":["Celiac"],"diet_off":["Gluten-free"]"""))
        listOf(""""diet_on":["Pregnant or breastfeeding"]""", """"diet_on":["Celiac"],"diet_off":["Celiac"]""", """"diet_on":[]""").forEach {
            assertThrows(it, CoachError.InvalidArguments::class.java) { switch(it) }
        }
    }

    @Test fun renamingAFoodDropsItsCheckButAnAmountChangeKeepsIt() {
        val bread = food(listOf(gluten))
        assertNull(bread.copy(name = "Synthetic rice cake").droppingChecks(bread).checks)
        assertEquals(listOf(gluten), diaryCorrectedItem(bread.copy(quantity = 3.0).droppingChecks(bread), bread, emptySet()).checks)
        val mine = listOf(FoodCheck("gluten", FoodCheck.Level.notExpected, "", confirmed = true))
        val marked = diaryCorrectedItem(bread.copy(checks = mine), bread, emptySet())
        assertEquals("marking by hand changes nothing else", bread.copy(checks = mine), marked.copy(nutritionBasis = null))
        validateItems(listOf(marked))
    }

    @Test fun onlyAWatchedProfileGetsFoodCheckRules() {
        assertNull(FoodWatch.instruction(listOf("Vegan", "Nut allergy")))
        val strict = FoodWatch.instruction(listOf("Celiac", "Gluten-free"))!!
        assertTrue("for celiac disease, strict" in strict && "Every food must carry this check" in strict && "Never use may" !in strict)
        val relaxed = FoodWatch.instruction(listOf("Gluten-free"))!!
        assertTrue("Never use may for this person" in relaxed && "set checks to null" in relaxed)
        listOf(strict, relaxed).forEach { assertTrue("never write or say that a food is safe" in it && "Never ask a question about a food check" in it) }
    }

    @Test fun exposureRowShowsForAWatchOrAMarkedFood() {
        assertTrue(FoodWatch.exposureSubjects(emptyList(), emptyList()).isEmpty())
        assertEquals(listOf("gluten"), FoodWatch.exposureSubjects(listOf("Celiac"), emptyList()))
        assertEquals(listOf("gluten"), FoodWatch.exposureSubjects(emptyList(), listOf(FoodExposure("2027-01-15", "Synthetic bread", gluten))))
    }

    @Test fun aSettingChangedElsewhereNeverReplacesTheDraft() {
        val draft = DiaryPreferencesDraft(profile)
        val pip = profile.withDietTags(listOf("Celiac"))
        assertEquals("an untouched draft follows Pip's change", DiaryPreferencesDraft(pip), draft.synchronized(pip))
        val edited = draft.copy(dietTags = draft.dietTags.copy(draft = listOf("Vegan")))
        assertEquals("another setting may change meanwhile", pip.copy(preferences = "", looseDietTags = listOf("Vegan")),
            edited.synchronized(profile.copy(preferences = "")).applying(pip))
        assertTrue(edited.synchronized(pip).run { hasConflict && dietTags.draft == listOf("Vegan") })
        val typed = draft.copy(preferences = draft.preferences.copy(draft = "No olives"))
        assertFalse(typed.synchronized(pip).hasConflict)
        assertEquals(pip.copy(preferences = "No olives"), typed.synchronized(pip).applying(pip))
    }
}

package com.yakov103.mivu.coach

import com.yakov103.mivu.diary.CoachPick
import com.yakov103.mivu.diary.FoodCheck
import com.yakov103.mivu.diary.NutritionValues
import com.yakov103.mivu.diary.isValidPicks
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

// Port of ios/MivuTests/CoachPicksTests.swift; what needs a diary is in CoachEngineTest.
class CoachPicksTest {
    private val salmon = """{"name":"Grilled salmon","reason":"High in protein and light.","kcal":520,"carbs":20,"protein":38,"fat":30}"""
    private val salad = """{"name":"Caesar salad","reason":"Lighter, leaves room for dinner.","kcal":350,"carbs":14,"protein":12,"fat":27}"""

    private fun parse(arguments: String, watched: List<String> = emptyList()) = (CoachTools.parse(
        CoachToolCall("1", "1", "suggest_options", "mivu", arguments), emptyList(), emptyList(), watched = watched) as CoachCommand.Suggest).picks
    private fun refused(arguments: String, watched: List<String> = emptyList()) =
        assertThrows(arguments, CoachError.InvalidArguments::class.java) { parse(arguments, watched) }

    @Test fun validOptionsParse() {
        val picks = parse("""{"options":[$salmon,$salad]}""")
        assertEquals(CoachPick("Grilled salmon", "High in protein and light.", NutritionValues(520.0, 20.0, 38.0, 30.0)), picks[0])
        val unknown = parse("""{"options":[{"name":"Soup","reason":"Warm and light.","kcal":null,"carbs":null,"protein":null,"fat":null},$salad]}""")
        assertEquals(NutritionValues(), unknown[0].nutrition)
        // A menu's own digits stay in the name; only the reason may not carry a number.
        assertEquals("12-inch pizza", parse("""{"options":[{"name":"12-inch pizza","reason":"Filling."},$salad]}""")[0].name)
    }

    @Test fun badOptionsAreRejected() {
        fun option(rest: String) = """{"options":[{$rest},$salad]}"""
        listOf(
            """{"options":[$salmon]}""",
            """{"options":[$salmon,$salad,{"name":"A","reason":"Fits."},{"name":"B","reason":"Fits."},{"name":"C","reason":"Fits."}]}""",
            option(""""name":" ","reason":"Fits.""""), option(""""name":"${"x".repeat(61)}","reason":"Fits.""""),
            option(""""name":"caesar SALAD","reason":"Fits.""""), option(""""name":"Burger","reason":"Only 400 kcal.""""),
            option(""""name":"Burger","reason":"Fits.\nSafe.""""), option(""""name":"Burger","reason":"${"x".repeat(121)}""""),
            option(""""name":"Burger","reason":"Fits.","kcal":5001"""), option(""""name":"Burger","reason":"Fits.","carbs":-1"""),
            option(""""name":"Burger","reason":"Fits.","kcal":"many""""), option(""""name":"Burger","reason":"Fits.","safe":true"""),
            option(""""name":"Burger""""), """{"options":"salmon"}""", "{}", """{"options":[$salmon,$salad],"note":"x"}""",
        ).forEach { refused(it) }
    }

    /** For someone who watches gluten an option with no gluten mark would read as fine to eat, so it is never shown. */
    @Test fun aWatchedSubjectNeedsACheckOnEveryOption() {
        refused("""{"options":[$salmon,$salad]}""", listOf("gluten"))
        fun marked(level: String) = """{"options":[{"name":"Pasta","reason":"Filling.","checks":[{"about":"gluten","level":"contains","reason":"Wheat pasta."}]},""" +
            """{"name":"Steak","reason":"High in protein.","checks":[{"about":"gluten","level":"$level","reason":"The kitchen is unknown."}]}]}"""
        assertEquals(listOf(FoodCheck.Level.contains, FoodCheck.Level.may), parse(marked("may"), listOf("gluten")).map { it.checks!!.single().level })
        // A check the app cannot read is dropped by the shared parser, which leaves that option unmarked.
        refused(marked("safe"), listOf("gluten"))
        assertNull(parse(marked("safe")).last().checks)
    }

    @Test fun theToolIsSentOnlyByTheEngine() {
        assertFalse("suggest_options" in CoachTools.declarations().toString())
        assertTrue("suggest_options" in CoachTools.declarations(picks = true).toString())
    }

    @Test fun picksLineCarriesMarksAndGroupsButNoReasons() {
        val pick = CoachPick("Schnitzel", "Filling.", NutritionValues(kcal = 640.5, protein = 41.0),
            listOf(FoodCheck("gluten", FoodCheck.Level.contains, "Breaded.")), listOf("protein", "carb"))
        val free = CoachPick("Green salad", "Free.", NutritionValues(), groups = emptyList())
        assertEquals("[picks Schnitzel | kcal 640.5 protein 41 | gluten contains | groups protein,carb; Green salad | free food]", CoachPicks.line(listOf(pick, free)))
    }

    @Test fun aStoredCardIsBounded() {
        val pick = CoachPick("Soup", "Warm.", NutritionValues(kcal = 200.0))
        assertTrue(isValidPicks(listOf(pick, pick)))
        assertFalse(isValidPicks(List(5) { pick }))
        assertFalse(isValidPicks(listOf(pick, pick.copy(reason = "x".repeat(5000)))))
    }
}

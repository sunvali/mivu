package com.yakov103.mivu.coach

import com.yakov103.mivu.diary.CoachClarification
import com.yakov103.mivu.diary.CoachMealCandidate
import com.yakov103.mivu.diary.CoachReceipt
import com.yakov103.mivu.diary.CoachReply
import com.yakov103.mivu.diary.DayCompleteness
import com.yakov103.mivu.diary.FoodCheck
import com.yakov103.mivu.diary.FoodItem
import com.yakov103.mivu.diary.MealTimePrecision
import com.yakov103.mivu.diary.NutritionProvenance
import com.yakov103.mivu.diary.NutritionValues
import com.yakov103.mivu.diary.SwiftJson
import com.yakov103.mivu.diary.WorkoutKind
import com.yakov103.mivu.diary.WorkoutSession
import java.time.Instant
import java.util.UUID
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class CoachToolsTest {
    private fun id(n: Int) = UUID.fromString("00000000-0000-0000-0000-%012d".format(n))
    private fun s(n: Int) = id(n).toString().uppercase()
    private fun food(n: Int, name: String) = FoodItem(id(n), name, 40.0, "g", NutritionValues(kcal = 150.0), NutritionProvenance.estimate,
        "Synthetic reference", true, emptyMap())

    private val meal = CoachContext.Meal(id(20), id(10), 3, Instant.EPOCH, MealTimePrecision.dateOnly,
        listOf(food(41, "Synthetic oats"), food(42, "Synthetic milk")),
        review = CoachContext.Meal.Review(id(50), 3, listOf(food(43, "Synthetic banana"))))
    private val workout = WorkoutSession(id(90), id(10), Instant.EPOCH, MealTimePrecision.dateOnly, 2, WorkoutKind.strength, 45, emptyList())

    private fun parse(name: String, arguments: String, meals: List<CoachContext.Meal> = listOf(meal),
                      receipts: List<CoachReceipt> = emptyList(), found: List<CoachMealCandidate> = emptyList(), namespace: String? = "mivu") =
        CoachTools.parse(CoachToolCall(name, name, name, namespace, arguments), meals, receipts, listOf(workout), found)

    private fun write(name: String, arguments: String) = (parse(name, arguments) as CoachCommand.Write).write
    private fun rejects(name: String, arguments: String, meals: List<CoachContext.Meal> = listOf(meal)) {
        assertThrows(name + arguments, CoachError.InvalidArguments::class.java) { parse(name, arguments, meals) }
    }

    private fun resource(name: String) = javaClass.classLoader!!.getResource("coach/$name")!!.readText()
    private fun canonical(e: JsonElement): JsonElement = when (e) {
        is JsonObject -> JsonObject(e.mapValues { canonical(it.value) }.toSortedMap())
        is JsonArray -> JsonArray(e.map(::canonical))
        else -> e
    }

    @Test fun declarationsMatchIosGolden() {
        val golden = SwiftJson.parseToJsonElement(resource("tools.json"))
        val ours = CoachTools.declarations()
        assertEquals(35, ours["tools"]!!.jsonArray.size) // 17 core + 18 manual, as iOS declares
        // Per tool first, so a mismatch names the tool.
        golden.jsonObject["tools"]!!.jsonArray.zip(ours["tools"]!!.jsonArray).forEach { (ios, android) ->
            assertEquals(ios.jsonObject["name"].toString(), canonical(ios).toString(), canonical(android).toString())
        }
        assertEquals(canonical(golden).toString(), canonical(ours).toString())
    }

    @Test fun dayToolsStayOutOfTheSharedContract() {
        val names = { engine: Boolean -> CoachTools.declarations(picks = engine)["tools"]!!.jsonArray.map { it.jsonObject["name"]!!.jsonPrimitive.content } }
        assertEquals(listOf("review_days", "skip_days", "suggest_options"), (names(true) - names(false).toSet()).sorted())
    }

    @Test fun badDayArgumentsAreRejected() {
        rejects("review_days", """{"from_date":"2026-11-09","to_date":"2026-11-01"}""")
        listOf("{}", """{"only_unfinished":"yes"}""", """{"only_unfinished":false}""", """{"only_unfinished":false,"from_date":"2026-11-02"}""",
            """{"only_unfinished":true,"from_date":"2026-11-09","to_date":"2026-11-01"}""", """{"only_unfinished":true,"keep_dates":["someday"]}""",
            """{"only_unfinished":true,"day":"x"}""").forEach { rejects("skip_days", it) }
    }

    @Serializable private data class Case(val tool: String, val arguments: String, val target: String, val fingerprint: String)
    @Serializable private data class Fingerprints(val meals: List<CoachContext.Meal>, val workouts: List<WorkoutSession>, val cases: List<Case>)

    @Test fun fingerprintsMatchIosGolden() {
        val golden = SwiftJson.decodeFromString(Fingerprints.serializer(), resource("fingerprints.json"))
        assertEquals(26, golden.cases.size)
        for (case in golden.cases) {
            val command = CoachTools.parse(CoachToolCall(case.tool, case.tool, case.tool, "mivu", case.arguments),
                golden.meals, emptyList(), golden.workouts)
            val write = (command as CoachCommand.Write).write
            assertEquals(case.arguments, case.target, write.target)
            assertEquals(case.arguments, case.fingerprint, write.commandFingerprint())
        }
    }

    @Test fun unknownKeyRejected() {
        rejects("get_meal", """{"meal_id":"${s(20)}","extra":1}""")
        rejects("log_weight", """{"local_date":"2026-10-24","value":70,"unit":"kg","note":"x"}""")
        rejects("get_meal", "{}") // required key missing
        assertThrows(CoachError.InvalidTool::class.java) { parse("get_context", "{}", namespace = "other") }
        assertThrows(CoachError.InvalidTool::class.java) { parse("drop_tables", "{}") }
        assertThrows(CoachError.InvalidTool::class.java) { parse("get_context", "[]") }
    }

    @Test fun nonJsonArgumentsRejected() {
        val m = s(20)
        val calls = listOf(
            "set_day_coverage" to """{"local_date":"2026-10-22","skipped":True}""",
            "get_progress" to """{"ending_on":"2026-10-24","days":7d}""",
            "get_progress" to """{"ending_on":"2026-10-24","days":0x1p3}""",
            "get_progress" to """{"ending_on":"2026-10-24","days":+7}""",
            "move_meal" to """{"meal_id":"$m","expected_revision":3,"target_local_date":"\ud800"}""",
            "set_goals" to """{"effective_local_date":"2026-10-24","targets":[],"exercise_credit_enabled":TRUE}""",
        )
        for ((name, arguments) in calls) {
            val error = runCatching { parse(name, arguments) }.exceptionOrNull()
            assertEquals(arguments, CoachError.InvalidTool, error)
        }
    }

    @Test fun oversizedStringRejected() {
        rejects("lookup_nutrition", """{"query":"${"a".repeat(201)}"}""")
        assertEquals(CoachCommand.Lookup("a".repeat(200)), parse("lookup_nutrition", """{"query":"${"a".repeat(200)}"}"""))
        rejects("find_meals", """{"query":"${"é".repeat(251)}"}""") // 502 UTF-8 bytes
        rejects("log_food", """{"target_local_date":"${"2".repeat(501)}","items":[{"name":"x","quantity":1,"unit":"g","kcal":null,"carbs":null,"protein":null,"fat":null}]}""")
        val big = """{"query":"x","pad":"${"a".repeat(65_536)}"}"""
        assertThrows(CoachError.InvalidTool::class.java) { parse("lookup_nutrition", big) }
    }

    @Test fun progressDaysMustBe1_7_30() {
        for (days in listOf(1, 7, 30)) {
            assertEquals(CoachCommand.Progress("2026-10-24", days), parse("get_progress", """{"ending_on":"2026-10-24","days":$days}"""))
        }
        for (days in listOf("2", "31", "0", "7.5", "\"7\"", "true")) rejects("get_progress", """{"ending_on":"2026-10-24","days":$days}""")
        rejects("get_progress", """{"ending_on":"2026-02-30","days":7}""")
    }

    @Test fun clarificationAtMost4Candidates() {
        val one = """{"meal_id":"${s(20)}"}"""
        val four = parse("ask_clarification", """{"kind":"meal","candidates":[$one,$one,$one,$one]}""") as CoachCommand.Clarification
        assertEquals(4, four.candidates.size)
        rejects("ask_clarification", """{"kind":"meal","candidates":[$one,$one,$one,$one,$one]}""")
        assertEquals(CoachCommand.Clarification(CoachClarification.portion, emptyList(), null, emptyList()), parse("ask_clarification", """{"kind":"portion","candidates":null}"""))
        // confirm names exactly one meal; a named food stands for its meal.
        assertEquals(CoachCommand.Clarification(CoachClarification.confirm, listOf(CoachReply.Target.Meal(id(20))), null, emptyList()),
            parse("ask_clarification", """{"kind":"confirm","candidates":[{"meal_id":"${s(20)}","item_id":"${s(41)}"}]}"""))
        rejects("ask_clarification", """{"kind":"confirm"}""")
        rejects("ask_clarification", """{"kind":"maybe"}""")
    }

    @Test fun candidateMustBeSeenThisTurn() {
        rejects("ask_clarification", """{"kind":"meal","candidates":[{"meal_id":"${s(99)}"}]}""")
        rejects("ask_clarification", """{"kind":"food","candidates":[{"meal_id":"${s(20)}","item_id":"${s(43)}"}]}""") // review item
        assertEquals(CoachCommand.Clarification(CoachClarification.food, listOf(CoachReply.Target.Item(id(20), id(41))), null, emptyList()),
            parse("ask_clarification", """{"kind":"food","candidates":[{"meal_id":"${s(20)}","item_id":"${s(41).lowercase()}"}]}"""))
        val found = CoachMealCandidate(id(99), id(10), "2026-10-01", "UTC", 1, Instant.EPOCH, null,
            listOf(CoachMealCandidate.Item(id(98), "Synthetic soup", 1.0, "bowl")), 0, "Synthetic", false)
        assertEquals(CoachCommand.Clarification(CoachClarification.meal, listOf(CoachReply.Target.Item(id(99), id(98))), null, emptyList()),
            parse("ask_clarification", """{"kind":"meal","candidates":[{"meal_id":"${s(99)}","item_id":"${s(98)}"}]}""", found = listOf(found)))
    }

    @Test fun readToolsParse() {
        assertEquals(CoachCommand.Context, parse("get_context", "{}"))
        assertEquals(CoachCommand.Preferences, parse("get_preferences", "{}"))
        assertEquals(CoachCommand.Goals("2026-10-24"), parse("get_goals", """{"local_date":"2026-10-24"}"""))
        assertEquals(CoachCommand.Meal(id(20)), parse("get_meal", """{"meal_id":"${s(20).lowercase()}"}"""))
        assertEquals(CoachCommand.Workout(id(90)), parse("get_workout", """{"workout_id":"${s(90)}"}"""))
        assertEquals(CoachCommand.Meals("2026-10-24", null), parse("get_meals_for_date", """{"target_local_date":"2026-10-24","after_meal_id":null}"""))
        assertEquals(CoachCommand.Meals("2026-10-24", id(20)), parse("get_meals_for_date", """{"target_local_date":"2026-10-24","after_meal_id":"${s(20)}"}"""))
        assertEquals(CoachCommand.FindMeals("soup", "2026-10-01", null), parse("find_meals", """{"query":"soup","from_date":"2026-10-01","to_date":null}"""))
        rejects("find_meals", """{"query":"soup","from_date":"10/01/2026"}""")
        rejects("get_meal", """{"meal_id":"not-a-uuid"}""")
    }

    @Test fun statedLocalClockSetsFoodTimeOnTheCalendarOrWakingDay() {
        fun at(date: String, clock: String) = ((CoachTools.parse(CoachToolCall("log_food", "log_food", "log_food", "mivu",
            """{"target_local_date":"$date","items":[{"name":"Synthetic rice","quantity":150,"unit":"g","kcal":210.5,"carbs":null,"protein":4,"fat":0.1}],"eaten_at":"$clock"}"""),
            listOf(meal), emptyList(), zone = "Asia/Jerusalem") as CoachCommand.Write).write as CoachWrite.Food).eatenAt
        assertEquals(Instant.parse("2026-10-24T05:30:00Z"), at("2026-10-24", "2026-10-24 08:30"))
        assertEquals(Instant.parse("2026-10-23T17:00:00Z"), at("2026-10-23", "2026-10-23 20:00"))
        assertEquals(Instant.parse("2026-10-23T22:00:00Z"), at("2026-10-23", "2026-10-24 01:00")) // after midnight, still yesterday's waking day
        assertEquals(null, at("2026-10-24", "2026-10-20 08:00")) // another day: dropped, not rejected
        assertEquals(null, at("2026-10-24", "2026-10-24T08:30:00+03:00")) // legacy ISO stays ignored
    }

    @Test fun foodToolsParse() {
        val logged = write("log_food", """{"target_local_date":"2026-10-24","items":[{"name":"Synthetic rice","quantity":150,"unit":"g","kcal":210.5,"carbs":null,"protein":4,"fat":0.1}],"eaten_at":"2026-10-24T08:30:00+02:00","review_first":true}""")
            as CoachWrite.Food
        assertEquals(true, logged.reviewFirst)
        assertEquals(null, logged.eatenAt) // model time is never confirmed
        val item = logged.items.single()
        assertEquals(NutritionValues(kcal = 210.5, protein = 4.0, fat = 0.1), item.nutrition)
        assertEquals(NutritionProvenance.estimate, item.provenance)
        assertEquals("Unverified portion estimate", item.reference)
        val tagged = CoachCommand.Write(logged).estimatedBy("gpt-synthetic") as CoachCommand.Write
        assertEquals("gpt-synthetic", (tagged.write as CoachWrite.Food).items.single().estimatedBy)
        val row = """{"name":"x","quantity":1,"unit":"g","kcal":null,"carbs":null,"protein":null,"fat":null"""
        rejects("log_food", """{"target_local_date":"2026-10-24","items":[$row}],"review_first":"yes"}""")
        rejects("log_food", """{"target_local_date":"2026-10-24","items":[$row,"evidence_id":7}]}""") // no evidence on Android yet
        rejects("log_food", """{"target_local_date":"2026-10-24","items":[]}""")
        rejects("log_food", """{"target_local_date":"2026-10-24","items":[$row,"brand":"x"}]}""")
        rejects("log_food", """{"target_local_date":"2026-10-24","items":[$row}],"eaten_at":"tomorrow"}""")
        val correction = write("correct_item", """{"meal_id":"${s(20)}","item_id":"${s(41)}","expected_revision":3,"quantity":80}""") as CoachWrite.Correction
        assertEquals(80.0, correction.item.quantity, 0.0)
        assertEquals(NutritionValues(kcal = 150.0), correction.item.nutrition) // nutrition basis is preserved
        rejects("correct_item", """{"meal_id":"${s(20)}","item_id":"${s(41)}","expected_revision":2,"quantity":80}""")
    }

    @Test fun weightAndWorkoutToolsParse() {
        assertEquals(CoachWrite.Weight("2026-10-24", 70.3, "kg", null),
            write("log_weight", """{"local_date":"2026-10-24","value":70.3,"unit":"kg","weight_id":null,"expected_revision":null,"measured_at":null}"""))
        assertEquals(CoachWrite.CorrectWeight(id(80), 155.5, "lb", 2),
            write("log_weight", """{"local_date":"2026-10-24","value":155.5,"unit":"lb","weight_id":"${s(80)}","expected_revision":2}"""))
        rejects("log_weight", """{"local_date":"2026-10-24","value":1501,"unit":"kg"}""")
        rejects("log_weight", """{"local_date":"2026-10-24","value":70,"unit":"stone"}""")
        val logged = write("log_workout", """{"local_date":"2026-10-24","kind":"strength","duration_minutes":45,"exercises":[{"name":"Synthetic squat","sets":[{"repetitions":8,"load_kg":60.5}]}],"estimated_burn_kcal":250,"burn_source":"userEstimate"}""")
            as CoachWrite.Workout
        assertEquals(60.5, logged.draft.exercises.single().sets.single().loadKg!!, 0.0)
        rejects("log_workout", """{"local_date":"2026-10-24","kind":"strength","duration_minutes":45,"exercises":[],"burn_source":"userEstimate"}""")
        rejects("log_workout", """{"local_date":"2026-10-24","kind":"strength","duration_minutes":0,"exercises":[]}""")
        rejects("edit_workout", """{"workout_id":"${s(90)}","expected_revision":1,"kind":"cardio","duration_minutes":30,"exercises":[]}""") // unseen revision
        assertEquals(CoachWrite.DeleteWorkout(id(90), 2), write("delete_workout", """{"workout_id":"${s(90)}","expected_revision":2}"""))
        assertEquals(CoachWrite.DeleteWeight(id(80), 2), write("delete_weight", """{"weight_id":"${s(80)}","expected_revision":2}"""))
    }

    @Test fun manualEditToolsParse() {
        val edit = write("edit_item", """{"meal_id":"${s(20)}","expected_revision":3,"item_id":"${s(41)}","nutrients":[{"nutrient":"kcal","value":null}]}""") as CoachWrite.Manual
        val item = edit.edit as CoachManualEdit.Item
        assertEquals(null, item.item.nutrition.kcal)
        assertEquals(setOf("kcal"), item.explicitNutrients)
        assertTrue(edit.target.startsWith("edit_item/${s(20)}/saved/${s(41)}/"))
        rejects("edit_item", """{"meal_id":"${s(20)}","expected_revision":3,"item_id":"${s(41)}"}""") // nothing to change
        rejects("edit_item", """{"meal_id":"${s(20)}","expected_revision":3,"item_id":"${s(41)}","nutrients":[{"nutrient":"kcal","value":1},{"nutrient":"kcal","value":2}]}""")
        rejects("delete_item", """{"meal_id":"${s(20)}","expected_revision":3,"item_id":"${s(41)}"}""", listOf(meal.copy(items = meal.items.take(1))))
        rejects("attach_photos", """{"meal_id":"${s(20)}","expected_revision":3,"photo_ids":["${s(31)}","${s(31)}"],"role":"after"}""")
        rejects("set_goals", """{"effective_local_date":"2026-10-24","targets":[],"goal_weight_kg":68,"clear_goal_weight":true}""")
        rejects("set_goals", """{"effective_local_date":"2026-10-24","targets":[]}""")
        rejects("update_preferences", """{"expected_diary_revision":1,"timezone":"Mars/Base"}""")
        assertEquals(CoachManualEdit.Coverage("2026-10-22", DayCompleteness.untracked),
            (write("set_day_coverage", """{"local_date":"2026-10-22","skipped":true}""") as CoachWrite.Manual).edit)
        rejects("undo_change", """{"operation_key":"${s(110)}/weight/2026-10-24"}""")
        // iOS #83: a Coach delete, or the removal an undo of a logged meal made, can be undone too.
        for (kind in listOf("delete_meal/${s(20)}", "delete_photo/${s(20)}/${s(31)}", "delete_weight/${s(80)}", "delete_workout/${s(90)}", "undo/${s(111)}/food/2026-10-24")) {
            assertEquals("undo/${s(110)}/$kind", write("undo_change", """{"operation_key":"${s(110)}/$kind"}""").target)
        }
        rejects("undo_change", """{"operation_key":"${s(110)}/open_settings/x"}""")
        assertEquals("undo/${s(110)}/food/2026-10-24", write("undo_change", """{"operation_key":"${s(110)}/food/2026-10-24"}""").target)
        rejects("open_settings", """{"destination":"billing"}""")
        // Patch keys ignore expected_* guards and null fields, so a retry with the same intent matches.
        assertEquals(write("move_meal", """{"meal_id":"${s(20)}","expected_revision":3,"target_local_date":"2026-10-23"}""").target,
            write("move_meal", """{"target_local_date":"2026-10-23","expected_revision":4,"meal_id":"${s(20)}"}""").target)
    }

    private val oneRow = """{"name":"Synthetic rice","quantity":1,"unit":"cup","kcal":200,"carbs":null,"protein":null,"fat":null,"evidence_id":null,"from_label":false}"""

    @Test fun unclearFoodAsksWithItsNameAndOptions() {
        val ask = parse("ask_clarification", """{"kind":"food","candidates":null,"about":" hummos ","options":["Hummus","Hamas dip"]}""") as CoachCommand.Clarification
        assertEquals(CoachCommand.Clarification(CoachClarification.food, emptyList(), "hummos", listOf("Hummus", "Hamas dip")), ask)
        assertEquals(CoachCommand.Clarification(CoachClarification.food, emptyList(), null, emptyList()),
            parse("ask_clarification", """{"kind":"food","candidates":null,"about":null,"options":null}"""))
        val record = """{"meal_id":"${s(20)}"}"""
        for (bad in listOf(
            """{"kind":"food","options":["a","b","c","d"]}""", """{"kind":"food","options":["a","a"]}""", """{"kind":"food","options":[" "]}""",
            """{"kind":"portion","options":["a"]}""", """{"kind":"food","candidates":[$record],"options":["a"]}""",
            """{"kind":"food","about":"${"x".repeat(61)}"}""", """{"kind":"food","about":"two\nlines"}""", """{"kind":"food","about":""}""",
        )) rejects("ask_clarification", bad)
    }

    @Test fun packageLabelValuesAreMarkedAsReadFromTheLabel() {
        val rows = """[{"name":"Synthetic granola","quantity":40,"unit":"g","kcal":180,"carbs":26,"protein":4,"fat":7,"from_label":true},
            {"name":"Synthetic apple","quantity":1,"unit":"piece","kcal":80,"carbs":20,"protein":0,"fat":0,"from_label":null}]"""
        val items = (write("log_food", """{"target_local_date":"2026-10-24","items":$rows}""") as CoachWrite.Food).items
        assertEquals(NutritionProvenance.confirmedLabel, items[0].provenance)
        assertEquals("Read from package label", items[0].reference)
        assertTrue("the reading and the eaten portion stay unverified", items[0].uncertain)
        assertEquals(NutritionProvenance.estimate, items[1].provenance)
    }

    @Test fun setModelNamesTheModelAsTheyAskedForIt() {
        assertEquals(CoachCommand.SetModel("Astra"), parse("set_model", """{"model":"Astra"}"""))
        rejects("set_model", """{"model":""}""")
        rejects("set_model", """{"model":"${"a".repeat(101)}"}""")
        rejects("set_model", """{"model":"Astra","extra":1}""")
    }

    @Test fun copyMealRepeatsASavedMealWithNewItemIDs() {
        val copied = write("copy_meal", """{"source_meal_id":"${s(20)}","expected_revision":3,"target_local_date":"2026-10-25","eaten_at":null}""") as CoachWrite.Food
        assertEquals("2026-10-25", copied.date)
        assertEquals(meal.items.map { it.name to it.nutrition }, copied.items.map { it.name to it.nutrition })
        assertTrue(copied.items.map { it.id }.toSet().intersect(meal.items.map { it.id }.toSet()).isEmpty())
        assertEquals(null, copied.eatenAt)
        assertEquals(false, copied.reviewFirst)
        rejects("copy_meal", """{"source_meal_id":"${s(20)}","expected_revision":2,"target_local_date":"2026-10-25"}""") // stale
        rejects("copy_meal", """{"source_meal_id":"${s(99)}","expected_revision":3,"target_local_date":"2026-10-25"}""") // unknown
        fun at(date: String, clock: String) = ((CoachTools.parse(CoachToolCall("c", "c", "copy_meal", "mivu",
            """{"source_meal_id":"${s(20)}","expected_revision":3,"target_local_date":"$date","eaten_at":"$clock"}"""),
            listOf(meal), emptyList(), zone = "UTC") as CoachCommand.Write).write as CoachWrite.Food).eatenAt
        assertEquals(Instant.parse("2026-10-25T08:00:00Z"), at("2026-10-25", "2026-10-25 08:00"))
        assertEquals(null, at("2026-10-25", "2026-10-20 08:00"))
    }

    @Test fun mealTitleIsOptionalTrimmedAndNeverBlocksLogging() {
        fun title(raw: String) = (write("log_food", """{"target_local_date":"2026-10-24","items":[$oneRow],"meal_title":$raw}""") as CoachWrite.Food).title
        assertEquals("Chicken and rice", title("\" Chicken and rice \""))
        assertEquals(null, title("null"))
        assertEquals(null, title("\"   \""))
        assertEquals(null, title("\"${"x".repeat(81)}\""))
        assertEquals("x".repeat(80), title("\"${"x".repeat(80)}\""))
        val tail = """"meal_id":"${s(20)}","expected_revision":3"""
        val append = (write("append_food", """{$tail,"items":[$oneRow],"meal_title":"Oats and rice"}""") as CoachWrite.Manual).edit as CoachManualEdit.Append
        assertEquals("Oats and rice", append.title)
        val edit = (write("edit_item", """{$tail,"item_id":"${s(41)}","quantity":2,"meal_title":"Oats and milk"}""") as CoachWrite.Manual).edit as CoachManualEdit.Item
        assertEquals("Oats and milk", edit.title)
        val delete = (write("delete_item", """{$tail,"item_id":"${s(41)}","meal_title":"Milk"}""") as CoachWrite.Manual).edit as CoachManualEdit.DeleteItem
        assertEquals("Milk", delete.title)
    }

    @Test fun titleNeverChangesTheCommandFingerprint() {
        val args = """{"target_local_date":"2026-10-24","items":[$oneRow]}"""
        val plain = write("log_food", args)
        val titled = write("log_food", args.dropLast(1) + ""","meal_title":"Rice bowl"}""")
        assertEquals(plain.commandFingerprint(), titled.commandFingerprint())
    }

    // As on iOS: gluten checks and portion groups are labels, so a retry that lacks them still matches its receipt.
    @Test fun checksAndGroupsNeverChangeTheCommandFingerprint() {
        val plain = write("log_food", """{"target_local_date":"2026-10-24","items":[$oneRow]}""") as CoachWrite.Food
        val marked = plain.copy(items = plain.items.map { it.copy(checks = listOf(FoodCheck("gluten", FoodCheck.Level.may, "Synthetic.")), groups = listOf("carb")) })
        assertEquals(plain.commandFingerprint(), marked.commandFingerprint())
    }

    @Test fun healthWorkoutsCannotBeClaimedByTheModel() {
        val base = """"local_date":"2026-10-24","kind":"cardio","duration_minutes":30,"exercises":[],"estimated_burn_kcal":200"""
        assertTrue(write("log_workout", """{$base,"burn_source":"modelEstimate"}""") is CoachWrite.Workout)
        rejects("log_workout", """{$base,"burn_source":"health"}""")
    }

    @Test fun wordsAreTrimmedAndCheckedLikeSwift() {
        fun ask(options: String) = parse("ask_clarification", """{"kind":"food","options":$options}""") as CoachCommand.Clarification
        // iOS trims whitespace and newlines first, so a padded name is accepted, trimmed, and still counts as a duplicate.
        assertEquals(listOf("hummus", "tahini"), ask("""[" hummus\u00a0","\u2003tahini\n"]""").options)
        rejects("ask_clarification", """{"kind":"food","options":["hummus","hummus "]}""")
        // Every newline character inside the words is refused, not only LF and CR.
        for (newline in listOf("\\n", "\\r", "\\u000b", "\\u000c", "\\u0085", "\\u2028", "\\u2029")) {
            rejects("ask_clarification", """{"kind":"food","options":["hum${newline}mus"]}""")
            rejects("ask_clarification", """{"kind":"food","about":"hum${newline}mus"}""")
        }
        // 60 graphemes, not code points: an emoji family is one.
        val family = "\ud83d\udc68\u200d\ud83d\udc69\u200d\ud83d\udc67"
        assertEquals(60, (parse("ask_clarification", """{"kind":"food","about":"${family.repeat(60)}"}""") as CoachCommand.Clarification).about!!.length / family.length)
        rejects("ask_clarification", """{"kind":"food","about":"${family.repeat(61)}"}""")
        val title = { raw: String -> (write("log_food", """{"target_local_date":"2026-10-24","items":[$oneRow],"meal_title":"$raw"}""") as CoachWrite.Food).title }
        assertEquals("Rice bowl", title("\\u2003Rice bowl\\u0085"))
        assertEquals(null, title("\\u2028 \\u000b"))
        assertEquals(family.repeat(80), title(family.repeat(80)))
        assertEquals(null, title(family.repeat(81)))
    }
}

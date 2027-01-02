package com.yakov103.mivu.analysis

import com.yakov103.mivu.TestResources
import com.yakov103.mivu.coach.CoachContext
import com.yakov103.mivu.coach.CoachDailyProgress
import com.yakov103.mivu.coach.CoachInferenceInput
import com.yakov103.mivu.coach.CoachInferenceInput.Role
import com.yakov103.mivu.coach.CoachProgress
import com.yakov103.mivu.coach.CoachTools
import com.yakov103.mivu.coach.PlateauReadiness
import com.yakov103.mivu.coach.WeightProgress
import com.yakov103.mivu.coach.coachJSON
import com.yakov103.mivu.diary.CoachClarification
import com.yakov103.mivu.diary.CoachQuestion
import com.yakov103.mivu.diary.CoachReply
import com.yakov103.mivu.diary.DayCompleteness
import com.yakov103.mivu.diary.DayStatus
import com.yakov103.mivu.diary.DiaryProfile
import com.yakov103.mivu.diary.FoodItem
import com.yakov103.mivu.diary.GoalRecord
import com.yakov103.mivu.diary.NutritionProvenance
import com.yakov103.mivu.diary.NutritionTotals
import com.yakov103.mivu.diary.NutritionValues
import com.yakov103.mivu.diary.TrackingDay
import java.time.Instant
import java.util.UUID
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.double
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

// Ports ios/MivuTests/AppleInferenceTests.swift (local* cases) against a fake model and a fake table.
class OnDeviceInferenceTest {
    private val day = TrackingDay(UUID.randomUUID(), "2026-10-29", "UTC", Instant.parse("2026-10-29T00:00:00Z"), DayCompleteness.unknown)
    private val tools = Json.parseToJsonElement("""{"type":"namespace","name":"mivu"}""").jsonObject

    private fun item(name: String, quantity: Double = 1.0, unit: String = "piece", kcal: Double = 100.0) =
        FoodItem(UUID.randomUUID(), name, quantity, unit, NutritionValues(kcal, 10.0, 5.0, 2.0),
            NutritionProvenance.estimate, "", false, emptyMap())

    private fun meal(vararg items: FoodItem, eatenAt: String = "2026-10-29T12:00:00Z", omitted: Int = 0) =
        CoachContext.Meal(UUID.randomUUID(), day.id, 3, Instant.parse(eatenAt), items = items.toList(), omittedItemCount = omitted)

    private fun context(meals: List<CoachContext.Meal> = emptyList(), focus: CoachContext.Focus? = null, replyTo: CoachContext.Reply? = null) = CoachContext(
        DiaryProfile(UUID.randomUUID(), "Synthetic", "en", "UTC", ""), Instant.parse("2026-10-29T12:30:00Z"), "UTC", day.id, listOf(day), meals,
        emptyList(), emptyList(), replyTo = replyTo, focus = focus,
    )

    // Built the way CoachEngine builds it: rules, then the Context: message, then the captured text.
    private fun input(text: String, context: CoachContext = context(), images: List<ByteArray> = emptyList()) = listOf(
        CoachInferenceInput.Message(Role.developer, "rules. "),
        CoachInferenceInput.Message(Role.developer, "Context: " + coachJSON(CoachContext.serializer(), context)),
        CoachInferenceInput.Message(Role.user, text, images),
    )

    private class Model(
        val turn: LocalTurn? = null,
        val choose: (String, List<NutritionTable.Food>) -> Int = { _, _ -> 0 },
        val readFix: (FoodItem, String) -> LocalFix = { _, _ -> LocalFix(LocalFix.Change.unclear) },
    ) : OnDeviceModel {
        val prompts = mutableListOf<String>()
        override suspend fun turn(text: String, images: List<ByteArray>): LocalTurn {
            prompts += text
            return turn ?: fail("A known food needs no general reading").let { error("unreachable") }
        }
        override suspend fun pick(phrase: String, options: List<NutritionTable.Food>): Int = choose(phrase, options)
        override suspend fun fix(item: FoodItem, message: String): LocalFix = readFix(item, message)
    }

    private class Table(val foods: List<NutritionTable.Food> = emptyList(), val portions: Map<String, Double> = emptyMap(), val whole: Double? = null) : FoodTable {
        override fun wholeGrams(food: NutritionTable.Food, named: String) = whole
        override fun search(phrase: String) = foods.filter { f -> NutritionTable.words(phrase).any { it in NutritionTable.words(f.description) } }
        override fun portionGrams(code: Int, unit: String) = portions[unit]
    }

    private fun food(name: String, quantity: Double = 1.0, unit: String = "piece", search: String = name, kcal: Double = 0.0, carbs: Double = 0.0,
                     protein: Double = 0.0, fat: Double = 0.0, per100: List<Double> = listOf(0.0, 0.0, 0.0, 0.0)) =
        LocalTurn.Food(name, search, quantity, unit, kcal, carbs, protein, fat, per100[0], per100[1], per100[2], per100[3])

    private fun run(text: String, turn: LocalTurn? = null, ctx: CoachContext = context(), table: FoodTable = Table(), images: List<ByteArray> = emptyList(),
                    pick: (String, List<NutritionTable.Food>) -> Int = { _, _ -> 0 },
                    fix: (FoodItem, String) -> LocalFix = { _, _ -> LocalFix(LocalFix.Change.unclear) }) =
        runBlocking { OnDeviceInference.respond(input(text, ctx, images), tools, Model(turn, pick, fix), table, TestResources.english) }

    private fun args(r: com.yakov103.mivu.coach.CoachInferenceResult) = Json.parseToJsonElement(r.calls.single().arguments).jsonObject
    private fun items(r: com.yakov103.mivu.coach.CoachInferenceResult) = args(r)["items"]!!.jsonArray.map { it.jsonObject }
    private fun JsonObject.num(key: String) = getValue(key).jsonPrimitive.double

    @Test fun aReplacementIsNotANewMealEvenIfTheModelCallsItOne() {
        val ctx = context(listOf(meal(item("Toast"))))
        for ((prefix, bread) in listOf("It was" to "rye bread", "Era" to "pan", "Это был" to "хлеб", "זה היה" to "לחם")) {
            val turn = LocalTurn(LocalTurn.Intent.log, listOf(food(bread, kcal = 80.0)))
            assertTrue(run("$prefix $bread", turn, ctx).calls.isEmpty())
            assertEquals("log_food", run(bread, turn, ctx).calls.single().name)
        }
    }

    // Each is typed without quoting a food, and read as a new meal.
    @Test fun aTypedReplacementLogsNothing() {
        for ((saved, message, name) in listOf(
            Triple("Toast", "no, it was rye bread", "rye bread"), Triple("Toast", "I meant rye bread", "rye bread"), Triple("Toast", "rye bread, not toast", "rye bread"),
            Triple("Toast", "change the toast to rye bread", "rye bread"), Triple("Toast", "not toast, rye bread", "rye bread"), Triple("Tostada", "no, era pan de centeno", "pan de centeno"), Triple("Tostada", "pan de centeno, no tostada", "pan de centeno"),
            Triple("Pan blanco", "pan de centeno, no pan blanco", "pan de centeno"), Triple("Pan tostado", "pan integral, no pan tostado", "pan integral"), Triple("White bread", "rye bread, no white bread", "rye bread"),
            Triple("טוסט", "לא, זה היה לחם שיפון", "לחם שיפון"), Triple("טוסט", "התכוונתי ללחם שיפון", "ללחם שיפון"), Triple("Тост", "нет, это был ржаной хлеб", "ржаной хлеб"),
            Triple("Тост", "ржаной хлеб, а не тост", "ржаной хлеб"),
        )) {
            val turn = LocalTurn(LocalTurn.Intent.log, listOf(food(name, unit = "slice", kcal = 80.0)))
            assertTrue(message, run(message, turn, context(listOf(meal(item(saved, 2.0, "slice"))))).calls.isEmpty())
        }
    }

    @Test fun anOrdinaryMealAfterASavedOneIsStillLogged() {
        val saved = context(listOf(meal(item("Coffee with milk", 1.0, "cup"))))
        for ((message, name) in listOf("I changed my mind and got a salad" to "salad", "cambié de idea y comí una ensalada" to "ensalada", "שנה טובה, אכלתי תפוח" to "תפוח",
            "black coffee, no milk" to "black coffee", "I had tea with no milk" to "tea")) {
            assertEquals(message, "log_food", run(message, LocalTurn(LocalTurn.Intent.log, listOf(food(name, kcal = 50.0))), saved).calls.singleOrNull()?.name)
        }
    }

    @Test fun onlySoMuchOfAnotherFoodLeavesTheSavedOneAlone() {
        val one = { _: FoodItem, _: String -> LocalFix(LocalFix.Change.total, 1.0, "") }
        for ((saved, message, other) in listOf(Triple(item("Orange juice", 2.0, "glass"), "only one glass of wine", "wine"), Triple(item("Toast", 3.0, "slice"), "just one slice of pizza", "pizza"),
            Triple(item("Tostada", 3.0, "rebanada"), "solo una rebanada de pizza", "pizza"), Triple(item("טוסט", 3.0, "פרוסה"), "רק פרוסה אחת של פיצה", "פיצה"), Triple(item("Кофе", 2.0, "чашка"), "только одна чашка чая", "чая"))) {
            val ctx = context(listOf(meal(saved)))
            assertTrue(message, run(message, LocalTurn(LocalTurn.Intent.edit, editFood = other), ctx, fix = one).calls.isEmpty())
            assertEquals(message, "log_food", run(message, LocalTurn(LocalTurn.Intent.log, listOf(food(other, kcal = 90.0))), ctx, fix = one).calls.single().name)
            assertTrue("$message, named in another language", run(message, LocalTurn(LocalTurn.Intent.log, listOf(food("qqq", kcal = 90.0))), ctx, fix = one).calls.isEmpty())
        }
    }

    @Test fun aTwoLetterFoodIsAnotherFoodToo() {
        for ((saved, message, tea) in listOf(Triple(item("Café", 2.0, "taza"), "solo una taza de té", "té"), Triple(item("קפה", 2.0, "כוס"), "רק כוס אחת של תה", "תה"))) {
            val result = run(message, LocalTurn(LocalTurn.Intent.log, listOf(food(tea, kcal = 2.0))), context(listOf(meal(saved))), fix = { _, _ -> LocalFix(LocalFix.Change.total, 1.0, "") })
            assertTrue(message, result.calls.isEmpty())
        }
    }

    @Test fun aTypedLeftoverChangesTheSavedFoodAndLogsNothing() {
        val toast = item("Toast", 2.0, "slice"); val both = meal(item("Egg", 2.0, "egg"), toast)
        val reading = { _: FoodItem, _: String -> LocalFix(LocalFix.Change.share, 0.25, "slice") }
        for (intent in listOf(LocalTurn.Intent.log, LocalTurn.Intent.edit)) {
            val changed = run("I left a quarter of the toast", LocalTurn(intent, listOf(food("toast", 0.25, "slice")), editFood = "toast", editQuantity = 25.0), context(listOf(both)), fix = reading)
            assertEquals(toast.id.toString(), args(changed)["item_id"]!!.jsonPrimitive.content)
            assertEquals(1.5, args(changed).num("quantity"), 0.0)
        }
        // Of which food, with two in the meal?
        assertTrue(run("I left a quarter", LocalTurn(LocalTurn.Intent.log, listOf(food("quarter"))), context(listOf(both)), fix = reading).calls.isEmpty())
        for ((message, named) in listOf("I left a quarter" to "quarter", "dejé un cuarto" to "cuarto", "השארתי רבע" to "רבע", "я оставил четверть" to "четверть")) {
            val changed = run(message, LocalTurn(LocalTurn.Intent.log, listOf(food(named)), editFood = named), context(listOf(meal(toast))), fix = reading)
            assertEquals(message, 1.5, args(changed).num("quantity"), 0.0)
        }
        assertTrue(run("I left a quarter of the rice", LocalTurn(LocalTurn.Intent.edit, editFood = "rice"), context(listOf(meal(toast))), fix = reading).calls.isEmpty())
    }

    @Test fun whatWasNotEatenIsNeverLogged() {
        for ((message, name) in listOf("I skipped one slice" to "pizza slice", "I skipped one slice of toast" to "toast", "I didn't eat one slice of toast" to "toast", "I left one slice of toast" to "toast", "I gave one slice of toast away" to "toast",
            "no comí una tostada" to "tostada", "me salté una tostada" to "tostada", "לא אכלתי טוסט אחד" to "טוסט", "דילגתי על טוסט" to "טוסט", "я не съел один тост" to "тост", "пропустил тост" to "тост",
            "I didn't eat the toast at all" to "toast", "I didn't eat any toast" to "toast", "I never ate the toast" to "toast", "I skipped one cup of coffee" to "coffee", "I gave the toast to my dog" to "toast", "I didn't eat the toast because it burned" to "toast", "I skipped the second slice of toast" to "toast",
            "I left one slice of toast on the plate" to "toast", "я не съел этот тост" to "тост", "не съел второй тост" to "тост", "no comí la segunda tostada" to "tostada")) {
            val turn = LocalTurn(LocalTurn.Intent.log, listOf(food(name, unit = "slice", kcal = 80.0)))
            for (meals in listOf(emptyList(), listOf(meal(item("Toast", 3.0, "slice"))))) assertTrue(message, run(message, turn, context(meals)).calls.isEmpty())
        }
        // Something was eaten too.
        for ((message, name) in listOf("Skipped lunch then ate a burger" to "burger", "skipped breakfast then had eggs" to "eggs", "Left the office with a donut" to "donut", "Gave in to a cookie" to "cookie",
            "never had such a good pizza" to "pizza", "never ate sushi this good" to "sushi", "Skipped breakfast for a coffee" to "coffee", "Skipped lunch today with a smoothie" to "smoothie",
            "I didn't eat today, just a banana" to "banana", "I didn't eat, had a banana" to "banana", "I didn't have sugar in my coffee" to "coffee",
            "me salté el desayuno con un café" to "café", "пропустил обед ради яблока" to "яблока", "דילגתי על ארוחת בוקר לטובת בננה" to "בננה",
            "не ела с утра поэтому съела пиццу" to "пиццу", "dejé el trabajo temprano con un helado" to "helado", "לא אכלתי בבוקר ואז אכלתי תפוח" to "תפוח")) {
            assertEquals(message, "log_food", run(message, LocalTurn(LocalTurn.Intent.log, listOf(food(name, kcal = 200.0)))).calls.singleOrNull()?.name)
        }
        assertEquals("log_food", run("I didn't eat anything except a banana", LocalTurn(LocalTurn.Intent.log, listOf(food("banana")))).calls.single().name)
        assertEquals("log_food", run("my mom gave me a banana", LocalTurn(LocalTurn.Intent.log, listOf(food("banana")))).calls.single().name)
        assertEquals("log_food", run("I skipped lunch but had a banana", LocalTurn(LocalTurn.Intent.log, listOf(food("banana")))).calls.single().name)
        assertEquals("log_food", run("leftover pizza", LocalTurn(LocalTurn.Intent.log, listOf(food("leftover pizza")))).calls.single().name)
        assertEquals("get_progress", run("I didn't eat much, how many calories are left?", LocalTurn(LocalTurn.Intent.other), context(listOf(meal(item("Toast"))))).calls.single().name)
    }

    @Test fun onlySoMuchOfASavedFoodIsNeverANewMeal() {
        val fix = { _: FoodItem, _: String -> LocalFix(LocalFix.Change.total, 1.0, "slice") }
        fun log(message: String, name: String, vararg saved: CoachContext.Meal) =
            run(message, LocalTurn(LocalTurn.Intent.log, listOf(food(name, unit = "slice", kcal = 200.0))), context(saved.toList()), fix = fix).calls.singleOrNull()
        for ((unit, message, name) in listOf(Triple("slice", "only one slice", "pizza slice"), Triple("slice", "I only had one slice", "pizza slice"), Triple("slice", "just one slice", "slice"),
            Triple("rebanadas", "solo una rebanada", "rebanada"), Triple("slice", "solo una rebanada", "rebanada de pizza"), Triple("פרוסות", "רק פרוסה אחת", "פרוסת פיצה"), Triple("slice", "רק פרוסה אחת", "פרוסה"),
            Triple("ломтика", "только один ломтик", "ломтик пиццы"), Triple("slice", "только один ломтик", "ломтик"))) {
            val toast = item("Toast", 2.0, unit)
            // An earlier "Pizza slice" is not what "slice" names.
            val call = log(message, name, meal(item("Pizza slice", 1.0, "slice"), eatenAt = "2026-10-29T08:00:00Z"), meal(toast))
            assertEquals("$message, $unit", "correct_item", call?.name)
            assertTrue(message, toast.id.toString() in call!!.arguments)
            assertEquals("Which food? $message", null, log(message, name, meal(toast, item("Banana", 2.0))))
        }
        for ((saved, message, name) in listOf(Triple("Banana", "only one banana", "banana"), Triple("Plátanos", "solo un plátano", "plátano"), Triple("בננה", "רק בננה אחת", "בננה"), Triple("Бананы", "только один банан", "банан"))) {
            assertEquals("A correction or a second one: $message", null, log(message, name, meal(item(saved, 2.0), item("Toast", 2.0, "slice"))))
        }
        val banana = meal(item("Banana", 2.0))
        // Another food is a new meal, and "just", "только что" and "רק עכשיו" also mean a moment ago.
        for ((message, name) in listOf("just a coffee" to "coffee", "I just ate a banana" to "banana", "solo un café" to "café", "только что съел банан" to "банан", "רק עכשיו אכלתי בננה" to "בננה")) {
            assertEquals(message, "log_food", log(message, name, banana)?.name)
        }
        assertEquals("A question changes nothing", "get_progress", run("is only one slice ok?", LocalTurn(LocalTurn.Intent.other), context(listOf(meal(item("Toast", 2.0, "slice")))), fix = fix).calls.single().name)
        assertEquals("log_food", log("only one slice of pizza", "pizza", meal(item("Toast", 2.0, "slice")))?.name)
    }

    @Test fun anotherEggTypedLogsOneEgg() {
        val egg = NutritionTable.Food(1, "Egg, whole, raw", 143.0, 0.0, 0.0, 0.0)
        for ((message, name) in listOf("I ate another egg" to "egg", "comí otro huevo" to "huevo", "אכלתי עוד ביצה" to "ביצה", "я съел ещё одно яйцо" to "яйцо")) {
            val logged = run(message, LocalTurn(LocalTurn.Intent.log, listOf(food(name, search = "egg", kcal = 155.0))), context(listOf(meal(item("Egg", 2.0)))),
                table = Table(listOf(egg), whole = 50.0), pick = { _, _ -> 1 })
            assertEquals(message, 71.5, items(logged).single().num("kcal"), 0.0)
        }
    }

    @Test fun countedFoodsUseTheWholeOneForEachPiece() {
        val banana = NutritionTable.Food(1, "Banana, raw", 97.0, 0.0, 0.0, 0.0)
        for ((message, name, unit) in listOf(Triple("two bananas", "bananas", "piece"), Triple("two bananas", "banana", "banana"), Triple("dos plátanos", "plátanos", "unidad"),
            Triple("שתי בננות", "בננות", "יחידה"), Triple("два банана", "банана", "штука"))) {
            val logged = run(message, LocalTurn(LocalTurn.Intent.log, listOf(food(name, 2.0, unit, search = "banana", kcal = 105.0))), table = Table(listOf(banana), whole = 126.0), pick = { _, _ -> 1 })
            assertEquals("$message, $unit", 244.4, items(logged).single().num("kcal"), 0.0)
        }
        // A bagel's own "1 Bagel Thin" is not a bagel, and the table slices only what people slice.
        val bagel = NutritionTable.Food(2, "Bagel", 264.0, 0.0, 0.0, 0.0)
        for (unit in listOf("bagel", "slice")) {
            val logged = run("two bagels", LocalTurn(LocalTurn.Intent.log, listOf(food("bagels", 2.0, unit, kcal = 200.0))), table = Table(listOf(bagel), mapOf("bagel" to 46.0), whole = 105.0), pick = { _, _ -> 1 })
            assertEquals(unit, 554.4, items(logged).single().num("kcal"), 0.0)
        }
    }

    @Test fun aSliceThePersonNamedIsNotTheWholeFood() {
        val potato = NutritionTable.Food(1, "Potato, baked", 95.0, 0.0, 0.0, 0.0)
        for ((message, images) in listOf("two slices of potato" to emptyList(), "שתי פרוסות potato" to emptyList(), "" to listOf(byteArrayOf(1)))) {
            val logged = run(message, LocalTurn(LocalTurn.Intent.log, listOf(food("potato", 2.0, "slice", kcal = 30.0))), table = Table(listOf(potato), whole = 170.0), images = images, pick = { _, _ -> 1 })
            assertEquals(message, 30.0, items(logged).single().num("kcal"), 0.0)
        }
    }

    @Test fun toastSearchedAsBreadStillFindsToast() {
        val foods = listOf(NutritionTable.Food(1, "Bread, white", 270.0, 0.0, 0.0, 0.0), NutritionTable.Food(2, "Toast, white", 293.0, 0.0, 0.0, 0.0))
        val logged = run("two slices of toast", LocalTurn(LocalTurn.Intent.log, listOf(food("toast", 2.0, "slice", search = "bread", kcal = 43.0))),
            table = Table(foods, mapOf("slice" to 25.0)), pick = { _, options -> options.indexOfFirst { it.description.startsWith("Toast") } + 1 })
        assertEquals(146.5, items(logged).single().num("kcal"), 0.0)
    }

    @Test fun resultsUseTheSharedReplayableItemShape() {
        val call = run("200g chicken", LocalTurn(LocalTurn.Intent.log, listOf(food("chicken", 200.0, "g", kcal = 1.0))))
        assertEquals("gemini-nano", call.model)
        val c = call.calls.single()
        assertEquals(CoachTools.NAMESPACE, c.namespace); assertEquals("log_food", c.name); assertEquals("fc_" + c.callID, c.id)
        val fn = Json.parseToJsonElement(call.outputItems.single()).jsonObject
        assertEquals("function_call", fn["type"]!!.jsonPrimitive.content); assertEquals("completed", fn["status"]!!.jsonPrimitive.content)
        assertEquals(CoachTools.NAMESPACE, fn["namespace"]!!.jsonPrimitive.content)
        val answer = run("thanks", LocalTurn(LocalTurn.Intent.other), ctx = context(replyTo = CoachContext.Reply(CoachReply.Target.Day(day.id), "Oct 29")))
        val msg = Json.parseToJsonElement(answer.outputItems.single()).jsonObject
        assertEquals("message", msg["type"]!!.jsonPrimitive.content)
        assertEquals("output_text", msg["content"]!!.jsonArray.single().jsonObject["type"]!!.jsonPrimitive.content)
        assertTrue(answer.calls.isEmpty())
    }

    @Test fun logsANewMealThenCorrectsItsPortion() {
        val eggs = LocalTurn.Food("Boiled egg", "Boiled egg", 2.0, "egg", 155.0, 1.0, 13.0, 11.0, 155.0, 1.0, 13.0, 11.0)
        val toast = food("Toast", unit = "slice", kcal = 80.0, carbs = 14.0, protein = 3.0, fat = 1.0)
        val logged = run("Two boiled eggs", LocalTurn(LocalTurn.Intent.log, listOf(eggs, toast)))
        // Toast is not named in the message, so the grounding check keeps it out.
        assertEquals(listOf("Boiled egg"), items(logged).map { it["name"]!!.jsonPrimitive.content })
        assertEquals(155.0, items(logged).single().num("kcal"), 0.0)
        assertEquals("2026-10-29", args(logged)["target_local_date"]!!.jsonPrimitive.content)

        val egg = item("Boiled egg", 2.0)
        val saved = meal(egg)
        val prompts = Model(LocalTurn(LocalTurn.Intent.edit, editFood = "eggs", editQuantity = 3.0),
            readFix = { _, _ -> LocalFix(LocalFix.Change.total, 3.0, "egg") })
        val edited = runBlocking { OnDeviceInference.respond(input("Actually it was 3 eggs", context(listOf(saved))), tools, prompts, Table(), TestResources.english) }
        val a = args(edited)
        assertEquals("correct_item", edited.calls.single().name)
        assertEquals(saved.id.toString(), a["meal_id"]!!.jsonPrimitive.content); assertEquals(egg.id.toString(), a["item_id"]!!.jsonPrimitive.content)
        assertEquals(3.0, a.num("expected_revision"), 0.0); assertEquals(3.0, a.num("quantity"), 0.0)
        assertEquals(listOf("Actually it was 3 eggs"), prompts.prompts) // only the message, so saved foods cannot be copied
    }

    @Test fun weighedAmountsUsePerHundredGramValues() {
        // The serving total repeats the per-100 g figure, the mistake measured on-device.
        val chicken = food("Grilled chicken breast", 200.0, "g", kcal = 165.0, protein = 31.0, fat = 3.6, per100 = listOf(165.0, 0.0, 31.0, 3.6))
        val item = items(run("200g grilled chicken breast", LocalTurn(LocalTurn.Intent.edit, listOf(chicken)))).single()
        assertEquals(330.0, item.num("kcal"), 0.0); assertEquals(62.0, item.num("protein"), 0.0)
    }

    @Test fun nutritionComesFromTheTableForSlicesAndWeighedAmounts() {
        val pizza = NutritionTable.Food(1, "Pizza with pepperoni, stuffed crust", 296.0, 0.0, 0.0, 0.0)
        val chicken = NutritionTable.Food(2, "Chicken breast, grilled without sauce, skin eaten", 206.0, 0.0, 0.0, 0.0)
        val picks = mutableListOf<String>()
        val r = run("2 slices of pepperoni pizza and 200g grilled chicken breast",
            LocalTurn(LocalTurn.Intent.log, listOf(food("pepperoni pizza", 2.0, "slice"), food("grilled chicken breast", 200.0, "g"))),
            table = Table(listOf(pizza, chicken), mapOf("slice" to 164.0)),
            pick = { phrase, options -> picks += phrase; options.indexOfFirst { it.description.startsWith(if ("pizza" in phrase) "Pizza" else "Chicken") } + 1 })
        assertEquals(listOf(970.9, 412.0), items(r).map { it.num("kcal") })
        assertEquals("2 slice pepperoni pizza", picks.first())
    }

    @Test fun logsNamedFoodWithTableNumbers() {
        val chicken = NutritionTable.Food(2, "Chicken breast, grilled", 165.0, 0.0, 31.0, 3.6)
        val r = run("200g chicken breast", LocalTurn(LocalTurn.Intent.log, listOf(food("chicken breast", 200.0, "g"))),
            table = Table(listOf(chicken)), pick = { _, _ -> 1 })
        assertEquals("gemini-nano", r.model)
        assertEquals(330.0, items(r).single().num("kcal"), 0.0); assertEquals(200.0, items(r).single().num("quantity"), 0.0)
    }

    @Test fun unitWithoutAMatchingPortionKeepsTheModelEstimate() {
        val cookie = NutritionTable.Food(3, "Cookie, chocolate chip", 480.0, 0.0, 0.0, 0.0)
        val r = run("a chocolate chip cookie", LocalTurn(LocalTurn.Intent.log, listOf(food("chocolate chip cookie", unit = "piece", kcal = 80.0, carbs = 10.0, protein = 1.0, fat = 4.0))),
            table = Table(listOf(cookie)), pick = { _, _ -> 1 })
        assertEquals(80.0, items(r).single().num("kcal"), 0.0)
    }

    @Test fun aFailedPickKeepsTheEstimate() {
        val cookie = NutritionTable.Food(3, "Cookie, chocolate chip", 480.0, 0.0, 0.0, 0.0)
        val r = run("a cookie", LocalTurn(LocalTurn.Intent.log, listOf(food("cookie", kcal = 80.0, carbs = 10.0))),
            table = Table(listOf(cookie)), pick = { _, _ -> error("model gone") })
        assertEquals(80.0, items(r).single().num("kcal"), 0.0)
    }

    @Test fun aPausedOrBusyPickFailsTheTurnSoItWaits() {
        val cookie = NutritionTable.Food(3, "Cookie, chocolate chip", 480.0, 0.0, 0.0, 0.0)
        for (failure in listOf(OnDeviceFailure.Paused, OnDeviceFailure.Busy)) {
            val error = runCatching { run("a cookie", LocalTurn(LocalTurn.Intent.log, listOf(food("cookie", kcal = 80.0))),
                table = Table(listOf(cookie)), pick = { _, _ -> throw failure }) }.exceptionOrNull()
            assertEquals(failure, error)
        }
    }

    @Test fun caloriesNeverFallBelowWhatTheMacrosImply() {
        val coke = food("Coca cola", unit = "can", kcal = 3.0, carbs = 35.0, per100 = listOf(1.0, 10.6, 0.0, 0.0))
        assertEquals(140.0, items(run("a can of coca cola", LocalTurn(LocalTurn.Intent.log, listOf(coke)))).single().num("kcal"), 0.0)
    }

    @Test fun calorieFloor() {
        val r = run("a snack", LocalTurn(LocalTurn.Intent.log, listOf(food("snack", kcal = 10.0, carbs = 20.0))))
        assertEquals(80.0, items(r).single().num("kcal"), 0.0)
    }

    @Test fun unnamedEditChangesTheOnlyFoodInTheLatestMeal() {
        val coke = item("coke zero"); val only = meal(coke)
        // Measured on the owner's iPhone: "make it three" names no food and the model invents one.
        val r = run("make it three", LocalTurn(LocalTurn.Intent.edit, editFood = "chocolate", editQuantity = 3.0), context(listOf(only)),
            fix = { _, _ -> LocalFix(LocalFix.Change.total, 3.0, "piece") })
        assertEquals(coke.id.toString(), args(r)["item_id"]!!.jsonPrimitive.content); assertEquals(3.0, args(r).num("quantity"), 0.0)

        // After a second same-day meal, "it" is the meal the conversation last changed (date-only times tie).
        val pizza = item("pepperoni pizza"); val second = meal(pizza)
        val focus = CoachContext.Focus(CoachContext.Focus.LastChanged(second.id, listOf("pepperoni pizza"), "2026-10-29", 3))
        val again = run("make it 4", LocalTurn(LocalTurn.Intent.edit, editFood = "ice cream", editQuantity = 4.0), context(listOf(only, second), focus),
            fix = { _, _ -> LocalFix(LocalFix.Change.total, 4.0, "piece") })
        assertEquals(second.id.toString(), args(again)["meal_id"]!!.jsonPrimitive.content)
        // Without a focus the newest eatenAt wins.
        val older = meal(coke, eatenAt = "2026-10-29T08:00:00Z"); val newer = meal(pizza, eatenAt = "2026-10-29T13:00:00Z")
        assertEquals(newer.id.toString(), args(run("make it 4", LocalTurn(LocalTurn.Intent.edit, editQuantity = 4.0), context(listOf(older, newer)),
            fix = { _, _ -> LocalFix(LocalFix.Change.total, 4.0, "piece") }))["meal_id"]!!.jsonPrimitive.content)
    }

    @Test fun editNeedsNamedOrSingleItem() {
        val two = meal(item("coke zero"), item("pizza"))
        val none = run("make it 3", LocalTurn(LocalTurn.Intent.edit, editQuantity = 3.0), context(listOf(two)),
            fix = { _, _ -> LocalFix(LocalFix.Change.total, 3.0, "piece") })
        assertTrue(none.text.startsWith("I couldn't do that.")); assertTrue(none.calls.isEmpty())
        val one = run("make it 3", LocalTurn(LocalTurn.Intent.edit, editQuantity = 3.0), context(listOf(meal(item("coke zero")))),
            fix = { _, _ -> LocalFix(LocalFix.Change.total, 3.0, "piece") })
        assertEquals(3.0, args(one).num("quantity"), 0.0); assertEquals("correct_item", one.calls.single().name)
    }

    @Test fun turnsStillWorkWhenAFoodNameContainsTheContextMarker() {
        val bar = meal(item("Context: protein bar"))
        val r = run("make it 2", LocalTurn(LocalTurn.Intent.edit, editQuantity = 2.0), context(listOf(bar)),
            fix = { _, _ -> LocalFix(LocalFix.Change.total, 2.0, "piece") })
        assertEquals(2.0, args(r).num("quantity"), 0.0)
        val logged = run("Context: protein bar", LocalTurn(LocalTurn.Intent.log, listOf(food("Context: protein bar", unit = "bar", kcal = 200.0, carbs = 20.0, protein = 10.0, fat = 8.0))))
        assertEquals(200.0, items(logged).single().num("kcal"), 0.0)
    }

    @Test fun editOfAFoodNotInTheLatestMealChangesNothing() {
        val r = run("make the latte 2", LocalTurn(LocalTurn.Intent.edit, editFood = "latte", editQuantity = 2.0), context(listOf(meal(item("Boiled egg")))))
        assertTrue(r.calls.isEmpty()); assertTrue(r.text.startsWith("I couldn't do that."))
    }

    @Test fun dropsUngroundedFoodsWithoutPhotos() {
        val r = run("thanks", LocalTurn(LocalTurn.Intent.log, listOf(food("banana", kcal = 100.0))))
        assertTrue(r.text.startsWith("I couldn't do that.")); assertTrue(r.calls.isEmpty())
        // A photo grounds the food even when the message does not name it.
        assertEquals(1, items(run("this", LocalTurn(LocalTurn.Intent.log, listOf(food("banana", kcal = 100.0))), images = listOf(byteArrayOf(1)))).size)
    }

    @Test fun functionOutputRepliesDone() {
        val r = runBlocking {
            OnDeviceInference.respond(input("x") + CoachInferenceInput.FunctionOutput("a", "{}"), tools, Model(LocalTurn(LocalTurn.Intent.other)), Table(), TestResources.english)
        }
        assertEquals("Done.", r.text); assertTrue(r.calls.isEmpty())
    }

    @Test fun onboardingWithoutToolsIsRejected() {
        try { runBlocking { OnDeviceInference.respond(input("x"), null, Model(LocalTurn(LocalTurn.Intent.other)), Table(), TestResources.english) }; fail() }
        catch (_: ResponsesClient.Failure.InvalidInput) {}
    }

    @Test fun askPipFoodReplyEditsOrDeclinesAndNeverLogsAnother() {
        val egg = item("Egg", 2.0, "egg", 140.0)
        val toast = item("Toast", 2.0, "slice", 43.0)
        val butter = item("Butter", 1.0, "tablespoon", 104.0)
        val saved = meal(egg, toast, butter)
        val toastReply = CoachContext.Reply(CoachReply.Target.Item(saved.id, toast.id), "Toast", meal = saved)
        val kcalEdit = run("About the Toast from Tue 22 Dec: 2 slices of toast are about 160 kcal",
            ctx = context(listOf(saved), replyTo = toastReply),
            fix = { _, _ -> LocalFix(LocalFix.Change.total, 2.0, "slice") })
        assertEquals("edit_item", kcalEdit.calls.single().name)
        assertEquals(toast.id.toString(), args(kcalEdit)["item_id"]!!.jsonPrimitive.content)
        assertEquals(160.0, args(kcalEdit)["nutrients"]!!.jsonArray.single().jsonObject["value"]!!.jsonPrimitive.double, 0.0)

        val butterReply = CoachContext.Reply(CoachReply.Target.Item(saved.id, butter.id), "Butter", meal = saved)
        val unitEdit = run("About the Butter from Tue 22 Dec: it was only one teaspoon",
            ctx = context(listOf(saved), replyTo = butterReply),
            fix = { _, _ -> LocalFix(LocalFix.Change.share, 1.0, "teaspoon") })
        assertEquals("edit_item", unitEdit.calls.single().name)
        assertEquals(1.0, args(unitEdit).num("quantity"), 0.0)
        assertEquals("teaspoon", args(unitEdit)["unit"]!!.jsonPrimitive.content)

        val removed = run("delete it", ctx = context(listOf(saved), replyTo = toastReply),
            fix = { _, _ -> LocalFix(LocalFix.Change.remove) })
        assertEquals("delete_item", removed.calls.single().name)
        assertEquals(toast.id.toString(), args(removed)["item_id"]!!.jsonPrimitive.content)

        val declined = run("it was rye bread", ctx = context(listOf(saved), replyTo = toastReply),
            fix = { _, _ -> LocalFix(LocalFix.Change.differentFood) })
        assertTrue(declined.calls.isEmpty())
        assertTrue(declined.text.startsWith("I couldn't do that."))

        // Naming another food while quoting Toast never edits Toast.
        for (text in listOf("the butter was 50 kcal", "delete the butter")) {
            val other = run("About the Toast from Tue 22 Dec: $text", ctx = context(listOf(saved), replyTo = toastReply),
                fix = { _, _ -> LocalFix(LocalFix.Change.remove) })
            assertTrue(text, other.calls.isEmpty())
            assertTrue(text, other.text.startsWith("I couldn't do that."))
        }
    }

    @Test fun removingOnlyFoodAsksConfirmThenHandlesRemoveAndKeep() {
        val toast = item("Toast", 2.0, "slice", 43.0)
        val saved = meal(toast)
        val ask = run("delete it", ctx = context(listOf(saved), replyTo = CoachContext.Reply(CoachReply.Target.Item(saved.id, toast.id), "Toast", meal = saved)),
            fix = { _, _ -> LocalFix(LocalFix.Change.remove) })
        assertEquals("ask_clarification", ask.calls.single().name)
        assertEquals("confirm", args(ask)["kind"]!!.jsonPrimitive.content)

        val confirm = CoachContext.Focus(pendingQuestion = CoachQuestion(CoachClarification.confirm, listOf(CoachReply.Target.Meal(saved.id)), "delete it"))
        val mealReply = CoachContext.Reply(CoachReply.Target.Meal(saved.id), "Toast", meal = saved)
        val kept = run("Keep it", ctx = context(listOf(saved), focus = confirm, replyTo = mealReply))
        assertTrue(kept.calls.isEmpty())
        assertEquals("OK", kept.text)

        val removed = run("Remove it", ctx = context(listOf(saved), focus = confirm, replyTo = mealReply))
        assertEquals("delete_meal", removed.calls.single().name)
        assertEquals(saved.id.toString(), args(removed)["meal_id"]!!.jsonPrimitive.content)
    }

    @Test fun typedCorrectionsDeclineAmbiguousOrEarlierMeals() {
        val salad = item("Chicken salad", 1.0, "bowl", 300.0)
        val soup = item("Chicken soup", 1.0, "bowl", 150.0)
        val mac = item("Mac and cheese", 1.0, "bowl", 400.0)
        val lunch = meal(salad, soup, mac)
        for ((text, editFood) in listOf("delete the chicken" to "chicken", "delete the banana and keep the rest" to "banana")) {
            val res = run(text, LocalTurn(LocalTurn.Intent.edit, editFood = editFood), context(listOf(lunch)),
                fix = { _, _ -> LocalFix(LocalFix.Change.remove) })
            assertTrue(text, res.calls.isEmpty())
            assertTrue(text, res.text.startsWith("I couldn't do that."))
        }
        val exact = run("delete the chicken soup", LocalTurn(LocalTurn.Intent.edit, editFood = "chicken soup"), context(listOf(lunch)),
            fix = { _, _ -> LocalFix(LocalFix.Change.remove) })
        assertEquals("delete_item", exact.calls.single().name)
        assertEquals(soup.id.toString(), args(exact)["item_id"]!!.jsonPrimitive.content)

        // Hebrew attaches "ה" ("the") to the noun: "למחוק את החמאה" still finds "חמאה".
        val heToast = item("טוסט", 2.0, "פרוסות", 43.0)
        val heButter = item("חמאה", 1.0, "כף", 104.0)
        val heRemoved = run("למחוק את החמאה", LocalTurn(LocalTurn.Intent.edit, editFood = "חמאה"), context(listOf(meal(heToast, heButter))),
            fix = { _, _ -> LocalFix(LocalFix.Change.remove) })
        assertEquals("delete_item", heRemoved.calls.single().name)
        assertEquals(heButter.id.toString(), args(heRemoved)["item_id"]!!.jsonPrimitive.content)

        // Earlier meal food named while a newer meal is latest: declined, never logged again.
        val earlier = meal(item("Toast", 2.0, "slice", 43.0), eatenAt = "2026-10-29T08:00:00Z")
        val latest = meal(item("Banana", 1.0, "piece", 105.0), eatenAt = "2026-10-29T12:00:00Z")
        val earlierEdit = run("I only had one slice of toast, not two",
            LocalTurn(LocalTurn.Intent.edit, listOf(food("toast", 1.0, "slice", kcal = 100.0))),
            context(listOf(earlier, latest)))
        assertTrue(earlierEdit.calls.isEmpty())
        assertTrue(earlierEdit.text.startsWith("I couldn't do that."))

        // Different food mention like "that was tuna not chicken" is declined, not logged.
        val tuna = run("that was tuna not chicken",
            LocalTurn(LocalTurn.Intent.edit, listOf(food("tuna", 1.0, "can", kcal = 100.0)), editFood = "tuna", editQuantity = 1.0),
            context(listOf(earlier)))
        assertTrue(tuna.calls.isEmpty())
        assertTrue(tuna.text.startsWith("I couldn't do that."))

        // Unmatched edit with foods populated and null editFood must decline, never log a banana.
        val unmatchedDelete = run("delete the banana",
            LocalTurn(LocalTurn.Intent.edit, listOf(food("banana", 1.0, "piece", kcal = 100.0))),
            context(listOf(lunch)))
        assertTrue(unmatchedDelete.calls.isEmpty())
        assertTrue(unmatchedDelete.text.startsWith("I couldn't do that."))

        // "no butter" when butter is in an earlier meal must decline, never log butter.
        val earlierButter = meal(item("Butter", 1.0, "tablespoon", 104.0), eatenAt = "2026-10-29T08:00:00Z")
        val noButter = run("no butter",
            LocalTurn(LocalTurn.Intent.edit, listOf(food("butter", 1.0, "tablespoon", kcal = 100.0)), editFood = "butter"),
            context(listOf(earlierButter, latest)))
        assertTrue(noButter.calls.isEmpty())
        assertTrue(noButter.text.startsWith("I couldn't do that."))

        // Delete on an empty diary must decline, never log toast.
        val emptyDelete = run("delete the toast",
            LocalTurn(LocalTurn.Intent.edit, listOf(food("toast", 1.0, "slice", kcal = 80.0)), editFood = "toast"),
            context(emptyList()))
        assertTrue(emptyDelete.calls.isEmpty())
        assertTrue(emptyDelete.text.startsWith("I couldn't do that."))

        // Replying to an older chat message (Target.Message) with an edit must never mutate today's latest meal.
        val replyMsg = run("make it 2",
            LocalTurn(LocalTurn.Intent.edit, editQuantity = 2.0),
            context(listOf(latest), replyTo = CoachContext.Reply(CoachReply.Target.Message(UUID.randomUUID(), fromPip = true), "Earlier meal")),
            fix = { _, _ -> LocalFix(LocalFix.Change.total, 2.0, "piece") })
        assertTrue(replyMsg.calls.isEmpty())
        assertTrue(replyMsg.text.startsWith("I couldn't do that."))

        // Earlier meal has "Chicken soup" (2-word match); latest has "Chicken salad" (1-word match) -> decline instead of deleting Chicken salad!
        val earlierSoup = meal(item("Chicken soup", 1.0, "bowl", 150.0), eatenAt = "2026-10-29T08:00:00Z")
        val latestSalad = meal(item("Chicken salad", 1.0, "bowl", 300.0), item("Toast", 2.0, "slice", 43.0), eatenAt = "2026-10-29T12:00:00Z")
        val wrongChicken = run("delete the chicken soup",
            LocalTurn(LocalTurn.Intent.edit, editFood = "chicken soup"),
            context(listOf(earlierSoup, latestSalad)),
            fix = { _, _ -> LocalFix(LocalFix.Change.remove) })
        assertTrue(wrongChicken.calls.isEmpty())
        assertTrue(wrongChicken.text.startsWith("I couldn't do that."))

        // Single-item latest meal must not be overwritten when user names another food ("the yogurt was 150 kcal").
        val yogurtOnToast = run("the yogurt was 150 kcal",
            LocalTurn(LocalTurn.Intent.edit, listOf(food("yogurt", 1.0, "cup", kcal = 150.0))),
            context(listOf(earlier)))
        assertTrue(yogurtOnToast.calls.isEmpty())
        assertTrue(yogurtOnToast.text.startsWith("I couldn't do that."))

        // Amount reductions and choices of two amounts decline instead of changing to 1 or deleting the whole food.
        val threeToast = meal(item("Toast", 3.0, "slice", 180.0))
        for ((text, fix) in listOf(
            "one slice less" to LocalFix(LocalFix.Change.total, 1.0, "slice"),
            "remove one slice of toast" to LocalFix(LocalFix.Change.remove),
            "2 or 3 slices of toast" to LocalFix(LocalFix.Change.total, 2.0, "slice"),
        )) {
            val declined = run(text, LocalTurn(LocalTurn.Intent.edit, editFood = "toast", editQuantity = 1.0),
                context(listOf(threeToast)), fix = { _, _ -> fix })
            assertTrue(text, declined.calls.isEmpty())
            assertTrue(text, declined.text.startsWith("I couldn't do that."))
        }
    }

    @Test fun questionCallsGetProgressAndFormatsRecordedNumbers() {
        val asked = run("Calories left?", LocalTurn(LocalTurn.Intent.other))
        assertEquals("get_progress", asked.calls.single().name)
        assertEquals("2026-10-29", args(asked)["ending_on"]!!.jsonPrimitive.content)
        assertEquals(1.0, args(asked).num("days"), 0.0)

        fun progress(eaten: Double?, target: Double?) = CoachProgress(
            "2026-10-29", "2026-10-29",
            CoachDailyProgress(
                "2026-10-29", DayStatus.Open,
                eaten?.let { NutritionTotals(it, 0.0, 0.0, 0.0, 0) },
                target?.let { GoalRecord(UUID.randomUUID(), "2026-10-29", "UTC", 1, NutritionValues(kcal = it), null, false) },
                NutritionValues(kcal = if (target != null) target - (eaten ?: 0.0) else null),
                0,
            ),
            null, WeightProgress("2026-10-29", null, 0, null, null, PlateauReadiness.InsufficientData),
            emptyList(), emptyList(), 0, 0, false,
        )
        fun reply(output: String) = runBlocking {
            OnDeviceInference.respond(input("Calories left?") + CoachInferenceInput.FunctionOutput("c1", output), tools, Model(), Table(), TestResources.english)
        }

        val noTarget = reply(coachJSON(CoachProgress.serializer(), progress(160.0, null)))
        assertEquals("Today: 160 kcal. Set a calorie target to see how much is left.", noTarget.text)

        val withTarget = reply(coachJSON(CoachProgress.serializer(), progress(160.0, 1600.0)))
        assertEquals("Today: 160 of 1,600 kcal, about 1,440 left.", withTarget.text)

        val rejected = reply("""{"saved":false,"error":"DiaryError.StaleRevision"}""")
        assertTrue(rejected.text.startsWith("I couldn't do that."))
    }

    @Test fun parseTurnFencedAndMalformed() {
        val turn = OnDeviceInference.parseTurn("```json\n{\"intent\":\"log\",\"extra\":1,\"foods\":[{\"name\":\"egg\",\"kcal\":-5}]}\n```")
        assertEquals(LocalTurn.Intent.log, turn.intent)
        val r = run("egg", turn)
        assertEquals(0.0, items(r).single().num("kcal"), 0.0)
        for (bad in listOf("{\"foods\":[]}", "{\"intent\":\"cook\"}", "not json", "", "[]", "{\"intent\":\"log\",\"foods\":[{\"name\":\"a\",\"kcal\":1e999}]}",
            "{\"intent\":\"log\",\"foods\":[{\"kcal\":1}]}")) {
            try { OnDeviceInference.parseTurn(bad); fail(bad) } catch (_: ResponsesClient.Failure.Malformed) {}
        }
    }

    @Test fun parsePickAcceptsZeroToFiveOnly() {
        assertEquals(3, OnDeviceInference.parsePick("{\"option\": 3}"))
        assertEquals(0, OnDeviceInference.parsePick("```json\n{\"option\":0}\n```"))
        for (bad in listOf("{\"option\":6}", "{\"option\":-1}", "{\"option\":1.5}", "{}", "3")) {
            try { OnDeviceInference.parsePick(bad); fail(bad) } catch (_: ResponsesClient.Failure.Malformed) {}
        }
    }
}

package com.yakov103.mivu.analysis

import android.content.res.Resources
import com.yakov103.mivu.R
import com.yakov103.mivu.coach.CoachContext
import com.yakov103.mivu.coach.CoachEngine
import com.yakov103.mivu.coach.CoachInferenceInput
import com.yakov103.mivu.coach.CoachInferenceResult
import com.yakov103.mivu.coach.CoachProgress
import com.yakov103.mivu.coach.CoachReplyLines
import com.yakov103.mivu.coach.CoachToolCall
import com.yakov103.mivu.coach.CoachTools
import com.yakov103.mivu.diary.CoachClarification
import com.yakov103.mivu.diary.CoachReply
import com.yakov103.mivu.diary.FoodItem
import com.yakov103.mivu.diary.SubmissionState
import com.yakov103.mivu.diary.SwiftJson
import java.util.UUID
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

// Port of ios/Mivu/Analysis/AppleLocalInference.swift and AppleInference.result: one small-model generation turns the
// Coach message into a single ChatGPT-shaped log_food / correct_item call, so CoachEngine is unchanged.

/** What the on-device model extracts from one message; unknown fields are ignored, missing numbers are 0. */
@Serializable
data class LocalTurn(val intent: Intent, val foods: List<Food> = emptyList(), val editFood: String? = null, val editQuantity: Double? = null) {
    init { require(editQuantity?.isFinite() != false) }

    @Suppress("EnumEntryName") // entry names are the model's JSON values
    enum class Intent { log, edit, other }

    @Serializable
    data class Food(
        val name: String,
        val searchName: String = "",
        val quantity: Double = 1.0,
        val unit: String = "",
        val kcal: Double = 0.0,
        val carbs: Double = 0.0,
        val protein: Double = 0.0,
        val fat: Double = 0.0,
        val kcalPer100g: Double = 0.0,
        val carbsPer100g: Double = 0.0,
        val proteinPer100g: Double = 0.0,
        val fatPer100g: Double = 0.0,
    ) {
        // "1e999" parses to Infinity, which cannot be written back as JSON.
        init { require(listOf(quantity, kcal, carbs, protein, fat, kcalPer100g, carbsPer100g, proteinPer100g, fatPer100g).all { it.isFinite() }) }
    }
}

/** What the on-device model extracts when correcting one known food. */
@Serializable
data class LocalFix(
    val change: Change,
    val number: Double = 0.0,
    val unit: String = "",
) {
    init { require(number.isFinite()) }

    @Suppress("EnumEntryName") // entry names are the model's JSON values
    enum class Change { total, more, share, remove, differentFood, unclear }
}

interface OnDeviceModel {
    suspend fun turn(text: String, images: List<ByteArray>): LocalTurn

    /** 1-based number of the option that is the same food, or 0 for none. */
    suspend fun pick(phrase: String, options: List<NutritionTable.Food>): Int

    /** Reads what one correction message changes about [item]. */
    suspend fun fix(item: FoodItem, message: String): LocalFix = LocalFix(LocalFix.Change.unclear)
}

interface FoodTable {
    fun search(phrase: String): List<NutritionTable.Food>
    fun portionGrams(code: Int, unit: String): Double?

    /** Grams of one whole [food], when the table can tell what one is. */
    fun wholeGrams(food: NutritionTable.Food, named: String): Double? = null
}

object OnDeviceInference {
    const val MODEL = "gemini-nano"

    private val lenient = Json { ignoreUnknownKeys = true; coerceInputValues = true }

    suspend fun respond(
        input: List<CoachInferenceInput>,
        tools: JsonObject?,
        model: OnDeviceModel,
        table: FoodTable,
        resources: Resources,
    ): CoachInferenceResult {
        // Only Coach turns run on-device; onboarding targets use the formula estimate instead.
        if (tools == null) throw ResponsesClient.Failure.InvalidInput

        var context: CoachContext? = null
        var texts = mutableListOf<String>()
        var images = mutableListOf<ByteArray>()
        val outputs = mutableListOf<String>()
        for (item in input) {
            if (item is CoachInferenceInput.FunctionOutput) { outputs += item.output; continue }
            if (item !is CoachInferenceInput.Message) continue
            // The first marker is CoachEngine's; later ones can be food names inside the context itself.
            if (item.role == CoachInferenceInput.Role.developer && MARKER in item.text) {
                context = SwiftJson.decodeFromString(CoachContext.serializer(), item.text.substringAfter(MARKER))
                texts = mutableListOf(); images = mutableListOf() // Earlier user messages are history, not this capture.
            } else if (item.role == CoachInferenceInput.Role.user) {
                texts += item.text; images += item.images
            }
        }
        context ?: throw ResponsesClient.Failure.InvalidInput
        val today = CoachEngine.today(context)
        fun declined() = result(resources.getString(R.string.coach_on_device_declined), emptyList())

        if (outputs.isNotEmpty()) {
            // A rejected write saved nothing, so it is never "Done."
            if (outputs.any { "\"saved\":false" in it }) return declined()
            val progress = outputs.firstNotNullOfOrNull { runCatching { SwiftJson.decodeFromString(CoachProgress.serializer(), it) }.getOrNull() }
            if (progress != null) {
                val goal = progress.daily.goal
                val eaten = progress.daily.foodTotals?.kcal ?: 0.0
                // Before the first meal the line has no numbers, so the target itself is what is left.
                val line = CoachReplyLines.factLine(resources, listOf(progress), if (eaten > 0) emptyList() else listOfNotNull(goal), emptyList(), false, today)
                val text = if (goal?.targets?.kcal == null) line + " " + resources.getString(R.string.coach_set_calorie_target) else line
                return result(text, emptyList())
            }
            // Once the save step has run, CoachEngine words the reply from its own receipts.
            return result(DONE, emptyList())
        }

        val message = texts.joinToString("\n")
        val replied = context.replyTo?.meal
        val keepWords = setOf("Keep it", resources.getString(R.string.coach_keep_it))
        val removeWords = setOf("Remove it", resources.getString(R.string.coach_remove_it))
        when (val target = context.replyTo?.target) {
            is CoachReply.Target.Item -> {
                // The food is already known, so this can only change it: a general reading logs it a second time.
                val meal = replied?.takeIf { images.isEmpty() && it.state == SubmissionState.saved } ?: return declined()
                val item = meal.items.firstOrNull { it.id == target.itemID } ?: return declined()
                val correction = OnDeviceCorrection.correction(item, meal.items, message, model::fix) ?: return declined()
                return result("", listOf(OnDeviceCorrection.call(correction, item, meal)))
            }
            is CoachReply.Target.Meal -> {
                val pending = context.focus?.pendingQuestion
                if (pending?.kind == CoachClarification.confirm && pending.candidates == listOf(target) && (message in keepWords || message in removeWords)) {
                    // CoachQuestionChips sends these two answers for its confirm buttons.
                    if (message in keepWords) return result(resources.getString(R.string.coach_line_ok), emptyList())
                    replied ?: return declined()
                    return result("", listOf("delete_meal" to buildJsonObject {
                        put("meal_id", target.mealID.toString()); put("expected_revision", replied.revision)
                    }))
                }
                if (replied == null) return declined() // Deleted or too long to read: "it" must not become another meal.
            }
            is CoachReply.Target.Weight, is CoachReply.Target.Workout -> return declined()
            is CoachReply.Target.Day, is CoachReply.Target.Message, null -> Unit
        }

        // The small model sees only the message: shown saved foods, it logs them again.
        val turn = model.turn(message, images)
        val messageWords = NutritionTable.words(message)
        // Without a photo, a food counts only when the message names it; the "slice" in "only one slice" names no pizza slice.
        fun isServing(word: String) = NutritionTable.unitWord(word) in SERVINGS
        val foods = turn.foods.filter { images.isNotEmpty() || NutritionTable.words(it.name).any { w -> w in messageWords && !isServing(w) } }

        // "It" is the meal the conversation last changed; date-only meal times tie, so eatenAt is only the fallback.
        val complete = context.meals.filter { it.omittedItemCount == 0 && it.state == SubmissionState.saved }
        val usableReplied = replied?.takeIf { it.omittedItemCount == 0 && it.state == SubmissionState.saved }
        val latest = usableReplied ?: context.focus?.lastChanged?.let { changed -> complete.firstOrNull { it.id == changed.mealID } }
            ?: complete.maxByOrNull { it.eatenAt }

        val savedNames = latest?.items.orEmpty().flatMapTo(mutableSetOf()) { OnDeviceCorrection.nameWords(it.name) }
        val savedUnits = latest?.items.orEmpty().flatMapTo(mutableSetOf()) { NutritionTable.words(it.unit) } - savedNames
        val isAmount = images.isEmpty() && '?' !in message && (OnDeviceCorrection.saysWhatWasLeft(message) ||
            OnDeviceCorrection.saysOnlySome(savedUnits, message) && OnDeviceCorrection.saysNothingBut(savedNames + savedUnits, message))
        if (turn.intent == LocalTurn.Intent.edit || isAmount) {
            if (context.replyTo?.target is CoachReply.Target.Day || context.replyTo?.target is CoachReply.Target.Message) return declined()
            val editWords = OnDeviceCorrection.nameWords(message)
            fun matches(item: FoodItem) = OnDeviceCorrection.nameWords(item.name).intersect(editWords).size
            // An earlier "pizza slice" is not what "slice" names.
            val elsewhereBest = context.meals.filter { it.id != latest?.id }.flatMap { it.items }
                .maxOfOrNull { item -> OnDeviceCorrection.nameWords(item.name).count { it in editWords && !isServing(it) } } ?: 0
            if (latest != null) {
                // A named food must match a saved one; "make it three" names none and is safe only for a single-item meal.
                // Only words the message says count: on-device the model invents names ("chocolate" for "make it three").
                val named = OnDeviceCorrection.nameWords(turn.editFood ?: "").intersect(editWords)
                val best = latest.items.maxOfOrNull(::matches) ?: 0
                // An earlier meal with a stronger word match ("Chicken soup" vs "Chicken salad") means this is about that earlier meal.
                if (elsewhereBest > best) return declined()
                val matched = if (best > 0) latest.items.filter { matches(it) == best } else emptyList()
                if (matched.size >= 2) return declined() // "The chicken", with chicken soup and chicken salad.
                val elsewhere = matched.isEmpty() && elsewhereBest > 0
                val target = matched.firstOrNull()
                    // In "I left a quarter" the model can name the quarter as the food; the correction checks what the share is of.
                    ?: if ((isAmount || named.isEmpty() && foods.isEmpty()) && !elsewhere && latest.items.size == 1) latest.items.first() else null
                if (target != null) {
                    if (images.isNotEmpty()) return declined()
                    val correction = OnDeviceCorrection.correction(target, latest.items, message, model::fix) ?: return declined()
                    return result("", listOf(OnDeviceCorrection.call(correction, target, latest)))
                }
            }
            // Left over is a bare food mention such as "coke zero" or "200g chicken", never an unmatched edit or negation.
            val mention = foods.flatMapTo(mutableSetOf()) { NutritionTable.words("${it.name} ${it.unit}") }
            val bareMention = !isAmount && foods.isNotEmpty() && elsewhereBest == 0 && turn.editFood == null && turn.editQuantity == null &&
                messageWords.isNotEmpty() && messageWords.all { it in mention } && !NEGATION.containsMatchIn(message)
            if (!bareMention) return declined()
        }
        // The model can read a replacement, or food that was not eaten, as a new meal. It cannot replace a food, and must not
        // add one. "Only one banana" can be less of the saved one or a second one.
        fun isSaved(food: LocalTurn.Food) = OnDeviceCorrection.saysNothingBut(savedNames + savedUnits, food.name)
        if (turn.intent != LocalTurn.Intent.other && images.isEmpty() && (OnDeviceCorrection.saysNotEaten(message, foods.map { it.name }) ||
                latest != null && OnDeviceCorrection.replaces(latest.items.map { it.name }, message) ||
                OnDeviceCorrection.saysOnlySome(savedNames + savedUnits, message) && foods.all(::isSaved))
        ) return declined()
        if (turn.intent != LocalTurn.Intent.other && foods.isNotEmpty()) {
            val mayBeSliced = images.isNotEmpty() || messageWords.any { NutritionTable.unitWord(it) == "slice" }
            val items = JsonArray(foods.map { item(it, mayBeSliced, model, table) })
            return result("", listOf("log_food" to buildJsonObject { put("target_local_date", today); put("items", items) }))
        }
        if (turn.intent == LocalTurn.Intent.other && images.isEmpty()) {
            // The small model cannot answer from the diary, so a question gets how today stands, read by the app.
            if (context.replyTo?.target is CoachReply.Target.Day) return declined()
            return result("", listOf("get_progress" to buildJsonObject { put("ending_on", today); put("days", 1) }))
        }
        return declined()
    }

    private suspend fun item(food: LocalTurn.Food, mayBeSliced: Boolean, model: OnDeviceModel, table: FoodTable): JsonObject {
        val weighed = food.unit.lowercase() in setOf("g", "gram", "grams", "ml", "milliliter", "milliliters")
        fun rounded(value: Double) = Math.round(value.coerceIn(0.0, 100_000.0) * 10) / 10.0
        fun item(kcal: Double, carbs: Double, protein: Double, fat: Double) = buildJsonObject {
            put("name", food.name); put("quantity", food.quantity); put("unit", food.unit)
            put("kcal", kcal); put("carbs", carbs); put("protein", protein); put("fat", fat)
        }
        // Numbers come from the USDA table when the on-device model confirms a match and a portion weight exists.
        tableMatch(food, weighed, mayBeSliced, model, table)?.let { (match, grams) ->
            val scale = grams / 100
            return item(rounded(match.kcal * scale), rounded(match.carbs * scale), rounded(match.protein * scale), rounded(match.fat * scale))
        }
        fun value(total: Double, per100: Double) = rounded(if (weighed) per100 * food.quantity / 100 else total)
        val carbs = value(food.carbs, food.carbsPer100g)
        val protein = value(food.protein, food.proteinPer100g)
        val fat = value(food.fat, food.fatPer100g)
        val fromMacros = Math.round(4 * (carbs + protein) + 9 * fat).toDouble()
        // Calories cannot sit far below what the macros imply; alcohol only raises them, so no upper bound.
        val kcal = value(food.kcal, food.kcalPer100g).let { if (it < 0.7 * fromMacros) fromMacros else it }
        return item(kcal, carbs, protein, fat)
    }

    /** The matched table entry and total grams, or null to keep the model's estimate. */
    private suspend fun tableMatch(
        food: LocalTurn.Food, weighed: Boolean, mayBeSliced: Boolean, model: OnDeviceModel, table: FoodTable,
    ): Pair<NutritionTable.Food, Double>? {
        val amount = food.quantity.let { if (it % 1.0 == 0.0) it.toLong().toString() else it.toString() }
        // A general search name can miss the food: toast searched as "bread" has no match until its own name is tried.
        val match = setOf(food.searchName, food.name).firstNotNullOfOrNull { phrase ->
            val options = runCatching { table.search(phrase) }.getOrDefault(emptyList())
            if (options.isEmpty()) return@firstNotNullOfOrNull null
            val choice = try {
                model.pick("$amount ${food.unit} ${food.name}", options)
            } catch (e: Exception) {
                // A paused or busy model makes the turn wait and rerun; any other failed pick keeps the estimate.
                if (e is CancellationException || e is OnDeviceFailure.Paused || e is OnDeviceFailure.Busy) throw e
                return null
            }
            options.getOrNull(choice - 1)
        } ?: return null
        // shortcut: ml counts as grams, close for drinks; use FNDDS "fl oz" portions if density matters.
        // Only a weighed amount or a portion naming the person's own unit is trusted; synonyms and default servings
        // measured worse than the model's estimate (e.g. a 60 g default "cookie" serving).
        val unit = NutritionTable.words(food.unit).map(NutritionTable::unitWord).toSet()
        fun portion() = table.portionGrams(match.code, food.unit)
        fun whole() = table.wholeGrams(match, food.searchName + " " + food.name)
        val one = runCatching {
            when (unit) {
                // "Two bagels" counted in bagels: the table's "1 Bagel Thin" is not one.
                NutritionTable.words(match.description.substringBefore(',')) -> whole() ?: portion()
                setOf("piece") -> portion() ?: whole()
                // The model can call whole bagels and pitas slices when the message does not.
                setOf("slice") -> portion() ?: if (mayBeSliced) null else whole()
                else -> portion()
            }
        }.getOrNull()
        val portion = one?.times(food.quantity)
        val grams = (if (weighed) food.quantity else portion) ?: return null
        return if (grams > 0) match to grams else null
    }

    /** Output items use the ChatGPT item shape that [CoachInferenceInput.PriorOutput] already validates. */
    private fun result(text: String, calls: List<Pair<String, JsonObject>>): CoachInferenceResult {
        val toolCalls = calls.map { (name, args) ->
            val callID = UUID.randomUUID().toString()
            CoachToolCall("fc_$callID", callID, name, CoachTools.NAMESPACE, args.toString())
        }
        val items: List<JsonElement> = if (toolCalls.isEmpty()) listOf(buildJsonObject {
            put("type", "message"); put("role", "assistant")
            put("content", buildJsonArray { add(buildJsonObject { put("type", "output_text"); put("text", text) }) })
        }) else toolCalls.map {
            buildJsonObject {
                put("type", "function_call"); put("id", it.id); put("call_id", it.callID); put("name", it.name)
                put("namespace", CoachTools.NAMESPACE); put("arguments", it.arguments); put("status", "completed")
            }
        }
        return CoachInferenceResult(MODEL, text, toolCalls, items.map { it.toString() })
    }

    /** Trust boundary for model text: the JSON object, optionally in a ```json fence; anything else is Malformed. */
    fun parseTurn(json: String): LocalTurn = decode(json, LocalTurn.serializer())

    /** Trust boundary for a food correction reading. */
    fun parseFix(json: String): LocalFix = decode(json, LocalFix.serializer())

    /** `{"option": n}` with n in 0..5. */
    fun parsePick(json: String): Int {
        val option = decode(json, Pick.serializer()).option
        if (option !in 0..5) throw ResponsesClient.Failure.Malformed("pick")
        return option
    }

    @Serializable private class Pick(val option: Int)

    private fun <T> decode(json: String, serializer: kotlinx.serialization.KSerializer<T>): T {
        val body = json.trim().removePrefix("```json").removePrefix("```").removeSuffix("```").trim()
        try {
            return lenient.decodeFromString(serializer, body)
        } catch (_: SerializationException) {
            throw ResponsesClient.Failure.Malformed("model output")
        } catch (_: IllegalArgumentException) {
            throw ResponsesClient.Failure.Malformed("model output")
        }
    }

    const val DONE = "Done."
    const val NOTHING = "Nothing to change."
    private const val MARKER = "Context: "
    private val SERVINGS = setOf("slice", "piece", "cup", "glass", "bowl", "can", "bottle", "serving", "portion")
    private val NEGATION = Regex("""(?<![\p{L}])(?:no|not|without|sin|без|не|בלי|ללא|לא)(?![\p{L}])""", RegexOption.IGNORE_CASE)
}

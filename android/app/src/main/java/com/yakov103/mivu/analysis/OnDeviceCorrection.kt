package com.yakov103.mivu.analysis

import com.yakov103.mivu.coach.CoachContext
import com.yakov103.mivu.coach.CoachReplyCheck
import com.yakov103.mivu.diary.FoodItem
import com.yakov103.mivu.diary.diaryUnitConversion
import kotlin.math.abs
import kotlin.math.floor
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/** What an on-device correction changes on one saved food; all-default means nothing to change. */
data class FoodCorrection(
    val quantity: Double? = null,
    val unit: String? = null,
    val kcal: Double? = null,
    val removes: Boolean = false,
)

/**
 * Correcting one saved food on-device: the small model reads only the change kind, stated number and unit, while the
 * app reads explicit calories and checks every number and unit before touching the diary. Anything unclear changes nothing.
 */
object OnDeviceCorrection {
    private val STOP_WORDS = setOf("and", "with", "the", "for", "from", "con", "sin", "del", "las", "los", "una")
    private val LETTERS = Regex("""\p{L}+""")
    private val FRACTION = Regex("""(\d+)\s*/\s*(\d+)""")
    // shortcut: calorie, per-serving and nutrient words cover the shipped languages; add a language's words when it ships.
    private val CALORIE_WORD = Regex("""kcal|(?:^|[^\p{L}])cals?(?![\p{L}])|calor|ккал|калор|קלור|קק["״]ל""", RegexOption.IGNORE_CASE)
    private val PER_SERVING = Regex("""(?<![\p{L}])(?:per|each|apiece|cada|por|за)(?![\p{L}])|кажд|לכל|כל אח""", RegexOption.IGNORE_CASE)
    private val STATED_KCAL = Regex("""\d[\d.,]*\s*(?:kcal|cals?(?![\p{L}])|calor|ккал|калор|קלור|קק["״]ל)\p{L}*""", RegexOption.IGNORE_CASE)
    // "calories: 160" states it too, but in "the calories are wrong, I only had 1 slice" the number is something else.
    private val LABELLED_KCAL = Regex(
        """(?:kcal|cals?(?![\p{L}])|calor\p{L}*|ккал|калор\p{L}*|קלור\p{L}*|קק["״]ל)""" +
            """(?:\s*[:=]|\s+(?:to|is|are|was|were|should|be|about|around|a|es|son|eran|unas|около|было|это|הן|היו)(?![\p{L}])|\s+ל-?)*""" +
            """\s*\d[\d.,]*(?![\d.,]*\d|\s*\p{L})""",
        RegexOption.IGNORE_CASE,
    )
    private val NUTRIENT_WORDS = Regex("""protein|proteína|carb|(?<![\p{L}])fat(?![\p{L}])|grasa|белк|белок|углевод|жир|חלבון|פחמימ|שומן""", RegexOption.IGNORE_CASE)
    private val COUNTED_PREFIXES = listOf("piece", "whole", "small", "medium", "large", "pieza", "unidad", "шт", "יחיד", "חתיכ")

    /** The words of a food's name, without the small ones any sentence has. */
    fun nameWords(text: String): Set<String> {
        val base = NutritionTable.words(text) - STOP_WORDS
        // Hebrew attaches the definite article "ה" to the noun ("החמאה" for "חמאה").
        val bare = base.filter { it.length >= 4 && it[0] == 'ה' && it.all { c -> c in 'א'..'ת' } }.map { it.drop(1) }
        return base + bare
    }

    /** What [message] changes about [item], or null when it states nothing this food can take or names another of the meal's foods. */
    suspend fun correction(
        item: FoodItem,
        among: List<FoodItem> = emptyList(),
        message: String,
        read: suspend (FoodItem, String) -> LocalFix,
    ): FoodCorrection? {
        var rest = stripAskPipPrefix(item.name, message)
        val said = nameWords(rest) - nameWords(item.name)
        if (among.any { food -> nameWords(food.name).any { it in said } }) return null

        var kcal: Double? = null
        if (CALORIE_WORD.containsMatchIn(rest)) {
            // "80 kcal per slice" or "per 100 g" is not the food's total.
            if (PER_SERVING.containsMatchIn(rest)) return null
            val stated = STATED_KCAL.findAll(rest).map { it.value }.toList()
            val labelled = LABELLED_KCAL.findAll(rest).map { it.value }.toList()
            val phrase = stated.firstOrNull() ?: labelled.firstOrNull() ?: return null
            if (stated.size >= 2 || labelled.size >= 2) return null
            val values = numbers(phrase.dropWhile { !it.isDigit() }) // "ל-160" is no minus.
            if (values.size != 1) return null
            kcal = values[0]
            rest = rest.replaceFirst(phrase, "")
        }
        if (NUTRIENT_WORDS.containsMatchIn(rest.replace(item.name, "", ignoreCase = true))) return null

        // Calories alone need no amount: "it's about 160 kcal" would make the model invent one.
        var quantity: Double? = null
        var unit: String? = null
        val restNumbers = numbers(rest)
        if (kcal == null || restNumbers.isNotEmpty() || names(item.unit, rest)) {
            val amount = amount(item, rest, totalOnly = kcal != null, numbers = restNumbers, read = read) ?: return null
            if (amount.removes) return if (kcal == null) amount else null
            quantity = amount.quantity
            unit = amount.unit
        }
        if (unit == null && quantity == item.quantity) quantity = null
        if (kcal == item.nutrition.kcal) kcal = null
        val result = FoodCorrection(quantity = quantity, unit = unit, kcal = kcal)
        return if (result == FoodCorrection()) null else result
    }

    /** "About the Toast from Tue 22 Dec: " only names the food, and its date must not read as an amount. */
    private fun stripAskPipPrefix(itemName: String, message: String): String {
        val nameIndex = message.indexOf(itemName)
        if (nameIndex < 0) return message
        val afterName = nameIndex + itemName.length
        val colon = message.indexOf(": ", afterName)
        if (colon < 0) return message
        val between = message.substring(afterName, colon)
        if (CALORIE_WORD.containsMatchIn(between) || NUTRIENT_WORDS.containsMatchIn(between)) return message
        return message.substring(colon + 2)
    }

    private suspend fun amount(
        item: FoodItem,
        message: String,
        totalOnly: Boolean,
        numbers: List<Double>,
        read: suspend (FoodItem, String) -> LocalFix,
    ): FoodCorrection? {
        val fix = read(item, message)
        val named = names(fix.unit, message)
        val same = unitKey(fix.unit) == unitKey(item.unit) || countsItself(item, fix.unit)
        val itemNameWords = NutritionTable.words(item.name)
        if (fix.change == LocalFix.Change.remove) {
            // "It was rye bread" reads as remove, with the other food as its unit.
            return if (named && !same && itemNameWords.none { it in NutritionTable.words(fix.unit) }) null else FoodCorrection(removes = true)
        }
        if (fix.change == LocalFix.Change.differentFood || fix.change == LocalFix.Change.unclear || !fix.number.isFinite() || fix.number <= 0.0) {
            return null
        }
        // A number written in digits must be one the message states.
        val fractions = FRACTION.findAll(message).mapNotNull { match ->
            val top = match.groupValues[1].toDoubleOrNull()
            val bottom = match.groupValues[2].toDoubleOrNull()
            if (top != null && bottom != null && bottom > 0.0) top / bottom else null
        }.toList()
        val stated = numbers + fractions
        val grounded = if (stated.isEmpty()) saysNumber(fix.number, message) || fix.change == LocalFix.Change.more
        else stated.any { abs(it - fix.number) < 0.01 }
        if (!grounded) return null

        val converts = !same && diaryUnitConversion(item.unit, fix.unit) != null
        if (!same && !converts && named) return null // "One cup" of a food saved in slices has no known size.
        val unit = if (converts) fix.unit else null
        if (fix.change == LocalFix.Change.share && !named) {
            return if (fix.number < 1.0) FoodCorrection(quantity = item.quantity * fix.number) else null
        }
        // Grams and millilitres are always written out; without them the number is invented.
        if (stated.isEmpty() && !named && (diaryUnitConversion(item.unit, "g") != null || diaryUnitConversion(item.unit, "ml") != null)) {
            return null
        }
        if (fix.change == LocalFix.Change.more) {
            // "Add cheese" is not more of this food; with calories it is unclear whether they cover the whole or the extra.
            if (totalOnly || unit != null || (!named && itemNameWords.none { it in NutritionTable.words(message) })) return null
            return FoodCorrection(quantity = item.quantity + fix.number)
        }
        return FoodCorrection(quantity = fix.number, unit = unit)
    }

    /** The tool call that saves [correction]; removing a meal's only food asks first, as the food editor does. */
    fun call(correction: FoodCorrection, item: FoodItem, meal: CoachContext.Meal): Pair<String, JsonObject> {
        if (correction.removes) {
            return if (meal.items.size > 1) {
                "delete_item" to buildJsonObject {
                    put("meal_id", meal.id.toString())
                    put("item_id", item.id.toString())
                    put("expected_revision", meal.revision)
                }
            } else {
                "ask_clarification" to buildJsonObject {
                    put("kind", "confirm")
                    put("candidates", buildJsonArray { add(buildJsonObject { put("meal_id", meal.id.toString()) }) })
                }
            }
        }
        if (correction.unit == null && correction.kcal == null) {
            return "correct_item" to buildJsonObject {
                put("meal_id", meal.id.toString())
                put("item_id", item.id.toString())
                put("expected_revision", meal.revision)
                put("quantity", correction.quantity!!)
            }
        }
        return "edit_item" to buildJsonObject {
            put("meal_id", meal.id.toString())
            put("item_id", item.id.toString())
            put("expected_revision", meal.revision)
            correction.quantity?.let { put("quantity", it) }
            correction.unit?.let { put("unit", it) }
            correction.kcal?.let { kcal ->
                put("nutrients", buildJsonArray {
                    add(buildJsonObject { put("nutrient", "kcal"); put("value", kcal) })
                })
            }
        }
    }

    private fun numbers(text: String): List<Double> =
        CoachReplyCheck.numbers(text).mapNotNull { it?.toDouble()?.takeIf(Double::isFinite) }

    /**
     * Whether a whole number is written as a word ("one", "una", "три", "שלוש"), so "add cheese" is not one slice.
     * Fractions are not checked.
     * shortcut: covers the shipped languages; add a language's number words when it ships.
     */
    private fun saysNumber(number: Double, message: String): Boolean {
        if (floor(number) != number) return true
        val n = number.toLong()
        if (n !in 1L..1000L) return false
        val raw = LETTERS.findAll(message.lowercase()).map { it.value }.toSet()
        // Hebrew prefixes ("ואחת", "כשלוש") attach to the front of a word.
        val tokens = raw + raw.filter { it.length >= 4 && it[0] in "ובכלמ" && it.all { c -> c in 'א'..'ת' } }.map { it.drop(1) }
        return matchesNumberWord(n.toInt(), tokens)
    }

    private fun matchesNumberWord(n: Int, tokens: Set<String>): Boolean {
        NUMBER_WORDS[n]?.let { words -> if (words.any { it in tokens }) return true }
        if (n in 11..19) {
            val unit = n - 10
            if (tokens.any { it == "עשר" || it == "עשרה" } && matchesNumberWord(unit, tokens)) return true
            if (tokens.any { it.startsWith("dieci") }) return true
        }
        if (n in 21..99 && n % 10 != 0) {
            val tens = (n / 10) * 10
            val ones = n % 10
            if (matchesNumberWord(tens, tokens) && matchesNumberWord(ones, tokens)) return true
            if (tens == 20 && tokens.any { it.startsWith("veinti") }) return true
        }
        return false
    }

    private val NUMBER_WORDS: Map<Int, Set<String>> = mapOf(
        1 to setOf("a", "an", "one", "un", "uno", "una", "אחד", "אחת", "один", "одна", "одно", "одну", "одного", "одной", "одним"),
        2 to setOf("two", "dos", "שני", "שתי", "שניים", "שתיים", "שנים", "שתים", "два", "две", "двух", "двумя"),
        3 to setOf("three", "tres", "שלוש", "שלושה", "שלש", "три", "трёх", "трех"),
        4 to setOf("four", "cuatro", "ארבע", "ארבעה", "четыре", "четырёх", "четырех"),
        5 to setOf("five", "cinco", "חמש", "חמישה", "חמשה", "пять", "пяти"),
        6 to setOf("six", "seis", "שש", "שישה", "ששה", "шесть", "шести"),
        7 to setOf("seven", "siete", "שבע", "שבעה", "семь", "семи"),
        8 to setOf("eight", "ocho", "שמונה", "восемь", "восьми"),
        9 to setOf("nine", "nueve", "תשע", "תשעה", "девять", "девяти"),
        10 to setOf("ten", "diez", "עשר", "עשרה", "десять", "десяти"),
        11 to setOf("eleven", "once", "одиннадцать", "одиннадцати"),
        12 to setOf("twelve", "doce", "двенадцать", "двенадцати"),
        13 to setOf("thirteen", "trece", "тринадцать", "тринадцати"),
        14 to setOf("fourteen", "catorce", "четырнадцать", "четырнадцати"),
        15 to setOf("fifteen", "quince", "пятнадцать", "пятнадцати"),
        16 to setOf("sixteen", "dieciséis", "dieciseis", "шестнадцать", "шестнадцати"),
        17 to setOf("seventeen", "diecisiete", "семнадцать", "семнадцати"),
        18 to setOf("eighteen", "dieciocho", "восемнадцать", "восемнадцати"),
        19 to setOf("nineteen", "diecinueve", "девятнадцать", "девятнадцати"),
        20 to setOf("twenty", "veinte", "עשרים", "двадцать", "двадцати"),
        30 to setOf("thirty", "treinta", "שלושים", "тридцать", "тридцати"),
        40 to setOf("forty", "cuarenta", "ארבעים", "сорок", "сорока"),
        50 to setOf("fifty", "cincuenta", "חמישים", "пятьдесят", "пятидесяти"),
        60 to setOf("sixty", "sesenta", "שישים", "шестьдесят", "шестидесяти"),
        70 to setOf("seventy", "setenta", "שבעים", "семьдесят", "семидесяти"),
        80 to setOf("eighty", "ochenta", "שמונים", "восемьдесят", "восьмидесяти"),
        90 to setOf("ninety", "noventa", "תשעים", "девяносто", "девяноста"),
        100 to setOf("hundred", "cien", "ciento", "מאה", "сто", "ста"),
    )

    /**
     * "Three eggs" of eggs saved in pieces: the food is its own unit. Only its last word counts, so two eggs are not two
     * egg sandwiches. Endings may differ (egg/eggs, яйцо/яйца, ביצה/ביצים), but chips are not chicken.
     */
    private fun countsItself(item: FoodItem, unit: String): Boolean {
        val counted = COUNTED_PREFIXES.any { item.unit.lowercase().startsWith(it) }
        fun last(text: String) = LETTERS.findAll(text.lowercase()).lastOrNull()?.value ?: ""
        val name = last(item.name)
        val other = last(unit)
        return counted && name.commonPrefixWith(other).length >= maxOf(3, maxOf(name.length, other.length) - 2)
    }

    private fun unitKey(unit: String): String {
        val key = unit.trim().lowercase()
        return if (key.length > 3 && key.endsWith("s")) key.dropLast(1) else key
    }

    private fun names(unit: String, message: String): Boolean {
        val key = unitKey(unit)
        if (key.isEmpty()) return false
        return LETTERS.findAll(message.lowercase()).any { unitKey(it.value) == key }
    }
}

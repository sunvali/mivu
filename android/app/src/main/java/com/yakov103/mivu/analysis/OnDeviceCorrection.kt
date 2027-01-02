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
    private val STOP_WORDS = setOf(
        "and", "with", "without", "the", "for", "from",
        "con", "sin", "del", "las", "los", "una",
        "בלי", "ללא", "עם", "של", "את", "על",
        "без", "для", "или", "как", "про", "над", "под",
    )
    private val ASK_PIP_PREFIXES = listOf("About the ", "לגבי ", "Sobre ", "О продукте ")
    private val LETTERS = Regex("""\p{L}+""")
    private val MIXED_FRACTION = Regex("""(\d+)\s+(\d+)\s*/\s*(\d+)""")
    private val FRACTION = Regex("""(\d+)\s*/\s*(\d+)""")
    private val DIGIT_RUN = """\d(?:[\d.,]|[\u00A0\u202F ](?=\d{3}(?!\d)))*"""
    // shortcut: calorie, per-serving and nutrient words cover the shipped languages; add a language's words when it ships.
    private val CALORIE_WORD = Regex("""kcal|(?:^|[^\p{L}])cals?(?![\p{L}])|calor|ккал|калор|קלור|קק["״]ל""", RegexOption.IGNORE_CASE)
    private val PER_SERVING = Regex(
        """(?<![\p{L}])(?:per|each|apiece|cada|por|за)(?![\p{L}])|кажд|לכל|כל אח|/|(?<![\p{L}])(?:in|на|в)\s+\d|(?<![\p{L}])на\s+\p{L}+|(?<![\p{L}])ל(?:פרוס|יחיד|כף|כפי|מנ|כוס|חתיכ|100)""",
        RegexOption.IGNORE_CASE,
    )
    private val PER_UNIT_AFTER_KCAL = Regex("""^(?:a|an)\s+\p{L}+""", RegexOption.IGNORE_CASE)
    private val KCAL_DELTA_OR_NEGATION = Regex(
        """(?<![\p{L}])(?:not|less|more|another|extra|add|plus|minus|lower|higher|too|fewer|menos|más|mas|no|не|меньше|больше|плюс|минус|лишн|פחות|יותר|לא|עוד|להוסיף|תוסיף|תוסיפי|להוריד|otr[oa]s?|añad\p{L}*|agreg\p{L}*|ещё|еще|добав\p{L}*)(?![\p{L}])|(?:^|\s)[+-]\s*\d""",
        RegexOption.IGNORE_CASE,
    )
    private val STATED_KCAL = Regex("""$DIGIT_RUN\s*(?:kcal|cals?(?![\p{L}])|calor|ккал|калор|קלור|קק["״]ל)\p{L}*""", RegexOption.IGNORE_CASE)
    // "calories: 160" states it too, but in "the calories are wrong, I only had 1 slice" the number is something else.
    private val LABELLED_KCAL = Regex(
        """(?:kcal|cals?(?![\p{L}])|calor\p{L}*|ккал|калор\p{L}*|קלור\p{L}*|קק["״]ל)""" +
            """(?:\s*[:=]|\s+(?:to|is|are|was|were|should|be|about|around|a|es|son|eran|unas|около|было|это|הן|היו)(?![\p{L}])|\s+ל-?)*""" +
            """\s*$DIGIT_RUN(?![\d.,]*\d|\s*\p{L})""",
        RegexOption.IGNORE_CASE,
    )
    private val NUTRIENT_WORDS = Regex(
        """prote[ií]n|carb|hidrato|(?<![\p{L}])fats?(?![\p{L}])|grasa|sugar|az[uú]car|fiber|fibre|fibra|белк|белок|углевод|жир|сахар|клетчатк|חלבון|פחמימ|שומן|סוכר|סיב""",
        RegexOption.IGNORE_CASE,
    )
    private val FRACTION_WORDS = Regex(
        """(?<![\p{L}])(?:half|quarters?|thirds?|medi[oa]s?(?!\s+lunas?)|mitad|cuart[oa]s?|tercios?|половин\p{L}*|пол|полтор\p{L}*|четверт\p{L}*|трет\p{L}*|חצי|מחצית|רבע|רבעים|רבעי|שליש|שלישים)(?![\p{L}])""",
        RegexOption.IGNORE_CASE,
    )
    private val MORE_ONE_WORDS = Regex("""(?<![\p{L}])(?:another|extra|otra|otro|ещё|еще|עוד|נוסף|נוספת)(?![\p{L}])""", RegexOption.IGNORE_CASE)
    /** "Another egg", "one more egg": added to the saved amount, also when the model reads it as the total. */
    private val ADDS = phrase("""(?:another|otr[oa]s?|ещё|еще|עוד)(?!\s+(?:vez|раз|פעם|time))|(?:one|two|three|four|five|\d+)\s+more(?!\s+than)|(?:un[oa]?|dos|tres|\d+)(?:\s+\p{L}+)?\s+más(?=\s*[.!]*$)|на\s+\S+(?:\s+\S+)?\s+больше|נוספ(?:ת|ים|ות)|נוסף""")
    private val NOT = phrase("""no(?!\s*,)|not|never|\p{L}+n['’]t|не|לא(?!\s*,)""")
    private val OF_TOTAL_SHARE = Regex(
        """(?<![\p{L}])(?:(?:half|quarter|third)\s+(?:of\s+)?the|mitad\s+de|половину|חצי\s+מה)(?![\p{L}])""",
        RegexOption.IGNORE_CASE,
    )
    private const val SHARE = """three[ -]quarters|3/4|¾|tres cuartos|tres cuartas partes|три четверти|שלושה רבעים|שלושת רבעי|quarter|1/4|¼|cuarto|cuarta parte|четверть|רבע|half|1/2|½|mitad|половину|половина|חצי|מחצית"""
    /** "I left a quarter", "no comí la mitad": a share of the whole food, and what that share is of. */
    private val SHARE_LEFT = Regex(
        """^\s*(?:(?:i|i['’]ve|i have|me|я|אני)\s+)?(?:left|didn['’]?t (?:eat|finish)|did not (?:eat|finish)|dej[eé]|sobró|quedó|no (?:me )?(?:comí|terminé)|оставила?|осталась|осталось|""" +
            """не (?:съел|доел)а?|недоела?|השארתי|נשאר|נשארה|לא (?:אכלתי|סיימתי|גמרתי))\s+(?:(?:a|one|un|una|la|el)\s+)?($SHARE)(?![\p{L}\d/])(.*)$""",
        RegexOption.IGNORE_CASE,
    )
    private val LEFTOVER = phrase("""left|leftovers?|uneaten|dej[eéoó]|sobr(?:a|an|ó|o|aron)|qued(?:a|an|ó|o|aron)|оставил\p{L}*|остал\p{L}*|недоел\p{L}*|השארתי|השארנו|נשאר\p{L}*|נותר\p{L}*""")
    /** Words that say nothing but how much was eaten or left. */
    private val PLAIN_WORDS = NutritionTable.words(
        "the had have ate eat eaten was were that this there only just away left skip skipped gave threw didn did not never finish finished today all any rest last plate " +
            "solo sólo solamente los las del comí comi tomé había hubo fue era eran dejé deje salté tiré terminé hoy " +
            "אכלתי שתיתי היה הייתה היו היום השארתי דילגתי ויתרתי זרקתי סיימתי גמרתי " +
            "только лишь съел съела выпил выпила было был была доел доела оставил оставила пропустил пропустила выбросил выбросила недоел недоела сегодня",
    )
    private val SMALL_WORDS = "of it at my an to in on so up we me is ve de la el un lo mi yo en se ya al של את על לא רק זה אז גם לי не на но из за до же мы по ну".split(" ").toSet()
    private val NOT_EATEN = Regex(
        """^\s*(?:(?:i|me|я|אני)\s+)?(?:left(?!\s*over)|skipped|gave(?!\s+in(?![\p{L}]))|threw|(?:didn['’]?t|did not|never) (?:eat|ate|finish|have|had)|dej[eé]|no (?:me )?(?:com[ií]|terminé)|(?:me )?salté|tiré|""" +
            """оставила?|не (?:съел|доел|ел)а?|недоела?|пропустила?|выбросила?|השארתי|לא (?:אכלתי|סיימתי|גמרתי)|דילגתי|ויתרתי|זרקתי)(?![\p{L}])""",
        RegexOption.IGNORE_CASE,
    )
    /** These can only be about food; "left the office", "gave in" and "never had such a good pizza" are not. */
    private val CLEARLY_NOT_EATEN = Regex(
        """(?:skipped|(?:didn['’]?t|did not|never) (?:eat|ate|finish)|no (?:me )?(?:com[ií]|terminé)|salté|не (?:съел|доел|ел)а?|недоела?|пропустила?|לא (?:אכלתי|סיימתי|גמרתי)|דילגתי)$""", RegexOption.IGNORE_CASE,
    )
    private val SOMETHING_ELSE = Regex(
        """[,;:.?]\s*\p{L}|(?<![\p{L}])(?:but|and|then|so|instead|except|only|just|besides|until|ate|had|got|drank|pero|y|entonces|luego|sino|excepto|salvo|solo|comí|tomé|""" +
            """но|и|а|зато|кроме|только|потом|поэтому|съела?|выпила?|אבל|חוץ|רק|אכלתי|שתיתי|ו\p{L}+)(?![\p{L}])""", RegexOption.IGNORE_CASE,
    )
    /** "I just had", "только что" and "רק עכשיו" mean a moment ago, not an amount. */
    private val ONLY = phrase("""only|just(?=\s+(?:(?:an?|one|two|three|half)(?![\p{L}])|\d))|s[oó]lo|solamente|только(?!\s+что)|лишь|רק(?!\s+(?:עכשיו|הרגע))""")
    // Reductions and choices of two amounts are declined rather than misread as a new total or full removal.
    private val AMOUNT_REDUCTION = Regex(
        """(?<![\p{L}])(?:less|fewer|minus|subtract|menos|restar|resta|r[eé]stale|reducir|reduce|меньше|поменьше|минус|вычесть|вычти|уменьшить|уменьши|убавить|убавь|פחות|מינוס|לחסר|תחסיר|להפחית|תפחית)(?![\p{L}])|(?:^|\s)-\s*\d""",
        RegexOption.IGNORE_CASE,
    )
    private val PARTIAL_REMOVE = Regex(
        """(?<![\p{L}])(?:remove|delete|drop|off|take\s+away|didn['’]?t|did\s+not|quitar|quita|qu[ií]tale|quitarle|eliminar|elimina|borrar|borra|sacar|saca|s[aá]cale|no\s+com[ií]|убрать|убери|удалить|удали|снять|не\s+съел\p{L}*|не\s+ел\p{L}*|להסיר|תסיר|הסר|למחוק|תמחק|מחק|להוריד|תוריד|הורד|לא\s+(?:אכלתי|סיימתי|גמרתי)|""" +
            """never\s+(?:ate|had)|skip(?:ped)?|gave|threw|wasted|no\s+(?:me\s+)?(?:com[ií]|terminé)|(?:me\s+)?salté|tiré|regalé|не\s+доел\p{L}*|пропустил\p{L}*|выбросил\p{L}*|отдал\p{L}*|דילגתי|ויתרתי|זרקתי|נתתי)(?![\p{L}])""",
        RegexOption.IGNORE_CASE,
    )
    private val BARE_SINGULAR_UNIT = Regex(
        """(?<![\p{L}])(?:פרוסה|יחידה|חתיכה|כף|כפית|כוס|кусок|ломтик|штуку|штучку|ложку)(?![\p{L}])""",
        RegexOption.IGNORE_CASE,
    )
    private val CHOICE_WORD = Regex("""(?<![\p{L}])(?:or|o|u|или|או)(?![\p{L}])""", RegexOption.IGNORE_CASE)
    private val DIGIT_RANGE = Regex("""\d\s*[-–—]\s*\d""")
    private val WORD_HYPHEN = Regex("""(\p{L}+)\s*[-–—]\s*(\p{L}+)""")
    private val RANGE_WORD = Regex("""(?<![\p{L}])(?:to|עד|до)(?![\p{L}])""", RegexOption.IGNORE_CASE)
    private val SPANISH_A_RANGE = Regex("""(?<![\p{L}])\d+\s+a\s+\d+(?![\p{L}])""", RegexOption.IGNORE_CASE)
    private val BETWEEN_RANGE = Regex("""(?<![\p{L}])(?:between|entre|между|בין)(?![\p{L}])""", RegexOption.IGNORE_CASE)
    private val CHANGE = phrase("""(?<!for a )chang\p{L}*(?!\s+my\s+mind)|replace\p{L}*|swap\p{L}*|c[aá]mbi\p{L}*(?!\s+de\s+(?:idea|opini[oó]n))|reempl[aá]z\p{L}*|измени\p{L}*|замени\p{L}*|поменя\p{L}*|שנה(?!\s+טובה)|תשנה|תשני|לשנות|תחליף|תחליפי|להחליף""")
    private val REPLACEMENT = Regex(
        """^\s*(?:(?:no|not|sorry|oops|actually|perdón|en realidad|нет|ой|на самом деле|לא|סליחה|בעצם)[\s,.]+)*(?:it was|it['’]s|that was|they were|those were|i meant|era|eran|fue|quise decir|quería decir|""" +
            """это был[аио]?|я имела? в виду|זה היה|זו הייתה|זאת הייתה|אלה היו|התכוונתי)(?![\p{L}])|^\s*(?:no|нет|לא)\s*,""",
        RegexOption.IGNORE_CASE,
    )
    private val MISTAKE = phrase("""mistake|error|ошибк\p{L}*|טעות""")
    private val INSTEAD_OF = Regex("""(?<![\p{L}])(?<!with )(not|no|instead of|en vez de|en lugar de|не|вместо|לא|ולא|במקום)\s+(?:(?:the|a|el|la|un|una)\s+)?(\p{L}+)""", RegexOption.IGNORE_CASE)
    private val THIS_ONE = phrase("""(?:this|that|the) one""")
    private val COUNTED_PREFIXES = listOf("piece", "whole", "small", "medium", "large", "pieza", "unidad", "шт", "יחיד", "חתיכ")
    private val CONVERTIBLE_UNIT_ALIASES: Map<String, Set<String>> = mapOf(
        "mg" to setOf("mg", "milligram", "milligrams", "מ״ג", "мг"),
        "g" to setOf("g", "gram", "grams", "גרם", "г", "гр", "грамм", "грамма", "граммов"),
        "kg" to setOf("kg", "kilogram", "kilograms", "ק״ג", "кг"),
        "ml" to setOf("ml", "milliliter", "milliliters", "millilitre", "millilitres", "מ״ל", "мл"),
        "l" to setOf("l", "liter", "liters", "litre", "litres", "ליטר", "л", "литр", "литра"),
        "tsp" to setOf("tsp", "teaspoon", "teaspoons", "כפית", "כפיות", "cucharadita", "cucharaditas"),
        "tbsp" to setOf("tbsp", "tablespoon", "tablespoons", "כף", "כפות", "cucharada", "cucharadas"),
    )

    private fun phrase(words: String) = Regex("""(?<![\p{L}])(?:$words)(?![\p{L}])""", RegexOption.IGNORE_CASE)

    /** Whether [message] is only about a share of the whole food that was left. */
    fun saysWhatWasLeft(message: String) = SHARE_LEFT.containsMatchIn(message)

    /** Whether [message] is only about [foods] that were not eaten, so they must not be logged: not "skipped lunch then had eggs". */
    fun saysNotEaten(message: String, foods: List<String>): Boolean {
        val said = NOT_EATEN.find(message) ?: return false
        return CLEARLY_NOT_EATEN.containsMatchIn(said.value) && !SOMETHING_ELSE.containsMatchIn(message.substring(said.range.last + 1)) ||
            saysNothingBut(foods.flatMapTo(mutableSetOf(), NutritionTable::words) + setOf("slice", "piece"), message)
    }

    /** Whether [message] says how little was eaten and names one of the [saved] words: "only one slice". */
    fun saysOnlySome(saved: Set<String>, message: String) =
        ONLY.containsMatchIn(message) && NutritionTable.words(message).any { word -> saved.any { sameWord(it, word) } }

    /** Whether each word of [message] is one of [words], a number or a plain word, so it names no other food, as "only one glass of wine" does. */
    fun saysNothingBut(words: Set<String>, message: String) =
        NutritionTable.words(message).all { word -> word in PLAIN_WORDS || word in ALL_NUMBER_WORDS || words.any { sameWord(it, word) } } &&
            LETTERS.findAll(message.lowercase()).all { it.value.length != 2 || it.value in SMALL_WORDS } // "Té" and "תה" are foods.

    /** Whether [message] puts another food in the place of one of the [foods]: "it was rye bread", "rye bread, not toast". */
    fun replaces(foods: List<String>, message: String): Boolean = when {
        CHANGE.containsMatchIn(message) -> true
        // "That was a mistake, delete it" puts nothing in its place.
        REPLACEMENT.containsMatchIn(message) -> !PARTIAL_REMOVE.containsMatchIn(message) && !MISTAKE.containsMatchIn(message)
        // "No toast" on its own takes it away.
        else -> INSTEAD_OF.findAll(message).any { match ->
            val (not, other) = match.destructured
            message.removeRange(match.range).any { it.isLetter() } && foods.map(::nameWords).any { names ->
                // "Black coffee, no milk" replaces no coffee with milk; "no pan blanco" names all of it.
                val named = NutritionTable.words(message.substring(match.range.first))
                names.any { sameWord(it, other.lowercase()) } && (!not.equals("no", ignoreCase = true) || names.all { name -> named.any { sameWord(name, it) } })
            }
        }
    }

    /** The same word, allowing other endings where a plural is more than an "s": ломтик/ломтика, פרוסה/פרוסות. */
    private fun sameWord(a: String, b: String): Boolean {
        val first = NutritionTable.unitWord(a)
        val second = NutritionTable.unitWord(b)
        return first == second || first[0] > 'ʯ' && first.commonPrefixWith(second).length >= maxOf(3, maxOf(first.length, second.length) - 2)
    }

    /** The words of a food's name, without the small ones any sentence has. */
    fun nameWords(text: String): Set<String> {
        val base = NutritionTable.words(text) - STOP_WORDS
        // Hebrew attaches single-letter prefixes (ה/ב/ל/כ/ו/מ) directly to nouns ("החמאה", "בחמאה").
        val bare = base.filter { it.length >= 4 && it[0] in "הבלכומ" && it.all { c -> c in 'א'..'ת' } }.map { it.drop(1) }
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
        val itemWords = nameWords(item.name)
        val said = nameWords(rest) - itemWords
        if (among.any { food -> food.id != item.id && mentionsOtherFood(said, food.name, itemWords) }) return null
        // An uneaten share is the opposite of the model's usual "share eaten".
        if (SHARE_LEFT.containsMatchIn(rest)) return eatenShare(item, rest)?.let { FoodCorrection(quantity = item.quantity * it) }
        if (LEFTOVER.containsMatchIn(rest.replace(item.name, " ", ignoreCase = true))) return null
        if (isChoiceOfAmounts(rest, item) || isAmountReduction(rest, item)) return null

        var kcal: Double? = null
        if (CALORIE_WORD.containsMatchIn(rest)) {
            // Questions, negations, calorie deltas and per-serving rates are never a food's total calories.
            if ("?" in rest || PER_SERVING.containsMatchIn(rest) || KCAL_DELTA_OR_NEGATION.containsMatchIn(rest)) return null
            val stated = STATED_KCAL.findAll(rest).map { it.value }.toList()
            val labelled = LABELLED_KCAL.findAll(rest).map { it.value }.toList()
            if (stated.size + labelled.size != 1) return null
            val phrase = stated.firstOrNull() ?: labelled.firstOrNull() ?: return null
            if (stated.isNotEmpty() && PER_UNIT_AFTER_KCAL.containsMatchIn(rest.substringAfter(phrase).trimStart())) return null
            val values = numbers(phrase.dropWhile { !it.isDigit() }) // "ל-160" is no minus.
            if (values.size != 1) return null
            kcal = values[0]
            rest = rest.replaceFirst(phrase, "")
        }
        if (NUTRIENT_WORDS.containsMatchIn(rest.replace(item.name, "", ignoreCase = true))) return null

        // Calories alone need no amount: "it's about 160 kcal" would make the model invent one.
        var quantity: Double? = null
        var unit: String? = null
        val restNumbers = statedNumbers(rest)
        if (kcal == null || restNumbers.isNotEmpty() || names(item.unit, rest)) {
            val amount = amount(item, rest, totalOnly = kcal != null, stated = restNumbers, read = read) ?: return null
            if (amount.removes) return if (kcal == null) amount else null
            quantity = amount.quantity
            unit = amount.unit
        }
        if (unit == null && quantity == item.quantity) quantity = null
        if (kcal == item.nutrition.kcal) kcal = null
        val result = FoodCorrection(quantity = quantity, unit = unit, kcal = kcal)
        return if (result == FoodCorrection()) null else result
    }

    /** The share eaten when [message] leaves a share of all of [item]. "A quarter of a slice" is another amount. */
    private fun eatenShare(item: FoodItem, message: String): Double? {
        val (share, rest) = SHARE_LEFT.find(message)?.destructured ?: return null
        if (!nameWords(rest).all { word -> nameWords(item.name).any { sameWord(it, word) } } || rest.any { it.isDigit() || it == '?' } || names(item.unit, rest) ||
            (item.quantity != 1.0 && rest.isNotBlank() && countsItself(item, rest))) return null
        return when {
            Regex("3|¾|three|tres|три|שלוש", RegexOption.IGNORE_CASE).containsMatchIn(share) -> 0.25
            Regex("4|¼|quarter|cuart|четверт|רבע", RegexOption.IGNORE_CASE).containsMatchIn(share) -> 0.75
            else -> 0.5
        }
    }

    /** Whether [said] names another food in the meal, including Cyrillic case endings ("масле" for "Масло"). */
    private fun mentionsOtherFood(said: Set<String>, otherName: String, itemWords: Set<String>): Boolean {
        val otherWords = nameWords(otherName) - itemWords
        if (otherWords.any { it in said }) return true
        return otherWords.any { other ->
            other.length >= 4 && other.all { it in 'а'..'я' || it == 'ё' } && said.any { word ->
                word.length >= 4 && word.all { it in 'а'..'я' || it == 'ё' } &&
                    other.commonPrefixWith(word).length >= maxOf(3, maxOf(other.length, word.length) - 2)
            }
        }
    }

    /** Strips only Ask Pip's own prefilled prefix ("About the Toast from Tue 22 Dec: ") so its date is never read as an amount. */
    private fun stripAskPipPrefix(itemName: String, message: String): String {
        val trimmed = message.trimStart()
        if (ASK_PIP_PREFIXES.none { trimmed.startsWith(it, ignoreCase = true) }) return message
        val nameIndex = trimmed.indexOf(itemName)
        if (nameIndex < 0) return message
        val afterName = nameIndex + itemName.length
        val colon = trimmed.indexOf(':', afterName)
        if (colon < 0) return message
        val between = trimmed.substring(afterName, colon)
        if (CALORIE_WORD.containsMatchIn(between) || NUTRIENT_WORDS.containsMatchIn(between)) return message
        return trimmed.substring(colon + 1).trimStart()
    }

    private suspend fun amount(
        item: FoodItem,
        message: String,
        totalOnly: Boolean,
        stated: List<Double>,
        read: suspend (FoodItem, String) -> LocalFix,
    ): FoodCorrection? {
        var fix = read(item, message)
        val named = names(fix.unit, message)
        val same = unitKey(fix.unit) == unitKey(item.unit) || countsItself(item, fix.unit)
        val itemNameWords = NutritionTable.words(item.name)
        if (fix.change == LocalFix.Change.remove) {
            // "It was rye bread" reads as remove, with the other food as its unit.
            return if (fix.unit.isNotBlank() && !same && itemNameWords.none { it in NutritionTable.words(fix.unit) } ||
                replaces(listOf(item.name), message) || namesPartOf(item, message)) null
            else FoodCorrection(removes = true)
        }
        if (PARTIAL_REMOVE.containsMatchIn(message)) return null // "I skipped one slice" is not one slice in total.
        val adds = adds(fix.number, item, message)
        if ((adds || fix.change == LocalFix.Change.more) && NOT.containsMatchIn(message)) return null
        if (adds && fix.change == LocalFix.Change.share && !named) return null // "Another half" of what?
        if (adds) fix = fix.copy(change = LocalFix.Change.more)
        if (fix.change == LocalFix.Change.differentFood || fix.change == LocalFix.Change.unclear || !fix.number.isFinite() || fix.number <= 0.0) {
            return null
        }
        // A number written in digits must be one the message states.
        val grounded = if (stated.isEmpty()) saysNumber(fix.number, message, item, fix)
        else stated.any { abs(it - fix.number) < 0.01 }
        if (!grounded) return null

        val converts = !same && diaryUnitConversion(item.unit, fix.unit) != null
        val convertibleNamed = converts && namesConvertibleUnit(fix.unit, message)
        // Refuse any non-empty incompatible unit ("1 lb" for grams, "una taza" for slices) and any unstated conversion.
        if (fix.unit.isNotBlank() && !same && !convertibleNamed) return null
        val unit = if (convertibleNamed) fix.unit else null
        if (fix.change == LocalFix.Change.share) {
            if (!named || (fix.number < 1.0 && OF_TOTAL_SHARE.containsMatchIn(message))) {
                return if (fix.number < 1.0) FoodCorrection(quantity = item.quantity * fix.number) else null
            }
        }
        // Grams and millilitres are always written out; without them the number is invented.
        if (stated.isEmpty() && !named && !convertibleNamed &&
            (diaryUnitConversion(item.unit, "g") != null || diaryUnitConversion(item.unit, "ml") != null)
        ) {
            return null
        }
        if (fix.change == LocalFix.Change.more) {
            // "Add cheese" is not more of this food; with calories it is unclear whether they cover the whole or the extra.
            if (totalOnly || unit != null || (!named && itemNameWords.none { it in NutritionTable.words(message) })) return null
            return FoodCorrection(quantity = item.quantity + fix.number)
        }
        return FoodCorrection(quantity = fix.number, unit = unit)
    }

    /** Whether [message] adds [number], as in "another egg" or "another 2 slices", and not "one more thing, I had 3". */
    private fun adds(number: Double, item: FoodItem, message: String): Boolean {
        val match = ADDS.find(message) ?: return false
        fun amounts(text: String) = statedNumbers(text) + LETTERS.findAll(text.lowercase()).mapNotNull { word ->
            NUMBER_WORDS.entries.firstOrNull { word.value in it.value }?.key?.toDouble()
        }
        val rest = message.substring(match.range.last + 1).trim()
        if (floor(number) != number) { // "Another one and a half slices."
            val added = match.value + " " + rest.split(Regex("""[,;:]|\.\s""")).first().split(' ').take(4).joinToString(" ")
            return statedNumbers(added).any { abs(it - number) < 0.01 } || FRACTION_WORDS.containsMatchIn(added)
        }
        // The added number is part of the phrase or beside it: "ביצה אחת נוספת", "ещё одно яйцо".
        val before = message.substring(0, match.range.first).trim().substringAfterLast(' ')
        val after = rest.substringBefore(' ')
        val near = amounts("$before ${match.value} $after")
        return if (near.isEmpty()) number == 1.0 && (amounts(message).isEmpty() || names(item.unit, after) || countsItself(item, after)) else number in near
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

    /** Numbers stated in [text], reading mixed and simple fractions ("1 1/2", "1/2") as their decimal value instead of separate digits. */
    private fun statedNumbers(text: String): List<Double> {
        val values = mutableListOf<Double>()
        var stripped = MIXED_FRACTION.replace(text) { match ->
            val whole = match.groupValues[1].toDoubleOrNull()
            val top = match.groupValues[2].toDoubleOrNull()
            val bottom = match.groupValues[3].toDoubleOrNull()
            if (whole != null && top != null && bottom != null && bottom > 0.0) {
                values += whole + top / bottom
                " "
            } else match.value
        }
        stripped = FRACTION.replace(stripped) { match ->
            val top = match.groupValues[1].toDoubleOrNull()
            val bottom = match.groupValues[2].toDoubleOrNull()
            if (top != null && bottom != null && bottom > 0.0) {
                values += top / bottom
                " "
            } else match.value
        }
        values += numbers(stripped)
        return values
    }

    private fun numbers(text: String): List<Double> =
        CoachReplyCheck.numbers(text).mapNotNull { it?.toDouble()?.takeIf(Double::isFinite) }

    /**
     * Whether a number is written as a word ("one", "una", "три", "שלוש", "half"), so "add cheese" is not one slice.
     * shortcut: covers the shipped languages; add a language's number words when it ships.
     */
    private fun saysNumber(number: Double, message: String, item: FoodItem, fix: LocalFix): Boolean {
        if (floor(number) != number) return FRACTION_WORDS.containsMatchIn(message)
        val n = number.toLong()
        if (n !in 1L..1000L || FRACTION_WORDS.containsMatchIn(message)) return false // "Three quarters" is not three.
        if (fix.change == LocalFix.Change.more && n == 1L && MORE_ONE_WORDS.containsMatchIn(message)) return true
        val lowered = message.lowercase()
        val ordered = LETTERS.findAll(lowered).map { it.value }.toList()
        val raw = ordered.toSet()
        // Hebrew prefixes ("ואחת", "כשלוש") attach to the front of a word.
        val tokens = raw + raw.filter { it.length >= 4 && it[0] in "ובכלמ" && it.all { c -> c in 'א'..'ת' } }.map { it.drop(1) }
        if (n == 1L) {
            // "a"/"an" counts as 1 only right before the unit or food ("only a slice", "an egg"), never "a lot" or Spanish "a más".
            val unitOrFood = ordered.zipWithNext().any { (first, next) ->
                (first == "a" || first == "an") && (
                    unitKey(next) == unitKey(item.unit) ||
                        (fix.unit.isNotBlank() && unitKey(next) == unitKey(fix.unit)) ||
                        countsItself(item, next) ||
                        next in NutritionTable.words(item.name)
                    )
            }
            if (unitOrFood) return true
        }
        return matchesNumberWord(n.toInt(), tokens)
    }

    private fun matchesNumberWord(n: Int, tokens: Set<String>): Boolean {
        NUMBER_WORDS[n]?.let { words -> if (words.any { it in tokens }) return true }
        if (n in 11..19) {
            val unit = n - 10
            if (tokens.any { it == "עשר" || it == "עשרה" } && matchesNumberWord(unit, tokens)) return true
        }
        if (n in 21..99 && n % 10 != 0) {
            val tens = (n / 10) * 10
            val ones = n % 10
            if (matchesNumberWord(tens, tokens) && matchesNumberWord(ones, tokens)) return true
        }
        return false
    }

    private val NUMBER_WORDS: Map<Int, Set<String>> = mapOf(
        1 to setOf("one", "un", "uno", "una", "אחד", "אחת", "один", "одна", "одно", "одну", "одного", "одной", "одним"),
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
        21 to setOf("veintiuno", "veintiún", "veintiun", "veintiuna"),
        22 to setOf("veintidós", "veintidos"),
        23 to setOf("veintitrés", "veintitres"),
        24 to setOf("veinticuatro"),
        25 to setOf("veinticinco"),
        26 to setOf("veintiséis", "veintiseis"),
        27 to setOf("veintisiete"),
        28 to setOf("veintiocho"),
        29 to setOf("veintinueve"),
        30 to setOf("thirty", "treinta", "שלושים", "тридцать", "тридцати"),
        40 to setOf("forty", "cuarenta", "ארבעים", "сорок", "сорока"),
        50 to setOf("fifty", "cincuenta", "חמישים", "пятьдесят", "пятидесяти"),
        60 to setOf("sixty", "sesenta", "שישים", "шестьдесят", "шестидесяти"),
        70 to setOf("seventy", "setenta", "שבעים", "семьдесят", "семидесяти"),
        80 to setOf("eighty", "ochenta", "שמונים", "восемьдесят", "восьмидесяти"),
        90 to setOf("ninety", "noventa", "תשעים", "девяносто", "девяноста"),
        100 to setOf("hundred", "cien", "ciento", "מאה", "сто", "ста"),
    )
    private val ALL_NUMBER_WORDS: Set<String> = NUMBER_WORDS.values.flatten().toSet()
    private val TENS_WORDS: Set<String> = (20..90 step 10).flatMap { NUMBER_WORDS[it].orEmpty() }.toSet()
    private val ONES_WORDS: Set<String> = (1..9).flatMap { NUMBER_WORDS[it].orEmpty() }.toSet()

    private fun isAmountReduction(text: String, item: FoodItem): Boolean {
        if (AMOUNT_REDUCTION.containsMatchIn(text)) return true
        return PARTIAL_REMOVE.containsMatchIn(text) && namesPartOf(item, text)
    }

    /** Whether [text] names an amount that is not all of [item]: "one slice" or "the slice" of three. "This one" is no amount. */
    private fun namesPartOf(item: FoodItem, text: String): Boolean {
        val clean = THIS_ONE.replace(text, " ")
        if (statedNumbers(cleanForAmount(clean, item)).let { it.isNotEmpty() && it.all { number -> number == item.quantity } }) return false
        val unit = unitKey(item.unit)
        val singular = unit !in NutritionTable.words(item.name) && LETTERS.findAll(clean.lowercase()).any { it.value == unit }
        return hasAnyAmount(clean, item) || item.quantity > 1.0 && (singular || BARE_SINGULAR_UNIT.containsMatchIn(clean))
    }

    private fun isChoiceOfAmounts(text: String, item: FoodItem): Boolean {
        val clean = cleanForAmount(text, item)
        if (DIGIT_RANGE.containsMatchIn(clean) || SPANISH_A_RANGE.containsMatchIn(clean) || BETWEEN_RANGE.containsMatchIn(clean)) return true
        for (match in WORD_HYPHEN.findAll(clean)) {
            val first = match.groupValues[1].lowercase()
            val second = match.groupValues[2].lowercase()
            if (first in ALL_NUMBER_WORDS && second in ALL_NUMBER_WORDS && !(first in TENS_WORDS && second in ONES_WORDS)) return true
        }
        for (match in CHOICE_WORD.findAll(clean)) {
            val before = clean.substring(0, match.range.first)
            val after = clean.substring(match.range.last + 1)
            if (hasAnyAmount(after, item) && (hasAnyAmount(before, item) || namesUnitOrFood(before, item))) return true
        }
        if (!CHANGE.containsMatchIn(clean)) {
            for (match in RANGE_WORD.findAll(clean)) {
                val before = clean.substring(0, match.range.first)
                val after = clean.substring(match.range.last + 1)
                if (hasAnyAmount(before, item) && hasAnyAmount(after, item)) return true
            }
        }
        return false
    }

    private fun cleanForAmount(text: String, item: FoodItem): String =
        if (item.name.any { it.isDigit() }) text.replace(item.name, " ", ignoreCase = true) else text

    private fun hasAnyAmount(text: String, item: FoodItem): Boolean {
        val clean = cleanForAmount(text, item)
        if (statedNumbers(clean).isNotEmpty() || FRACTION_WORDS.containsMatchIn(clean)) return true
        val ordered = LETTERS.findAll(clean.lowercase()).map { it.value }.toList()
        val tokens = ordered.toSet() + ordered.filter { it.length >= 4 && it[0] in "ובכלמ" && it.all { c -> c in 'א'..'ת' } }.map { it.drop(1) }
        if (tokens.any { it in ALL_NUMBER_WORDS }) return true
        return ordered.zipWithNext().any { (first, next) ->
            (first == "a" || first == "an") && (
                unitKey(next) == unitKey(item.unit) ||
                    countsItself(item, next) ||
                    next in NutritionTable.words(item.name)
                )
        }
    }

    private fun namesUnitOrFood(text: String, item: FoodItem): Boolean =
        names(item.unit, text) || BARE_SINGULAR_UNIT.containsMatchIn(text) || nameWords(item.name).any { it in nameWords(text) }

    private fun namesConvertibleUnit(unit: String, message: String): Boolean {
        if (names(unit, message)) return true
        val canonical = when (unit.trim().lowercase()) {
            "mg", "milligram", "milligrams" -> "mg"
            "g", "gram", "grams" -> "g"
            "kg", "kilogram", "kilograms" -> "kg"
            "ml", "milliliter", "milliliters", "millilitre", "millilitres" -> "ml"
            "l", "liter", "liters", "litre", "litres" -> "l"
            "tsp", "teaspoon", "teaspoons" -> "tsp"
            "tbsp", "tablespoon", "tablespoons" -> "tbsp"
            else -> return false
        }
        val aliases = CONVERTIBLE_UNIT_ALIASES[canonical] ?: return false
        val lowered = message.lowercase()
        val tokens = LETTERS.findAll(lowered).map { it.value }.toSet()
        return aliases.any { it in tokens || (it.any { c -> !c.isLetter() } && it in lowered) }
    }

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
        val key = NutritionTable.unitWord(unit.trim().trimEnd('.').lowercase())
        return if (key.length > 3 && key.endsWith("s")) key.dropLast(1) else key
    }

    private fun names(unit: String, message: String): Boolean {
        val key = unitKey(unit)
        if (key.isEmpty()) return false
        return LETTERS.findAll(message.lowercase()).any { unitKey(it.value) == key }
    }
}

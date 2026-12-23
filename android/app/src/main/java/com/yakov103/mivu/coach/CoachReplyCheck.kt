package com.yakov103.mivu.coach

import com.yakov103.mivu.diary.NutritionValues
import com.yakov103.mivu.diary.SubmissionState
import com.yakov103.mivu.diary.blankLikeSwift
import java.math.BigDecimal
import java.math.RoundingMode

// Port of ios/Mivu/Coach/CoachReplyCheck.swift.

/**
 * Decides whether the model's prose may be shown: every number must come from this turn's facts.
 * Independent of the store and UI so a server worker can run the same check.
 */
object CoachReplyCheck {
    private val uuid = Regex("[0-9A-Fa-f]{8}-[0-9A-Fa-f]{4}-[0-9A-Fa-f]{4}-[0-9A-Fa-f]{4}-[0-9A-Fa-f]{12}")
    // Groups of three after a comma or a thin or no-break space ("1,240", "1 240"); a comma before one or two digits is a
    // decimal ("73,5"), as many languages write it.
    private val number = Regex("""-?\d{1,3}(?:[, \u202F\u00A0]\d{3}(?!\d))+(?:[.,]\d{1,2}(?!\d)|\.\d+)?|-?\d+(?:,\d{1,2}(?!\d)|\.\d+)?""")
    private val groupSeparators = Regex("""[ \u202F\u00A0]|,(?=\d{3})""")
    private val nutrients = listOf(NutritionValues::kcal, NutritionValues::carbs, NutritionValues::protein, NutritionValues::fat)

    fun allowedNumbers(sources: List<String>, receipts: List<CoachCommittedReceipt>): Set<BigDecimal> {
        // IDs are digit soup: their fragments would ground almost any number.
        val values = sources.flatMap { numbers(it.replace(uuid, "")).filterNotNull() }.toMutableList()
        for (receipt in receipts) {
            for (item in receipt.items) {
                values += decimal(item.quantity)
                item.nutrition?.let { n -> values += nutrients.mapNotNull { it(n)?.let(::decimal) } }
            }
            for (nutrient in nutrients) {
                val parts = receipt.items.mapNotNull { it.nutrition?.let(nutrient) }
                if (parts.isNotEmpty()) values += decimal(parts.sum())
            }
            values += listOfNotNull(receipt.weightValue?.let(::decimal), receipt.workoutMinutes?.let { BigDecimal(it) })
        }
        // Sign is phrasing ("down 0.4 kg"), so compare magnitudes.
        return values.map { it.abs() }.flatMap { listOf(it, rounded(it, BigDecimal.ONE), rounded(it, BigDecimal.TEN)) }
            .map(::normalized).toSet()
    }

    /** Numbers in [text]; null marks one that cannot be read, which never counts as grounded. */
    fun numbers(text: String): List<BigDecimal?> {
        // Digits in any script (Arabic-Indic, Devanagari…) read as 0–9, with Arabic separators as "." and ",".
        val plain = StringBuilder()
        text.codePoints().forEach { cp ->
            when {
                cp == '\u066B'.code -> plain.append('.')
                cp == '\u066C'.code -> plain.append(',')
                Character.getType(cp) == Character.DECIMAL_DIGIT_NUMBER.toInt() -> plain.append(Character.digit(cp, 10))
                else -> plain.appendCodePoint(cp)
            }
        }
        val converted = plain.toString()
        return number.findAll(converted).map { match ->
            var token = match.value.replace(groupSeparators, "").replace(",", ".")
            // A hyphen joining date parts or a range is not a minus sign.
            if (token.startsWith("-") && match.range.first > 0 && isNumeric(converted[match.range.first - 1])) token = token.drop(1)
            token.toBigDecimalOrNull() // an unreadable number fails closed
        }.toList()
    }

    private fun isNumeric(c: Char) = Character.getType(c).toByte() in setOf(Character.DECIMAL_DIGIT_NUMBER, Character.LETTER_NUMBER, Character.OTHER_NUMBER)

    /** The model ends a reply with this line when the reply says something was saved, in any language. */
    const val SAVE_MARKER = "<saved/>"

    // Models vary the spelling ("<saved />", "<Saved/>", in backticks), so match the tag loosely.
    private val marker = Regex("""`?<\s*saved\s*/?\s*>`?""", RegexOption.IGNORE_CASE)

    data class SaveSplit(val text: String, val claimsSave: Boolean)

    /** The prose without the marker, and whether the marker was present. */
    fun splitSaveClaim(prose: String) = SaveSplit(prose.replace(marker, "").trim(), marker.containsMatchIn(prose))

    private val hedge = Regex("""~|\b(?:about|around|roughly|approximately|typically|usually|nearly)\b""", RegexOption.IGNORE_CASE)
    private val diaryWords = Regex(
        """\b(?:left|remaining|to go|so far|today|yesterday|this week|goal|target|budget|average|you're|you are|you've|you have|you had|you ate|your)\b""", // not shown: matches model prose
        RegexOption.IGNORE_CASE)
    // Words English does not share with German, Dutch, Italian, Spanish or French; "in", "is" and "per" are left out on purpose.
    private val englishOnlyWords = Regex("""\b(?:the|and|are|has|have|you|your|with|that|this|about|around|roughly|typically|usually|nearly|approximately|makes|adds|fits|left|today)\b""")
    private fun clearlyEnglish(prose: String) =
        prose.all { it.code < 128 || it in "\u2019\u2013\u2014\u2026" } && englishOnlyWords.findAll(prose.lowercase()).map { it.value }.toSet().size >= 2

    /** [generalFacts] lets a read-only answer use typical food values in hedged sentences that do not describe the diary. */
    fun passes(prose: String, allowed: Set<BigDecimal>, receipts: List<CoachCommittedReceipt>, claimsSave: Boolean = false, generalFacts: Boolean = false): Boolean {
        if (prose.blankLikeSwift()) return false
        val awaiting = receipts.any { it.mealID != null && it.submissionState == SubmissionState.awaitingReview }
        if (awaiting) {
            // shortcut: English-only net beside the marker, remove once a live evaluation shows the marker alone holds.
            val lowered = prose.lowercase()
            if (claimsSave || "logged" in lowered || "saved" in lowered) return false
        }
        fun grounded(text: String) = numbers(text).all { it != null && normalized(it.abs()) in allowed }
        // A review-only turn counts nothing toward the day, so it may answer the question like a read-only turn.
        if (!generalFacts || !receipts.all { it.mealID != null && it.submissionState == SubmissionState.awaitingReview }) return grounded(prose)
        // A hedged sentence may skip grounding only when it doesn't describe the diary, and only in a language whose diary
        // words are known; any other language grounds every number.
        // shortcut: English only on Android (its UI is English-only), and only when the prose is clearly English: ASCII with two
        // words English does not share with its neighbours. In doubt every number is grounded.
        if (!clearlyEnglish(prose)) return grounded(prose)
        return prose.split(Regex("""[.!?]\s+|\n+""")).filter { it.isNotBlank() }.all { sentence ->
            val plain = sentence.replace('\u2019', '\'')
            grounded(plain) || (hedge.containsMatchIn(plain) && !diaryWords.containsMatchIn(plain))
        }
    }

    // Like Swift's shortest description: 73.6 stays 73.6, without binary noise.
    private fun decimal(value: Double) = BigDecimal(value.toString())

    private fun rounded(value: BigDecimal, step: BigDecimal) = value.divide(step).setScale(0, RoundingMode.HALF_UP).multiply(step)

    // BigDecimal equality includes scale (1.0 != 1); Decimal's does not.
    private fun normalized(value: BigDecimal): BigDecimal = value.stripTrailingZeros().let { if (it.signum() == 0) BigDecimal.ZERO else it }
}

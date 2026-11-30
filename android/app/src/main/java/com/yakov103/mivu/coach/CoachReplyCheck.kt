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
    private val number = Regex("""-?\d{1,3}(?:,\d{3})+(?:\.\d+)?|-?\d+(?:\.\d+)?""")
    private val nutrients = listOf(NutritionValues::kcal, NutritionValues::carbs, NutritionValues::protein, NutritionValues::fat)

    fun allowedNumbers(sources: List<String>, receipts: List<CoachCommittedReceipt>): Set<BigDecimal> {
        // IDs are digit soup: their fragments would ground almost any number.
        val values = sources.flatMap { numbers(it.replace(uuid, "")) }.toMutableList()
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

    fun numbers(text: String): List<BigDecimal> = number.findAll(text).mapNotNull { match ->
        var token = match.value.replace(",", "")
        // A hyphen joining date parts or a range is not a minus sign.
        if (token.startsWith("-") && match.range.first > 0 && text[match.range.first - 1].isDigit()) token = token.drop(1)
        token.toBigDecimalOrNull()
    }.toList()

    /** The model ends a reply with this line when the reply says something was saved, in any language. */
    const val SAVE_MARKER = "<saved/>"

    // Models vary the spelling ("<saved />", "<Saved/>", in backticks), so match the tag loosely.
    private val marker = Regex("""`?<\s*saved\s*/?\s*>`?""", RegexOption.IGNORE_CASE)

    data class SaveSplit(val text: String, val claimsSave: Boolean)

    /** The prose without the marker, and whether the marker was present. */
    fun splitSaveClaim(prose: String) = SaveSplit(prose.replace(marker, "").trim(), marker.containsMatchIn(prose))

    private val hedge = Regex("""~|\b(?:about|around|roughly|approximately|typically|usually|nearly)\b""", RegexOption.IGNORE_CASE)
    private val diaryWords = Regex(
        """\b(?:left|remaining|to go|so far|today|yesterday|this week|goal|target|budget|average|you're|you are|you've|you have|you had|you ate|your)\b""",
        RegexOption.IGNORE_CASE)
    private val englishWords = Regex("""\b(?:the|is|are|has|have|of|and|per|you|to|in|it|that|with)\b""", RegexOption.IGNORE_CASE)

    /** [generalFacts] lets a read-only answer use typical food values in hedged sentences that do not describe the diary. */
    fun passes(prose: String, allowed: Set<BigDecimal>, receipts: List<CoachCommittedReceipt>, claimsSave: Boolean = false, generalFacts: Boolean = false): Boolean {
        if (prose.blankLikeSwift()) return false
        val awaiting = receipts.any { it.mealID != null && it.submissionState == SubmissionState.awaitingReview }
        if (awaiting) {
            // shortcut: English-only net beside the marker, remove once a live evaluation shows the marker alone holds.
            val lowered = prose.lowercase()
            if (claimsSave || "logged" in lowered || "saved" in lowered) return false
        }
        fun grounded(text: String) = numbers(text).all { normalized(it.abs()) in allowed }
        // A review-only turn counts nothing toward the day, so it may answer the question like a read-only turn.
        if (!generalFacts || !receipts.all { it.mealID != null && it.submissionState == SubmissionState.awaitingReview }) return grounded(prose)
        // A hedged sentence may skip grounding only when it doesn't describe the diary, and only in a language whose diary
        // words are known; any other language grounds every number.
        // shortcut: English only on Android (its UI is English-only); add a language's diary words when it ships.
        if (!englishWords.containsMatchIn(prose)) return grounded(prose)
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

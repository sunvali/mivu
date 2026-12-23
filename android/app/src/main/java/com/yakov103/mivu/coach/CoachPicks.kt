package com.yakov103.mivu.coach

import com.yakov103.mivu.diary.CoachPick
import com.yakov103.mivu.diary.NutritionValues
import com.yakov103.mivu.diary.atMost
import com.yakov103.mivu.diary.isValidPicks
import com.yakov103.mivu.diary.trimmedLikeSwift
import java.math.BigDecimal
import java.math.RoundingMode
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject

// Port of ios/Mivu/Coach/CoachPicks.swift.

/** Pip's picks: the options `suggest_options` carries, their rules for the model, and how a later turn reads them. */
object CoachPicks {
    private val KEYS = setOf("name", "reason", "kcal", "carbs", "protein", "fat", "checks", "groups")
    /** Swift `Character.isNewline`. */
    private const val NEWLINES = "\n\r\u000B\u000C\u0085\u2028\u2029"

    /**
     * The model's options, or [CoachError.InvalidArguments], which the engine hands back for one corrected call.
     * [watched] lists the subjects the person watches (gluten): every option must then carry its mark.
     */
    internal fun parse(raw: JsonElement?, watched: List<String>): List<CoachPick> {
        val picks = (raw as? JsonArray ?: invalid()).map { element ->
            val row = CoachTools.Args(element as? JsonObject ?: invalid())
            if (!KEYS.containsAll(row.keys)) invalid()
            // The reason is drawn on the card as written, so a number in it would skip the reply's number check.
            // A name keeps the menu's own digits (7 Up, a 12-inch pizza).
            fun words(key: String, limit: Int, numbers: Boolean = false): String = row.text(key)?.trimmedLikeSwift()?.takeIf {
                it.isNotEmpty() && it.atMost(limit) && it.none { c -> c in NEWLINES } && (numbers || CoachReplyCheck.numbers(it).isEmpty())
            } ?: invalid()
            fun nutrient(key: String, limit: Double): Double? =
                if (!row.present(key)) null else CoachTools.number(row[key])?.takeIf { it in 0.0..limit } ?: invalid()
            CoachPick(words("name", 60, numbers = true), words("reason", 120),
                NutritionValues(nutrient("kcal", 5000.0), nutrient("carbs", 1000.0), nutrient("protein", 1000.0), nutrient("fat", 1000.0)),
                CoachTools.checks(row["checks"]), CoachTools.groups(row["groups"])).also { pick ->
                // An unmarked option would read as fine to eat.
                if (!watched.all { subject -> pick.checks.orEmpty().any { it.about == subject } }) invalid()
            }
        }
        if (!isValidPicks(picks) || picks.map { it.name.lowercase() }.toSet().size != picks.size) invalid()
        return picks
    }

    private fun invalid(): Nothing = throw CoachError.InvalidArguments

    /** The tool result: the options as the app showed them, so numbers Pip repeats in prose are grounded. */
    fun output(picks: List<CoachPick>): String =
        """{"logged":false,"shown":true,"options":${coachJSON(ListSerializer(CoachPick.serializer()), picks)}}"""

    /** The options of an earlier reply as one line for the model, without reasons, so "I had the salmon" finds its numbers. */
    fun line(picks: List<CoachPick>): String = picks.joinToString("; ", "[picks ", "]") { pick ->
        val numbers = pick.nutrition.run { listOf("kcal" to kcal, "carbs" to carbs, "protein" to protein, "fat" to fat) }.mapNotNull { (label, value) ->
            value?.let { "$label ${BigDecimal.valueOf(it).setScale(1, RoundingMode.HALF_EVEN).stripTrailingZeros().toPlainString()}" }
        }
        (listOf(pick.name) + listOfNotNull(numbers.joinToString(" ").ifEmpty { null }) + pick.checks.orEmpty().map { "${it.about} ${it.level.raw}" } +
            listOfNotNull(pick.groups?.let { if (it.isEmpty()) "free food" else "groups " + it.joinToString(",") })).joinToString(" | ")
    }

    const val TOOL_DESCRIPTION = "Show 2 to 4 options the person could eat as cards with one-tap logging, following the Pip's picks rules. Read-only: it saves nothing and the options are not eaten food. The result echoes the options the app showed."

    /** Joined to the stable rules of every request that offers the tool; it never changes, so the cacheable prefix holds. */
    const val INSTRUCTION = "Pip's picks: when the person asks what to order, eat, cook or choose before eating, with or without a photo of a menu, a fridge or a shelf, call suggest_options once, after reading get_progress for today and get_preferences. This replaces recommending foods in prose alone, also when they name the foods to choose between. A question about a single food, such as is rice ok, is answered in words without it. A photo of a menu, a fridge or a shelf sent with such a question shows what they could eat, never what they ate: log nothing from it. Offer 2 to 4 options that fit what is left of their day and their preferences, best fit first; from a photo offer only what is visible in it, named as the menu names it; without a photo offer ordinary dishes that suit the place or the foods they mention. kcal, carbs, protein and fat are your uncertain estimates for one typical serving; use null for a value you cannot estimate. name is short and plain. reason is one short sentence in the person's language saying why the option fits, for example High in protein and light enough to leave room for dinner. reason never contains a number. When food check rules apply, set checks on every option by those rules, judging from the menu text or the photo. A dish cooked in a restaurant or other unknown kitchen is never none for a strict subject, because how it is made is unknown: use may unless it is contains. Leave out a dish that contains a strict subject unless the person asked about it or too few others exist, and never give it a reason that says it fits. Never write or say that an option is safe or free of something; the app adds its own line telling the person to ask the kitchen. When portion rules apply, set groups on every option by those rules. After the tool returns, reply in one or two short sentences that name your first pick and how it fits what is left; do not list the options or repeat all their numbers, because the cards show them. Later, when the person says they had, ate or chose one of those options, in a reply to that message or in their own words, it is a consumption statement: the [picks …] line on that message carries each option's numbers, so call log_food for today with that option as 1 serving, with its name, kcal, carbs, protein and fat and its checks and groups, unless they describe a different food or amount. "
}

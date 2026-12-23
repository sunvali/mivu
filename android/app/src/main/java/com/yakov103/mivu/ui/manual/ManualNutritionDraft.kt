@file:UseSerializers(SwiftUUID::class)

package com.yakov103.mivu.ui.manual

import com.yakov103.mivu.diary.DiaryError
import com.yakov103.mivu.diary.FoodItem
import com.yakov103.mivu.diary.NutritionProvenance
import com.yakov103.mivu.diary.NutritionValues
import com.yakov103.mivu.diary.SwiftUUID
import com.yakov103.mivu.diary.validateItems
import java.math.BigDecimal
import java.math.RoundingMode
import java.util.UUID
import kotlinx.serialization.Serializable
import kotlinx.serialization.UseSerializers

/** The text a person typed, as iOS `ManualNutritionDraft`. Serializable so `SavedStateHandle` keeps it through process death. */
@Serializable
data class ManualNutritionDraft(
    val name: String = "",
    val quantity: String = "100",
    /** A canonical unit key such as "g"; screens show it with [shownUnit]. */
    val unit: String = "g",
    val kcal: String = "",
    val carbs: String = "",
    val protein: String = "",
    val fat: String = "",
    /** Nutrients per one unit; amount changes scale from here, so dragging never compounds rounding. */
    private val perUnit: List<Double?> = listOf(null, null, null, null),
    /** The recent food the values were copied from; each value keeps its source until it is edited. */
    private val origin: FoodItem? = null,
    private val fromOrigin: Set<Int> = emptySet(),
    /** The amount the nutrient texts currently hold for; it stays put while the amount field is mid-edit. */
    private val basisAmount: Double? = 100.0,
) {
    private val texts get() = listOf(kcal, carbs, protein, fat)
    val usesRecentFood get() = origin != null
    val isDirty get() = name.isNotEmpty() || quantity != "100" || unit != "g" || texts.any { it.isNotEmpty() }
    val amount: Double? get() = number(quantity)?.takeIf { it > 0 && it.isFinite() }

    /** Blank is unknown; anything else must be a number from 0 to 10,000,000. */
    fun nutrientInvalid(text: String) = text.isNotEmpty() && number(text)?.let { it.isFinite() && it in 0.0..10_000_000.0 } != true

    private fun scaled(field: Int, at: Double?): String? =
        if (at == null) null else perUnit[field]?.let { shown(it * at, field) }

    /** A typed value holds for the amount it was typed at, so re-base any value that no longer matches. */
    private fun synced(): ManualNutritionDraft {
        val basis = basisAmount ?: return this
        val typed = texts.indices.filter { scaled(it, basis) != texts[it] }
        return copy(perUnit = perUnit.mapIndexed { i, old -> if (i in typed) number(texts[i])?.div(basis)?.takeIf(Double::isFinite) else old },
            fromOrigin = fromOrigin - typed.toSet())
    }

    fun withAmount(text: String): ManualNutritionDraft {
        val next = synced().copy(quantity = text)
        val amount = next.amount ?: return next
        val values = next.texts.mapIndexed { i, old -> next.scaled(i, amount) ?: old }
        return next.copy(kcal = values[0], carbs = values[1], protein = values[2], fat = values[3], basisAmount = amount)
    }

    /** Grams can't become pieces without knowing the food, so totals stay and the new amount becomes the base. */
    fun withUnit(newUnit: String): ManualNutritionDraft {
        val synced = synced()
        val next = synced.copy(unit = newUnit, quantity = if (isMass(newUnit)) "100" else "1")
        val amount = next.amount!!
        val old = synced.basisAmount
        return next.copy(basisAmount = amount,
            perUnit = if (old == null) next.perUnit else next.perUnit.map { v -> v?.let { it * old / amount }?.takeIf(Double::isFinite) })
    }

    /** Refills everything from a food logged before. */
    fun using(food: FoodItem): ManualNutritionDraft {
        val values = food.nutrition.run { listOf(kcal, carbs, protein, fat) }
        val next = copy(name = food.name, unit = food.unit, quantity = text(food.quantity, 2), origin = food)
        val base = next.amount ?: food.quantity
        val shown = values.mapIndexed { i, v -> v?.let { shown(it, i) }.orEmpty() }
        return next.copy(kcal = shown[0], carbs = shown[1], protein = shown[2], fat = shown[3], basisAmount = next.amount,
            perUnit = values.map { v -> v?.div(base)?.takeIf(Double::isFinite) }, fromOrigin = values.indices.filter { values[it] != null }.toSet())
    }

    /** iOS `item()`: throws `InvalidData` unless the amount is above 0, at least one nutrient is filled and every filled one is valid. */
    fun item(id: UUID): FoodItem {
        val amount = amount
        if (amount == null || texts.any(::nutrientInvalid) || texts.all { it.isEmpty() }) throw DiaryError.InvalidData("manual draft")
        val values = texts.map(::number)
        val sources = KEYS.indices.filter { values[it] != null }.associate { i ->
            val copied = origin?.takeIf { i in fromOrigin && scaled(i, basisAmount) == texts[i] }?.let { it.nutrientSources[KEYS[i]] ?: it.provenance }
            KEYS[i] to (copied ?: NutritionProvenance.user)
        }
        val source = origin?.takeUnless { sources.values.all { it == NutritionProvenance.user } }
        val item = FoodItem(id, name.trim(), amount, unit.trim(), NutritionValues(values[0], values[1], values[2], values[3]),
            source?.provenance ?: NutritionProvenance.user, source?.reference ?: "Entered manually", source?.uncertain ?: false, sources) // not shown: stored, mapped when shown
        validateItems(listOf(item))
        return item
    }

    companion object {
        val UNITS = listOf("g", "ml", "serving", "piece")
        private val KEYS = listOf("kcal", "carbs", "protein", "fat")

        fun isMass(unit: String) = unit == "g" || unit == "ml"

        // Swift `Double(String)` grammar; Kotlin's own parser also takes "1d", "1f" and hex.
        private val decimal = Regex("[+-]?(\\d+\\.?\\d*|\\.\\d+)([eE][+-]?\\d+)?")

        fun number(text: String): Double? = text.trim().replace(',', '.').takeIf(decimal::matches)?.toDouble()

        internal fun text(value: Double, digits: Int): String = if (!value.isFinite()) "" else
            BigDecimal.valueOf(value).setScale(digits, RoundingMode.HALF_EVEN).stripTrailingZeros().toPlainString()

        /** Energy shows whole kcal and macros one decimal, so scaled values stay readable. */
        private fun shown(value: Double, field: Int) = text(value, if (field == 0) 0 else 1)
    }
}

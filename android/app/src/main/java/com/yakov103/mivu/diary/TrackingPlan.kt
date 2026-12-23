package com.yakov103.mivu.diary

import kotlin.math.abs
import kotlinx.serialization.Serializable

// Port of ios/Mivu/Diary/TrackingPlan.swift. The words a person reads are in ui/meal/PortionViews.kt.

/** A group a dietitian's list counts a food in, in the order the app shows them. The names are the stored values. */
@Suppress("EnumEntryName")
enum class FoodGroup {
    protein, carb, fat;

    /** The stored nutrient this group is counted from. */
    fun grams(nutrition: NutritionValues) = when (this) { protein -> nutrition.protein; carb -> nutrition.carbs; fat -> nutrition.fat }
}

/** One number per group: portions eaten, a daily budget, or grams in one portion. */
@Serializable
data class PortionValues(val carb: Double? = null, val protein: Double? = null, val fat: Double? = null) {
    operator fun get(group: FoodGroup) = when (group) { FoodGroup.carb -> carb; FoodGroup.protein -> protein; FoodGroup.fat -> fat }
    fun with(group: FoodGroup, value: Double?) = when (group) {
        FoodGroup.carb -> copy(carb = value); FoodGroup.protein -> copy(protein = value); FoodGroup.fat -> copy(fat = value)
    }

    companion object {
        fun of(value: (FoodGroup) -> Double?) = PortionValues(value(FoodGroup.carb), value(FoodGroup.protein), value(FoodGroup.fat))
    }
}

/** How a person tracks, saved on the dated goal so earlier days keep the plan they were logged under. */
@Serializable
data class TrackingPlan(
    /** A string, so a backup from a newer build with another kind still loads; an unknown kind reads as calories. */
    val kind: String,
    /** Portions a day; null is a group without a number. Kept while the kind is calories, for the next time. */
    val budget: PortionValues = PortionValues(),
    /** Grams of the group's nutrient in one portion. */
    val sizes: PortionValues = DEFAULT_SIZES,
) {
    val isPortions get() = kind == PORTIONS

    /** Switches to portions, suggesting a budget only when none was ever set. */
    fun turnedOn(targets: NutritionValues) = copy(kind = PORTIONS, budget = if (budget == PortionValues()) suggestedBudget(targets, sizes) else budget)

    companion object {
        const val CALORIES = "calories"
        const val PORTIONS = "portions"
        val kinds = listOf(CALORIES, PORTIONS)
        val DEFAULT_SIZES = PortionValues(carb = 15.0, protein = 13.0, fat = 5.0)
        /** Grams a portion may hold. The floor keeps a count finite: a size near zero would make one food thousands of portions. */
        val sizeRange = 0.1..1000.0
        val budgetRange = 0.0..100.0

        /**
         * A first budget for the person to correct, to the nearest half portion. It follows the calorie goal, because portions
         * count by food type: a protein food brings its own fat, so dividing gram targets by portion sizes would hand out far
         * more food than the calories allow. Energy per portion is the exchange lists' (80 kcal for 15 g of carbs, 75 kcal for
         * 7 g of protein, 45 kcal for 5 g of fat), shared 45 / 40 / 15. Without a calorie goal, gram targets are divided by the sizes.
         */
        fun suggestedBudget(targets: NutritionValues, sizes: PortionValues) = PortionValues.of { group ->
            val size = sizes[group]?.takeIf { it > 0 } ?: return@of null
            val (share, kcalPerGram) = when (group) {
                FoodGroup.carb -> 0.45 to 80.0 / 15; FoodGroup.protein -> 0.40 to 75.0 / 7; FoodGroup.fat -> 0.15 to 9.0
            }
            (targets.kcal?.let { it * share / (size * kcalPerGram) } ?: group.grams(targets)?.let { it / size })?.let(Portions::half)
        }

        /** The one extra developer message for a person whose goal counts in portions; null for everyone else. */
        fun instruction(goal: GoalRecord?): String? {
            val plan = goal?.portionPlan ?: return null
            // One decimal at most, as iOS writes it.
            fun number(value: Double?) = value?.let { it.toBigDecimal().setScale(1, java.math.RoundingMode.HALF_EVEN).stripTrailingZeros().toPlainString() }
            val sizes = "${number(plan.sizes.protein) ?: "13"} g of protein, ${number(plan.sizes.carb) ?: "15"} g of carbs and ${number(plan.sizes.fat) ?: "5"} g of fat in one portion"
            val budget = FoodGroup.entries.joinToString(", ") { "${it.name} ${number(plan.budget[it]) ?: "no number"}" }
            return "Portions: this person counts food in portions, like a dietitian's exchange list, instead of grams. On every item in log_food and append_food set groups to the portion groups that food counts in, by its food type and not by its grams: carb for bread, rice, pasta, cereals, potato, corn, legumes, fruit, sweets and sugary drinks; protein for meat, poultry, fish, eggs, cheese, milk, yogurt and tofu; fat for oil, butter, nuts, seeds, avocado, tahini, mayonnaise and cream. A food counts only in the group its type belongs to, even when it holds other nutrients: eggs are protein only and bread is carb only. Use an empty list for a free food: non-starchy vegetables, water, and coffee or tea without sugar or milk. A mixed dish logged as one item lists every group that is a real part of it, for example pizza is carb, protein and fat. Never compute a portion count yourself: the app divides the food's grams by this person's portion sizes, $sizes. Their budget in portions a day is $budget. The results of log_food, append_food and edit_item carry portions, where meal is what that meal cost, dayUsed is the day so far and dayLeft is what remains, negative when over; context.portions has dayUsed and dayLeft for today. After logging, add one short line with what the meal cost and what is left today, read from those numbers and never calculated, in this form: 1 protein and 1 carb. 4 protein and 5 carb left today. Say a count with its group name as written, never proteins or carbs, and write a half as ½. Speak in portions rather than grams unless asked for grams. When the person says their list counts a food differently, correct it at once with edit_item groups and confirm in one short line. Portions are only a way of counting food: never relate them to insulin, medication or any dose, and never present them as medical advice."
        }
    }
}

/** The one calculation every screen and Coach read: foods and portion sizes in, portions out. */
object Portions {
    /** To the nearest half, halves away from zero as Swift rounds. */
    fun half(value: Double) = Math.copySign(Math.floor(abs(value) * 2 + 0.5) / 2, value)

    /** Unrounded portions per group. A food never grouped counts from its grams in every group; a grouped food only in its own. */
    fun used(items: List<FoodItem>, sizes: PortionValues) = PortionValues.of { group -> items.sumOf { used(group, it.groups, it.nutrition, sizes) } }

    private fun used(group: FoodGroup, groups: List<String>?, nutrition: NutritionValues, sizes: PortionValues): Double {
        val size = sizes[group]?.takeIf { it > 0 }
        val grams = group.grams(nutrition)
        return if (size == null || grams == null || groups?.contains(group.name) == false) 0.0 else grams / size
    }

    /** What one food costs, group by group, as shown; a free food is an empty map and an uncounted one is null. */
    fun counts(groups: List<String>?, nutrition: NutritionValues, sizes: PortionValues): Map<FoodGroup, String>? =
        if (groups?.isEmpty() == true) emptyMap() else shown(PortionValues.of { used(it, groups, nutrition, sizes) }).ifEmpty { null }

    /** The groups that show above zero. */
    fun shown(used: PortionValues): Map<FoodGroup, String> = FoodGroup.entries.associateWith { shown(used[it] ?: 0.0) }.filterValues { it != "0" }

    /** To the nearest half: "0", "½", "1", "1½". */
    fun shown(value: Double): String {
        if (!value.isFinite()) return "0"
        // Capped so a stored size from another build can never overflow the integer.
        val halves = Math.floor(minOf(abs(value), 100_000.0) * 2 + 0.5).toInt()
        val whole = java.text.NumberFormat.getIntegerInstance().format(halves / 2)
        return if (halves % 2 == 0) whole else if (halves == 1) "½" else "\u2066$whole½\u2069" // isolated, or Hebrew shows ½1
    }

    /** The budget shown minus the count shown, so "3 of 5" always reads "2 left"; negative when over. */
    fun gap(used: Double, budget: Double) = half(budget) - half(used)

    /** A tap on a group chip in the food editor: the group switches, and switching the last one off leaves a free food. */
    fun toggling(group: FoodGroup, groups: List<String>?): List<String> {
        val chosen = groups.orEmpty().toSet().let { if (group.name in it) it - group.name else it + group.name }
        return FoodGroup.entries.map { it.name }.filter { it in chosen }
    }
}

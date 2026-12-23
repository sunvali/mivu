package com.yakov103.mivu.diary

import kotlinx.serialization.Serializable

// Ports of iOS nutritionTotals (DiaryModels.swift:360), dayNutritionTotals (DiaryReadModels.swift:167),
// ProgressAnalytics.daily(snapshot:) (ProgressAnalytics.swift:53,80) and DiarySnapshot.goal(on:) (DiaryModels.swift:272).

@Serializable
data class NutritionTotals(
    val kcal: Double?,
    val carbs: Double?,
    val protein: Double?,
    val fat: Double?,
    val unknownItemCount: Int,
) {
    /** Nothing logged yet reads 0; a logged-but-unknown nutrient stays null. */
    val zeroIfEmpty: NutritionTotals get() = if (this == nutritionTotals(emptyList())) NutritionTotals(0.0, 0.0, 0.0, 0.0, 0) else this
}

data class DailyProgress(
    val foodTotals: NutritionTotals?,
    val goal: GoalRecord?,
    val remainingFromRecorded: NutritionValues,
    /** Calories that earn back budget; null only when the day has no workouts. */
    val estimatedBurnKcal: Double?,
    val exerciseAdjustedKcalRemaining: Double?,
    val credit: ExerciseCredit,
)

/** Each nutrient adds the items that know it and is nil only when none do; unknownItemCount discloses the gap. */
private fun sumOrNull(values: List<Double?>): Double? = values.filterNotNull().takeIf { it.isNotEmpty() }?.sum()

fun nutritionTotals(items: List<FoodItem>) = NutritionTotals(
    sumOrNull(items.map { it.nutrition.kcal }),
    sumOrNull(items.map { it.nutrition.carbs }),
    sumOrNull(items.map { it.nutrition.protein }),
    sumOrNull(items.map { it.nutrition.fat }),
    items.count { with(it.nutrition) { kcal == null || carbs == null || protein == null || fat == null } },
)

private val DiaryMeal.isSaved get() = revision > 0
internal val DiaryMeal.hasUnresolvedInput
    get() = (!isSaved && submissions.isEmpty()) ||
        submissions.any { it.state != SubmissionState.saved && it.state != SubmissionState.cancelled }

fun dayNutritionTotals(meals: List<DiaryMeal>, complete: Boolean): NutritionTotals {
    val items = meals.filter { it.isSaved }.flatMap { it.items }
    if (items.isEmpty() && complete && meals.none { it.hasUnresolvedInput }) return NutritionTotals(0.0, 0.0, 0.0, 0.0, 0)
    return nutritionTotals(items)
}

fun goalOn(date: String, goals: List<GoalRecord>): GoalRecord? =
    goals.filter { it.effectiveLocalDate <= date }.maxByOrNull { it.effectiveLocalDate }

private fun remaining(target: Double?, recorded: Double?) = if (target == null || recorded == null) null else target - recorded

fun dailyProgress(
    snapshotDays: List<TrackingDay>,
    meals: List<DiaryMeal>,
    goals: List<GoalRecord>,
    workouts: List<WorkoutSession>,
    localDate: String,
): DailyProgress {
    val days = snapshotDays.filter { it.localDate == localDate }
    val dayIDs = days.map { it.id }.toSet()
    val subtotals = days.map { d ->
        dayNutritionTotals(meals.filter { it.dayID == d.id }, d.completeness == DayCompleteness.complete)
    }
    return dailyProgress(subtotals, goalOn(localDate, goals), workouts.filter { it.dayID in dayIDs })
}

/** The one sum behind Today, the widget, the Coach and Progress: a date's tracking-day [subtotals] and [workouts] against its [goal]. */
fun dailyProgress(subtotals: List<NutritionTotals>, goal: GoalRecord?, workouts: List<WorkoutSession>): DailyProgress {
    val totals = if (subtotals.isEmpty()) null else NutritionTotals(
        sumOrNull(subtotals.map { it.kcal }), sumOrNull(subtotals.map { it.carbs }),
        sumOrNull(subtotals.map { it.protein }), sumOrNull(subtotals.map { it.fat }),
        subtotals.sumOf { it.unknownItemCount },
    )
    val left = NutritionValues(
        remaining(goal?.targets?.kcal, totals?.kcal), remaining(goal?.targets?.carbs, totals?.carbs),
        remaining(goal?.targets?.protein, totals?.protein), remaining(goal?.targets?.fat, totals?.fat),
    )
    val credit = ExerciseCredit.daily(workouts)
    val burn = if (workouts.isEmpty()) null else credit.creditedKcal
    val adjusted = if (goal?.exerciseCreditEnabled == true) left.kcal?.let { k -> burn?.let { k + it } } else null
    return DailyProgress(totals, goal, left, burn, adjusted, credit)
}

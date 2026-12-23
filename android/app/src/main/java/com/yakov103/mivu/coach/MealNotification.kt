package com.yakov103.mivu.coach

import android.app.PendingIntent
import android.content.Context
import com.yakov103.mivu.R
import com.yakov103.mivu.diary.CoachTurn
import com.yakov103.mivu.diary.DiaryDatabase
import com.yakov103.mivu.diary.DiaryMeal
import com.yakov103.mivu.diary.FoodItem
import com.yakov103.mivu.diary.NutritionValues
import com.yakov103.mivu.diary.SubmissionState
import com.yakov103.mivu.diary.nutritionTotals
import com.yakov103.mivu.diary.swift
import com.yakov103.mivu.quick.QuickAction
import com.yakov103.mivu.quick.quickIntent
import com.yakov103.mivu.ui.today.state
import java.util.UUID
import kotlin.math.roundToInt

/**
 * iOS `MealNotification`: a short notification once a logged meal is analyzed while Mivu is off screen. On iOS it follows the
 * meal a Log Food capture created; on Android every capture is a Coach message, so it follows the meals that message logged.
 */
object MealNotification {
    const val MEAL = "mealID"

    /** Title and body for a meal just logged; null when it has no foods. */
    fun text(context: Context, meal: DiaryMeal): Pair<String, String>? {
        val review = meal.state == SubmissionState.awaitingReview
        // An estimate awaiting review lives in the submission's proposal until it is accepted.
        val items = if (review) meal.submissions.lastOrNull()?.proposal?.items.orEmpty() else meal.items
        if (items.isEmpty()) return null
        val names = items.map { it.name }
        val name = when (names.size) {
            1 -> names[0]
            2 -> context.getString(R.string.meal_notification_two, names[0], names[1])
            else -> context.getString(R.string.meal_notification_more, names[0], names[1], names.size - 2)
        }
        val totals = nutritionTotals(items)
        fun grams(total: Double?, value: (NutritionValues) -> Double?): String =
            if (total == null) "—" else context.getString(if (partial(items, value)) R.string.coach_meal_grams_floor else R.string.coach_meal_grams,
                total.roundToInt().toString())
        val macros = context.getString(R.string.meal_notification_macros, grams(totals.protein) { it.protein },
            grams(totals.carbs) { it.carbs }, grams(totals.fat) { it.fat })
        val kcal = totals.kcal?.roundToInt()?.toString()
        // Foods without calories are left out of the sum, so the figure is a floor.
        val floor = partial(items) { it.kcal }
        val line = when {
            review && kcal == null -> context.getString(R.string.meal_notification_review)
            review -> context.getString(if (floor) R.string.meal_notification_review_floor else R.string.meal_notification_review_about, kcal)
            kcal == null -> context.getString(R.string.meal_notification_unknown)
            else -> context.getString(if (floor) R.string.meal_notification_floor else R.string.meal_notification_kcal, kcal)
        }
        return context.getString(if (review) R.string.meal_notification_ready else R.string.meal_notification_logged, name) to line + "\n" + macros
    }

    private fun partial(items: List<FoodItem>, value: (NutritionValues) -> Double?) = items.any { value(it.nutrition) == null }

    /** Posts each meal [turn] logged; a photo that ended in a question instead asks for a note, and opens Coach where it is. */
    fun post(context: Context, db: DiaryDatabase, turn: CoachTurn) {
        val logged = turn.receipts.filter { it.operationKey.startsWith("${turn.id.swift}/food/") }.mapNotNull { it.mealID }.distinct()
        for (meal in logged.mapNotNull { id -> db.read { it.mealWithoutPhotoBytes(id) } }) {
            val (title, body) = text(context, meal) ?: continue
            // Keyed by meal, so a later analysis of the same meal replaces this one instead of stacking.
            CoachReplyNotification.add(context, "meal-${meal.id}", title, body, open(context, meal.id))
        }
        if (turn.receipts.isEmpty() && turn.question != null && turn.photoIDs.isNotEmpty()) CoachReplyNotification.add(context, "meal-${turn.id}",
            context.getString(R.string.meal_notification_unrecognized), context.getString(R.string.meal_notification_unrecognized_detail),
            CoachReplyNotification.open(context, turn.id))
    }

    private fun open(context: Context, mealID: UUID): PendingIntent = PendingIntent.getActivity(context, mealID.hashCode(),
        quickIntent(context, QuickAction.Meal).putExtra(MEAL, mealID.toString()), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
}

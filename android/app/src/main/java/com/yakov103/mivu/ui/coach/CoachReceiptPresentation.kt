package com.yakov103.mivu.ui.coach

import java.text.NumberFormat
import com.yakov103.mivu.diary.shownUnit
import androidx.annotation.StringRes
import com.yakov103.mivu.R
import com.yakov103.mivu.locale
import android.content.res.Resources
import com.yakov103.mivu.coach.CoachCommittedReceipt
import com.yakov103.mivu.coach.CoachReplyLines
import com.yakov103.mivu.diary.CoachReceiptTarget
import com.yakov103.mivu.diary.DiaryMeal
import com.yakov103.mivu.diary.FoodCheck
import com.yakov103.mivu.diary.NutritionProvenance
import com.yakov103.mivu.diary.NutritionValues
import com.yakov103.mivu.diary.SubmissionState
import java.math.BigDecimal
import java.math.RoundingMode
import java.text.DecimalFormat
import java.text.DecimalFormatSymbols
import java.util.Locale

// Pure port of the iOS CoachReceiptPresentation struct (ios/Mivu/Coach/CoachReceiptView.swift:13-152): what the committed
// receipt recorded, and how the record it points at stands now.

data class CoachReceiptPresentation(val resources: Resources, val receipt: CoachCommittedReceipt, val target: CoachReceiptTarget) {
    /** [removed]: the meal is still there without this food, so its row says why it has no mark. */
    data class ItemRow(val name: String, val amount: String, val kcal: String, val checks: List<FoodCheck> = emptyList(),
        val groups: List<String>? = null, val nutrition: NutritionValues = NutritionValues(), val removed: Boolean = false)

    /** A whole record the Coach deleted; its card only offers Undo. */
    val isRemoval: Boolean get() = REMOVALS.keys.any { write(receipt).startsWith(it) }

    /** What a removal card names, since a deleted record has no foods to list. */
    val removedRecord: String? get() = REMOVALS.entries.firstOrNull { write(receipt).startsWith(it.key) }?.let { text(it.value) }

    private fun text(@StringRes id: Int, vararg args: Any) = resources.getString(id, *args)

    val committedStatus: String get() = text(when {
        isRemoval -> R.string.card_removed
        write(receipt).startsWith("delete_photo/") -> R.string.card_photo_removed
        else -> when (receipt.submissionState) {
            SubmissionState.saved -> R.string.card_saved_food
            SubmissionState.awaitingReview -> R.string.card_awaiting_review
            else -> R.string.card_recorded
        }
    })

    /** The committed calories as a bare number; null when unknown or there are no foods. */
    val committedKcal: String? get() = committedTotal { it.kcal }?.let(::kcal)

    val committedNutrition: String? get() = if (receipt.items.isEmpty()) null else
        committedKcal?.let { text(R.string.amount_kcal, it) } ?: text(R.string.picks_energy_unknown)

    val committedMacros: String? get() = if (receipt.items.isEmpty()) null else
        macros(resources, committedTotal { it.carbs }, committedTotal { it.protein }, committedTotal { it.fat })

    val nutritionCompleteness: String? get() = if (receipt.items.isEmpty()) null else
        text(R.string.card_some_unknown).takeIf { receipt.items.any { i -> i.nutrition.let { it == null || listOf(it.kcal, it.carbs, it.protein, it.fat).contains(null) } } }

    val estimateLabel: String? get() = when {
        receipt.items.isEmpty() -> null
        receipt.items.all { it.provenance == NutritionProvenance.confirmedLabel } -> text(R.string.from_package_label)
        receipt.items.any { it.uncertain == true || it.provenance == NutritionProvenance.estimate } -> text(R.string.estimated_nutrition)
        receipt.items.any { it.provenance == null } -> text(R.string.card_provenance_unknown)
        else -> null
    }

    private val currentStatus: String get() = text(when (target) {
        CoachReceiptTarget.Loading -> R.string.card_loading
        CoachReceiptTarget.Unavailable -> R.string.card_unavailable
        CoachReceiptTarget.Failed -> R.string.card_load_failed
        is CoachReceiptTarget.Meal -> when (target.meal.state) {
            SubmissionState.awaitingReview -> R.string.needs_review
            SubmissionState.needsRetry -> R.string.card_needs_retry
            else -> if (target.meal.revision > 0) R.string.card_saved_meal else R.string.card_captured
        }
        is CoachReceiptTarget.Workout -> R.string.card_current_workout
    })

    private val currentDate: String? get() = when (target) {
        is CoachReceiptTarget.Meal -> target.localDate
        is CoachReceiptTarget.Workout -> target.localDate
        else -> null
    }

    val targetNotice: String? get() = if (isRemoval) null else when (target) {
        CoachReceiptTarget.Loading, CoachReceiptTarget.Unavailable, CoachReceiptTarget.Failed -> currentStatus
        is CoachReceiptTarget.Meal -> {
            val state = target.meal.state
            when {
                state == SubmissionState.awaitingReview && receipt.submissionState == SubmissionState.awaitingReview -> null
                state == SubmissionState.needsRetry || target.meal.revision <= 0 -> currentStatus
                state == SubmissionState.awaitingReview -> currentStatus
                else -> null
            }
        }
        is CoachReceiptTarget.Workout -> null
    }

    val changeNotice: String? get() {
        val moved = receipt.targetLocalDate != null && currentDate != null && receipt.targetLocalDate != currentDate
        var edited = false
        var stateChanged = false
        if (target is CoachReceiptTarget.Meal) {
            val meal = target.meal
            stateChanged = receipt.submissionState?.let { it != meal.state } ?: false
            if (receipt.items.isNotEmpty()) {
                val current = current(meal)
                edited = receipt.itemID == null && receipt.items.size != current.size
                edited = edited || receipt.items.any { original ->
                    val item = current.firstOrNull { it.id == original.itemID } ?: return@any true
                    original.name != item.name || original.quantity != item.quantity || original.unit != item.unit ||
                        original.nutrition?.let { it != item.nutrition } == true || original.provenance?.let { it != item.provenance } == true ||
                        original.uncertain?.let { it != item.uncertain } == true ||
                        original.checks.orEmpty() != item.checks.orEmpty()
                }
            }
        }
        if (moved) return text(if (edited) R.string.card_edited_moved else R.string.moved_to, CoachReplyLines.shortDate(resources, currentDate!!))
        if (edited) return text(R.string.card_edited)
        return if (stateChanged) text(R.string.card_status_changed) else null
    }

    val itemRows: List<ItemRow> get() {
        // The meal's marks and groups as they are now: a corrected one must never linger on the card, nor an old one come back once the food is deleted.
        // A saved food stays as it is until its correction is accepted, except on that correction's own card; a proposed one brings its own. A meal never saved has lost no food.
        val live = when (target) {
            is CoachReceiptTarget.Meal -> current(target.meal).let {
                if (receipt.submissionState == SubmissionState.awaitingReview) target.meal.items + it else it + target.meal.items
            }.takeIf { target.meal.revision > 0 || it.isNotEmpty() }
            CoachReceiptTarget.Unavailable -> emptyList()
            else -> null
        }?.associateBy { it.id }
        return receipt.items.map {
            val now = live?.get(it.itemID)
            ItemRow(it.name, text(R.string.amount_unit, plain(it.quantity), resources.shownUnit(it.unit, it.quantity)), it.nutrition?.kcal?.let(::kcal) ?: "—",
                (if (live == null) it.checks else now?.checks).orEmpty().filter { c -> c.label != null },
                if (live == null) it.groups else now?.groups, (if (live == null) it.nutrition else now?.nutrition) ?: NutritionValues(),
                removed = target is CoachReceiptTarget.Meal && live != null && now == null)
        }
    }

    /** The meal's foods, or the proposed ones while it waits for review. */
    private fun current(meal: DiaryMeal) =
        if (meal.state == SubmissionState.awaitingReview) meal.submissions.lastOrNull()?.proposal?.items ?: meal.items else meal.items

    val weightLabel: String? get() {
        if (receipt.weightID == null || "/delete_weight/" in receipt.operationKey) return null
        val value = receipt.weightValue ?: return text(R.string.card_weight_saved)
        val unit = receipt.weightUnit ?: return text(R.string.card_weight_saved)
        return text(R.string.card_weight_saved_value, plain(value), resources.shownUnit(unit))
    }

    private fun kcal(value: Double) = whole(value, resources.locale)

    /** Swift `.number.grouping(.never)`: every significant digit, no grouping. */
    private fun plain(value: Double): String = NumberFormat.getNumberInstance(resources.locale)
        .apply { isGroupingUsed = false; maximumFractionDigits = 340 }.format(BigDecimal(value.toString()))

    private fun committedTotal(nutrient: (NutritionValues) -> Double?): Double? =
        receipt.items.mapNotNull { it.nutrition?.let(nutrient) }.takeIf { it.isNotEmpty() }?.sum()

    companion object {
        private val REMOVALS = mapOf("delete_meal/" to R.string.meal, "delete_weight/" to R.string.weight, "delete_workout/" to R.string.workout)

        /** The write after the turn ID, so an undo of a delete never reads as the delete itself. */
        private fun write(receipt: CoachCommittedReceipt) = receipt.operationKey.substringAfter('/', "")

        /** Decided by the receipt alone, so a card never vanishes while undo availability reloads. */
        fun showsCard(receipt: CoachCommittedReceipt): Boolean {
            val write = write(receipt)
            // Days that count again have no record to open; the card of days already shows them.
            if (write.startsWith("undo/") && "/skip_days" in write) return false
            return receipt.mealID != null || receipt.workoutID != null || write.startsWith("delete_weight/") || write.startsWith("undo/")
        }

        internal fun whole(value: Double, locale: Locale): String =
            DecimalFormat("#,##0", DecimalFormatSymbols(locale)).apply { roundingMode = RoundingMode.HALF_EVEN }.format(value)
        internal fun macros(resources: Resources, carbs: Double?, protein: Double?, fat: Double?): String {
            fun grams(value: Double?) = value?.let { resources.getString(R.string.amount_grams, CoachReplyLines.number(it, locale = resources.locale)) }
                ?: resources.getString(R.string.unknown)
            return resources.getString(R.string.card_macros, grams(carbs), grams(protein), grams(fat))
        }
    }
}

/** iOS `MealReadModel.state`: the latest submission's state, or saved when the meal has none. */
private val DiaryMeal.state get() = submissions.lastOrNull()?.state ?: SubmissionState.saved

package com.yakov103.mivu.ui.coach

import com.yakov103.mivu.diary.shownUnit
import com.yakov103.mivu.locale
import android.content.res.Resources
import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import com.yakov103.mivu.R
import com.yakov103.mivu.coach.CoachCommittedItem
import com.yakov103.mivu.diary.DiaryDatabase
import com.yakov103.mivu.diary.DiaryMeal
import com.yakov103.mivu.diary.MealTimePrecision
import com.yakov103.mivu.diary.NutritionValues
import com.yakov103.mivu.diary.RecentMeal
import com.yakov103.mivu.diary.goalOn
import com.yakov103.mivu.diary.nutritionTotals
import com.yakov103.mivu.diary.recentMeals
import java.text.NumberFormat
import java.time.LocalDate
import java.time.ZoneId
import java.util.UUID
import kotlin.math.roundToInt

// Port of ios/Mivu/Coach/QuickPrompts.swift. Pip's offer chip lives in the composer; the open Duo's kitchen row has no Android device.

/** Whole phrases per slot rather than a slot word inside a sentence, so translations keep their grammar. */
enum class MealSlot(@StringRes val logTitle: Int, @StringRes val fill: Int, @StringRes val fillFoods: Int, @StringRes val sameTitle: Int,
    @StringRes val usualTitle: Int, @StringRes val smallerPortion: Int, @StringRes val addDrink: Int) {
    breakfast(R.string.prompt_log_breakfast, R.string.prompt_breakfast_fill, R.string.prompt_breakfast_foods, R.string.prompt_same_breakfast,
        R.string.prompt_usual_breakfast, R.string.prompt_breakfast_smaller, R.string.prompt_breakfast_drink),
    lunch(R.string.prompt_log_lunch, R.string.prompt_lunch_fill, R.string.prompt_lunch_foods, R.string.prompt_same_lunch,
        R.string.prompt_usual_lunch, R.string.prompt_lunch_smaller, R.string.prompt_lunch_drink),
    dinner(R.string.prompt_log_dinner, R.string.prompt_dinner_fill, R.string.prompt_dinner_foods, R.string.prompt_same_dinner,
        R.string.prompt_usual_dinner, R.string.prompt_dinner_smaller, R.string.prompt_dinner_drink);

    companion object {
        fun at(hour: Int) = if (hour < 11) breakfast else if (hour < 16) lunch else dinner
    }
}

/** One chip in the Coach composer's quick-prompt row. */
data class QuickPrompt(val id: String, @StringRes val title: Int, @DrawableRes val icon: Int?, val action: Action, val kcal: Int? = null) {
    sealed interface Action {
        /** A read-only question, sent as is: the chip's own title. */
        data object Send : Action

        /** Text for the person to finish and send. */
        data class Fill(@StringRes val text: Int) : Action

        /** Text that waits in the box while the camera opens for a menu or a fridge. */
        data class Camera(@StringRes val text: Int) : Action

        /** Fills the box with a saved meal and quotes it, so Coach can copy it exactly. */
        data class Relog(val meal: DiaryMeal, val foods: String, @StringRes val text: Int) : Action
    }

    val sends get() = action == Action.Send
}

/** What Coach just saved in the newest exchange, when it went to today: enough to suggest a next step. */
sealed interface QuickPromptLatest {
    /** The meal as the receipt committed it; edited since, its follow-ups no longer apply. */
    data class Meal(val id: UUID, val items: List<CoachCommittedItem>) : QuickPromptLatest
    data object Weight : QuickPromptLatest
    data object Workout : QuickPromptLatest
}

/** Null when the newest exchange saved nothing, is not on screen, or logged to another day. */
fun CoachTimelineState.quickPromptLatest(dayID: UUID?): QuickPromptLatest? {
    val exchange = exchanges.lastOrNull()?.takeIf { it.turn.id == latestID } ?: return null
    val receipt = exchange.receipts.lastOrNull { (it.mealID != null || it.weightID != null || it.workoutID != null) && "/delete_" !in it.operationKey }
        ?.takeIf { it.dayID != null && it.dayID == dayID } ?: return null
    return receipt.mealID?.let { QuickPromptLatest.Meal(it, receipt.items) }
        ?: if (receipt.weightID != null) QuickPromptLatest.Weight else QuickPromptLatest.Workout
}

/** Coach's newest reply asks something its own buttons answer. */
val CoachTimelineState.hasOpenQuestion: Boolean
    get() = exchanges.lastOrNull()?.turn?.takeIf { it.id == latestID }?.question?.let { it.options != null || it.picksRecord } == true

/** What the chips read from the diary. */
data class QuickPromptDiary(
    /** The active tracking day; null before the morning starts one. */
    val dayID: UUID?,
    val yesterday: String,
    val zone: ZoneId,
    val todaysMeals: List<DiaryMeal>,
    /** Saved meals from yesterday back 14 days, newest first. */
    val recent: List<RecentMeal>,
    val targets: NutritionValues?,
    val weighedToday: Boolean,
)

/** One bounded read; before the morning starts a day, today's date still drives the chips. */
internal fun DiaryDatabase.quickPromptDiary(): QuickPromptDiary = read { tx ->
    val head = tx.head
    val zone = ZoneId.of(head.profile.timeZoneID)
    val day = head.activeDayID?.let(tx::day)
    val today = day?.localDate?.let(LocalDate::parse) ?: LocalDate.now(zone)
    val yesterday = today.minusDays(1).toString()
    QuickPromptDiary(day?.id, yesterday, zone, day?.let { tx.dayMeals(it.id) }.orEmpty().filter { it.revision > 0 },
        tx.recentMeals(today.minusDays(14).toString(), yesterday), goalOn(today.toString(), tx.goals())?.targets,
        day?.let { tx.dayWeight(it.id) } != null)
}

data class QuickPromptInput(
    val hour: Int,
    val diary: QuickPromptDiary,
    val latest: QuickPromptLatest? = null,
    val morningCardShowing: Boolean = false,
    val limit: Int = 4,
    val hidden: Set<String> = emptySet(),
    /** False when Coach cannot answer questions or advise: the on-device model only logs, corrects and says what is left. */
    val canSuggest: Boolean = true,
)

/** Rule-based chips for the moment. Pure, so every rule is pinned by tests rather than by the view. */
object QuickPrompts {
    /** All the on-device model can do: log food, and say how today stands. */
    private val ON_DEVICE = setOf("relog", "ask.calories", "log.slot", "log.snack", "add.drink")

    fun choose(resources: Resources, input: QuickPromptInput): List<QuickPrompt> {
        val chips = when (val latest = input.latest) {
            is QuickPromptLatest.Meal -> mealFollowUps(input, latest) ?: slotChips(resources, input)
            QuickPromptLatest.Weight -> listOf(QuickPrompt("ask.trend", R.string.prompt_weekly_trend, null, QuickPrompt.Action.Send)) + slotChips(resources, input)
            QuickPromptLatest.Workout -> listOfNotNull(calories(input)) + slotChips(resources, input)
            null -> slotChips(resources, input)
        }.filter { it.id !in input.hidden && (input.canSuggest || it.id in ON_DEVICE) }.distinctBy { it.id }.toMutableList()
        // A question is never scrolled out of view.
        if (chips.take(2).none { it.sends }) chips.indexOfFirst { it.sends }.takeIf { it >= 0 }?.let { chips.add(1, chips.removeAt(it)) }
        return chips.take(input.limit)
    }

    /** Null once the meal is gone or its foods changed since the reply. */
    private fun mealFollowUps(input: QuickPromptInput, latest: QuickPromptLatest.Meal): List<QuickPrompt>? {
        val meal = input.diary.todaysMeals.firstOrNull { it.id == latest.id } ?: return null
        if (meal.items.map { Triple(it.id, it.quantity, it.unit) } != latest.items.map { Triple(it.itemID, it.quantity, it.unit) }) return null
        val slot = slot(meal, input.diary.zone)
        return listOfNotNull(calories(input),
            QuickPrompt("fix.portion", R.string.prompt_smaller_portion, R.drawable.ic_do_not_disturb_on, QuickPrompt.Action.Fill(slot.smallerPortion)),
            QuickPrompt("add.drink", R.string.prompt_add_drink, R.drawable.ic_local_cafe, QuickPrompt.Action.Fill(slot.addDrink)))
    }

    private fun slotChips(resources: Resources, input: QuickPromptInput): List<QuickPrompt> {
        val slot = MealSlot.at(input.hour)
        val logged = input.diary.todaysMeals.any { slot(it, input.diary.zone) == slot }
        return listOfNotNull(
            if (logged) null else relog(resources, input, slot),
            question(input),
            if (logged) QuickPrompt("log.snack", R.string.prompt_log_snack, R.drawable.ic_restaurant, QuickPrompt.Action.Fill(R.string.prompt_snack_fill))
            else QuickPrompt("log.slot", slot.logTitle, R.drawable.ic_restaurant, QuickPrompt.Action.Fill(slot.fill)),
            if (input.diary.weighedToday || input.morningCardShowing) null
            else QuickPrompt("log.weight", R.string.prompt_log_weight, R.drawable.ic_monitor_weight, QuickPrompt.Action.Fill(R.string.prompt_weight_fill)),
            // Advice comes last, so the limit drops it before any logging chip.
            if (logged) null
            else QuickPrompt("ask.order", R.string.prompt_what_to_order, R.drawable.ic_photo_camera, QuickPrompt.Action.Camera(R.string.prompt_what_to_order_fill)),
            if (logged) QuickPrompt("ask.better", R.string.prompt_which_better, R.drawable.ic_lightbulb, QuickPrompt.Action.Fill(R.string.prompt_which_better_fill))
            else QuickPrompt("ask.eat", R.string.prompt_what_to_eat, R.drawable.ic_lightbulb, QuickPrompt.Action.Fill(R.string.prompt_what_to_eat_fill)),
        )
    }

    private fun question(input: QuickPromptInput): QuickPrompt? {
        if (input.hour < 11 && input.canSuggest) return QuickPrompt("ask.yesterday", R.string.prompt_yesterday, null, QuickPrompt.Action.Send)
        val target = input.diary.targets?.protein ?: 0.0
        val eaten = nutritionTotals(input.diary.todaysMeals.flatMap { it.items }).protein ?: 0.0
        return if (input.canSuggest && input.hour >= 16 && eaten < target * 0.7) QuickPrompt("ask.protein", R.string.prompt_protein, null, QuickPrompt.Action.Send)
            else calories(input)
    }

    /** "Calories left?" needs a calorie goal; without one, ask about balance once there is food today to judge. */
    private fun calories(input: QuickPromptInput): QuickPrompt? = when {
        input.diary.targets?.kcal != null -> QuickPrompt("ask.calories", R.string.prompt_calories_left, null, QuickPrompt.Action.Send)
        input.diary.todaysMeals.isEmpty() -> null
        else -> QuickPrompt("ask.balanced", R.string.prompt_balanced, null, QuickPrompt.Action.Send)
    }

    /** Yesterday's meal in this slot, else the most frequent one (at least twice) in the last 14 days. */
    private fun relog(resources: Resources, input: QuickPromptInput, slot: MealSlot): QuickPrompt? {
        // A date-only meal sits at the day's start, so its hour says nothing about the slot.
        val candidates = input.diary.recent.filter { it.meal.items.isNotEmpty() && it.meal.timePrecision != MealTimePrecision.dateOnly && slot(it.meal, input.diary.zone) == slot }
        val yesterday = candidates.firstOrNull { it.localDate == input.diary.yesterday }?.meal
        // Candidates are newest first: on a tie the first group is the most recent, and its first meal is its newest.
        val source = yesterday ?: candidates.map { it.meal }.groupBy(::foodsKey).values.maxByOrNull { it.size }?.takeIf { it.size >= 2 }?.first() ?: return null
        // The chip shows the meal's kcal, so every food must know its calories.
        if (source.items.any { it.nutrition.kcal == null }) return null
        val kcal = nutritionTotals(source.items).kcal ?: return null
        // Sent in the person's voice, so units and numbers read as the screen does.
        val amount = NumberFormat.getNumberInstance(resources.locale).apply { maximumFractionDigits = 2 }
        val foods = source.items.joinToString { "${it.name.trim()} ${amount.format(it.quantity)} ${resources.shownUnit(it.unit, it.quantity)}" }
        return QuickPrompt("relog", if (yesterday != null) slot.sameTitle else slot.usualTitle, null,
            QuickPrompt.Action.Relog(source, foods, slot.fillFoods), kcal.roundToInt())
    }

    private fun foodsKey(meal: DiaryMeal) = meal.items.map { it.name.trim().lowercase() }.sorted()

    private fun slot(meal: DiaryMeal, zone: ZoneId) = MealSlot.at(meal.eatenAt.atZone(zone).hour)
}

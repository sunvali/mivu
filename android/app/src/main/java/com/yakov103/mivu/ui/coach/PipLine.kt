package com.yakov103.mivu.ui.coach

import androidx.annotation.StringRes
import com.yakov103.mivu.R
import com.yakov103.mivu.coach.CoachReplyLines
import com.yakov103.mivu.diary.CoachTurnState
import com.yakov103.mivu.diary.DayCompleteness
import com.yakov103.mivu.diary.DiaryDatabase
import com.yakov103.mivu.diary.dayNutritionTotals
import com.yakov103.mivu.diary.goalOn
import java.text.NumberFormat
import java.time.LocalDate
import java.time.ZoneId
import java.util.Locale

/** What Pip says beside the Coach composer (iOS `PipLine`). Pure, so the copy is pinned by tests rather than by the view. */
sealed interface PipLine {
    data class Say(val text: String) : PipLine
    /** A greeting or tip from the string resources. */
    data class Mood(@StringRes val text: Int) : PipLine
    data class Working(val text: String) : PipLine
    data class Problem(val text: String, val detail: String?, val canRetry: Boolean) : PipLine
    data object Connect : PipLine

    companion object {
        val replyTip = Mood(R.string.pip_reply_tip)

        fun current(hour: Int, mealsLogged: Boolean, typing: Boolean, connected: Boolean, processing: Boolean, withPhotos: Boolean,
                    recovery: Boolean, error: String?, turnState: CoachTurnState?, onDevice: Boolean, nanoMissing: Boolean = false,
                    chips: Boolean = false, tip: Boolean = false,
                    /** What Pip noticed today: it takes the greeting's place until the first meal. */
                    notice: String? = null): PipLine? {
            if (recovery) return when (turnState) {
                CoachTurnState.waitingForConnection -> Connect
                CoachTurnState.waitingForNetwork -> Problem(if (onDevice) "I'll finish this when you're back in Mivu."
                    else "I’m offline. I’ll pick this up when you’re back.", error, false)
                CoachTurnState.needsClarification -> Problem("I need a bit more detail. My question is above.", error, false)
                CoachTurnState.needsRetry -> Problem("That one didn’t go through.", error, true)
                else -> Problem("Something went wrong.", error, false)
            }
            if (processing) return Working(if (withPhotos) "Looking at your photo…" else "Counting that up…")
            // An on-device choice never asks to connect ChatGPT: it waits for its Nano check, or points to Settings.
            if (!connected) return when {
                nanoMissing -> Problem("Gemini Nano isn’t ready on this phone.",
                    "Your meals are saved. To use ChatGPT instead, choose it in Settings → Coach AI.", false)
                onDevice -> Working("Waiting to start")
                else -> Connect
            }
            if (typing) return null
            // The swipe has no visible control, so Pip names it while he has nothing else to say.
            if (tip) return replyTip
            if (notice != null && !mealsLogged) return Say(notice)
            // Beside the quick prompts Pip keeps to a short mood line, so the bubble never repeats the chips.
            if (chips) return Mood(if (mealsLogged) R.string.pip_chips_logged else when (hour) {
                in 4..10 -> R.string.pip_chips_morning
                in 11..14 -> R.string.pip_chips_lunch
                in 15..17 -> R.string.pip_chips_snack
                in 18..21 -> R.string.pip_chips_dinner
                else -> R.string.pip_chips_other
            })
            if (mealsLogged) return Say("Anything else to log?")
            return Say(when (hour) {
                in 4..10 -> "Morning! What’s for breakfast?"
                in 11..14 -> "Ready for lunch?"
                in 15..17 -> "What have you had today?"
                in 18..21 -> "What’s for dinner?"
                else -> "Anything to log?"
            })
        }
    }
}

data class CoachDayChip(val text: String, val spoken: String)

/**
 * The logging day and its intake, e.g. "Today · 1,240 / 2,000 kcal". A saved food without calories makes the figure a lower
 * bound ("1,240+"), as on Today; unknown intake reads "—", never zero.
 */
fun coachDayChip(localDate: String, today: String, kcal: Double?, kcalPartial: Boolean, mealsLogged: Boolean, goal: Double?): CoachDayChip {
    val day = CoachReplyLines.dayLabel(localDate, today)
    val whole = NumberFormat.getIntegerInstance()
    val eaten = kcal?.let { whole.format(it) + if (kcalPartial) "+" else "" } ?: if (mealsLogged) "—" else "0"
    val spokenEaten = kcal?.let { (if (kcalPartial) "at least " else "") + whole.format(it) } ?: if (mealsLogged) "unknown" else "0"
    val target = goal?.let { whole.format(it) }
    return CoachDayChip("${day.replaceFirstChar { it.titlecase(Locale.getDefault()) }} · $eaten" + (target?.let { " / $it" } ?: "") + " kcal",
        "Logging to $day, $spokenEaten" + (target?.let { " of $it" } ?: "") + " kcal")
}

data class CoachDay(val chip: CoachDayChip, val mealsLogged: Boolean)

/** The active day's chip, in one bounded read; null without an active day. */
internal fun DiaryDatabase.coachDay(): CoachDay? = read { tx ->
    val head = tx.head
    val day = head.activeDayID?.let(tx::day) ?: return@read null
    val meals = tx.dayMeals(day.id)
    val today = LocalDate.now(ZoneId.of(head.profile.timeZoneID)).toString()
    // revision > 0 is a saved meal, as dayNutritionTotals counts.
    val partial = meals.filter { it.revision > 0 }.any { meal -> meal.items.any { it.nutrition.kcal == null } }
    CoachDay(coachDayChip(day.localDate, today, dayNutritionTotals(meals, day.completeness == DayCompleteness.complete).kcal, partial,
        meals.isNotEmpty(), goalOn(day.localDate, tx.goals())?.targets?.kcal), meals.isNotEmpty())
}

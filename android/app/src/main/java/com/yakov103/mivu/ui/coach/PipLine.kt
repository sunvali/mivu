package com.yakov103.mivu.ui.coach

import com.yakov103.mivu.locale
import android.content.res.Resources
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

        fun current(resources: Resources, hour: Int, mealsLogged: Boolean, typing: Boolean, connected: Boolean, processing: Boolean, withPhotos: Boolean,
                    recovery: Boolean, error: String?, turnState: CoachTurnState?, onDevice: Boolean, nanoMissing: Boolean = false,
                    chips: Boolean = false, tip: Boolean = false,
                    /** What Pip noticed today: it takes the greeting's place until the first meal. */
                    notice: String? = null): PipLine? {
            fun text(@StringRes id: Int) = resources.getString(id)
            if (recovery) return when (turnState) {
                CoachTurnState.waitingForConnection -> Connect
                CoachTurnState.waitingForNetwork -> Problem(text(if (onDevice) R.string.pip_line_on_device_resume
                    else R.string.pip_line_offline), error, false)
                CoachTurnState.needsClarification -> Problem(text(R.string.pip_line_detail), error, false)
                CoachTurnState.needsRetry -> Problem(text(R.string.pip_line_retry), error, true)
                else -> Problem(text(R.string.pip_line_wrong), error, false)
            }
            if (processing) return Working(text(if (withPhotos) R.string.pip_line_photo else R.string.pip_line_counting))
            // An on-device choice never asks to connect ChatGPT: it waits for its Nano check, or points to Settings.
            if (!connected) return when {
                nanoMissing -> Problem(text(R.string.pip_line_nano), text(R.string.pip_line_nano_detail), false)
                onDevice -> Working(text(R.string.waiting_to_start))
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
            if (mealsLogged) return Say(text(R.string.pip_line_anything_else))
            return Say(text(when (hour) {
                in 4..10 -> R.string.pip_line_morning
                in 11..14 -> R.string.pip_line_lunch
                in 15..17 -> R.string.pip_line_afternoon
                in 18..21 -> R.string.pip_line_dinner
                else -> R.string.pip_line_anything
            }))
        }
    }
}

data class CoachDayChip(val text: String, val spoken: String)

/**
 * The logging day and its intake, e.g. "Today · 1,240 / 2,000 kcal". A saved food without calories makes the figure a lower
 * bound ("1,240+"), as on Today; unknown intake reads "—", never zero.
 */
fun coachDayChip(resources: Resources, localDate: String, today: String, kcal: Double?, kcalPartial: Boolean, mealsLogged: Boolean,
    goal: Double?): CoachDayChip {
    val day = CoachReplyLines.dayLabel(resources, localDate, today)
    val title = CoachReplyLines.dayLabel(resources, localDate, today, title = true)
    val whole = NumberFormat.getIntegerInstance(resources.locale)
    val eaten = kcal?.let { whole.format(it).let { n -> if (kcalPartial) resources.getString(R.string.signed_figure, "$n+") else n } } ?: if (mealsLogged) "—" else "0"
    val spokenEaten = kcal?.let { whole.format(it).let { n -> if (kcalPartial) resources.getString(R.string.coach_chip_at_least, n) else n } }
        ?: if (mealsLogged) resources.getString(R.string.unknown) else "0"
    val target = goal?.let { whole.format(it) }
        ?: return CoachDayChip(resources.getString(R.string.coach_chip, title, eaten), resources.getString(R.string.coach_chip_spoken, day, spokenEaten))
    return CoachDayChip(resources.getString(R.string.coach_chip_goal, title, eaten, target),
        resources.getString(R.string.coach_chip_spoken_goal, day, spokenEaten, target))
}

data class CoachDay(val chip: CoachDayChip, val mealsLogged: Boolean)

/** The active day's chip, in one bounded read; null without an active day. */
internal fun DiaryDatabase.coachDay(resources: Resources): CoachDay? = read { tx ->
    val head = tx.head
    val day = head.activeDayID?.let(tx::day) ?: return@read null
    val meals = tx.dayMeals(day.id)
    val today = LocalDate.now(ZoneId.of(head.profile.timeZoneID)).toString()
    // revision > 0 is a saved meal, as dayNutritionTotals counts.
    val partial = meals.filter { it.revision > 0 }.any { meal -> meal.items.any { it.nutrition.kcal == null } }
    CoachDay(coachDayChip(resources, day.localDate, today, dayNutritionTotals(meals, day.completeness == DayCompleteness.complete).kcal, partial,
        meals.isNotEmpty(), goalOn(day.localDate, tx.goals())?.targets?.kcal), meals.isNotEmpty())
}

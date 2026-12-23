package com.yakov103.mivu.widget

import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import com.yakov103.mivu.R
import com.yakov103.mivu.diary.RecentMeal
import com.yakov103.mivu.progress.PipNotices
import java.time.Instant
import java.time.ZoneId
import kotlin.math.abs

// Port of ios/Shared/PipMood.swift and the usual meal times in ios/Mivu/WidgetSnapshotWriter.swift.

private const val MINUTE_MS = 60_000L
private const val QUARTER_MS = 15 * MINUTE_MS

/**
 * Pip's mood on the widgets: an approved sticker [pose] (design-system/mivu/stickers/widget.py) and one kind [line], never
 * about an amount. No mood blames, and over the target Pip is simply content.
 */
enum class PipMood(@DrawableRes val pose: Int, @StringRes val line: Int) {
    hello(R.drawable.pip_hello, R.string.pip_mood_hello),
    hungry(R.drawable.pip_hungry, R.string.pip_mood_hungry),
    yum(R.drawable.pip_yum, R.string.pip_mood_yum),
    proud(R.drawable.pip_proud, R.string.pip_mood_proud),
    goodNight(R.drawable.pip_good_night, R.string.pip_mood_good_night),
    content(R.drawable.pip_content, R.string.pip_mood_content);

    companion object {
        /** Lunch and dinner, until the diary shows the person's own meal times. */
        private val DEFAULT_MEALS = listOf(13 * 60, 19 * 60)

        /** The first rule that matches, on the phone's own clock. [snapshot] is already rolled over for [now]. */
        fun choose(snapshot: WidgetSnapshot?, now: Long, zone: ZoneId): PipMood {
            if (snapshot?.hasDiary != true) return hello
            val clock = Instant.ofEpochMilli(now).atZone(zone)
            val minute = clock.hour * 60 + clock.minute
            // On today's clock, so a meal logged yesterday evening reads as negative. More than two days away is damage, not a meal.
            // shortcut: elapsed minutes stand in for the wall clock, an hour off on a daylight-saving day; read the clock of `lastLoggedAt` if hungry misfires then.
            val loggedMinute = snapshot.lastLoggedAt?.let { (now.toDouble() - it) / MINUTE_MS }?.takeIf { abs(it) < 2880 }?.let { minute - it.toInt() }
            if (loggedMinute != null && loggedMinute in minute - 59..minute) return yum
            if (minute >= 22 * 60 || minute < 4 * 60) return goodNight
            val target = snapshot.target
            if (target != null && target > 0 && snapshot.eaten >= target * 0.9) return if (snapshot.eaten <= target * 1.1) proud else content
            val mealTime = (snapshot.usualMealMinutes ?: DEFAULT_MEALS).any { meal ->
                minute in meal - 30 until meal + 90 && (loggedMinute == null || loggedMinute < meal - 90)
            }
            if (mealTime) return hungry
            return if (loggedMinute == null && minute < 11 * 60) hello else content
        }

        /** The next moment in 24 hours at which Pip's mood or the day changes; null when nothing will. */
        fun nextChange(stored: WidgetSnapshot?, now: Long, zone: ZoneId): Long? {
            fun state(at: Long) = stored?.at(at).let { it to choose(it, at, zone) }
            val shown = state(now)
            val quarters = generateSequence((now / QUARTER_MS + 1) * QUARTER_MS) { it + QUARTER_MS }.takeWhile { it <= now + 96 * QUARTER_MS }
            // Yum ends an hour after the meal was logged, which is rarely on a quarter hour.
            val yumEnds = stored?.lastLoggedAt?.plus(60 * MINUTE_MS)?.takeIf { it > now }
            return (quarters + listOfNotNull(yumEnds)).filter { state(it) != shown }.minOrNull()
        }
    }
}

/**
 * Clock times the person usually eats at, for Pip's hungry mood: meals with a real time, grouped within 90 minutes; a group
 * seen on three or more days gives its median, to the quarter hour. Night meals are left to Pip's sleep.
 */
internal fun usualMealMinutes(meals: List<RecentMeal>, zone: ZoneId): List<Int> {
    val groups = mutableListOf<MutableList<Pair<Int, String>>>()
    meals.mapNotNull { meal -> PipNotices.minutes(meal, zone)?.let { it to meal.localDate } }
        .filter { (minute, _) -> minute in 4 * 60 until 22 * 60 }.sortedBy { it.first }
        .forEach { meal -> groups.lastOrNull()?.takeIf { meal.first - it.first().first <= 90 }?.add(meal) ?: groups.add(mutableListOf(meal)) }
    return groups.filter { group -> group.distinctBy { it.second }.size >= 3 }.map { (it[it.size / 2].first + 7) / 15 * 15 }
}

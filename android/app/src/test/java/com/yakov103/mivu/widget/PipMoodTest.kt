package com.yakov103.mivu.widget

import com.yakov103.mivu.diary.DiaryMeal
import com.yakov103.mivu.diary.MealTimePrecision
import com.yakov103.mivu.diary.RecentMeal
import com.yakov103.mivu.widget.PipMood.content
import com.yakov103.mivu.widget.PipMood.goodNight
import com.yakov103.mivu.widget.PipMood.hello
import com.yakov103.mivu.widget.PipMood.hungry
import com.yakov103.mivu.widget.PipMood.proud
import com.yakov103.mivu.widget.PipMood.yum
import java.time.Instant
import java.time.ZoneId
import java.util.UUID
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Port of ios/MivuTests/PipMoodTests.swift and UsualMealTimesTests. */
class PipMoodTest {
    private val utc = ZoneId.of("UTC")

    /** A clock time on 20 October 2026, UTC. */
    private fun at(hour: Int, minute: Int = 0) = Instant.parse("2026-10-20T%02d:%02d:00Z".format(hour, minute)).toEpochMilli()
    private val tomorrow = at(4) + 86_400_000

    /** A synthetic day with a 2,000 kcal target that rolls over at 04:00 tomorrow. */
    private fun day(eaten: Double = 0.0, loggedAt: Long? = null, usual: List<Int>? = null) =
        WidgetSnapshot("2026-10-20", eaten, 2000.0, true, rolloverAt = tomorrow, writtenAt = at(4), lastLoggedAt = loggedAt, usualMealMinutes = usual)

    private fun mood(snapshot: WidgetSnapshot?, hour: Int, minute: Int = 0) = PipMood.choose(snapshot, at(hour, minute), utc)

    @Test fun helloInTheMorningUntilSomethingIsLogged() {
        assertEquals(hello, mood(day(), 8))
        assertEquals(content, mood(day(), 11))
        assertEquals(content, mood(day(300.0, at(6)), 8))
    }

    @Test fun noDiaryWavesAtAnyHour() {
        assertEquals(hello, mood(null, 15))
        assertEquals(hello, mood(day().copy(hasDiary = false), 23))
    }

    @Test fun hungryAroundAUsualMealTime() {
        val day = day(usual = listOf(13 * 60))
        assertEquals(content, mood(day, 12, 29))
        assertEquals(hungry, mood(day, 12, 30))
        assertEquals(hungry, mood(day, 14, 29))
        assertEquals(content, mood(day, 14, 30))
        // The person's own times replace the defaults, and breakfast beats the morning hello.
        assertEquals(content, mood(day, 19))
        assertEquals(hungry, mood(day(usual = listOf(8 * 60)), 8))
    }

    @Test fun lunchAndDinnerAreTheDefaultMealTimes() {
        assertEquals(listOf(hungry, content, hungry), listOf(13, 16, 19).map { mood(day(), it) })
    }

    @Test fun loggingAroundTheMealStopsHungry() {
        assertEquals(content, mood(day(400.0, at(11, 45)), 13))
        assertEquals(hungry, mood(day(400.0, at(11)), 13))
    }

    @Test fun yumForAnHourAfterLoggingEvenAtNight() {
        val lunch = day(500.0, at(12))
        assertEquals(listOf(yum, yum, content), listOf(mood(lunch, 12), mood(lunch, 12, 59), mood(lunch, 13)))
        val late = day(500.0, at(22, 30))
        assertEquals(listOf(yum, goodNight), listOf(mood(late, 22, 45), mood(late, 23, 30)))
    }

    @Test fun aDamagedLoggedTimeIsIgnored() {
        assertEquals(hello, mood(day(loggedAt = Long.MAX_VALUE), 8))
        assertEquals(hungry, mood(day(loggedAt = Long.MIN_VALUE), 13))
    }

    @Test fun goodNightFromTenUntilFour() {
        assertNotEquals(goodNight, mood(day(), 21, 59))
        assertEquals(goodNight, mood(day(), 22))
        assertEquals(goodNight, mood(day(), 3, 59))
        assertEquals(hello, mood(day(), 4))
    }

    @Test fun proudNearTheTargetAndNeverHungryOnceThere() {
        fun eaten(kcal: Double, hour: Int) = mood(day(kcal, at(9)), hour)
        assertEquals(content, eaten(1799.0, 16))
        assertEquals(proud, eaten(1800.0, 16))
        assertEquals(proud, eaten(2200.0, 16))
        // Over the target Pip stays content: no sad pose, and no nudge to eat at dinner time.
        assertEquals(content, eaten(2201.0, 16))
        assertEquals(content, eaten(2600.0, 19))
        assertEquals(proud, eaten(1900.0, 19))
        // Without a target there is nothing to be near.
        assertEquals(content, mood(day(1900.0, at(9)).copy(target = null), 16))
    }

    @Test fun hoursAreReadInThePhonesZone() {
        // 20:00 UTC is 23:00 in Jerusalem.
        assertEquals(goodNight, PipMood.choose(day(), at(20), ZoneId.of("Asia/Jerusalem")))
    }

    /** Each redraw books the next one, so walking the changes is Pip's whole day. */
    private fun changes(stored: WidgetSnapshot?, from: Long, count: Int): List<Pair<Long, PipMood>> =
        generateSequence(from) { PipMood.nextChange(stored, it, utc) }.take(count)
            .map { it to PipMood.choose(stored?.at(it), it, utc) }.toList()

    @Test fun oneRedrawAtEachChangeOfADay() {
        val stored = day(300.0, at(8), listOf(13 * 60))
        assertEquals(listOf(at(10, 7) to content, at(12, 30) to hungry, at(14, 30) to content, at(22) to goodNight, tomorrow to hello),
            changes(stored, at(10, 7), 5))
        // The new day starts empty, so Pip greets it.
        assertEquals(stored.copy(eaten = 0.0, lastLoggedAt = null), stored.at(tomorrow))
        assertEquals(stored, stored.at(tomorrow - 1))
    }

    @Test fun yumEndsAnHourAfterLoggingNotAtTheNextQuarter() {
        assertEquals(listOf(at(15, 8) to yum, at(16, 7) to content), changes(day(500.0, at(15, 7)), at(15, 8), 2))
    }

    @Test fun nothingToBookWithoutADiary() {
        assertNull(PipMood.nextChange(null, at(10), utc))
        assertNull(PipMood.nextChange(day().copy(hasDiary = false), at(10), utc))
    }

    // MARK: usual meal times

    private fun meal(day: Int, hour: Int, minute: Int, timed: Boolean = true) = "2026-10-%02d".format(day).let { label ->
        val eaten = Instant.parse("${label}T%02d:%02d:00Z".format(hour, minute))
        RecentMeal(label, DiaryMeal(UUID.randomUUID(), UUID.randomUUID(), eaten, eaten, 1,
            timePrecision = if (timed) MealTimePrecision.exact else MealTimePrecision.dateOnly,
            items = emptyList(), photos = emptyList(), submissions = emptyList()))
    }
    private fun usual(vararg meals: RecentMeal) = usualMealMinutes(meals.toList(), utc)
    private val lunches = arrayOf(meal(13, 12, 40), meal(14, 13, 10), meal(15, 13, 20))

    @Test fun aMealTimeSeenOnThreeDaysIsUsualToTheQuarterHour() {
        assertEquals(listOf(13 * 60 + 15), usual(*lunches))
        // Two breakfasts are not a habit yet, and two lunches on one day count once.
        assertEquals(listOf(13 * 60 + 15), usual(*lunches, meal(13, 8, 0), meal(14, 8, 10)))
        assertTrue(usual(meal(13, 12, 40), meal(13, 13, 10), meal(15, 13, 20)).isEmpty())
    }

    @Test fun separateMealsGiveSeparateTimes() {
        assertEquals(listOf(8 * 60, 13 * 60 + 15), usual(meal(13, 8, 0), meal(14, 8, 5), meal(15, 7, 55), *lunches))
    }

    @Test fun nightMealsAndMealsWithoutARealTimeAreLeftOut() {
        assertTrue(usual(meal(13, 22, 30), meal(14, 22, 40), meal(15, 22, 50)).isEmpty())
        assertTrue(usual(meal(13, 13, 0, timed = false), meal(14, 13, 0, timed = false), meal(15, 13, 0)).isEmpty())
    }
}

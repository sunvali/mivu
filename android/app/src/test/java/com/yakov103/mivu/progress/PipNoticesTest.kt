package com.yakov103.mivu.progress

import com.yakov103.mivu.coach.CoachDailyProgress
import com.yakov103.mivu.diary.DayStatus
import com.yakov103.mivu.diary.DiaryMeal
import com.yakov103.mivu.diary.GoalRecord
import com.yakov103.mivu.diary.MealTimePrecision
import com.yakov103.mivu.diary.NutritionTotals
import com.yakov103.mivu.diary.NutritionValues
import com.yakov103.mivu.diary.RecentMeal
import com.yakov103.mivu.progress.PipNotice.BestWeek
import com.yakov103.mivu.progress.PipNotice.BetterWeek
import com.yakov103.mivu.progress.PipNotice.HalfLogged
import com.yakov103.mivu.progress.PipNotice.LateDinners
import com.yakov103.mivu.progress.PipNotice.LateFirstMeal
import com.yakov103.mivu.progress.PipNotice.ProteinShort
import com.yakov103.mivu.progress.PipNotice.WeekdayDrift
import com.yakov103.mivu.progress.PipNotice.WeekendDrift
import com.yakov103.mivu.progress.PipNotice.WelcomeBack
import java.time.DayOfWeek
import java.time.DayOfWeek.FRIDAY
import java.time.DayOfWeek.MONDAY
import java.time.DayOfWeek.SATURDAY
import java.time.DayOfWeek.SUNDAY
import java.time.DayOfWeek.THURSDAY
import java.time.DayOfWeek.WEDNESDAY
import java.time.LocalDate
import java.time.ZoneOffset
import java.util.UUID
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Port of ios/MivuTests/PipNoticesTests.swift: synthetic diaries around Thursday 2026-11-26. Offset 1 is yesterday. */
class PipNoticesTest {
    private val today = "2026-11-26"
    private val us = setOf(SATURDAY, SUNDAY)
    private val israel = setOf(FRIDAY, SATURDAY)
    private val none = emptyList<PipNotice>()
    private fun date(offset: Int): LocalDate = LocalDate.parse(today).minusDays(offset.toLong())

    private fun day(offset: Int, kcal: Double? = 2000.0, target: Double? = 2000.0, protein: Double? = null, proteinTarget: Double? = null,
        status: DayStatus? = DayStatus.Closed): CoachDailyProgress {
        val goal = GoalRecord(UUID.randomUUID(), "2026-01-01", "UTC", 1, NutritionValues(kcal = target, protein = proteinTarget), null, false)
        return CoachDailyProgress(date(offset).toString(), status, status?.let { NutritionTotals(kcal, null, protein, null, 0) }, goal,
            NutritionValues(), 0, null, null)
    }
    private fun missing(offset: Int) = day(offset, status = null)
    /** Thirty reports, oldest first; every day sits on target unless [change] says otherwise. */
    private fun reports(change: (Int) -> CoachDailyProgress? = { null }) = (30 downTo 1).map { change(it) ?: day(it) }
    /** Near on the first [near] days of each week (week 0 is offsets 1..7), a bit off (15% over) on the rest. */
    private fun weeks(near: List<Int>, offset: Int): CoachDailyProgress? {
        val week = (offset - 1) / 7
        return if (week >= near.size || (offset - 1) % 7 < near[week]) null else day(offset, kcal = 2300.0)
    }
    private fun meal(offset: Int, hour: Int, minute: Int = 0, nextDate: Boolean = false, precision: MealTimePrecision? = MealTimePrecision.exact,
        capturedAfter: Long = 0, zone: String? = null): RecentMeal {
        val eaten = date(offset - if (nextDate) 1 else 0).atTime(hour, minute).toInstant(ZoneOffset.UTC)
        return RecentMeal(date(offset).toString(), DiaryMeal(UUID.randomUUID(), UUID.randomUUID(), eaten.plusSeconds(capturedAfter), eaten, 1, null,
            precision, emptyList(), emptyList(), emptyList(), timeZoneID = zone))
    }
    private fun found(reports: List<CoachDailyProgress> = reports(), meals: List<RecentMeal> = emptyList(), loggedDays: Int = 30,
        weekend: Set<DayOfWeek> = us, today: String = this.today, halfLogged: Int = 0) =
        PipNotices.candidates(PipNoticeInput(today, reports, meals, loggedDays, ZoneOffset.UTC, weekend, halfLogged))

    @Test fun steadyDiaryHasNothingToSay() = assertEquals(none, found())

    @Test fun silentBelowFourteenLoggedDays() {
        val best = reports { weeks(listOf(6, 3, 4, 2), it) }
        assertEquals(BestWeek(6, 7), found(best, loggedDays = 14).first())
        assertEquals(none, found(best, loggedDays = 13))
    }

    @Test fun welcomeBackAfterThreeDaysAway() {
        assertEquals(listOf(WelcomeBack), found(reports { if (it <= 3) missing(it) else null }))
        assertTrue(WelcomeBack !in found(reports { if (it <= 2) missing(it) else null }))
        assertEquals(listOf(WelcomeBack), found(reports(::missing)))
    }

    @Test fun bestWeekNeedsFourNearAndBeatsEarlierWeeks() {
        assertTrue(BestWeek(6, 7) !in found(reports { weeks(listOf(6, 6, 4, 2), it) }))
        assertEquals(none, found(reports { weeks(listOf(3, 2, 1, 0), it) }))
        // Only nine closed days in the three earlier weeks: too thin to call a best.
        val thin = reports { if (it > 7 && (it - 8) % 7 >= 3) missing(it) else weeks(listOf(6, 2, 2, 2), it) }
        assertTrue(BestWeek(6, 7) !in found(thin))
    }

    @Test fun betterWeekNeedsTwoMore() {
        assertEquals(listOf(BetterWeek(5, 3)), found(reports { weeks(listOf(5, 3, 7, 7), it) }))
        assertEquals(none, found(reports { weeks(listOf(5, 4, 7, 7), it) }))
        // Last week too thin to compare against.
        assertEquals(none, found(reports { if (it in 11..14) missing(it) else weeks(listOf(5, 0, 7, 7), it) }))
    }

    @Test fun halfLoggedDaysComeBeforeTheDriftsFromThree() {
        val drift = reports { if (it in listOf(7, 14, 21)) day(it, kcal = 2600.0) else null }
        assertEquals(listOf(HalfLogged(3), WeekdayDrift(THURSDAY, true)), found(drift, halfLogged = 3))
        assertEquals(listOf(WeekdayDrift(THURSDAY, true)), found(drift, halfLogged = 2))
    }

    @Test fun weekdayDriftAtThreeOfFour() {
        fun on(offsets: List<Int>, kcal: Double) = found(reports { if (it in offsets) day(it, kcal = kcal) else null })
        assertEquals(listOf(WeekdayDrift(THURSDAY, true)), on(listOf(7, 14, 21), 2600.0))
        assertEquals(listOf(WeekdayDrift(THURSDAY, false)), on(listOf(7, 14, 21), 1400.0))
        assertEquals(none, on(listOf(7, 14), 2600.0))
        assertEquals(none, found(reports { when (it) { 7, 14 -> day(it, kcal = 2600.0); 21 -> day(it, kcal = 1400.0); else -> null } }))
        // A bit off (15%) is not drift, and neither is exactly 20%.
        assertEquals(none, on(listOf(7, 14, 21, 28), 2300.0))
        assertEquals(none, on(listOf(7, 14, 21), 2400.0))
        assertEquals(none, on(listOf(7, 14, 21), 1600.0))
        assertEquals(listOf(WeekdayDrift(THURSDAY, true)), on(listOf(7, 14, 21), 2401.0))
    }

    @Test fun weekendDriftFollowsTheRegionAndShowsAroundTheWeekend() {
        // Fridays and Saturdays run 30% over; tomorrow is Friday.
        val data = reports { if (date(it).dayOfWeek in israel) day(it, kcal = 2600.0) else null }
        assertEquals(listOf(WeekendDrift(true)), found(data, weekend = israel))
        assertEquals(none, found(data, weekend = us))
        // From Wednesday, neither today nor tomorrow is an Israeli weekend day.
        val wednesday = (31 downTo 2).map { if (date(it).dayOfWeek in israel) day(it, kcal = 2600.0) else day(it) }
        assertEquals(none, found(wednesday, weekend = israel, today = "2026-11-25"))
        // Mondays and Wednesdays off as well: 8 of 20 weekdays, so the weekend is not the story.
        assertEquals(none, found(reports { when (date(it).dayOfWeek) {
            in israel -> day(it, kcal = 2600.0); MONDAY, WEDNESDAY -> day(it, kcal = 1400.0); else -> null } }, weekend = israel))
    }

    @Test fun lateDinnersAtThree() {
        val late = listOf(meal(1, 21, 31), meal(2, 22, 10), meal(3, 0, 40, nextDate = true), meal(4, 12))
        assertEquals(listOf(LateDinners(3)), found(meals = late))
        // Pip says "after 9:30", so 9:30 itself does not count.
        assertEquals(none, found(meals = listOf(meal(1, 21, 30)) + late.drop(1)))
        // Neither a meal without a real time nor an earlier one hides the late one.
        assertEquals(listOf(LateDinners(3)), found(meals = late + (1..3).map { meal(it, 12, precision = MealTimePrecision.dateOnly) }))
        assertEquals(listOf(LateDinners(3)), found(meals = late + (1..3).map { meal(it, 12) }))
        // Meals on days that are not closed do not count.
        assertEquals(none, found(reports { if (it == 1) missing(it) else null }, late))
    }

    @Test fun lateFirstMealAtFour() {
        assertEquals(listOf(LateFirstMeal(4)), found(meals = (1..4).map { meal(it, 13, 1) }))
        assertEquals(none, found(meals = (1..3).map { meal(it, 13, 1) }))
        assertEquals(none, found(meals = (1..4).map { meal(it, 13, 1) } + meal(4, 8)))
        assertEquals(none, found(meals = (1..4).map { meal(it, 13) }))
        // A breakfast logged without a time may have come first, so the day says nothing about the first meal.
        val lunches = (1..4).map { meal(it, 13, 30) }
        assertEquals(none, found(meals = lunches + (1..4).map { meal(it, 12, precision = MealTimePrecision.dateOnly) }))
        assertEquals(listOf(LateFirstMeal(4)), found(meals = lunches + meal(5, 12, precision = MealTimePrecision.dateOnly)))
    }

    @Test fun onlyRealTimesInTheMealsOwnZoneCount() {
        assertEquals(none, found(meals = (1..3).map { meal(it, 22, precision = MealTimePrecision.dateOnly) }))
        assertEquals(none, found(meals = (1..3).map { meal(it, 22, precision = null, capturedAfter = 3 * 3600) }))
        // Older meals carry no precision; logged on the spot, their time is real.
        assertEquals(listOf(LateDinners(3)), found(meals = (1..3).map { meal(it, 22, precision = null, capturedAfter = 600) }))
        // 13:00 UTC is 22:00 in Tokyo, where these were eaten.
        assertEquals(listOf(LateDinners(3)), found(meals = (1..3).map { meal(it, 13, zone = "Asia/Tokyo") }))
    }

    @Test fun proteinShortAtSixtyPercent() {
        fun data(short: Int, known: Int) = reports { if (it <= known) day(it, protein = if (it <= short) 79.0 else 80.0, proteinTarget = 100.0) else null }
        assertEquals(listOf(ProteinShort(3, 5)), found(data(3, 5)))
        assertEquals(none, found(data(2, 5)))
        assertEquals(none, found(data(4, 4)))
        // Only the last 14 days are read.
        assertEquals(none, found(reports { if (it > 14) day(it, protein = 10.0, proteinTarget = 100.0) else null }))
    }

    @Test fun daysWithoutTargetOrCaloriesAreNeutral() {
        assertEquals(none, found(reports { day(it, kcal = 2600.0, target = null) }))
        assertEquals(none, found(reports { day(it, kcal = null) }))
        assertEquals(none, found(reports { day(it, kcal = 2600.0, target = 0.0, protein = 10.0, proteinTarget = 0.0) }))
    }

    @Test fun preferenceOrder() {
        val near = listOf(6, 3, 3, 3)
        val data = reports { offset ->
            val protein = if (offset <= 3) 50.0 else if (offset <= 5) 100.0 else null
            val week = (offset - 1) / 7
            val kcal = if (offset in listOf(7, 14, 21)) 2600.0 else if (week < 4 && (offset - 1) % 7 >= near[week]) 2300.0 else 2000.0
            day(offset, kcal = kcal, protein = protein, proteinTarget = 100.0)
        }
        assertEquals(listOf(BestWeek(6, 7), BetterWeek(6, 3), WeekdayDrift(THURSDAY, true), ProteinShort(3, 5)), found(data))
    }

    // Choosing and the log

    private fun shown(date: String, notice: PipNotice) = PipNoticeLog.Shown(date, notice)
    private val protein = ProteinShort(9, 12)

    @Test fun aKindRestsSevenDays() {
        assertEquals(LateDinners(3), PipNotices.choose(listOf(LateDinners(3), protein), emptyList(), today))
        val history = listOf(shown("2026-11-20", ProteinShort(6, 10)))
        assertNull(PipNotices.choose(listOf(protein), history, "2026-11-26"))
        assertEquals(protein, PipNotices.choose(listOf(protein), history, "2026-11-27"))
    }

    @Test fun twoNonWinsPerSevenDays() {
        val best = BestWeek(6, 7)
        val drift = WeekdayDrift(THURSDAY, true)
        val full = listOf(shown("2026-11-21", LateDinners(3)), shown("2026-11-23", protein))
        assertEquals(best, PipNotices.choose(listOf(drift, best), full, today))
        assertNull(PipNotices.choose(listOf(drift), full, today))
        // A week on, the older one no longer counts; wins never use up the allowance.
        assertEquals(drift, PipNotices.choose(listOf(drift, best), listOf(shown("2026-11-19", LateDinners(3)), full[1]), today))
        assertEquals(drift, PipNotices.choose(listOf(drift), listOf(shown("2026-11-21", best), shown("2026-11-23", WelcomeBack)), today))
    }

    @Test fun logRoundTripsAndDropsOldEntries() {
        val kept = listOf(shown("2026-10-27", LateDinners(3)), shown("2026-11-26", WeekdayDrift(THURSDAY, true)).copy(offerTapped = true))
        val log = PipNoticeLog("2026-11-26", listOf(shown("2026-10-26", WelcomeBack)) + kept)
        val saved = Json.encodeToString(PipNoticeLog.serializer(), log.trimmed())
        assertEquals(PipNoticeLog("2026-11-26", kept), Json.decodeFromString(PipNoticeLog.serializer(), saved))
    }
}

package com.yakov103.mivu.progress

import com.yakov103.mivu.TestResources
import com.yakov103.mivu.coach.CoachDailyProgress
import com.yakov103.mivu.diary.DayStatus
import com.yakov103.mivu.diary.DiaryMeal
import com.yakov103.mivu.diary.FoodItem
import com.yakov103.mivu.diary.GoalRecord
import com.yakov103.mivu.diary.MealTimePrecision
import com.yakov103.mivu.diary.NutritionProvenance
import com.yakov103.mivu.diary.NutritionTotals
import com.yakov103.mivu.diary.NutritionValues
import com.yakov103.mivu.diary.RecentMeal
import com.yakov103.mivu.progress.WeeklyLetter.Idea
import com.yakov103.mivu.progress.WeeklyLetter.Line
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneOffset
import java.util.UUID

/**
 * Port of ios/MivuTests/WeeklyLetterTests.swift: around Thursday 2026-12-10 the letter is about Monday 2026-11-30 to
 * Sunday 2026-12-06. Indexes count days from that Monday, so -7..-1 is the week before.
 */
class WeeklyLetterTest {
    private fun date(index: Int): LocalDate = LocalDate.parse("2026-11-30").plusDays(index.toLong())
    private val week = (0..6).map { date(it).toString() }

    private fun day(index: Int, kcal: Double? = 2000.0, target: Double? = 2000.0, protein: Double? = null, proteinTarget: Double? = null,
        status: DayStatus? = DayStatus.Closed): CoachDailyProgress {
        val goal = GoalRecord(UUID.randomUUID(), "2026-01-01", "UTC", 1, NutritionValues(kcal = target, protein = proteinTarget), null, false)
        return CoachDailyProgress(date(index).toString(), status, status?.let { NutritionTotals(kcal, null, protein, null, 0) }, goal,
            NutritionValues(), 0, null, null)
    }
    private fun reports(change: (Int) -> CoachDailyProgress? = { null }) = (-7..6).map { change(it) ?: day(it) }
    /** Newest first, as the diary returns them. */
    private fun meals(vararg meals: Pair<Int, List<String>>) = meals.sortedByDescending { it.first }.map { (index, names) ->
        val eaten = date(index).atTime(12, 0).toInstant(ZoneOffset.UTC)
        RecentMeal(date(index).toString(), DiaryMeal(UUID.randomUUID(), UUID.randomUUID(), eaten, eaten, 1, null, MealTimePrecision.exact,
            names.map { FoodItem(UUID.randomUUID(), it, 1.0, "serving", NutritionValues(), NutritionProvenance.estimate, "", false, emptyMap()) }, emptyList(), emptyList()))
    }
    private val yogurt = meals(0 to listOf("Synthetic yogurt"), 2 to listOf("Synthetic yogurt"))
    private fun letter(reports: List<CoachDailyProgress> = reports(), weight: Double? = null, meals: List<RecentMeal> = yogurt) =
        WeeklyLetter.compose(week, reports, weight, meals)

    @Test fun theWeekIsTheLastFullMondayToSunday() {
        assertEquals(week, WeeklyLetter.week("2026-12-10"))
        assertEquals("Monday morning is about the week that just ended", week, WeeklyLetter.week("2026-12-07"))
        assertEquals("and so is the Sunday after", week, WeeklyLetter.week("2026-12-13"))
        assertEquals("2026-12-07", WeeklyLetter.week("2026-12-14").first())
    }

    @Test fun noLetterUnderFourLoggedDays() {
        assertEquals(Line.LoggedNear(4, 4), letter(reports { if (it >= 4) day(it, status = null) else null })?.lines?.first())
        assertNull(letter(reports { if (it >= 3) day(it, status = null) else null }))
        // A tracked day with no known energy is not a logged day on Progress either.
        assertNull(letter(reports { if (it >= 3) day(it, kcal = null) else null }))
    }

    @Test fun noLetterWithOnlyOneFact() {
        assertNull(letter(meals = emptyList()))
        assertEquals(listOf(Line.LoggedNear(7, 7), Line.Favourite("Synthetic yogurt", 2), Line.Idea(Idea.KeepGoing)), letter()?.lines)
    }

    @Test fun nearDaysAreNamedWhenTheyAreMostOfTheWeek() {
        fun first(change: (Int) -> CoachDailyProgress?) = letter(reports { if (it >= 0) change(it) else null })?.lines?.first()
        // 15% over is "a bit off", not near.
        assertEquals(Line.LoggedNear(7, 4), first { if (it < 3) day(it, kcal = 2300.0) else null })
        assertEquals(Line.Logged(7), first { if (it < 4) day(it, kcal = 2300.0) else null })
        // Exactly half of six judged days is not most of them.
        assertEquals(Line.Logged(6), first { if (it == 6) day(it, status = null) else if (it < 3) day(it, kcal = 2300.0) else null })
        assertEquals("No target, nothing to be near", Line.Logged(7), first { day(it, target = null) })
    }

    @Test fun favouriteFoodCountsMealsNotItems() {
        fun favourite(vararg list: Pair<Int, List<String>>) = letter(weight = 0.0, meals = meals(*list))!!.lines.firstOrNull { it is Line.Favourite }
        val latte = listOf("Synthetic latte")
        val banana = listOf("Synthetic banana")
        assertNull("Once is not a favourite", favourite(0 to latte, 1 to banana))
        assertNull("Three in one meal is one meal", favourite(0 to latte + latte + latte, 1 to banana))
        assertEquals("The newest spelling names it", Line.Favourite("Synthetic latte", 2), favourite(0 to listOf("synthetic LATTE "), 3 to latte, 4 to banana))
        assertEquals("A tie goes to the newest", Line.Favourite("Synthetic banana", 2), favourite(0 to latte, 1 to latte, 2 to banana, 5 to banana))
        assertNull("Meals outside the week do not count", favourite(-1 to latte, 0 to latte))
    }

    @Test fun proteinIsComparedWithTheWeekBefore() {
        fun line(now: Double?, before: Double?, knownNow: Int = 7, knownBefore: Int = 7) = letter(reports {
            day(it, protein = if (it >= 0) now.takeIf { _ -> it < knownNow } else before.takeIf { _ -> it + 7 < knownBefore })
        })!!.lines.firstOrNull { it == Line.ProteinUp || it == Line.ProteinSteady }
        assertEquals(Line.ProteinUp, line(110.0, 100.0))
        assertEquals(Line.ProteinSteady, line(109.0, 100.0))
        assertEquals(Line.ProteinSteady, line(90.0, 100.0))
        assertNull("A lower week says nothing", line(89.0, 100.0))
        assertNull("Two days are too few", line(110.0, 100.0, knownNow = 2))
        assertNull(line(110.0, 100.0, knownBefore = 2))
        assertEquals(Line.ProteinUp, line(110.0, 100.0, 3, 3))
        assertNull("A first week has nothing to compare with", line(110.0, null))
    }

    @Test fun weightIsTheWeeksAverageAgainstTheWeekBefore() {
        fun line(change: Double?) = letter(weight = change)!!.lines.firstOrNull { it is Line.Weight || it == Line.WeightSteady }
        assertNull(line(null))
        assertEquals(Line.Weight(-0.4), line(-0.4))
        assertEquals(Line.Weight(0.1), line(0.1))
        assertEquals(Line.WeightSteady, line(0.09))
        assertEquals(Line.WeightSteady, line(-0.09))
    }

    @Test fun oneKindIdeaClosesTheLetter() {
        fun idea(change: (Int) -> CoachDailyProgress?) = (letter(reports { if (it >= 0) change(it) else null })!!.lines.last() as Line.Idea).idea
        fun protein(known: Int, short: Int) = idea { if (it < known) day(it, protein = if (it < short) 79.0 else 100.0, proteinTarget = 100.0) else null }
        fun off(days: Int, kcal: Double) = idea { if (it < days) day(it, kcal = kcal) else null }
        assertEquals(Idea.KeepGoing, idea { null })
        assertEquals("3 of 5 known days is 60%", Idea.Protein, protein(5, 3))
        assertEquals(Idea.KeepGoing, protein(5, 2))
        assertEquals("Two known days are too few", Idea.KeepGoing, protein(2, 2))
        assertEquals(Idea.Lighter, off(3, 2401.0))
        assertEquals(Idea.KeepGoing, off(3, 2400.0))
        assertEquals(Idea.KeepGoing, off(2, 2500.0))
        assertEquals(Idea.Fuller, off(3, 1500.0))
    }

    @Test fun theSharedPictureLeavesOutWeightProteinAndTips() {
        val full = letter(reports { day(it, protein = if (it >= 0) 120.0 else 100.0) }, weight = -0.3)!!
        assertEquals("2026-11-30" to "2026-12-06", full.start to full.end)
        assertEquals("Nov 30 – Dec 6", full.dates(TestResources.english))
        assertEquals(5, full.lines.size)
        assertEquals(listOf(Line.LoggedNear(7, 7), Line.Favourite("Synthetic yogurt", 2), Line.Idea(Idea.KeepGoing)), full.sharedLines)
        // A tip says what the week lacked, so the picture closes with Pip's goodbye instead.
        val tipped = full.copy(lines = listOf(Line.Logged(5), Line.ProteinSteady, Line.WeightSteady, Line.Idea(Idea.Protein)))
        assertEquals(listOf(Line.Logged(5), Line.Idea(Idea.KeepGoing)), tipped.sharedLines)
    }

    @Test fun longNamesAreCutWholeCharacters() {
        assertEquals("a".repeat(40), shortName("a".repeat(40)))
        assertEquals("a".repeat(40) + "…", shortName("a".repeat(60)))
        assertTrue(shortName("🥑".repeat(60)) == "🥑".repeat(40) + "…")
    }
}

package com.yakov103.mivu.diary

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import java.io.File
import java.time.Instant
import java.util.UUID
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class DiaryQueriesTest {
    private val context: Context = ApplicationProvider.getApplicationContext()
    private val profile = DiaryProfile(UUID.randomUUID(), "Synthetic", "en", "America/New_York", "")
    private val at = Instant.parse("2026-10-21T16:00:00Z")
    private lateinit var db: DiaryDatabase

    @Before fun open() {
        File(context.filesDir, "profiles").deleteRecursively()
        db = DiaryDatabase.create(context, profile)
    }

    @After fun close() {
        db.close()
        File(context.filesDir, "profiles").deleteRecursively()
    }

    private fun addDay(date: String) = TrackingDay(UUID.randomUUID(), date, profile.timeZoneID, at, DayCompleteness.unknown)
        .also { d -> db.transaction(db.head().revision) { it.putDay(d) } }

    private fun item(kcal: Double) = FoodItem(UUID.randomUUID(), "synthetic", 1.0, "serving",
        NutritionValues(kcal, 1.0, 1.0, 1.0), NutritionProvenance.user, "", false, emptyMap())

    private fun addMeal(day: TrackingDay, revision: Int, eatenAt: Instant = at, items: List<FoodItem> = emptyList(),
                        photos: List<MealPhoto> = emptyList(), state: SubmissionState? = null): DiaryMeal {
        val id = UUID.randomUUID()
        val submissions = state?.let { listOf(MealSubmission(UUID.randomUUID(), 0, "synthetic", photos.map { p -> p.id }, false, it)) }.orEmpty()
        val meal = DiaryMeal(id, day.id, at, eatenAt, revision, items = items, photos = photos, submissions = submissions)
        db.transaction(db.head().revision) { it.putMeal(meal) }
        return meal
    }

    @Test fun weekSummariesCountMealsAndPending() {
        val d1 = addDay("2026-10-21")
        addDay("2026-10-23")
        addMeal(d1, 1, items = listOf(item(300.0), item(200.0)), state = SubmissionState.saved)
        addMeal(d1, 0, state = SubmissionState.analyzing)
        val week = db.diaryWeek("2026-10-19", "2026-10-25")
        assertEquals((19..25).map { "2026-10-$it" }, week.map { it.localDate })
        val s = week.first { it.localDate == "2026-10-21" }
        assertEquals(d1, s.day)
        assertEquals(2, s.mealCount); assertEquals(1, s.savedMealCount); assertEquals(1, s.pendingMealCount)
        assertEquals(500.0, s.totals.kcal!!, 0.0)
        assertEquals(0, week.first { it.localDate == "2026-10-23" }.mealCount)
        assertNull(week.first { it.localDate == "2026-10-20" }.day)
        assertEquals("2026-10-21", db.earliestRecordDate())
    }

    @Test fun weekReadsNoPhotoBytes() {
        val d = addDay("2026-10-21")
        val photo = MealPhoto(UUID.randomUUID(), ByteArray(3_000_000), at, PhotoRole.unspecified)
        addMeal(d, 1, items = listOf(item(100.0)), photos = listOf(photo), state = SubmissionState.saved)
        assertEquals(1, db.diaryWeek("2026-10-21", "2026-10-21").single().savedMealCount)
        assertTrue(db.dayDetail(d.id).meals.single().photos.single().data.isEmpty())
    }

    @Test fun dayDetailSortsByEatenAt() {
        val d = addDay("2026-10-21")
        val late = addMeal(d, 1, at.plusSeconds(3600), listOf(item(1.0)))
        val early = addMeal(d, 1, at, listOf(item(1.0)))
        assertEquals(listOf(early.id, late.id), db.dayDetail(d.id).meals.map { it.id })
    }

    @Test fun setSkippedBumpsRevisionAndChangesStatus() {
        val d = addDay("2026-10-21")
        val before = db.head().revision
        db.setSkipped(d.id, true, before)
        assertEquals(before + 1, db.head().revision)
        val day = db.dayDetail(d.id).day
        assertEquals(DayCompleteness.untracked, day.completeness)
        assertEquals(DayStatus.Skipped, dayStatus(listOf(day), db.head().activeDayID, hasSavedFood = false))
        // Counted again: an empty day waits to be judged, a day with food is remembered as real.
        db.setSkipped(d.id, false, db.head().revision)
        assertEquals(DayCompleteness.unknown, db.dayDetail(d.id).day.completeness)
        addMeal(d, 1, items = listOf(item(200.0)))
        db.setSkipped(d.id, true, db.head().revision)
        db.setSkipped(d.id, false, db.head().revision)
        assertEquals(DayCompleteness.complete, db.dayDetail(d.id).day.completeness)
    }

    // iOS ManualNutritionTransactionTests/recentFoodsAreNewestSavedItemsOncePerName.
    @Test fun recentFoodsAreNewestSavedItemsOncePerName() {
        val day = addDay("2026-10-21")
        fun named(name: String, kcal: Double?) = item(0.0).copy(name = name, nutrition = NutritionValues(kcal = kcal))
        addMeal(day, 1, items = listOf(named("Rice", 100.0), named("Egg", 70.0)))
        addMeal(day, 1, items = listOf(named(" rice ", 200.0), named("Mystery", null)))
        addMeal(day, 0, state = SubmissionState.analyzing)
        assertEquals(listOf(" rice " to 200.0, "Egg" to 70.0), db.recentFoods().map { it.name to it.nutrition.kcal })
        addMeal(day, 1, items = (1..9).map { named("Food $it", 1.0) })
        assertEquals((1..8).map { "Food $it" }, db.recentFoods().map { it.name })
    }

    @Test fun recentMealsAreSavedMealsOfThoseDatesNewestFirst() {
        val before = addDay("2026-10-06")
        val first = addDay("2026-10-07")
        val last = addDay("2026-10-20")
        val today = addDay("2026-10-21")
        addMeal(before, 1, at, listOf(item(1.0)))
        val older = addMeal(first, 1, at.minusSeconds(86_400), listOf(item(1.0)))
        val newer = addMeal(last, 2, at, listOf(item(1.0)))
        addMeal(last, 0, state = SubmissionState.analyzing)
        addMeal(today, 1, at, listOf(item(1.0)))
        assertEquals(listOf("2026-10-20" to newer.id, "2026-10-07" to older.id),
            db.read { it.recentMeals("2026-10-07", "2026-10-20") }.map { it.localDate to it.meal.id })
    }
}

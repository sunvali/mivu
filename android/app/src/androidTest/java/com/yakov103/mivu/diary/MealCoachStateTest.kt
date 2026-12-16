package com.yakov103.mivu.diary

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import java.io.File
import java.time.Instant
import java.util.UUID
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test

/** Port of iOS `CoachCaptureOptionsTests/capturedMealCarriesItsUnfinishedCoachState`: synthetic diary only. */
class MealCoachStateTest {
    private val context: Context = ApplicationProvider.getApplicationContext()
    private val profile = DiaryProfile(UUID.randomUUID(), "Synthetic", "en", "UTC", "")
    private val at = Instant.parse("2026-10-24T12:00:00Z")
    private lateinit var db: DiaryDatabase
    private lateinit var day: TrackingDay

    @Before fun open() {
        File(context.filesDir, "profiles").deleteRecursively()
        db = DiaryDatabase.create(context, profile)
        day = db.startDay(Instant.parse("2026-10-24T06:00:00Z"), db.head().revision)
    }

    @After fun close() {
        db.close()
        File(context.filesDir, "profiles").deleteRecursively()
    }

    private fun coachState(meal: DiaryMeal) = db.read { tx -> tx.dayMealsWithCoachState(day.id).single { it.id == meal.id }.coachState }

    @Test fun capturedMealCarriesItsUnfinishedCoachState() {
        val turnID = UUID.randomUUID()
        val meal = db.captureProjection("Synthetic snapped soup", emptyList(), false, day.id, at, submissionID = turnID, expectedRevision = db.head().revision)
        assertNull(coachState(meal)) // no Coach turn is linked yet
        db.transaction(null) { tx ->
            tx.putCoachTurn(CoachTurn(turnID, at, "Synthetic snapped soup", emptyList(), CoachTurnState.captured, null, emptyList(), "UTC",
                day.id, emptyList(), pendingMealID = meal.id, pendingMealRevision = meal.revision))
        }
        assertEquals(CoachTurnState.captured, coachState(meal))
        db.transaction(null) { it.failCoachTurn(turnID, CoachTurnState.analyzing) }
        assertEquals(CoachTurnState.analyzing, coachState(meal))
        assertEquals(CoachTurnState.analyzing, db.dayDetail(day.id).meals.single().coachState) // the Diary day list reads it too
        db.transaction(null) { it.finishCoachTurn(turnID, "Done") }
        assertNull(coachState(meal))
    }
}

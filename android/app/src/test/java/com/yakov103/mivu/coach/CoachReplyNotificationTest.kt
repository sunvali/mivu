package com.yakov103.mivu.coach

import com.yakov103.mivu.TestResources
import com.yakov103.mivu.diary.CoachTurn
import com.yakov103.mivu.diary.CoachTurnState
import java.time.Instant
import java.util.UUID
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** Synthetic turns only; ports CoachReplyNotification.text(for:). */
class CoachReplyNotificationTest {
    private fun turn(state: CoachTurnState, reply: String? = null, meal: UUID? = null) = CoachTurn(UUID.randomUUID(), Instant.EPOCH,
        "Synthetic lunch", emptyList(), state, reply, emptyList(), "UTC", photoIDs = emptyList(), pendingMealID = meal)
    private val saved = "Coach" to "Your message is saved. Open Mivu for the Coach's reply."

    @Test fun capturedAndAnalyzingPostNothing() {
        assertNull(CoachReplyNotification.text(TestResources.english, turn(CoachTurnState.captured)))
        assertNull(CoachReplyNotification.text(TestResources.english, turn(CoachTurnState.analyzing)))
    }

    @Test fun mealTurnsLeaveItToTheMealNotification() {
        assertNull(CoachReplyNotification.text(TestResources.english, turn(CoachTurnState.completed, "Logged.", meal = UUID.randomUUID())))
        assertNull(CoachReplyNotification.text(TestResources.english, turn(CoachTurnState.needsRetry, meal = UUID.randomUUID())))
    }

    @Test fun completedReplyIsPlainAndCutAt180() {
        assertEquals("Coach" to "Logged your soup, about 460 kcal.",
            CoachReplyNotification.text(TestResources.english, turn(CoachTurnState.completed, "  Logged your **soup**, about *460* kcal.\n")))
        val long = "a".repeat(200)
        assertEquals("Coach" to "a".repeat(179) + "…", CoachReplyNotification.text(TestResources.english, turn(CoachTurnState.completed, long)))
        val exact = "b".repeat(180)
        assertEquals("Coach" to exact, CoachReplyNotification.text(TestResources.english, turn(CoachTurnState.completed, exact)))
    }

    @Test fun cutCountsFlagsAndFamiliesAsOneCharacter() {
        val flag = "🇮🇱" // a regional-indicator pair
        val family = "👨‍👩‍👧" // man ZWJ woman ZWJ girl
        // 181 characters: the cut keeps the flag whole and never splits the family.
        assertEquals("Coach" to "a".repeat(178) + flag + "…",
            CoachReplyNotification.text(TestResources.english, turn(CoachTurnState.completed, "a".repeat(178) + flag + family + "b")))
        // 180 characters (far more UTF-16 units) stay whole.
        val exact = "a".repeat(178) + family + flag
        assertEquals("Coach" to exact, CoachReplyNotification.text(TestResources.english, turn(CoachTurnState.completed, exact)))
        assertEquals("Coach" to family.repeat(179) + "…", CoachReplyNotification.text(TestResources.english, turn(CoachTurnState.completed, family.repeat(181))))
    }

    @Test fun emptyReplyPostsNothing() {
        assertNull(CoachReplyNotification.text(TestResources.english, turn(CoachTurnState.completed, " \n ")))
        assertNull(CoachReplyNotification.text(TestResources.english, turn(CoachTurnState.completed, null)))
    }

    @Test fun clarificationAsksForAnswer() {
        assertEquals("Coach" to "The Coach needs a quick answer.", CoachReplyNotification.text(TestResources.english, turn(CoachTurnState.needsClarification)))
    }

    @Test fun waitingStatesSaySaved() {
        for (state in listOf(CoachTurnState.needsRetry, CoachTurnState.waitingForNetwork, CoachTurnState.waitingForConnection)) {
            assertEquals(saved, CoachReplyNotification.text(TestResources.english, turn(state)))
        }
    }
}

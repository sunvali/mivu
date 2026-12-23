package com.yakov103.mivu.ui.coach

import android.content.Context
import androidx.activity.ComponentActivity
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isToggleable
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.lifecycle.SavedStateHandle
import androidx.test.core.app.ApplicationProvider
import com.yakov103.mivu.coach.CoachActivity
import com.yakov103.mivu.diary.CoachTurn
import com.yakov103.mivu.diary.CoachTurnState
import com.yakov103.mivu.diary.DayCompleteness
import com.yakov103.mivu.diary.DayReview
import com.yakov103.mivu.diary.DiaryMeal
import com.yakov103.mivu.diary.DiaryRepository
import com.yakov103.mivu.diary.FoodItem
import com.yakov103.mivu.diary.NutritionProvenance
import com.yakov103.mivu.diary.NutritionValues
import com.yakov103.mivu.diary.startDay
import com.yakov103.mivu.ui.theme.MivuTheme
import com.yakov103.mivu.ui.today.TodayFixture
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.temporal.ChronoUnit
import java.util.Locale
import java.util.UUID
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test

/** Synthetic diaries only: the card of missed days, from its ticks to the days in the diary and back. */
class CoachDayReviewCardTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()
    private val context: Context = ApplicationProvider.getApplicationContext()
    private lateinit var repository: DiaryRepository
    private lateinit var profileID: UUID
    private val now = Instant.now().truncatedTo(ChronoUnit.SECONDS)
    private fun db() = repository.database(profileID)

    @Before fun open() {
        TodayFixture.wipe(context)
        profileID = TodayFixture.diary(context)
        repository = DiaryRepository(context)
    }

    @After fun close() {
        db().close()
        TodayFixture.wipe(context)
    }

    /** [logged] half-logged days, then three days with nothing, ending the day before the open one. */
    private fun show(logged: Int): List<String> {
        db().startDay(now, db().head().revision)
        val snapshot = db().snapshot()
        val open = snapshot.days.first { it.id == snapshot.activeDayID }
        val dates = (logged + 3 downTo 1L).map { LocalDate.parse(open.localDate).minusDays(it.toLong()).toString() }
        val fed = dates.take(logged).map { open.copy(id = UUID.randomUUID(), localDate = it, startAt = open.startAt.minus(ChronoUnit.DAYS.between(LocalDate.parse(it), LocalDate.parse(open.localDate)), ChronoUnit.DAYS)) }
        val item = FoodItem(UUID.randomUUID(), "Synthetic", 1.0, "serving", NutritionValues(kcal = 310.0),
            NutritionProvenance.user, "Entered manually", false, emptyMap())
        val meals = fed.map { DiaryMeal(UUID.randomUUID(), it.id, it.startAt, it.startAt, 1, items = listOf(item.copy(id = UUID.randomUUID())),
            photos = emptyList(), submissions = emptyList()) }
        val review = DayReview(dates.first(), dates.last(), dates.mapIndexed { i, date -> if (i < logged) DayReview.Day(date, 1, 310.0) else DayReview.Day(date, 0) })
        val turn = CoachTurn(UUID.randomUUID(), now, "Show me the days I missed", emptyList(), CoachTurnState.completed, "Untick any that were real.",
            emptyList(), ZoneId.systemDefault().id, open.id, emptyList(), dayReview = review)
        db().replaceAll(snapshot.copy(revision = snapshot.revision + 1, days = fed + snapshot.days, meals = snapshot.meals + meals, coachTurns = listOf(turn)))
        model = CoachViewModel(repository, profileID, drain = {}, connected = MutableStateFlow(false),
            activity = MutableStateFlow<Pair<UUID, CoachActivity>?>(null), saved = SavedStateHandle())
        compose.setContent { MivuTheme { CoachScreen(model, onOpenMeal = {}, onSeeToday = {}) } }
        waitFor("coachDayReview")
        return dates
    }
    /** A changed card ignores taps for a moment. */
    private fun settle() = compose.mainClock.advanceTimeBy(600)
    private lateinit var model: CoachViewModel
    private fun waitFor(tag: String) = compose.waitUntil(10_000) { compose.onAllNodes(hasTestTag(tag), useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty() }
    private fun completeness() = db().snapshot().days.associate { it.localDate to it.completeness }

    @Test fun uncheckedDaysStayAndOneUndoRestoresTheRest() {
        val dates = show(logged = 2)
        val before = completeness()
        compose.onNodeWithTag("coachDayReviewSkip").performScrollTo().assertTextEquals("Skip 5 days")
        compose.onAllNodesWithTag("coachDayReviewRow").assertCountEquals(3)
        compose.onAllNodesWithTag("coachDayReviewRow")[0].performScrollTo().assertIsOn().performClick().assertIsOff()
        compose.onNodeWithTag("coachDayReviewSkip").performScrollTo().assertTextEquals("Skip 4 days").performClick()
        waitFor("coachDayReviewDone")
        compose.onNodeWithTag("coachDayReviewDone", useUnmergedTree = true).assertTextEquals("Skipped 4 days")
        assertEquals(DayCompleteness.complete, completeness()[dates[0]])
        dates.drop(1).forEach { assertEquals(it, DayCompleteness.untracked, completeness()[it]) }

        settle()
        compose.onNodeWithTag("coachDayReviewUndo").performScrollTo().performClick()
        waitFor("coachDayReviewSkip")
        compose.onNodeWithText("Undone. These days count again.").performScrollTo().assertIsDisplayed()
        assertEquals(before, completeness())
        // The unticked day is still unticked.
        compose.onNodeWithTag("coachDayReviewSkip").assertTextEquals("Skip 4 days")
    }

    /** The list's button lands where Undo was, so the second tap of a double tap would skip the days again. */
    @Test fun aDoubleTapOnUndoDoesNotSkipAgain() {
        show(logged = 2)
        val before = completeness()
        compose.onNodeWithTag("coachDayReviewSkip").performScrollTo().performClick()
        waitFor("coachDayReviewDone")
        settle()
        compose.onNodeWithTag("coachDayReviewUndo").performScrollTo().performClick()
        waitFor("coachDayReviewSkip")
        compose.onNodeWithTag("coachDayReviewSkip").performClick()
        compose.waitForIdle()
        assertTrue(model.undoing.value.isEmpty())
        assertEquals(before, completeness())
        settle()
        compose.onNodeWithTag("coachDayReviewSkip").performClick()
        waitFor("coachDayReviewDone")
    }

    /** A card that has not refreshed yet can send the same tap twice. */
    @Test fun repeatingAFinishedSkipOrUndoIsNotAnError() {
        show(logged = 2)
        val id = db().snapshot().coachTurns.orEmpty().single().id
        fun twice(change: (UUID) -> Unit) = repeat(2) {
            compose.runOnUiThread { change(id) }
            compose.waitUntil(10_000) { model.undoing.value.isEmpty() }
            assertNull(model.message.value)
        }
        twice(model::skipReviewedDays)
        assertNotNull(db().coachTurn(id)!!.dayReview!!.outcome)
        twice(model::undoDaySkip)
        assertNull(db().coachTurn(id)!!.dayReview!!.outcome)
    }

    @Test fun aLongListOpensAndEveryDayCanBeCounted() {
        val dates = show(logged = 8)
        compose.onAllNodesWithTag("coachDayReviewRow").assertCountEquals(6) // five days and the row of empty ones
        compose.onNodeWithTag("coachDayReviewShowAll").performScrollTo().assertTextEquals("Show all 8 days").performClick()
        compose.onAllNodesWithTag("coachDayReviewRow").assertCountEquals(9)
        repeat(9) { compose.onAllNodes(isToggleable())[it].performScrollTo().performClick() }
        compose.onNodeWithTag("coachDayReviewSkip").performScrollTo().assertTextEquals("Count all these days").performClick()
        waitFor("coachDayReviewDone")
        compose.onNode(hasText("These days stay counted"), useUnmergedTree = true).assertIsDisplayed()
        dates.take(8).forEach { assertEquals(it, DayCompleteness.complete, completeness()[it]) }
    }

    @Test fun datesReadAsRanges() {
        // CLDR puts thin spaces around the dash.
        fun shown(vararg dates: String) = shownDates(dates.toList(), Locale.US).replace(Regex("\\s"), " ")
        assertEquals("Dec 1 – 4, Dec 7", shown("2026-12-01", "2026-12-02", "2026-12-03", "2026-12-04", "2026-12-07"))
        assertEquals("Dec 1 – 9", shown("2026-12-01", "2026-12-03", "2026-12-05", "2026-12-07", "2026-12-09"))
    }
}

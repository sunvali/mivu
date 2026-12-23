package com.yakov103.mivu.ui.today

import android.app.Instrumentation
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.BitmapFactory
import androidx.activity.ComponentActivity
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertHasClickAction
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.lifecycle.SavedStateHandle
import androidx.test.core.app.ApplicationProvider
import androidx.test.platform.app.InstrumentationRegistry
import com.yakov103.mivu.coach.CoachActivity
import com.yakov103.mivu.diary.DiaryRepository
import com.yakov103.mivu.diary.TrackingDay
import com.yakov103.mivu.progress.PipNoticeStore
import com.yakov103.mivu.progress.PipObservationFixture
import com.yakov103.mivu.progress.WeeklyLetter
import com.yakov103.mivu.progress.WeeklyLetterMark
import com.yakov103.mivu.progress.WeeklyLetterStore
import com.yakov103.mivu.ui.coach.CoachScreen
import com.yakov103.mivu.ui.coach.CoachViewModel
import com.yakov103.mivu.ui.progress.ProgressScreen
import com.yakov103.mivu.ui.progress.ProgressViewModel
import com.yakov103.mivu.ui.settings.reportsDirectory
import com.yakov103.mivu.ui.theme.MivuTheme
import java.io.File
import java.time.Instant
import java.util.UUID
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test

/** Pip's notice and weekly letter on Today, Coach and Progress, over 21 synthetic days short on protein. */
class PipObservationsScreenTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()
    private val context: Context = ApplicationProvider.getApplicationContext()
    private val preferences = DiaryRepository.preferences(context)
    private lateinit var repository: DiaryRepository
    private lateinit var profileID: UUID
    private lateinit var day: TrackingDay
    private val notice = "Protein came in short on 14 of your last 14 logged days."
    private val offer = "Easy ways to add protein"
    private val message = "My protein has been short of my target lately. Give me easy ways to add some."
    private val letters get() = WeeklyLetterStore(preferences)
    private val week get() = WeeklyLetter.week(day.localDate).last()

    @Before fun open() {
        TodayFixture.wipe(context)
        profileID = TodayFixture.diary(context)
        repository = DiaryRepository(context)
        day = PipObservationFixture.history(repository.database(profileID), Instant.now())
    }

    @After fun close() {
        repository.database(profileID).close()
        TodayFixture.wipe(context)
    }

    private fun show(fontScale: Float = 1f, content: @Composable () -> Unit) = compose.setContent {
        CompositionLocalProvider(LocalDensity provides Density(LocalDensity.current.density, fontScale)) { MivuTheme { Surface { content() } } }
    }
    private fun waitFor(tag: String) = compose.waitUntil(10_000) { compose.onAllNodesWithTag(tag, useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty() }
    private fun waitGone(tag: String) = compose.waitUntil(10_000) { compose.onAllNodesWithTag(tag, useUnmergedTree = true).fetchSemanticsNodes().isEmpty() }
    private fun letterOpened() = letters.save(WeeklyLetterMark(week, opened = true), profileID)
    private fun today() = TodayViewModel(repository, profileID, sampleMode = false)

    @Test fun theMorningCardCarriesTheLetterThenTheNotice() {
        show { TodayScreen(today(), null, {}, {}, {}, {}, onPipOffer = { _, _ -> true }) }
        waitFor("pipLetter")
        compose.onAllNodesWithTag("morningPipNotice", useUnmergedTree = true).assertCountEquals(0) // one thing from Pip at a time
        compose.waitUntil(10_000) { letters.mark(profileID, week).morningDay == day.localDate }
        compose.onNodeWithTag("pipLetter", useUnmergedTree = true).performClick()
        waitFor("pipLetterText")
        compose.onNodeWithTag("pipLetterText").assertTextContains("Your average weight is down 0.5 kg from the week before.")
        compose.waitUntil(10_000) { letters.mark(profileID, week).opened }
        waitFor("morningPipNotice")
        compose.onNodeWithText(notice).assertExists()
    }

    @Test fun theLetterCardIsKeptForOneMorning() {
        letters.save(WeeklyLetterMark(week, morningDay = "2026-01-01"), profileID)
        show { TodayScreen(today(), null, {}, {}, {}, {}) }
        waitFor("morningPipNotice") // the letter waits on Progress
        compose.onAllNodesWithTag("pipLetter", useUnmergedTree = true).assertCountEquals(0)
        compose.onAllNodesWithTag("morningPipOffer").assertCountEquals(0) // nothing can answer it
    }

    @Test fun anOfferIsUsedOnlyOnceItIsSentAndRetriesUnderOneID() {
        letterOpened()
        val sent = mutableListOf<Pair<String, UUID>>()
        show(fontScale = 2f) { TodayScreen(today(), null, {}, {}, {}, {}, onPipOffer = { text, id -> sent += text to id; sent.size > 1 }) }
        waitFor("morningPipOffer")
        compose.onNodeWithTag("morningPipOffer").performScrollTo().assertHeightIsAtLeast(48.dp).performClick()
        compose.waitUntil(10_000) { sent.size == 1 }
        compose.onNodeWithTag("morningPipOffer").performClick()
        waitGone("morningPipNotice")
        assertEquals(listOf(message, message), sent.map { it.first })
        assertEquals(sent[0].second, sent[1].second)
        assertTrue(PipNoticeStore(preferences).log(profileID).shown.single().offerTapped)
    }

    @Test fun theFirstMealTakesTheNoticeAway() {
        letterOpened()
        show { TodayScreen(today(), null, {}, {}, {}, {}) }
        waitFor("morningPipNotice")
        repository.database(profileID).let { db -> db.transaction(db.head().revision) { PipObservationFixture.meal(it, day, Instant.now()) } }
        waitGone("morningPipNotice")
        assertEquals("Coach still knows it", 1, PipNoticeStore(preferences).log(profileID).shown.size)
    }

    @Test fun coachSaysItAndSendsTheOffer() {
        letterOpened()
        val folder = File(context.cacheDir, "coach-test")
        val coach = CoachViewModel(repository, profileID, drain = {}, connected = MutableStateFlow(true),
            activity = MutableStateFlow<Pair<UUID, CoachActivity>?>(null), saved = SavedStateHandle(), prepare = { error("no photos") })
        show { CoachScreen(coach, {}, {}, {}, hasCamera = true, checkIn = today()) }
        try {
            waitFor("coachPipOffer")
            compose.onNodeWithText(notice).assertIsDisplayed()
            compose.onNodeWithTag("coachPipOffer").assertTextContains(offer).assertHeightIsAtLeast(48.dp).performClick()
            waitGone("coachPipOffer")
            assertEquals(message, repository.database(profileID).snapshot().coachTurns.single().text)
            compose.onAllNodesWithText(notice).assertCountEquals(0)
        } finally { folder.deleteRecursively() }
    }

    @Test fun progressLeadsWithTheLetterUntilItIsOpened() {
        val restoration = StateRestorationTester(compose)
        val model = ProgressViewModel(repository, profileID)
        restoration.setContent { MivuTheme { Surface { ProgressScreen(model, {}, {}, {}) } } }
        waitFor("pipLetter")
        // TalkBack reads the card as one button.
        compose.onNodeWithText("Pip wrote you a letter").assertHasClickAction().assertTextContains("–", substring = true).performClick()
        waitFor("pipLetterText")
        restoration.emulateSavedInstanceStateRestore() // a rotation keeps the letter open
        waitFor("pipLetterText")
        waitGone("pipLetter")
        androidx.test.espresso.Espresso.pressBack()
        compose.onNodeWithTag("progressList").performScrollToNode(hasTestTag("progressPipLetter"))
        compose.onNodeWithTag("progressPipLetter").assertIsDisplayed()
        // The switch covers the letter too, at once.
        preferences.edit().putBoolean(PipNoticeStore.ENABLED, false).apply()
        waitGone("progressPipLetter")
    }

    /** The picture is one size on every phone and leaves out weight, protein and tips; the words are pinned by WeeklyLetterTest. */
    @Test fun sharingSendsThePicture() {
        val file = File(reportsDirectory(context), "Pip-letter.png").apply { delete() }
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val monitor = Instrumentation.ActivityMonitor(IntentFilter(Intent.ACTION_CHOOSER), null, true)
        instrumentation.addMonitor(monitor)
        try {
            val model = ProgressViewModel(repository, profileID)
            show(fontScale = 2f) { ProgressScreen(model, {}, {}, {}) }
            waitFor("pipLetter")
            compose.onNodeWithTag("pipLetter", useUnmergedTree = true).performClick()
            waitFor("sharePipLetter")
            compose.onNodeWithTag("sharePipLetter").performScrollTo().performClick()
            compose.waitUntil(10_000) { monitor.hits > 0 }
            val size = BitmapFactory.Options().apply { inJustDecodeBounds = true }.also { BitmapFactory.decodeFile(file.path, it) }
            assertEquals(408 * 3, size.outWidth)
            assertTrue("height ${size.outHeight}", size.outHeight in 1000..2000)
        } finally { instrumentation.removeMonitor(monitor) }
    }

    @Test fun theSettingsSwitchTurnsItOff() {
        show { androidx.compose.foundation.layout.Column { com.yakov103.mivu.ui.settings.DaySettings() } }
        compose.onNodeWithTag("pipNoticesToggle").assertHeightIsAtLeast(48.dp).performClick()
        compose.waitUntil(5_000) { !PipNoticeStore.enabled(preferences) }
        compose.onNodeWithTag("pipNoticesToggle").performClick()
        compose.waitUntil(5_000) { PipNoticeStore.enabled(preferences) }
        compose.onAllNodes(hasText("Pip’s observations")).assertCountEquals(1)
    }
}

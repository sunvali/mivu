package com.yakov103.mivu.ui

import android.content.Context
import android.content.res.Configuration
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.union
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.test.DeviceConfigurationOverride
import androidx.compose.ui.test.FontScale
import androidx.compose.ui.test.ForcedSize
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.hasScrollToNodeAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isSelectable
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.then
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import com.yakov103.mivu.diary.Bootstrap
import com.yakov103.mivu.diary.CoachCaptureContext
import com.yakov103.mivu.diary.CoachSubmissionPayload
import com.yakov103.mivu.diary.DiaryRepository
import com.yakov103.mivu.diary.captureCoachSubmission
import com.yakov103.mivu.diary.startDay
import com.yakov103.mivu.ui.theme.MivuTheme
import com.yakov103.mivu.ui.today.TodayFixture
import java.time.Instant
import java.util.UUID
import org.junit.After
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test

/** The whole app on a small phone held sideways, 720 x 360 dp, without a ChatGPT connection. */
class SidewaysTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()
    private val context: Context = ApplicationProvider.getApplicationContext()
    private val repository = DiaryRepository(context)

    @Before fun open() {
        TodayFixture.wipe(context)
        val db = repository.database(TodayFixture.diary(context))
        db.startDay(Instant.now(), db.head().revision)
        repeat(4) { n ->
            val head = db.head()
            db.captureCoachSubmission(CoachSubmissionPayload(UUID.randomUUID(), "Synthetic message $n", emptyList(), CoachCaptureContext(
                Instant.now().plusSeconds(n.toLong()), head.profile.timeZoneID, head.activeDayID, head.previousDayConfirmedAt, head.activeConversationSegmentID)), head.revision)
        }
    }

    @After fun close() {
        (repository.bootstrapState.value as? Bootstrap.Ready)?.let { repository.database(it.profileID).close() }
        TodayFixture.wipe(context)
    }

    private fun launch(fontScale: Float, tab: String) {
        compose.setContent {
            val sideways = Configuration(LocalConfiguration.current).apply { screenWidthDp = 720; screenHeightDp = 360 }
            DeviceConfigurationOverride(DeviceConfigurationOverride.ForcedSize(DpSize(720.dp, 360.dp)) then DeviceConfigurationOverride.FontScale(fontScale)) {
                CompositionLocalProvider(LocalConfiguration provides Configuration(sideways).apply { this.fontScale = fontScale }) {
                    // This window's bars are measured upright; a phone on its side has 24 dp ones.
                    Box(Modifier.padding(vertical = 24.dp).consumeWindowInsets(WindowInsets.systemBars.union(WindowInsets.displayCutout))) { MivuTheme { MivuApp(repository) } }
                }
            }
        }
        val item = hasText(tab) and isSelectable()
        compose.waitUntil(15_000) { compose.onAllNodes(item).fetchSemanticsNodes().isNotEmpty() }
        compose.onNode(item).performClick().assertIsSelected()
        listOf("Today", "Diary", "Progress", "Coach").forEach { compose.onNode(hasText(it) and isSelectable()).assertIsDisplayed() }
    }

    private fun bounds(tag: String): Rect = compose.onNodeWithTag(tag).fetchSemanticsNode().boundsInRoot
    private val screen get() = compose.onRoot().fetchSemanticsNode().boundsInRoot

    private fun coach(fontScale: Float) {
        launch(fontScale, "Coach")
        compose.waitUntil(15_000) { compose.onAllNodes(hasText("Synthetic message 3", substring = true)).fetchSemanticsNodes().isNotEmpty() }
        compose.waitForIdle()
        assertFalse("the composer covers the chat", bounds("coachTimeline").overlaps(bounds("coachTray")))
        assertTrue("the chat has room", bounds("coachTimeline").height > screen.height * 0.5f)
        compose.onNodeWithTag("coachInput").assertIsDisplayed()
        // Whole and in view without scrolling Pip's bubble.
        val connect = compose.onNodeWithTag("connectChatGPT").fetchSemanticsNode()
        assertTrue("Connect is cut: ${connect.boundsInRoot} of ${connect.size}", connect.boundsInRoot.height >= connect.size.height - 1)
        compose.onNodeWithTag("connectChatGPT").performClick()
        compose.onNodeWithText("Agree", substring = true).assertExists()
    }

    @Test fun coachShowsTheChatAndConnect() = coach(1f)
    @Test fun coachShowsTheChatAndConnectAtTheLargestText() = coach(2f)

    private fun today(fontScale: Float) {
        launch(fontScale, "Today")
        compose.waitUntil(15_000) { compose.onAllNodes(hasTestTag("todaySummary")).fetchSemanticsNodes().isNotEmpty() }
        compose.waitForIdle()
        val day = compose.onNode(hasScrollToNodeAction()).fetchSemanticsNode().boundsInRoot
        assertTrue("the day has room: $day of $screen", day.height > screen.height * 0.5f)
        for (tag in listOf("snapIt", "logMeal", "addManually")) {
            compose.onNodeWithTag(tag).performScrollTo().assertIsDisplayed()
            assertFalse("$tag covers the day", bounds(tag).overlaps(day))
        }
    }

    @Test fun todayKeepsRoomForTheDay() = today(1f)
    @Test fun todayKeepsRoomForTheDayAtTheLargestText() = today(2f)
}

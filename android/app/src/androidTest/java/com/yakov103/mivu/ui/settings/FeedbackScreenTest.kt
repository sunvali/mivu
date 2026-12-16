package com.yakov103.mivu.ui.settings

import android.content.ClipboardManager
import android.content.Intent
import androidx.activity.ComponentActivity
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.unit.dp
import com.yakov103.mivu.ui.theme.MivuTheme
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test

/** Port of iOS FeedbackUITests. Synthetic text only; nothing here posts to the real inbox. */
class FeedbackScreenTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()
    private val sent = mutableListOf<FeedbackReport>()
    private val mail = mutableListOf<Intent>()
    private var accept = true
    private var mailApp = true
    private var backs = 0

    @Before @After fun clearDraft() = FeedbackDraft.clear()

    private fun screen(kind: FeedbackKind = FeedbackKind.Bug, context: FeedbackContext? = null) = compose.setContent {
        MivuTheme {
            FeedbackScreen(kind, context, onBack = { backs++ }, send = { sent += it; accept },
                openMail = { mail += it; mailApp })
        }
    }

    private fun type(text: String) = compose.onNodeWithTag("feedbackMessage").performTextInput(text)

    @Test fun showsTheFormAndWhatIsSentAndEnablesSendOnceTyped() {
        screen()
        for (tag in listOf("feedbackKindBug", "feedbackKindIdea", "feedbackKindQuestion", "feedbackEmail")) compose.onNodeWithTag(tag).assertIsDisplayed().assertHeightIsAtLeast(48.dp)
        compose.onNodeWithTag("feedbackIncluded").assertTextContains("Mivu ", substring = true).assertTextContains("Android", substring = true)
        compose.onNodeWithText("Your diary is never included.").assertIsDisplayed()
        compose.onNodeWithTag("feedbackSend").assertIsDisplayed().assertIsNotEnabled().assertHeightIsAtLeast(48.dp)
        type("Synthetic test message")
        compose.onNodeWithTag("feedbackSend").assertIsEnabled()
    }

    @Test fun invalidEmailBlocksSendAndSaysWhy() {
        screen()
        type("Synthetic test message")
        compose.onNodeWithTag("feedbackEmail").performTextInput("nope")
        compose.onNodeWithTag("feedbackSend").assertIsNotEnabled()
        compose.onNodeWithText("Enter a valid email address, or leave it empty.").assertIsDisplayed()
    }

    @Test fun sendPostsTheTypedReportShowsThanksAndLeaves() {
        screen(FeedbackKind.Idea, FeedbackContext.CoachOther)
        compose.onNodeWithTag("feedbackKindQuestion").performClick()
        type("Synthetic test message")
        compose.onNodeWithTag("feedbackEmail").performTextInput("a@b.co")
        compose.onNodeWithTag("feedbackSend").performClick()
        compose.waitUntil(5_000) { compose.onNodeWithTag("feedbackSent").isDisplayedSafely() }
        val r = sent.single()
        assertEquals(FeedbackKind.Question, r.kind); assertEquals("Synthetic test message", r.message); assertEquals("a@b.co", r.email)
        assertEquals(FeedbackContext.CoachOther, r.context)
        compose.waitUntil(5_000) { backs == 1 }
    }

    @Test fun failedSendKeepsTheTextAndOffersTheEmailDraft() {
        accept = false
        screen()
        type("Synthetic test message")
        compose.onNodeWithTag("feedbackSend").performClick()
        compose.waitUntil(5_000) { compose.onNodeWithTag("feedbackError").isDisplayedSafely() }
        compose.onNodeWithTag("feedbackMessage").assertTextContains("Synthetic test message")
        compose.onNodeWithText("Try again").assertIsEnabled()
        compose.onNodeWithTag("feedbackEmailFallback").assertHeightIsAtLeast(48.dp).performClick()
        val draft = mail.single()
        assertEquals(arrayOf("support@mivuapp.com").toList(), draft.getStringArrayExtra(Intent.EXTRA_EMAIL)!!.toList())
        assertTrue(draft.getStringExtra(Intent.EXTRA_TEXT)!!.contains("Synthetic test message"))
        assertEquals(0, backs) // a draft is not a sent report
    }

    @Test fun withoutAnEmailAppTheAddressCanBeCopied() {
        accept = false; mailApp = false
        screen()
        type("Synthetic test message")
        compose.onNodeWithTag("feedbackSend").performClick()
        compose.onNodeWithTag("feedbackEmailFallback").performClick()
        compose.onNodeWithTag("feedbackAddress").assertTextContains("support@mivuapp.com", substring = true)
        compose.onNodeWithTag("feedbackShare").assertHeightIsAtLeast(48.dp)
        compose.onNodeWithTag("feedbackCopyAddress").assertHeightIsAtLeast(48.dp).performClick()
        compose.waitForIdle()
        val clip = compose.activity.getSystemService(ClipboardManager::class.java)
        assertEquals("support@mivuapp.com", clip.primaryClip?.getItemAt(0)?.text?.toString())
        compose.onNodeWithTag("feedbackMessage").assertTextContains("Synthetic test message")
    }

    @Test fun coachContextIsListedBeforeSending() {
        screen(FeedbackKind.Bug, FeedbackContext.CoachNetwork)
        compose.onNodeWithTag("feedbackIncluded").assertTextContains("coach_network", substring = true)
    }

    private fun androidx.compose.ui.test.SemanticsNodeInteraction.isDisplayedSafely() = try { assertIsDisplayed(); true } catch (_: AssertionError) { false }
}

package com.yakov103.mivu.ui.settings

import android.app.Activity
import android.app.Instrumentation
import android.content.Intent
import androidx.activity.ComponentActivity
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.unit.dp
import androidx.test.espresso.intent.Intents
import androidx.test.espresso.intent.Intents.intending
import androidx.test.espresso.intent.matcher.IntentMatchers.hasAction
import androidx.test.platform.app.InstrumentationRegistry
import com.yakov103.mivu.connection.ConnectionState
import com.yakov103.mivu.ui.theme.MivuTheme
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Rule
import org.junit.Test

/** Settings › Support rows. Intents are stubbed, so no sheet, mail app or store opens. */
class SupportRowsTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()
    private var feedback = 0

    @Before fun intents() = Intents.init()
    @After fun release() = Intents.release()

    private fun screen() = compose.setContent {
        MivuTheme { SettingsScreen(ConnectionState(), onOpenConnection = {}, onBack = {}, onOpenFeedback = { feedback++ }) }
    }

    @Test fun supportListsFeedbackPrivacyAndShareAsFullSizeRows() {
        screen()
        for (row in listOf("sendFeedback", "rateMivu", "shareMivu")) compose.onNodeWithTag(row).performScrollTo().assertIsDisplayed().assertHeightIsAtLeast(48.dp)
        compose.onNodeWithText("Send feedback").performClick()
        assertEquals(1, feedback)
    }

    @Test fun rateMivuOpensThePlayStoreListing() {
        intending(hasAction(Intent.ACTION_VIEW)).respondWith(Instrumentation.ActivityResult(Activity.RESULT_OK, null))
        screen()
        compose.onNodeWithTag("rateMivu").performScrollTo().performClick()
        val view = Intents.getIntents().single { it.action == Intent.ACTION_VIEW }
        assertEquals("market://details?id=com.yakov103.mivu", view.dataString)
    }

    @Test fun rateMivuFallsBackToTheWebPageWithoutAStoreApp() {
        val tried = mutableListOf<String?>()
        rateMivu { tried += it.dataString; tried.size > 1 }
        assertEquals(listOf("market://details?id=com.yakov103.mivu", "https://play.google.com/store/apps/details?id=com.yakov103.mivu"), tried)
    }

    @Test fun shareMivuOpensTheShareSheetWithTheInvite() {
        intending(hasAction(Intent.ACTION_CHOOSER)).respondWith(Instrumentation.ActivityResult(Activity.RESULT_OK, null))
        screen()
        compose.onNodeWithTag("shareMivu").performScrollTo().performClick()
        val chooser = Intents.getIntents().single { it.action == Intent.ACTION_CHOOSER }
        @Suppress("DEPRECATION") val send = chooser.getParcelableExtra<Intent>(Intent.EXTRA_INTENT)!!
        assertEquals(Intent.ACTION_SEND, send.action); assertEquals("text/plain", send.type)
        assertEquals(MivuInvite.text(InstrumentationRegistry.getInstrumentation().targetContext.resources), send.getStringExtra(Intent.EXTRA_TEXT))
    }
}

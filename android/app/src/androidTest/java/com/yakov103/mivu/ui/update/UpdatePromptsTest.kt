package com.yakov103.mivu.ui.update

import android.content.Context
import androidx.activity.ComponentActivity
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.core.app.ApplicationProvider
import com.yakov103.mivu.R
import com.yakov103.mivu.diary.DiaryRepository
import com.yakov103.mivu.ui.MivuApp
import com.yakov103.mivu.ui.theme.MivuTheme
import com.yakov103.mivu.ui.today.TodayFixture
import com.yakov103.mivu.update.AppUpdate
import com.yakov103.mivu.update.WhatsNew
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.Test

/** The update prompts in the app, with scripted answers from Google Play and the website. */
class UpdatePromptsTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()
    private val context: Context = ApplicationProvider.getApplicationContext()
    private var config = "{}"

    @Before fun seed() { TodayFixture.wipe(context); TodayFixture.seed(context, photo = false) }
    @After fun wipe() = TodayFixture.wipe(context)

    private fun launch(notes: Boolean = false): AppUpdate {
        val repository = DiaryRepository(context)
        val update = AppUpdate(repository.preferences, "1.0", { AppUpdate.StoreVersion(20, 7) }, { config })
        if (notes) WhatsNew(repository.preferences, "0.9").recordLaunch()
        val whatsNew = WhatsNew(repository.preferences, "1.0", mapOf("1.0" to listOf(R.string.backup_folder))).apply { recordLaunch() }
        runBlocking { update.check() }
        compose.setContent { MivuTheme { MivuApp(repository, update = update, whatsNew = whatsNew) } }
        return update
    }

    private fun waitFor(tag: String, shown: Boolean = true) =
        compose.waitUntil(15_000) { compose.onAllNodes(hasTestTag(tag)).fetchSemanticsNodes().isNotEmpty() == shown }

    @Test fun whatsNewComesBeforeTheUpdateCardAndSettingsKeepsTheRow() {
        launch(notes = true)
        waitFor("whatsNewCard")
        compose.onNodeWithTag("updateCard").assertDoesNotExist()
        compose.onNodeWithText("Got it").performScrollTo().performClick()
        waitFor("updateCard")
        compose.onNodeWithTag("updateCardDismiss").performScrollTo().performClick()
        waitFor("updateCard", shown = false)
        compose.onNodeWithTag("profileSettings").performClick()
        waitFor("updateAvailable")
        compose.onNodeWithTag("updateAvailable").performScrollTo().assertIsDisplayed()
    }

    @Test fun aVersionBelowTheMinimumOffersOnlyTheUpdateAndAnExport() {
        config = """{"androidMinimum":"1.1"}"""
        val update = launch()
        waitFor("updateRequired")
        compose.onNodeWithText("Update in Google Play").assertIsDisplayed()
        compose.onNodeWithText("Export my diary").assertIsDisplayed()
        compose.onNodeWithText("Restore from diary archive").assertDoesNotExist()
        compose.onNodeWithTag("snapIt").assertDoesNotExist()
        config = """{"androidMinimum":"1.0"}"""
        runBlocking { update.check() }
        waitFor("snapIt")
    }
}

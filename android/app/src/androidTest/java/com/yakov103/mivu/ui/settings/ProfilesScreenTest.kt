package com.yakov103.mivu.ui.settings

import android.content.Context
import androidx.activity.ComponentActivity
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.test.core.app.ApplicationProvider
import com.yakov103.mivu.diary.Bootstrap
import com.yakov103.mivu.diary.DiaryRepository
import com.yakov103.mivu.ui.MivuApp
import com.yakov103.mivu.ui.theme.MivuTheme
import java.io.File
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Rule
import org.junit.Test

class ProfilesScreenTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()
    private val context: Context = ApplicationProvider.getApplicationContext()
    private val repository = DiaryRepository(context)
    private val names get() = repository.profiles().map { it.name }

    @Before fun open() = wipe().also { runBlocking { repository.createProfile("Sample", setUp = false) } }.let {
        compose.setContent { MivuTheme { MivuApp(repository) } }
        waitFor("Today")
    }

    @After fun wipe() {
        File(context.filesDir, "profiles").deleteRecursively()
        DiaryRepository.preferences(context).edit().clear().commit()
    }

    private fun waitFor(text: String) = compose.waitUntil(15_000) { compose.onAllNodes(hasText(text)).fetchSemanticsNodes().isNotEmpty() }
    private fun settings() { compose.onNodeWithTag("profileSettings").performClick(); waitFor("Private diary on this phone") }

    @Test fun aNewProfileOpensAndDeletingItReturnsToTheOthers() {
        settings()
        compose.onNodeWithTag("localProfiles").performClick()
        waitFor("Create local profile")
        compose.onNodeWithText("Create local profile").performClick()
        compose.onNodeWithText("Create").assertIsNotEnabled()
        compose.onNodeWithTag("profileName").performTextInput(" Guest ")
        compose.onNodeWithText("Create").performClick()
        // A switch closes Settings: the new diary opens on Today.
        compose.waitUntil(15_000) { names == listOf("Guest", "Sample") && compose.onAllNodes(hasText("Private diary on this phone")).fetchSemanticsNodes().isEmpty() }
        waitFor("Today")

        settings()
        compose.onNodeWithTag("localProfiles").performClick()
        waitFor("Sample")
        compose.onNodeWithText("Guest").assertIsSelected()
        compose.onNodeWithContentDescription("Delete Guest").performClick()
        compose.onNodeWithText("Delete Guest?").assertIsDisplayed()
        compose.onNodeWithText("Cancel").performClick()
        assertEquals(listOf("Guest", "Sample"), names)
        compose.onNodeWithContentDescription("Delete Guest").performClick()
        compose.onNodeWithText("Delete profile").performClick()
        waitFor("Welcome back")
        assertEquals(listOf("Sample"), names)
        compose.onNodeWithText("Sample").performClick()
        waitFor("Today")
    }

    @Test fun signingOutOffersTheDiariesANewOneAndARestore() {
        settings()
        compose.onNodeWithTag("localProfiles").performClick()
        waitFor("Sign out of local profile")
        compose.onNodeWithText("Sign out of local profile").performClick()
        waitFor("Welcome back")
        compose.onNodeWithText("Restore from diary archive").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("Export diary and photos").assertDoesNotExist()
        compose.onNodeWithText("Start a new diary").performScrollTo().performClick()
        compose.waitUntil(15_000) { repository.bootstrapState.value is Bootstrap.Ready }
        assertEquals(listOf("Diary 2", "Sample"), names)
    }

    @Test fun deletingTheLastProfileFromSettingsStartsANewDiary() {
        val before = repository.profiles().single().id
        settings()
        compose.onNodeWithTag("deleteProfile").performScrollTo().performClick()
        compose.onNodeWithText("Delete Sample?").assertIsDisplayed()
        // The dialog's button, not the row behind it.
        compose.onNode(hasText("Delete profile") and androidx.compose.ui.test.hasAnyAncestor(androidx.compose.ui.test.isDialog())).performClick()
        compose.waitUntil(15_000) { (repository.bootstrapState.value as? Bootstrap.Ready)?.profileID.let { it != null && it != before } }
        assertEquals(listOf("My diary"), names)
        waitFor("Today")
    }
}

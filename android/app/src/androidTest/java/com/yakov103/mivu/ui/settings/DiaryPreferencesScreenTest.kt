package com.yakov103.mivu.ui.settings

import android.content.Context
import androidx.activity.ComponentActivity
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import com.yakov103.mivu.diary.DiaryRepository
import com.yakov103.mivu.diary.updateProfile
import com.yakov103.mivu.ui.theme.MivuTheme
import com.yakov103.mivu.ui.today.TodayFixture
import java.util.UUID
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Before
import org.junit.Rule
import org.junit.Test

class DiaryPreferencesScreenTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()
    private val context: Context = ApplicationProvider.getApplicationContext()
    private lateinit var repository: DiaryRepository
    private lateinit var id: UUID
    private var closed = false

    @Before fun open() {
        TodayFixture.wipe(context)
        id = TodayFixture.diary(context)
        repository = DiaryRepository(context)
        val model = DiaryPreferencesViewModel(repository, id)
        compose.setContent { MivuTheme { DiaryPreferencesScreen(model, onClose = { closed = true }) } }
        compose.waitUntil(10_000) { compose.onAllNodes(hasTestTag("dietChip-Celiac")).fetchSemanticsNodes().isNotEmpty() }
    }

    @After fun close() { repository.database(id).close(); TodayFixture.wipe(context) }

    private fun profile() = repository.database(id).head().profile

    @Test fun chipsAndNotesSaveWithoutSetupAnswers() {
        compose.onNodeWithTag("savePreferences").assertIsNotEnabled()
        compose.onNodeWithTag("dietChip-Celiac").assertHeightIsAtLeast(48.dp).performClick()
        compose.onNodeWithTag("foodWatchNote").performScrollTo().assertIsDisplayed()
        compose.onNodeWithTag("dietaryPreferences").performScrollTo().performTextInput("No olives")
        compose.onNodeWithTag("savePreferences").performClick()
        compose.waitUntil(10_000) { closed }
        assertEquals(listOf("Celiac") to "No olives", profile().run { dietTags to preferences })
    }

    @Test fun aChangeByPipKeepsTheDraftAndSaysSo() {
        compose.onNodeWithTag("dietChip-Vegan").performClick()
        repository.database(id).apply { head().profile.let { updateProfile(it.withDietTags(listOf("Celiac")), it) } }
        compose.onNodeWithTag("savePreferences").performClick()
        compose.waitUntil(10_000) { compose.onAllNodes(hasTestTag("useSavedPreferences")).fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithText("These settings changed while you were editing. Your draft is preserved.").assertIsDisplayed()
        assertEquals("the chip Pip switched on stays", listOf("Celiac"), profile().dietTags)
        compose.onNodeWithTag("useSavedPreferences").performClick()
        compose.waitUntil(10_000) { compose.onAllNodes(hasTestTag("foodWatchNote")).fetchSemanticsNodes().isNotEmpty() }
        assertFalse(closed)
    }
}

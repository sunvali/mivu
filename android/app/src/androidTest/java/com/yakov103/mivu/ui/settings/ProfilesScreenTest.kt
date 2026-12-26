package com.yakov103.mivu.ui.settings

import android.content.Context
import androidx.activity.ComponentActivity
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.isSelectable
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.test.core.app.ApplicationProvider
import com.yakov103.mivu.diary.Bootstrap
import com.yakov103.mivu.diary.DiaryArchive
import com.yakov103.mivu.diary.DiaryRepository
import com.yakov103.mivu.diary.GoalRecord
import com.yakov103.mivu.diary.NutritionValues
import com.yakov103.mivu.diary.PhotoSpool
import com.yakov103.mivu.diary.exportArchive
import com.yakov103.mivu.diary.startDay
import com.yakov103.mivu.health.HealthAvailability
import com.yakov103.mivu.health.HealthChanges
import com.yakov103.mivu.health.HealthWorkoutReading
import com.yakov103.mivu.health.HealthWorkoutSync
import com.yakov103.mivu.ui.MivuApp
import com.yakov103.mivu.ui.theme.MivuTheme
import java.io.ByteArrayOutputStream
import java.io.File
import java.time.Instant
import java.time.ZoneId
import java.util.UUID
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test

class ProfilesScreenTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()
    private val context: Context = ApplicationProvider.getApplicationContext()
    private val repository = DiaryRepository(context)
    /** A phone with Health Connect and access granted; it has no workouts. */
    private val health = HealthWorkoutSync(repository, object : HealthWorkoutReading {
        override fun availability() = HealthAvailability.Ready
        override suspend fun granted() = true
        override suspend fun changes(since: Instant, token: String?) = HealthChanges(emptyList(), emptyList(), "synthetic")
    })
    private val names get() = repository.profiles().map { it.name }

    @Before fun open() = wipe().also { runBlocking { repository.createProfile("Sample", setUp = false) } }.let {
        compose.setContent { MivuTheme { MivuApp(repository, health = health) } }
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
        compose.onNode(hasText("Delete profile") and hasAnyAncestor(isDialog())).performClick()
        compose.waitUntil(15_000) { (repository.bootstrapState.value as? Bootstrap.Ready)?.profileID.let { it != null && it != before } }
        assertEquals(listOf("My diary"), names)
        waitFor("Today")
    }

    @Test fun aRestoredDiaryStartsWithoutWhatTheDeletedOneLeft() {
        val id = repository.profiles().single().id
        fun db() = repository.database(id)
        db().startDay(Instant.now(), db().head().revision)
        val archive = ByteArrayOutputStream().also { db().exportArchive(it) }.toByteArray()
        // After the export: a goal, an unsent message, and workouts turned on.
        db().transaction(db().head().revision) {
            it.putGoal(GoalRecord(UUID.randomUUID(), "2026-01-01", ZoneId.systemDefault().id, 1, NutritionValues(2345.0, null, null, null), null, false))
        }
        runBlocking { assertTrue(health.connect(id, addToBudget = false)) }
        compose.onNode(hasText("Coach") and isSelectable()).performClick()
        compose.waitUntil(15_000) { compose.onAllNodes(hasTestTag("coachDate") and hasContentDescription("2,345", substring = true)).fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithTag("coachInput").performTextInput("private words")
        compose.waitForIdle()

        settings()
        compose.onNodeWithTag("deleteProfile").performScrollTo().performClick()
        compose.onNode(hasText("Delete profile") and hasAnyAncestor(isDialog())).performClick()
        compose.waitUntil(15_000) { (repository.bootstrapState.value as? Bootstrap.Ready)?.profileID.let { it != null && it != id } }
        waitFor("Today")
        compose.waitUntil(5_000) { health.connected.value.isEmpty() }
        assertEquals("nor after a restart", emptySet<String>(), HealthWorkoutSync(repository, health.reader).connected.value)

        PhotoSpool(File(context.cacheDir, "archive-test")).use { repository.importProfile(DiaryArchive.decode(archive.inputStream(), it), it) }
        runBlocking { repository.choose(id) }
        waitFor("Today")
        compose.onNode(hasText("Coach") and isSelectable()).performClick()
        compose.waitUntil(15_000) { compose.onAllNodes(hasTestTag("coachDate")).fetchSemanticsNodes().isNotEmpty() }
        compose.waitForIdle()
        compose.onNodeWithText("private words").assertDoesNotExist()
        compose.onNode(hasTestTag("coachDate") and hasContentDescription("2,345", substring = true)).assertDoesNotExist()
        compose.onNodeWithText("Calories left?").assertDoesNotExist()
    }
}

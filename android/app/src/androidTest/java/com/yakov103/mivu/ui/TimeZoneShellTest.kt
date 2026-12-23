package com.yakov103.mivu.ui

import android.content.Context
import androidx.activity.ComponentActivity
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isOff
import androidx.compose.ui.test.isOn
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.core.app.ApplicationProvider
import com.yakov103.mivu.diary.Bootstrap
import com.yakov103.mivu.diary.DiaryDatabase
import com.yakov103.mivu.diary.DiaryRepository
import com.yakov103.mivu.diary.captureProjection
import com.yakov103.mivu.diary.startDay
import com.yakov103.mivu.ui.theme.MivuTheme
import java.io.File
import java.time.Instant
import java.util.UUID
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.Test

/** The open screens follow a zone change without being left and reopened. Synthetic diary only. */
class TimeZoneShellTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()
    private val context: Context = ApplicationProvider.getApplicationContext()
    private lateinit var repository: DiaryRepository
    private lateinit var profileID: UUID
    private var phone = "America/New_York"

    @Before fun start() {
        clean()
        repository = DiaryRepository(context) { c, p -> DiaryDatabase.create(c, p.copy(timeZoneID = phone)) }
        profileID = (runBlocking { repository.bootstrap() } as Bootstrap.Ready).profileID
        repository.timeZones.deviceZone = { phone }
        runBlocking { repository.timeZones.sync(profileID) }
    }

    @After fun clean() {
        if (::repository.isInitialized) repository.database(profileID).close()
        File(context.filesDir, "profiles").deleteRecursively()
        DiaryRepository.preferences(context).edit().clear().commit()
    }

    private fun launch() = compose.setContent { MivuTheme { MivuApp(repository) } }
    private fun awaitText(text: String, gone: Boolean = false) = compose.waitUntil(10_000) {
        compose.onAllNodes(hasText(text, substring = true), useUnmergedTree = true).fetchSemanticsNodes().isEmpty() == gone
    }

    @Test fun mealTimesFollowThePhonesClock() {
        val db = repository.database(profileID)
        val now = Instant.now()
        val day = db.startDay(now, db.head().revision)
        db.captureProjection("Synthetic soup", emptyList(), false, day.id, now, expectedRevision = db.head().revision)
        launch()
        awaitText("Add manually")
        awaitText("· New York", gone = true)
        runBlocking { repository.timeZones.pin(profileID) }
        phone = "Asia/Jerusalem"
        runBlocking { repository.timeZones.sync(profileID) }
        awaitText("· New York")
        phone = "America/New_York"
        runBlocking { repository.timeZones.sync(profileID) }
        awaitText("· New York", gone = true)
    }

    @Test fun automaticSwitchMovesWhileSettingsStaysOpen() {
        launch()
        awaitText("Add manually")
        compose.onNodeWithTag("profileSettings").performClick()
        awaitText("Diary preferences")
        compose.onNodeWithTag("diaryPreferences").performScrollTo().performClick()
        fun awaitSwitch(on: Boolean) = compose.waitUntil(10_000) {
            compose.onAllNodes(hasTestTag("timeZoneAutomatic") and if (on) isOn() else isOff()).fetchSemanticsNodes().isNotEmpty()
        }
        awaitSwitch(on = true)
        compose.onNodeWithTag("timeZoneRow").assertIsNotEnabled()
        compose.onNodeWithTag("timeZoneAutomatic").performClick()
        awaitSwitch(on = false)
        compose.onNodeWithTag("timeZoneRow").assertIsEnabled()
        compose.onNodeWithTag("timeZoneAutomatic").performClick()
        awaitSwitch(on = true)
    }
}

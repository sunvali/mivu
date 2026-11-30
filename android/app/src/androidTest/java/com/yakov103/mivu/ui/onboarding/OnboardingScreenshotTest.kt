package com.yakov103.mivu.ui.onboarding

import android.content.Context
import android.content.ContentValues
import android.graphics.Bitmap
import android.provider.MediaStore
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isHeading
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.lifecycle.SavedStateHandle
import androidx.test.core.app.ApplicationProvider
import androidx.test.platform.app.InstrumentationRegistry
import com.yakov103.mivu.coach.CoachInferenceInput
import com.yakov103.mivu.coach.CoachInferenceResult
import com.yakov103.mivu.connection.ConnectionState
import com.yakov103.mivu.diary.Bootstrap
import com.yakov103.mivu.diary.CalendarDayRule
import com.yakov103.mivu.diary.DiaryRepository
import com.yakov103.mivu.ui.theme.MivuTheme
import com.yakov103.mivu.ui.today.TodayFixture
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.serialization.json.JsonObject
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.Test

/**
 * Walks setup over a synthetic diary and saves a real screenshot of each step, for the verification record. Run with `adb shell am instrument -w -e class <this class>
 * -e shots <prefix> com.yakov103.mivu.test/androidx.test.runner.AndroidJUnitRunner`; `only=ruler` keeps to the height and weight rulers, as the
 * dark and large-text passes do. Files land in /sdcard/Pictures/mivu-onboarding on the device; pull them with adb.
 */
@com.yakov103.mivu.ui.today.FixtureSeed // a record-keeping run, not a check: `connectedDebugAndroidTest` skips it
class OnboardingScreenshotTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()
    @get:Rule val calendarDay = CalendarDayRule()
    private val context: Context = ApplicationProvider.getApplicationContext()
    private var repository: DiaryRepository? = null
    private val args = InstrumentationRegistry.getArguments()
    private val prefix = args.getString("shots") ?: "light"
    private val onlyRulers = args.getString("only") == "ruler"

    @Before fun wipe() = TodayFixture.wipe(context)

    @After fun close() {
        (repository?.bootstrapState?.value as? Bootstrap.Ready)?.let { repository!!.database(it.profileID).close() }
        TodayFixture.wipe(context)
    }

    private fun shot(name: String) {
        compose.waitForIdle()
        Thread.sleep(700) // Pip's greeting and the step transition settle
        val bitmap = compose.onRoot().captureToImage().asAndroidBitmap()
        val values = ContentValues().apply {
            put(MediaStore.Images.Media.DISPLAY_NAME, "$prefix-$name.png")
            put(MediaStore.Images.Media.MIME_TYPE, "image/png")
            put(MediaStore.Images.Media.RELATIVE_PATH, "Pictures/mivu-onboarding")
        }
        val uri = context.contentResolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values)!!
        context.contentResolver.openOutputStream(uri)!!.use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    private fun waitFor(matcher: SemanticsMatcher) = compose.waitUntil(10_000) { compose.onAllNodes(matcher).fetchSemanticsNodes().isNotEmpty() }
    private fun heading(text: String) = hasText(text) and isHeading()
    private fun next() = compose.onNodeWithTag("onboardingNext").performClick()

    @Test fun everyStep() {
        val id = TodayFixture.diary(context)
        val repo = DiaryRepository(context).also { repository = it }
        val infer: suspend (List<CoachInferenceInput>, JsonObject?) -> CoachInferenceResult = { _, _ -> error("no inference expected") }
        val model = OnboardingViewModel(repo, id, MutableStateFlow(ConnectionState()), { infer }, SavedStateHandle())
        compose.activityRule.scenario.onActivity { it.setContent { MivuTheme { OnboardingScreen(model, {}, {}, {}) } } }
        waitFor(heading("Hi, I'm Pip"))
        if (!onlyRulers) shot("01-hello")
        next(); waitFor(heading("How tall are you?"))
        compose.runOnUiThread { model.heightText = "172" } // not typed, so no keyboard covers the screenshot
        shot("02-height")
        next(); waitFor(heading("What do you weigh?"))
        compose.runOnUiThread { model.weightText = "74.5" }
        shot("03-weight")
        if (onlyRulers) return
        next(); waitFor(heading("When were you born?"))
        shot("04-birth-year")
        next(); waitFor(heading("Your sex"))
        shot("05-sex")
        compose.onNodeWithTag("onboardingSex-female").performClick(); waitFor(heading("What's your goal weight?"))
        compose.runOnUiThread { model.targetText = "68.0" }
        shot("06-goal")
        next(); waitFor(heading("How active, and how fast?"))
        shot("07-activity-and-pace")
        next(); waitFor(heading("How do you eat?"))
        shot("08-diet")
        compose.onNodeWithTag("dietChip-Pregnant or breastfeeding").performClick()
        shot("08b-diet-pregnancy")
        next(); waitFor(heading("Your daily targets"))
        shot("09-targets")
    }
}

package com.yakov103.mivu.ui

import androidx.activity.ComponentActivity
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.click
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeLeft
import androidx.compose.ui.test.swipeRight
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import com.yakov103.mivu.ui.progress.progressNumber
import com.yakov103.mivu.ui.theme.MivuTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

class MeasureRulerTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()
    private var text by mutableStateOf("70.0")
    private var pounds by mutableStateOf(false)

    private fun host(rtl: Boolean = false, fontScale: Float? = null) = compose.setContent {
        val density = LocalDensity.current
        CompositionLocalProvider(
            LocalLayoutDirection provides if (rtl) LayoutDirection.Rtl else LayoutDirection.Ltr,
            LocalDensity provides Density(density.density, fontScale ?: density.fontScale),
        ) {
            MivuTheme {
                // One call site, as the weight step has: a unit switch keeps the same ruler.
                MeasureRuler("Weight", text, { text = it }, if (pounds) 66.0..550.0 else 30.0..250.0, 0.1, if (pounds) "lb" else "kg",
                    if (pounds) 154.0 else 70.0, "ruler")
            }
        }
    }

    private val value get() = progressNumber(text)!!
    private fun range() = compose.onNodeWithTag("rulerRuler").fetchSemanticsNode().config[SemanticsProperties.ProgressBarRangeInfo]

    @Test fun swipingTheRulerChangesTheValue() {
        host()
        compose.onNodeWithTag("rulerRuler").performTouchInput { swipeLeft() }
        compose.waitForIdle()
        assertTrue("dragging left moves to a larger value: $text", value > 70.0)
        val larger = value
        compose.onNodeWithTag("rulerRuler").performTouchInput { swipeRight(); swipeRight() }
        compose.waitForIdle()
        assertTrue("dragging right moves to a smaller value: $text", value < larger)
    }

    @Test fun anAccessibilityActionSetsAWholeUnitAndTheRulerReportsIt() {
        host()
        assertEquals(70f, range().current)
        compose.onNodeWithTag("rulerRuler").performSemanticsAction(SemanticsActions.SetProgress) { it(151.4f) }
        compose.waitForIdle()
        assertEquals(151.0, value, 0.0)
        assertEquals(151f, range().current)
        assertEquals("151 kg", compose.onNodeWithTag("rulerRuler").fetchSemanticsNode().config.getOrNull(SemanticsProperties.StateDescription))
    }

    @Test fun valuesStayInsideTheRange() {
        host()
        compose.onNodeWithTag("rulerRuler").performSemanticsAction(SemanticsActions.SetProgress) { it(900f) }
        compose.waitForIdle()
        assertEquals(250.0, value, 0.0)
        compose.onNodeWithTag("rulerRuler").performSemanticsAction(SemanticsActions.SetProgress) { it(-5f) }
        compose.waitForIdle()
        assertEquals(30.0, value, 0.0)
        assertEquals(30f..250f, range().range)
    }

    @Test fun aLongerRangeAfterAUnitSwitchReachesItsEnd() {
        host()
        text = "154.0"; pounds = true
        compose.waitForIdle()
        compose.onNodeWithTag("rulerRuler").performSemanticsAction(SemanticsActions.SetProgress) { it(500f) }
        compose.waitForIdle()
        // A drag reads the tick under the pointer; the shorter kilogram ruler must not cap it.
        compose.onNodeWithTag("rulerRuler").performTouchInput { swipeLeft(centerX, centerX - 40f) }
        compose.waitForIdle()
        assertTrue("past the kilogram ruler's last tick: $text", value > 495.0)
    }

    @Test fun theNumberIsDrawnBeforeAnythingIsTouched() {
        host()
        val image = compose.onNodeWithTag("ruler").captureToImage().toPixelMap()
        val background = image[0, 0]
        val inked = (0 until image.width).sumOf { x -> (0 until image.height).count { y -> image[x, y] != background } }
        assertTrue("the starting value shows as digits, not an empty box ($inked pixels)", inked > image.width * image.height / 20)
    }

    @Test fun typingMovesTheRulerAndKeepsTheTypedText() {
        host()
        compose.onNodeWithTag("ruler").performTextReplacement("88.5")
        compose.waitForIdle()
        assertEquals("88.5", text)
        assertEquals(88.5f, range().current, 0.001f)
    }

    @Test fun typingAfterATapAnywhereOnTheNumberReplacesIt() {
        host()
        compose.onNodeWithTag("ruler").performTouchInput { click(centerLeft.copy(x = 4f)) }
        compose.waitForIdle()
        compose.onNodeWithTag("ruler").performTextInput("8")
        compose.waitForIdle()
        assertEquals("8", text)
    }

    @Test fun worksRightToLeftAtFontScale2() {
        host(rtl = true, fontScale = 2f)
        compose.onNodeWithTag("rulerRuler").performTouchInput { swipeLeft() }
        compose.waitForIdle()
        assertTrue("numbers still grow to the right: $text", value > 70.0)
        compose.onNodeWithTag("ruler").assertTextContains(text)
    }
}

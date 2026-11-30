package com.yakov103.mivu.ui.coach

import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Row
import androidx.compose.material3.Text
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import com.yakov103.mivu.analysis.AvailableModel
import com.yakov103.mivu.connection.AccountState
import com.yakov103.mivu.connection.CoachProvider
import com.yakov103.mivu.connection.ConnectionState
import com.yakov103.mivu.ui.theme.MivuTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

/** Synthetic catalogs only: the model menu next to the Coach title. */
class CoachModelMenuTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()
    private val picked = mutableListOf<String>()
    private val catalog = listOf(AvailableModel("sol", "GPT-6.2 Sol"), AvailableModel("astra", "GPT-6.2 Astra"))
    private fun connected(models: List<AvailableModel> = catalog, provider: CoachProvider? = null) = ConnectionState(
        account = AccountState.connected, registrationID = "synthetic", models = models, selectedModel = "sol", storedProvider = provider)

    private fun show(state: ConnectionState, fontScale: Float = 1f) = compose.setContent {
        CompositionLocalProvider(LocalDensity provides Density(LocalDensity.current.density, fontScale)) {
            MivuTheme { Row { Text("Coach"); CoachModelMenu(state) { picked += it } } }
        }
    }

    @Test fun menuListsThePlanModelsAndSelectsOne() {
        show(connected(), fontScale = 2f)
        compose.onNodeWithTag("coachModelMenu").assertIsDisplayed().assertHeightIsAtLeast(48.dp)
        compose.onNode(hasContentDescription("Model GPT-6.2 Sol. Choose another model", substring = false)).assertExists()
        compose.onNodeWithTag("coachModelMenu").performClick()
        compose.onAllNodesWithTag("coachModelItem").assertCountEquals(2)
        compose.onAllNodesWithTag("coachModelItem")[0].assertHeightIsAtLeast(48.dp)
        compose.onNodeWithText("GPT-6.2 Astra").performClick()
        assertEquals(listOf("astra"), picked)
        compose.onAllNodesWithTag("coachModelItem").assertCountEquals(0)
    }

    @Test fun aSingleModelShowsItsNameWithoutAMenu() {
        show(connected(models = catalog.take(1)))
        compose.onNodeWithText("GPT-6.2 Sol").assertIsDisplayed()
        compose.onAllNodesWithTag("coachModelMenu").assertCountEquals(0)
    }

    @Test fun hiddenWhenDisconnectedOrOnDevice() {
        show(ConnectionState())
        compose.onAllNodesWithTag("coachModelMenu").assertCountEquals(0)
        compose.onAllNodesWithTag("coachModelName").assertCountEquals(0)
    }

    @Test fun hiddenWhenTheProviderIsOnDevice() {
        show(connected(provider = CoachProvider.onDevice))
        compose.onAllNodesWithTag("coachModelMenu").assertCountEquals(0)
        compose.onAllNodesWithTag("coachModelName").assertCountEquals(0)
    }
}

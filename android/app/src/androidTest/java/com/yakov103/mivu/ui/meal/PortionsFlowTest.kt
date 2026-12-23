package com.yakov103.mivu.ui.meal

import android.content.Context
import androidx.compose.ui.semantics.SemanticsActions
import androidx.activity.ComponentActivity
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import androidx.test.espresso.Espresso
import com.yakov103.mivu.diary.DiaryRepository
import com.yakov103.mivu.diary.TrackingPlan
import com.yakov103.mivu.diary.goal
import com.yakov103.mivu.ui.MivuApp
import com.yakov103.mivu.ui.coach.CoachFixture
import com.yakov103.mivu.ui.theme.MivuTheme
import com.yakov103.mivu.ui.today.TodayFixture
import java.time.LocalDate
import java.util.UUID
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Rule
import org.junit.Test

/** Portions through the whole app, over [CoachFixture.portions] (iOS PortionsUITests). */
class PortionsFlowTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()
    private val context: Context = ApplicationProvider.getApplicationContext()
    private lateinit var repository: DiaryRepository
    private lateinit var profileID: UUID

    @Before fun launch() {
        TodayFixture.wipe(context)
        CoachFixture.portions(context)
        profileID = UUID.fromString(DiaryRepository.preferences(context).getString("selectedProfile", null))
        repository = DiaryRepository(context)
        compose.setContent { MivuTheme { MivuApp(repository) } }
        waitFor(hasContentDescription("Protein portions, 1 of 5, 4 left"))
    }

    @After fun close() { repository.database(profileID).close(); TodayFixture.wipe(context) }

    private fun waitFor(matcher: SemanticsMatcher) =
        compose.waitUntil(10_000) { compose.onAllNodes(matcher, useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty() }
    private fun gone(matcher: SemanticsMatcher) =
        compose.waitUntil(10_000) { compose.onAllNodes(matcher, useUnmergedTree = true).fetchSemanticsNodes().isEmpty() }

    /** The Snap It bar may float over the row's centre. */
    private fun openMeal() { compose.onNodeWithTag("mealRow").performScrollTo().performSemanticsAction(SemanticsActions.OnClick) }

    @Test fun todayCountsPortionsAndFlipsToGrams() {
        listOf("Carb portions, 1 of 6, 5 left", "Fat portions, 0 of 3, 3 left").forEach { compose.onNode(hasContentDescription(it)).assertExists() }
        compose.onNodeWithTag("portionSwitch-portions").assertIsSelected()
        compose.onNodeWithTag("portionSwitch-grams").assertHeightIsAtLeast(48.dp).performClick().assertIsSelected()
        gone(hasTestTag("portionTiles"))
        compose.onNode(hasText("17 g"), useUnmergedTree = true).assertExists()
        assertEquals("the choice is remembered", true, DiaryRepository.preferences(context).getBoolean(PORTIONS_SHOW_GRAMS, false))
        compose.onNodeWithTag("portionSwitch-portions").performClick()
        waitFor(hasTestTag("portionTiles"))
        compose.onNodeWithTag("mealPortions", useUnmergedTree = true).assertTextContains("1 protein · 1 carb")
        openMeal()
        listOf("1 protein", "1 carb", "Free").forEach { waitFor(hasText(it)) }
    }

    @Test fun countsAsCorrectsAFoodByHand() {
        openMeal()
        waitFor(hasTestTag("editItem"))
        compose.onAllNodes(hasTestTag("editItem")).onFirst().performScrollTo().performClick()
        waitFor(hasText("Amount eaten"))
        compose.onNodeWithTag("countsAs-protein").performScrollTo().assertHeightIsAtLeast(48.dp).assertIsSelected()
        compose.onNodeWithTag("countsAs-free").assertIsNotSelected().performClick().assertIsSelected()
        compose.onNodeWithTag("foodCountsFor").assertTextContains("Free")
        compose.onNodeWithTag("countsAs-protein").performClick()
        compose.onNodeWithTag("countsAs-fat").performClick().assertIsSelected()
        compose.onNodeWithTag("countsAs-free").assertIsNotSelected()
        compose.onNodeWithTag("foodCountsFor").assertTextContains("1 protein · 2 fat")
        compose.onNodeWithTag("saveItem").performClick()
        waitFor(hasText("2 fat"))
        assertEquals(listOf("protein", "fat"), repository.database(profileID).snapshot().meals.single().items[0].groups)
    }

    @Test fun goalsSwitchesThePlanAndSendsTheDietitiansPlanToPip() {
        fun openGoals() {
            compose.onNodeWithTag("profileSettings").performClick()
            waitFor(hasText("Goals"))
            compose.onNode(hasText("Goals") and hasClickAction()).performScrollTo().performClick()
            waitFor(hasTestTag("goalPortions-protein"))
        }
        openGoals()
        compose.onNodeWithTag("trackingKind-portions").assertIsSelected()
        compose.onNodeWithTag("goalKcal").assertTextContains("1800")
        compose.onNodeWithTag("goalPortions-protein").assertTextContains("5")
        compose.onNodeWithTag("goalPortionSize-protein").performScrollTo().assertTextContains("13")
        compose.onNodeWithTag("sendPlanToPip").performScrollTo().assertHeightIsAtLeast(48.dp).performClick()
        waitFor(hasTestTag("coachInput"))
        waitFor(hasText("Here is the plan from my dietitian:"))
        // The goal in effect was January's: today's own record carries it whole.
        val today = LocalDate.now().toString()
        val db = repository.database(profileID)
        assertEquals(db.goal("2026-01-01")!!.run { targets to plan }, db.goal(today, exact = true)!!.run { targets to plan })

        // The tabs hide while the keyboard is up, and it can still be on its way.
        compose.waitUntil(10_000) { Espresso.closeSoftKeyboard(); compose.onAllNodes(hasText("Today") and hasClickAction()).fetchSemanticsNodes().isNotEmpty() }
        compose.onNode(hasText("Today") and hasClickAction()).performClick()
        waitFor(hasTestTag("portionTiles"))
        openGoals()
        compose.onNodeWithTag("trackingKind-calories").performClick()
        gone(hasTestTag("goalPortions-protein"))
        compose.onNodeWithTag("goalProtein").assertTextContains("65")
        compose.onNodeWithTag("saveGoals").performClick()
        gone(hasTestTag("saveGoals"))
        assertEquals(TrackingPlan.CALORIES, db.goal(today, exact = true)!!.plan!!.kind)
        assertEquals("the budget is kept for later", 5.0, db.goal(today, exact = true)!!.plan!!.budget.protein)
    }
}

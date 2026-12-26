package com.yakov103.mivu.ui.onboarding

import android.content.Context
import android.content.res.Configuration
import android.view.WindowInsetsController
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isHeading
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.lifecycle.SavedStateHandle
import androidx.test.core.app.ApplicationProvider
import androidx.test.espresso.Espresso
import androidx.test.espresso.matcher.RootMatchers
import androidx.test.espresso.matcher.ViewMatchers
import com.yakov103.mivu.analysis.AvailableModel
import com.yakov103.mivu.coach.CoachInferenceInput
import com.yakov103.mivu.coach.CoachInferenceResult
import com.yakov103.mivu.connection.AccountState
import com.yakov103.mivu.connection.ConnectionState
import com.yakov103.mivu.connection.NanoStatus
import com.yakov103.mivu.diary.Bootstrap
import com.yakov103.mivu.diary.CalendarDayRule
import com.yakov103.mivu.diary.DayCutoff
import com.yakov103.mivu.diary.DiaryDatabase
import com.yakov103.mivu.diary.DiaryRepository
import com.yakov103.mivu.diary.GoalRecord
import com.yakov103.mivu.diary.NutritionValues
import com.yakov103.mivu.diary.ProfileAbout
import com.yakov103.mivu.diary.PortionValues
import com.yakov103.mivu.diary.TrackingPlan
import com.yakov103.mivu.ui.progress.fieldText
import com.yakov103.mivu.diary.goal
import com.yakov103.mivu.diary.recordWeight
import com.yakov103.mivu.diary.setGoals
import com.yakov103.mivu.diary.startDay
import com.yakov103.mivu.diary.updateProfile
import com.yakov103.mivu.onboarding.OnboardingAnswers
import com.yakov103.mivu.pip.CompanionPose
import com.yakov103.mivu.ui.MivuApp
import com.yakov103.mivu.ui.theme.MivuTheme
import com.yakov103.mivu.ui.today.TodayFixture
import java.text.NumberFormat
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.util.UUID
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.serialization.json.JsonObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test

/** Synthetic diaries and scripted inference only; no ChatGPT account is used. */
class OnboardingScreenTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()
    @get:Rule val calendarDay = CalendarDayRule()
    private val context: Context = ApplicationProvider.getApplicationContext()
    private var repository: DiaryRepository? = null
    private lateinit var model: OnboardingViewModel
    private var finished = false
    private var sentPlan = false

    private val connected = ConnectionState(AccountState.connected, "synthetic-registration", listOf(AvailableModel("synthetic-model", "Synthetic")),
        "synthetic-model", consented = true)
    private val good = """{"kcal":1800,"protein":120,"carbs":200,"fat":60,"explanation":"A steady deficit keeps you full."}"""

    @Before fun wipe() = TodayFixture.wipe(context)

    @After fun close() {
        (repository?.bootstrapState?.value as? Bootstrap.Ready)?.let { repository!!.database(it.profileID).close() }
        TodayFixture.wipe(context)
    }

    private fun reply(text: String) = CoachInferenceResult("synthetic-model", text, emptyList(), emptyList())

    /** The setup screen alone over a new synthetic diary, with [state] and scripted [infer]. */
    private fun host(
        state: ConnectionState = ConnectionState(),
        fontScale: Float? = null,
        onChooseNano: () -> Unit = {},
        onDownloadNano: () -> Unit = {},
        seed: (DiaryDatabase) -> Unit = {},
        infer: suspend (List<CoachInferenceInput>, JsonObject?) -> CoachInferenceResult = { _, _ -> error("no inference expected") },
    ): UUID {
        val id = TodayFixture.diary(context)
        val repo = DiaryRepository(context).also { repository = it }
        seed(repo.database(id))
        model = OnboardingViewModel(repo, id, MutableStateFlow(state), { infer }, SavedStateHandle())
        compose.setContent {
            val density = LocalDensity.current
            CompositionLocalProvider(LocalDensity provides Density(density.density, fontScale ?: density.fontScale)) {
                MivuTheme { OnboardingScreen(model, onAgree = {}, onConnect = {}, onFinish = { finished = true }, onSendPlan = { sentPlan = true }, onChooseNano = onChooseNano, onDownloadNano = onDownloadNano) }
            }
        }
        return id
    }

    // Set as MainActivity does, so a recreated composition matches the saved one key for key.
    private val app = { activity: ComponentActivity -> activity.setContent { MivuTheme { MivuApp(repository!!, setupNewDiary = true) } } }

    private fun launchApp() {
        repository = DiaryRepository(context)
        compose.activityRule.scenario.onActivity(app)
    }

    private fun exists(matcher: SemanticsMatcher) = compose.onAllNodes(matcher).fetchSemanticsNodes().isNotEmpty()
    // Setup steps animate with Pip; a busy emulator needs more than 10 s for a step.
    private fun waitFor(matcher: SemanticsMatcher) = compose.waitUntil(20_000) { exists(matcher) }
    private fun waitForText(text: String) = waitFor(hasText(text, substring = true))
    private fun heading(text: String) = hasText(text) and isHeading()

    // Not a touch: a keyboard still sliding in moves the button out from under it, which cancels the tap.
    private fun next() { compose.onNodeWithTag("onboardingNext").assertIsEnabled().performSemanticsAction(SemanticsActions.OnClick) }

    /** Hello through Your goal with synthetic answers (sex skipped); ends on the goal step with the target typed. */
    private fun answer(heightCm: String = "170", weightKg: String = "74", targetKg: String = "68") {
        waitFor(heading("Hi, I'm Pip"))
        next()
        waitFor(heading("How tall are you?"))
        compose.onNodeWithTag("onboardingHeight").performTextReplacement(heightCm)
        next()
        waitFor(heading("What do you weigh?"))
        compose.onNodeWithTag("onboardingWeight").performTextReplacement(weightKg)
        next()
        waitFor(heading("When were you born?"))
        compose.onNodeWithTag("onboardingBirthYear").performTextReplacement("1990")
        next()
        waitFor(heading("Your sex"))
        compose.onNodeWithTag("onboardingSkip").performClick()
        waitFor(heading("What's your goal weight?"))
        compose.onNodeWithTag("onboardingTarget").performTextReplacement(targetKg)
    }

    /** From the goal step through activity and diet to the targets. */
    private fun toResults() {
        answer()
        next()
        waitFor(heading("How active, and how fast?"))
        next()
        waitFor(heading("How do you eat?"))
        next()
        waitFor(heading("Your daily targets"))
    }

    private fun about(activity: ProfileAbout.Activity? = null, tags: List<String> = emptyList()) =
        ProfileAbout(170.0, 1990, ProfileAbout.Sex.unspecified, ProfileAbout.Pace.steady, tags, "", activity)

    private fun estimate(about: ProfileAbout = about(), targetKg: Double = 68.0) = OnboardingAnswers(about, 74.0, targetKg).estimate()

    private fun whole(value: Double?) = value!!.toLong().toString()

    @Test fun newDiaryOpensSetupOnce() {
        launchApp()
        waitFor(heading("Hi, I'm Pip"))
        compose.onNodeWithTag("onboardingLater").performClick()
        waitFor(heading("Today"))
        compose.activityRule.scenario.recreate()
        compose.activityRule.scenario.onActivity(app)
        waitFor(heading("Today"))
        compose.waitForIdle()
        assertTrue(!exists(heading("Hi, I'm Pip")))
    }

    @Test fun setupReturnsAfterTheAppIsKilledUntilFinishedOrPutOff() {
        launchApp()
        waitFor(heading("Hi, I'm Pip"))
        next()
        waitFor(heading("How tall are you?"))
        launchApp() // a new process: a fresh repository and composition over the same storage
        waitFor(heading("Hi, I'm Pip"))
        compose.onNodeWithTag("onboardingLater").performClick()
        waitFor(heading("Today"))
        launchApp()
        waitFor(heading("Today"))
        compose.waitForIdle()
        assertTrue(!exists(heading("Hi, I'm Pip")))
    }

    @Test fun backOnTheFirstStepPutsSetupOff() {
        launchApp()
        waitFor(heading("Hi, I'm Pip"))
        Espresso.pressBack()
        waitFor(heading("Today"))
        launchApp()
        waitFor(heading("Today"))
        compose.waitForIdle()
        assertTrue(!exists(heading("Hi, I'm Pip")))
    }

    @Test fun setupStatusBarIconsFollowTheTheme() {
        launchApp()
        waitFor(heading("Hi, I'm Pip"))
        compose.waitForIdle()
        val dark = context.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK == Configuration.UI_MODE_NIGHT_YES
        Espresso.onView(ViewMatchers.isRoot()).inRoot(RootMatchers.isDialog()).check { view, _ ->
            val appearance = view.rootView.windowInsetsController!!.systemBarsAppearance
            assertEquals("dark icons over the light setup", !dark, appearance and WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS != 0)
        }
    }

    @Test fun existingDiaryNeverOpensSetup() {
        TodayFixture.diary(context)
        launchApp()
        waitFor(heading("Today"))
        compose.waitForIdle()
        assertTrue(!exists(heading("Hi, I'm Pip")))
    }

    @Test fun laterOpensTodayWithNoTargets() {
        launchApp()
        waitFor(heading("Hi, I'm Pip"))
        compose.onNodeWithTag("onboardingLater").performClick()
        waitFor(heading("Today"))
        val db = repository!!.database((repository!!.bootstrapState.value as Bootstrap.Ready).profileID)
        assertNull(db.goal(LocalDate.now().toString()))
        assertNull(db.head().profile.about)
    }

    @Test fun underEighteenCannotContinue() {
        host()
        waitFor(heading("Hi, I'm Pip"))
        next(); waitFor(heading("How tall are you?"))
        next(); waitFor(heading("What do you weigh?"))
        next(); waitFor(heading("When were you born?"))
        val year = java.time.Year.now().value
        compose.onNodeWithTag("onboardingBirthYear").performTextReplacement("${year - 17}")
        waitForText("Mivu is for ages 18 and up")
        compose.onNodeWithTag("onboardingNext").assertIsNotEnabled()
        compose.onNodeWithTag("onboardingBirthYear").performTextReplacement("${year - 18}")
        compose.onNodeWithTag("onboardingNext").assertIsEnabled()
    }

    @Test fun unhealthyTargetBlocksContinue() {
        host()
        answer(heightCm = "165", weightKg = "55", targetKg = "48")
        waitForText("below a healthy weight for your height")
        compose.onNodeWithTag("onboardingNext").assertIsNotEnabled()
        compose.onNodeWithTag("onboardingTarget").performTextReplacement("52")
        compose.onNodeWithTag("onboardingNext").assertIsEnabled()
        next()
        waitForText("How quickly would you like to lose it?")
    }

    @Test fun heightAndWeightUnitsConvertWhatIsShown() {
        host()
        waitFor(heading("Hi, I'm Pip")); next()
        waitFor(heading("How tall are you?"))
        compose.onNodeWithTag("onboardingHeight").performTextReplacement("180")
        compose.onNodeWithTag("onboardingHeightUnit-imperial").performClick()
        waitForText("5′ 11″") // 180 cm
        compose.onNodeWithTag("onboardingHeightUnit-metric").performClick()
        compose.onNodeWithTag("onboardingHeight").assertTextContains("180")
        next(); waitFor(heading("What do you weigh?"))
        compose.onNodeWithTag("onboardingWeight").performTextReplacement("70")
        compose.onNodeWithTag("onboardingWeightUnit-imperial").performClick()
        compose.onNodeWithTag("onboardingWeight").assertTextContains("154.3")
    }

    @Test fun sexCardsAdvanceAndSkipKeepsThePrefersNotToSayMidpoint() {
        host()
        waitFor(heading("Hi, I'm Pip")); next()
        waitFor(heading("How tall are you?")); next()
        waitFor(heading("What do you weigh?")); next()
        waitFor(heading("When were you born?")); next()
        waitFor(heading("Your sex"))
        compose.onNodeWithTag("onboardingNext").assertDoesNotExist()
        compose.onNodeWithTag("onboardingSex-female").performClick()
        waitFor(heading("What's your goal weight?"))
        assertEquals(ProfileAbout.Sex.female, model.sex)
    }

    @Test fun activityChangesTheEstimateAndPaceShowsTheCappedAmount() {
        host()
        answer(heightCm = "170", weightKg = "65", targetKg = "62")
        next()
        waitFor(heading("How active, and how fast?"))
        waitForText("Faster · 0.65 kg a week") // 1% of 65 kg, under the 0.75 kg pace
        compose.onNodeWithTag("onboardingActivity-active").performClick()
        next(); waitFor(heading("How do you eat?")); next(); waitFor(heading("Your daily targets"))
        val answers = OnboardingAnswers(about(ProfileAbout.Activity.active), 65.0, 62.0)
        compose.onNodeWithTag("onboardingKcal").assertTextContains(whole(answers.estimate().kcal))
    }

    @Test fun theFloorIsStatedWhenAPaceWouldGoUnderIt() {
        host()
        answer(heightCm = "150", weightKg = "45", targetKg = "42")
        next()
        waitForText("Mivu won't go below ${NumberFormat.getIntegerInstance().format(1350)} kcal a day.")
    }

    @Test fun pregnancyKeepsWeightAndSaysSo() {
        host()
        answer()
        next(); waitFor(heading("How active, and how fast?")); next()
        waitFor(heading("How do you eat?"))
        compose.onNodeWithTag("dietChip-Pregnant or breastfeeding").performClick()
        waitForText("Mivu will aim to keep your weight steady.")
        next(); waitFor(heading("Your daily targets"))
        compose.onNodeWithTag("onboardingKcal").assertTextContains(whole(estimate(about(tags = listOf(OnboardingAnswers.PREGNANCY_TAG)), targetKg = 74.0).kcal))
        waitForText("to keep your weight steady")
    }

    @Test fun disconnectedShowsTheEstimateAndOffersTuning() {
        host()
        toResults()
        compose.onNodeWithText("Estimate").assertIsDisplayed()
        compose.onNodeWithTag("onboardingKcal").assertTextContains(whole(estimate().kcal))
        compose.onNodeWithText("Tune with ChatGPT").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("Shares your answers with ChatGPT after you agree.").performScrollTo().assertIsDisplayed()
        compose.onNodeWithTag("onboardingNext").assertIsEnabled()
    }

    @Test fun tuningIsWhollyAboveTheSaveButton() {
        host()
        toResults()
        val tune = compose.onNodeWithTag("connectChatGPT").fetchSemanticsNode()
        val save = compose.onNodeWithTag("onboardingNext").fetchSemanticsNode()
        val fade = 32 * context.resources.displayMetrics.density
        assertTrue("${tune.positionInRoot} ${tune.size} against ${save.positionInRoot}", tune.positionInRoot.y + tune.size.height <= save.positionInRoot.y - fade)
    }

    @Test fun ineligiblePlanKeepsTheEstimateAndSaysWhy() {
        host(ConnectionState(account = AccountState.planNotEligible))
        toResults()
        compose.onNodeWithText("Estimate").assertIsDisplayed()
        compose.onNodeWithText("Your ChatGPT plan can’t be used in other apps.").performScrollTo().assertIsDisplayed()
        assertTrue(!exists(hasTestTag("connectChatGPT")))
        compose.onNodeWithTag("onboardingNext").assertIsEnabled()
    }

    @Test fun tuningAsksForSharingConsentFirst() {
        host()
        toResults()
        compose.onNodeWithTag("connectChatGPT").performClick()
        waitForText("Share with OpenAI?")
    }

    @Test fun availableNanoIsOfferedAndChosen() {
        var chose = 0
        host(ConnectionState(nano = NanoStatus.available), onChooseNano = { chose++ })
        toResults()
        compose.onNodeWithText("No account, but much less accurate. It only logs meals and changes amounts.").performScrollTo().assertIsDisplayed()
        compose.onNodeWithTag("onboardingChooseNano").performScrollTo().assertIsDisplayed().performClick()
        assertEquals(1, chose)
    }

    @Test fun downloadableNanoStartsTheDownload() {
        var started = 0
        host(ConnectionState(nano = NanoStatus.downloadable), onDownloadNano = { started++ })
        toResults()
        compose.onNodeWithTag("onboardingChooseNano").performScrollTo().assertTextContains("Download Gemini Nano instead").performClick()
        assertEquals(1, started)
    }

    @Test fun connectedHasNoTuneButtonAndBackReturnsToDiet() {
        host(connected) { _, _ -> reply(good) }
        toResults()
        waitForText("Tuned by ChatGPT")
        assertTrue(!exists(hasTestTag("connectChatGPT")))
        compose.onNodeWithTag("onboardingBack").performClick()
        waitFor(heading("How do you eat?"))
    }

    @Test fun goodReplyShowsTunedTargets() {
        val gate = CompletableDeferred<Unit>()
        var sent: List<CoachInferenceInput>? = null
        var tools: JsonObject? = JsonObject(emptyMap())
        host(connected) { input, t -> sent = input; tools = t; gate.await(); reply(good) }
        toResults()
        waitForText("ChatGPT is tuning your targets…")
        assertEquals(CompanionPose.Thinking, model.reaction?.pose)
        gate.complete(Unit)
        waitForText("Tuned by ChatGPT")
        compose.onNodeWithTag("onboardingKcal").assertTextContains("1800")
        compose.onNodeWithTag("onboardingProtein").assertTextContains("120")
        compose.onNodeWithText("A steady deficit keeps you full.").assertIsDisplayed()
        assertEquals(CompanionPose.Saved, model.reaction?.pose)
        assertEquals(2, sent?.size)
        assertNull(tools)
    }

    @Test fun leavingTheTargetsDropsTheAnswerOnItsWay() {
        val gate = CompletableDeferred<Unit>()
        host(connected) { _, _ -> gate.await(); reply(good) }
        toResults()
        waitForText("ChatGPT is tuning your targets…")
        compose.onNodeWithTag("onboardingBack").performClick()
        waitFor(heading("How do you eat?"))
        assertEquals(false, model.asking)
        assertEquals("Pip stops thinking", CompanionPose.Resting, model.reaction?.pose)
        gate.complete(Unit)
        compose.waitForIdle()
        assertNull(model.explanation)
        assertEquals(CompanionPose.Resting, model.reaction?.pose)
    }

    @Test fun aReplyUnderTheSexFloorIsRejected() {
        // Unspecified sex has a 1,350 kcal floor, so 1,300 is not a target.
        host(connected) { _, _ -> reply("""{"kcal":1300,"protein":110,"carbs":120,"fat":42,"explanation":"Lean."}""") }
        toResults()
        waitForText("ChatGPT couldn't answer just now.")
        compose.onNodeWithText("Estimate").assertIsDisplayed()
    }

    @Test fun changedAnswersSendAFreshRequest() {
        val stale = CompletableDeferred<Unit>()
        val sent = mutableListOf<List<CoachInferenceInput>>()
        host(connected) { input, _ ->
            sent += input
            if (sent.size == 1) { stale.await(); reply(good) }
            else reply("""{"kcal":1900,"protein":130,"carbs":210,"fat":62,"explanation":"Fresh."}""")
        }
        toResults()
        waitForText("ChatGPT is tuning your targets…")
        repeat(3) { compose.onNodeWithTag("onboardingBack").performClick() } // diet, pace, goal
        waitFor(heading("What's your goal weight?"))
        compose.onNodeWithTag("onboardingTarget").performTextReplacement("70")
        next(); waitFor(heading("How active, and how fast?"))
        next(); waitFor(heading("How do you eat?"))
        next()
        waitForText("Fresh.")
        stale.complete(Unit)
        compose.waitForIdle()
        assertEquals(2, sent.size)
        assertTrue(sent[1].toString().contains("\"target_weight_kg\":70"))
        compose.onNodeWithTag("onboardingKcal").assertTextContains("1900")
    }

    @Test fun badReplyKeepsTheEstimate() {
        host(connected) { _, _ -> reply("""{"kcal":900,"protein":60,"carbs":90,"fat":30,"explanation":"Low."}""") }
        toResults()
        waitForText("ChatGPT couldn't answer just now.")
        compose.onNodeWithText("Estimate").assertIsDisplayed()
        compose.onNodeWithTag("onboardingKcal").assertTextContains(whole(estimate().kcal))
        assertEquals(CompanionPose.Recovery, model.reaction?.pose)
    }

    @Test fun failedRequestOffersRetry() {
        var calls = 0
        host(connected) { _, _ -> if (calls++ == 0) throw java.io.IOException("synthetic offline") else reply(good) }
        toResults()
        waitForText("ChatGPT couldn't answer just now.")
        compose.onNodeWithText("Try again").performClick()
        waitForText("Tuned by ChatGPT")
        compose.onNodeWithTag("onboardingKcal").assertTextContains("1800")
        assertEquals(2, calls)
    }

    @Test fun saveWritesProfileWeightAndTodaysGoal() {
        val id = host()
        val db = repository!!.database(id)
        val today = LocalDate.now(ZoneId.of(db.head().profile.timeZoneID)).toString()
        val existing = db.setGoals(GoalRecord(UUID.randomUUID(), today, db.head().profile.timeZoneID, 0, NutritionValues(2000.0), null, true), null)
        toResults()
        compose.onNodeWithTag("onboardingFat").performTextReplacement("61")
        next()
        compose.waitUntil(20_000) { finished }
        val about = db.head().profile.about!!
        assertEquals(170.0, about.heightCm, 0.0)
        assertEquals(1990, about.birthYear)
        assertEquals(ProfileAbout.Pace.steady, about.pace)
        assertNull(about.activity)
        val weight = db.read { tx -> tx.dayWeight(tx.head.activeDayID!!) }!!
        assertEquals(74.0, weight.value, 0.0)
        val goal = db.goal(today, exact = true)!!
        assertEquals(existing.id, goal.id)
        assertTrue(goal.exerciseCreditEnabled)
        assertEquals(68.0, goal.goalWeightKg)
        assertEquals(estimate().copy(fat = 61.0), goal.targets)
    }

    // An iOS diary keeps its portion plan and its chips saved without setup answers (iOS OnboardingView does both).
    @Test fun setupKeepsAnImportedPlanAndLooseDietChips() {
        val plan = TrackingPlan("portions", PortionValues(12.0), PortionValues(15.0, 7.0, 5.0))
        var today = ""
        val id = host(seed = { db ->
            val profile = db.head().profile
            db.updateProfile(profile.copy(looseDietTags = listOf("Celiac")), profile)
            today = LocalDate.now(ZoneId.of(profile.timeZoneID)).toString()
            db.setGoals(GoalRecord(UUID.randomUUID(), today, profile.timeZoneID, 0, NutritionValues(2000.0), null, false, plan), null)
        })
        toResults()
        next()
        compose.waitUntil(20_000) { finished }
        val profile = repository!!.database(id).head().profile
        assertEquals(listOf("Celiac"), profile.about!!.dietTags)
        assertNull(profile.looseDietTags)
        assertEquals(plan, repository!!.database(id).goal(today, exact = true)!!.plan)
    }

    @Test fun trackInPortionsSuggestsABudgetAndSendsThePlanToPip() {
        val id = host()
        toResults()
        compose.onNodeWithTag("onboardingPortions").performScrollTo().assertIsOff().performClick().assertIsOn()
        val suggested = TrackingPlan.suggestedBudget(estimate(), TrackingPlan.DEFAULT_SIZES)
        compose.onNodeWithTag("onboardingPortions-carb").performScrollTo().assertTextEquals(fieldText(suggested.carb))
        compose.onNodeWithTag("onboardingPortions-protein").performScrollTo().performTextReplacement("4.5")
        // Not a touch: the keyboard may still be opening, and the page then scrolls back to the field.
        compose.onNodeWithTag("onboardingDietitianPlan").performScrollTo().assertHeightIsAtLeast(48.dp).performSemanticsAction(SemanticsActions.OnClick)
        compose.waitUntil(20_000) { sentPlan }
        val db = repository!!.database(id)
        val goal = db.goal(LocalDate.now(ZoneId.of(db.head().profile.timeZoneID)).toString(), exact = true)!!
        assertEquals(TrackingPlan("portions", suggested.copy(protein = 4.5)), goal.plan)
        assertEquals("the plan sits beside the gram targets", estimate(), goal.targets)
    }

    @Test fun setupBeforeTheCutoffSetsTodaysTargets() {
        // Now is always before this cutoff (two hours of margin for a daylight-saving night), so the waking day is yesterday.
        DayCutoff.hour = LocalTime.now().hour + 2
        val id = TodayFixture.diary(context)
        repository = DiaryRepository(context)
        val db = repository!!.database(id)
        val day = db.startDay(Instant.now(), db.head().revision)
        db.recordWeight(74.0, startNewDay = false)
        assertNotEquals(LocalDate.now().toString(), day.localDate)
        compose.activityRule.scenario.onActivity(app)
        waitFor(hasTestTag("profileSettings"))
        compose.onNodeWithTag("profileSettings").performClick()
        waitForText("Redo setup with Pip")
        compose.onNodeWithText("Redo setup with Pip").performClick()
        toResults()
        next()
        waitForText("Redo setup with Pip")
        compose.onNodeWithContentDescription("Navigate up").performClick()
        waitForText(NumberFormat.getIntegerInstance().format(estimate().kcal) + " kcal goal")
        assertEquals(day.id, db.head().activeDayID)
        assertEquals(day.localDate, db.goal(day.localDate, exact = true)?.effectiveLocalDate)
    }

    @Test fun redoFromSettingsIsPrefilled() {
        val id = TodayFixture.diary(context)
        repository = DiaryRepository(context)
        val db = repository!!.database(id)
        val profile = db.head().profile
        db.updateProfile(profile.copy(about = ProfileAbout(170.0, 1990, ProfileAbout.Sex.female, ProfileAbout.Pace.gentle, listOf("Vegan"), "",
            ProfileAbout.Activity.active)), profile)
        db.recordWeight(74.0)
        compose.activityRule.scenario.onActivity(app)
        waitFor(hasTestTag("profileSettings"))
        compose.onNodeWithTag("profileSettings").performClick()
        waitForText("Redo setup with Pip")
        compose.onNodeWithText("Redo setup with Pip").performClick()
        waitFor(heading("Hi, I'm Pip"))
        next()
        waitFor(heading("How tall are you?"))
        compose.onNodeWithTag("onboardingHeight").assertTextContains("170")
        next(); waitFor(heading("What do you weigh?"))
        compose.onNodeWithTag("onboardingWeight").assertTextContains("74.0")
        next(); waitFor(heading("When were you born?"))
        compose.onNodeWithTag("onboardingBirthYear").assertTextContains("1990")
        next(); waitFor(heading("Your sex"))
        compose.onNodeWithTag("onboardingSex-female").assertIsDisplayed()
        compose.onNodeWithTag("onboardingSex-female").performClick()
        waitFor(heading("What's your goal weight?")); next()
        waitFor(heading("How active, and how fast?"))
        compose.onNodeWithTag("onboardingActivity-active").assertIsSelected()
    }

    @Test fun stepSurvivesActivityRecreation() {
        launchApp()
        waitFor(heading("Hi, I'm Pip"))
        next()
        waitFor(heading("How tall are you?"))
        compose.onNodeWithTag("onboardingHeight").performTextReplacement("181")
        compose.activityRule.scenario.recreate()
        compose.activityRule.scenario.onActivity(app)
        waitFor(heading("How tall are you?"))
        compose.onNodeWithTag("onboardingHeight").assertTextContains("181")
    }

    @Test fun targetsAtLeast48dpAtFontScale2() {
        host(fontScale = 2f)
        waitFor(heading("Hi, I'm Pip"))
        assertTargets()
        next()
        waitFor(heading("How tall are you?"))
        assertTargets()
        next(); waitFor(heading("What do you weigh?"))
        assertTargets()
        next(); waitFor(heading("When were you born?")); next(); waitFor(heading("Your sex"))
        assertTargets()
    }

    private fun assertTargets() {
        compose.waitForIdle()
        val min = with(compose.density) { 48.dp.toPx() } - 0.5f
        compose.onAllNodes(hasClickAction() and SemanticsMatcher("not disabled") { SemanticsProperties.Disabled !in it.config })
            .fetchSemanticsNodes().forEach { node ->
                assertTrue("${node.config} is ${node.touchBoundsInRoot}", node.touchBoundsInRoot.height >= min && node.touchBoundsInRoot.width >= min)
            }
    }
}

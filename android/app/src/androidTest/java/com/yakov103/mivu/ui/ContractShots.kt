package com.yakov103.mivu.ui

import android.content.Context
import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.Canvas
import androidx.core.view.drawToBitmap
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.printToString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Density
import androidx.lifecycle.SavedStateHandle
import androidx.test.platform.app.InstrumentationRegistry
import com.yakov103.mivu.R
import com.yakov103.mivu.analysis.AvailableModel
import com.yakov103.mivu.coach.CoachWrite
import com.yakov103.mivu.connection.AccountState
import com.yakov103.mivu.connection.ConnectionState
import com.yakov103.mivu.connection.ModelNotice
import com.yakov103.mivu.diary.CoachCaptureContext
import com.yakov103.mivu.diary.CoachClarification
import com.yakov103.mivu.diary.CoachQuestion
import com.yakov103.mivu.diary.CoachSubmissionPayload
import com.yakov103.mivu.diary.CoachTurn
import com.yakov103.mivu.diary.CoachTurnState
import com.yakov103.mivu.diary.DiaryMeal
import com.yakov103.mivu.diary.DayReview
import com.yakov103.mivu.diary.DiaryRepository
import com.yakov103.mivu.diary.FoodItem
import com.yakov103.mivu.diary.GoalRecord
import com.yakov103.mivu.diary.MealSubmission
import com.yakov103.mivu.diary.MealTimePrecision
import com.yakov103.mivu.diary.NutritionProvenance
import com.yakov103.mivu.diary.NutritionValues
import com.yakov103.mivu.diary.SubmissionState
import com.yakov103.mivu.diary.WorkoutBurnSource
import com.yakov103.mivu.diary.WorkoutKind
import com.yakov103.mivu.diary.WorkoutSession
import com.yakov103.mivu.diary.applyCoachWrites
import com.yakov103.mivu.diary.captureCoachSubmission
import com.yakov103.mivu.diary.failCoachTurn
import com.yakov103.mivu.diary.finishCoachTurn
import com.yakov103.mivu.diary.startDay
import com.yakov103.mivu.ui.coach.CoachModelMenu
import com.yakov103.mivu.ui.coach.CoachScreen
import com.yakov103.mivu.ui.coach.CoachViewModel
import com.yakov103.mivu.ui.meal.MealDetailScreen
import com.yakov103.mivu.ui.meal.MealDetailViewModel
import com.yakov103.mivu.ui.progress.WorkoutDetailScreen
import com.yakov103.mivu.ui.progress.WorkoutDetailViewModel
import com.yakov103.mivu.ui.theme.MivuTheme
import com.yakov103.mivu.ui.today.FixtureSeed
import com.yakov103.mivu.ui.today.TodayFixture
import java.io.File
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.temporal.ChronoUnit
import java.util.UUID
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.After
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test

/**
 * UX-review screenshots of the Coach contract port, written to the app's `files/shots`. Synthetic data only. Excluded from
 * `connectedDebugAndroidTest`; run it by hand with `am instrument -e class ... -e shots 1`.
 */
@FixtureSeed // the suite excludes it (notAnnotation), like the other screenshot seeds
@OptIn(ExperimentalMaterial3Api::class)
class ContractShots {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()
    private val context: Context = InstrumentationRegistry.getInstrumentation().targetContext
    private lateinit var repository: DiaryRepository
    private lateinit var profileID: UUID
    private val now = Instant.now().truncatedTo(ChronoUnit.SECONDS)
    private val today = LocalDate.now(ZoneId.systemDefault()).toString()
    private val catalog = listOf(AvailableModel("sol", "GPT-6.2 Sol"), AvailableModel("astra", "GPT-6.2 Astra"), AvailableModel("go", "GPT-6.2 Go"))
    private val connected = ConnectionState(account = AccountState.connected, registrationID = "synthetic", models = catalog, selectedModel = "sol",
        consented = true, planWelcomeSeen = true)

    @Before fun open() {
        assumeTrue(InstrumentationRegistry.getArguments().getString("shots") != null)
        TodayFixture.wipe(context)
        profileID = TodayFixture.diary(context)
        repository = DiaryRepository(context)
        db().startDay(now.minus(6, ChronoUnit.HOURS), db().head().revision)
    }

    @After fun close() {
        if (::repository.isInitialized) { db().close(); TodayFixture.wipe(context) }
    }

    private fun db() = repository.database(profileID)

    // ---- hosting and saving
    private fun host(dark: Boolean = false, scale: Float = 1f, content: @Composable () -> Unit) = compose.setContent {
        val configuration = Configuration(LocalConfiguration.current).apply {
            uiMode = (uiMode and Configuration.UI_MODE_NIGHT_MASK.inv()) or if (dark) Configuration.UI_MODE_NIGHT_YES else Configuration.UI_MODE_NIGHT_NO
        }
        CompositionLocalProvider(LocalConfiguration provides configuration, LocalDensity provides Density(LocalDensity.current.density, scale)) {
            // The page colour the app's root Surface gives every screen.
            MivuTheme { androidx.compose.material3.Surface(color = androidx.compose.material3.MaterialTheme.colorScheme.background) { content() } }
        }
    }

    private fun save(name: String, bitmap: Bitmap) {
        val dir = File(context.filesDir, "shots").apply { mkdirs() }
        File(dir, "$name.png").outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    /** The composed content only. */
    private fun shot(name: String) {
        compose.waitForIdle()
        save(name, compose.onRoot().captureToImage().asAndroidBitmap())
    }

    /**
     * The root with a popup or dialog drawn over it: separate windows are not part of the root's image, so the overlay's own
     * image is composited under [anchor] (a menu) or centred on a dimmed root (a dialog).
     */
    private fun overlayShot(name: String, overlay: SemanticsNodeInteraction, anchor: SemanticsNodeInteraction? = null) {
        compose.waitForIdle()
        lateinit var base: Bitmap
        // A popup or dialog is its own window; the test library's capture needs UiAutomation, so draw its view directly.
        lateinit var top: Bitmap
        val overlayView = overlay.fetchSemanticsNode().root as android.view.View
        val rootView = compose.onAllNodes(isRoot())[0].fetchSemanticsNode().root as android.view.View
        compose.runOnUiThread { top = overlayView.drawToBitmap(); base = rootView.drawToBitmap() }
        val canvas = Canvas(base)
        if (anchor != null) {
            val box = anchor.fetchSemanticsNode().boundsInRoot
            canvas.drawBitmap(top, box.left, box.bottom, null)
        } else {
            canvas.drawColor(0x66000000)
            canvas.drawBitmap(top, (base.width - top.width) / 2f, (base.height - top.height) / 2f, null)
        }
        save(name, base)
    }

    private fun waitForTag(tag: String) = try {
        compose.waitUntil(10_000) { compose.onAllNodesWithTag(tag, useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty() }
    } catch (e: Throwable) {
        throw AssertionError("no $tag in:\n" + compose.onRoot(useUnmergedTree = true).printToString(60), e)
    }
    private fun waitForText(text: String) = compose.waitUntil(10_000) { compose.onAllNodes(hasText(text, substring = true), useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty() }

    // ---- synthetic data
    private fun food(name: String, kcal: Double, provenance: NutritionProvenance = NutritionProvenance.estimate, estimatedBy: String? = null) =
        FoodItem(UUID.randomUUID(), name, 1.0, "serving", NutritionValues(kcal, kcal / 8, kcal / 20, kcal / 30), provenance,
            if (provenance == NutritionProvenance.confirmedLabel) "Read from package label" else "Synthetic", true, emptyMap(), estimatedBy = estimatedBy)

    private fun turn(text: String, at: Instant = now): CoachTurn {
        val h = db().head()
        return db().captureCoachSubmission(CoachSubmissionPayload(UUID.randomUUID(), text, emptyList(),
            CoachCaptureContext(at, h.profile.timeZoneID, h.activeDayID, h.previousDayConfirmedAt, h.activeConversationSegmentID)), h.revision)
    }

    private fun logFood(text: String, at: Instant, title: String?, vararg items: FoodItem): UUID {
        val t = turn(text, at)
        val mealID = db().applyCoachWrites(t.id, listOf(CoachWrite.Food(today, items.toList(), null, title = title)), at = at).single().mealID!!
        db().transaction(null) { it.finishCoachTurn(t.id, "Saved.") }
        return mealID
    }

    private fun coach(dark: Boolean = false, scale: Float = 1f, connection: ConnectionState = connected): CoachViewModel {
        val model = CoachViewModel(repository, profileID, drain = {}, connected = MutableStateFlow(true), activity = MutableStateFlow(null), saved = SavedStateHandle(),
            prepare = { com.yakov103.mivu.ui.composer.preparePhoto(context.contentResolver, it, File(context.cacheDir, "coach-shots")) })
        host(dark, scale) { CoachScreen(model, onOpenMeal = {}, onSeeToday = {}, connection = connection) }
        compose.waitUntil(10_000) { model.timeline.value.loaded }
        return model
    }

    // ---- 0. a failed reply, and photos waiting in the field
    private fun failed(reason: String, dark: Boolean, scale: Float, name: String) {
        val t = turn("Two eggs, rye toast and a coffee", now.minus(5, ChronoUnit.MINUTES))
        db().transaction(null) { it.failCoachTurn(t.id, CoachTurnState.needsRetry, needsDayChoice = false, failureReason = reason) }
        coach(dark, scale); waitForText("Try again"); shot(name)
    }
    @Test fun busyLight() = failed("ResponsesClient.Failure.Http(503)", false, 1f, "busy-light")
    @Test fun busyDarkFont2() = failed("ResponsesClient.Failure.Http(503)", true, 2f, "busy-dark-font2")
    @Test fun usageLimitLight() = failed("ResponsesClient.Failure.QuotaReached", false, 1f, "usage-limit-light")
    private fun tiles(dark: Boolean, scale: Float, name: String) {
        val model = coach(dark, scale)
        val plate = File(context.cacheDir, "shot-plate.jpg").apply { writeBytes(TodayFixture.plateJpeg()) }
        compose.runOnUiThread { model.importPhotos(List(3) { android.net.Uri.fromFile(plate) }) }
        compose.waitUntil(10_000) { model.draft.value.photos.size == 3 }
        Thread.sleep(700) // the thumbnails decode off the main thread
        shot(name)
    }
    @Test fun tilesLight() = tiles(false, 1f, "photo-tiles-light")
    @Test fun tilesDark() = tiles(true, 1f, "photo-tiles-dark")
    @Test fun tilesFont2() = tiles(false, 2f, "photo-tiles-font2")

    // ---- 0b. quick prompts, the reply tip and the model notice
    private fun prompts(dark: Boolean, scale: Float, name: String) {
        logFood("Oatmeal with banana", now.minus(3, ChronoUnit.HOURS), "Oatmeal with banana", food("Oatmeal", 310.0))
        coach(dark, scale); waitForTag("coachQuickPrompts"); shot(name)
    }
    @Test fun promptsLight() = prompts(false, 1f, "prompts-light")
    @Test fun promptsDark() = prompts(true, 1f, "prompts-dark")
    @Test fun promptsFont2() = prompts(false, 2f, "prompts-font2")
    @Test fun promptsEmptyDay() { coach(); waitForTag("coachQuickPrompts"); shot("prompts-empty-day") }
    @Test fun promptsCollapsed() {
        coach(); waitForTag("coachSuggestionsToggle")
        compose.onNodeWithTag("coachSuggestionsToggle").performClick(); Thread.sleep(500); shot("prompts-collapsed")
        compose.onNodeWithTag("coachSuggestionsToggle").performClick()
    }
    private fun notice(kind: ModelNotice.Kind, dark: Boolean, scale: Float, name: String) {
        coach(dark, scale, connected.copy(modelNotice = ModelNotice(kind, "GPT-6.1 Sol", "GPT-6.2 Sol", "sol".takeIf { kind != ModelNotice.Kind.Reanswering })))
        waitForTag("modelNotice"); shot(name)
    }
    @Test fun noticeChanged() = notice(ModelNotice.Kind.Changed, false, 1f, "notice-changed-light")
    @Test fun noticeUpgradedDark() = notice(ModelNotice.Kind.Upgraded, true, 1f, "notice-upgraded-dark")
    @Test fun noticeUpgradedFont2() = notice(ModelNotice.Kind.Upgraded, false, 2f, "notice-upgraded-font2")
    @Test fun noticeReanswering() = notice(ModelNotice.Kind.Reanswering, false, 1f, "notice-reanswering-light")

    // ---- 0c. days to skip
    private fun days(dark: Boolean, scale: Float, name: String, outcome: Boolean = false, undone: Boolean? = null) {
        val open = LocalDate.now(ZoneId.systemDefault())
        val days = (12 downTo 1).map { DayReview.Day(open.minusDays(it.toLong()).toString(), if (it > 5) 1 + it % 2 else 0, if (it > 5) 180.0 + 60 * it else null) }
        val done = DayReview.Outcome(days.drop(1).map { it.localDate }, listOf(days[0].localDate), averageBefore = 1_412.0, averageAfter = 1_986.0)
        val t = turn("Show me the days I missed or only half logged, so I can skip them.")
        db().transaction(null) { it.finishCoachTurn(t.id, "In the last 2 weeks, 12 days have little or nothing logged. Untick any that were real.",
            dayReview = DayReview(days.first().localDate, days.last().localDate, days, done.takeIf { outcome }, undone)) }
        coach(dark, scale); waitForTag("coachDayReview"); Thread.sleep(500); shot(name)
        if (scale > 1f) { compose.onNodeWithTag(if (outcome) "coachDayReviewUndo" else "coachDayReviewSkip").performScrollTo(); shot("$name-end") }
    }
    @Test fun daysLight() = days(false, 1f, "days-light")
    @Test fun daysDark() = days(true, 1f, "days-dark")
    @Test fun daysFont2() = days(false, 2f, "days-font2")
    @Test fun daysDoneLight() = days(false, 1f, "days-done-light", outcome = true)
    @Test fun daysDoneDark() = days(true, 1f, "days-done-dark", outcome = true)
    @Test fun daysDoneFont2() = days(false, 2f, "days-done-font2", outcome = true)
    @Test fun daysUndone() = days(false, 1f, "days-undone", undone = true)

    // ---- 1. option chips
    private fun seedOptionQuestion() {
        val t = turn("a sandwich and some hummos", now.minus(5, ChronoUnit.MINUTES))
        val sandwich = FoodItem(UUID.randomUUID(), "Chicken sandwich", 1.0, "sandwich", NutritionValues(430.0, 41.0, 28.0, 16.0), NutritionProvenance.estimate, "Synthetic", true, emptyMap())
        db().applyCoachWrites(t.id, listOf(CoachWrite.Food(today, listOf(sandwich), null)), at = now)
        db().transaction(null) {
            it.finishCoachTurn(t.id, "Saved — about **430** kcal.\nWhat is “hummos”?",
                CoachQuestion(CoachClarification.food, emptyList(), t.text, listOf("Hummus", "Tahini dip", "Baba ghanoush")))
        }
    }

    private fun chips(dark: Boolean, scale: Float, name: String) {
        seedOptionQuestion(); coach(dark, scale); waitForTag("coachOptionChip"); shot(name)
    }
    @Test fun optionChipsLight() = chips(false, 1f, "option-chips-light")
    @Test fun optionChipsDark() = chips(true, 1f, "option-chips-dark")
    @Test fun optionChipsFont2() = chips(false, 2f, "option-chips-font2")

    // ---- 2. model menu
    private fun bar(dark: Boolean, scale: Float) = host(dark, scale) {
        Scaffold(topBar = {
            TopAppBar(
                title = {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("Coach", Modifier.semantics { heading() }, style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold)
                        CoachModelMenu(connected, Modifier.weight(1f, fill = false)) {}
                    }
                },
                actions = { IconButton(onClick = {}) { Icon(painterResource(R.drawable.ic_profile), contentDescription = "Profile and settings") } },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.background),
            )
        }) { Box(Modifier.padding(it)) }
    }
    @Test fun modelMenuClosedLight() { bar(false, 1f); shot("model-menu-closed-light") }
    @Test fun modelMenuClosedDark() { bar(true, 1f); shot("model-menu-closed-dark") }
    @Test fun modelMenuClosedFont2() { bar(false, 2f); shot("model-menu-closed-font2") }
    private fun menuOpen(dark: Boolean, name: String) {
        bar(dark, 1f); compose.onNodeWithTag("coachModelMenu").performClick(); waitForTag("coachModelItem")
        overlayShot(name, compose.onAllNodesWithTag("coachModelItem")[0], anchor = compose.onNodeWithTag("coachModelMenu"))
    }
    @Test fun modelMenuOpenLight() = menuOpen(false, "model-menu-open-light")
    @Test fun modelMenuOpenDark() = menuOpen(true, "model-menu-open-dark")

    // ---- 3. Today with titled and untitled meals
    private fun seedMeals() {
        db().transaction(db().head().revision) {
            it.putGoal(GoalRecord(UUID.randomUUID(), "2026-01-01", ZoneId.systemDefault().id, 1, NutritionValues(2000.0, 220.0, 120.0, 70.0), null, false))
        }
        logFood("eggs and toast and tea", now.minus(1, ChronoUnit.HOURS), "Egg breakfast", food("Eggs", 140.0), food("Toast", 160.0), food("Tea", 5.0))
        logFood("rice chicken salad tea", now.minus(3, ChronoUnit.HOURS), null, food("Rice", 240.0), food("Chicken", 320.0), food("Salad", 90.0), food("Tea", 5.0))
        logFood("an apple", now.minus(5, ChronoUnit.HOURS), null, food("Apple", 95.0))
    }
    private fun today(scale: Float) {
        seedMeals()
        host(scale = scale) { MivuApp(repository) }
        waitForTag("todaySummary")
        // Bring the three meals into view: the newest (titled) first, the one-food meal last.
        compose.onNode(hasScrollAction()).performScrollToNode(hasTestTag("mealRow"))
        waitForTag("mealRow")
        if (scale == 1f) compose.onNode(hasScrollAction()).performScrollToNode(hasText("Apple"))
    }
    @Test fun todayMealTitlesLight() { today(1f); shot("today-meal-titles-light") }
    @Test fun todayMealTitlesFont2() { today(2f); shot("today-meal-titles-font2") }

    // ---- 4. meal screen and its delete prompt; 5. label source
    private fun mealScreen(mealID: UUID) {
        val model = MealDetailViewModel(repository, profileID, mealID, sampleMode = false, SavedStateHandle())
        host { MealDetailScreen(model, onBack = {}, onAskPip = {}, onAddFoodManually = {}, onRetryAnalysis = {}) }
        waitForTag("mealActions")
    }
    private fun titledMeal() = logFood("eggs and toast and tea", now.minus(2, ChronoUnit.HOURS), "Egg breakfast", food("Eggs", 140.0), food("Toast", 160.0), food("Tea", 5.0))
    @Test fun mealScreenTitleLight() { mealScreen(titledMeal()); shot("meal-screen-title-light") }
    @Test fun mealDeletePromptLight() {
        mealScreen(titledMeal())
        compose.onNodeWithTag("mealActions").performClick(); compose.onNodeWithTag("deleteMeal").performClick()
        compose.waitUntil(10_000) { compose.onAllNodes(isDialog()).fetchSemanticsNodes().isNotEmpty() }
        overlayShot("meal-delete-prompt-light", compose.onNodeWithTag("confirmDeleteMeal"))
    }

    private fun labelMeal() = logFood("40 g of this granola", now.minus(1, ChronoUnit.HOURS), null,
        food("Oat granola", 180.0, NutritionProvenance.confirmedLabel, estimatedBy = "gpt-synthetic"))
    @Test fun labelSourceCoachLight() { labelMeal(); coach(); waitForText("From package label"); shot("label-source-coach-light") }
    @Test fun labelSourceMealLight() { mealScreen(labelMeal())
        shot("label-source-meal-light") }

    // ---- 6. Health workout
    @Test fun healthWorkoutLight() {
        val health = WorkoutSession(UUID.randomUUID(), db().head().activeDayID!!, now.minus(3, ChronoUnit.HOURS), MealTimePrecision.exact, 1, WorkoutKind.cardio, 42,
            emptyList(), 410.0, WorkoutBurnSource.health, "Garmin Connect")
        db().replaceAll(db().snapshot().let { it.copy(revision = db().head().revision.toInt() + 1, workouts = it.workouts + health) })
        val model = WorkoutDetailViewModel(repository, profileID, health.id)
        host { WorkoutDetailScreen(model, onBack = {}, onEdit = { _, _ -> }, onAskPip = {}) }
        waitForText("Active calories")
        shot("health-workout-light")
    }
}

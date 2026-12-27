package com.yakov103.mivu.ui.coach

import com.yakov103.mivu.R
import kotlinx.coroutines.runBlocking
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.net.Uri
import androidx.activity.ComponentActivity
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.lifecycle.SavedStateHandle
import androidx.test.core.app.ApplicationProvider
import com.yakov103.mivu.coach.CoachActivity
import com.yakov103.mivu.connection.ModelNotice
import com.yakov103.mivu.diary.CoachReply
import com.yakov103.mivu.diary.CoachTurn
import com.yakov103.mivu.diary.DiaryRepository
import com.yakov103.mivu.diary.startDay
import com.yakov103.mivu.pip.CompanionPose
import com.yakov103.mivu.pip.MotionPolicy.Playback
import com.yakov103.mivu.progress.PipNotice
import com.yakov103.mivu.ui.composer.preparePhoto
import com.yakov103.mivu.ui.theme.MivuTheme
import com.yakov103.mivu.ui.today.TodayFixture
import java.io.File
import java.io.IOException
import java.time.Instant
import java.util.UUID
import kotlinx.coroutines.flow.MutableStateFlow
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertHeightIsAtLeast
import com.yakov103.mivu.connection.CoachProvider
import com.yakov103.mivu.connection.ConnectionState
import com.yakov103.mivu.connection.NanoStatus
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.requiredWidth
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assertContentDescriptionEquals
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.text.TextLayoutResult
import com.yakov103.mivu.diary.CoachCaptureContext
import com.yakov103.mivu.diary.CoachSubmissionPayload
import com.yakov103.mivu.diary.CoachTurnState
import com.yakov103.mivu.diary.FoodItem
import com.yakov103.mivu.diary.GoalRecord
import com.yakov103.mivu.diary.ManualNutritionDayChoice
import com.yakov103.mivu.diary.ManualNutritionOperation
import com.yakov103.mivu.diary.ManualNutritionPayload
import com.yakov103.mivu.diary.MealTimePrecision
import com.yakov103.mivu.diary.NutritionProvenance
import com.yakov103.mivu.diary.NutritionValues
import com.yakov103.mivu.diary.captureCoachSubmission
import com.yakov103.mivu.diary.failCoachTurn
import com.yakov103.mivu.diary.prepareManualNutritionTarget
import com.yakov103.mivu.diary.saveManualNutrition
import java.time.ZoneId
import java.time.temporal.ChronoUnit
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test

/** Synthetic diaries only; drain is a counter, so no inference runs. */
class CoachComposerTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()
    private val context: Context = ApplicationProvider.getApplicationContext()
    private lateinit var repository: DiaryRepository
    private lateinit var profileID: UUID
    private var drains = 0
    private val connected = MutableStateFlow(false)
    private var connection by mutableStateOf(ConnectionState())
    private var agreed = 0
    private var connects = 0
    private var seeToday = 0
    private val reported = mutableListOf<CoachTurnState>()
    private val activity = MutableStateFlow<Pair<UUID, CoachActivity>?>(null)
    private lateinit var model: CoachViewModel
    private val folder get() = File(context.cacheDir, "coach-test")

    @Before fun open() {
        TodayFixture.wipe(context)
        profileID = TodayFixture.diary(context)
        repository = DiaryRepository(context)
        db().startDay(Instant.now(), db().head().revision)
    }

    @After fun close() {
        CoachViewModel.afterCaptureForTest = null
        CoachViewModel.beforeCaptureForTest = null
        db().close()
        folder.deleteRecursively()
        TodayFixture.wipe(context)
    }

    private fun db() = repository.database(profileID)

    private fun model(saved: SavedStateHandle = SavedStateHandle()) = CoachViewModel(repository, profileID, drain = { drains++ },
        connected = connected, activity = activity, saved = saved,
        prepare = { preparePhoto(context.contentResolver, it, folder) })

    private var retaking: String? = null
    private var cameraOpened = 0
    private var onUndo = {}

    private fun launch(fontScale: Float? = null, saved: SavedStateHandle = SavedStateHandle(), hasCamera: Boolean = true, width: Int? = null) {
        model = model(saved)
        compose.setContent {
            val density = LocalDensity.current
            CompositionLocalProvider(LocalDensity provides Density(density.density, fontScale ?: density.fontScale)) {
                MivuTheme {
                    Box(if (width != null) Modifier.requiredWidth(width.dp) else Modifier) {
                        CoachScreen(model, onOpenMeal = {}, onSeeToday = { seeToday++ }, onOpenCamera = { retaking = it; cameraOpened++ },
                            hasCamera = hasCamera, connection = connection, onAgree = { agreed++ }, onConnect = { connects++ },
                            onReportProblem = { reported += it }, onUndoModel = { onUndo() },
                            onDismissModelNotice = { connection = connection.copy(modelNotice = null) })
                    }
                }
            }
        }
        compose.waitUntil(10_000) { model.timeline.value.loaded }
    }

    private fun turns(): List<CoachTurn> = db().coachTurnsWithoutPhotos()

    private fun waitForText(text: String) =
        compose.waitUntil(10_000) { compose.onAllNodes(hasText(text, substring = true), useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty() }

    private fun waitForPhotos(count: Int) = compose.waitUntil(10_000) {
        compose.onAllNodesWithContentDescription("Remove photo", substring = true).fetchSemanticsNodes().size == count
    }

    private fun type(text: String) = compose.onNodeWithTag("coachInput").performTextReplacement(text)

    /** By action, not by touch: the keyboard [type] opens slides the button away whenever it arrives, and a touch can miss it. */
    private fun send() = compose.onNodeWithContentDescription("Send").assertIsEnabled().performSemanticsAction(SemanticsActions.OnClick)

    @Test fun sendSavesTurnAndClearsDraft() {
        launch()
        type("Synthetic toast")
        send()
        compose.waitUntil(10_000) { turns().size == 1 && model.draft.value.text.isEmpty() }
        assertEquals("Synthetic toast", turns().single().text)
        compose.waitUntil(10_000) { drains > 0 }
        compose.onNodeWithContentDescription("Speak your meal").assertIsDisplayed()
    }

    @Test fun tellSavesItsOwnMessageAndKeepsTheComposerDraft() {
        launch()
        type("Unsent draft")
        val id = UUID.randomUUID()
        assertTrue(runBlocking { model.tell("two eggs and toast", id) })
        assertEquals("two eggs and toast", turns().single().text)
        assertEquals("Unsent draft", model.draft.value.text)
        // The same ID again is the same message, never a second one.
        runBlocking { model.tell("two eggs and toast", id) }
        assertEquals(1, turns().size)
        assertEquals("Unsent draft", model.draft.value.text)
    }

    @Test fun uncertainSaveReconcilesWithoutDuplicate() {
        launch()
        var thrown = false
        CoachViewModel.afterCaptureForTest = { if (!thrown) { thrown = true; throw IOException("synthetic lost acknowledgement") } }
        type("Synthetic soup")
        send()
        compose.waitUntil(10_000) { thrown && model.draft.value.text.isEmpty() }
        assertEquals(1, turns().size)
        assertNull(model.message.value)
    }

    @Test fun micWhenEmptySendWhenText() {
        launch()
        compose.onNodeWithContentDescription("Speak your meal").assertIsDisplayed()
        compose.onNodeWithContentDescription("Send").assertDoesNotExist()
        type("Synthetic tea")
        compose.onNodeWithContentDescription("Send").assertIsDisplayed()
        compose.onNodeWithContentDescription("Speak your meal").assertDoesNotExist()
    }

    private fun png(name: String) = File(context.cacheDir, name).apply {
        val bitmap = Bitmap.createBitmap(64, 64, Bitmap.Config.ARGB_8888)
        Canvas(bitmap).drawColor(Color.rgb(196, 48, 43))
        outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    @Test fun importAddsUpToEightAndRemoves() {
        launch()
        val picked = (1..9).map { png("synthetic-coach-$it.png") }
        try {
            // The field's camera opens the camera, which hosts the Photo Picker (CoachCameraTest); here the model imports directly.
            compose.runOnUiThread { model.importPhotos(picked.map(Uri::fromFile)) }
            waitForPhotos(8)
        } finally {
            picked.forEach { it.delete() }
        }
        compose.onNodeWithText("Add a note or send").assertIsDisplayed()
        waitForText("Photo 9 was not added: a meal holds up to 8 photos.")
        assertEquals(8, compose.onAllNodesWithContentDescription("Remove photo", substring = true).fetchSemanticsNodes().size)
        compose.onNodeWithContentDescription("Send").assertIsDisplayed() // photos alone can be sent
        compose.onNodeWithContentDescription("Remove photo 1").performClick()
        waitForPhotos(7)
        assertEquals(7, model.draft.value.photos.size)
    }

    /** Signed out at the largest text, where Pip's connection offer alone fills the screen. */
    @Test fun waitingPhotosNeverPushTheNoteOrCameraOffScreen() {
        launch(fontScale = 2f)
        importTwo()
        compose.onNodeWithTag("coachInput").assertIsDisplayed()
        compose.onNodeWithContentDescription("Add photos").assertIsDisplayed()
        compose.onNodeWithContentDescription("Remove photo 1").performClick()
        waitForPhotos(1)
        compose.onNodeWithContentDescription("Remove photo 1").performClick()
        compose.waitUntil(5_000) { compose.onAllNodesWithTag("coachPipLine").fetchSemanticsNodes().isNotEmpty() } // the offer returns
    }

    private fun importTwo(): List<String> {
        val picked = (1..2).map { png("synthetic-retake-$it.png") }
        try {
            compose.runOnUiThread { model.importPhotos(picked.map(Uri::fromFile)) }
            waitForPhotos(2)
        } finally {
            picked.forEach { it.delete() }
        }
        return model.draft.value.photos
    }

    @Test fun retakeReplacesPhotoInPlace() {
        launch()
        val (first, second) = importTwo()
        compose.onNodeWithContentDescription("Retake photo 1").performClick()
        assertEquals(first, retaking)
        val shot = png("synthetic-retake-shot.png")
        compose.runOnUiThread { model.retakePhoto(first, shot) }
        compose.waitUntil(10_000) { model.draft.value.photos.first() != first }
        assertEquals(2, model.draft.value.photos.size)
        assertEquals(second, model.draft.value.photos[1])
        assertFalse(File(first).exists())
        assertFalse(shot.exists()) // the raw shot is prepared, then deleted
        assertNull(model.message.value)
    }

    @Test fun failedRetakeKeepsOldPhoto() {
        launch()
        val photos = importTwo()
        val broken = File(context.cacheDir, "synthetic-broken.jpg").apply { writeText("not an image") }
        compose.runOnUiThread { model.retakePhoto(photos[0], broken) }
        compose.waitUntil(10_000) { model.message.value == context.getString(R.string.camera_photo_not_taken) && !broken.exists() }
        assertEquals(photos, model.draft.value.photos)
        assertTrue(File(photos[0]).exists())
    }

    @Test fun noCameraHidesCameraAndRetake() {
        launch(hasCamera = false)
        importTwo()
        compose.onNodeWithContentDescription("Add photos").assertDoesNotExist()
        compose.onNodeWithContentDescription("Retake photo 1").assertDoesNotExist()
        compose.onNodeWithContentDescription("Choose photos").assertIsDisplayed()
        compose.onNodeWithContentDescription("Remove photo 1").assertIsDisplayed()
    }

    @Test fun failedSendThenRemovedPhotoStillSendsOnce() {
        launch()
        val picked = (1..2).map { png("synthetic-retry-$it.png") }
        try {
            compose.runOnUiThread { model.importPhotos(picked.map(Uri::fromFile)) }
            waitForPhotos(2)
        } finally {
            picked.forEach { it.delete() }
        }
        var failed = false
        CoachViewModel.beforeCaptureForTest = { if (!failed) { failed = true; throw IOException("synthetic write failure") } }
        send()
        compose.waitUntil(10_000) { failed && model.message.value != null && !model.sending.value }
        assertTrue(turns().isEmpty())
        compose.onNodeWithContentDescription("Remove photo 1").performClick()
        compose.waitUntil(5_000) { model.draft.value.photos.size == 1 }
        send()
        compose.waitUntil(10_000) { turns().size == 1 && model.draft.value.photos.isEmpty() && model.message.value == null }
        assertEquals(1, db().coachTurn(turns().single().id)!!.photos.size)
    }

    @Test fun committedSendWithClearedCacheCountsAsSent() {
        launch()
        val picked = png("synthetic-cleared.png")
        try {
            compose.runOnUiThread { model.importPhotos(listOf(Uri.fromFile(picked))) }
            waitForPhotos(1)
        } finally {
            picked.delete()
        }
        type("Synthetic stew")
        var lost = false
        // The capture commits, then the acknowledgement is lost and the cache is cleared, so the reconcile cannot run.
        CoachViewModel.afterCaptureForTest = {
            if (!lost) { lost = true; model.draft.value.photos.forEach { File(it).delete() }; throw IOException("synthetic lost acknowledgement") }
        }
        send()
        compose.waitUntil(10_000) { lost && model.message.value != null && !model.sending.value }
        assertEquals(1, turns().size)
        send()
        compose.waitUntil(10_000) { model.draft.value.text.isEmpty() && !model.sending.value }
        assertEquals(1, turns().size)
        assertTrue(model.draft.value.photos.isEmpty())
        assertNull(model.message.value)
    }

    @Test fun fieldClampsToTheSendableLength() {
        launch()
        type("a".repeat(20_001))
        compose.waitUntil(5_000) { model.draft.value.text.length == 20_000 }
        val shown = compose.onNodeWithTag("coachInput").fetchSemanticsNode().config[SemanticsProperties.EditableText].text
        assertEquals(20_000, shown.length)
    }

    @Test fun fillChipsWriteTheDraftAndSendNothing() {
        launch()
        waitForText("Log weight…")
        compose.onNodeWithTag("coachQuickPrompt-log.weight").assertHeightIsAtLeast(48.dp).performClick()
        compose.waitUntil(5_000) { model.draft.value.text == "My weight this morning is " }
        assertTrue(turns().isEmpty())
        compose.waitUntil(5_000) { compose.onAllNodesWithTag("coachQuickPrompt-log.weight").fetchSemanticsNodes().isEmpty() } // chips leave once a draft starts
    }

    @Test fun whatToOrderAsksBesideTheCamera() {
        launch()
        waitForTag("coachQuickPrompt-ask.order")
        compose.onNodeWithTag("coachQuickPrompt-ask.order").performScrollTo().performClick()
        assertEquals(1, cameraOpened)
        assertEquals("What should I order?", model.draft.value.text)
        assertTrue(turns().isEmpty())
    }

    @Test fun suggestionsCollapseHideAndComeBackFromSettings() {
        launch()
        waitForText("Log weight…")
        compose.onNodeWithContentDescription("Hide suggestions").performClick()
        compose.waitUntil(5_000) { compose.onAllNodesWithTag("coachQuickPrompt-log.weight").fetchSemanticsNodes().isEmpty() }
        compose.onNodeWithContentDescription("Show suggestions").performClick()
        waitForText("Log weight…")
        compose.onNodeWithTag("coachQuickPrompt-log.weight").performTouchInput { longClick() }
        waitForText("Hide this suggestion")
        compose.onNodeWithText("Hide this suggestion").performClick()
        compose.waitUntil(5_000) { compose.onAllNodesWithTag("coachQuickPrompt-log.weight").fetchSemanticsNodes().isEmpty() }
        val kept = CoachPreferences(repository.preferences)
        assertEquals(setOf("log.weight"), kept.hidden)
        kept.enableSuggestions(false)
        kept.enableSuggestions(true)
        assertTrue(CoachPreferences(repository.preferences).hidden.isEmpty())
    }

    @Test fun relogChipQuotesTheSavedMeal() {
        launch()
        val mealID = UUID.randomUUID()
        compose.runOnUiThread { model.relog("For lunch I had rice 1 cup", CoachReply(CoachReply.Target.Meal(mealID), "Same lunch · 200 kcal")) }
        compose.waitUntil(5_000) { model.draft.value.reply?.target == CoachReply.Target.Meal(mealID) }
        send()
        compose.waitUntil(10_000) { turns().size == 1 }
        assertEquals("For lunch I had rice 1 cup", turns().single().text)
        assertEquals(CoachReply.Target.Meal(mealID), turns().single().submissionManifest?.reply?.target)
    }

    @Test fun modelNoticeOffersUndoAndLeavesWithTheNextMessage() {
        var undone = 0
        connection = ConnectionState(modelNotice = ModelNotice(ModelNotice.Kind.Upgraded, "GPT-6.1 Sol", "GPT-6.2 Sol", "sol-1"))
        onUndo = { undone++ }
        launch()
        waitForText("Now using GPT-6.2\u00A0Sol (was GPT-6.1\u00A0Sol)")
        compose.onNodeWithTag("modelNoticeUndo").assertHeightIsAtLeast(48.dp).performClick()
        assertEquals(1, undone)
        type("Synthetic toast")
        compose.onNodeWithContentDescription("Send").assertIsEnabled()
        // The save starts and ends between two frames, as on a busy phone: the screen never sees `sending`.
        compose.mainClock.autoAdvance = false
        send()
        compose.waitUntil(10_000) { turns().size == 1 && !model.sending.value }
        compose.mainClock.autoAdvance = true
        compose.waitUntil(10_000) { compose.onAllNodesWithTag("modelNotice").fetchSemanticsNodes().isEmpty() }
    }

    @Test fun replyTipCountsOnlyVisitsItWasReadAndStopsAfterAReply() {
        val prefs = repository.preferences
        fun visit() = ReplyTip(prefs).apply { offer() }
        assertTrue(visit().showing) // passed through: not counted
        repeat(3) { visit().seen() }
        assertFalse(visit().showing)
        prefs.edit().remove("coachReplyTipLeft").commit()
        val tip = visit()
        tip.replied()
        assertFalse(tip.showing)
        assertFalse(visit().showing)
    }

    @Test fun askPipFromFoodQuotesAndPrefills() {
        launch()
        val mealID = UUID.randomUUID()
        val itemID = UUID.randomUUID()
        compose.runOnUiThread {
            val (reply, draft) = AskPip.Food(mealID, itemID, "Synthetic honey", "2026-10-24").handoff(context.resources)
            assertTrue(model.startReply(reply, draft))
        }
        waitForText("From Diary")
        compose.onNodeWithText("Synthetic honey").assertIsDisplayed()
        assertEquals("About the Synthetic honey from Sat, Oct 24: ", model.draft.value.text)
        assertEquals(CoachReply(CoachReply.Target.Item(mealID, itemID), "Synthetic honey"), model.draft.value.reply)
        compose.onNodeWithContentDescription("Cancel reply").assertIsDisplayed()
    }

    @Test fun askPipKeepsDraftInProgress() {
        launch()
        type("Synthetic lunch")
        compose.runOnUiThread {
            val (reply, draft) = AskPip.Meal(UUID.randomUUID(), "Synthetic meal").handoff(context.resources)
            assertFalse(model.startReply(reply, draft))
        }
        assertEquals("Synthetic lunch", model.draft.value.text)
        assertNull(model.draft.value.reply)
        compose.onNodeWithText("From Diary").assertDoesNotExist()
    }

    @Test fun cancelReplyRemovesQuote() {
        launch()
        compose.runOnUiThread { model.startReply(AskPip.Day(UUID.randomUUID(), "2026-10-24").handoff(context.resources).first) }
        waitForText("Saturday, Oct 24")
        compose.onNodeWithContentDescription("Cancel reply").performClick()
        compose.waitUntil(5_000) { model.draft.value.reply == null }
        compose.onNodeWithText("From Diary").assertDoesNotExist()
    }

    @Test fun draftSurvivesRecreate() {
        val saved = SavedStateHandle()
        launch(saved = saved)
        type("Synthetic dinner")
        compose.runOnUiThread { model.startReply(AskPip.Meal(UUID.randomUUID(), "Synthetic meal").handoff(context.resources).first) }
        val before = model.draft.value
        // A new model over the same saved state, as after process death.
        val restored = model(saved)
        assertEquals(before, restored.draft.value)
        assertEquals("Synthetic dinner", restored.draft.value.text)
    }

    @Test fun pipPeeksAboveFieldHiddenFromAccessibility() {
        launch()
        compose.waitUntil(30_000) { compose.onAllNodesWithTag("pipCompanion", useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty() }
        val pip = compose.onNodeWithTag("pipCompanion", useUnmergedTree = true)
        val pipBounds = pip.getBoundsInRoot()
        val tray = compose.onNodeWithTag("coachTray").getBoundsInRoot()
        assertTrue("Pip $pipBounds stands just behind the edge of the tray $tray", (pipBounds.bottom - tray.top).value in 0f..4f)
        assertTrue("Pip sits at the tray's left", pipBounds.left < tray.left + 48.dp)
        val node = pip.fetchSemanticsNode()
        assertFalse(SemanticsProperties.ContentDescription in node.config)
        assertFalse(SemanticsProperties.Text in node.config)
    }

    @Test fun sendShowsSubmittedThenSaved() {
        model = model()
        compose.runOnUiThread {
            model.reportPlayback(Playback.Animated)
            model.updateText("Synthetic apple")
            assertTrue(model.send())
        }
        compose.waitUntil(5_000) { model.companion.value.pose == CompanionPose.Submitted }
        compose.waitUntil(10_000) { model.companion.value.pose == CompanionPose.Saved }
        assertEquals(1, turns().size)
    }

    @Test fun largeFontKeepsSendReachable() {
        launch(fontScale = 2f)
        type("Synthetic porridge with a long description of everything in the bowl")
        val send = compose.onNodeWithContentDescription("Send").assertIsDisplayed().getBoundsInRoot()
        val root = compose.onRoot().getBoundsInRoot()
        assertTrue("Send $send fits $root", send.right <= root.right && send.bottom <= root.bottom)
        assertTrue(send.right - send.left >= 48.dp && send.bottom - send.top >= 48.dp)
        send()
        compose.waitUntil(10_000) { turns().size == 1 }
    }

    private val greetings = listOf("Morning!", "Lunch time?", "Snack time?", "Dinner time?", "Hi again!")

    private fun goal(kcal: Double) = db().transaction(db().head().revision) {
        it.putGoal(GoalRecord(UUID.randomUUID(), "2026-01-01", ZoneId.systemDefault().id, 1, NutritionValues(kcal, 220.0, 120.0, 70.0), null, false))
    }

    private fun meal(kcal: Double) {
        val at = Instant.now().truncatedTo(ChronoUnit.SECONDS)
        val item = FoodItem(UUID.randomUUID(), "Synthetic plate", 1.0, "serving", NutritionValues(kcal, 10.0, 10.0, 10.0),
            NutritionProvenance.user, "Entered manually", false, emptyMap())
        db().saveManualNutrition(ManualNutritionPayload(profileID, UUID.randomUUID(), UUID.randomUUID(), ManualNutritionOperation.create,
            db().prepareManualNutritionTarget(ManualNutritionDayChoice.Current, at), at, at, MealTimePrecision.exact, null, listOf(item)),
            db().head().revision)
    }

    private fun failedTurn(): CoachTurn {
        val h = db().head()
        val turn = db().captureCoachSubmission(CoachSubmissionPayload(UUID.randomUUID(), "Synthetic soup", emptyList(),
            CoachCaptureContext(Instant.now().truncatedTo(ChronoUnit.SECONDS), h.profile.timeZoneID, h.activeDayID, h.previousDayConfirmedAt,
                h.activeConversationSegmentID)), h.revision)
        db().transaction(null) { it.failCoachTurn(turn.id, CoachTurnState.needsRetry) }
        return turn
    }

    private fun inBubble(text: String) = compose.onNode(hasText(text) and hasAnyAncestor(hasTestTag("coachPipLine")))

    private fun waitForTag(tag: String) = compose.waitUntil(10_000) { compose.onAllNodesWithTag(tag).fetchSemanticsNodes().isNotEmpty() }

    @Test fun idleBubbleGreetsAndChipOpensToday() {
        connected.value = true
        goal(2100.0)
        launch()
        waitForTag("coachDate")
        val said = greetings.filter { compose.onAllNodes(hasText(it) and hasAnyAncestor(hasTestTag("coachPipLine"))).fetchSemanticsNodes().isNotEmpty() }
        assertEquals(1, said.size)
        compose.onNodeWithTag("coachDate").assert(hasText("Today · 0 / 2,100 kcal"))
            .assertContentDescriptionEquals("Logging to today, 0 of 2,100 kcal").assertHeightIsAtLeast(48.dp)
            .performSemanticsAction(SemanticsActions.OnClick) // as TalkBack, Switch Access and Voice Access activate it
        assertEquals(1, seeToday)
        assertEquals("Opens Today", compose.onNodeWithTag("coachDate").fetchSemanticsNode().config[SemanticsActions.OnClick].label)
    }

    @Test fun bubbleSpansTheComposerWidth() {
        connected.value = true
        goal(2100.0)
        meal(1935.0)
        CoachPreferences(repository.preferences).enableSuggestions(false) // beside the chips he keeps it shorter
        launch(width = 360)
        val text = "Today · 1,935 / 2,100 kcal"
        waitForText(text)
        inBubble("Anything else to log?").assertIsDisplayed()
        val bubble = compose.onNodeWithTag("coachPipLine").getBoundsInRoot()
        val button = compose.onNodeWithContentDescription("Speak your meal").getBoundsInRoot()
        assertTrue("Bubble $bubble passes the button $button", bubble.right > button.left)
        val layouts = mutableListOf<TextLayoutResult>()
        compose.onNode(hasText(text), useUnmergedTree = true).fetchSemanticsNode().config[SemanticsActions.GetTextLayoutResult].action!!(layouts)
        assertEquals(1, layouts.single().lineCount)
    }

    @Test fun typingHidesTheGreeting() {
        connected.value = true
        launch()
        waitForTag("coachPipLine")
        compose.onNodeWithTag("coachInput").performClick()
        compose.waitUntil(5_000) { compose.onAllNodesWithTag("coachPipLine").fetchSemanticsNodes().isEmpty() }
        compose.onNodeWithTag("coachDate").assertIsDisplayed()
    }

    @Test fun needsRetryBubbleOffersTryAgain() {
        connected.value = true
        val turn = failedTurn()
        launch()
        waitForText("That one didn’t go through.")
        // A failed send adds the explanation under Pip's line.
        CoachViewModel.beforeCaptureForTest = { throw IOException("synthetic write failure") }
        type("Synthetic tea")
        send()
        compose.waitUntil(10_000) { model.message.value != null && !model.sending.value }
        inBubble(model.message.value!!).assertIsDisplayed()
        inBubble("That one didn’t go through.").assertIsDisplayed()
        activity.value = turn.id to CoachActivity.thinking
        inBubble("Try again").assertIsNotEnabled()
        activity.value = null
        inBubble("Try again").assertIsEnabled().assertHeightIsAtLeast(48.dp).performClick()
        compose.waitUntil(10_000) { db().coachTurn(turn.id)!!.state == CoachTurnState.captured && drains > 0 }
    }

    @Test fun needsRetryBubbleOffersReportThisProblemOnly() {
        connected.value = true
        failedTurn()
        launch()
        waitForText("That one didn’t go through.")
        inBubble("Report this problem").assertIsDisplayed().assertHeightIsAtLeast(48.dp).performClick()
        assertEquals(listOf(CoachTurnState.needsRetry), reported)
    }

    @Test fun waitingForNetworkIsNotAProblemToReport() {
        connected.value = true
        val h = db().head()
        val turn = db().captureCoachSubmission(CoachSubmissionPayload(UUID.randomUUID(), "Synthetic soup", emptyList(),
            CoachCaptureContext(Instant.now().truncatedTo(ChronoUnit.SECONDS), h.profile.timeZoneID, h.activeDayID, h.previousDayConfirmedAt,
                h.activeConversationSegmentID)), h.revision)
        db().transaction(null) { it.failCoachTurn(turn.id, CoachTurnState.waitingForNetwork) }
        launch()
        waitForText("I’m offline. I’ll pick this up when you’re back.")
        compose.onNodeWithText("Report this problem").assertDoesNotExist()
    }

    @Test fun largeFontHidesOnlyTheGreeting() {
        connected.value = true
        launch(fontScale = 2f)
        waitForTag("coachDate")
        compose.onNodeWithTag("coachPipLine").assertDoesNotExist()
        failedTurn()
        waitForText("That one didn’t go through.")
        inBubble("Try again").assertIsDisplayed()
    }

    @Test fun notConnectedBubbleOffersConnect() {
        launch()
        inBubble("Connect ChatGPT so I can count for you").assertIsDisplayed()
        inBubble("Connect").assertIsDisplayed().assertHeightIsAtLeast(48.dp)
        compose.onNodeWithText("Messages save on this phone.").assertDoesNotExist()
        compose.onNodeWithText("Manage usage").assertDoesNotExist()
    }

    @Test fun bubbleConnectAsksConsentFirst() {
        launch()
        inBubble("Connect").performClick()
        compose.onNodeWithText("Share with OpenAI?").assertIsDisplayed()
        assertEquals(0, connects)
        compose.onNodeWithText("Agree and Continue").performClick()
        compose.waitForIdle()
        assertEquals(1, agreed)
        assertEquals(1, connects)
    }

    @Test fun connectedFootnoteShowsManageUsage() {
        connected.value = true
        launch()
        compose.onNodeWithText("Using ChatGPT plan", substring = true).assertIsDisplayed()
        compose.onNodeWithText("Manage usage").assertIsDisplayed().assertHeightIsAtLeast(48.dp)
        compose.onNodeWithText("Connect ChatGPT for replies").assertDoesNotExist()
    }

    @Test fun onDeviceFootnoteExplainsTheLimits() {
        connected.value = true
        connection = ConnectionState(nano = NanoStatus.available, storedProvider = CoachProvider.onDevice)
        launch()
        compose.onNodeWithText("Gemini Nano on this phone only logs meals and makes simple fixes, with lower accuracy. " +
            "Choose ChatGPT in Settings → Coach AI for more.").assertIsDisplayed()
        compose.onNodeWithText("Using ChatGPT plan", substring = true).assertDoesNotExist()
    }

    @Test fun onDeviceHidesPipOfferChip() {
        connected.value = true
        connection = ConnectionState(nano = NanoStatus.available, storedProvider = CoachProvider.onDevice)
        model = model()
        compose.setContent {
            MivuTheme {
                CoachComposer(model, androidx.compose.runtime.remember { androidx.compose.ui.focus.FocusRequester() },
                    onOpenCamera = {}, hasCamera = false, connection = connection,
                    notice = PipNotice.ProteinShort(short = 9, days = 12))
            }
        }
        compose.waitUntil(10_000) { model.promptDiary.value != null }
        compose.onNodeWithTag("coachPipLine").assertIsDisplayed()
        compose.onNodeWithTag("coachPipOffer").assertDoesNotExist()
    }
}

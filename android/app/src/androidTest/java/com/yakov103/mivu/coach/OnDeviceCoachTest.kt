package com.yakov103.mivu.coach

import android.Manifest
import android.app.NotificationManager
import android.app.job.JobScheduler
import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.platform.app.InstrumentationRegistry
import com.yakov103.mivu.MivuApplication
import com.yakov103.mivu.analysis.LocalFix
import com.yakov103.mivu.analysis.LocalTurn
import com.yakov103.mivu.analysis.NutritionTable
import com.yakov103.mivu.analysis.OnDeviceFailure
import com.yakov103.mivu.analysis.OnDeviceModel
import com.yakov103.mivu.connection.CoachProvider
import com.yakov103.mivu.diary.Bootstrap
import com.yakov103.mivu.diary.CoachCaptureContext
import com.yakov103.mivu.diary.CoachPageRequest
import com.yakov103.mivu.diary.CoachReceiptTarget
import com.yakov103.mivu.diary.CoachReply
import com.yakov103.mivu.diary.CoachSubmissionPayload
import com.yakov103.mivu.diary.CoachTurn
import com.yakov103.mivu.diary.CoachTurnState
import com.yakov103.mivu.diary.CoachUndoState
import com.yakov103.mivu.diary.DiaryDatabase
import com.yakov103.mivu.diary.FoodItem
import com.yakov103.mivu.diary.GoalRecord
import com.yakov103.mivu.diary.NutritionValues
import com.yakov103.mivu.diary.captureCoachSubmission
import com.yakov103.mivu.diary.coachPage
import com.yakov103.mivu.diary.deleteMeal
import com.yakov103.mivu.diary.setGoals
import com.yakov103.mivu.diary.startDay
import com.yakov103.mivu.diary.undoCoachChange
import com.yakov103.mivu.ui.today.TodayFixture
import java.time.Instant
import java.time.temporal.ChronoUnit
import java.util.UUID
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.BeforeClass
import org.junit.Test

/** The real on-device path (OnDeviceInference and the bundled table) with a scripted model; synthetic diary and text only. */
class OnDeviceCoachTest {
    private val app: MivuApplication = ApplicationProvider.getApplicationContext()
    private lateinit var db: DiaryDatabase
    private val model = Fake()

    private class Fake : OnDeviceModel {
        @Volatile var paused = false
        override suspend fun turn(text: String, images: List<ByteArray>): LocalTurn {
            if (paused) throw OnDeviceFailure.Paused
            return when {
                "toast with butter" in text -> LocalTurn(
                    LocalTurn.Intent.log,
                    listOf(
                        LocalTurn.Food("Egg", "egg", 2.0, "pieces", kcal = 140.0, protein = 12.0, fat = 10.0),
                        LocalTurn.Food("Toast", "toast", 2.0, "slice", kcal = 43.0, carbs = 8.0, protein = 2.0, fat = 0.5),
                        LocalTurn.Food("Butter", "butter", 1.0, "tablespoon", kcal = 104.0, fat = 11.5),
                    ),
                )
                "chicken salad and chicken soup" in text -> LocalTurn(
                    LocalTurn.Intent.log,
                    listOf(
                        LocalTurn.Food("Chicken salad", "chicken salad", 1.0, "bowl", kcal = 300.0, protein = 25.0),
                        LocalTurn.Food("Chicken soup", "chicken soup", 1.0, "bowl", kcal = 150.0, protein = 12.0),
                    ),
                )
                "rye bread" in text -> LocalTurn(LocalTurn.Intent.log, listOf(LocalTurn.Food("Rye bread", "bread", 1.0, "slice", kcal = 80.0)))
                "two slices of toast" in text -> LocalTurn(LocalTurn.Intent.log, listOf(LocalTurn.Food("toast", "bread", 2.0, "slice", kcal = 43.0)))
                "two bananas" in text -> LocalTurn(LocalTurn.Intent.log, listOf(LocalTurn.Food("bananas", "banana", 2.0, "piece", kcal = 105.0)))
                "another egg" in text -> LocalTurn(LocalTurn.Intent.log, listOf(LocalTurn.Food("egg", "egg", 1.0, "piece", kcal = 155.0)))
                "one slice" in text -> LocalTurn(LocalTurn.Intent.log, listOf(LocalTurn.Food("pizza slice", "pizza", 1.0, "slice", kcal = 285.0)))
                "only toast" in text -> LocalTurn(LocalTurn.Intent.log, listOf(LocalTurn.Food("Toast", "toast", 2.0, "slice", kcal = 43.0)))
                "banana" in text -> LocalTurn(LocalTurn.Intent.log, listOf(LocalTurn.Food("Banana", "banana", 1.0, "piece", kcal = 105.0, carbs = 27.0)))
                "make it three eggs" in text -> LocalTurn(LocalTurn.Intent.edit, editFood = "eggs", editQuantity = 3.0)
                "delete the butter" in text -> LocalTurn(LocalTurn.Intent.edit, editFood = "butter")
                "delete the chicken" in text -> LocalTurn(LocalTurn.Intent.edit, editFood = "chicken")
                "chicken soup" in text -> LocalTurn(LocalTurn.Intent.edit, listOf(LocalTurn.Food("chicken soup", "chicken soup", 1.0, "bowl", kcal = 150.0)))
                "eggs" in text -> LocalTurn(LocalTurn.Intent.log, listOf(LocalTurn.Food("Eggs", "egg", 2.0, "piece", kcal = 140.0, protein = 12.0, fat = 10.0)))
                "make it 3" in text -> LocalTurn(LocalTurn.Intent.edit, editQuantity = 3.0)
                else -> LocalTurn(LocalTurn.Intent.other)
            }
        }
        @Volatile var match: String? = null // null keeps the model's estimate
        override suspend fun pick(phrase: String, options: List<NutritionTable.Food>) = options.indexOfFirst { it.description == match } + 1
        override suspend fun fix(item: FoodItem, message: String): LocalFix = when {
            "one slice" in message -> LocalFix(LocalFix.Change.total, 1.0, "slice")
            "another egg" in message -> LocalFix(LocalFix.Change.total, 1.0, "egg")
            "quarter" in message -> LocalFix(LocalFix.Change.share, 0.25)
            "2 slices" in message -> LocalFix(LocalFix.Change.total, 2.0, "slice")
            "one teaspoon" in message -> LocalFix(LocalFix.Change.share, 1.0, "teaspoon")
            "three eggs" in message -> LocalFix(LocalFix.Change.total, 3.0, "eggs")
            "make it 3" in message -> LocalFix(LocalFix.Change.total, 3.0, "piece")
            "delete" in message.lowercase() -> LocalFix(LocalFix.Change.remove)
            "rye bread" in message -> LocalFix(LocalFix.Change.differentFood)
            else -> LocalFix(LocalFix.Change.unclear)
        }
    }

    companion object {
        @BeforeClass @JvmStatic fun fresh() {
            val context: Context = ApplicationProvider.getApplicationContext()
            TodayFixture.wipe(context)
            TodayFixture.diary(context)
        }
    }

    @Before fun open() = runBlocking {
        db = app.repository.database((app.repository.bootstrap() as Bootstrap.Ready).profileID)
        if (db.head().activeDayID == null) db.startDay(Instant.now(), db.head().revision)
        app.chatGPT.onDeviceForTest = model
        app.chatGPT.choose(CoachProvider.onDevice)
        app.foregroundForTest = true
        model.match = null
        drain() // turns left by earlier tests finish first
    }

    @After fun close() {
        app.foregroundForTest = null
        app.chatGPT.choose(CoachProvider.chatGPT)
        app.getSharedPreferences("chatgpt", Context.MODE_PRIVATE).edit().remove("aiProvider").commit()
        app.chatGPT.onDeviceForTest = null
        app.getSystemService(JobScheduler::class.java).cancelAll()
    }

    private fun drain(retryWaiting: Boolean = true) = runBlocking { withTimeout(30_000) { app.drainCoach(retryWaiting).join() } }
    private fun stored(id: UUID) = db.read { it.coachTurnWithoutPhotos(id) }!!
    private fun send(text: String, reply: CoachReply? = null): CoachTurn {
        val h = db.head()
        return db.captureCoachSubmission(CoachSubmissionPayload(UUID.randomUUID(), text, emptyList(),
            CoachCaptureContext(Instant.now().truncatedTo(ChronoUnit.SECONDS), h.profile.timeZoneID, h.activeDayID,
                h.previousDayConfirmedAt, h.activeConversationSegmentID), reply = reply), h.revision)
    }

    @Test fun leftoverFractionIsNotTheEatenFraction() {
        val logged = send("only toast")
        drain(false)
        val mealID = stored(logged.id).receipts.single().mealID!!
        val toast = db.read { it.meal(mealID) }!!.items.single()
        send("I left a quarter", CoachReply(CoachReply.Target.Item(mealID, toast.id), "Toast"))
        drain(false)
        assertEquals(1.5, db.read { it.meal(mealID) }!!.items.single().quantity, 0.0)
    }

    @Test fun unquotedReplacementDoesNotLogAnotherFood() {
        send("only toast")
        drain(false)
        val before = db.snapshot().meals
        val edit = send("It was rye bread")
        drain(false)
        assertTrue(stored(edit.id).receipts.isEmpty())
        assertEquals(before, db.snapshot().meals)
    }

    private fun log(text: String, match: String): Pair<UUID, FoodItem> {
        model.match = match
        val turn = send(text)
        drain(false)
        val mealID = stored(turn.id).receipts.single().mealID!!
        return mealID to db.read { it.meal(mealID) }!!.items.single()
    }

    @Test fun everydayFoodsGetAnOrdinaryPortionFromTheBundledTable() {
        assertEquals(146.5, log("two slices of toast", "Bread, white, toasted").second.nutrition.kcal!!, 0.0)
        assertEquals(244.4, log("two bananas", "Banana, raw").second.nutrition.kcal!!, 0.1)
        assertEquals(71.5, log("I ate another egg", "Egg, whole, raw").second.nutrition.kcal!!, 0.1)
    }

    @Test fun onlyAndSkippedAndAnotherSaveTheRightAmountOrNothing() {
        val (mealID, _) = log("two slices of toast", "Bread, white, toasted")
        val count = db.snapshot().meals.size
        fun quantity() = db.read { it.meal(mealID) }!!.items.single().quantity
        val skipped = send("I skipped one slice")
        drain(false)
        assertTrue(stored(skipped.id).assistantText!!.startsWith("I couldn't do that."))
        assertEquals(2.0, quantity(), 0.0)
        send("only one slice")
        drain(false)
        assertEquals(1.0, quantity(), 0.0)
        assertEquals(count, db.snapshot().meals.size)

        val (eggMeal, egg) = log("I ate another egg", "Egg, whole, raw")
        send("I ate another egg", CoachReply(CoachReply.Target.Item(eggMeal, egg.id), "egg"))
        drain(false)
        assertEquals(listOf(2.0), db.read { it.meal(eggMeal) }!!.items.map { it.quantity })
    }

    @Test fun logsAndUndoes() {
        val t = send("Synthetic 2 eggs")
        drain(false)
        val receipt = stored(t.id).also { assertEquals(CoachTurnState.completed, it.state) }.receipts.single()
        val meal = db.read { it.meal(receipt.mealID!!) }!!
        assertEquals(listOf("gemini-nano"), meal.items.map { it.estimatedBy })
        db.undoCoachChange(receipt.operationKey)
        assertNull(db.read { it.meal(meal.id) })
    }

    @Test fun correctsLatest() {
        val logged = send("Synthetic 2 eggs")
        drain(false)
        val mealID = stored(logged.id).receipts.single().mealID!!
        val edit = send("Synthetic make it 3")
        drain(false)
        assertEquals(CoachTurnState.completed, stored(edit.id).state)
        assertEquals(listOf(3.0), db.read { it.meal(mealID) }!!.items.map { it.quantity })
    }

    @Test fun questionGetsTodayTotalsAndAsksForTarget() {
        // Earlier tests in this class share one diary; clear prior meals so today's total is exact.
        db.snapshot().meals.forEach { db.deleteMeal(it.id, db.head().revision) }
        val logged = send("Synthetic 2 eggs")
        drain(false)
        val mealID = stored(logged.id).receipts.single().mealID!!
        val noTarget = send("Calories left?")
        drain(false)
        val doneNoTarget = stored(noTarget.id)
        assertEquals(CoachTurnState.completed, doneNoTarget.state)
        assertTrue(doneNoTarget.receipts.isEmpty())
        val noTargetText = doneNoTarget.assistantText!!
        assertEquals("Today: 140 kcal. Set a calorie target to see how much is left.", noTargetText)

        val day = db.snapshot().days.first { it.id == db.head().activeDayID }
        db.setGoals(GoalRecord(UUID.randomUUID(), day.localDate, day.timeZoneID, 1, NutritionValues(kcal = 1600.0), null, false), null)
        val withTarget = send("Calories left?")
        drain(false)
        assertEquals("Today: 140 of 1,600 kcal, about 1,460 left.", stored(withTarget.id).assistantText)

        db.deleteMeal(mealID, db.head().revision)
        val empty = send("Calories left?")
        drain(false)
        val emptyText = stored(empty.id).assistantText!!
        assertTrue(emptyText, "Goal: 1,600 kcal a day." in emptyText)
    }

    @Test fun askPipAndTypedCorrectionsChangeOnlyTheRightFoodAndUndoWorks() {
        val logged = send("Two eggs and toast with butter")
        drain(false)
        val mealID = stored(logged.id).receipts.single().mealID!!
        val beforeCount = db.snapshot().meals.size
        val initial = db.read { it.meal(mealID) }!!
        val toast = initial.items[1]
        val butter = initial.items[2]

        // Ask Pip on toast: updates toast kcal in place, never logs a second toast.
        val kcalTurn = send("About the Toast from Tue 22 Dec: 2 slices of toast are about 160 kcal",
            CoachReply(CoachReply.Target.Item(mealID, toast.id), "Toast"))
        drain(false)
        assertEquals("Updated Toast: 43 → 160 kcal.", stored(kcalTurn.id).assistantText)
        assertEquals(beforeCount, db.snapshot().meals.size)
        val afterToast = db.read { it.meal(mealID) }!!
        assertEquals(listOf("Egg", "Toast", "Butter"), afterToast.items.map { it.name })
        assertEquals(160.0, afterToast.items[1].nutrition.kcal!!, 0.0)
        assertEquals(2.0, afterToast.items[1].quantity, 0.0)

        // Ask Pip on butter: converts 1 tablespoon -> 1 teaspoon.
        val butterTurn = send("About the Butter from Tue 22 Dec: it was only one teaspoon",
            CoachReply(CoachReply.Target.Item(mealID, butter.id), "Butter"))
        drain(false)
        assertEquals("Updated Butter to 1 teaspoon.", stored(butterTurn.id).assistantText)
        val afterButter = db.read { it.meal(mealID) }!!
        assertEquals("teaspoon", afterButter.items[2].unit)
        assertEquals(104.0 / 3.0, afterButter.items[2].nutrition.kcal!!, 0.05)

        // Typed correction: make it three eggs.
        val eggsTurn = send("make it three eggs")
        drain(false)
        assertEquals("Updated Egg to 3 pieces.", stored(eggsTurn.id).assistantText)
        assertEquals(3.0, db.read { it.meal(mealID) }!!.items[0].quantity, 0.0)

        // Typed removal: delete the butter; card still resolves to the meal and Undo restores it.
        val removeTurn = send("delete the butter")
        drain(false)
        val removedDone = stored(removeTurn.id)
        assertEquals("Removed Butter.", removedDone.assistantText)
        assertEquals(listOf("Egg", "Toast"), db.read { it.meal(mealID) }!!.items.map { it.name })
        val receiptKey = removedDone.receipts.single().operationKey
        val exchange = db.coachPage(CoachPageRequest.Latest).exchanges.single { it.turn.id == removeTurn.id }
        assertTrue(exchange.targets[receiptKey] is CoachReceiptTarget.Meal)
        assertEquals(CoachUndoState.Available, exchange.undo[receiptKey])
        db.undoCoachChange(receiptKey)
        assertEquals(listOf("Egg", "Toast", "Butter"), db.read { it.meal(mealID) }!!.items.map { it.name })
    }

    @Test fun ambiguousAndEarlierCorrectionsDeclineWithoutChangingDiary() {
        val lunch = send("chicken salad and chicken soup")
        drain(false)
        val lunchID = stored(lunch.id).receipts.single().mealID!!
        val saladID = db.read { it.meal(lunchID) }!!.items[0].id
        val snapshotBefore = db.read { it.meal(lunchID) }!!.items

        val ambiguous = send("delete the chicken")
        drain(false)
        assertTrue(stored(ambiguous.id).receipts.isEmpty())
        assertTrue(stored(ambiguous.id).assistantText!!.startsWith("I couldn't do that."))
        assertEquals(snapshotBefore, db.read { it.meal(lunchID) }!!.items)

        val differentFood = send("it was rye bread", CoachReply(CoachReply.Target.Item(lunchID, saladID), "Chicken salad"))
        drain(false)
        assertTrue(stored(differentFood.id).receipts.isEmpty())
        assertTrue(stored(differentFood.id).assistantText!!.startsWith("I couldn't do that."))
        assertEquals(snapshotBefore, db.read { it.meal(lunchID) }!!.items)

        // Log a later meal, then reference the earlier meal's chicken soup -> declined.
        val snack = send("banana")
        drain(false)
        val mealCount = db.snapshot().meals.size
        val earlier = send("I only had half the chicken soup")
        drain(false)
        assertTrue(stored(earlier.id).receipts.isEmpty())
        assertTrue(stored(earlier.id).assistantText!!.startsWith("I couldn't do that."))
        assertEquals(mealCount, db.snapshot().meals.size)
        assertEquals(snapshotBefore, db.read { it.meal(lunchID) }!!.items)
    }

    @Test fun removingOnlyFoodConfirmsAndRespectsKeepAndRemove() {
        val logged = send("only toast")
        drain(false)
        val mealID = stored(logged.id).receipts.single().mealID!!
        val toastID = db.read { it.meal(mealID) }!!.items.single().id

        val asked = send("delete it", CoachReply(CoachReply.Target.Item(mealID, toastID), "Toast"))
        drain(false)
        assertEquals("Remove the whole Toast meal?", stored(asked.id).assistantText)
        assertTrue(stored(asked.id).receipts.isEmpty())
        assertTrue(db.read { it.meal(mealID) } != null)

        val kept = send("Keep it", CoachReply(CoachReply.Target.Meal(mealID), "Toast"))
        drain(false)
        assertEquals("OK", stored(kept.id).assistantText)
        assertTrue(db.read { it.meal(mealID) } != null)

        val askedAgain = send("delete it", CoachReply(CoachReply.Target.Item(mealID, toastID), "Toast"))
        drain(false)
        assertEquals("Remove the whole Toast meal?", stored(askedAgain.id).assistantText)

        val removed = send("Remove it", CoachReply(CoachReply.Target.Meal(mealID), "Toast"))
        drain(false)
        assertEquals(CoachTurnState.completed, stored(removed.id).state)
        assertNull(db.read { it.meal(mealID) })
    }

    @Test fun pausedTurnWaitsAndResumes() {
        model.paused = true
        val t = send("Synthetic 2 eggs")
        drain(false) // retries after 1, 2 and 4 seconds, then waits
        val waiting = stored(t.id)
        assertEquals(CoachTurnState.waitingForNetwork, waiting.state)
        assertEquals("OnDevice.Paused", waiting.failureReason)
        model.paused = false
        drain(true)
        assertEquals(CoachTurnState.completed, stored(t.id).state)
    }

    @Test fun backgroundDoesNotDrain() {
        app.foregroundForTest = false
        val t = send("Synthetic 2 eggs")
        drain(true)
        assertEquals(CoachTurnState.captured, stored(t.id).state)
    }

    @Test fun tellCoachOnDevice() {
        app.foregroundForTest = false // as from the share sheet once it closes
        val id = UUID.randomUUID()
        assertEquals(TellCoachOutcome.SavedOpenToFinish, runBlocking { TellCoach.run(app, "Synthetic 2 eggs", emptyList(), id) })
        assertEquals("Saved. Pip will finish when you open Mivu.", ApplicationProvider.getApplicationContext<Context>().getString(TellCoachOutcome.SavedOpenToFinish.line))
        assertEquals(CoachTurnState.captured, stored(id).state)
        assertTrue(app.getSystemService(JobScheduler::class.java).allPendingJobs.isEmpty())
        val tags = app.getSystemService(NotificationManager::class.java).activeNotifications.map { it.tag }
        assertTrue("coach-reply-$id" !in tags)
    }

    @Test fun coldStartShareWaitsForTheNanoCheck() {
        app.foregroundForTest = false
        app.chatGPT.onDeviceForTest = null // the launch check has not reported yet
        app.nanoChecked = app.scope.launch { delay(500); app.chatGPT.onDeviceForTest = model }
        val id = UUID.randomUUID()
        assertEquals(TellCoachOutcome.SavedOpenToFinish, runBlocking { TellCoach.run(app, "Synthetic 2 eggs", emptyList(), id) })
        assertTrue(app.getSystemService(JobScheduler::class.java).allPendingJobs.isEmpty())
        assertEquals(CoachTurnState.captured, stored(id).state)
    }

    @Test fun stoppedJobPostsNothingOnDevice() {
        InstrumentationRegistry.getInstrumentation().uiAutomation.grantRuntimePermission(app.packageName, Manifest.permission.POST_NOTIFICATIONS)
        app.foregroundForTest = false
        val t = send("Synthetic 2 eggs")
        app.followed += t.id // a share followed before Nano was known, then its job stopped
        app.expireFollowed()
        runBlocking { delay(1_000) }
        val tags = app.getSystemService(NotificationManager::class.java).activeNotifications.map { it.tag }
        assertTrue("coach-reply-${t.id}" !in tags)
    }

    @Test fun slowNanoCheckKeepsAnOnDeviceShareOffChatGPT() {
        InstrumentationRegistry.getInstrumentation().uiAutomation.grantRuntimePermission(app.packageName, Manifest.permission.POST_NOTIFICATIONS)
        app.foregroundForTest = false
        app.chatGPT.onDeviceForTest = null // the launch check has not reported yet
        val slow = app.scope.launch { delay(60_000) }
        app.nanoChecked = slow
        val id = UUID.randomUUID()
        try {
            val started = System.nanoTime()
            // Still the person's on-device choice: saved for Mivu, never followed in a job or sent to ChatGPT.
            assertEquals(TellCoachOutcome.SavedOpenToFinish, runBlocking { TellCoach.run(app, "Synthetic pear", emptyList(), id) })
            assertTrue((System.nanoTime() - started) / 1_000_000 < 5_000)
            assertTrue(app.followed.isEmpty())
            assertTrue(app.getSystemService(JobScheduler::class.java).allPendingJobs.isEmpty())
            app.foregroundForTest = true
            drain(true) // skipped until the check lands
            assertEquals(CoachTurnState.captured, stored(id).state)
            runBlocking { delay(2_500) } // past the 2-second fallback
            val tags = app.getSystemService(NotificationManager::class.java).activeNotifications.map { it.tag }
            assertTrue("coach-reply-$id" !in tags)
        } finally {
            slow.cancel()
            app.chatGPT.onDeviceForTest = model
            app.foregroundForTest = true
            drain(true) // the check landed: the turn finishes on this phone
        }
        assertEquals(CoachTurnState.completed, stored(id).state)
    }

    @Test fun backgroundWorkerNeverBindsNano() {
        app.foregroundForTest = false
        val t = send("Synthetic 2 eggs")
        // As a JobService pass that reached the worker without the drain gate.
        runBlocking { withTimeout(30_000) { app.coachWorker.drain((app.repository.bootstrapState.value as Bootstrap.Ready).profileID, includeWaitingForConnection = true, retryWaiting = true); app.coachWorker.awaitIdle() } }
        assertEquals(CoachTurnState.captured, stored(t.id).state)
    }
}

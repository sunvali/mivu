package com.yakov103.mivu.coach

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.yakov103.mivu.analysis.ResponsesClient
import com.yakov103.mivu.connection.SessionError
import com.yakov103.mivu.diary.CoachCaptureContext
import com.yakov103.mivu.diary.CoachSubmissionPayload
import com.yakov103.mivu.diary.CoachTurn
import com.yakov103.mivu.diary.CoachTurnState
import com.yakov103.mivu.diary.DiaryDatabase
import com.yakov103.mivu.diary.DiaryError
import com.yakov103.mivu.diary.DiaryProfile
import com.yakov103.mivu.diary.DiaryRepository
import com.yakov103.mivu.diary.captureCoachSubmission
import com.yakov103.mivu.diary.retryCoachTurn
import com.yakov103.mivu.diary.rollOverDay
import com.yakov103.mivu.diary.startDay
import com.yakov103.mivu.ui.today.TodayFixture
import java.io.File
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import java.time.Instant
import java.time.temporal.ChronoUnit
import java.util.UUID
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancelAndJoin
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/** What the person sees when a reply fails for a reason that is not theirs to fix (iOS `CoachRecoveryTests`). Synthetic only. */
class CoachRecoveryTest {
    private val context: Context = ApplicationProvider.getApplicationContext()
    private val profile = DiaryProfile(UUID.randomUUID(), "Synthetic", "en", "UTC", "")
    private val now = Instant.now().truncatedTo(ChronoUnit.SECONDS)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private lateinit var repository: DiaryRepository
    private lateinit var db: DiaryDatabase
    private lateinit var today: String
    private val sleeps = mutableListOf<Long>()
    private val calls = AtomicInteger()

    @Before fun open() {
        File(context.filesDir, "profiles").deleteRecursively()
        DiaryDatabase.create(context, profile).close()
        repository = DiaryRepository(context)
        db = repository.database(profile.id)
        today = db.startDay(now, db.head().revision).localDate
    }

    @After fun close() {
        db.close()
        File(context.filesDir, "profiles").deleteRecursively()
    }

    private fun turn(text: String, at: Instant = now): CoachTurn {
        val h = db.head()
        return db.captureCoachSubmission(CoachSubmissionPayload(UUID.randomUUID(), text, emptyList(),
            CoachCaptureContext(at, "UTC", h.activeDayID, h.previousDayConfirmedAt, h.activeConversationSegmentID)), h.revision)
    }
    private fun stored(id: UUID) = db.read { it.coachTurnWithoutPhotos(id) }!!
    private fun answer(text: String = "Synthetic guidance") = CoachInferenceResult("fixture", text, emptyList(), emptyList())
    private fun food() = CoachInferenceResult("fixture", "", listOf(CoachToolCall("fc_food", "call_food", "log_food", "mivu",
        """{"target_local_date":"$today","items":[{"name":"Synthetic toast","quantity":1,"unit":"serving","kcal":530,"carbs":1,"protein":2,"fat":3}]}""")), emptyList())

    /** [reply] gets the number of this call, from 1. The pause before the unasked retry is [retryPause] ms. */
    private fun worker(retryPause: Long = 60_000, reply: suspend (Int) -> CoachInferenceResult): CoachWorker {
        lateinit var worker: CoachWorker
        worker = CoachWorker(repository, { { _, _ -> reply(calls.incrementAndGet()) } }, sleep = { sleeps += it }, scope = scope,
            retryPause = retryPause, wake = { worker.drain(profile.id, true, retryWaiting = true) })
        return worker
    }
    private suspend fun CoachWorker.runAll() { drain(profile.id, true, retryWaiting = true)?.join(); awaitIdle() }
    private suspend fun CoachWorker.runWithRetry() { runAll(); autoRetry?.join(); awaitIdle() }

    @Test fun serverErrorGetsLongerRetriesThenSaysBusyNotOffline() = runBlocking {
        val t = turn("Synthetic question")
        worker { throw ResponsesClient.Failure.Http(503) }.drain(profile.id, true)!!.join()
        assertEquals(listOf(1_000L, 2_000L, 4_000L, 8_000L, 15_000L), sleeps)
        // The phone is online, so waiting for the network would never end.
        assertEquals(CoachTurnState.needsRetry, stored(t.id).state)
    }

    @Test fun unreachableServiceStillWaitsForTheNetwork() = runBlocking {
        val t = turn("Synthetic question")
        worker { throw UnknownHostException() }.drain(profile.id, true)!!.join()
        assertEquals(listOf(1_000L, 2_000L, 4_000L), sleeps)
        assertEquals(CoachTurnState.waitingForNetwork, stored(t.id).state)
    }

    @Test fun oneFailedSignInRefreshIsRetriedNotShown() = runBlocking {
        val t = turn("Synthetic question")
        worker { if (it == 1) throw SessionError.ProviderFailure(503) else answer() }.drain(profile.id, true)!!.join()
        assertEquals("Synthetic guidance", stored(t.id).assistantText)
    }

    @Test fun oneTurnsOwnFailureDoesNotStrandTheNextQueuedTurn() = runBlocking {
        val first = turn("Synthetic first")
        val second = turn("Synthetic second")
        worker { if (it == 1) throw ResponsesClient.Failure.InvalidInput else answer() }.drain(profile.id, true)!!.join()
        assertEquals(CoachTurnState.needsRetry, stored(first.id).state)
        assertEquals(CoachTurnState.completed, stored(second.id).state)
    }

    /** A changed model or sign-in ends the running reply; it starts again under the new one. */
    @Test fun replyCutOffByAModelChangeStartsAgain() = runBlocking {
        val t = turn("Synthetic question")
        worker { if (it == 1) throw SessionError.SessionChanged else answer() }.drain(profile.id, true)!!.join()
        assertEquals("Synthetic guidance", stored(t.id).assistantText)
    }

    @Test fun failedNewestMessageIsRetriedOnceWithoutATap() = runBlocking {
        val t = turn("Synthetic toast")
        worker(retryPause = 1) { if (it == 1) throw ResponsesClient.Failure.Http(400) else answer() }.runWithRetry()
        assertEquals("Synthetic guidance", stored(t.id).assistantText)
    }

    @Test fun messageThatKeepsFailingIsRetriedOnlyOnce() = runBlocking {
        val t = turn("Synthetic toast")
        val w = worker(retryPause = 1) { throw ResponsesClient.Failure.Http(400) }
        w.runWithRetry()
        w.runWithRetry() // reopening the app does not spend another attempt either
        assertEquals(2, calls.get())
        assertEquals("Try again stays for the person", CoachTurnState.needsRetry, stored(t.id).state)
    }

    @Test fun usageLimitIsNotRetried() = runBlocking {
        turn("Synthetic toast")
        worker(retryPause = 1) { throw ResponsesClient.Failure.QuotaReached }.runWithRetry()
        assertEquals(1, calls.get())
    }

    /** The person may have sent it again or logged it by hand, so only the newest message retries by itself. */
    @Test fun olderFailureWaitsForTryAgain() = runBlocking {
        val first = turn("Synthetic toast")
        val w = worker { if (it == 1) throw ResponsesClient.Failure.Http(400) else answer() }
        w.runAll()
        val second = turn("Synthetic toast again")
        w.runAll()
        assertEquals(2, calls.get())
        assertEquals(CoachTurnState.needsRetry, stored(first.id).state)
        assertEquals(CoachTurnState.completed, stored(second.id).state)
    }

    @Test fun failureOlderThanADayWaitsForTryAgain() = runBlocking {
        turn("Synthetic toast", now.minusSeconds(90_000))
        val w = worker { throw ResponsesClient.Failure.Http(400) }
        w.runAll(); w.runAll()
        assertEquals(1, calls.get())
    }

    /** Food logged by hand after the failure means the person did not wait; a retry could save it twice. */
    @Test fun handLoggedFoodAfterTheFailureStopsTheRetry() = runBlocking {
        turn("Synthetic toast", now.minusSeconds(60))
        val w = worker { throw ResponsesClient.Failure.Http(400) }
        w.runAll()
        TodayFixture.manual(db, profile.id, now, TodayFixture.item("Synthetic toast", 100.0, 1.0, 1.0, 1.0))
        w.runAll()
        assertEquals(1, calls.get())
    }

    /** The same, read the next morning: the food sits on the night's day, not the open one. */
    @Test fun handLoggedFoodStopsTheRetryAfterTheDayRollsOver() = runBlocking {
        turn("Synthetic toast", now.minusSeconds(60))
        val w = worker { throw ResponsesClient.Failure.Http(400) }
        w.runAll()
        TodayFixture.manual(db, profile.id, now, TodayFixture.item("Synthetic toast", 100.0, 1.0, 1.0, 1.0))
        assertTrue(db.rollOverDay(now.plusSeconds(86_400)) != null)
        w.runAll()
        assertEquals(1, calls.get())
    }

    @Test fun tryAgainThatFailsIsNotFollowedByAnUnaskedRetry() = runBlocking {
        val t = turn("Synthetic toast")
        val w = worker { throw ResponsesClient.Failure.Http(400) }
        w.runAll()
        db.retryCoachTurn(t.id); w.noteTryAgain(t.id) // CoachViewModel.retry
        w.runAll(); w.runAll()
        assertEquals(2, calls.get())
    }

    @Test fun busyMeansTheServiceAnswered() {
        assertTrue(CoachEngine.isBusy(ResponsesClient.Failure.UsageUnavailable))
        assertTrue(CoachEngine.isBusy(SessionError.ProviderFailure(503)))
        assertFalse(CoachEngine.isTransient(SessionError.ProviderFailure(400)))
        // No answer at all may be the connection, so these keep waiting for the network.
        listOf(SocketTimeoutException(), SessionError.NetworkUnavailable).forEach {
            assertTrue(CoachEngine.isTransient(it) && !CoachEngine.isBusy(it))
        }
    }

    @Test fun networkFailureStillStopsTheQueue() {
        listOf(UnknownHostException(), ResponsesClient.Failure.QuotaReached, ResponsesClient.Failure.Unauthorized,
            ResponsesClient.Failure.Http(503), DiaryError.WrongOwner).forEach { assertFalse("$it", CoachEngine.isTurnScoped(it)) }
        assertTrue(CoachEngine.isTurnScoped(DiaryError.StaleRevision))
    }

    /** The resumed reply replays the receipt of food that already saved instead of logging it again. */
    @Test fun replyCutOffAfterTheFoodSavedDoesNotSaveItTwice() = runBlocking {
        val t = turn("Synthetic toast")
        val waiting = CompletableDeferred<Unit>()
        val w = worker { when (it) { 1 -> food(); 2 -> { waiting.complete(Unit); awaitCancellation() }; else -> answer("Fixture finished.") } }
        val job = w.drain(profile.id, true)!!
        waiting.await()
        job.cancelAndJoin()
        val away = stored(t.id)
        assertEquals("a cut-off reply waits; it has not failed", CoachTurnState.captured, away.state)
        assertNull(away.failureReason)
        assertEquals(1, away.receipts.size)
        w.drain(profile.id, true)!!.join()
        val back = stored(t.id)
        assertEquals(CoachTurnState.completed, back.state)
        assertEquals(1, back.receipts.size)
        assertEquals(1, db.snapshot().meals.size)
    }
}

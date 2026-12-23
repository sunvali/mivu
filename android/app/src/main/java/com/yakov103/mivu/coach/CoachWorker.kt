package com.yakov103.mivu.coach

import android.graphics.Bitmap
import android.graphics.ImageDecoder
import android.util.Log
import com.yakov103.mivu.analysis.OnDeviceFailure
import com.yakov103.mivu.analysis.ResponsesClient
import com.yakov103.mivu.connection.SessionError
import com.yakov103.mivu.diary.DiaryDatabase
import com.yakov103.mivu.diary.DiaryRepository
import com.yakov103.mivu.diary.failedLatestCoachTurn
import com.yakov103.mivu.diary.retryCoachTurn
import com.yakov103.mivu.diary.settleCoachTurn
import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.time.Instant
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.coroutines.cancellation.CancellationException
import kotlin.math.roundToInt
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonObject

// Port of the iOS Coach worker loop, CoachViewModel.resume (ios/Mivu/Coach/CoachViewModel.swift:408-516), and
// PhotoImport.visionCopies (ios/Mivu/Diary/PhotoCapture.swift:62).

/**
 * Runs saved Coach turns oldest first, one worker at a time. No lock is held while a turn runs: a request during a
 * pass only sets a flag, and the running worker makes one more pass for it. A failed turn has its state saved by the
 * engine, or settled here when that write was lost, so it never stays on "Thinking". A failure of the turn's own leaves
 * the turns behind it running; one that stops every turn alike (network, sign-in, plan) ends the pass. After either, the
 * worker wakes itself once after [retryPause]; a capture, the app starting or the network returning resumes it sooner.
 */
class CoachWorker(
    private val repository: DiaryRepository,
    /** Binds one turn's inference (iOS `connection.coachInference()`); called once per turn, before its first round. */
    private val bind: () -> suspend (List<CoachInferenceInput>, JsonObject) -> CoachInferenceResult,
    private val prepareImages: suspend (List<ByteArray>) -> List<ByteArray> = ::visionCopies,
    private val sleep: suspend (Long) -> Unit = { delay(it) },
    private val scope: CoroutineScope,
    /** Ends a turn the engine left running after a failure (iOS `settle`); a seam for tests. */
    private val settle: (DiaryDatabase, UUID, Throwable) -> Unit = { db, id, error -> db.settleCoachTurn(id, error, repository.context.resources) },
    /** Queues a model switch the person asked for in chat (the engine's `set_model` tool) and returns its result. */
    private val chooseModel: suspend (String) -> String = { """{"changed":false,"reason":"unavailable"}""" },
    /** What Pip noticed today in one profile's diary, already in words. */
    private val pipNotice: (DiaryDatabase, UUID) -> String? = { _, _ -> null },
    /** Called once a turn ends: true when it completed, so a queued switch applies; false drops it. */
    private val onTurnEnd: (db: DiaryDatabase, turnID: UUID, completed: Boolean) -> Unit = { _, _, _ -> },
    private val retryPause: Long = 20_000,
    /** Asks for another run [retryPause] after a failure; the app declines while no screen shows. */
    private val wake: () -> Unit = {},
) {
    private val running = MutableStateFlow(false)
    private val requested = AtomicBoolean(false)
    @Volatile private var profileID: UUID? = null
    @Volatile private var includeWaitingForConnection = false
    /**
     * iOS `capturedOnly`, kept across workers: once a pass ends on a turn the engine left pending, later passes run only new
     * captures, so a turn stuck on the network cannot hold back newer messages. A network or connection change, or a pass
     * that finds nothing pending at all, clears it.
     */
    @Volatile private var capturedOnly = false
    /** Messages already retried unasked this launch, so one that keeps failing cannot loop or drain the plan. */
    private val autoRetried: MutableSet<UUID> = ConcurrentHashMap.newKeySet()
    /** The pending [wake]; tests join it. */
    @Volatile internal var autoRetry: Job? = null
        private set
    private val _activity = MutableStateFlow<Pair<UUID, CoachActivity>?>(null)

    /** The running turn and its phase, or null between turns. */
    val activity: StateFlow<Pair<UUID, CoachActivity>?> = _activity.asStateFlow()

    /**
     * Starts a worker, or returns null when one is running; that worker then makes one more pass. Turns waiting for a
     * connection run only when [includeWaitingForConnection] (the app can infer). [retryWaiting] marks a network or
     * connection change, which lets stuck turns run first again.
     */
    fun drain(profileID: UUID, includeWaitingForConnection: Boolean, retryWaiting: Boolean = false): Job? {
        this.profileID = profileID
        this.includeWaitingForConnection = includeWaitingForConnection
        if (retryWaiting) capturedOnly = false
        requested.set(true)
        if (!running.compareAndSet(false, true)) return null
        return scope.launch(Dispatchers.IO) {
            while (true) {
                try {
                    while (requested.getAndSet(false)) pass(this@CoachWorker.profileID ?: break)
                } catch (e: Throwable) {
                    running.value = false; throw e
                }
                running.value = false
                // A request that arrived after the last pass found nothing is served here, unless another worker took it.
                if (!requested.get() || !running.compareAndSet(false, true)) return@launch
            }
        }
    }

    /**
     * Suspends until no worker runs and no request waits, so a background job holds the process open for a pass it did not
     * start. A request seen between workers is taken by the finishing worker or its requester within a moment.
     */
    suspend fun awaitIdle() {
        while (true) {
            running.first { !it }
            if (!requested.get()) return
            delay(10)
        }
    }

    /**
     * Runs pending turns oldest first and updates [capturedOnly]. A diary error waits for the next request. Only failure
     * codes are logged, so no prompt, context or reply leaves the diary; an escaped error would end the process.
     */
    private suspend fun pass(profileID: UUID) {
        try {
            val db = repository.database(profileID)
            requeueFailed(db)
            var previous: UUID? = null
            val restarted = mutableSetOf<UUID>()
            while (true) {
                val turnID = db.nextPendingCoachTurn(includeWaitingForConnection, capturedOnly)
                if (turnID == null) {
                    if (db.nextPendingCoachTurn(includeWaitingForConnection) == null) capturedOnly = false
                    return
                }
                if (turnID == previous) { capturedOnly = true; return } // the engine left it pending; wait for the next request
                previous = turnID
                var started = false
                var completed = false
                try {
                    val infer = bind()
                    started = true
                    CoachEngine(db, repository.context.resources, { input, tools -> resilient(infer, input, tools) }, prepareImages, chooseModel, { pipNotice(db, profileID) }) { _activity.value = turnID to it }.run(turnID)
                    completed = true
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    // The model or sign-in changed under the reply: it starts again under the new one, as iOS cancels and resumes.
                    if (e == SessionError.SessionChanged && restarted.add(turnID)) { previous = null; continue }
                    if (started) {
                        runCatching { settle(db, turnID, e) }
                        // Trying again cannot help until the plan's usage or the battery quota resets.
                        if (e == ResponsesClient.Failure.QuotaReached || e is OnDeviceFailure) autoRetried += turnID
                        retrySoon()
                        // One turn's own failure must not strand the turns queued behind it.
                        if (CoachEngine.isTurnScoped(e)) continue
                    }
                    capturedOnly = true // the engine saved its failed state; newer captures go first until the network changes
                    return
                } finally {
                    _activity.value = null
                    onTurnEnd(db, turnID, completed)
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(CoachEngine.TAG, "Coach worker failed: ${CoachEngine.failureReason(e)}")
        }
    }

    /**
     * iOS `requeueFailed`: the newest message, if it failed in the last day, gets one unasked retry per launch. Older or
     * superseded failures keep Try again: the person may have sent or logged that food again, and a late retry would save it twice.
     */
    private fun requeueFailed(db: DiaryDatabase) {
        val turnID = db.failedLatestCoachTurn(Instant.now().minusSeconds(86_400)) ?: return
        if (autoRetried.add(turnID)) db.retryCoachTurn(turnID)
    }

    /** The person's own Try again is the retry; a failure after it waits for them. */
    fun noteTryAgain(turnID: UUID) { autoRetried += turnID }

    private fun retrySoon() {
        autoRetry?.cancel()
        autoRetry = scope.launch {
            delay(retryPause)
            awaitIdle() // a pass still finishing would run before the failed turn is due
            wake()
        }
    }

    /**
     * iOS `resilient`: a dead network gives up after three retries so the turn can wait for it; a busy service gets five,
     * about 30 seconds.
     */
    private suspend fun resilient(
        infer: suspend (List<CoachInferenceInput>, JsonObject) -> CoachInferenceResult,
        input: List<CoachInferenceInput>,
        tools: JsonObject,
    ): CoachInferenceResult {
        var attempt = 0
        while (true) {
            try {
                return infer(input, tools)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if (!CoachEngine.isTransient(e) || attempt >= (if (CoachEngine.isBusy(e)) DELAYS.size else 3)) throw e
            }
            sleep(DELAYS[attempt++])
        }
    }

    private companion object {
        val DELAYS = listOf(1_000L, 2_000L, 4_000L, 8_000L, 15_000L)
    }
}

/** iOS `PhotoImport.visionCopies`: upright JPEG copies sized so the turn's photos fit the 4 MiB request budget. */
suspend fun visionCopies(originals: List<ByteArray>): List<ByteArray> = withContext(Dispatchers.Default) {
    if (originals.size > 30) throw ResponsesClient.Failure.InvalidInput
    if (originals.isEmpty()) return@withContext emptyList()
    // Label text must survive; the total stays within the request body limit.
    val budget = minOf(1_572_864, 4_194_304 / originals.size)
    originals.map { data -> copy(data, budget) }
}

private fun copy(data: ByteArray, budget: Int): ByteArray {
    for (pixels in listOf(2048, 1600, 1280, 960, 720, 480, 320)) {
        val bitmap = try {
            ImageDecoder.decodeBitmap(ImageDecoder.createSource(ByteBuffer.wrap(data))) { decoder, info, _ ->
                decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE // compress reads the pixels
                val (w, h) = info.size.width to info.size.height
                val scale = pixels.toDouble() / maxOf(w, h)
                if (scale < 1) decoder.setTargetSize((w * scale).roundToInt().coerceAtLeast(1), (h * scale).roundToInt().coerceAtLeast(1))
            }
        } catch (_: Exception) {
            throw ResponsesClient.Failure.InvalidInput
        }
        try {
            for (quality in listOf(70, 50, 30)) {
                val out = ByteArrayOutputStream().also { bitmap.compress(Bitmap.CompressFormat.JPEG, quality, it) }.toByteArray()
                if (out.size <= budget) return out
            }
        } finally {
            bitmap.recycle()
        }
    }
    throw ResponsesClient.Failure.LimitExceeded
}

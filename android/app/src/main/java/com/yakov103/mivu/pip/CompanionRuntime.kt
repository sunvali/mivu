package com.yakov103.mivu.pip

import com.yakov103.mivu.pip.MotionPolicy.Playback
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import java.time.LocalTime
import java.util.UUID
import kotlin.coroutines.resume
import kotlin.random.Random

/**
 * Plays [CompanionOutput]s on one Pip, a port of iOS `CompanionRuntime` (`apply`, `showStill`, `earTwitch`, `stop`, idle
 * loop). Static or hidden playback runs nothing: no player timers, no breath, no idle loop. [nowMs] is monotonic.
 */
class CompanionRuntime(
    val body: PipBody,
    private val scope: CoroutineScope,
    private val nowMs: () -> Long,
    random: Random,
) {
    private val scheduler = PipIdleScheduler(random)

    /** Timers and loops still running: the body's plus the idle loop. Zero whenever Pip is still. */
    val activeJobs: Int get() = body.pending + (if (idleJob?.isActive == true) 1 else 0)
    /** Test probes: idle beats played, and frames drawn by [PipCompanion]. */
    var idleBeats = 0
        private set
    var frames = 0L
        internal set

    private var displayedPose = CompanionPose.Resting
    private var displayedSurface = CompanionSurface.Today
    private var latestSurface = CompanionSurface.Today
    private var latestOutput: CompanionOutput? = null
    private var consumedReaction: UUID? = null
    private var playbackGeneration = 0
    private var gestureToken = 0
    private var gestureActive = false
    private var live = false
    private var curled = false
    /** He woke up to play a one-shot. Its time has run out by the time he is awake, so settling back to rest must not cancel it. */
    private var wakingToReact = false
    private var gaze: Pair<Float, Float>? = null
    private var lastInput = nowMs()
    private var idleJob: Job? = null

    fun apply(output: CompanionOutput, surface: CompanionSurface) {
        latestOutput = output
        latestSurface = surface
        if (output.playback != Playback.Animated) {
            output.reactionID?.let { consumedReaction = it }
            pauseAndReset()
            if (output.playback == Playback.StaticPose) showStill(output)
            return
        }
        val fresh = output.reactionID != null && output.reactionID != consumedReaction
        val oneShot = output.pose !in LASTING
        val pose = if (oneShot && !fresh && (displayedPose != output.pose || !gestureActive)) CompanionPose.Resting else output.pose
        val surfaceChanged = surface != displayedSurface
        if (pose != CompanionPose.Attentive) gaze = null
        val typingGaze = if (pose == CompanionPose.Attentive) typingGaze(output.typingProgress) else null
        val changed = pose != displayedPose || surfaceChanged
        if (surfaceChanged) show(surface)
        startIdle()
        if (!(changed || fresh || !live)) {
            if (typingGaze != null && typingGaze != gaze) {
                gaze = typingGaze // same pose: only the eyes follow the text, never a restart
                body.look(typingGaze)
            }
        } else {
            val token = ++playbackGeneration
            live = true
            displayedPose = pose
            displayedSurface = surface
            body.start()
            if (pose != CompanionPose.Resting || fresh) lastInput = nowMs()
            val moment = moment(pose, output.tapLevel)
            if (moment != null) {
                play(moment.gesture, typingGaze) { if (token == playbackGeneration && oneShot) displayedPose = CompanionPose.Resting }
                if (typingGaze != null) gaze = typingGaze
            } else if (!curled && !wakingToReact) { // a quiet re-render does not wake a sleeping Pip, or stop one who woke to react
                if (fresh) body.blink(false)
                play(null) {}
            }
        }
        output.reactionID?.let { consumedReaction = it }
    }

    /** The small acknowledgement for a touch that cannot start a reaction. Never interrupts anything. */
    fun earTwitch() {
        if (!live || gestureActive || displayedPose != CompanionPose.Resting || curled) return
        play(PipMoment.EarTwitch.gesture) {}
    }

    fun stop() = pauseAndReset()

    private fun moment(pose: CompanionPose, tapLevel: Int): PipMoment? = when (pose) {
        CompanionPose.Resting -> null
        CompanionPose.Attentive -> PipMoment.Attentive
        CompanionPose.Thinking -> PipMoment.Thinking
        CompanionPose.Saved -> PipMoment.Saved
        CompanionPose.Reviewed -> PipMoment.Reviewed
        CompanionPose.FirstMealToday -> PipMoment.FirstMealToday
        CompanionPose.DayComplete -> PipMoment.DayComplete
        CompanionPose.WelcomeBack -> PipMoment.WelcomeBack
        CompanionPose.Recovery -> PipMoment.Recovery
        CompanionPose.Greeting -> PipMoment.Greeting(LocalTime.now().hour)
        CompanionPose.Submitted -> PipMoment.Submitted
        CompanionPose.Curious -> PipMoment.Curious
        CompanionPose.Tapped -> PipMoment.Tapped(tapLevel)
        CompanionPose.Patted -> PipMoment.Patted
        CompanionPose.PresentingCheer -> PipMoment.Presenting(cheer = true)
        CompanionPose.PresentingCalm -> PipMoment.Presenting(cheer = false)
        CompanionPose.ProgressEntrance -> PipMoment.ProgressEntrance(cheer = false)
        CompanionPose.ProgressEntranceCheer -> PipMoment.ProgressEntrance(cheer = true)
        CompanionPose.ProgressRange -> PipMoment.ProgressRange
        CompanionPose.ProgressTap -> PipMoment.ProgressTap(tapLevel)
    }

    /** Remove animations and friends: the semantic pose, held, with no animation and no timers. */
    private fun showStill(output: CompanionOutput) =
        body.hold(latestSurface, moment(output.pose, output.tapLevel), if (output.pose == CompanionPose.Attentive) typingGaze(output.typingProgress) else null)

    private fun show(surface: CompanionSurface) {
        curled = false
        scheduler.reset()
        displayedSurface = surface
        body.rest(surface)
    }

    /** Plays [gesture], or goes back to rest for null; `done(finished)` is false when anything else takes the rig. A sleeping Pip wakes first. */
    private fun play(gesture: String?, gaze: Pair<Float, Float>? = null, done: (Boolean) -> Unit) {
        val token = ++gestureToken
        gestureActive = true
        val wakes = curled && gesture != "asleep-ear-flick"
        wakingToReact = wakes && gesture != null
        val finish = { finished: Boolean ->
            if (token == gestureToken) {
                gestureActive = false // an interrupted gesture must not leave the idle loop waiting
                wakingToReact = false
                if (finished && gesture == "curl-up") curled = true
            }
            done(finished)
        }
        if (wakes) {
            body.play("wake") { finished ->
                if (!finished || token != gestureToken) finish(false)
                else {
                    curled = false
                    body.play(gesture, gaze, finish)
                }
            }
        } else {
            body.play(gesture, gaze, finish)
        }
    }

    private fun startIdle() {
        if (idleJob == null) idleJob = scope.launch { idleLoop() }
    }

    private suspend fun idleLoop() {
        while (currentCoroutineContext().isActive) {
            // Wait out feedback and gestures first, so the scheduler's hug-then-curl memory never advances unseen.
            if (!live || displayedPose !in IDLE || gestureActive) { delay(500); continue }
            val now = nowMs()
            val surface = displayedSurface
            val (beat, at) = scheduler.next(lastInput, now, surface)
            delay(maxOf(0, at - now))
            // The wait can outlast a touch, a reaction or a surface change; a beat chosen before them is stale.
            if (!live || displayedPose !in IDLE || gestureActive || lastInput > now || displayedSurface != surface) {
                // The scheduler already counted a stale hug or curl as played; Pip never did it.
                if (beat == PipIdleScheduler.Beat.HugTail || beat == PipIdleScheduler.Beat.CurlUp) scheduler.reset()
                continue
            }
            idleBeats++
            when (beat) {
                PipIdleScheduler.Beat.Blink -> body.blink(false)
                PipIdleScheduler.Beat.DoubleBlink -> body.blink(true)
                is PipIdleScheduler.Beat.Glance -> {
                    body.look(beat.x.toFloat() to beat.y.toFloat())
                    delay(900)
                    if (live && !gestureActive && displayedPose in IDLE) body.look(null)
                }
                else -> {
                    val gesture = beat.gesture(curled) ?: continue
                    suspendCancellableCoroutine { done -> play(gesture) { if (done.isActive) done.resume(Unit) } }
                }
            }
        }
    }

    private fun pauseAndReset() {
        playbackGeneration++
        gestureToken++
        gestureActive = false
        live = false
        curled = false
        wakingToReact = false
        idleJob?.cancel()
        idleJob = null
        body.stop()
        gaze = null
        show(latestSurface)
        displayedPose = CompanionPose.Resting
        latestOutput?.reactionID?.let { consumedReaction = it }
    }

    private companion object {
        val LASTING = setOf(CompanionPose.Resting, CompanionPose.Attentive, CompanionPose.Thinking, CompanionPose.Recovery,
            CompanionPose.PresentingCheer, CompanionPose.PresentingCalm)
        /** Poses with room for idle beats once their gesture has ended. The flat Pip's chart loop never ends, so there only rest has them. */
        val IDLE = setOf(CompanionPose.Resting, CompanionPose.PresentingCheer, CompanionPose.PresentingCalm)

        /** Looks down at the field below Pip's paws and follows the caret left to right as the draft grows. */
        fun typingGaze(progress: Double) = (-0.3f + 1.3f * progress.coerceIn(0.0, 1.0).toFloat()) to 0.8f
    }
}

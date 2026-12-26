package com.yakov103.mivu.pip

import kotlinx.coroutines.CoroutineScope
import kotlin.math.PI

/** The Pip that [CompanionRuntime] directs: [LiveBody] in 3D, or [FlatBody] where 3D cannot run or animations are off. Main thread only. */
interface PipBody {
    /** Timers still waiting; zero whenever he is still. */
    val pending: Int
    /** Snaps to the resting stance of [surface]. */
    fun rest(surface: CompanionSurface)
    /** Holds the pose that tells [moment] best, with nothing moving. */
    fun hold(surface: CompanionSurface, moment: PipMoment?, gaze: Pair<Float, Float>?)
    /** Breathing and able to play, until [stop]. */
    fun start()
    fun stop()
    /** Plays a gesture by name, or goes back to rest for null, eyes on [gaze] if given; `done(false)` if something else takes over. */
    fun play(gesture: String?, gaze: Pair<Float, Float>? = null, done: (finished: Boolean) -> Unit)
    /** Looks at a point (unit disc, +y down), or back ahead for null. */
    fun look(point: Pair<Float, Float>?)
    fun blink(double: Boolean)
}

/** The flat rig, drawn by [PipRig]. */
class FlatBody(private val library: PipGestureLibrary, scene: PipRigScene, scope: CoroutineScope, private val nanos: () -> Long) : PipBody {
    val motion = PipMotion(scene)
    private val player = PipPlayer(scope, motion, nanos)
    private var set = PipPose.BodySet.standing

    override val pending get() = player.pendingJobs

    override fun rest(surface: CompanionSurface) = pose(surface, PipPose())

    override fun hold(surface: CompanionSurface, moment: PipMoment?, gaze: Pair<Float, Float>?) {
        val still = moment?.let(library::stillPose) ?: PipPose()
        pose(surface, if (gaze != null) still.copy(gazeX = gaze.first, gazeY = gaze.second) else still)
    }

    private fun pose(surface: CompanionSurface, pose: PipPose) {
        set = if (surface == CompanionSurface.Coach) PipPose.BodySet.seated else PipPose.BodySet.standing
        motion.progressProps = surface == CompanionSurface.Progress
        motion.apply(pose.copy(set = set))
    }

    override fun start() = motion.setBreathing(true)

    override fun stop() {
        player.stop()
        motion.setBreathing(false)
    }

    override fun play(gesture: String?, gaze: Pair<Float, Float>?, done: (finished: Boolean) -> Unit) {
        val wanted = when (gesture) {
            null -> REST
            "wake" -> library.named(gesture).copy(endSet = set)
            "asleep-ear-flick" -> library.named("curled-ear-flick")
            else -> library.named(gesture)
        }
        player.play(if (gaze != null) looking(wanted, gaze) else wanted, done)
    }

    override fun look(point: Pair<Float, Float>?) = player.look(point?.first ?: 0f, point?.second ?: 0f)
    override fun blink(double: Boolean) = motion.blink(double, nanos())

    private companion object {
        val REST = PipGesture("rest", listOf(0.3 to PipPose()), loops = false, endSet = null)

        /** Typing holds the attentive loop's first pose, head bowed 14° toward the text and turned with it. */
        fun looking(gesture: PipGesture, at: Pair<Float, Float>) = gesture.copy(
            keys = gesture.keys.take(1).map { (time, pose) ->
                val head = (pose.joints["head"] ?: PipPose.Joint()).copy(rotation = (14 * PI / 180).toFloat())
                time to pose.copy(joints = pose.joints + ("head" to head), gazeX = at.first, gazeY = at.second, headTurn = 1 + 0.35f * at.first)
            },
            loops = false,
        )
    }
}

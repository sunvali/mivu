package com.yakov103.mivu.pip

import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Brings the 3D Pip to life, a port of iOS `PipMotion`: a gesture's beats become one smooth curve, every control chases it on
 * its own spring, and ears, tail and scarf hang on springs of their own. The same steps give the same frames, checked against
 * iOS by `PipLiveMotionTest`.
 *
 * Unlike iOS he comes to rest: a while after the last [stir] his breath and balance ease to a stop, and once the springs have
 * settled too [isStill] says there is nothing to draw until something happens. Used from one thread at a time.
 */
class PipLiveMotion(private val library: PipLiveLibrary, val skeleton: PipSkeleton) {
    /** This frame's pose with everything that never stops moving added; the bones are in [skeleton]. */
    var controls = library.rest.copy()
        private set
    val particles = ArrayList<Particle>()
    var stance = PipStance.Sitting
        private set
    var isAsleep = false
        private set
    /** True until the current one-shot has played its last beat; a loop never ends on its own. */
    var isPlaying = false
        private set
    /** A one-shot moves fast and wants every frame; loops breathe along like rest does. */
    val isPerforming get() = isPlaying && gesture?.gentle == false
    /** Nothing moves any more: the next frame would be the one already on screen. */
    var isStill = true
        private set
    /** Saves power: he comes to rest sooner. */
    var calm = false
    /** Coach is thinking: the loop goes on for as long as it takes. */
    var restless = false

    private var value = library.rest.copy()
    private val speed = FloatArray(N)
    private var curve = Curve(value)
    private var beats = emptyList<PipLiveGesture.Beat>()
    private var gesture: PipLiveGesture? = null
    private var time = 0.0
    private var life = 0.0
    /** Time for breath and balance, which slows to a stop at rest. */
    private var drift = 0.0
    private var ease = 1f
    private var restIn = REST_AFTER
    private var attention: Pair<Float, Float>? = null
    private var blinks = doubleArrayOf()
    private var air = 0f
    private var climb = 0f
    private val loose = LooseParts()

    init { rest(PipStance.Sitting) }

    // Direction

    /** Snaps to a resting stance: a new surface, or a Pip coming back on screen. */
    fun rest(stance: PipStance) {
        this.stance = stance
        isAsleep = false
        hold(library.rest)
    }

    /** Holds one pose with nothing moving. */
    fun hold(pose: PipControls) {
        value = resolved(pose, base)
        speed.fill(0f)
        curve = Curve(value)
        beats = emptyList(); gesture = null; isPlaying = false; attention = null; blinks = doubleArrayOf(); restless = false
        air = 0f; climb = 0f; loose.clear(); time = 0.0; particles.clear()
        controls = value.copy()
        skeleton.pose(value)
        isStill = true
        stir()
    }

    /** Something happened: he breathes and looks around for a while again. */
    fun stir() { restIn = if (calm) REST_AFTER / 3 else REST_AFTER; isStill = false }

    fun play(gesture: PipLiveGesture) {
        if (gesture.wakes) isAsleep = false
        unwind()
        val from = curve.sample(time)
        this.gesture = gesture
        var spun = 0f
        beats = gesture.beats.map { beat ->
            spun += beat.spin * 360
            val pose = resolved(beat.pose, base)
            pose[Control.turn] += spun
            pose[Control.yaw] += spun
            PipLiveGesture.Beat(beat.at, pose, beat.hop, beat.spin, beat.hearts, beat.blinks)
        }
        // People blink when they turn their head, and it hides the hard part of the turn.
        val turn = beats.firstOrNull { it.at > 0.05 }?.pose
        if (turn != null && abs(turn[Control.yaw] - value[Control.yaw]) > 28 && turn[Control.lidLeft] < 0.5f && turn[Control.smileLeft] < 0.5f) blink(after = 0.04)
        curve = Curve(from, beats, gesture.loops)
        attention = null
        time = 0.0
        isPlaying = true
        isStill = false
    }

    /** A whole spin ends facing the way it began; this forgets the turns, so nothing has to unwind them. */
    private fun unwind() {
        val turns = (value[Control.turn] / 360).roundToInt() * 360f
        if (turns == 0f) return
        value[Control.turn] -= turns
        value[Control.yaw] -= turns
        curve.shift(-turns)
    }

    /** Eyes go first and the head follows a little (unit disc, +y down); null hands them back to the pose. */
    fun look(point: Pair<Float, Float>?) { attention = point; isStill = false }

    fun blink(double: Boolean = false, after: Double = 0.0) {
        blinks = if (double) doubleArrayOf(life + after, life + after + 0.24) else doubleArrayOf(life + after)
        isStill = false
    }

    private val base get() = library.stance(if (isAsleep) "asleep" else when (stance) { PipStance.Peeking -> "peeking"; PipStance.Presenting -> "presenting"; PipStance.Sitting -> "sitting" })

    // Time

    /** Moves everything on by [seconds]. Fixed small steps keep the springs stable however uneven the frames are. */
    fun advance(seconds: Double) {
        val span = min(seconds, 0.1)
        val steps = max(1, (span * 120).roundToInt())
        repeat(steps) { step(span / steps) }
    }

    private fun step(dt: Double) {
        val h = dt.toFloat()
        val oneShot = isPlaying && gesture?.loops == false
        if (restless || oneShot && restIn > 0 && gesture?.idles == false) stir() else restIn -= h
        val awake = restIn > 0
        ease = (ease + if (awake) h / 0.3f else -h / 1.2f).coerceIn(0f, 1f)
        val flow = if (oneShot) dt else dt * ease // a loop comes to rest with his breath
        val before = curve.wrap(time)
        time += flow
        life += dt
        drift += dt * ease
        val now = curve.wrap(time)
        for (beat in beats) if (if (now >= before) beat.at > before && beat.at <= now else beat.at > before || beat.at <= now) perform(beat)
        val playing = gesture
        if (playing != null && !playing.loops && isPlaying && time >= playing.duration) {
            isPlaying = false
            unwind()
            if (playing.sleeps) { isAsleep = true; stir() }
        }

        val fours = value[Control.fours]
        var moving = 0f
        for (i in 0 until N) {
            val spring = SPRINGS[i]
            var goal = curve.sample(time + spring.lead, i)
            attention?.let { goal += follow(it, i, goal) }
            val off = goal - value.values[i]
            speed[i] += (spring.stiffness * off - spring.damping * speed[i]) * h
            value.values[i] += speed[i] * h
            moving = max(moving, max(abs(off) * 10, abs(speed[i])))
        }
        // Dropping onto his front paws: the weight arrives, the head dips after it.
        if (value[Control.fours] > 0.6f && fours <= 0.6f && speed[Control.fours.ordinal] > 0) kick(Control.y, -1.5f, Control.nod, 60f, -0.5f)
        fly(h)
        settle(h)
        for (i in particles.indices.reversed()) { val p = particles[i]; p.age += h; if (p.age >= p.life) particles.removeAt(i) }
        if (isAsleep && awake && (life / 1.6).toInt() != ((life - dt) / 1.6).toInt()) emit(Particle.Kind.Zed, 1)
        isStill = ease == 0f && !oneShot && moving < STILL && loose.moving < STILL && air == 0f && climb == 0f && blinks.isEmpty() && particles.isEmpty()
    }

    private fun kick(a: Control, x: Float, b: Control, y: Float, stretch: Float) {
        speed[a.ordinal] += x; speed[b.ordinal] += y; speed[Control.stretch.ordinal] += stretch
    }

    private fun perform(beat: PipLiveGesture.Beat) {
        if (beat.hop > 0 && air == 0f) {
            climb = sqrt(2 * GRAVITY * beat.hop)
            speed[Control.stretch.ordinal] += climb * 0.42f
        }
        if (beat.hearts > 0) emit(Particle.Kind.Heart, beat.hearts)
        if (beat.blinks) blink()
    }

    /** A hop is a real jump: thrown up, pulled down, and the landing goes into the legs and the body. */
    private fun fly(h: Float) {
        if (climb == 0f && air <= 0) return
        climb -= GRAVITY * h
        air += climb * h
        if (air > 0) return
        val hit = -climb
        air = 0f; climb = 0f
        kick(Control.y, -hit * 0.95f, Control.nod, hit * 16, -hit * 0.50f)
        if (hit > 1.8f) emit(Particle.Kind.Dust, 2)
    }

    private fun emit(kind: Particle.Kind, count: Int) {
        for (n in 0 until count) particles += Particle(kind, particles.size + n, if (n % 2 == 0) 1f else -1f)
    }

    /** Small things in the air: rising hearts, a puff under a landing, a sleeper's z. */
    class Particle(val kind: Kind, val index: Int, val side: Float) {
        enum class Kind(val life: Float) { Heart(1.5f), Dust(0.45f), Zed(2.6f) }
        var age = 0f
        val life get() = kind.life
    }

    // Follow-through

    /** Parts nothing steers. The end of each is a weight on a spring that lags, swings past and settles. */
    private inner class LooseParts : PipSkeleton.Loose {
        private val ends = arrayOfNulls<Vec>(Joint.entries.size)
        private val speeds = Array(Joint.entries.size) { Vec.zero }
        var h = 0f
        /** How fast the liveliest one still moves. */
        var moving = 0f

        fun clear() { ends.fill(null); speeds.fill(Vec.zero) }

        override fun follow(joint: Joint, at: Vec, turn: Turn): Turn {
            val i = joint.ordinal
            val feel = FEELS[i]!!
            val want = turn.act(arm(joint))
            val goal = at + want
            val length = want.length()
            val end = ends[i]
            if (end == null || (end - goal).length() >= 2) { ends[i] = goal; speeds[i] = Vec.zero; return turn }
            val pushed = speeds[i] + ((goal - end) * (feel.rate * feel.rate) - speeds[i] * (2 * feel.settle * feel.rate)) * h
            var way = (end + pushed * h - at).unit()
            val straight = want * (1 / length)
            val angle = angle(way, straight)
            val limit = feel.limit.radians
            if (angle > limit) way = straight.mix(way, limit / angle).unit()
            val next = at + way * length
            speeds[i] = (next - end) * (1 / h)
            ends[i] = next
            moving = max(moving, max(speeds[i].length(), (goal - next).length() * 10))
            return Turn.between(straight, way) * turn
        }

        private fun arm(joint: Joint): Vec = ARMS[joint.ordinal] ?: (skeleton.rest[joint.ordinal + 1] - skeleton.rest[joint.ordinal])
    }

    /** Springs, plus what never stops in something alive: breath, a drifting balance, darting eyes, a slow tail. */
    private fun settle(h: Float) {
        value.values.copyInto(controls.values)
        val c = controls
        val t = drift.toFloat()
        val slow = if (isAsleep) 0.62f else 1f
        val awake = if (isAsleep) 0f else 1f
        val breath = (0.5f - 0.5f * cos(t * 1.75f * slow - 0.5f * sin(t * 1.75f * slow))) * (if (isAsleep) 1.8f else 1f)
        c[Control.breath] = breath
        val sway = 0.6f * sin(t * 0.83f) + 0.4f * sin(t * 1.31f + 1)
        c[Control.x] += 0.035f * sway * awake
        c[Control.roll] += 1.1f * sway * awake
        c[Control.side] -= 1.3f * sway * awake
        c[Control.y] += 0.012f * breath * awake
        c[Control.tilt] += (1.3f * sin(t * 0.71f + 2) + 0.7f * sin(t * 1.57f)) * awake
        c[Control.yaw] += (2.2f * sin(t * 0.53f) + 1.2f * sin(t * 1.13f + 0.7f)) * awake
        c[Control.nod] += (0.9f * sin(t * 0.61f + 1) - 0.8f * breath) * awake
        c[Control.armLeft] += 2 * breath * awake
        c[Control.armRight] += 2 * breath * awake
        c[Control.tailYaw] += (7 * sin(t * 1.12f) + 3 * sin(t * 0.43f)) * (if (isAsleep) 0.15f else 1f)
        // A wag starts at the tail and ends in the hips; laughter bounces him from the belly.
        val beat = life.toFloat()
        val wag = c[Control.wag] * sin(beat * 19)
        c[Control.tailYaw] += 24 * wag
        c[Control.twist] -= 5 * wag
        c[Control.roll] += 1.6f * wag
        val shake = c[Control.laugh] * abs(sin(beat * 15))
        c[Control.y] += 0.05f * shake
        c[Control.stretch] += 0.022f * shake
        c[Control.nod] -= 3.5f * shake
        c[Control.tailCurl] += 1.4f * sin(t * 1.12f - 0.9f) * (if (isAsleep) 0.3f else 1f)
        // Eyes never hold still: every second or so they jump a little, then rest.
        val jump = floor(drift / 1.3 + 0.35 * sin(drift * 0.9)).toFloat()
        c[Control.gazeX] += 0.13f * noise(jump * 12.98f) * awake
        c[Control.gazeY] += 0.09f * noise(jump * 78.23f) * awake
        c[Control.air] = air
        var shut = 0f
        var done = true
        for (at in blinks) { shut = max(shut, lid(life - at)); if (life - at <= 0.3) done = false }
        if (done && blinks.isNotEmpty()) blinks = doubleArrayOf()
        c[Control.lidLeft] = max(c[Control.lidLeft], shut)
        c[Control.lidRight] = max(c[Control.lidRight], shut)
        c[Control.browLeft] -= shut * 0.03f
        c[Control.browRight] -= shut * 0.03f
        loose.h = h
        loose.moving = 0f
        skeleton.pose(c, loose)
    }

    /** This pose on a stance, a port of iOS `resolved(on:)`: whatever it leaves alone comes from the stance, and the body moves from where the stance has it. */
    private fun resolved(pose: PipControls, stance: PipControls): PipControls {
        if (pose.whole) return pose.copy()
        val rest = library.rest
        val usesLeft = pose[Control.armLeft] != rest[Control.armLeft]
        val usesRight = pose[Control.armRight] != rest[Control.armRight]
        val base = if (stance[Control.seated] > 0 && usesLeft && usesRight) rest else stance // a sitting Pip lifts one paw where he is and gets up for two
        val out = pose.copy()
        for (i in 0 until N) if (out.values[i] == rest.values[i]) out.values[i] = base.values[i]
        for (c in RELATIVE) out[c] = pose[c] - rest[c] + base[c]
        if (base[Control.seated] > 0) out[Control.y] = max(out[Control.y], base[Control.y] - 0.05f) // his hips are on the floor already
        if (usesLeft) out[Control.gripLeft] = 0f
        if (usesRight) { out[Control.gripRight] = 0f; out[Control.card] = 0f }
        return out
    }

    /**
     * Every control through its beats: eases in and out of holds and turns, flows straight through in-betweens, and never
     * overshoots by itself (monotone cubic); overshoot belongs to the springs.
     */
    private class Curve(start: PipControls, beats: List<PipLiveGesture.Beat> = emptyList(), private val loops: Boolean = false) {
        private val times: DoubleArray
        private val poses: Array<FloatArray>
        private val slopes: Array<FloatArray>

        init {
            val keys = beats.filter { it.at > 0 }
            times = doubleArrayOf(0.0) + keys.map { it.at }
            poses = Array(times.size) { if (it == 0) start.values.clone() else keys[it - 1].pose.values.clone() }
            slopes = Array(times.size) { FloatArray(N) }
            for (i in 1 until times.size) {
                val end = i == times.lastIndex
                if (end && !loops) continue
                val next = if (end) 2 else i + 1 // a loop's last beat is its first again
                if (next >= times.size) continue
                val a = (times[i] - times[i - 1]).toFloat()
                val b = (times[next] - times[next - 1]).toFloat()
                for (c in 0 until N) {
                    val into = (poses[i][c] - poses[i - 1][c]) / a
                    val out = (poses[next][c] - poses[next - 1][c]) / b
                    if (into * out > 0) slopes[i][c] = 3 * (a + b) / ((2 * b + a) / into + (b + 2 * a) / out)
                }
            }
            if (loops && times.size > 2) slopes[times.lastIndex].copyInto(slopes[1])
        }

        fun shift(turns: Float) { for (pose in poses) { pose[Control.turn.ordinal] += turns; pose[Control.yaw.ordinal] += turns } }

        /** A loop repeats from its first beat; the way in from the pose before it plays once. */
        fun wrap(time: Double): Double {
            val end = times.last()
            return if (loops && times.size > 2 && time > end) times[1] + (time - times[1]) % (end - times[1]) else time
        }

        fun sample(time: Double) = PipControls(FloatArray(N) { sample(time, it) })

        fun sample(at: Double, c: Int): Float {
            val time = wrap(at)
            var next = 0
            while (next < times.size && times[next] <= time) next++
            if (next == times.size) return poses[next - 1][c]
            if (next == 0) return poses[0][c]
            val i = next - 1
            val h = (times[next] - times[i]).toFloat()
            val s = (time - times[i]).toFloat() / h
            val s2 = s * s
            val s3 = s2 * s
            return (2 * s3 - 3 * s2 + 1) * poses[i][c] + (s3 - 2 * s2 + s) * h * slopes[i][c] + (3 * s2 - 2 * s3) * poses[next][c] + (s3 - s2) * h * slopes[next][c]
        }
    }

    /** A spring trails its goal; reading the curve [lead] seconds ahead makes a pose land when its beat says. */
    private class Spring(rate: Float, settle: Float, early: Double = 0.0) {
        val stiffness = rate * rate
        val damping = 2 * settle * rate
        val lead = (2 * settle / rate).toDouble() * 0.85 + early
    }

    /** How stiff, how damped, and how far it may stray in degrees. */
    private class Feel(val rate: Float, val settle: Float, val limit: Float)

    private companion object {
        val N = Control.entries.size
        const val GRAVITY = 15f
        /** Seconds he goes on breathing after something happened. */
        const val REST_AFTER = 6f
        /** Below this nothing on screen changes by a pixel. */
        const val STILL = 0.03f

        val RELATIVE = arrayOf(Control.x, Control.y, Control.z, Control.pitch, Control.bend, Control.turn, Control.footLeftX, Control.footLeftZ,
            Control.footRightX, Control.footRightZ, Control.tailYaw, Control.tailLift, Control.tailCurl, Control.tailRoll)

        /** Eyes are quickest and start first, then the face, the head, the body, the paws, and the tail last. The numbers are iOS's. */
        val SPRINGS: Array<Spring> = Array(N) { Spring(30f, 0.85f) }.also { all ->
            fun set(spring: Spring, vararg controls: Control) { for (c in controls) all[c.ordinal] = spring }
            set(Spring(17f, 0.62f), Control.x, Control.z)
            set(Spring(20f, 0.50f), Control.y)
            set(Spring(17f, 0.66f), Control.pitch, Control.roll, Control.turn)
            set(Spring(18f, 0.58f), Control.bend, Control.side, Control.twist)
            set(Spring(24f, 0.32f), Control.stretch)
            set(Spring(19f, 0.66f, 0.03), Control.yaw, Control.nod)
            set(Spring(17f, 0.55f), Control.tilt)
            set(Spring(24f, 0.45f), Control.earLeft, Control.earRight)
            set(Spring(12f, 0.55f), Control.tailYaw, Control.tailLift, Control.tailCurl, Control.tailRoll)
            set(Spring(19f, 0.60f), Control.armLeft, Control.armRight, Control.foreLeft, Control.foreRight)
            set(Spring(21f, 0.66f), Control.reachLeft, Control.reachRight)
            set(Spring(18f, 0.38f), Control.pawLeft, Control.pawRight)
            set(Spring(20f, 0.80f), Control.gripLeft, Control.gripRight, Control.fours, Control.seated, Control.curled)
            set(Spring(22f, 0.75f), Control.footLeftX, Control.footLeftY, Control.footLeftZ, Control.footRightX, Control.footRightY,
                Control.footRightZ, Control.toeLeft, Control.toeRight)
            set(Spring(52f, 0.95f, 0.07), Control.gazeX, Control.gazeY)
            set(Spring(42f, 0.95f, 0.02), Control.lidLeft, Control.lidRight, Control.smileLeft, Control.smileRight)
            set(Spring(28f, 0.50f, 0.03), Control.browLeft, Control.browRight, Control.worry, Control.wide)
            set(Spring(30f, 0.62f), Control.mouthOpen, Control.mood, Control.round)
            set(Spring(9f, 1f), Control.blush, Control.wag)
            set(Spring(26f, 0.62f), Control.liftLeft, Control.liftRight)
        }

        val FEELS = arrayOfNulls<Feel>(Joint.entries.size).also { all ->
            fun set(feel: Feel, vararg joints: Joint) { for (j in joints) all[j.ordinal] = feel }
            set(Feel(30f, 0.38f, 13f), Joint.earLeft, Joint.earRight)
            set(Feel(22f, 0.30f, 34f), Joint.earTipLeft, Joint.earTipRight)
            set(Feel(13f, 0.24f, 60f), Joint.scarfA)
            set(Feel(11f, 0.24f, 60f), Joint.scarfB)
            set(Feel(17f, 0.60f, 20f), Joint.tail1)
            set(Feel(15f, 0.55f, 20f), Joint.tail2)
            set(Feel(13.5f, 0.50f, 22f), Joint.tail3)
            set(Feel(12f, 0.46f, 22f), Joint.tail4)
            set(Feel(11f, 0.42f, 24f), Joint.tail5)
        }

        /** Where the weight hangs from a part with no joint after it. */
        val ARMS = arrayOfNulls<Vec>(Joint.entries.size).also {
            it[Joint.earTipLeft.ordinal] = Vec(-0.3f, 0.55f, 0f)
            it[Joint.earTipRight.ordinal] = Vec(0.3f, 0.55f, 0f)
            it[Joint.scarfA.ordinal] = Vec(-0.6f, -0.05f, 0f)
            it[Joint.scarfB.ordinal] = Vec(-0.33f, -0.52f, 0.04f)
            it[Joint.tail5.ordinal] = Vec(0f, 0f, -0.5f)
        }

        fun noise(x: Float): Float { val v = sin(x) * 43758.55f; return (v - floor(v)) * 2 - 1 }

        /** Lids drop in 60 ms, rest a moment and open slower. */
        fun lid(age: Double): Float = when {
            age < 0 || age > 0.24 -> 0f
            age < 0.06 -> (age / 0.06).toFloat()
            age < 0.09 -> 1f
            else -> (1 - (age - 0.09) / 0.15).toFloat().let { it * it }
        }

        fun follow(point: Pair<Float, Float>, i: Int, goal: Float) = when (i) {
            Control.gazeX.ordinal -> point.first - goal
            Control.gazeY.ordinal -> -point.second - goal
            Control.yaw.ordinal -> point.first * 22
            Control.nod.ordinal -> point.second * 16
            Control.tilt.ordinal -> point.first * 4
            else -> 0f
        }
    }
}

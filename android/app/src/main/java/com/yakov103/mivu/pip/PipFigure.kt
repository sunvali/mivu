package com.yakov103.mivu.pip

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.acos
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Everything the 3D Pip can do with his body and face, a port of iOS `PipControls`: what each one means is explained there.
 * The order is the order of `pip-live.json`, which is checked when it loads.
 */
@Suppress("EnumEntryName")
enum class Control {
    fours, seated, curled, x, y, z, turn, pitch, roll, bend, side, twist, stretch, yaw, nod, tilt, earLeft, earRight,
    tailYaw, tailLift, tailCurl, tailRoll, armLeft, foreLeft, reachLeft, pawLeft, openLeft, armRight, foreRight, reachRight, pawRight, openRight,
    gripLeft, gripRight, restX, restY, restZ, restGap, liftLeft, liftRight,
    footLeftX, footLeftY, footLeftZ, toeLeft, footRightX, footRightY, footRightZ, toeRight,
    lidLeft, lidRight, smileLeft, smileRight, wide, gazeX, gazeY, browLeft, browRight, worry, mouthOpen, mood, round, blush, adore,
    glasses, card, wag, laugh, air, breath,
}

/** One pose: a value for every [Control]. */
class PipControls(val values: FloatArray = FloatArray(Control.entries.size)) {
    operator fun get(c: Control) = values[c.ordinal]
    operator fun set(c: Control, value: Float) { values[c.ordinal] = value }
    fun copy() = PipControls(values.clone())
    /** A pose complete in itself (all fours, sitting, asleep), not a change from the stance he is on. */
    val whole get() = this[Control.fours] + this[Control.seated] + this[Control.curled] > 0
}

/** The skeleton of `pip.mesh`, in the file's order. */
@Suppress("EnumEntryName")
enum class Joint {
    hips, spine, chest, neck, head, jaw,
    earLeft, earTipLeft, armLeft, foreLeft, pawLeft, toesLeft, legLeft, shinLeft, footLeft,
    earRight, earTipRight, armRight, foreRight, pawRight, toesRight, legRight, shinRight, footRight,
    tail0, tail1, tail2, tail3, tail4, tail5, knot, scarfA, scarfB, glasses, card,
}

class Vec(val x: Float, val y: Float, val z: Float) {
    operator fun plus(o: Vec) = Vec(x + o.x, y + o.y, z + o.z)
    operator fun minus(o: Vec) = Vec(x - o.x, y - o.y, z - o.z)
    operator fun times(o: Vec) = Vec(x * o.x, y * o.y, z * o.z)
    operator fun times(s: Float) = Vec(x * s, y * s, z * s)
    fun dot(o: Vec) = x * o.x + y * o.y + z * o.z
    fun cross(o: Vec) = Vec(y * o.z - z * o.y, z * o.x - x * o.z, x * o.y - y * o.x)
    fun length() = sqrt(dot(this))
    fun unit() = this * (1 / length())
    fun mix(o: Vec, t: Float) = this + (o - this) * t

    companion object {
        val zero = Vec(0f, 0f, 0f)
        val one = Vec(1f, 1f, 1f)
        val up = Vec(0f, 1f, 0f)
        val right = Vec(1f, 0f, 0f)
        val away = Vec(0f, 0f, -1f)
        val near = Vec(0f, 0f, 1f)
        fun all(s: Float) = Vec(s, s, s)
    }
}

class Turn(val x: Float, val y: Float, val z: Float, val w: Float) {
    operator fun times(o: Turn) = Turn(
        w * o.x + x * o.w + y * o.z - z * o.y, w * o.y - x * o.z + y * o.w + z * o.x,
        w * o.z + x * o.y - y * o.x + z * o.w, w * o.w - x * o.x - y * o.y - z * o.z,
    )

    fun act(v: Vec): Vec {
        val tx = 2 * (y * v.z - z * v.y); val ty = 2 * (z * v.x - x * v.z); val tz = 2 * (x * v.y - y * v.x)
        return Vec(v.x + w * tx + y * tz - z * ty, v.y + w * ty + z * tx - x * tz, v.z + w * tz + x * ty - y * tx)
    }

    /** Halfway to [o], the short way round. */
    fun halfway(o: Turn): Turn {
        val s = if (x * o.x + y * o.y + z * o.z + w * o.w < 0) -1 else 1
        return unit(x + s * o.x, y + s * o.y, z + s * o.z, w + s * o.w)
    }

    companion object {
        val none = Turn(0f, 0f, 0f, 1f)
        fun unit(x: Float, y: Float, z: Float, w: Float): Turn {
            val k = 1 / sqrt(x * x + y * y + z * z + w * w)
            return Turn(x * k, y * k, z * k, w * k)
        }

        fun radians(angle: Float, axis: Vec): Turn {
            val s = sin(angle / 2)
            return Turn(axis.x * s, axis.y * s, axis.z * s, cos(angle / 2))
        }

        /** The shortest turn from one unit direction to another. */
        fun between(from: Vec, to: Vec): Turn {
            val c = from.cross(to)
            return unit(c.x, c.y, c.z, 1 + from.dot(to))
        }

        /** The turn whose axes are [x], [y] and [z]. */
        private fun axes(x: Vec, y: Vec, z: Vec): Turn {
            val t = x.x + y.y + z.z
            return when {
                t > 0 -> unit(y.z - z.y, z.x - x.z, x.y - y.x, 1 + t)
                x.x >= y.y && x.x >= z.z -> unit(1 + x.x - y.y - z.z, x.y + y.x, z.x + x.z, y.z - z.y)
                y.y >= z.z -> unit(x.y + y.x, 1 + y.y - x.x - z.z, y.z + z.y, z.x - x.z)
                else -> unit(z.x + x.z, y.z + z.y, 1 + z.z - x.x - y.y, x.y - y.x)
            }
        }

        /** The turn that takes the bone direction [from] to [to] and the model's front as near as it gets to [front]. */
        fun aimed(from: Vec, to: Vec, front: Vec) = frame(to, front) * frame(from, Vec.near).let { Turn(-it.x, -it.y, -it.z, it.w) }

        private fun frame(y: Vec, hint: Vec): Turn {
            var x = y.cross(hint)
            x = if (x.length() > 0.001f) x.unit() else y.cross(Vec(0.1f, 1f, 0.2f)).unit()
            return axes(x, y, x.cross(y))
        }
    }
}

internal val Float.radians get() = this * (PI / 180).toFloat()
internal fun spin(degrees: Float, axis: Vec) = Turn.radians(degrees.radians, axis)
private fun unit(v: Float) = v.coerceIn(0f, 1f)

/** Turns [PipControls] into where every bone is, a port of iOS `PipSkeleton`. Feet and gripping paws are pinned and the limbs bend to meet them. */
class PipSkeleton(private val parents: IntArray, val rest: Array<Vec>) {
    private val turn = Array(rest.size) { Turn.none }
    private val at = rest.clone()
    private val scale = Array(rest.size) { Vec.one }
    private val offset = Array(rest.size) { i -> if (parents[i] < 0) rest[i] else rest[i] - rest[parents[i]] }

    fun at(joint: Joint) = at[joint.ordinal]

    /** Swings a loose part (ears, tail, scarf) after its bone was placed. */
    fun interface Loose { fun follow(joint: Joint, at: Vec, turn: Turn): Turn }

    /** Places [joint] on its parent, turned by [to] in the room. */
    private fun hang(joint: Joint, to: Turn, shift: Vec? = null) {
        val i = joint.ordinal
        val p = parents[i]
        val out = offset[i] * scale[p]
        turn[i] = to
        at[i] = at[p] + turn[p].act(if (shift == null) out else out + shift)
        scale[i] = Vec.one
    }

    private fun settle(joint: Joint, loose: Loose?) {
        val i = joint.ordinal
        if (loose != null) turn[i] = loose.follow(joint, at[i], turn[i])
    }

    fun pose(c: PipControls, loose: Loose? = null) {
        val stage = spin(c[Control.turn], Vec.up)
        // Hips to head.
        val hips = stage * spin(c[Control.roll], Vec.away) * spin(c[Control.pitch], Vec.right)
        turn[0] = hips
        at[0] = Vec(c[Control.x], rest[0].y + c[Control.y] + c[Control.air], c[Control.z])
        val give = spin(c[Control.side] / 2, Vec.away) * spin(c[Control.bend] / 2, Vec.right) * spin(c[Control.twist] / 2, Vec.up)
        hang(Joint.spine, hips * give)
        hang(Joint.chest, turn[Joint.spine.ordinal] * give)
        val breath = c[Control.breath]
        scale[Joint.chest.ordinal] = Vec(1 + 0.035f * breath, 1 + 0.01f * breath, 1 + 0.05f * breath)
        val chest = turn[Joint.chest.ordinal]
        val head = spin(c[Control.yaw], Vec.up) * spin(c[Control.nod], Vec.right) * spin(c[Control.tilt], Vec.away)
        hang(Joint.neck, chest.halfway(head))
        hang(Joint.head, head, Vec(0f, -0.15f + 0.012f * breath, 0.05f))
        hang(Joint.jaw, head * spin(8 * c[Control.mouthOpen], Vec.right))
        hang(Joint.glasses, head)
        scale[Joint.glasses.ordinal] = Vec.all(c[Control.glasses].coerceIn(0f, 1.1f))
        ear(Joint.earLeft, Joint.earTipLeft, -1f, c[Control.earLeft], c[Control.yaw], head, loose)
        ear(Joint.earRight, Joint.earTipRight, 1f, c[Control.earRight], c[Control.yaw], head, loose)
        // Scarf.
        val knot = turn[Joint.neck.ordinal]
        hang(Joint.knot, knot)
        hang(Joint.scarfA, knot); settle(Joint.scarfA, loose)
        hang(Joint.scarfB, knot); settle(Joint.scarfB, loose)
        // The tail starts from where the hips point but keeps its own lift, so tipping forward does not fling it up.
        val level = stage * spin(c[Control.pitch] * 0.25f, Vec.right)
        hang(Joint.tail0, level * spin(c[Control.tailYaw], Vec.up) * spin(c[Control.tailLift], Vec.right) * spin(c[Control.tailRoll], Vec.away))
        for (i in TAIL.indices) {
            hang(TAIL[i], turn[TAIL[i].ordinal - 1] * spin(c[Control.tailCurl] * TAIL_CURL[i], Vec.right))
            settle(TAIL[i], loose)
        }
        // Legs reach for the floor.
        leg(Joint.legLeft, stage, c[Control.footLeftX], c[Control.footLeftY], c[Control.footLeftZ], c[Control.toeLeft], c)
        leg(Joint.legRight, stage, c[Control.footRightX], c[Control.footRightY], c[Control.footRightZ], c[Control.toeRight], c)
        // Arms: a free one is aimed from the shoulder, a gripping one is pinned to the floor or the ledge.
        arm(Joint.armLeft, -1f, stage, chest, c, Control.armLeft, unit(c[Control.gripLeft]), c[Control.liftLeft])
        arm(Joint.armRight, 1f, stage, chest, c, Control.armRight, unit(c[Control.gripRight]), c[Control.liftRight])
        // The card faces the viewer whatever the wrist does, so it tucks away while his back is turned.
        val card = Joint.card.ordinal
        turn[card] = CARD
        at[card] = at(Joint.pawRight) + Vec(0.12f, 0.42f, 0.22f)
        scale[card] = Vec.all(c[Control.card].coerceIn(0f, 1.1f) * unit((stage.act(Vec.near).z + 0.1f) / 0.5f))
    }

    private fun ear(ear: Joint, tip: Joint, side: Float, perk: Float, yaw: Float, head: Turn, loose: Loose?) {
        val fold = max(0f, -perk)
        val up = max(0f, perk)
        // Ears keep showing the viewer their open side, the way they are always drawn, however far the head turns.
        hang(ear, head * spin(-20 * sin(yaw.radians), Vec(side * 0.56f, 0.83f, 0f).unit()) * spin(side * (fold - up * 0.5f), Vec.away) * spin(-fold * 0.75f + up * 0.4f, Vec.right))
        settle(ear, loose)
        hang(tip, turn[ear.ordinal] * spin(side * fold * 0.35f, Vec.away))
        settle(tip, loose)
    }

    /** [leg], then the shin and the foot that follow it in the file. */
    private fun leg(leg: Joint, stage: Turn, x: Float, y: Float, z: Float, toe: Float, c: PipControls) {
        val shin = leg.ordinal + 1
        val foot = leg.ordinal + 2
        val lift = toe.radians
        val ankle = stage.act(Vec(x, sin(lift) * 0.24f, z + (1 - cos(lift)) * 0.24f)) + Vec(0f, rest[foot].y + y + c[Control.air], 0f)
        val out = stage * spin(x * 44, Vec.up)
        // Sitting down spreads the knees.
        val knee = out * spin((if (x < 0) -1 else 1) * 80 * (-c[Control.y] - 0.3f).coerceIn(0f, 0.6f), Vec.up)
        reach(leg.ordinal, ankle, knee.act(Vec(0f, 0.15f, 1f)), out.act(Vec.near), 1.12f)
        turn[foot] = out * spin(toe, Vec.right)
        at[foot] = at[shin] + turn[shin].act(offset[foot] * scale[shin])
        scale[foot] = Vec.one
    }

    /** [arm], then the forearm, paw and toes that follow it in the file; [first] is its first control, the next four follow. */
    private fun arm(arm: Joint, side: Float, stage: Turn, chest: Turn, c: PipControls, first: Control, grip: Float, lift: Float) {
        val upper = arm.ordinal
        val fore = upper + 1
        val paw = upper + 2
        val toes = upper + 3
        val v = c.values
        val k = first.ordinal
        val raise = v[k]
        val a = raise.radians
        val f = v[k + 1].radians
        val spread = unit(v[k + 4])
        hang(arm, chest)
        val aim = chest.act(Vec(side * sin(a) * cos(f), -cos(a), sin(a) * sin(f) + 0.05f))
        val free = at[upper] + aim * (1.12f * v[k + 2])
        val spot = stage.act(Vec(c[Control.restX] + side * c[Control.restGap], 0f, c[Control.restZ] + 0.25f * lift)) +
            Vec(0f, 0.23f + c[Control.restY] + c[Control.air] + lift, 0f)
        val up = unit((raise - 40) / 60)
        val elbow = chest.act(Vec(side * 0.9f, -0.5f - up * 0.6f, -0.9f + up * 0.7f)).mix(stage.act(Vec(side * 0.25f, 0f, -1f)), grip)
        // Palms face the body when an arm hangs, and the viewer when a paw opens.
        val palm = chest.act(Vec(-side * 0.8f, 0f, -0.6f)).mix(Vec(0.05f, 0f, 1f), spread).mix(stage.act(Vec(0f, -1f, -0.35f)), grip).unit()
        reach(upper, free.mix(spot, grip), elbow, palm, 1.35f + 0.2f * grip)
        // On all fours the arms are front legs, and as sturdy.
        val sturdy = Vec(1f, 1 + 0.2f * grip, 1 + 0.2f * grip)
        scale[upper] *= sturdy
        scale[fore] *= sturdy
        val bone = offset[paw].unit()
        val bent = Turn.radians(-side * v[k + 3].radians, Vec.near).act(turn[fore].act(bone))
        val flat = stage.act(Vec(side * 0.05f, -0.16f - 3 * lift, 1f))
        turn[paw] = Turn.aimed(bone, bent.mix(flat, grip).unit(), palm)
        at[paw] = at[fore] + turn[fore].act(offset[paw] * scale[fore].y)
        scale[paw] = Vec.all(1 - 0.3f * grip) // a hand is bigger than a foot
        val curl = (1 - spread) * (1 - grip) * 16
        hang(Joint.entries[toes], turn[paw] * Turn.radians(curl.radians * side, (offset[paw].cross(Vec.away) * side).unit()))
        // Closed, the toes tuck into a round little paw.
        scale[toes] = scale[paw] * Vec(0.62f, 0.46f, 1.45f).mix(Vec.all(1.04f), spread)
    }

    /** Two bones, [upper] and the next, to a point: bends towards [knee], and stretches a little past straight up to [most]. */
    private fun reach(upper: Int, goal: Vec, knee: Vec, front: Vec, most: Float) {
        val lower = upper + 1
        val parent = parents[upper]
        val from = at[parent] + turn[parent].act(offset[upper])
        val first = offset[lower]
        val second = offset[lower + 1]
        val line = goal - from
        val distance = max(line.length(), 0.05f)
        val longer = (distance / ((first.length() + second.length()) * 0.999f)).coerceIn(1f, most)
        val a = first.length() * longer
        val b = second.length() * longer
        val d = min(max(distance, abs(a - b) + 0.02f), (a + b) * 0.999f)
        val way = line * (1 / distance)
        val along = (a * a + d * d - b * b) / (2 * d)
        var pole = knee - way * knee.dot(way)
        pole = if (pole.length() > 0.001f) pole.unit() else Vec.near
        val joint = from + way * along + pole * sqrt(max(0f, a * a - along * along))
        turn[upper] = Turn.aimed(first.unit(), (joint - from).unit(), front)
        turn[lower] = Turn.aimed(second.unit(), (from + way * d - joint).unit(), front)
        at[upper] = from
        at[lower] = joint
        scale[upper] = Vec.all(longer)
        scale[lower] = Vec.all(longer)
    }

    /** What each vertex is moved by, squashed or stretched from the floor up: three rows of four for every joint. */
    fun matrices(stretch: Float, out: FloatArray) {
        val tall = 1 + stretch
        val thin = 1 / sqrt(tall)
        val hips = at[0]
        for (i in rest.indices) {
            val q = turn[i]; val s = scale[i]; val r = rest[i]; val p = at[i]; val o = i * 12
            row(out, o, 1 - 2 * (q.y * q.y + q.z * q.z), 2 * (q.x * q.y - q.w * q.z), 2 * (q.x * q.z + q.w * q.y), s, r, p.x, thin, hips.x * (1 - thin))
            row(out, o + 4, 2 * (q.x * q.y + q.w * q.z), 1 - 2 * (q.x * q.x + q.z * q.z), 2 * (q.y * q.z - q.w * q.x), s, r, p.y, tall, 0f)
            row(out, o + 8, 2 * (q.x * q.z - q.w * q.y), 2 * (q.y * q.z + q.w * q.x), 1 - 2 * (q.x * q.x + q.y * q.y), s, r, p.z, thin, hips.z * (1 - thin))
        }
    }

    private fun row(out: FloatArray, o: Int, x: Float, y: Float, z: Float, s: Vec, r: Vec, at: Float, squash: Float, shift: Float) {
        out[o] = squash * x * s.x
        out[o + 1] = squash * y * s.y
        out[o + 2] = squash * z * s.z
        out[o + 3] = squash * (at - x * s.x * r.x - y * s.y * r.y - z * s.z * r.z) + shift
    }

    private companion object {
        val TAIL = arrayOf(Joint.tail1, Joint.tail2, Joint.tail3, Joint.tail4, Joint.tail5)
        val TAIL_CURL = floatArrayOf(0.5f, 0.8f, 1f, 1.3f, 1.5f)
        val CARD = spin(-14f, Vec.up) * spin(6f, Vec.away)
    }
}

/** The angle between two unit directions. */
internal fun angle(a: Vec, b: Vec) = acos(a.dot(b).coerceIn(-1f, 1f))

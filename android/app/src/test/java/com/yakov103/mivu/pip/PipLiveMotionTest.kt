package com.yakov103.mivu.pip

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.float
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PipLiveMotionTest {
    private val loader = javaClass.classLoader!!
    private val library = PipLiveLibrary.load(loader.getResource("pip/pip-live.json")!!.readText())
    private val mesh = PipMesh.parse(loader.getResource("pip/pip.mesh")!!.readBytes())
    private fun motion(stance: PipStance = PipStance.Sitting) = PipLiveMotion(library, mesh.skeleton()).also { it.rest(stance) }
    private fun PipLiveMotion.run(seconds: Double) = repeat((seconds * 60).toInt()) { advance(1.0 / 60) }

    /** `fixtures/pip-live/motion.json` was written by the iOS code playing the same gestures. */
    @Test fun movesAsOnIos() {
        val matrices = FloatArray(Joint.entries.size * 12)
        for (case in Json.parseToJsonElement(loader.getResource("pip-live/motion.json")!!.readText()).jsonArray.map { it.jsonObject }) {
            val name = case.getValue("gesture").jsonPrimitive.content
            val motion = motion(PipStance.valueOf(case.getValue("stance").jsonPrimitive.content.replaceFirstChar { it.uppercase() }))
            motion.play(library.named(name))
            if (name == "attentive") motion.look(0.5f to 0.8f)
            for ((k, moment) in case.getValue("moments").jsonArray.map { it.jsonObject }.withIndex()) {
                motion.stir() // iOS never comes to rest
                repeat(40) { motion.advance(1.0 / 60) }
                val where = "$name after ${(k + 1) * 40} frames"
                for ((i, want) in moment.getValue("controls").jsonArray.withIndex()) {
                    val now = motion.controls.values[i]
                    assertEquals("$where: ${Control.entries[i]}", want.jsonPrimitive.float, now, 0.03f)
                }
                assertEquals(where, moment.getValue("particles").jsonPrimitive.int, motion.particles.size)
                motion.skeleton.matrices(motion.controls[Control.stretch], matrices)
                for ((joint, want) in moment.getValue("bones").jsonObject) for ((i, number) in want.jsonArray.withIndex()) {
                    // The fixture lists columns, the app sends rows.
                    assertEquals("$where: $joint $i", number.jsonPrimitive.float, matrices[Joint.valueOf(joint).ordinal * 12 + i % 3 * 4 + i / 3], 0.02f)
                }
            }
        }
    }

    @Test fun everyGestureEndsAtRestAndThenNothingMoves() {
        for (gesture in library.gestures.values) {
            val motion = motion(if (gesture.name.startsWith("pr")) PipStance.Presenting else PipStance.Sitting)
            motion.play(gesture)
            motion.run(gesture.duration + 1)
            assertEquals(gesture.name, gesture.loops, motion.isPlaying)
            assertEquals(gesture.name, gesture.sleeps, motion.isAsleep)
            motion.run(14.0)
            assertTrue("${gesture.name} still moves", motion.isStill)
            val bones = FloatArray(Joint.entries.size * 12).also { motion.skeleton.matrices(motion.controls[Control.stretch], it) }
            motion.advance(1.0 / 60)
            val next = FloatArray(bones.size).also { motion.skeleton.matrices(motion.controls[Control.stretch], it) }
            for (i in bones.indices) assertEquals(gesture.name, bones[i], next[i], 0.002f)
        }
    }

    @Test fun anIdleBeatMovesHimOnlyForItsOwnLength() {
        val motion = motion()
        motion.run(20.0)
        assertTrue(motion.isStill)
        motion.blink()
        assertFalse(motion.isStill)
        motion.run(0.5)
        assertTrue(motion.isStill)
        val ears = library.named("idle-ear-flick")
        motion.play(ears)
        motion.run(ears.duration + 2.5)
        assertTrue(motion.isStill)
    }

    @Test fun coachThinkingGoesOn() {
        val motion = motion(PipStance.Peeking)
        motion.play(library.named("thinking"))
        motion.restless = true
        motion.run(60.0)
        assertFalse(motion.isStill)
        motion.restless = false
        motion.run(12.0)
        assertTrue(motion.isStill)
    }

    /** Idle beats can come sooner than he settles: if each renewed his awake time he would never rest. */
    @Test fun idleBeatsDoNotKeepHimAwake() {
        val motion = motion()
        motion.stir()
        for (beat in 0 until 8) {
            motion.play(library.named(if (beat % 2 == 0) "idle-ear-flick" else "idle-weight-shift"))
            motion.run(5.9)
            if (beat > 1) assertTrue("beat $beat", motion.isStill)
        }
    }
}

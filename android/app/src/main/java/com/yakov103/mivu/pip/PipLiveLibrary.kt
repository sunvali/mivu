package com.yakov103.mivu.pip

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/** A gesture of the 3D Pip: the poses he hits and when. [PipLiveMotion] supplies everything between and after them. */
class PipLiveGesture(val name: String, val loops: Boolean, val sleeps: Boolean, val wakes: Boolean, val beats: List<Beat>, /** Slow enough for fewer frames. */ val gentle: Boolean = loops) {
    class Beat(val at: Double, val pose: PipControls, val hop: Float, val spin: Float, val hearts: Int, val blinks: Boolean)
    val duration get() = beats.last().at
    /** Something he does by himself while nothing happens: it leaves him as settled as he was, where anything else keeps him awake a while. */
    val idles get() = name.startsWith("idle-") || name == "asleep-ear-flick" || name == "rest"
}

/** What Pip does when no gesture asks for more: sitting on Today and in setup, leaning on Coach's field, showing the chart on Progress. */
enum class PipStance(val frame: PipFrameBox) {
    Sitting(PipFrameBox(-2.39f, -0.24f, 4.05f, 4.6f)),
    /** Coach cuts him off at the field he leans on. */
    Peeking(PipFrameBox(-2.05f, 1.39f, 3.95f, 4.1f)),
    Presenting(PipFrameBox(-2.30f, -0.24f, 4.93f, 5.6f));

    /** The frame, and room for what reaches past it: raised paws, hops and hearts. */
    val stage = (if (name == "Peeking") 0f else 0.2f).let { below -> PipFrameBox(frame.x - 0.9f, frame.y - below, frame.width + 1.8f, frame.height + below + 1.5f) } // not shown: his stance
}

/** A part of Pip's world in model units, y up from [y]. */
data class PipFrameBox(val x: Float, val y: Float, val width: Float, val height: Float)

/** The 3D Pip's gestures and stances, written from the iOS source by `design-system/mivu/characters/pip/model/build.sh android`. */
class PipLiveLibrary(val gestures: Map<String, PipLiveGesture>, val rest: PipControls, private val stances: Map<String, PipControls>) {
    fun stance(name: String) = stances.getValue(name)
    fun named(name: String) = gestures[name] ?: error("no gesture $name")

    /** Back to the resting stance. */
    val back = PipLiveGesture("rest", loops = false, sleeps = false, wakes = true, listOf(PipLiveGesture.Beat(0.3, rest, 0f, 0f, 0, false)))

    /**
     * [named], but reading his chart on Progress is one pass and back to rest, not a loop: he then rests and idles there as he does
     * on Today, so an open Progress costs nothing.
     */
    fun playable(name: String): PipLiveGesture = named(name).let {
        if (!it.name.startsWith("presenting")) it
        else PipLiveGesture(it.name, loops = false, sleeps = false, wakes = true, it.beats + PipLiveGesture.Beat(it.duration + 0.6, rest, 0f, 0f, 0, false), gentle = true)
    }

    /** The pose a still Pip holds for a gesture: the one that tells it best. */
    fun stillPose(name: String) = named(name).let { if (it.loops) it.beats[0].pose else it.beats[it.beats.size / 2].pose }

    companion object {
        private val json = Json { ignoreUnknownKeys = true }

        fun load(text: String): PipLiveLibrary {
            val file = json.decodeFromString<FileDto>(text)
            check(file.controls == Control.entries.map { it.name }) { "pip-live.json has other controls" }
            fun pose(changes: Map<String, Float>) = PipControls(file.rest.toFloatArray()).also { for ((name, value) in changes) it[Control.valueOf(name)] = value }
            return PipLiveLibrary(
                file.gestures.associate { g ->
                    g.name to PipLiveGesture(g.name, g.loops, g.sleeps, g.wakes, g.beats.map { PipLiveGesture.Beat(it.at, pose(it.pose), it.hop, it.spin, it.hearts, it.blinks) })
                },
                pose(emptyMap()), file.stances.mapValues { pose(it.value) },
            )
        }
    }

    @Serializable private class FileDto(val controls: List<String>, val rest: List<Float>, val stances: Map<String, Map<String, Float>>, val gestures: List<GestureDto>)
    @Serializable private class GestureDto(val name: String, val loops: Boolean, val sleeps: Boolean, val wakes: Boolean, val beats: List<BeatDto>)
    @Serializable private class BeatDto(val at: Double, val pose: Map<String, Float>, val hop: Float = 0f, val spin: Float = 0f, val hearts: Int = 0, val blinks: Boolean = false)
}

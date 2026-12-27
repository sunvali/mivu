package com.yakov103.mivu.pip

import android.graphics.SurfaceTexture
import android.opengl.EGLSurface
import android.os.Handler
import android.os.Looper
import android.view.Choreographer
import android.view.TextureView

/**
 * The 3D Pip of one screen. The main thread only sends wishes; he moves and is drawn on the thread of [PipStage], once per
 * screen refresh at most, and not at all while nothing about him changes.
 */
class LiveBody(private val stage: PipStage) : PipBody {
    /** Frames drawn so far, for tests and the phone check. */
    @Volatile var frames = 0L
        private set

    private val main = Handler(Looper.getMainLooper())
    private val actor = Actor()
    private var done: ((Boolean) -> Unit)? = null
    private var turn = 0

    override val pending get() = 0

    private fun tell(wish: Actor.() -> Unit) { stage.handler.post { actor.wish() } }

    override fun rest(surface: CompanionSurface) = tell { motion.rest(surface.stance); show() }

    override fun hold(surface: CompanionSurface, moment: PipMoment?, gaze: Pair<Float, Float>?) = tell {
        motion.rest(surface.stance)
        val pose = moment?.let { stage.library.stillPose(it.gesture).copy() } ?: stage.library.rest.copy()
        if (gaze != null) { pose[Control.gazeX] = gaze.first; pose[Control.gazeY] = -gaze.second }
        motion.hold(pose)
        show()
    }

    override fun start() = tell { live = true; motion.stir(); wake() }

    override fun stop() {
        finish(false)
        tell { live = false }
    }

    override fun play(gesture: String?, gaze: Pair<Float, Float>?, done: (finished: Boolean) -> Unit) {
        finish(false)
        this.done = done
        val token = turn
        tell {
            val wanted = if (gesture == null) stage.library.back else stage.library.playable(gesture)
            motion.restless = gesture == PipMoment.Thinking.gesture
            motion.play(wanted)
            if (!wanted.idles) motion.stir()
            if (gaze != null) motion.look(gaze)
            ended = { main.post { if (token == turn) finish(true) } }
            wake()
        }
    }

    override fun look(point: Pair<Float, Float>?) = tell { motion.look(point); wake() }
    override fun blink(double: Boolean) = tell { motion.blink(double); wake() }

    /** The still picture is gone from under him, so he may move: until then the two show the same pose and nobody sees double. */
    fun seen() = tell { seen = true; wake() }

    fun setDark(dark: Boolean) = tell { if (this.dark != dark) { this.dark = dark; show() } }
    fun setCalm(calm: Boolean) = tell { motion.calm = calm }

    /** Reports once per [play]: true when it played out, false when something else took over. A loop only ever ends that way. */
    private fun finish(finished: Boolean) {
        turn++
        val ending = done
        done = null
        ending?.invoke(finished)
    }

    /** Gives him the view's picture to draw into; [box] is the part of his world the view covers, and [shown] hears when he can be seen there. */
    fun listener(box: PipFrameBox, shown: (Boolean) -> Unit) = object : TextureView.SurfaceTextureListener {
        override fun onSurfaceTextureAvailable(texture: SurfaceTexture, width: Int, height: Int) {
            tell { attach(texture, box, width, height) }
        }
        override fun onSurfaceTextureSizeChanged(texture: SurfaceTexture, width: Int, height: Int) = tell {
            if (texture === this.texture) { this.width = width; this.height = height; show(); show() } // some drivers resize only after the next frame
        }
        override fun onSurfaceTextureUpdated(texture: SurfaceTexture) = shown(true)
        /** His thread may be drawing into it right now, so it lets go of the texture itself. */
        override fun onSurfaceTextureDestroyed(texture: SurfaceTexture): Boolean {
            shown(false)
            tell { detach(texture); texture.release() }
            return false
        }
    }

    /** Everything that lives on his own thread. */
    private inner class Actor : Choreographer.FrameCallback {
        val motion = stage.motion()
        var live = false
        var dark = false
        var ended: (() -> Unit)? = null
        var texture: SurfaceTexture? = null
        var box = PipStance.Sitting.frame
        var width = 0
        var height = 0
        private var surface: EGLSurface? = null
        var seen = false
        private var scheduled = false
        private var last = 0L

        fun attach(texture: SurfaceTexture, box: PipFrameBox, width: Int, height: Int) {
            this.texture?.let(::detach)
            this.texture = texture
            this.box = box
            this.width = width
            this.height = height
            seen = false
            if (!motion.isPlaying && !motion.isAsleep) motion.rest(motion.stance) // the pose of the still picture
            guard { surface = stage.renderer.surface(texture) }
            show()
        }

        fun detach(texture: SurfaceTexture) {
            if (texture !== this.texture) return
            surface?.let(stage.renderer::release)
            surface = null
            this.texture = null
        }

        /** Runs him until he is still again. Without a picture to draw into he waits, so a greeting is never spent unseen. */
        fun wake() {
            if (scheduled || !live || !seen || surface == null) return
            scheduled = true
            last = 0
            Choreographer.getInstance().postFrameCallback(this)
        }

        override fun doFrame(now: Long) {
            scheduled = false
            if (!live || surface == null) return
            val since = (now - last) / 1e9
            // Screens refresh 60 to 120 times a second; a slower pace takes the refresh nearest to it.
            val due = last == 0L || since > 1 / pace() - 0.004
            if (due) {
                val wasPlaying = motion.isPlaying
                motion.advance(if (last == 0L) 1.0 / 60 else since)
                last = now
                show()
                if (wasPlaying && !motion.isPlaying) ended?.let { ended = null; it() }
            }
            if (surface != null && !(due && motion.isStill)) { scheduled = true; Choreographer.getInstance().postFrameCallback(this) }
        }

        /** Frames a second: every refresh for a performance; loops, breath and drift are slow enough for less, and a sleeper needs least of all. */
        private fun pace() = when {
            motion.isPerforming -> if (motion.calm) 30.0 else 1000.0
            motion.isAsleep || motion.calm -> 20.0
            else -> 30.0
        }

        fun show() {
            val surface = surface ?: return
            guard { stage.renderer.draw(surface, motion, box, width, height, dark); frames++; stage.shown() }
        }

        private fun guard(work: () -> Unit) {
            try { work() } catch (error: PipGraphicsException) {
                texture?.let(::detach)
                PipStage.fail(error)
            }
        }
    }
}

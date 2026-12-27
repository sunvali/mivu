package com.yakov103.mivu.pip

import android.content.res.AssetManager
import android.graphics.SurfaceTexture
import android.opengl.EGL14
import android.opengl.EGLConfig
import android.opengl.EGLContext
import android.opengl.EGLExt
import android.opengl.EGLSurface
import android.opengl.GLES30.*
import android.opengl.Matrix
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

/** Pip cannot be drawn in 3D on this phone; the flat Pip takes over. */
class PipGraphicsException(message: String) : Exception(message)

/**
 * Draws the 3D Pip with OpenGL ES 3.0, a port of iOS `PipRenderer`: one skinned mesh, painted by `pip.frag` from the pose
 * alone, with no textures. One for the process, made and used only on the thread of [PipStage].
 */
class PipRenderer(assets: AssetManager, mesh: PipMesh, library: PipLiveLibrary) {
    private val display = EGL14.eglGetDisplay(EGL14.EGL_DEFAULT_DISPLAY)
    private val config: EGLConfig
    private val context: EGLContext
    private val offscreen: EGLSurface
    private val body: Int
    private val motes: Int
    private val bodyArray: Int
    private val emptyArray: Int
    private val bonesBuffer: Int
    private val side: Side?
    private val bodyUniforms: Uniforms
    private val moteUniforms: Uniforms
    private val vertexCount = mesh.vertexCount
    /** The chart card is the last thing in the mesh. It has see-through corners, so it is drawn by itself, and only on Progress. */
    private val bodyIndices = mesh.indexCount - CARD_INDICES

    /** For each sculpted body, what takes its bones back to where they rest. */
    private val undo = PipMesh.SCULPTED.map { name ->
        val skeleton = mesh.skeleton()
        skeleton.pose(library.stance(name))
        FloatArray(JOINTS * 12).also { skeleton.matrices(0f, it); for (i in 0 until JOINTS) invert(it, i * 12) }
    }
    private val bones = FloatArray(JOINTS * 12)
    private val rows = ByteBuffer.allocateDirect(4 * JOINTS * 12 * 4).order(ByteOrder.nativeOrder()).asFloatBuffer()
    private val view = FloatArray(16)
    private val lens = FloatArray(16)
    private val aim = FloatArray(16)
    private val blend = FloatArray(3)
    private val floating = FloatArray(MAX_MOTES * 8)

    init {
        val version = IntArray(2)
        need(EGL14.eglInitialize(display, version, 0, version, 1), "no display") // not shown: for the log
        // The multisampled picture and the depth only ever live in the GPU's tile memory on phones, so they cost no RAM.
        val smooth = choose(depth = 24, samples = 4) ?: choose(depth = 16, samples = 4)
        // A few phones, and the emulator, cannot smooth a view's own edges: there he is drawn in [side] first and copied over.
        config = smooth ?: choose(depth = 0, samples = 0) ?: throw PipGraphicsException("no surface")
        side = if (smooth == null) Side() else null
        context = EGL14.eglCreateContext(display, config, EGL14.EGL_NO_CONTEXT, intArrayOf(EGL14.EGL_CONTEXT_CLIENT_VERSION, 3, EGL14.EGL_NONE), 0)
        need(context != EGL14.EGL_NO_CONTEXT, "no OpenGL ES 3 context") // not shown: for the log
        offscreen = EGL14.eglCreatePbufferSurface(display, config, intArrayOf(EGL14.EGL_WIDTH, PROBE, EGL14.EGL_HEIGHT, PROBE, EGL14.EGL_NONE), 0)
        need(offscreen != EGL14.EGL_NO_SURFACE && EGL14.eglMakeCurrent(display, offscreen, offscreen, context), "no offscreen surface") // not shown: for the log

        fun source(name: String) = assets.open("pip/$name").use { it.readBytes().decodeToString() }
        body = program(source("pip.vert"), source("pip.frag"))
        motes = program(source("mote.vert"), source("mote.frag"))
        val ids = IntArray(4)
        glGenVertexArrays(2, ids, 0)
        bodyArray = ids[0]
        emptyArray = ids[1]
        glGenBuffers(4, ids, 0)
        val (vertices, shapes, indices, uniformBones) = ids
        bonesBuffer = uniformBones
        glBindVertexArray(bodyArray)
        glBindBuffer(GL_ARRAY_BUFFER, vertices)
        glBufferData(GL_ARRAY_BUFFER, mesh.vertices.capacity(), mesh.vertices, GL_STATIC_DRAW)
        glVertexAttribPointer(0, 3, GL_FLOAT, false, PipMesh.VERTEX, 0)
        glVertexAttribPointer(1, 4, GL_BYTE, false, PipMesh.VERTEX, 12)
        glVertexAttribPointer(2, 2, GL_HALF_FLOAT, false, PipMesh.VERTEX, 16)
        glVertexAttribIPointer(3, 4, GL_UNSIGNED_BYTE, PipMesh.VERTEX, 20)
        glVertexAttribPointer(4, 4, GL_UNSIGNED_BYTE, true, PipMesh.VERTEX, 24)
        for (i in 0..4) glEnableVertexAttribArray(i)
        // Only the first vertices are sculpted, but every index must point inside the buffer, so each body gets a full one.
        val full = mesh.vertexCount * PipMesh.SHAPE
        glBindBuffer(GL_ARRAY_BUFFER, shapes)
        glBufferData(GL_ARRAY_BUFFER, mesh.shapes.size * full, null, GL_STATIC_DRAW)
        for ((j, shape) in mesh.shapes.withIndex()) {
            glBufferSubData(GL_ARRAY_BUFFER, j * full, shape.capacity(), shape)
            val first = 5 + 3 * j
            glVertexAttribPointer(first, 3, GL_FLOAT, false, PipMesh.SHAPE, j * full)
            glVertexAttribIPointer(first + 1, 4, GL_UNSIGNED_INT, PipMesh.SHAPE, j * full + 12)
            glVertexAttribPointer(first + 2, 4, GL_UNSIGNED_BYTE, true, PipMesh.SHAPE, j * full + 28)
        }
        glBindBuffer(GL_ELEMENT_ARRAY_BUFFER, indices)
        glBufferData(GL_ELEMENT_ARRAY_BUFFER, mesh.indices.capacity(), mesh.indices, GL_STATIC_DRAW)
        glBindVertexArray(0)
        glBindBuffer(GL_UNIFORM_BUFFER, bonesBuffer)
        glBufferData(GL_UNIFORM_BUFFER, rows.capacity() * 4, null, GL_DYNAMIC_DRAW)
        glBindBufferBase(GL_UNIFORM_BUFFER, 0, bonesBuffer)
        glUniformBlockBinding(body, glGetUniformBlockIndex(body, "Bones"), 0) // not shown: a name in the shader
        bodyUniforms = Uniforms(body)
        moteUniforms = Uniforms(motes)
        glUseProgram(body)
        glUniform1i(bodyUniforms["uShaped"], mesh.shapedCount)
        glBlendFuncSeparate(GL_SRC_ALPHA, GL_ONE_MINUS_SRC_ALPHA, GL_ONE, GL_ONE_MINUS_SRC_ALPHA)
        glClearColor(0f, 0f, 0f, 0f)
        val error = glGetError()
        if (error != GL_NO_ERROR) throw PipGraphicsException("setup failed ($error)")
    }

    // Surfaces

    fun surface(texture: SurfaceTexture): EGLSurface {
        val made = EGL14.eglCreateWindowSurface(display, config, texture, intArrayOf(EGL14.EGL_NONE), 0)
        need(made != null && made != EGL14.EGL_NO_SURFACE, "no window surface") // not shown: for the log
        return made
    }

    fun release(surface: EGLSurface) {
        EGL14.eglMakeCurrent(display, offscreen, offscreen, context)
        EGL14.eglDestroySurface(display, surface)
    }

    /** Draws one frame into [surface] and puts it on screen. [box] is the part of his world to show. */
    fun draw(surface: EGLSurface, motion: PipLiveMotion, box: PipFrameBox, width: Int, height: Int, dark: Boolean) {
        need(EGL14.eglMakeCurrent(display, surface, surface, context), "surface lost") // not shown: for the log
        // We keep our own time, so a busy app skips a frame of Pip instead of making this thread wait.
        EGL14.eglSwapInterval(display, 0)
        paint(motion, box, width, height, dark)
        need(EGL14.eglSwapBuffers(display, surface), "frame lost") // not shown: for the log
    }

    /** Milliseconds this phone needs for a frame of [motion], finished by the GPU, away from the screen. */
    fun probe(motion: PipLiveMotion): Double {
        need(EGL14.eglMakeCurrent(display, offscreen, offscreen, context), "surface lost") // not shown: for the log
        val times = List(30) {
            val start = System.nanoTime()
            motion.advance(1.0 / 60)
            paint(motion, motion.stance.frame, PROBE, PROBE, dark = false)
            glFinish()
            (System.nanoTime() - start) / 1e6
        }
        return times.min() // the others wait for a sleeping GPU, for code not compiled yet, or for the app starting up beside this
    }

    /** The picture of one frame, bottom row first, for tests. */
    fun pixels(motion: PipLiveMotion, dark: Boolean, box: PipFrameBox = motion.stance.frame): ByteBuffer {
        need(EGL14.eglMakeCurrent(display, offscreen, offscreen, context), "surface lost") // not shown: for the log
        paint(motion, box, PROBE, PROBE, dark)
        return ByteBuffer.allocateDirect(PROBE * PROBE * 4).also { glReadPixels(0, 0, PROBE, PROBE, GL_RGBA, GL_UNSIGNED_BYTE, it) }
    }

    // Drawing

    private fun paint(motion: PipLiveMotion, box: PipFrameBox, width: Int, height: Int, dark: Boolean) {
        val c = motion.controls
        val skeleton = motion.skeleton
        side?.open(width, height)
        glViewport(0, 0, width, height)
        glDepthMask(true)
        glClear(GL_COLOR_BUFFER_BIT or GL_DEPTH_BUFFER_BIT)
        aimCamera(box)

        // The soft shadow first, under everything.
        val hips = skeleton.at(Joint.hips)
        val chest = skeleton.at(Joint.chest)
        val near = 1 - 0.45f * min(1f, c[Control.air])
        val spread = 1.05f + 0.5f * abs(chest.x - hips.x) + 0.45f * c[Control.fours] + 0.35f * c[Control.curled]
        mote(0, (hips.x + chest.x) / 2, 0f, (hips.z + chest.z) / 2 + 0.15f, spread * near, 3f, 0f, 1f, 0.85f * near)
        drawMotes(1, dark)

        glUseProgram(body)
        glBindVertexArray(bodyArray)
        glUniformMatrix4fv(bodyUniforms["uView"], 1, false, view, 0)
        glUniform4f(bodyUniforms["uEyes"], c[Control.lidLeft], c[Control.lidRight], c[Control.smileLeft], c[Control.smileRight])
        glUniform4f(bodyUniforms["uBrows"], c[Control.browLeft], c[Control.browRight], c[Control.worry], c[Control.worry])
        glUniform4f(bodyUniforms["uLook"], c[Control.gazeX], c[Control.gazeY], c[Control.wide], max(0f, c[Control.mouthOpen]))
        glUniform4f(bodyUniforms["uMood"], c[Control.mood], c[Control.round], c[Control.blush], c[Control.adore])
        glUniform2f(bodyUniforms["uRaised"], (1 - c[Control.gripLeft]).coerceIn(0f, 1f), (1 - c[Control.gripRight]).coerceIn(0f, 1f))
        wear(c)
        skeleton.matrices(c[Control.stretch], bones)
        rows.clear()
        rows.put(bones)
        for (j in undo.indices) {
            val first = 5 + 3 * j
            // A body he does not wear costs nothing: its vertices are not even read.
            for (i in first..first + 2) if (blend[j] > 0) glEnableVertexAttribArray(i) else glDisableVertexAttribArray(i)
            if (blend[j] > 0) { rows.position((j + 1) * JOINTS * 12); for (i in 0 until JOINTS) putProduct(i * 12, undo[j]) }
        }
        rows.clear()
        glUniform3fv(bodyUniforms["uBlend"], 1, blend, 0)
        glBindBuffer(GL_UNIFORM_BUFFER, bonesBuffer)
        glBufferData(GL_UNIFORM_BUFFER, rows.capacity() * 4, rows, GL_DYNAMIC_DRAW)
        glEnable(GL_DEPTH_TEST)
        glDisable(GL_BLEND)
        glDrawRangeElements(GL_TRIANGLES, 0, vertexCount - 1, bodyIndices, GL_UNSIGNED_SHORT, 0)
        glEnable(GL_BLEND)
        if (c[Control.card] > 0.01f) glDrawElements(GL_TRIANGLES, CARD_INDICES, GL_UNSIGNED_SHORT, bodyIndices * 2)
        glDisable(GL_DEPTH_TEST)

        val count = min(motion.particles.size, MAX_MOTES)
        if (count > 0) {
            for (i in 0 until count) mote(i, motion.particles[i], skeleton.at(Joint.head))
            drawMotes(count, dark)
        }
        glBindVertexArray(0)
        if (side != null) side.copy(width, height)
        else glInvalidateFramebuffer(GL_FRAMEBUFFER, 1, DISCARDED, 0) // nothing reads the depth again, so a tiled GPU need not write it to memory
    }

    private fun drawMotes(count: Int, dark: Boolean) {
        glDisable(GL_DEPTH_TEST)
        glEnable(GL_BLEND)
        glUseProgram(motes)
        glBindVertexArray(emptyArray)
        glUniformMatrix4fv(moteUniforms["uView"], 1, false, view, 0)
        glUniform1f(moteUniforms["uDark"], if (dark) 1f else 0f)
        glUniform4fv(moteUniforms["uMotes"], count * 2, floating, 0)
        glDrawArraysInstanced(GL_TRIANGLE_STRIP, 0, 4, count)
    }

    /** How much of each sculpted body shows. Halfway between two bodies is neither, so the change happens inside a few fast frames. */
    private fun wear(c: PipControls) {
        val fours = max(0f, c[Control.fours])
        val seated = max(0f, c[Control.seated])
        val curled = max(0f, c[Control.curled])
        val any = ((fours + seated + curled - 0.5f) / 0.3f).coerceIn(0f, 1f)
        val a = fours * fours * fours
        val b = seated * seated * seated
        val d = curled * curled * curled
        val share = any * any * (3 - 2 * any) / max(a + b + d, 0.001f)
        blend[0] = a * share; blend[1] = b * share; blend[2] = d * share
        for (i in 0..2) if (blend[i] < 0.001f) blend[i] = 0f
    }

    /** A long lens a little above him: depth without distortion. */
    private fun aimCamera(box: PipFrameBox) {
        val distance = 26f
        val near = 16f
        val far = 36f
        lens.fill(0f)
        lens[0] = 2 * distance / box.width
        lens[5] = 2 * distance / box.height
        lens[10] = (far + near) / (near - far)
        lens[11] = -1f
        lens[14] = 2 * far * near / (near - far)
        Matrix.setIdentityM(aim, 0)
        Matrix.translateM(aim, 0, 0f, 0f, -distance)
        Matrix.rotateM(aim, 0, 5.7f, 1f, 0f, 0f)
        Matrix.translateM(aim, 0, -(box.x + box.width / 2), -(box.y + box.height / 2), 0f)
        Matrix.multiplyMM(view, 0, lens, 0, aim, 0)
    }

    private fun mote(i: Int, x: Float, y: Float, z: Float, size: Float, kind: Float, tilt: Float, alpha: Float, depth: Float = 0f) {
        val o = i * 8
        floating[o] = x; floating[o + 1] = y; floating[o + 2] = z; floating[o + 3] = size
        floating[o + 4] = kind; floating[o + 5] = tilt; floating[o + 6] = alpha; floating[o + 7] = depth
    }

    private fun mote(i: Int, p: PipLiveMotion.Particle, head: Vec) {
        val t = p.age / p.life
        val n = (p.index % 4).toFloat()
        when (p.kind) {
            PipLiveMotion.Particle.Kind.Heart -> {
                val grow = min(1f, t * 6) * (1 + 0.25f * max(0f, 1 - abs(t * 6 - 1)))
                mote(i, head.x + p.side * (0.85f + 0.22f * n) + 0.10f * sin(t * 7 + n * 2), head.y + 1 + 0.2f * n + 1.3f * t, head.z + 1,
                    (0.30f + 0.05f * n) * grow, 0f, 0.25f * sin(t * 6 + n) - p.side * 0.15f, min(1f, (1 - t) * 3))
            }
            PipLiveMotion.Particle.Kind.Dust ->
                mote(i, head.x + p.side * (0.6f + 0.7f * t), 0.14f + 0.10f * t, 0.6f, 0.20f + 0.30f * t, 1f, 0f, 0.55f * (1 - t))
            PipLiveMotion.Particle.Kind.Zed ->
                mote(i, head.x + 0.55f + 0.55f * t + 0.08f * sin(t * 9), head.y + 1.5f + 1.2f * t, head.z, 0.16f + 0.26f * t, 2f,
                    -0.12f + 0.2f * sin(t * 5), min(1f, t * 5) * min(1f, (1 - t) * 2.5f))
        }
    }

    /** Appends this frame's bone at [o] times [other]'s to [rows]. */
    private fun putProduct(o: Int, other: FloatArray) {
        for (r in 0..2) {
            val x = bones[o + r * 4]; val y = bones[o + r * 4 + 1]; val z = bones[o + r * 4 + 2]
            for (k in 0..3) rows.put(x * other[o + k] + y * other[o + 4 + k] + z * other[o + 8 + k] + if (k == 3) bones[o + r * 4 + 3] else 0f)
        }
    }

    /** A multisampled picture beside the surface. */
    private class Side {
        private val ids = IntArray(3) // framebuffer, color, depth
        private var width = 0
        private var height = 0

        fun open(width: Int, height: Int) {
            if (ids[0] == 0) { glGenFramebuffers(1, ids, 0); glGenRenderbuffers(2, ids, 1) }
            glBindFramebuffer(GL_FRAMEBUFFER, ids[0])
            if (width == this.width && height == this.height) return
            this.width = width
            this.height = height
            for ((i, format, use) in listOf(Triple(1, GL_RGBA8, GL_COLOR_ATTACHMENT0), Triple(2, GL_DEPTH_COMPONENT24, GL_DEPTH_ATTACHMENT))) {
                glBindRenderbuffer(GL_RENDERBUFFER, ids[i])
                glRenderbufferStorageMultisample(GL_RENDERBUFFER, 4, format, width, height)
                glFramebufferRenderbuffer(GL_FRAMEBUFFER, use, GL_RENDERBUFFER, ids[i])
            }
            if (glCheckFramebufferStatus(GL_FRAMEBUFFER) != GL_FRAMEBUFFER_COMPLETE) throw PipGraphicsException("no multisampled picture")
        }

        fun copy(width: Int, height: Int) {
            glBindFramebuffer(GL_DRAW_FRAMEBUFFER, 0)
            glBlitFramebuffer(0, 0, width, height, 0, 0, width, height, GL_COLOR_BUFFER_BIT, GL_NEAREST)
            glInvalidateFramebuffer(GL_READ_FRAMEBUFFER, 2, SIDE_DISCARDED, 0)
            glBindFramebuffer(GL_FRAMEBUFFER, 0)
        }
    }

    private class Uniforms(private val program: Int) {
        private val at = HashMap<String, Int>()
        operator fun get(name: String) = at.getOrPut(name) { glGetUniformLocation(program, name) }
    }

    private fun program(vertex: String, fragment: String): Int {
        val made = glCreateProgram()
        for ((kind, text) in listOf(GL_VERTEX_SHADER to vertex, GL_FRAGMENT_SHADER to fragment)) {
            val shader = glCreateShader(kind)
            glShaderSource(shader, text)
            glCompileShader(shader)
            glAttachShader(made, shader)
            glDeleteShader(shader) // goes away with the program
        }
        glLinkProgram(made)
        val linked = IntArray(1)
        glGetProgramiv(made, GL_LINK_STATUS, linked, 0)
        if (linked[0] == 0) {
            val shaders = IntArray(2).also { glGetAttachedShaders(made, 2, IntArray(1), 0, it, 0) }
            throw PipGraphicsException("shaders: ${glGetProgramInfoLog(made)} ${shaders.joinToString { glGetShaderInfoLog(it) }}")
        }
        return made
    }

    private fun choose(depth: Int, samples: Int): EGLConfig? {
        val found = arrayOfNulls<EGLConfig>(1)
        val count = IntArray(1)
        val wanted = intArrayOf(
            EGL14.EGL_RENDERABLE_TYPE, EGLExt.EGL_OPENGL_ES3_BIT_KHR, EGL14.EGL_SURFACE_TYPE, EGL14.EGL_WINDOW_BIT or EGL14.EGL_PBUFFER_BIT,
            EGL14.EGL_RED_SIZE, 8, EGL14.EGL_GREEN_SIZE, 8, EGL14.EGL_BLUE_SIZE, 8, EGL14.EGL_ALPHA_SIZE, 8,
            EGL14.EGL_DEPTH_SIZE, depth, EGL14.EGL_SAMPLES, samples, EGL14.EGL_NONE,
        )
        return if (EGL14.eglChooseConfig(display, wanted, 0, found, 0, 1, count, 0) && count[0] > 0) found[0] else null
    }

    private companion object {
        val JOINTS = Joint.entries.size
        const val MAX_MOTES = 32
        /** Side of the offscreen picture, about what Today shows on a phone. */
        const val PROBE = 512
        const val CARD_INDICES = 6
        val DISCARDED = intArrayOf(GL_DEPTH)
        val SIDE_DISCARDED = intArrayOf(GL_COLOR_ATTACHMENT0, GL_DEPTH_ATTACHMENT)

        /** Turns three rows of four at [o] into their inverse. */
        fun invert(m: FloatArray, o: Int) {
            val a = m[o]; val b = m[o + 1]; val c = m[o + 2]; val d = m[o + 4]; val e = m[o + 5]; val f = m[o + 6]; val g = m[o + 8]; val h = m[o + 9]; val i = m[o + 10]
            val x = m[o + 3]; val y = m[o + 7]; val z = m[o + 11]
            val det = a * (e * i - f * h) - b * (d * i - f * g) + c * (d * h - e * g)
            // A bone scaled to nothing (his glasses and card when put away) moves no sculpted vertex.
            val k = if (abs(det) < 1e-9f) 0f else 1 / det
            val inverse = floatArrayOf(e * i - f * h, c * h - b * i, b * f - c * e, f * g - d * i, a * i - c * g, c * d - a * f, d * h - e * g, b * g - a * h, a * e - b * d)
            for (r in 0..2) {
                val p = inverse[r * 3] * k; val q = inverse[r * 3 + 1] * k; val s = inverse[r * 3 + 2] * k
                m[o + r * 4] = p; m[o + r * 4 + 1] = q; m[o + r * 4 + 2] = s; m[o + r * 4 + 3] = -(p * x + q * y + s * z)
            }
        }
        fun need(ok: Boolean, what: String) { if (!ok) throw PipGraphicsException("$what (EGL ${EGL14.eglGetError()})") }
    }
}

package com.yakov103.mivu.pip

import android.app.ActivityManager
import android.content.Context
import android.os.Build
import android.os.Handler
import android.os.HandlerThread
import android.os.Looper
import android.os.Process
import android.util.Log
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.edit
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.android.asCoroutineDispatcher
import kotlinx.coroutines.async

/**
 * Where the 3D Pip lives: his thread, renderer and gestures, made once per process when a screen first wants him. Decides
 * whether this phone draws him at all; until it says no, [possible] is true and screens show his still picture first.
 */
class PipStage private constructor(val handler: Handler, val renderer: PipRenderer, val library: PipLiveLibrary, private val mesh: PipMesh) {
    fun motion() = PipLiveMotion(library, mesh.skeleton())

    /** This phone has put a frame on a real screen, the last step where a graphics driver could crash: the try is over. */
    private var remember: (() -> Unit)? = null
    fun shown() { remember?.also { remember = null }?.invoke() }

    companion object {
        private const val TAG = "PipStage"
        /** A frame drawn by itself must take under half of a 60 Hz frame, or the phone cannot spare it. */
        private const val SLOWEST_MS = 8.0
        /** Tries before a version gives up. A crash in the graphics driver counts, because the try is written down first; so does closing the app that moment, so one is not enough. */
        private const val TRIES = 3

        /** Reset only by tests. */
        internal var failed by mutableStateOf(false)
        /** Milliseconds a frame took when this run tried the phone out, for the phone check. */
        @Volatile var took: Double? = null
            private set
        private var loading: Deferred<PipStage?>? = null

        private fun store(context: Context) = context.getSharedPreferences("pip-stage", Context.MODE_PRIVATE)

        /** What the answer was for: another version of the app or of the system asks again. */
        private fun version(context: Context) = "${context.packageManager.getPackageInfo(context.packageName, 0).lastUpdateTime}/${Build.FINGERPRINT}"

        /** False once this phone turned out not to draw him. Read in composition, so a failure swaps the flat Pip in. */
        fun possible(context: Context): Boolean = !failed && !(blocked ?: read(context).also { blocked = it })
        private var blocked: Boolean? = null

        private fun read(context: Context): Boolean {
            val activity = context.getSystemService(ActivityManager::class.java)
            if (activity.isLowRamDevice || activity.deviceConfigurationInfo.reqGlEsVersion < 0x30000) return true
            val store = store(context)
            return store.getString("version", null) == version(context) && !store.getBoolean("passed", false) && store.getInt("tries", 0) >= TRIES
        }

        /** He cannot go on: every screen moves to the flat Pip for the rest of this run. */
        fun fail(error: Throwable) {
            Log.w(TAG, "The flat Pip takes over", error)
            Handler(Looper.getMainLooper()).post { failed = true }
        }

        /** The stage, or null where the flat Pip has to do. The work happens on its own thread. Main thread only. */
        suspend fun load(context: Context): PipStage? = (loading ?: start(context.applicationContext).also { loading = it }).await()

        private fun start(context: Context): Deferred<PipStage?> {
            val thread = HandlerThread("pip", Process.THREAD_PRIORITY_DEFAULT).apply { start() }
            val handler = Handler(thread.looper)
            return CoroutineScope(handler.asCoroutineDispatcher()).async {
                runCatching { open(context, handler) }.onSuccess { Process.setThreadPriority(Process.THREAD_PRIORITY_DISPLAY) }.onFailure(::fail).getOrNull()
            }
        }

        private fun open(context: Context, handler: Handler): PipStage {
            val store = store(context)
            val version = version(context)
            val known = store.getString("version", null) == version
            val passed = known && store.getBoolean("passed", false)
            if (!passed) store.edit(commit = true) {
                putString("version", version); putBoolean("passed", false); putInt("tries", if (known) store.getInt("tries", 0) + 1 else 1)
            }
            fun bytes(name: String) = context.assets.open("pip/$name").use { it.readBytes() }
            val library = PipLiveLibrary.load(bytes("pip-live.json").decodeToString())
            val mesh = PipMesh.parse(bytes("pip.mesh"))
            val stage = PipStage(handler, PipRenderer(context.assets, mesh, library), library, mesh)
            if (!passed) {
                val time = stage.renderer.probe(stage.motion())
                took = time
                Log.i(TAG, "A frame takes $time ms")
                if (time > SLOWEST_MS) throw PipGraphicsException("a frame takes $time ms")
                stage.remember = { store.edit { putBoolean("passed", true) } }
            }
            return stage
        }
    }
}

package com.yakov103.mivu.pip

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.database.ContentObserver
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.provider.Settings
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.currentStateAsState

/** When Pip may move, as iOS `MotionPolicy`: hidden off screen, still under Remove animations or severe heat; Power Saver keeps Pip moving, as iOS Low Power Mode. */
object MotionPolicy {
    enum class Playback { Hidden, StaticPose, Animated }

    /** [covered]: the screen's own sheet, picker or camera is over the surface (iOS `covered`). */
    fun playback(removeAnimations: Boolean, thermalStatus: Int, resumed: Boolean, covered: Boolean = false): Playback = when {
        !resumed || covered -> Playback.Hidden
        removeAnimations || thermalStatus >= PowerManager.THERMAL_STATUS_SEVERE -> Playback.StaticPose
        else -> Playback.Animated
    }
}

/** The live [MotionPolicy] for this screen: "Remove animations", thermal status, the lifecycle and [covered]. */
@Composable
fun rememberMotionPlayback(covered: Boolean = false): MotionPolicy.Playback {
    val resumed = LocalLifecycleOwner.current.lifecycle.currentStateAsState().value.isAtLeast(Lifecycle.State.RESUMED)
    return MotionPolicy.playback(rememberRemoveAnimations(), rememberThermalStatus(), resumed, covered)
}

/** The system's "Remove animations" setting. */
@Composable
fun rememberRemoveAnimations(): Boolean {
    val context = LocalContext.current
    var removeAnimations by remember { mutableStateOf(!android.animation.ValueAnimator.areAnimatorsEnabled()) }
    DisposableEffect(context) {
        val main = Handler(Looper.getMainLooper())
        val scale = Settings.Global.getUriFor(Settings.Global.ANIMATOR_DURATION_SCALE)
        // The setting itself, not ValueAnimator: the process copy of the scale can update after this callback.
        val observer = object : ContentObserver(main) {
            override fun onChange(selfChange: Boolean) {
                removeAnimations = Settings.Global.getFloat(context.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) == 0f
            }
        }
        context.contentResolver.registerContentObserver(scale, false, observer)
        // Read again now that the observer is live, so a change between the first read and registration is not lost.
        removeAnimations = Settings.Global.getFloat(context.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) == 0f
        onDispose { context.contentResolver.unregisterContentObserver(observer) }
    }
    return removeAnimations
}

@Composable
private fun rememberThermalStatus(): Int {
    val context = LocalContext.current
    val power = remember(context) { context.getSystemService(PowerManager::class.java) }
    var thermal by remember { mutableIntStateOf(power.currentThermalStatus) }
    DisposableEffect(context) {
        val heat = PowerManager.OnThermalStatusChangedListener { thermal = it }
        power.addThermalStatusListener(context.mainExecutor, heat)
        thermal = power.currentThermalStatus
        onDispose { power.removeThermalStatusListener(heat) }
    }
    return thermal
}

/** Power Saver is on or the phone is getting warm: Pip still moves, but draws less often and comes to rest sooner. */
@Composable
fun rememberCalm(): Boolean {
    val context = LocalContext.current
    val power = remember(context) { context.getSystemService(PowerManager::class.java) }
    var saving by remember { mutableStateOf(power.isPowerSaveMode) }
    DisposableEffect(context) {
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(context: Context, intent: Intent) { saving = power.isPowerSaveMode }
        }
        context.registerReceiver(receiver, IntentFilter(PowerManager.ACTION_POWER_SAVE_MODE_CHANGED)) // only the system sends it
        saving = power.isPowerSaveMode
        onDispose { context.unregisterReceiver(receiver) }
    }
    return saving || rememberThermalStatus() >= PowerManager.THERMAL_STATUS_MODERATE
}

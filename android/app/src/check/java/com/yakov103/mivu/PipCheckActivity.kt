package com.yakov103.mivu

import android.content.Intent
import android.os.BatteryManager
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.os.Process
import android.view.FrameMetrics
import android.view.Window
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.gestures.animateScrollBy
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.yakov103.mivu.pip.CompanionOutput
import com.yakov103.mivu.pip.CompanionPose
import com.yakov103.mivu.pip.CompanionRuntime
import com.yakov103.mivu.pip.CompanionSurface
import com.yakov103.mivu.pip.FlatBody
import com.yakov103.mivu.pip.LiveBody
import com.yakov103.mivu.pip.MotionPolicy.Playback
import com.yakov103.mivu.pip.PipAssets
import com.yakov103.mivu.pip.PipCompanion
import com.yakov103.mivu.pip.PipStage
import com.yakov103.mivu.ui.theme.MivuTheme
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.util.UUID
import kotlin.random.Random

/**
 * Measures the flat and the 3D Pip on this phone, twice each and by itself: a performance after every tap, a list scrolled past
 * him, and then nothing. Shows one row a round to read or share. Only in the `check` build.
 */
class PipCheckActivity : ComponentActivity() {
    private class Round(val name: String) {
        var busy = 0L; var busyFrames = 0; var slow = 0; var scrolled = 0; var skipped = 0; var idleFrames = 0; var idleCpu = 0L
        val times = mutableListOf<Double>()
        fun line() = "$name\n  scrolling: slow frames ${100 * slow / maxOf(1, times.size)}%, skipped $skipped of $scrolled, frame time " +
            "%.1f ms, worst 5%% %.1f ms\n".format(at(0.5), at(0.95)) +
            "  performing: CPU $busy ms/s, $busyFrames frames/s\n  resting: CPU $idleCpu ms/s, $idleFrames frames/s"
        private fun at(share: Double) = times.sorted().getOrElse((times.size * share).toInt()) { 0.0 }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        val frames = mutableListOf<Pair<Double, Boolean>>()
        window.addOnFrameMetricsAvailableListener({ _: Window, metrics: FrameMetrics, _: Int ->
            val total = metrics.getMetric(FrameMetrics.TOTAL_DURATION)
            frames += total / 1e6 to (total > metrics.getMetric(FrameMetrics.DEADLINE))
        }, Handler(Looper.getMainLooper()))
        setContent {
            MivuTheme {
                Surface {
                    val scope = rememberCoroutineScope()
                    var status by remember { mutableStateOf("Leave the phone alone for about two minutes.") }
                    var report by remember { mutableStateOf<String?>(null) }
                    var runtime by remember { mutableStateOf<CompanionRuntime?>(null) }
                    var output by remember { mutableStateOf(CompanionOutput(CompanionPose.Resting, Playback.Animated, null)) }
                    val list = rememberLazyListState()
                    LaunchedEffect(Unit) {
                        val battery = getSystemService(BatteryManager::class.java)
                        val power = getSystemService(PowerManager::class.java)
                        val before = battery.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY)
                        val stage = PipStage.load(this@PipCheckActivity)
                        val (scene, library) = PipAssets.load(this@PipCheckActivity)
                        suspend fun window(seconds: Int, work: suspend () -> Unit): Pair<Long, Int> {
                            frames.clear()
                            val cpu = Process.getElapsedCpuTime()
                            work()
                            return (Process.getElapsedCpuTime() - cpu) / seconds to frames.size / seconds
                        }
                        val rounds = listOf("Flat", "3D", "Flat again", "3D again").filter { stage != null || it.startsWith("Flat") }.map { name ->
                            status = "$name… leave the phone alone"
                            val body = if (name.startsWith("3D")) LiveBody(stage!!) else FlatBody(library, scene, scope, System::nanoTime)
                            output = CompanionOutput(CompanionPose.Resting, Playback.Animated, null)
                            runtime = CompanionRuntime(body, scope, { System.nanoTime() / 1_000_000 }, Random(1))
                            delay(1_000)
                            val round = Round(name)
                            window(6) {
                                for (pose in listOf(CompanionPose.DayComplete, CompanionPose.Saved)) {
                                    output = CompanionOutput(pose, Playback.Animated, UUID.randomUUID())
                                    delay(3_000)
                                }
                                output = CompanionOutput(CompanionPose.Resting, Playback.Animated, null)
                            }.let { (cpu, count) -> round.busy = cpu; round.busyFrames = count }
                            window(1) {
                                val usual = 1e9 / display.refreshRate
                                val until = System.nanoTime() + 5_000_000_000
                                coroutineScope {
                                    val watch = launch {
                                        var last = withFrameNanos { it }
                                        while (true) withFrameNanos { now ->
                                            round.scrolled++
                                            if (now - last > usual * 1.5) round.skipped++
                                            last = now
                                        }
                                    }
                                    while (System.nanoTime() < until) { list.animateScrollBy(700f); list.animateScrollBy(-700f) }
                                    watch.cancel()
                                }
                            }
                            round.times += frames.map { it.first }
                            round.slow = frames.count { it.second }
                            delay(8_000) // he settles
                            window(8) { delay(8_000) }.let { (cpu, count) -> round.idleCpu = cpu; round.idleFrames = count }
                            round
                        }
                        report = rounds.joinToString("\n") { it.line() } + "\n\n" +
                            (stage?.let { "3D works here" } ?: "This phone uses the flat Pip") + (PipStage.took?.let { ", one frame takes %.1f ms".format(it) } ?: "") +
                            "\n${Build.MANUFACTURER} ${Build.MODEL}, Android ${Build.VERSION.RELEASE}, ${display.refreshRate.toInt()} Hz" +
                            "\nheat level ${power.currentThermalStatus} of 6, battery $before% → ${battery.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY)}%"
                        status = "Done. Share this:"
                        list.scrollToItem(0)
                    }
                    LazyColumn(Modifier.safeDrawingPadding(), list, verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        item { Text(status, Modifier.padding(16.dp), style = MaterialTheme.typography.titleMedium) }
                        report?.let { text ->
                            item {
                                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                                    Text(text, style = MaterialTheme.typography.bodyMedium)
                                    Button({ startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text), null)) }) { Text("Share") }
                                }
                            }
                        }
                        item {
                            Card(Modifier.fillMaxWidth().padding(horizontal = 16.dp)) {
                                Row(Modifier.padding(24.dp), Arrangement.spacedBy(16.dp), Alignment.CenterVertically) {
                                    PipCompanion(output, CompanionSurface.Today, 186.dp, runtime, {})
                                    Text("1,430", style = MaterialTheme.typography.displaySmall)
                                }
                            }
                        }
                        items(30) { row ->
                            Card(Modifier.fillMaxWidth().padding(horizontal = 16.dp)) { Text("Meal ${row + 1}", Modifier.padding(24.dp)) }
                        }
                    }
                }
            }
        }
    }
}

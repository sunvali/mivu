package com.yakov103.mivu.pip

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.android.asCoroutineDispatcher
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** Draws the 3D Pip off screen on the device's own GPU. */
class PipRendererTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val stage = runBlocking { PipStage.load(context)!! }

    private fun <T> onHisThread(work: () -> T): T = runBlocking { withContext(stage.handler.asCoroutineDispatcher()) { work() } }

    private fun picture(motion: PipLiveMotion, box: PipFrameBox = motion.stance.frame): Bitmap {
        val pixels = stage.renderer.pixels(motion, dark = false, box)
        return Bitmap.createBitmap(512, 512, Bitmap.Config.ARGB_8888).also { it.copyPixelsFromBuffer(pixels) }
    }

    @Test fun drawsHimWithNothingAroundHim() = onHisThread {
        for (stance in PipStance.entries) {
            val motion = stage.motion().also { it.rest(stance) }
            val picture = picture(motion)
            assertEquals("$stance corner", 0, Color.alpha(picture.getPixel(3, 508)))
            val drawn = (0 until 512).sumOf { y -> (0 until 512).count { x -> Color.alpha(picture.getPixel(x, y)) == 255 } }
            assertTrue("$stance fills $drawn pixels", drawn > 512 * 512 / 5)
        }
    }

    /** `-e pipStrips saved,patted` writes the same sheet as `build.sh strip`: twelve moments a gesture, one row each. */
    @Test fun writesStrips() {
        val names = InstrumentationRegistry.getArguments().getString("pipStrips")?.split(',') ?: return
        val side = 300
        val sheet = Bitmap.createBitmap(side * 12, side * names.size, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(sheet)
        onHisThread {
            for ((row, name) in names.withIndex()) {
                val gesture = stage.library.named(name)
                val progress = name.startsWith("progress") || name.startsWith("presenting")
                val motion = stage.motion().also { it.rest(if (progress) PipStance.Presenting else PipStance.Sitting) }
                motion.play(gesture)
                for (column in 0 until 12) {
                    repeat(((gesture.duration + 0.5) * 5).toInt()) { motion.advance(1.0 / 60) }
                    val scale = side / 512f
                    val upright = Matrix().apply { setScale(scale, -scale); postTranslate(column * side.toFloat(), (row + 1) * side.toFloat()) }
                    canvas.drawBitmap(picture(motion, PipFrameBox(-3f, -0.5f, 6f, 6f)), upright, null)
                }
            }
        }
        File(context.getExternalFilesDir(null), "strips.png").outputStream().use { sheet.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }
}

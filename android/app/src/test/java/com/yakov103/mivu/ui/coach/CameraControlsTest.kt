package com.yakov103.mivu.ui.coach

import java.util.Locale
import androidx.camera.core.ImageCapture
import org.junit.Assert.assertEquals
import org.junit.Test

/** iOS CoachCameraSession.lensFactors / clampedZoom and CoachCameraControls zoomText / dial / flash cycle. */
class CameraControlsTest {
    @Test fun unsupportedCameraCapabilityIsOptional() {
        val ratio = cameraCapability<Float> {
            throw UnsupportedOperationException("Physical camera doesn't support this function")
        }
        assertEquals(null, ratio)
        assertEquals(true, cameraCapability { true })
    }

    @Test fun zoomShortcutsRespectLogicalCameraRange() {
        assertEquals(listOf(0.5f, 1f, 2f, 5f), lensZooms(0.5f, 30f))
        assertEquals(listOf(1f, 2f), lensZooms(1f, 4f))
        assertEquals(listOf(0.65f, 1f), lensZooms(0.65f, 1.5f))
        assertEquals(emptyList<Float>(), lensZooms(1f, 1f))
        assertEquals(emptyList<Float>(), lensZooms(Float.NaN, 8f))
    }

    @Test fun currentLensFollowsZoom() {
        assertEquals(1f, currentLens(2.9f, listOf(0.5f, 1f, 3f)))
        assertEquals(3f, currentLens(2.995f, listOf(0.5f, 1f, 3f)))
        assertEquals(0.5f, currentLens(0.4f, listOf(0.5f, 1f, 3f)))
    }

    @Test fun zoomLabels() {
        assertEquals("0.5", zoomText(0.5f, Locale.US))
        assertEquals("3", zoomText(3.02f, Locale.US))
        assertEquals("1.4", zoomText(1.36f, Locale.US))
    }

    @Test fun slideZoomIsRatio() {
        assertEquals(1f, slideZoom(2f, 90f), 0.001f)
        assertEquals(slideZoom(2f, 90f), slideZoom(slideZoom(2f, 30f), 60f), 0.001f)
    }

    @Test fun flashCycles() {
        assertEquals(ImageCapture.FLASH_MODE_ON, nextFlash(ImageCapture.FLASH_MODE_AUTO))
        assertEquals(ImageCapture.FLASH_MODE_OFF, nextFlash(ImageCapture.FLASH_MODE_ON))
        assertEquals(ImageCapture.FLASH_MODE_AUTO, nextFlash(ImageCapture.FLASH_MODE_OFF))
    }
}

package com.example

import com.example.data.model.CloudProvider
import com.example.data.model.CropCorners
import com.example.data.model.FilterMode
import com.example.data.processing.ImageProcessor
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin

class ExampleUnitTest {
    @Test
    fun filterModeAndCloudProvider_parseSafely() {
        assertEquals(FilterMode.MAGIC_COLOR, FilterMode.fromRaw("MAGIC_COLOR"))
        assertEquals(FilterMode.ORIGINAL, FilterMode.fromRaw("UNKNOWN_MODE"))
        assertEquals(CloudProvider.GOOGLE_DRIVE, CloudProvider.fromRaw("GOOGLE_DRIVE"))
        assertEquals(CloudProvider.LOCAL_VAULT, CloudProvider.fromRaw(null))
    }

    @Test
    fun cropCorners_sanitizeEnforcesValidBoundsAndSeparation() {
        val inverted = CropCorners(
            topLeftX = 0.9f,
            topLeftY = 0.9f,
            topRightX = 0.1f,
            topRightY = -0.2f,
            bottomRightX = 0.2f,
            bottomRightY = 0.3f,
            bottomLeftX = 0.95f,
            bottomLeftY = 0.1f
        )
        val safe = ImageProcessor.sanitizeCorners(inverted)
        assertTrue(safe.topLeftX in 0f..1f && safe.topRightX in 0f..1f)
        assertTrue(safe.topLeftX < safe.topRightX)
        assertTrue(safe.bottomLeftX < safe.bottomRightX)
        assertTrue(safe.topLeftY < safe.bottomLeftY)
        assertTrue(safe.topRightY < safe.bottomRightY)
    }

    @Test
    fun computeBestDeskewAngle_recoversTiltedLines() {
        val w = 120
        val h = 120
        val ink = FloatArray(w * h)
        // Draw synthetic text lines tilted by +4 degrees; deskew should detect ~ -4 degrees
        val tiltRad = Math.toRadians(4.0)
        val cosA = cos(tiltRad)
        val sinA = sin(tiltRad)
        val cx = w / 2.0
        val cy = h / 2.0

        for (lineOffset in listOf(-30, -15, 0, 15, 30)) {
            for (u in -40..40) {
                val x = (cx + u * cosA - lineOffset * sinA).roundToInt()
                val y = (cy + u * sinA + lineOffset * cosA).roundToInt()
                if (x in 1 until w - 1 && y in 1 until h - 1) {
                    ink[y * w + x] = 100f
                }
            }
        }

        val detectedCorrection = ImageProcessor.computeBestDeskewAngle(ink, w, h)
        assertTrue(
            "Expected deskew correction near -4 deg, got $detectedCorrection",
            abs(detectedCorrection - (-4f)) <= 1.25f
        )

        // Also verify steeper -11 deg text line tilt recovers ~ +11 deg correction
        val steepInk = FloatArray(w * h)
        val steepRad = Math.toRadians(-11.0)
        val sc = cos(steepRad)
        val ss = sin(steepRad)
        for (lineOffset in listOf(-30, -15, 0, 15, 30)) {
            for (u in -40..40) {
                val x = (cx + u * sc - lineOffset * ss).roundToInt()
                val y = (cy + u * ss + lineOffset * sc).roundToInt()
                if (x in 1 until w - 1 && y in 1 until h - 1) {
                    steepInk[y * w + x] = 100f
                }
            }
        }
        val steepCorrection = ImageProcessor.computeBestDeskewAngle(steepInk, w, h)
        assertTrue(
            "Expected deskew correction near +11 deg, got $steepCorrection",
            abs(steepCorrection - 11f) <= 1.25f
        )

        // Verify wide +18 deg internal text skew recovers ~ -18 deg correction
        val wideInk = FloatArray(w * h)
        val wideRad = Math.toRadians(18.0)
        val wc = cos(wideRad)
        val ws = sin(wideRad)
        for (lineOffset in listOf(-28, -14, 0, 14, 28)) {
            for (u in -36..36) {
                val x = (cx + u * wc - lineOffset * ws).roundToInt()
                val y = (cy + u * ws + lineOffset * wc).roundToInt()
                if (x in 1 until w - 1 && y in 1 until h - 1) {
                    wideInk[y * w + x] = 100f
                }
            }
        }
        val wideCorrection = ImageProcessor.computeBestDeskewAngle(wideInk, w, h)
        assertTrue(
            "Expected deskew correction near -18 deg, got $wideCorrection",
            abs(wideCorrection - (-18f)) <= 1.25f
        )
    }

    @Test
    fun computeBestDeskewAngle_doesNotTiltUniformOrAlreadyStraightImages() {
        val w = 120
        val h = 120
        val uniformInk = FloatArray(w * h) { 25f }
        assertEquals(0f, ImageProcessor.computeBestDeskewAngle(uniformInk, w, h), 0.01f)

        val horizontalInk = FloatArray(w * h)
        for (y in listOf(30, 50, 70, 90)) {
            for (x in 20 until 100) {
                horizontalInk[y * w + x] = 100f
            }
        }
        assertEquals(0f, ImageProcessor.computeBestDeskewAngle(horizontalInk, w, h), 0.01f)
    }

    @Test
    fun rotateCornersClockwise90_transformsCornersProperly() {
        val original = CropCorners(
            topLeftX = 0.1f, topLeftY = 0.2f,
            topRightX = 0.8f, topRightY = 0.2f,
            bottomRightX = 0.8f, bottomRightY = 0.9f,
            bottomLeftX = 0.1f, bottomLeftY = 0.9f
        )
        val rotated = ImageProcessor.rotateCornersClockwise90(original)
        // Old BL (0.1, 0.9) -> new TL (1 - 0.9, 0.1) = (0.1, 0.1)
        // Old TL (0.1, 0.2) -> new TR (1 - 0.2, 0.1) = (0.8, 0.1)
        assertEquals(0.1f, rotated.topLeftX, 0.001f)
        assertEquals(0.1f, rotated.topLeftY, 0.001f)
        assertEquals(0.8f, rotated.topRightX, 0.001f)
        assertEquals(0.1f, rotated.topRightY, 0.001f)
    }
}

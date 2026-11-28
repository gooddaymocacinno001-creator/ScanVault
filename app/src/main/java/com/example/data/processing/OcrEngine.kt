package com.example.data.processing

import android.graphics.Bitmap
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.Text
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

data class OcrResult(
    val fullText: String,
    val blockCount: Int,
    val wordCount: Int
)

data class DetectedTextOrientation(
    val clockwiseRotation90: Int,
    val skewDegrees: Float,
    val lineCount: Int,
    val charCount: Int
)

/**
 * Offline-capable on-device OCR using Google ML Kit Text Recognition.
 */
object OcrEngine {

    private val recognizer by lazy {
        TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)
    }

    suspend fun extractText(bitmap: Bitmap): Result<OcrResult> = withContext(Dispatchers.Default) {
        try {
            val image = InputImage.fromBitmap(bitmap, 0)
            val result = processInputImage(image)
            val cleaned = result.textBlocks
                .joinToString("\n\n") { block ->
                    block.lines.joinToString("\n") { it.text }
                }
                .trim()
            val words = if (cleaned.isBlank()) 0 else cleaned.split(Regex("\\s+")).size
            Result.success(
                OcrResult(
                    fullText = cleaned,
                    blockCount = result.textBlocks.size,
                    wordCount = words
                )
            )
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    /**
     * Detects both coarse 90/180/270 text orientation and fine line baseline skew
     * so documents are never saved with a straight paper border but tilted/sideways text.
     */
    suspend fun detectTextOrientation(bitmap: Bitmap): DetectedTextOrientation? = withContext(Dispatchers.Default) {
        try {
            val maxDim = 760
            val scale = min(1f, maxDim.toFloat() / max(bitmap.width, bitmap.height))
            val small = if (scale < 1f) {
                val w = (bitmap.width * scale).roundToInt().coerceAtLeast(64)
                val h = (bitmap.height * scale).roundToInt().coerceAtLeast(64)
                Bitmap.createScaledBitmap(bitmap, w, h, true)
            } else {
                bitmap
            }

            data class Probe(
                val rot: Int,
                val lines: List<Text.Line>,
                val chars: Int,
                val horizontalChars: Int,
                val skewDeg: Float
            )

            suspend fun probeRotation(rot: Int): Probe {
                val vision = processInputImage(InputImage.fromBitmap(small, rot))
                val lines = vision.textBlocks.flatMap { it.lines }
                val chars = lines.sumOf { it.text.replace(" ", "").length }
                val angles = mutableListOf<Float>()
                var horizChars = 0
                lines.forEach { line ->
                    val pts = line.cornerPoints
                    val textLen = line.text.replace(" ", "").length
                    if (pts != null && pts.size >= 2) {
                        val dx = (pts[1].x - pts[0].x).toFloat()
                        val dy = (pts[1].y - pts[0].y).toFloat()
                        val len = hypot(dx, dy)
                        if (len >= 20f) {
                            val deg = Math.toDegrees(atan2(dy.toDouble(), dx.toDouble())).toFloat()
                            if (abs(deg) <= 24f) {
                                angles.add(deg)
                                horizChars += textLen
                            }
                        }
                    } else {
                        val box = line.boundingBox
                        if (box != null && box.width() >= box.height()) {
                            horizChars += textLen
                        }
                    }
                }
                val medianAngle = if (angles.size >= 2) {
                    val sorted = angles.sorted()
                    sorted[sorted.size / 2]
                } else {
                    0f
                }
                return Probe(rot, lines, chars, horizChars, medianAngle)
            }

            val probe0 = probeRotation(0)
            // Fast path: already clearly upright with horizontal readable text
            if (probe0.lines.size >= 3 && probe0.horizontalChars >= 18 && probe0.horizontalChars >= (probe0.chars * 0.72f)) {
                return@withContext DetectedTextOrientation(
                    clockwiseRotation90 = 0,
                    skewDegrees = probe0.skewDeg,
                    lineCount = probe0.lines.size,
                    charCount = probe0.chars
                )
            }

            // Otherwise probe 90, 270, 180 to auto-repair sideways/upside-down text
            val candidates = listOf(
                probe0,
                probeRotation(90),
                probeRotation(270),
                probeRotation(180)
            )
            val best = candidates.maxByOrNull { it.horizontalChars * 2 + it.chars } ?: probe0
            val chosen = if (
                best.rot != 0 &&
                best.horizontalChars >= probe0.horizontalChars + 8 &&
                best.horizontalChars >= (probe0.horizontalChars * 1.25f)
            ) {
                best
            } else {
                probe0
            }

            DetectedTextOrientation(
                clockwiseRotation90 = chosen.rot,
                skewDegrees = chosen.skewDeg,
                lineCount = chosen.lines.size,
                charCount = chosen.chars
            )
        } catch (_: Throwable) {
            null
        }
    }

    private suspend fun processInputImage(image: InputImage): Text = suspendCancellableCoroutine { cont ->
        recognizer.process(image)
            .addOnSuccessListener { visionText ->
                if (cont.isActive) cont.resume(visionText)
            }
            .addOnFailureListener { error ->
                if (cont.isActive) cont.resumeWithException(error)
            }
    }
}

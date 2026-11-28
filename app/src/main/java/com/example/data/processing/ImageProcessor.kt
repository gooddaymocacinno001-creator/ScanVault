package com.example.data.processing

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.Matrix
import android.graphics.Paint
import android.media.ExifInterface
import android.net.Uri
import com.example.data.model.CropCorners
import com.example.data.model.FilterMode
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * Offline CamScanner-grade image processing pipeline:
 * - EXIF orientation correction on camera & gallery imports
 * - Automatic document boundary detection for initial 4-corner placement
 * - 4-corner perspective warp (deskewing angled document photos)
 * - Automatic post-crop micro-straighten (projection-profile skew correction)
 * - 5 document enhancement filters + brightness, contrast, and 90-degree rotation
 */
object ImageProcessor {

    suspend fun decodeScaledBitmapFromUri(
        context: Context,
        uri: Uri,
        maxDimension: Int = 2048
    ): Bitmap? = withContext(Dispatchers.IO) {
        try {
            val orientation = context.contentResolver.openInputStream(uri)?.use { stream ->
                ExifInterface(stream).getAttributeInt(
                    ExifInterface.TAG_ORIENTATION,
                    ExifInterface.ORIENTATION_NORMAL
                )
            } ?: ExifInterface.ORIENTATION_NORMAL

            val boundsOptions = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            context.contentResolver.openInputStream(uri)?.use {
                BitmapFactory.decodeStream(it, null, boundsOptions)
            }
            val srcW = boundsOptions.outWidth
            val srcH = boundsOptions.outHeight
            if (srcW <= 0 || srcH <= 0) return@withContext null

            var sampleSize = 1
            while (max(srcW / sampleSize, srcH / sampleSize) > maxDimension) {
                sampleSize *= 2
            }
            val decodeOptions = BitmapFactory.Options().apply { inSampleSize = sampleSize }
            val decoded = context.contentResolver.openInputStream(uri)?.use {
                BitmapFactory.decodeStream(it, null, decodeOptions)
            } ?: return@withContext null

            applyExifOrientation(decoded, orientation)
        } catch (_: Exception) {
            null
        }
    }

    suspend fun decodeScaledBitmapFromFile(
        filePath: String,
        maxDimension: Int = 2048
    ): Bitmap? = withContext(Dispatchers.IO) {
        try {
            val orientation = try {
                ExifInterface(filePath).getAttributeInt(
                    ExifInterface.TAG_ORIENTATION,
                    ExifInterface.ORIENTATION_NORMAL
                )
            } catch (_: Exception) {
                ExifInterface.ORIENTATION_NORMAL
            }

            val boundsOptions = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(filePath, boundsOptions)
            val srcW = boundsOptions.outWidth
            val srcH = boundsOptions.outHeight
            if (srcW <= 0 || srcH <= 0) return@withContext null

            var sampleSize = 1
            while (max(srcW / sampleSize, srcH / sampleSize) > maxDimension) {
                sampleSize *= 2
            }
            val decodeOptions = BitmapFactory.Options().apply { inSampleSize = sampleSize }
            val decoded = BitmapFactory.decodeFile(filePath, decodeOptions) ?: return@withContext null
            applyExifOrientation(decoded, orientation)
        } catch (_: Exception) {
            null
        }
    }

    private fun applyExifOrientation(bitmap: Bitmap, orientation: Int): Bitmap {
        val matrix = Matrix()
        when (orientation) {
            ExifInterface.ORIENTATION_ROTATE_90 -> matrix.postRotate(90f)
            ExifInterface.ORIENTATION_ROTATE_180 -> matrix.postRotate(180f)
            ExifInterface.ORIENTATION_ROTATE_270 -> matrix.postRotate(270f)
            ExifInterface.ORIENTATION_FLIP_HORIZONTAL -> matrix.preScale(-1f, 1f)
            ExifInterface.ORIENTATION_FLIP_VERTICAL -> matrix.preScale(1f, -1f)
            ExifInterface.ORIENTATION_TRANSPOSE -> {
                matrix.postRotate(90f)
                matrix.preScale(-1f, 1f)
            }
            ExifInterface.ORIENTATION_TRANSVERSE -> {
                matrix.postRotate(270f)
                matrix.preScale(-1f, 1f)
            }
            else -> return bitmap
        }
        return try {
            Bitmap.createBitmap(bitmap, 0, 0, bitmap.width, bitmap.height, matrix, true)
        } catch (_: Exception) {
            bitmap
        }
    }

    /**
     * CamScanner-style automatic paper boundary detector.
     * Uses adaptive paper-vs-background thresholding + morphological opening/closing
     * (so bold interior text never tricks the boundary rays) + first-sustained-entry
     * 4-sided raycasting with local gradient refinement and trimmed OLS line intersection.
     */
    suspend fun detectDocumentCorners(source: Bitmap): CropCorners = withContext(Dispatchers.Default) {
        val fullSafeCorners = CropCorners(0.02f, 0.02f, 0.98f, 0.02f, 0.98f, 0.98f, 0.02f, 0.98f)
        try {
            val maxDim = 220
            val scale = min(1f, maxDim.toFloat() / max(source.width, source.height))
            val w = (source.width * scale).roundToInt().coerceAtLeast(48)
            val h = (source.height * scale).roundToInt().coerceAtLeast(48)
            val small = if (scale < 1f) Bitmap.createScaledBitmap(source, w, h, true) else source

            val pixels = IntArray(w * h)
            small.getPixels(pixels, 0, w, 0, 0, w, h)
            val rawLum = FloatArray(w * h)
            for (i in pixels.indices) {
                val c = pixels[i]
                rawLum[i] = 0.299f * ((c shr 16) and 0xFF) +
                    0.587f * ((c shr 8) and 0xFF) +
                    0.114f * (c and 0xFF)
            }

            // 3x3 smoothing pass to suppress surface texture noise
            val lum = FloatArray(w * h)
            for (y in 0 until h) {
                for (x in 0 until w) {
                    var sum = 0f
                    var cnt = 0
                    for (dy in -1..1) {
                        val ny = y + dy
                        if (ny in 0 until h) {
                            for (dx in -1..1) {
                                val nx = x + dx
                                if (nx in 0 until w) {
                                    sum += rawLum[ny * w + nx]
                                    cnt++
                                }
                            }
                        }
                    }
                    lum[y * w + x] = sum / cnt
                }
            }

            // Measure robust center paper brightness (75th pct ignores dark ink) vs outer border
            val centerSamples = ArrayList<Float>((w * h) / 4)
            for (y in h / 5 until (4 * h) / 5 step 2) {
                for (x in w / 5 until (4 * w) / 5 step 2) {
                    centerSamples.add(lum[y * w + x])
                }
            }
            centerSamples.sort()
            val paperWhite = if (centerSamples.isNotEmpty()) {
                centerSamples[(centerSamples.size * 0.75f).toInt().coerceIn(0, centerSamples.lastIndex)]
            } else 200f
            val centerLow = if (centerSamples.isNotEmpty()) {
                centerSamples[(centerSamples.size * 0.25f).toInt().coerceIn(0, centerSamples.lastIndex)]
            } else 120f

            val band = max(3, min(w, h) / 14)
            val borderSamples = ArrayList<Float>(w * band * 4)
            for (y in 0 until h) {
                for (x in 0 until w) {
                    if (x < band || x >= w - band || y < band || y >= h - band) {
                        borderSamples.add(lum[y * w + x])
                    }
                }
            }
            borderSamples.sort()
            val border25 = if (borderSamples.isNotEmpty()) {
                borderSamples[(borderSamples.size * 0.25f).toInt().coerceIn(0, borderSamples.lastIndex)]
            } else paperWhite
            val border50 = if (borderSamples.isNotEmpty()) {
                borderSamples[(borderSamples.size * 0.50f).toInt().coerceIn(0, borderSamples.lastIndex)]
            } else paperWhite
            val border75 = if (borderSamples.isNotEmpty()) {
                borderSamples[(borderSamples.size * 0.75f).toInt().coerceIn(0, borderSamples.lastIndex)]
            } else paperWhite

            val brightPaperContrast = paperWhite - border25
            val darkPaperContrast = border75 - centerLow
            val useDarkPaper = brightPaperContrast < 18f && darkPaperContrast >= 24f
            if (!useDarkPaper && brightPaperContrast < 16f) {
                // Frame is almost completely filled with uniform paper; avoid false interior-text crops
                return@withContext fullSafeCorners
            }

            val paperBrighterSign = if (useDarkPaper) -1f else 1f
            val threshold = if (useDarkPaper) {
                centerLow + darkPaperContrast * 0.48f
            } else {
                border25 + brightPaperContrast * 0.56f
            }

            // Binary mask of candidate paper pixels
            val rawMask = BooleanArray(w * h)
            for (i in lum.indices) {
                rawMask[i] = if (useDarkPaper) lum[i] <= threshold else lum[i] >= threshold
            }

            fun morphPass(src: BooleanArray, radius: Int, dilate: Boolean): BooleanArray {
                val out = BooleanArray(w * h)
                for (y in 0 until h) {
                    val y0 = max(0, y - radius)
                    val y1 = min(h - 1, y + radius)
                    for (x in 0 until w) {
                        val x0 = max(0, x - radius)
                        val x1 = min(w - 1, x + radius)
                        var hit = !dilate
                        outer@ for (ny in y0..y1) {
                            val row = ny * w
                            for (nx in x0..x1) {
                                val v = src[row + nx]
                                if (dilate && v) {
                                    hit = true
                                    break@outer
                                } else if (!dilate && !v) {
                                    hit = false
                                    break@outer
                                }
                            }
                        }
                        out[y * w + x] = hit
                    }
                }
                return out
            }

            // Opening (1px) kills bright desk speckles; Closing (2px) fills bold text inside the paper
            val opened = morphPass(morphPass(rawMask, 1, dilate = false), 1, dilate = true)
            val paperMask = morphPass(morphPass(opened, 2, dilate = true), 2, dilate = false)

            fun fitTrimmedLine(samples: List<Pair<Float, Float>>): Pair<Float, Float>? {
                if (samples.size < 5) return null
                fun ols(pts: List<Pair<Float, Float>>): Pair<Float, Float> {
                    val n = pts.size.toFloat()
                    var sx = 0f
                    var sy = 0f
                    var sxx = 0f
                    var sxy = 0f
                    pts.forEach { (x, y) ->
                        sx += x
                        sy += y
                        sxx += x * x
                        sxy += x * y
                    }
                    val denom = n * sxx - sx * sx
                    return if (abs(denom) < 1e-4f) {
                        0f to (sy / n)
                    } else {
                        val m = (n * sxy - sx * sy) / denom
                        val c = (sy - m * sx) / n
                        m to c
                    }
                }
                val (m1, c1) = ols(samples)
                val residuals = samples.map { (x, y) -> abs(y - (m1 * x + c1)) }.sorted()
                val tol = max(3.5f, residuals[residuals.size / 2] * 2.1f)
                val inliers = samples.filter { (x, y) -> abs(y - (m1 * x + c1)) <= tol }
                val finalFit = if (inliers.size >= 4) ols(inliers) else (m1 to c1)
                return if (abs(finalFit.first) <= 0.65f) finalFit else null
            }

            // Scan 21 rays from each border inward; stop at FIRST sustained entry into paperMask
            val rayFractions = (0 until 21).map { 0.14f + (it / 20f) * 0.72f }
            val topSamples = mutableListOf<Pair<Float, Float>>()
            val botSamples = mutableListOf<Pair<Float, Float>>()
            val leftSamples = mutableListOf<Pair<Float, Float>>()
            val rightSamples = mutableListOf<Pair<Float, Float>>()

            var topTouching = 0
            var botTouching = 0
            var leftTouching = 0
            var rightTouching = 0

            val maxDepthY = (h * 0.46f).toInt().coerceAtLeast(10)
            val maxDepthX = (w * 0.46f).toInt().coerceAtLeast(10)

            for (frac in rayFractions) {
                val x = (frac * (w - 1)).roundToInt().coerceIn(2, w - 3)

                // Top -> down
                var outsideRun = 0
                var insideRun = 0
                var topEdge = -1
                for (y in 1 until maxDepthY) {
                    if (paperMask[y * w + x]) {
                        insideRun++
                        if (outsideRun >= 2 && insideRun >= 4) {
                            topEdge = y - insideRun + 1
                            break
                        }
                    } else {
                        outsideRun++
                        insideRun = 0
                    }
                }
                if (topEdge >= 2) {
                    var bestY = topEdge
                    var bestG = -1f
                    for (ry in max(2, topEdge - 3)..min(h - 3, topEdge + 3)) {
                        val g = (lum[(ry + 2) * w + x] - lum[(ry - 2) * w + x]) * paperBrighterSign
                        if (g > bestG) {
                            bestG = g
                            bestY = ry
                        }
                    }
                    topSamples.add(x.toFloat() to bestY.toFloat())
                } else if (outsideRun == 0 && insideRun >= 6) {
                    topTouching++
                }

                // Bottom -> up
                outsideRun = 0
                insideRun = 0
                var botEdge = -1
                for (y in (h - 2) downTo (h - maxDepthY)) {
                    if (paperMask[y * w + x]) {
                        insideRun++
                        if (outsideRun >= 2 && insideRun >= 4) {
                            botEdge = y + insideRun - 1
                            break
                        }
                    } else {
                        outsideRun++
                        insideRun = 0
                    }
                }
                if (botEdge in 2..(h - 3)) {
                    var bestY = botEdge
                    var bestG = -1f
                    for (ry in max(2, botEdge - 3)..min(h - 3, botEdge + 3)) {
                        val g = (lum[(ry - 2) * w + x] - lum[(ry + 2) * w + x]) * paperBrighterSign
                        if (g > bestG) {
                            bestG = g
                            bestY = ry
                        }
                    }
                    botSamples.add(x.toFloat() to bestY.toFloat())
                } else if (outsideRun == 0 && insideRun >= 6) {
                    botTouching++
                }
            }

            for (frac in rayFractions) {
                val y = (frac * (h - 1)).roundToInt().coerceIn(2, h - 3)

                // Left -> right
                var outsideRun = 0
                var insideRun = 0
                var leftEdge = -1
                for (x in 1 until maxDepthX) {
                    if (paperMask[y * w + x]) {
                        insideRun++
                        if (outsideRun >= 2 && insideRun >= 4) {
                            leftEdge = x - insideRun + 1
                            break
                        }
                    } else {
                        outsideRun++
                        insideRun = 0
                    }
                }
                if (leftEdge >= 2) {
                    var bestX = leftEdge
                    var bestG = -1f
                    for (rx in max(2, leftEdge - 3)..min(w - 3, leftEdge + 3)) {
                        val g = (lum[y * w + (rx + 2)] - lum[y * w + (rx - 2)]) * paperBrighterSign
                        if (g > bestG) {
                            bestG = g
                            bestX = rx
                        }
                    }
                    leftSamples.add(y.toFloat() to bestX.toFloat())
                } else if (outsideRun == 0 && insideRun >= 6) {
                    leftTouching++
                }

                // Right -> left
                outsideRun = 0
                insideRun = 0
                var rightEdge = -1
                for (x in (w - 2) downTo (w - maxDepthX)) {
                    if (paperMask[y * w + x]) {
                        insideRun++
                        if (outsideRun >= 2 && insideRun >= 4) {
                            rightEdge = x + insideRun - 1
                            break
                        }
                    } else {
                        outsideRun++
                        insideRun = 0
                    }
                }
                if (rightEdge in 2..(w - 3)) {
                    var bestX = rightEdge
                    var bestG = -1f
                    for (rx in max(2, rightEdge - 3)..min(w - 3, rightEdge + 3)) {
                        val g = (lum[y * w + (rx - 2)] - lum[y * w + (rx + 2)]) * paperBrighterSign
                        if (g > bestG) {
                            bestG = g
                            bestX = rx
                        }
                    }
                    rightSamples.add(y.toFloat() to bestX.toFloat())
                } else if (outsideRun == 0 && insideRun >= 6) {
                    rightTouching++
                }
            }

            val topLine = fitTrimmedLine(topSamples)
            val botLine = fitTrimmedLine(botSamples)
            val leftLine = fitTrimmedLine(leftSamples)
            val rightLine = fitTrimmedLine(rightSamples)

            val foundOrTouching = listOfNotNull(
                topLine ?: if (topTouching >= 10) (0f to h * 0.015f) else null,
                botLine ?: if (botTouching >= 10) (0f to h * 0.985f) else null,
                leftLine ?: if (leftTouching >= 10) (0f to w * 0.015f) else null,
                rightLine ?: if (rightTouching >= 10) (0f to w * 0.985f) else null
            )
            if (foundOrTouching.size < 2 || (listOfNotNull(topLine, botLine, leftLine, rightLine).isEmpty() && border50 > paperWhite - 14f)) {
                return@withContext fullSafeCorners
            }

            val effTop = topLine ?: (0f to h * 0.02f)
            val effBot = botLine ?: (0f to h * 0.98f)
            val effLeft = leftLine ?: (0f to w * 0.02f)
            val effRight = rightLine ?: (0f to w * 0.98f)

            fun intersectHV(hLine: Pair<Float, Float>, vLine: Pair<Float, Float>): Pair<Float, Float>? {
                val (mh, ch) = hLine
                val (mv, cv) = vLine
                val denom = 1f - mh * mv
                if (abs(denom) < 0.15f) return null
                val y = (mh * cv + ch) / denom
                val x = mv * y + cv
                val nx = (x / (w - 1).coerceAtLeast(1)).coerceIn(0f, 1f)
                val ny = (y / (h - 1).coerceAtLeast(1)).coerceIn(0f, 1f)
                return nx to ny
            }

            val tl = intersectHV(effTop, effLeft) ?: return@withContext fullSafeCorners
            val tr = intersectHV(effTop, effRight) ?: return@withContext fullSafeCorners
            val br = intersectHV(effBot, effRight) ?: return@withContext fullSafeCorners
            val bl = intersectHV(effBot, effLeft) ?: return@withContext fullSafeCorners

            val detected = sanitizeCorners(
                CropCorners(
                    topLeftX = tl.first,
                    topLeftY = tl.second,
                    topRightX = tr.first,
                    topRightY = tr.second,
                    bottomRightX = br.first,
                    bottomRightY = br.second,
                    bottomLeftX = bl.first,
                    bottomLeftY = bl.second
                )
            )

            val topW = hypot(detected.topRightX - detected.topLeftX, detected.topRightY - detected.topLeftY)
            val botW = hypot(detected.bottomRightX - detected.bottomLeftX, detected.bottomRightY - detected.bottomLeftY)
            val leftH = hypot(detected.bottomLeftX - detected.topLeftX, detected.bottomLeftY - detected.topLeftY)
            val rightH = hypot(detected.bottomRightX - detected.topRightX, detected.bottomRightY - detected.topRightY)
            val avgWidth = (topW + botW) * 0.5f
            val avgHeight = (leftH + rightH) * 0.5f
            if (avgWidth < 0.25f || avgHeight < 0.25f) {
                return@withContext fullSafeCorners
            }
            val widthRatio = min(topW, botW) / max(topW, botW).coerceAtLeast(0.01f)
            val heightRatio = min(leftH, rightH) / max(leftH, rightH).coerceAtLeast(0.01f)
            if (widthRatio < 0.40f || heightRatio < 0.40f) {
                return@withContext fullSafeCorners
            }
            detected
        } catch (_: Exception) {
            fullSafeCorners
        }
    }

    /**
     * Ensures corners stay strictly separated and inside [0f, 1f] so perspective mapping is always valid.
     */
    fun sanitizeCorners(raw: CropCorners): CropCorners {
        val minGap = 0.08f
        val tlX = raw.topLeftX.coerceIn(0f, 1f - minGap)
        val tlY = raw.topLeftY.coerceIn(0f, 1f - minGap)
        val trX = raw.topRightX.coerceIn(tlX + minGap, 1f)
        val trY = raw.topRightY.coerceIn(0f, 1f - minGap)
        val blX = raw.bottomLeftX.coerceIn(0f, 1f - minGap)
        val blY = raw.bottomLeftY.coerceIn(tlY + minGap, 1f)
        val brX = raw.bottomRightX.coerceIn(blX + minGap, 1f)
        val brY = raw.bottomRightY.coerceIn(trY + minGap, 1f)
        return CropCorners(tlX, tlY, trX, trY, brX, brY, blX, blY)
    }

    /**
     * Rotates normalized crop corners 90 degrees clockwise to stay aligned with a 90° rotated source bitmap.
     */
    fun rotateCornersClockwise90(c: CropCorners): CropCorners {
        // Under 90° CW rotation: (x, y) -> (1 - y, x)
        // Old BL becomes TL, old TL becomes TR, old TR becomes BR, old BR becomes BL
        return sanitizeCorners(
            CropCorners(
                topLeftX = 1f - c.bottomLeftY,
                topLeftY = c.bottomLeftX,
                topRightX = 1f - c.topLeftY,
                topRightY = c.topLeftX,
                bottomRightX = 1f - c.topRightY,
                bottomRightY = c.topRightX,
                bottomLeftX = 1f - c.bottomRightY,
                bottomLeftY = c.bottomRightX
            )
        )
    }

    suspend fun perspectiveCrop(
        source: Bitmap,
        corners: CropCorners
    ): Bitmap = perspectiveCropAndStraighten(source, corners).first

    /**
     * Performs high-resolution 4-point perspective warp to flatten angled paper captures,
     * runs automatic projection-profile tilt straightening (CamScanner-style Auto-Straighten),
     * upscales small crops to crisp document resolution, and applies clarity sharpening.
     */
    suspend fun perspectiveCropAndStraighten(
        source: Bitmap,
        corners: CropCorners
    ): Pair<Bitmap, Float> = withContext(Dispatchers.Default) {
        val safe = sanitizeCorners(corners)
        val w = source.width.toFloat()
        val h = source.height.toFloat()

        val tlX = safe.topLeftX * w
        val tlY = safe.topLeftY * h
        val trX = safe.topRightX * w
        val trY = safe.topRightY * h
        val brX = safe.bottomRightX * w
        val brY = safe.bottomRightY * h
        val blX = safe.bottomLeftX * w
        val blY = safe.bottomLeftY * h

        val topWidth = hypot(trX - tlX, trY - tlY)
        val bottomWidth = hypot(brX - blX, brY - blY)
        val leftHeight = hypot(blX - tlX, blY - tlY)
        val rightHeight = hypot(brX - trX, brY - trY)

        val avgW = (topWidth + bottomWidth) * 0.5f
        val avgH = (leftHeight + rightHeight) * 0.5f
        val rawW = max(avgW, max(topWidth, bottomWidth) * 0.95f)
        val rawH = max(avgH, max(leftHeight, rightHeight) * 0.95f)
        val longRaw = max(rawW, rawH).coerceAtLeast(1f)
        // Ensure even tight crops retain high-DPI crispness (at least 1800px on long side)
        val upscale = if (longRaw < 1800f) (1800f / longRaw).coerceAtMost(2.5f) else 1f
        val targetW = (rawW * upscale).roundToInt().coerceIn(320, 2400)
        val targetH = (rawH * upscale).roundToInt().coerceIn(320, 3200)

        val srcPoly = floatArrayOf(
            tlX, tlY,
            trX, trY,
            brX, brY,
            blX, blY
        )
        val dstPoly = floatArrayOf(
            0f, 0f,
            targetW.toFloat(), 0f,
            targetW.toFloat(), targetH.toFloat(),
            0f, targetH.toFloat()
        )

        val matrix = Matrix().apply {
            setPolyToPoly(srcPoly, 0, dstPoly, 0, 4)
        }

        val warped = Bitmap.createBitmap(targetW, targetH, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(warped)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG or Paint.DITHER_FLAG)
        canvas.drawColor(Color.WHITE)
        canvas.drawBitmap(source, matrix, paint)

        val (straightened, angle) = autoStraightenDocument(warped)
        val crisp = sharpenUnsharpMask(straightened, amount = 0.25f, coring = 5)
        crisp to angle
    }

    /**
     * Auto-repairs BOTH paper geometry and internal text orientation:
     * 1. Detects sideways (90/270) or upside-down (180) printed text inside a straight paper border via ML Kit.
     * 2. Measures exact line-baseline slant (with elliptical projection-profile fallback -22..+22 deg)
     *    so neither the paper nor the text lines inside ever remain tilted.
     */
    suspend fun autoStraightenDocument(source: Bitmap): Pair<Bitmap, Float> = withContext(Dispatchers.Default) {
        try {
            val ocrOrient = try {
                OcrEngine.detectTextOrientation(source)
            } catch (_: Throwable) {
                null
            }

            val coarseRot = ocrOrient?.clockwiseRotation90 ?: 0
            val workingSource = if (coarseRot != 0) rotateBitmap(source, coarseRot) else source

            val fineAngle = when {
                ocrOrient != null && ocrOrient.lineCount >= 2 && ocrOrient.charCount >= 12 -> {
                    val candidate = -ocrOrient.skewDegrees
                    when {
                        abs(candidate) in 0.4f..22f -> candidate
                        abs(candidate) < 0.4f && ocrOrient.lineCount >= 3 -> 0f
                        else -> estimateDeskewByProjection(workingSource)
                    }
                }
                else -> estimateDeskewByProjection(workingSource)
            }

            if (abs(fineAngle) < 0.4f) {
                val reported = if (coarseRot != 0) coarseRot.toFloat() else 0f
                return@withContext workingSource to reported
            }

            val rad = Math.toRadians(abs(fineAngle).toDouble())
            val cosA = cos(rad)
            val sinA = sin(rad)
            val origW = workingSource.width.toDouble()
            val origH = workingSource.height.toDouble()

            val inscribedScale = min(
                origW / (origW * cosA + origH * sinA),
                origH / (origW * sinA + origH * cosA)
            ).coerceIn(0.45, 1.0)
            // Keep >= 90% page width/height on steep internal text skews so margin words aren't clipped
            val insetScale = if (abs(fineAngle) > 8f) max(inscribedScale, 0.90) else inscribedScale

            val cropW = (origW * insetScale).roundToInt().coerceIn(200, (origW * 1.15).roundToInt())
            val cropH = (origH * insetScale).roundToInt().coerceIn(200, (origH * 1.15).roundToInt())

            val out = Bitmap.createBitmap(cropW, cropH, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(out)
            canvas.drawColor(Color.WHITE)
            val matrix = Matrix().apply {
                postTranslate((-origW * 0.5).toFloat(), (-origH * 0.5).toFloat())
                postRotate(fineAngle)
                postTranslate(cropW * 0.5f, cropH * 0.5f)
            }
            val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG or Paint.DITHER_FLAG)
            canvas.drawBitmap(workingSource, matrix, paint)

            val reported = if (coarseRot != 0) coarseRot.toFloat() + fineAngle else fineAngle
            out to reported
        } catch (_: Exception) {
            source to 0f
        }
    }

    private fun estimateDeskewByProjection(source: Bitmap): Float {
        val maxDim = 280
        val scale = min(1f, maxDim.toFloat() / max(source.width, source.height))
        val sw = (source.width * scale).roundToInt().coerceAtLeast(48)
        val sh = (source.height * scale).roundToInt().coerceAtLeast(48)
        val small = if (scale < 1f) Bitmap.createScaledBitmap(source, sw, sh, true) else source

        val pixels = IntArray(sw * sh)
        small.getPixels(pixels, 0, sw, 0, 0, sw, sh)
        val lum = FloatArray(sw * sh)
        for (i in pixels.indices) {
            val c = pixels[i]
            lum[i] = 0.299f * ((c shr 16) and 0xFF) +
                0.587f * ((c shr 8) and 0xFF) +
                0.114f * (c and 0xFF)
        }

        // Integral image for O(1) 11x11 local background estimation
        val stride = sw + 1
        val sat = FloatArray(stride * (sh + 1))
        for (y in 0 until sh) {
            var rowAcc = 0f
            for (x in 0 until sw) {
                rowAcc += lum[y * sw + x]
                sat[(y + 1) * stride + (x + 1)] = sat[y * stride + (x + 1)] + rowAcc
            }
        }

        val ink = FloatArray(sw * sh)
        var totalInk = 0f
        val boxR = 5
        for (y in 1 until sh - 1) {
            val y0 = max(0, y - boxR)
            val y1 = min(sh - 1, y + boxR)
            for (x in 1 until sw - 1) {
                val x0 = max(0, x - boxR)
                val x1 = min(sw - 1, x + boxR)
                val area = ((x1 - x0 + 1) * (y1 - y0 + 1)).toFloat()
                val sum = sat[(y1 + 1) * stride + (x1 + 1)] -
                    sat[y0 * stride + (x1 + 1)] -
                    sat[(y1 + 1) * stride + x0] +
                    sat[y0 * stride + x0]
                val localMean = sum / area
                val idx = y * sw + x
                val darkText = max(0f, localMean - lum[idx] - 7f)
                val vertEdge = abs(lum[idx] - lum[(y - 1) * sw + x]) * 0.35f
                val wVal = darkText + vertEdge
                ink[idx] = wVal
                totalInk += wVal
            }
        }

        if (totalInk < sw * sh * 0.9f) return 0f
        return computeBestDeskewAngle(ink, sw, sh)
    }

    /**
     * Full-body elliptical projection-profile variance deskew estimator (-22°..+22°).
     */
    internal fun computeBestDeskewAngle(ink: FloatArray, width: Int, height: Int): Float {
        val cx = width * 0.5
        val cy = height * 0.5
        val rx = width * 0.46
        val ry = height * 0.46
        val invRxSq = 1.0 / (rx * rx).coerceAtLeast(1.0)
        val invRySq = 1.0 / (ry * ry).coerceAtLeast(1.0)
        val minChordSamples = max(4, (rx * 0.14).roundToInt())

        fun scoreAngle(angleDeg: Float): Double {
            val rad = Math.toRadians(angleDeg.toDouble())
            val cosA = cos(rad)
            val sinA = sin(rad)
            val rowInkSum = DoubleArray(height)
            val rowSamples = IntArray(height)

            var y = 1
            while (y < height - 1) {
                val dy = y - cy
                val dyNorm = dy * dy * invRySq
                if (dyNorm <= 1.0) {
                    var x = 1
                    while (x < width - 1) {
                        val dx = x - cx
                        if (dx * dx * invRxSq + dyNorm <= 1.0) {
                            val ryProj = (dx * sinA + dy * cosA + cy).roundToInt()
                            if (ryProj in 0 until height) {
                                rowSamples[ryProj]++
                                val v = ink[y * width + x]
                                if (v > 0f) {
                                    rowInkSum[ryProj] += v
                                }
                            }
                        }
                        x += 2
                    }
                }
                y += 2
            }

            var mean = 0.0
            var activeRows = 0
            val densities = DoubleArray(height)
            for (r in 0 until height) {
                if (rowSamples[r] >= minChordSamples) {
                    val d = rowInkSum[r] / rowSamples[r]
                    densities[r] = d
                    mean += d
                    activeRows++
                }
            }
            if (activeRows < 8) return 0.0
            mean /= activeRows

            var variance = 0.0
            for (r in 0 until height) {
                if (rowSamples[r] >= minChordSamples) {
                    val diff = densities[r] - mean
                    variance += diff * diff
                }
            }
            return variance / activeRows
        }

        val zeroScore = scoreAngle(0f)
        if (zeroScore <= 0.0) return 0f
        var bestAngle = 0f
        var bestScore = zeroScore

        // Coarse search: -22° to +22° step 1.0°
        var a = -22f
        while (a <= 22f) {
            val s = scoreAngle(a)
            if (s > bestScore) {
                bestScore = s
                bestAngle = a
            }
            a += 1f
        }

        // Fine search around coarse winner: +/- 1.0° step 0.2°
        val coarseCenter = bestAngle
        var f = (coarseCenter - 1f).coerceAtLeast(-22f)
        val fEnd = (coarseCenter + 1f).coerceAtMost(22f)
        while (f <= fEnd) {
            val s = scoreAngle(f)
            if (s > bestScore) {
                bestScore = s
                bestAngle = f
            }
            f += 0.2f
        }

        // Require decisive (>= 10%) line-alignment gain over 0° before rotating
        return if (bestScore >= zeroScore * 1.10) bestAngle else 0f
    }

    suspend fun rotateBitmap(source: Bitmap, degrees: Int): Bitmap = withContext(Dispatchers.Default) {
        val normalized = ((degrees % 360) + 360) % 360
        if (normalized == 0) return@withContext source
        val matrix = Matrix().apply { postRotate(normalized.toFloat()) }
        Bitmap.createBitmap(source, 0, 0, source.width, source.height, matrix, true)
    }

    /**
     * Applies CamScanner-style document enhancement:
     * - Local white-paper illumination normalization (makes shadowed/yellowish paper bright white)
     * - Crisp text black-point + contrast enhancement (while preserving colored ink/stamps in Magic Color)
     * - Unsharp-mask sharpening so text stays sharp and legible
     */
    suspend fun applyEnhancement(
        source: Bitmap,
        filterMode: FilterMode,
        brightnessOffset: Float = 0f,
        contrastScale: Float = 1f
    ): Bitmap = withContext(Dispatchers.Default) {
        when (filterMode) {
            FilterMode.ORIGINAL -> {
                val base = if (brightnessOffset != 0f || contrastScale != 1f) {
                    applyColorMatrixAdjust(source, brightnessOffset, contrastScale)
                } else {
                    source
                }
                sharpenUnsharpMask(base, amount = 0.75f, coring = 3)
            }
            FilterMode.MAGIC_COLOR -> {
                normalizeWhitePaperAndText(
                    source = source,
                    whitenStrength = 1.0f,
                    contrastBoost = 1.0f * contrastScale,
                    brightnessOffset = brightnessOffset,
                    saturationBoost = 1.28f,
                    bwMode = false
                )
            }
            FilterMode.GRAYSCALE -> {
                normalizeWhitePaperAndText(
                    source = source,
                    whitenStrength = 0.98f,
                    contrastBoost = 1.0f * contrastScale,
                    brightnessOffset = brightnessOffset,
                    saturationBoost = 0f,
                    bwMode = false
                )
            }
            FilterMode.BW_DOCUMENT -> {
                normalizeWhitePaperAndText(
                    source = source,
                    whitenStrength = 1.0f,
                    contrastBoost = 1.18f * contrastScale,
                    brightnessOffset = brightnessOffset,
                    saturationBoost = 0f,
                    bwMode = true
                )
            }
            FilterMode.LIGHTEN -> {
                normalizeWhitePaperAndText(
                    source = source,
                    whitenStrength = 0.82f,
                    contrastBoost = 0.88f * contrastScale,
                    brightnessOffset = brightnessOffset + 12f,
                    saturationBoost = 1.10f,
                    bwMode = false
                )
            }
        }
    }

    private fun applyColorMatrixAdjust(
        source: Bitmap,
        brightnessOffset: Float,
        contrastScale: Float
    ): Bitmap {
        val result = Bitmap.createBitmap(source.width, source.height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(result)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
        val t = (-0.5f * contrastScale + 0.5f) * 255f + brightnessOffset
        val cm = ColorMatrix(
            floatArrayOf(
                contrastScale, 0f, 0f, 0f, t,
                0f, contrastScale, 0f, 0f, t,
                0f, 0f, contrastScale, 0f, t,
                0f, 0f, 0f, 1f, 0f
            )
        )
        paint.colorFilter = ColorMatrixColorFilter(cm)
        canvas.drawBitmap(source, 0f, 0f, paint)
        return result
    }

    /**
     * CamScanner-grade Magic Color / Document enhancement pipeline:
     * 1. Neutral-gated background illumination grid (ignores saturated colored logos so hues stay pure).
     * 2. Soft luminance-blended white balance normalization.
     * 3. Directional stroke-continuity bridge + asymmetric pre-tone unsharp mask so faint ballpoint
     *    handwriting becomes bold, connected, and dark without breaking letters.
     * 4. Continuous subtractive + chroma-aware tone shaping preserving vivid colored logos & stamps.
     */
    private fun normalizeWhitePaperAndText(
        source: Bitmap,
        whitenStrength: Float,
        contrastBoost: Float,
        brightnessOffset: Float,
        saturationBoost: Float,
        bwMode: Boolean
    ): Bitmap {
        val w = source.width
        val h = source.height
        val pixels = IntArray(w * h)
        source.getPixels(pixels, 0, w, 0, 0, w, h)

        // 1. Coarse neutral illumination map (~120px on long edge)
        val gridMax = 120
        val gridScale = min(1f, gridMax.toFloat() / max(w, h))
        val gw = (w * gridScale).roundToInt().coerceAtLeast(16)
        val gh = (h * gridScale).roundToInt().coerceAtLeast(16)
        val small = Bitmap.createScaledBitmap(source, gw, gh, true)
        val smallPixels = IntArray(gw * gh)
        small.getPixels(smallPixels, 0, gw, 0, 0, gw, gh)

        val cellR = FloatArray(gw * gh)
        val cellG = FloatArray(gw * gh)
        val cellB = FloatArray(gw * gh)
        val cellLum = FloatArray(gw * gh)
        val cellChroma = FloatArray(gw * gh)
        for (i in smallPixels.indices) {
            val c = smallPixels[i]
            val r = ((c shr 16) and 0xFF).toFloat()
            val g = ((c shr 8) and 0xFF).toFloat()
            val b = (c and 0xFF).toFloat()
            cellR[i] = r
            cellG[i] = g
            cellB[i] = b
            cellLum[i] = 0.299f * r + 0.587f * g + 0.114f * b
            cellChroma[i] = max(r, max(g, b)) - min(r, min(g, b))
        }

        // 7x7 local brightest neutral pixel (prefers chroma < 26 so yellow/blue logos never distort background)
        val maxR = FloatArray(gw * gh)
        val maxG = FloatArray(gw * gh)
        val maxB = FloatArray(gw * gh)
        for (y in 0 until gh) {
            for (x in 0 until gw) {
                var bestNeutral = -1
                var bestNL = -1f
                var bestAny = y * gw + x
                var bestAL = -1f
                for (dy in -3..3) {
                    val ny = (y + dy).coerceIn(0, gh - 1)
                    for (dx in -3..3) {
                        val nx = (x + dx).coerceIn(0, gw - 1)
                        val idx = ny * gw + nx
                        val lum = cellLum[idx]
                        if (lum > bestAL) {
                            bestAL = lum
                            bestAny = idx
                        }
                        if (cellChroma[idx] < 26f && lum > bestNL) {
                            bestNL = lum
                            bestNeutral = idx
                        }
                    }
                }
                val pick = if (bestNeutral >= 0) bestNeutral else bestAny
                val outIdx = y * gw + x
                maxR[outIdx] = cellR[pick].coerceAtLeast(48f)
                maxG[outIdx] = cellG[pick].coerceAtLeast(48f)
                maxB[outIdx] = cellB[pick].coerceAtLeast(48f)
            }
        }

        // 3x3 smooth pass for seamless background transitions
        val bgR = FloatArray(gw * gh)
        val bgG = FloatArray(gw * gh)
        val bgB = FloatArray(gw * gh)
        for (y in 0 until gh) {
            for (x in 0 until gw) {
                var sr = 0f
                var sg = 0f
                var sb = 0f
                var cnt = 0
                for (dy in -1..1) {
                    val ny = (y + dy).coerceIn(0, gh - 1)
                    for (dx in -1..1) {
                        val nx = (x + dx).coerceIn(0, gw - 1)
                        val idx = ny * gw + nx
                        sr += maxR[idx]
                        sg += maxG[idx]
                        sb += maxB[idx]
                        cnt++
                    }
                }
                val outIdx = y * gw + x
                bgR[outIdx] = sr / cnt
                bgG[outIdx] = sg / cnt
                bgB[outIdx] = sb / cnt
            }
        }

        val scaleX = (gw - 1).toFloat() / max(1, w - 1)
        val scaleY = (gh - 1).toFloat() / max(1, h - 1)
        val invWhiten = 1f - whitenStrength

        val nrArr = FloatArray(w * h)
        val ngArr = FloatArray(w * h)
        val nbArr = FloatArray(w * h)
        val nLum = FloatArray(w * h)

        for (y in 0 until h) {
            val gy = y * scaleY
            val y0 = gy.toInt().coerceIn(0, gh - 1)
            val y1 = (y0 + 1).coerceIn(0, gh - 1)
            val fy = gy - y0

            for (x in 0 until w) {
                val gx = x * scaleX
                val x0 = gx.toInt().coerceIn(0, gw - 1)
                val x1 = (x0 + 1).coerceIn(0, gw - 1)
                val fx = gx - x0

                val i00 = y0 * gw + x0
                val i10 = y0 * gw + x1
                val i01 = y1 * gw + x0
                val i11 = y1 * gw + x1

                val w00 = (1f - fx) * (1f - fy)
                val w10 = fx * (1f - fy)
                val w01 = (1f - fx) * fy
                val w11 = fx * fy

                val lr = bgR[i00] * w00 + bgR[i10] * w10 + bgR[i01] * w01 + bgR[i11] * w11
                val lg = bgG[i00] * w00 + bgG[i10] * w10 + bgG[i01] * w01 + bgG[i11] * w11
                val lb = bgB[i00] * w00 + bgB[i10] * w10 + bgB[i01] * w01 + bgB[i11] * w11

                val lMean = 0.299f * lr + 0.587f * lg + 0.114f * lb
                val lrSoft = lr * 0.60f + lMean * 0.40f
                val lgSoft = lg * 0.60f + lMean * 0.40f
                val lbSoft = lb * 0.60f + lMean * 0.40f

                val idx = y * w + x
                val c = pixels[idx]
                val r = ((c shr 16) and 0xFF).toFloat()
                val g = ((c shr 8) and 0xFF).toFloat()
                val b = (c and 0xFF).toFloat()

                val normR = (r * 255f / lrSoft).coerceIn(0f, 255f)
                val normG = (g * 255f / lgSoft).coerceIn(0f, 255f)
                val normB = (b * 255f / lbSoft).coerceIn(0f, 255f)

                val rr = r * invWhiten + normR * whitenStrength
                val gg = g * invWhiten + normG * whitenStrength
                val bb = b * invWhiten + normB * whitenStrength

                nrArr[idx] = rr
                ngArr[idx] = gg
                nbArr[idx] = bb
                nLum[idx] = 0.299f * rr + 0.587f * gg + 0.114f * bb
            }
        }

        // Separable 5x5 local min & local max luminance
        val minH = FloatArray(w * h)
        val maxH = FloatArray(w * h)
        for (y in 0 until h) {
            val row = y * w
            for (x in 0 until w) {
                var mn = 255f
                var mx = 0f
                val x0 = max(0, x - 2)
                val x1 = min(w - 1, x + 2)
                for (nx in x0..x1) {
                    val v = nLum[row + nx]
                    if (v < mn) mn = v
                    if (v > mx) mx = v
                }
                minH[row + x] = mn
                maxH[row + x] = mx
            }
        }
        val localMin5 = FloatArray(w * h)
        val localMax5 = FloatArray(w * h)
        for (y in 0 until h) {
            val y0 = max(0, y - 2)
            val y1 = min(h - 1, y + 2)
            for (x in 0 until w) {
                var mn = 255f
                var mx = 0f
                for (ny in y0..y1) {
                    val idx = ny * w + x
                    if (minH[idx] < mn) mn = minH[idx]
                    if (maxH[idx] > mx) mx = maxH[idx]
                }
                localMin5[y * w + x] = mn
                localMax5[y * w + x] = mx
            }
        }

        // 2. Adaptive continuity + sharpening (gentler for typed text to avoid letter touching/merging)
        val sharpR = FloatArray(w * h)
        val sharpG = FloatArray(w * h)
        val sharpB = FloatArray(w * h)

        for (y in 0 until h) {
            val ym = max(0, y - 1)
            val yp = min(h - 1, y + 1)
            val rowM = ym * w
            val rowC = y * w
            val rowP = yp * w

            for (x in 0 until w) {
                val xm = max(0, x - 1)
                val xp = min(w - 1, x + 1)
                val idx = rowC + x

                var cr = nrArr[idx]
                var cg = ngArr[idx]
                var cb = nbArr[idx]

                val blurR = (
                    nrArr[rowM + xm] + 2f * nrArr[rowM + x] + nrArr[rowM + xp] +
                        2f * nrArr[rowC + xm] + 4f * cr + 2f * nrArr[rowC + xp] +
                        nrArr[rowP + xm] + 2f * nrArr[rowP + x] + nrArr[rowP + xp]
                    ) / 16f
                val blurG = (
                    ngArr[rowM + xm] + 2f * ngArr[rowM + x] + ngArr[rowM + xp] +
                        2f * ngArr[rowC + xm] + 4f * cg + 2f * ngArr[rowC + xp] +
                        ngArr[rowP + xm] + 2f * ngArr[rowP + x] + ngArr[rowP + xp]
                    ) / 16f
                val blurB = (
                    nbArr[rowM + xm] + 2f * nbArr[rowM + x] + nbArr[rowM + xp] +
                        2f * nbArr[rowC + xm] + 4f * cb + 2f * nbArr[rowC + xp] +
                        nbArr[rowP + xm] + 2f * nbArr[rowP + x] + nbArr[rowP + xp]
                    ) / 16f

                val cLum = nLum[idx]
                val cChroma = max(cr, max(cg, cb)) - min(cr, min(cg, cb))
                val lMin = localMin5[idx]
                val faintW = max(0f, min(1f, (lMin - 92f) / 46f))
                val localDrop = localMax5[idx] - cLum

                if (faintW > 0.20f && cChroma < 26f && cLum > 115f && cLum < 225f && localDrop >= 12f) {
                    val lL = nLum[rowC + xm]
                    val lR = nLum[rowC + xp]
                    val lU = nLum[rowM + x]
                    val lD = nLum[rowP + x]
                    val lUL = nLum[rowM + xm]
                    val lDR = nLum[rowP + xp]
                    val lUR = nLum[rowM + xp]
                    val lDL = nLum[rowP + xm]

                    var bridgeTarget = cLum
                    if (lL < cLum - 16f && lR < cLum - 16f) bridgeTarget = min(bridgeTarget, (lL + lR) * 0.5f)
                    if (lU < cLum - 16f && lD < cLum - 16f) bridgeTarget = min(bridgeTarget, (lU + lD) * 0.5f)
                    if (lUL < cLum - 16f && lDR < cLum - 16f) bridgeTarget = min(bridgeTarget, (lUL + lDR) * 0.5f)
                    if (lUR < cLum - 16f && lDL < cLum - 16f) bridgeTarget = min(bridgeTarget, (lUR + lDL) * 0.5f)

                    if (bridgeTarget < cLum) {
                        val pull = 0.22f * faintW
                        val ratio = (cLum - (cLum - bridgeTarget) * pull) / max(1f, cLum)
                        cr *= ratio
                        cg *= ratio
                        cb *= ratio
                    }
                }

                val dr = cr - blurR
                val dg = cg - blurG
                val db = cb - blurB
                val darkAmt = 0.55f + 1.25f * faintW
                val lightAmt = 1.35f - 0.60f * faintW
                val amtR = if (dr < 0f) darkAmt else lightAmt
                val amtG = if (dg < 0f) darkAmt else lightAmt
                val amtB = if (db < 0f) darkAmt else lightAmt

                sharpR[idx] = if (abs(dr) > 2.5f) (cr + dr * amtR).coerceIn(0f, 255f) else cr
                sharpG[idx] = if (abs(dg) > 2.5f) (cg + dg * amtG).coerceIn(0f, 255f) else cg
                sharpB[idx] = if (abs(db) > 2.5f) (cb + db * amtB).coerceIn(0f, 255f) else cb
            }
        }

        // 3. Clean spotless background + thinner typed text curve
        val cutoffBase = (234f - brightnessOffset * 0.45f).coerceIn(190f, 250f)
        val satScale = saturationBoost / 1.28f

        for (i in pixels.indices) {
            val sr = sharpR[i]
            val sg = sharpG[i]
            val sb = sharpB[i]

            val lum = 0.299f * sr + 0.587f * sg + 0.114f * sb
            val maxC = max(sr, max(sg, sb))
            val minC = min(sr, min(sg, sb))
            val chroma = maxC - minC

            val lMin = localMin5[i]
            val faintW = max(0f, min(1f, (lMin - 92f) / 46f))
            val localDrop = localMax5[i] - lum

            if (chroma < 22f && lum >= 204f && localDrop < 16f) {
                pixels[i] = 0xFFFFFFFF.toInt()
                continue
            }

            val whiteCutoff = min(253f, (214f + 18f * faintW) + chroma * 0.55f)
            if (lum >= whiteCutoff && (chroma < 24f || saturationBoost == 0f)) {
                pixels[i] = 0xFFFFFFFF.toInt()
                continue
            }

            val inkFactor = max(0f, (whiteCutoff - lum) / whiteCutoff)

            if (bwMode) {
                val s = min(1f, inkFactor * 3.45f).toDouble().pow(0.56).toFloat()
                val boostedInk = max(inkFactor, s)
                val targetLum = (255f * (1f - boostedInk)).coerceIn(0f, 255f)
                val pushed = when {
                    targetLum < 105f -> (targetLum * 0.45f)
                    targetLum > 236f -> 255f
                    else -> targetLum
                }
                val v = pushed.roundToInt().coerceIn(0, 255)
                pixels[i] = (0xFF shl 24) or (v shl 16) or (v shl 8) or v
            } else if (saturationBoost == 0f) {
                val gain = 1.20f + 1.65f * faintW
                val exp = 1.05f - 0.39f * faintW
                val s = min(1f, inkFactor * gain).toDouble().pow(exp.toDouble()).toFloat()
                val boostedInk = max(inkFactor * 0.92f, s)
                val v = (255f * (1f - boostedInk)).roundToInt().coerceIn(0, 255)
                pixels[i] = (0xFF shl 24) or (v shl 16) or (v shl 8) or v
            } else {
                val boostedInk = if (chroma > 42f) {
                    val s = min(1f, inkFactor * 1.50f).toDouble().pow(0.90).toFloat()
                    max(inkFactor * 1.12f, s)
                } else if (chroma > 16f) {
                    val s = min(1f, inkFactor * 1.65f).toDouble().pow(0.85).toFloat()
                    max(inkFactor * 1.15f, s)
                } else {
                    val gain = 1.20f + 1.65f * faintW
                    val exp = 1.05f - 0.39f * faintW
                    val s = min(1f, inkFactor * gain).toDouble().pow(exp.toDouble()).toFloat()
                    max(inkFactor * 0.92f, s)
                }
                val targetLum = (255f * (1f - boostedInk)).coerceIn(0f, 255f)
                val satGain = when {
                    chroma > 42f -> 1.32f * satScale
                    chroma > 16f -> 1.52f * satScale
                    else -> 0.22f
                }
                val ir = (targetLum + (sr - lum) * satGain).roundToInt().coerceIn(0, 255)
                val ig = (targetLum + (sg - lum) * satGain).roundToInt().coerceIn(0, 255)
                val ib = (targetLum + (sb - lum) * satGain).roundToInt().coerceIn(0, 255)
                pixels[i] = (0xFF shl 24) or (ir shl 16) or (ig shl 8) or ib
            }
        }

        val out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        out.setPixels(pixels, 0, w, 0, 0, w, h)
        return out
    }

    /**
     * Fast 3x3 Gaussian unsharp mask on RGB channels with noise-coring threshold
     * so text strokes and thin lines become razor sharp while clean paper stays spotless.
     */
    private fun sharpenUnsharpMask(source: Bitmap, amount: Float, coring: Int = 5): Bitmap {
        val w = source.width
        val h = source.height
        if (w < 3 || h < 3 || amount <= 0f) return source

        val src = IntArray(w * h)
        source.getPixels(src, 0, w, 0, 0, w, h)
        val dst = src.copyOf()

        for (y in 1 until h - 1) {
            val rowPrev = (y - 1) * w
            val rowCurr = y * w
            val rowNext = (y + 1) * w
            for (x in 1 until w - 1) {
                val c00 = src[rowPrev + x - 1]
                val c10 = src[rowPrev + x]
                val c20 = src[rowPrev + x + 1]
                val c01 = src[rowCurr + x - 1]
                val c11 = src[rowCurr + x]
                val c21 = src[rowCurr + x + 1]
                val c02 = src[rowNext + x - 1]
                val c12 = src[rowNext + x]
                val c22 = src[rowNext + x + 1]

                val r = (c11 shr 16) and 0xFF
                val g = (c11 shr 8) and 0xFF
                val b = c11 and 0xFF

                val blurR = (
                    ((c00 shr 16) and 0xFF) + (((c10 shr 16) and 0xFF) shl 1) + ((c20 shr 16) and 0xFF) +
                        (((c01 shr 16) and 0xFF) shl 1) + (r shl 2) + (((c21 shr 16) and 0xFF) shl 1) +
                        ((c02 shr 16) and 0xFF) + (((c12 shr 16) and 0xFF) shl 1) + ((c22 shr 16) and 0xFF)
                    ) shr 4
                val blurG = (
                    ((c00 shr 8) and 0xFF) + (((c10 shr 8) and 0xFF) shl 1) + ((c20 shr 8) and 0xFF) +
                        (((c01 shr 8) and 0xFF) shl 1) + (g shl 2) + (((c21 shr 8) and 0xFF) shl 1) +
                        ((c02 shr 8) and 0xFF) + (((c12 shr 8) and 0xFF) shl 1) + ((c22 shr 8) and 0xFF)
                    ) shr 4
                val blurB = (
                    (c00 and 0xFF) + ((c10 and 0xFF) shl 1) + (c20 and 0xFF) +
                        ((c01 and 0xFF) shl 1) + (b shl 2) + ((c21 and 0xFF) shl 1) +
                        (c02 and 0xFF) + ((c12 and 0xFF) shl 1) + (c22 and 0xFF)
                    ) shr 4

                val dr = r - blurR
                val dg = g - blurG
                val db = b - blurB

                val outR = if (abs(dr) > coring) (r + dr * amount).roundToInt().coerceIn(0, 255) else r
                val outG = if (abs(dg) > coring) (g + dg * amount).roundToInt().coerceIn(0, 255) else g
                val outB = if (abs(db) > coring) (b + db * amount).roundToInt().coerceIn(0, 255) else b

                dst[rowCurr + x] = (0xFF shl 24) or (outR shl 16) or (outG shl 8) or outB
            }
        }

        val out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        out.setPixels(dst, 0, w, 0, 0, w, h)
        return out
    }
}

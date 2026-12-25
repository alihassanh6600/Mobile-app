package com.example.scanner.utility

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
import androidx.camera.core.ImageProxy
import com.google.mlkit.vision.text.Text
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * Lightweight Android image preprocessing pipeline for Pakistani utility bills (OCR-only).
 *
 * Designed to improve ML Kit OCR accuracy on faded dot-matrix/laser prints,
 * skewed camera angles, tinted MEPCO green boxes, and SNGPL red payment boxes.
 */
object BillImagePreprocessor {

    /** Converts ML Kit [Text] into position-aware lines carrying bounding box coordinates. */
    fun toPositionedLines(visionText: Text): List<OcrPositionedLine> {
        val result = mutableListOf<OcrPositionedLine>()
        for (block in visionText.textBlocks) {
            for (line in block.lines) {
                val rect = line.boundingBox
                val text = line.text.trim()
                if (text.isEmpty()) continue
                if (rect != null) {
                    result.add(
                        OcrPositionedLine(
                            text = text,
                            left = rect.left,
                            top = rect.top,
                            right = rect.right,
                            bottom = rect.bottom,
                        ),
                    )
                } else {
                    result.add(OcrPositionedLine(text = text))
                }
            }
        }
        return result.sortedWith(compareBy<OcrPositionedLine> { it.top }.thenBy { it.left })
    }

    /** Safely converts a CameraX [ImageProxy] to an upright [Bitmap] ready for preprocessing. */
    fun toUprightBitmap(imageProxy: ImageProxy): Bitmap? {
        return try {
            val raw = imageProxy.toBitmap()
            val rotated = rotateBitmapIfNeeded(raw, imageProxy.imageInfo.rotationDegrees)
            if (rotated !== raw) raw.recycle()
            rotated
        } catch (_: Exception) {
            null
        }
    }

    /**
     * Loads a bill photo from a Gallery / Photo Picker [Uri], applies EXIF rotation correction,
     * and downsamples huge camera images safely to avoid OutOfMemoryError.
     */
    fun loadUprightBitmapFromUri(
        context: Context,
        uri: Uri,
        maxDimension: Int = 2200,
    ): Bitmap? {
        return try {
            val boundsOpts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            context.contentResolver.openInputStream(uri)?.use { stream ->
                BitmapFactory.decodeStream(stream, null, boundsOpts)
            }
            if (boundsOpts.outWidth <= 0 || boundsOpts.outHeight <= 0) return null

            var sampleSize = 1
            val longest = max(boundsOpts.outWidth, boundsOpts.outHeight)
            while (longest / sampleSize > maxDimension * 1.5f) {
                sampleSize *= 2
            }

            val decodeOpts = BitmapFactory.Options().apply {
                inSampleSize = sampleSize
                inPreferredConfig = Bitmap.Config.ARGB_8888
            }
            val raw = context.contentResolver.openInputStream(uri)?.use { stream ->
                BitmapFactory.decodeStream(stream, null, decodeOpts)
            } ?: return null

            val exifRotation = try {
                context.contentResolver.openInputStream(uri)?.use { stream ->
                    when (
                        ExifInterface(stream).getAttributeInt(
                            ExifInterface.TAG_ORIENTATION,
                            ExifInterface.ORIENTATION_NORMAL,
                        )
                    ) {
                        ExifInterface.ORIENTATION_ROTATE_90 -> 90
                        ExifInterface.ORIENTATION_ROTATE_180 -> 180
                        ExifInterface.ORIENTATION_ROTATE_270 -> 270
                        else -> 0
                    }
                } ?: 0
            } catch (_: Exception) {
                0
            }

            val rotated = rotateBitmapIfNeeded(raw, exifRotation)
            if (rotated !== raw) raw.recycle()
            val scaled = scaleForOcr(rotated, minWidth = 1000, maxDimension = maxDimension)
            if (scaled !== rotated) rotated.recycle()
            scaled
        } catch (_: Exception) {
            null
        }
    }

    /** Rotates [source] upright when [rotationDegrees] is non-zero. */
    fun rotateBitmapIfNeeded(source: Bitmap, rotationDegrees: Int): Bitmap {
        val normalized = ((rotationDegrees % 360) + 360) % 360
        if (normalized == 0) return source
        val matrix = Matrix().apply { postRotate(normalized.toFloat()) }
        return Bitmap.createBitmap(source, 0, 0, source.width, source.height, matrix, true)
    }

    /**
     * Scales [source] into a comfortable OCR resolution band while keeping aspect ratio.
     * Small crops are upscaled for crisper digits; huge renders are capped to prevent OOM.
     */
    fun scaleForOcr(
        source: Bitmap,
        minWidth: Int = 1000,
        maxDimension: Int = 2200,
    ): Bitmap {
        val w = source.width
        val h = source.height
        if (w <= 0 || h <= 0) return source

        val longest = max(w, h)
        val scale = when {
            longest > maxDimension -> maxDimension.toFloat() / longest.toFloat()
            w < minWidth -> (minWidth.toFloat() / w.toFloat()).coerceAtMost(2.5f)
            else -> 1f
        }
        if (scale in 0.98f..1.02f) return source

        val targetW = (w * scale).roundToInt().coerceAtLeast(1)
        val targetH = (h * scale).roundToInt().coerceAtLeast(1)
        return Bitmap.createScaledBitmap(source, targetW, targetH, true)
    }

    /**
     * Applies grayscale conversion + contrast/brightness enhancement to suppress
     * tinted bill backgrounds (e.g., green/blue/yellow PITC & SNGPL red shading).
     */
    fun enhanceForBillOcr(
        source: Bitmap,
        contrast: Float = 1.52f,
        brightness: Float = -26f,
    ): Bitmap {
        val out = Bitmap.createBitmap(source.width, source.height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(out)
        val grayMatrix = ColorMatrix().apply { setSaturation(0f) }
        val contrastMatrix = ColorMatrix(
            floatArrayOf(
                contrast, 0f, 0f, 0f, brightness,
                0f, contrast, 0f, 0f, brightness,
                0f, 0f, contrast, 0f, brightness,
                0f, 0f, 0f, 1f, 0f,
            ),
        )
        grayMatrix.postConcat(contrastMatrix)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            colorFilter = ColorMatrixColorFilter(grayMatrix)
        }
        canvas.drawBitmap(source, 0f, 0f, paint)
        return out
    }

    /**
     * Crops the lower payment-slip portion of a utility bill where Original Due Date,
     * Payable Within Due Date, and TILL / AFTER rows are printed (MEPCO/WAPDA).
     */
    fun cropPaymentSlipRegion(source: Bitmap, startFraction: Float = 0.50f): Bitmap {
        val clampedStart = startFraction.coerceIn(0.25f, 0.85f)
        val top = (source.height * clampedStart).roundToInt().coerceIn(0, (source.height - 1).coerceAtLeast(0))
        val height = (source.height - top).coerceAtLeast(1)
        return Bitmap.createBitmap(source, 0, top, source.width, height)
    }

    /**
     * Crops a vertical slice of [source] (e.g., upper-middle band for SNGPL Account ID & 3 boxes,
     * or lower payment stub for MEPCO green box).
     */
    fun cropVerticalBand(
        source: Bitmap,
        startFraction: Float,
        endFraction: Float,
    ): Bitmap {
        val s = startFraction.coerceIn(0f, 0.9f)
        val e = endFraction.coerceIn(s + 0.1f, 1f)
        val top = (source.height * s).roundToInt().coerceIn(0, (source.height - 1).coerceAtLeast(0))
        val bottom = (source.height * e).roundToInt().coerceIn(top + 1, source.height)
        return Bitmap.createBitmap(source, 0, top, source.width, bottom - top)
    }

    /**
     * SNGPL-specific red-box locator: detects the leftmost saturated-red rectangular payment box
     * ("Payable within Due Date (Rs.)") on SNGPL gas bills and returns a slightly padded crop so
     * digits overlapping the bottom-left edge (e.g., "1,580") remain intact for ML Kit OCR.
     *
     * Returns null when no distinct red box is present in the frame.
     */
    fun cropFirstRedBoxRegion(source: Bitmap): Bitmap? {
        val w = source.width
        val h = source.height
        if (w < 120 || h < 80) return null

        // Downsample onto a fast scanning grid to keep detection under ~10ms on mobile CPUs
        val gridW = 160
        val gridH = ((h.toFloat() / w.toFloat()) * gridW).roundToInt().coerceIn(40, 220)
        val thumb = Bitmap.createScaledBitmap(source, gridW, gridH, false)
        val pixels = IntArray(gridW * gridH)
        thumb.getPixels(pixels, 0, gridW, 0, 0, gridW, gridH)
        if (thumb !== source) thumb.recycle()

        fun isSngplRed(pixel: Int): Boolean {
            val r = Color.red(pixel)
            val g = Color.green(pixel)
            val b = Color.blue(pixel)
            return r >= 175 && (r - g) >= 42 && (r - b) >= 42 && g < 185 && b < 185
        }

        // Find horizontal clusters of red pixels by column count
        val rowRedCounts = IntArray(gridH)
        for (y in 0 until gridH) {
            val rowOffset = y * gridW
            var count = 0
            for (x in 0 until gridW) {
                if (isSngplRed(pixels[rowOffset + x])) count++
            }
            rowRedCounts[y] = count
        }

        val minRowRed = (gridW * 0.14f).roundToInt().coerceAtLeast(10)
        val activeRows = rowRedCounts.indices.filter { rowRedCounts[it] >= minRowRed }
        if (activeRows.size < 3) return null

        // Keep the densest contiguous vertical band (the 3 side-by-side SNGPL boxes sit on one band)
        var bestBandStart = activeRows.first()
        var bestBandEnd = activeRows.first()
        var curStart = activeRows.first()
        var prev = activeRows.first()
        for (i in 1 until activeRows.size) {
            val y = activeRows[i]
            if (y - prev <= 3) {
                if (y - curStart > bestBandEnd - bestBandStart) {
                    bestBandStart = curStart
                    bestBandEnd = y
                }
            } else {
                curStart = y
            }
            prev = y
        }
        val bandH = bestBandEnd - bestBandStart + 1
        if (bandH < 3) return null

        // Locate contiguous horizontal red segments within the vertical band
        val colRedCounts = IntArray(gridW)
        for (y in bestBandStart..bestBandEnd) {
            val rowOffset = y * gridW
            for (x in 0 until gridW) {
                if (isSngplRed(pixels[rowOffset + x])) colRedCounts[x]++
            }
        }
        val minColRed = (bandH * 0.35f).roundToInt().coerceAtLeast(2)
        val runs = mutableListOf<IntRange>()
        var runStart = -1
        for (x in 0 until gridW) {
            if (colRedCounts[x] >= minColRed) {
                if (runStart == -1) runStart = x
            } else if (runStart != -1) {
                if (x - runStart >= 10) runs.add(runStart until x)
                runStart = -1
            }
        }
        if (runStart != -1 && gridW - runStart >= 10) {
            runs.add(runStart until gridW)
        }
        val firstBox = runs.firstOrNull() ?: return null

        // Convert grid coordinates back to source bitmap pixels with generous padding so overlapping digits aren't clipped
        val scaleX = w.toFloat() / gridW.toFloat()
        val scaleY = h.toFloat() / gridH.toFloat()
        val padX = ((firstBox.last - firstBox.first) * scaleX * 0.14f).roundToInt().coerceAtLeast(8)
        val padTop = (bandH * scaleY * 0.15f).roundToInt().coerceAtLeast(6)
        val padBottom = (bandH * scaleY * 0.28f).roundToInt().coerceAtLeast(10)

        val left = (firstBox.first * scaleX).roundToInt() - padX
        val right = ((firstBox.last + 1) * scaleX).roundToInt() + padX
        val top = (bestBandStart * scaleY).roundToInt() - padTop
        val bottom = ((bestBandEnd + 1) * scaleY).roundToInt() + padBottom

        val clampedLeft = left.coerceIn(0, w - 1)
        val clampedTop = top.coerceIn(0, h - 1)
        val clampedRight = right.coerceIn(clampedLeft + 1, w)
        val clampedBottom = bottom.coerceIn(clampedTop + 1, h)

        return Bitmap.createBitmap(
            source,
            clampedLeft,
            clampedTop,
            clampedRight - clampedLeft,
            clampedBottom - clampedTop,
        )
    }

    /**
     * Lightweight 3x3 sharpening pass for small cropped payment-slip / reference-header regions
     * to separate thin digits on thermal or low-DPI scans.
     */
    fun sharpenGrayscaleCrop(source: Bitmap): Bitmap {
        val w = source.width
        val h = source.height
        if (w < 4 || h < 4 || w * h > 1_200_000) return source

        val src = IntArray(w * h)
        val dst = IntArray(w * h)
        source.getPixels(src, 0, w, 0, 0, w, h)

        for (y in 1 until h - 1) {
            val row = y * w
            for (x in 1 until w - 1) {
                val c = Color.red(src[row + x]) * 5
                val n = Color.red(src[row - w + x])
                val s = Color.red(src[row + w + x])
                val l = Color.red(src[row + x - 1])
                val r = Color.red(src[row + x + 1])
                val v = (c - n - s - l - r).coerceIn(0, 255)
                dst[row + x] = Color.rgb(v, v, v)
            }
        }
        // Preserve border pixels
        for (x in 0 until w) {
            dst[x] = src[x]
            dst[(h - 1) * w + x] = src[(h - 1) * w + x]
        }
        for (y in 0 until h) {
            dst[y * w] = src[y * w]
            dst[y * w + (w - 1)] = src[y * w + (w - 1)]
        }

        return Bitmap.createBitmap(dst, w, h, Bitmap.Config.ARGB_8888)
    }
}

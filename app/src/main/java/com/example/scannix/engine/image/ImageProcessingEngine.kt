package com.example.scannix.engine.image

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.Matrix
import android.graphics.Paint
import android.net.Uri
import androidx.exifinterface.media.ExifInterface
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

enum class CropRatio(val label: String, val ratio: Float?) {
    ORIGINAL("Original", null),
    FREE("Free", null),
    A4("A4 (1:1.41)", 1f / 1.4142f),
    A4_LANDSCAPE("A4 Wide", 1.4142f),
    ID_CARD("ID (1.58:1)", 85.6f / 53.98f),
    SQUARE("1:1", 1f)
}

enum class EnhancementPreset(val label: String) {
    ORIGINAL("Original"),
    AUTO_ENHANCE("Auto Enhance"),
    COLOR_DOCUMENT("Color Doc"),
    SHADOW_CLEAN("Shadow Clean"),
    GRAYSCALE("Grayscale"),
    BLACK_AND_WHITE("Adaptive B&W"),
    HIGH_CONTRAST("High Contrast"),
    TEXT_CLARITY("Text Clarity"),
    PHOTO_ENHANCE("Photo Boost")
}

data class ImageEditState(
    val rotationDegrees: Int = 0,
    val flipHorizontal: Boolean = false,
    val flipVertical: Boolean = false,
    val brightness: Float = 0f,           // -100..100
    val contrast: Float = 1f,             // 0.5..2.0
    val saturation: Float = 1f,           // 0.0..2.0
    val sharpness: Float = 0f,            // 0.0..1.0
    val shadowReduction: Float = 0f,      // 0.0..1.0
    val backgroundWhiten: Float = 0f,     // 0.0..1.0
    val denoise: Float = 0f,              // 0.0..1.0
    val adaptiveBwSensitivity: Float = 0.14f, // 0.05..0.28
    val preservePhotoSafety: Boolean = false, // Prevents aggressive auto B&W on photos/ID cards
    val preset: EnhancementPreset = EnhancementPreset.ORIGINAL,
    val cropRatio: CropRatio = CropRatio.ORIGINAL,
    val customCropLeft: Float = 0f,
    val customCropTop: Float = 0f,
    val customCropRight: Float = 1f,
    val customCropBottom: Float = 1f
)

data class ImageDimensions(val width: Int, val height: Int)

object ImageProcessingEngine {

    fun readImageBounds(file: File): ImageDimensions {
        val opts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(file.absolutePath, opts)
        val tag = readExifOrientationTag(file)
        val swapsDimensions = tag == ExifInterface.ORIENTATION_ROTATE_90 ||
            tag == ExifInterface.ORIENTATION_ROTATE_270 ||
            tag == ExifInterface.ORIENTATION_TRANSPOSE ||
            tag == ExifInterface.ORIENTATION_TRANSVERSE
        return if (swapsDimensions) {
            ImageDimensions(opts.outHeight.coerceAtLeast(0), opts.outWidth.coerceAtLeast(0))
        } else {
            ImageDimensions(opts.outWidth.coerceAtLeast(0), opts.outHeight.coerceAtLeast(0))
        }
    }

    fun readExifOrientationTag(file: File): Int = runCatching {
        ExifInterface(file.absolutePath)
            .getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL)
    }.getOrDefault(ExifInterface.ORIENTATION_NORMAL)

    fun readExifRotation(file: File): Int = when (readExifOrientationTag(file)) {
        ExifInterface.ORIENTATION_ROTATE_90, ExifInterface.ORIENTATION_TRANSPOSE -> 90
        ExifInterface.ORIENTATION_ROTATE_180 -> 180
        ExifInterface.ORIENTATION_ROTATE_270, ExifInterface.ORIENTATION_TRANSVERSE -> 270
        else -> 0
    }

    internal fun buildExifMatrix(orientationTag: Int): Matrix? {
        val m = Matrix()
        when (orientationTag) {
            ExifInterface.ORIENTATION_ROTATE_90 -> m.postRotate(90f)
            ExifInterface.ORIENTATION_ROTATE_180 -> m.postRotate(180f)
            ExifInterface.ORIENTATION_ROTATE_270 -> m.postRotate(270f)
            ExifInterface.ORIENTATION_FLIP_HORIZONTAL -> m.postScale(-1f, 1f)
            ExifInterface.ORIENTATION_FLIP_VERTICAL -> m.postScale(1f, -1f)
            ExifInterface.ORIENTATION_TRANSPOSE -> {
                m.postRotate(90f)
                m.postScale(-1f, 1f)
            }
            ExifInterface.ORIENTATION_TRANSVERSE -> {
                m.postRotate(270f)
                m.postScale(-1f, 1f)
            }
            else -> return null
        }
        return m
    }

    fun calculateInSampleSize(rawWidth: Int, rawHeight: Int, reqMaxDimension: Int): Int {
        var inSampleSize = 1
        val maxRaw = max(rawWidth, rawHeight)
        if (maxRaw > reqMaxDimension && reqMaxDimension > 0) {
            val halfW = rawWidth / 2
            val halfH = rawHeight / 2
            while (max(halfW / inSampleSize, halfH / inSampleSize) >= reqMaxDimension) {
                inSampleSize *= 2
            }
        }
        return inSampleSize.coerceAtLeast(1)
    }

    suspend fun decodeSampledBitmap(file: File, maxDimension: Int = 2048): Bitmap? =
        withContext(Dispatchers.IO) {
            if (!file.exists()) return@withContext null
            val boundsOpts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(file.absolutePath, boundsOpts)
            if (boundsOpts.outWidth <= 0 || boundsOpts.outHeight <= 0) return@withContext null

            val sampleSize = calculateInSampleSize(boundsOpts.outWidth, boundsOpts.outHeight, maxDimension)
            val decodeOpts = BitmapFactory.Options().apply {
                inSampleSize = sampleSize
                inPreferredConfig = Bitmap.Config.ARGB_8888
            }
            val raw = BitmapFactory.decodeFile(file.absolutePath, decodeOpts) ?: return@withContext null
            val exifMatrix = buildExifMatrix(readExifOrientationTag(file))
            if (exifMatrix != null) {
                val oriented = Bitmap.createBitmap(raw, 0, 0, raw.width, raw.height, exifMatrix, true)
                if (oriented !== raw) raw.recycle()
                oriented
            } else {
                raw
            }
        }

    suspend fun decodeSampledFromUri(context: Context, uri: Uri, maxDimension: Int = 2048): Bitmap? =
        withContext(Dispatchers.IO) {
            val boundsOpts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            context.contentResolver.openInputStream(uri)?.use { stream ->
                BitmapFactory.decodeStream(stream, null, boundsOpts)
            } ?: return@withContext null
            if (boundsOpts.outWidth <= 0 || boundsOpts.outHeight <= 0) return@withContext null

            val sampleSize = calculateInSampleSize(boundsOpts.outWidth, boundsOpts.outHeight, maxDimension)
            val decodeOpts = BitmapFactory.Options().apply {
                inSampleSize = sampleSize
                inPreferredConfig = Bitmap.Config.ARGB_8888
            }
            context.contentResolver.openInputStream(uri)?.use { stream ->
                BitmapFactory.decodeStream(stream, null, decodeOpts)
            }
        }

    fun computeAspectPreservedSize(
        origWidth: Int,
        origHeight: Int,
        scaleFactor: Float,
        minSide: Int = 160
    ): Pair<Int, Int> {
        val safeW = origWidth.coerceAtLeast(1)
        val safeH = origHeight.coerceAtLeast(1)
        val clampedScale = scaleFactor.coerceIn(0.05f, 1.0f)
        var newW = (safeW * clampedScale).roundToInt().coerceAtLeast(1)
        var newH = (safeH * clampedScale).roundToInt().coerceAtLeast(1)
        if (max(safeW, safeH) >= minSide && max(newW, newH) < minSide) {
            val ratio = minSide.toFloat() / max(safeW, safeH).toFloat()
            newW = (safeW * ratio).roundToInt().coerceAtLeast(1)
            newH = (safeH * ratio).roundToInt().coerceAtLeast(1)
        }
        return newW to newH
    }

    fun applyPresetDefaults(current: ImageEditState, preset: EnhancementPreset): ImageEditState {
        return when (preset) {
            EnhancementPreset.ORIGINAL -> current.copy(
                preset = preset, brightness = 0f, contrast = 1f, saturation = 1f, sharpness = 0f,
                shadowReduction = 0f, backgroundWhiten = 0f, denoise = 0f
            )
            EnhancementPreset.AUTO_ENHANCE -> if (current.preservePhotoSafety) {
                // Keep natural colors & avoid harsh whitening on photos / ID cards
                current.copy(
                    preset = preset, brightness = 6f, contrast = 1.12f, saturation = 1.06f, sharpness = 0.2f,
                    shadowReduction = 0.18f, backgroundWhiten = 0f, denoise = 0.15f
                )
            } else {
                current.copy(
                    preset = preset, brightness = 8f, contrast = 1.22f, saturation = 1.06f, sharpness = 0.25f,
                    shadowReduction = 0.45f, backgroundWhiten = 0.35f, denoise = 0.2f
                )
            }
            EnhancementPreset.COLOR_DOCUMENT -> current.copy(
                preset = preset, brightness = 10f, contrast = 1.28f, saturation = 1.16f, sharpness = 0.32f,
                shadowReduction = 0.50f, backgroundWhiten = 0.45f, denoise = 0.2f
            )
            EnhancementPreset.SHADOW_CLEAN -> current.copy(
                preset = preset, brightness = 6f, contrast = 1.18f, saturation = 0.92f, sharpness = 0.25f,
                shadowReduction = 0.85f, backgroundWhiten = 0.55f, denoise = 0.25f
            )
            EnhancementPreset.GRAYSCALE -> current.copy(
                preset = preset, brightness = 6f, contrast = 1.15f, saturation = 0f, sharpness = 0.15f,
                shadowReduction = 0.30f, backgroundWhiten = 0.15f, denoise = 0.15f
            )
            EnhancementPreset.BLACK_AND_WHITE -> current.copy(
                preset = preset, brightness = 0f, contrast = 1.35f, saturation = 0f, sharpness = 0.3f,
                shadowReduction = 0.55f, backgroundWhiten = 0.2f, denoise = 0.25f,
                adaptiveBwSensitivity = 0.14f
            )
            EnhancementPreset.HIGH_CONTRAST -> current.copy(
                preset = preset, brightness = 8f, contrast = 1.52f, saturation = 0.9f, sharpness = 0.35f,
                shadowReduction = 0.35f, backgroundWhiten = 0.40f, denoise = 0.2f
            )
            EnhancementPreset.TEXT_CLARITY -> current.copy(
                preset = preset, brightness = 12f, contrast = 1.44f, saturation = 0.15f, sharpness = 0.5f,
                shadowReduction = 0.65f, backgroundWhiten = 0.65f, denoise = 0.3f
            )
            EnhancementPreset.PHOTO_ENHANCE -> current.copy(
                preset = preset, brightness = 5f, contrast = 1.10f, saturation = 1.24f, sharpness = 0.18f,
                shadowReduction = 0f, backgroundWhiten = 0f, denoise = 0.15f
            )
        }
    }

    fun applyEdits(source: Bitmap, state: ImageEditState): Bitmap {
        // 1. Rotate & Flip (skip full-bitmap copy when transform is identity)
        val normRot = ((state.rotationDegrees % 360) + 360) % 360
        val transformed = if (normRot == 0 && !state.flipHorizontal && !state.flipVertical) {
            source
        } else {
            val transformMatrix = Matrix().apply {
                if (normRot != 0) postRotate(normRot.toFloat())
                val sx = if (state.flipHorizontal) -1f else 1f
                val sy = if (state.flipVertical) -1f else 1f
                if (sx != 1f || sy != 1f) postScale(sx, sy)
            }
            Bitmap.createBitmap(source, 0, 0, source.width, source.height, transformMatrix, true)
        }

        // 2. Crop
        val cropped = applyCrop(transformed, state)
        if (cropped !== transformed && transformed !== source) transformed.recycle()

        // 3. Optional edge-preserving denoise before contrast/sharpening
        val allowHeavyDocFilters = !state.preservePhotoSafety && state.preset != EnhancementPreset.PHOTO_ENHANCE
        val denoised = if (state.denoise > 0.04f && cropped.width * cropped.height <= 3_500_000) {
            DocumentEnhancementFilters.applyEdgePreservingDenoise(cropped, state.denoise).also {
                if (it !== cropped && cropped !== source) cropped.recycle()
            }
        } else {
            cropped
        }

        // 4. Optional shadow reduction (illumination normalization)
        val shadowCleaned = if (state.shadowReduction > 0.04f && denoised.width * denoised.height <= 4_500_000) {
            val effective = if (allowHeavyDocFilters) state.shadowReduction else state.shadowReduction * 0.45f
            DocumentEnhancementFilters.applyShadowReduction(denoised, effective).also {
                if (it !== denoised && denoised !== source) denoised.recycle()
            }
        } else {
            denoised
        }

        // 5. Color adjustments (brightness, contrast, saturation) — skip ColorMatrixColorFilter when identity
        val isIdentityColor = kotlin.math.abs(state.saturation - 1f) < 0.001f &&
            kotlin.math.abs(state.contrast - 1f) < 0.001f &&
            kotlin.math.abs(state.brightness) < 0.1f
        val result = if (isIdentityColor) {
            if (shadowCleaned === source) shadowCleaned.copy(Bitmap.Config.ARGB_8888, true) else shadowCleaned
        } else {
            Bitmap.createBitmap(shadowCleaned.width, shadowCleaned.height, Bitmap.Config.ARGB_8888).also { dst ->
                val canvas = Canvas(dst)
                val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
                val cm = ColorMatrix()
                val satMatrix = ColorMatrix().apply { setSaturation(state.saturation.coerceIn(0f, 2f)) }
                cm.postConcat(satMatrix)

                val c = state.contrast.coerceIn(0.4f, 2.2f)
                val t = (-0.5f * c + 0.5f) * 255f + state.brightness.coerceIn(-120f, 120f)
                val bcMatrix = ColorMatrix(
                    floatArrayOf(
                        c, 0f, 0f, 0f, t,
                        0f, c, 0f, 0f, t,
                        0f, 0f, c, 0f, t,
                        0f, 0f, 0f, 1f, 0f
                    )
                )
                cm.postConcat(bcMatrix)
                paint.colorFilter = ColorMatrixColorFilter(cm)
                canvas.drawBitmap(shadowCleaned, 0f, 0f, paint)
                if (shadowCleaned !== source) shadowCleaned.recycle()
            }
        }

        // 6. Optional paper background whitening (skipped on photo-safe / Photo Boost mode)
        val whitened = if (allowHeavyDocFilters && state.backgroundWhiten > 0.04f && state.preset != EnhancementPreset.BLACK_AND_WHITE) {
            DocumentEnhancementFilters.applyBackgroundWhitening(result, state.backgroundWhiten).also {
                if (it !== result) result.recycle()
            }
        } else {
            result
        }

        // 7. True local adaptive Black & White thresholding (Bradley-Roth integral image)
        val postBw = if (state.preset == EnhancementPreset.BLACK_AND_WHITE && !state.preservePhotoSafety) {
            DocumentEnhancementFilters.applyAdaptiveBlackAndWhiteThreshold(whitened, state.adaptiveBwSensitivity)
                .also { if (it !== whitened) whitened.recycle() }
        } else {
            whitened
        }

        // 8. Optional lightweight sharpness pass
        return if (state.sharpness > 0.05f && postBw.width * postBw.height <= 3_500_000) {
            applySharpen(postBw, state.sharpness).also { if (it !== postBw) postBw.recycle() }
        } else {
            postBw
        }
    }

    private fun applyCrop(bitmap: Bitmap, state: ImageEditState): Bitmap {
        val w = bitmap.width
        val h = bitmap.height
        val targetRatio = state.cropRatio.ratio
        return if (state.cropRatio == CropRatio.FREE) {
            val l = (state.customCropLeft.coerceIn(0f, 0.9f) * w).roundToInt()
            val t = (state.customCropTop.coerceIn(0f, 0.9f) * h).roundToInt()
            val r = (state.customCropRight.coerceIn(0.1f, 1f) * w).roundToInt().coerceAtLeast(l + 20)
            val b = (state.customCropBottom.coerceIn(0.1f, 1f) * h).roundToInt().coerceAtLeast(t + 20)
            Bitmap.createBitmap(bitmap, l, t, min(r, w) - l, min(b, h) - t)
        } else if (targetRatio != null && targetRatio > 0f) {
            val currentRatio = w.toFloat() / h.toFloat()
            if (kotlin.math.abs(currentRatio - targetRatio) < 0.02f) {
                bitmap
            } else if (currentRatio > targetRatio) {
                val cropW = (h * targetRatio).roundToInt().coerceIn(1, w)
                val x = (w - cropW) / 2
                Bitmap.createBitmap(bitmap, x, 0, cropW, h)
            } else {
                val cropH = (w / targetRatio).roundToInt().coerceIn(1, h)
                val y = (h - cropH) / 2
                Bitmap.createBitmap(bitmap, 0, y, w, cropH)
            }
        } else {
            bitmap
        }
    }

    // Global threshold removed in favor of DocumentEnhancementFilters.applyAdaptiveBlackAndWhiteThreshold

    private fun applySharpen(source: Bitmap, amount: Float): Bitmap {
        val w = source.width
        val h = source.height
        if (w < 3 || h < 3) return source
        val src = IntArray(w * h)
        val dst = IntArray(w * h)
        source.getPixels(src, 0, w, 0, 0, w, h)
        System.arraycopy(src, 0, dst, 0, src.size)
        val k = amount.coerceIn(0f, 1f) * 0.75f
        val center = 1f + 4f * k

        for (y in 1 until h - 1) {
            val rowOffset = y * w
            for (x in 1 until w - 1) {
                val idx = rowOffset + x
                val c = src[idx]
                val u = src[idx - w]
                val d = src[idx + w]
                val l = src[idx - 1]
                val r = src[idx + 1]

                val red = (Color.red(c) * center - (Color.red(u) + Color.red(d) + Color.red(l) + Color.red(r)) * k).toInt().coerceIn(0, 255)
                val grn = (Color.green(c) * center - (Color.green(u) + Color.green(d) + Color.green(l) + Color.green(r)) * k).toInt().coerceIn(0, 255)
                val blu = (Color.blue(c) * center - (Color.blue(u) + Color.blue(d) + Color.blue(l) + Color.blue(r)) * k).toInt().coerceIn(0, 255)
                dst[idx] = Color.argb(255, red, grn, blu)
            }
        }
        return Bitmap.createBitmap(dst, w, h, Bitmap.Config.ARGB_8888)
    }

    /**
     * Composes front and back ID card bitmaps neatly onto a single printable white A4 sheet
     * (with proper proportions and subtle dashed cutting borders).
     */
    fun composeIdCardSheet(
        front: Bitmap?,
        back: Bitmap?,
        pageWidth: Int = 1654,
        pageHeight: Int = 2339
    ): Bitmap {
        val sheet = Bitmap.createBitmap(pageWidth, pageHeight, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(sheet)
        canvas.drawColor(Color.WHITE)

        val marginX = (pageWidth * 0.14f).roundToInt()
        val cardMaxW = pageWidth - marginX * 2
        val cardMaxH = (cardMaxW / (85.6f / 53.98f)).roundToInt()
        val gap = (pageHeight * 0.08f).roundToInt()

        val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.rgb(180, 198, 190)
            style = Paint.Style.STROKE
            strokeWidth = 3f
        }
        val labelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.rgb(67, 89, 80)
            textSize = 30f
            textAlign = Paint.Align.CENTER
        }

        val topY = (pageHeight - (cardMaxH * 2 + gap)) / 2
        val bitmapPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)

        fun drawCard(bmp: Bitmap?, yStart: Int, label: String) {
            val rectLeft = marginX.toFloat()
            val rectTop = yStart.toFloat()
            val rectRight = (marginX + cardMaxW).toFloat()
            val rectBottom = (yStart + cardMaxH).toFloat()
            canvas.drawRoundRect(rectLeft, rectTop, rectRight, rectBottom, 24f, 24f, borderPaint)
            if (bmp != null) {
                val scale = min(cardMaxW.toFloat() / bmp.width, cardMaxH.toFloat() / bmp.height)
                val dw = (bmp.width * scale).roundToInt()
                val dh = (bmp.height * scale).roundToInt()
                val dx = marginX + (cardMaxW - dw) / 2
                val dy = yStart + (cardMaxH - dh) / 2
                val dest = android.graphics.Rect(dx, dy, dx + dw, dy + dh)
                canvas.drawBitmap(bmp, null, dest, bitmapPaint)
            }
            canvas.drawText(label, pageWidth / 2f, rectBottom + 44f, labelPaint)
        }

        drawCard(front, topY, "FRONT SIDE")
        drawCard(back, topY + cardMaxH + gap, "BACK SIDE")
        return sheet
    }

    suspend fun saveBitmap(
        bitmap: Bitmap,
        outputFile: File,
        isPng: Boolean = false,
        jpegQuality: Int = 92
    ): Long = withContext(Dispatchers.IO) {
        outputFile.parentFile?.mkdirs()
        FileOutputStream(outputFile).use { out ->
            val fmt = if (isPng) Bitmap.CompressFormat.PNG else Bitmap.CompressFormat.JPEG
            val q = if (isPng) 100 else jpegQuality.coerceIn(10, 100)
            if (!bitmap.compress(fmt, q, out)) {
                throw IllegalStateException("Failed to encode image.")
            }
            out.flush()
        }
        outputFile.length()
    }
}

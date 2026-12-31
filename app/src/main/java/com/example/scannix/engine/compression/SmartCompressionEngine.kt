package com.example.scannix.engine.compression

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import com.example.scannix.core.common.ByteFormatter
import com.example.scannix.engine.image.ImageProcessingEngine
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import kotlin.coroutines.coroutineContext

enum class CompressionPreset(val targetKb: Int, val label: String) {
    KB_50(50, "50 KB"),
    KB_100(100, "100 KB"),
    KB_150(150, "150 KB"),
    KB_200(200, "200 KB"),
    KB_300(300, "300 KB"),
    KB_500(500, "500 KB"),
    MB_1(1024, "1 MB");

    val maxBytes: Long get() = ByteFormatter.kbToMaxBytes(targetKb)
}

data class CompressionConfig(
    val targetKb: Int = 200,
    val minJpegQuality: Int = 18,
    val maxJpegQuality: Int = 95,
    val minDimensionPx: Int = 240,
    val downscaleStepFactor: Float = 0.85f,
    val maxInitialDecodeDim: Int = 2560
) {
    val maxBytes: Long get() = ByteFormatter.kbToMaxBytes(targetKb)
}

sealed interface CompressionResult {
    data class Success(
        val outputFile: File,
        val originalBytes: Long,
        val actualOutputBytes: Long,
        val targetMaxBytes: Long,
        val originalWidth: Int,
        val originalHeight: Int,
        val finalWidth: Int,
        val finalHeight: Int,
        val usedQuality: Int,
        val readabilityWarning: Boolean,
        val pngTransparencyNote: Boolean
    ) : CompressionResult {
        val reductionPercent: Int get() = ByteFormatter.reductionPercent(originalBytes, actualOutputBytes)
        val strictlyWithinTarget: Boolean get() = actualOutputBytes <= targetMaxBytes
    }

    data class Failure(
        val message: String,
        val targetMaxBytes: Long
    ) : CompressionResult
}

/**
 * Scannix Smart Compression Engine.
 * Enforces strict verified byte limits (e.g., 200 KB == max 204,800 bytes) using:
 * 1. EXIF-safe decoding with bounded memory footprint
 * 2. Binary search over JPEG quality settings
 * 3. Progressive aspect-ratio-preserving resolution downscaling
 * 4. Disk temp-file write and strict byte-count verification
 */
object SmartCompressionEngine {

    suspend fun compressToTarget(
        sourceFile: File,
        outputTempFile: File,
        config: CompressionConfig = CompressionConfig()
    ): CompressionResult = withContext(Dispatchers.IO) {
        if (!sourceFile.exists() || sourceFile.length() <= 0L) {
            return@withContext CompressionResult.Failure(
                message = "Source image file is missing or empty.",
                targetMaxBytes = config.maxBytes
            )
        }
        val targetBytes = config.maxBytes
        if (targetBytes <= 0L) {
            return@withContext CompressionResult.Failure(
                message = "Target file size must be greater than 0 KB.",
                targetMaxBytes = targetBytes
            )
        }

        val originalBytes = sourceFile.length()
        val isPngSource = sourceFile.extension.equals("png", ignoreCase = true)
        val bounds = ImageProcessingEngine.readImageBounds(sourceFile)
        if (bounds.width <= 0 || bounds.height <= 0) {
            return@withContext CompressionResult.Failure(
                message = "Unsupported or corrupted image file.",
                targetMaxBytes = targetBytes
            )
        }

        var workingBitmap: Bitmap? = null
        var scaledBitmap: Bitmap? = null
        try {
            workingBitmap = ImageProcessingEngine.decodeSampledBitmap(
                file = sourceFile,
                maxDimension = config.maxInitialDecodeDim
            ) ?: return@withContext CompressionResult.Failure(
                message = "Unable to decode image safely.",
                targetMaxBytes = targetBytes
            )

            // Flatten alpha onto crisp white background for JPEG export
            val baseBitmap = if (workingBitmap.hasAlpha()) {
                val flat = Bitmap.createBitmap(workingBitmap.width, workingBitmap.height, Bitmap.Config.ARGB_8888)
                Canvas(flat).apply {
                    drawColor(Color.WHITE)
                    drawBitmap(workingBitmap, 0f, 0f, null)
                }
                workingBitmap.recycle()
                workingBitmap = flat
                flat
            } else {
                workingBitmap
            }

            var scale = 1.0f
            var attempt = 0
            val maxAttempts = 18

            while (attempt < maxAttempts) {
                coroutineContext.ensureActive()
                attempt++

                val (targetW, targetH) = ImageProcessingEngine.computeAspectPreservedSize(
                    origWidth = baseBitmap.width,
                    origHeight = baseBitmap.height,
                    scaleFactor = scale,
                    minSide = config.minDimensionPx
                )

                val candidate = if (targetW == baseBitmap.width && targetH == baseBitmap.height) {
                    baseBitmap
                } else {
                    if (scaledBitmap != null && scaledBitmap !== baseBitmap) scaledBitmap.recycle()
                    Bitmap.createScaledBitmap(baseBitmap, targetW, targetH, true).also { scaledBitmap = it }
                }

                // Binary search highest JPEG quality that fits strictly within targetBytes
                val best = binarySearchBestJpegQuality(
                    bitmap = candidate,
                    maxBytes = targetBytes,
                    minQuality = config.minJpegQuality,
                    maxQuality = config.maxJpegQuality
                )

                if (best != null) {
                    val (quality, encodedBytes) = best
                    // Write to temp file and verify ACTUAL bytes on disk
                    outputTempFile.parentFile?.mkdirs()
                    FileOutputStream(outputTempFile).use { fos ->
                        fos.write(encodedBytes)
                        fos.flush()
                    }
                    val verifiedDiskBytes = outputTempFile.length()
                    if (verifiedDiskBytes in 1..targetBytes) {
                        val areaRatio = (targetW.toFloat() * targetH.toFloat()) /
                            (bounds.width.toFloat() * bounds.height.toFloat()).coerceAtLeast(1f)
                        val readabilityWarning = quality < 48 || areaRatio < 0.25f || maxOf(targetW, targetH) < 720
                        return@withContext CompressionResult.Success(
                            outputFile = outputTempFile,
                            originalBytes = originalBytes,
                            actualOutputBytes = verifiedDiskBytes,
                            targetMaxBytes = targetBytes,
                            originalWidth = bounds.width,
                            originalHeight = bounds.height,
                            finalWidth = targetW,
                            finalHeight = targetH,
                            usedQuality = quality,
                            readabilityWarning = readabilityWarning,
                            pngTransparencyNote = isPngSource
                        )
                    }
                }

                // Cannot fit at current dimensions — downscale further unless already at minimum
                if (maxOf(targetW, targetH) <= config.minDimensionPx) {
                    break
                }
                scale *= config.downscaleStepFactor
            }

            // Final absolute fallback check at minimum resolution & very low quality?
            // No: per strict spec, report failure instead of producing an unacceptable image.
            if (outputTempFile.exists()) outputTempFile.delete()
            CompressionResult.Failure(
                message = "Target ${ByteFormatter.formatBytes(targetBytes)} cannot be achieved cleanly without degrading readability below minimum resolution.",
                targetMaxBytes = targetBytes
            )
        } catch (cancel: kotlinx.coroutines.CancellationException) {
            if (outputTempFile.exists()) outputTempFile.delete()
            throw cancel
        } catch (oom: OutOfMemoryError) {
            if (outputTempFile.exists()) outputTempFile.delete()
            CompressionResult.Failure(
                message = "Not enough memory to compress this image. Try closing other apps or reducing image size.",
                targetMaxBytes = targetBytes
            )
        } catch (e: Exception) {
            if (outputTempFile.exists()) outputTempFile.delete()
            CompressionResult.Failure(
                message = e.message ?: "Compression failed unexpectedly.",
                targetMaxBytes = targetBytes
            )
        } finally {
            val sb = scaledBitmap
            val wb = workingBitmap
            if (sb != null && sb !== wb && !sb.isRecycled) {
                sb.recycle()
            }
            if (wb != null && !wb.isRecycled) {
                wb.recycle()
            }
        }
    }

    /**
     * Pure binary search helper finding the highest JPEG quality in [minQuality..maxQuality]
     * whose encoded size is strictly <= maxBytes.
     */
    internal fun binarySearchBestJpegQuality(
        bitmap: Bitmap,
        maxBytes: Long,
        minQuality: Int,
        maxQuality: Int
    ): Pair<Int, ByteArray>? {
        val baos = ByteArrayOutputStream(64 * 1024)

        // Quick check at max quality first
        baos.reset()
        bitmap.compress(Bitmap.CompressFormat.JPEG, maxQuality, baos)
        if (baos.size().toLong() <= maxBytes) {
            return maxQuality to baos.toByteArray()
        }

        // Quick check at min quality — if still too big, no quality at this resolution fits
        baos.reset()
        bitmap.compress(Bitmap.CompressFormat.JPEG, minQuality, baos)
        if (baos.size().toLong() > maxBytes) {
            return null
        }

        var low = minQuality
        var high = maxQuality - 1
        var bestQuality = minQuality
        var bestBytes = baos.toByteArray()

        while (low <= high) {
            val mid = (low + high) / 2
            baos.reset()
            bitmap.compress(Bitmap.CompressFormat.JPEG, mid, baos)
            val size = baos.size().toLong()
            if (size <= maxBytes) {
                bestQuality = mid
                bestBytes = baos.toByteArray()
                low = mid + 1
            } else {
                high = mid - 1
            }
        }
        return if (bestBytes.size.toLong() <= maxBytes) bestQuality to bestBytes else null
    }

    /**
     * Validates a target KB string typed by the user.
     */
    fun validateCustomTargetKb(raw: String): Int? {
        val parsed = raw.trim().toIntOrNull() ?: return null
        return if (parsed in 10..10240) parsed else null
    }
}

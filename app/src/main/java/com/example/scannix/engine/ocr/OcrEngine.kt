package com.example.scannix.engine.ocr

import android.graphics.Bitmap
import com.example.scannix.core.common.AppResult
import com.example.scannix.engine.image.ImageProcessingEngine
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext
import java.io.File

data class OcrExtractionResult(
    val fullText: String,
    val blockCount: Int,
    val lineCount: Int,
    val wordCount: Int
)

/**
 * Local, offline-first OCR powered by Google ML Kit Text Recognition (Latin / English script).
 *
 * Transparency note on Bengali:
 * Google ML Kit's on-device Text Recognition v2 packages officially support Latin, Chinese,
 * Devanagari, Japanese, and Korean scripts only — Bengali script (`bn`) is NOT included in
 * ML Kit's offline models. Scannix never pretends to support Bengali OCR when no offline
 * model is installed.
 */
object OcrEngine {

    const val BENGALI_SUPPORT_NOTE =
        "On-device Bengali script OCR is not included in Google ML Kit's offline text-recognition models " +
            "(which support Latin/English, Devanagari, Chinese, Japanese, and Korean). " +
            "English & Latin-script recognition runs 100% offline with zero uploads."

    suspend fun extractTextFromFile(imageFile: File): AppResult<OcrExtractionResult> =
        withContext(Dispatchers.IO) {
            if (!imageFile.exists()) return@withContext AppResult.Error("Image file not found.")
            val bitmap = ImageProcessingEngine.decodeSampledBitmap(imageFile, maxDimension = 2048)
                ?: return@withContext AppResult.Error("Unable to decode image for OCR.")
            try {
                extractTextFromBitmap(bitmap)
            } finally {
                bitmap.recycle()
            }
        }

    suspend fun extractTextFromBitmap(bitmap: Bitmap): AppResult<OcrExtractionResult> =
        withContext(Dispatchers.IO) {
            val recognizer = TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)
            try {
                val inputImage = InputImage.fromBitmap(bitmap, 0)
                val visionText = recognizer.process(inputImage).await()

                val paragraphs = visionText.textBlocks.map { block ->
                    block.lines.joinToString("\n") { it.text }
                }.filter { it.isNotBlank() }

                val fullText = paragraphs.joinToString("\n\n").ifBlank { visionText.text }
                val lines = visionText.textBlocks.sumOf { it.lines.size }
                val words = fullText.split(Regex("\\s+")).count { it.isNotBlank() }

                AppResult.Success(
                    OcrExtractionResult(
                        fullText = fullText,
                        blockCount = visionText.textBlocks.size,
                        lineCount = lines,
                        wordCount = words
                    )
                )
            } catch (cancel: kotlinx.coroutines.CancellationException) {
                throw cancel
            } catch (e: Exception) {
                AppResult.Error(e.message ?: "Local OCR failed to process image.", e)
            } finally {
                recognizer.close()
            }
        }
}

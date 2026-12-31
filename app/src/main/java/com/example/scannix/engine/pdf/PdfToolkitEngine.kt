package com.example.scannix.engine.pdf

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Rect
import android.graphics.pdf.PdfDocument
import android.graphics.pdf.PdfRenderer
import android.os.ParcelFileDescriptor
import com.example.scannix.core.common.AppResult
import com.example.scannix.engine.image.ImageProcessingEngine
import com.tom_roush.pdfbox.android.PDFBoxResourceLoader
import com.tom_roush.pdfbox.io.MemoryUsageSetting
import com.tom_roush.pdfbox.multipdf.PDFMergerUtility
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.encryption.InvalidPasswordException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import kotlin.coroutines.coroutineContext
import kotlin.math.min
import kotlin.math.roundToInt

enum class PdfPageSize(val label: String, val widthPt: Int, val heightPt: Int) {
    A4("A4", 595, 842),
    LETTER("Letter", 612, 792),
    ORIGINAL("Original", 0, 0)
}

enum class PdfOrientation(val label: String) {
    PORTRAIT("Portrait"),
    LANDSCAPE("Landscape")
}

enum class PdfImageQuality(val label: String, val maxDim: Int, val jpegQuality: Int) {
    FULL("Full Resolution", 2400, 94),
    OPTIMIZED("Optimized", 1500, 78),
    COMPACT("Compact", 1100, 62)
}

data class PdfCreatePage(
    val file: File,
    val rotationDegrees: Int = 0
)

data class PdfCreateConfig(
    val pageSize: PdfPageSize = PdfPageSize.A4,
    val orientation: PdfOrientation = PdfOrientation.PORTRAIT,
    val marginPt: Int = 20,
    val quality: PdfImageQuality = PdfImageQuality.OPTIMIZED
)

data class PdfInfoData(
    val fileName: String,
    val fileSizeBytes: Long,
    val pageCount: Int,
    val firstPageWidthPt: Int,
    val firstPageHeightPt: Int,
    val isEncrypted: Boolean,
    val createdDateMillis: Long
)

data class PdfOptimizeResult(
    val outputFile: File,
    val originalBytes: Long,
    val finalBytes: Long,
    val actuallyReduced: Boolean,
    val pageCount: Int
)

class PdfToolkitEngine(private val context: Context) {

    @Volatile
    private var pdfBoxInitialized = false

    private fun ensurePdfBox() {
        if (!pdfBoxInitialized) {
            runCatching {
                PDFBoxResourceLoader.init(context.applicationContext)
                pdfBoxInitialized = true
            }
        }
    }

    /**
     * Generates a real multi-page PDF using Android PdfDocument while preserving aspect ratios.
     */
    suspend fun createPdfFromImages(
        pages: List<PdfCreatePage>,
        outputFile: File,
        config: PdfCreateConfig = PdfCreateConfig(),
        onProgress: ((Float) -> Unit)? = null
    ): AppResult<File> = withContext(Dispatchers.IO) {
        if (pages.isEmpty()) {
            return@withContext AppResult.Error("Add at least one image page to create a PDF.")
        }
        val document = PdfDocument()
        try {
            pages.forEachIndexed { index, page ->
                coroutineContext.ensureActive()
                val raw = ImageProcessingEngine.decodeSampledBitmap(page.file, config.quality.maxDim)
                    ?: throw IllegalStateException("Could not decode page ${index + 1}: ${page.file.name}")

                val bitmap = if (page.rotationDegrees % 360 != 0) {
                    val m = Matrix().apply { postRotate(page.rotationDegrees.toFloat()) }
                    Bitmap.createBitmap(raw, 0, 0, raw.width, raw.height, m, true).also {
                        if (it !== raw) raw.recycle()
                    }
                } else {
                    raw
                }

                // Optionally re-encode for optimized PDF size without bloating memory
                val pageBitmap = if (config.quality != PdfImageQuality.FULL && bitmap.hasAlpha()) {
                    Bitmap.createBitmap(bitmap.width, bitmap.height, Bitmap.Config.RGB_565).also {
                        Canvas(it).apply {
                            drawColor(Color.WHITE)
                            drawBitmap(bitmap, 0f, 0f, null)
                        }
                        bitmap.recycle()
                    }
                } else bitmap

                val (pw, ph) = when (config.pageSize) {
                    PdfPageSize.ORIGINAL -> pageBitmap.width.coerceAtLeast(100) to pageBitmap.height.coerceAtLeast(100)
                    else -> {
                        val baseW = config.pageSize.widthPt
                        val baseH = config.pageSize.heightPt
                        if (config.orientation == PdfOrientation.PORTRAIT) baseW to baseH else baseH to baseW
                    }
                }

                val margin = if (config.pageSize == PdfPageSize.ORIGINAL) 0 else config.marginPt.coerceIn(0, 120)
                val info = PdfDocument.PageInfo.Builder(pw, ph, index + 1).create()
                val pdfPage = document.startPage(info)
                val canvas = pdfPage.canvas
                canvas.drawColor(Color.WHITE)

                val availW = (pw - margin * 2).coerceAtLeast(10)
                val availH = (ph - margin * 2).coerceAtLeast(10)
                val scale = min(availW.toFloat() / pageBitmap.width, availH.toFloat() / pageBitmap.height)
                val drawW = (pageBitmap.width * scale).roundToInt().coerceAtLeast(1)
                val drawH = (pageBitmap.height * scale).roundToInt().coerceAtLeast(1)
                val left = margin + (availW - drawW) / 2
                val top = margin + (availH - drawH) / 2

                val paint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG or android.graphics.Paint.FILTER_BITMAP_FLAG)
                canvas.drawBitmap(pageBitmap, null, Rect(left, top, left + drawW, top + drawH), paint)
                document.finishPage(pdfPage)
                pageBitmap.recycle()
                onProgress?.invoke((index + 1).toFloat() / pages.size)
            }

            outputFile.parentFile?.mkdirs()
            FileOutputStream(outputFile).use { out ->
                document.writeTo(out)
                out.flush()
            }
            AppResult.Success(outputFile)
        } catch (cancel: kotlinx.coroutines.CancellationException) {
            outputFile.delete()
            throw cancel
        } catch (e: OutOfMemoryError) {
            outputFile.delete()
            AppResult.Error("Insufficient memory while generating PDF. Try Optimized or Compact quality.", e)
        } catch (e: Exception) {
            outputFile.delete()
            AppResult.Error(e.message ?: "Failed to create PDF.", e)
        } finally {
            document.close()
        }
    }

    /**
     * Reads true PDF metadata using PDFBox, safely handling corrupted or password-protected files.
     */
    suspend fun readPdfInfo(file: File): AppResult<PdfInfoData> = withContext(Dispatchers.IO) {
        if (!file.exists()) return@withContext AppResult.Error("PDF file not found.")
        ensurePdfBox()
        try {
            PDDocument.load(file).use { doc ->
                val count = doc.numberOfPages
                val box = if (count > 0) doc.getPage(0).mediaBox else null
                val created = doc.documentInformation?.creationDate?.timeInMillis ?: file.lastModified()
                AppResult.Success(
                    PdfInfoData(
                        fileName = file.name,
                        fileSizeBytes = file.length(),
                        pageCount = count,
                        firstPageWidthPt = box?.width?.roundToInt() ?: 0,
                        firstPageHeightPt = box?.height?.roundToInt() ?: 0,
                        isEncrypted = doc.isEncrypted,
                        createdDateMillis = created
                    )
                )
            }
        } catch (e: InvalidPasswordException) {
            AppResult.Error("This PDF is password-protected and cannot be opened without unlocking.", e)
        } catch (e: Exception) {
            AppResult.Error("Corrupted or unsupported PDF file: ${e.message ?: "unknown error"}", e)
        }
    }

    /**
     * Renders a single page from a PDF into a Bitmap using Android PdfRenderer.
     */
    suspend fun renderPage(
        file: File,
        pageIndex: Int,
        maxWidthPx: Int = 1080
    ): AppResult<Bitmap> = withContext(Dispatchers.IO) {
        if (!file.exists()) return@withContext AppResult.Error("PDF file not found.")
        var pfd: ParcelFileDescriptor? = null
        var renderer: PdfRenderer? = null
        try {
            pfd = ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY)
            renderer = PdfRenderer(pfd)
            if (pageIndex !in 0 until renderer.pageCount) {
                return@withContext AppResult.Error("Page index out of range.")
            }
            renderer.openPage(pageIndex).use { page ->
                val scale = (maxWidthPx.toFloat() / page.width.coerceAtLeast(1)).coerceIn(0.4f, 4.0f)
                val w = (page.width * scale).roundToInt().coerceAtLeast(1)
                val h = (page.height * scale).roundToInt().coerceAtLeast(1)
                val bitmap = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
                Canvas(bitmap).drawColor(Color.WHITE)
                page.render(bitmap, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                AppResult.Success(bitmap)
            }
        } catch (e: SecurityException) {
            AppResult.Error("This PDF is password-protected.", e)
        } catch (e: Exception) {
            AppResult.Error("Could not render PDF page: ${e.message ?: "unsupported file"}", e)
        } finally {
            runCatching { renderer?.close() }
            runCatching { pfd?.close() }
        }
    }

    /**
     * Vector-preserving merge of multiple PDFs in order using PDFBox.
     */
    suspend fun mergePdfs(
        sources: List<File>,
        outputFile: File
    ): AppResult<File> = withContext(Dispatchers.IO) {
        if (sources.size < 2) return@withContext AppResult.Error("Select at least 2 PDF files to merge.")
        ensurePdfBox()
        try {
            val merger = PDFMergerUtility()
            outputFile.parentFile?.mkdirs()
            merger.destinationFileName = outputFile.absolutePath
            sources.forEach { file ->
                if (!file.exists()) throw IllegalArgumentException("Missing file: ${file.name}")
                merger.addSource(file)
            }
            merger.mergeDocuments(MemoryUsageSetting.setupTempFileOnly())
            AppResult.Success(outputFile)
        } catch (e: InvalidPasswordException) {
            outputFile.delete()
            AppResult.Error("One or more PDFs are password-protected.", e)
        } catch (e: Exception) {
            outputFile.delete()
            AppResult.Error("PDF merge failed: ${e.message ?: "invalid file"}", e)
        }
    }

    /**
     * Vector-preserving extraction / splitting of selected 1-based page numbers.
     */
    suspend fun splitPdf(
        source: File,
        oneBasedPages: List<Int>,
        outputFile: File
    ): AppResult<File> = withContext(Dispatchers.IO) {
        if (!source.exists()) return@withContext AppResult.Error("Source PDF not found.")
        if (oneBasedPages.isEmpty()) return@withContext AppResult.Error("Specify at least one page to extract.")
        ensurePdfBox()
        try {
            PDDocument.load(source).use { srcDoc ->
                val outDoc = PDDocument()
                try {
                    val total = srcDoc.numberOfPages
                    val valid = oneBasedPages.filter { it in 1..total }
                    if (valid.isEmpty()) {
                        return@withContext AppResult.Error("Selected pages are out of range (1–$total).")
                    }
                    valid.forEach { pageNum ->
                        outDoc.importPage(srcDoc.getPage(pageNum - 1))
                    }
                    outputFile.parentFile?.mkdirs()
                    outDoc.save(outputFile)
                } finally {
                    outDoc.close()
                }
            }
            AppResult.Success(outputFile)
        } catch (e: InvalidPasswordException) {
            outputFile.delete()
            AppResult.Error("PDF is password-protected.", e)
        } catch (e: Exception) {
            outputFile.delete()
            AppResult.Error("Split failed: ${e.message ?: "corrupted PDF"}", e)
        }
    }

    /**
     * Vector-preserving PDF rotation (all pages or specific 1-based pages).
     */
    suspend fun rotatePdf(
        source: File,
        degrees: Int,
        outputFile: File,
        oneBasedPages: Set<Int>? = null
    ): AppResult<File> = withContext(Dispatchers.IO) {
        ensurePdfBox()
        try {
            PDDocument.load(source).use { doc ->
                for (i in 0 until doc.numberOfPages) {
                    if (oneBasedPages == null || (i + 1) in oneBasedPages) {
                        val page = doc.getPage(i)
                        page.rotation = ((page.rotation + degrees) % 360 + 360) % 360
                    }
                }
                outputFile.parentFile?.mkdirs()
                doc.save(outputFile)
            }
            AppResult.Success(outputFile)
        } catch (e: InvalidPasswordException) {
            outputFile.delete()
            AppResult.Error("PDF is password-protected.", e)
        } catch (e: Exception) {
            outputFile.delete()
            AppResult.Error("Rotation failed: ${e.message ?: "invalid PDF"}", e)
        }
    }

    /**
     * Vector-preserving page manager operation (reorder, delete, duplicate pages via 0-based sequence).
     */
    suspend fun rearrangePages(
        source: File,
        orderedZeroBasedIndices: List<Int>,
        outputFile: File,
        rotationsBySlot: Map<Int, Int> = emptyMap()
    ): AppResult<File> = withContext(Dispatchers.IO) {
        if (orderedZeroBasedIndices.isEmpty()) {
            return@withContext AppResult.Error("At least one page must remain in the PDF.")
        }
        ensurePdfBox()
        try {
            PDDocument.load(source).use { srcDoc ->
                val outDoc = PDDocument()
                try {
                    orderedZeroBasedIndices.forEachIndexed { slot, srcIdx ->
                        if (srcIdx in 0 until srcDoc.numberOfPages) {
                            val imported = outDoc.importPage(srcDoc.getPage(srcIdx))
                            val rotDelta = rotationsBySlot[slot] ?: 0
                            if (rotDelta != 0) {
                                imported.rotation = ((imported.rotation + rotDelta) % 360 + 360) % 360
                            }
                        }
                    }
                    outputFile.parentFile?.mkdirs()
                    outDoc.save(outputFile)
                } finally {
                    outDoc.close()
                }
            }
            AppResult.Success(outputFile)
        } catch (e: Exception) {
            outputFile.delete()
            AppResult.Error("Failed to update pages: ${e.message}", e)
        }
    }

    /**
     * Exports every page of a PDF as JPEG or PNG images at the chosen width.
     */
    suspend fun exportPdfToImages(
        source: File,
        outputDir: File,
        baseName: String,
        asPng: Boolean = false,
        widthPx: Int = 1400,
        onProgress: ((Float) -> Unit)? = null
    ): AppResult<List<File>> = withContext(Dispatchers.IO) {
        if (!source.exists()) return@withContext AppResult.Error("PDF file not found.")
        val results = mutableListOf<File>()
        var pfd: ParcelFileDescriptor? = null
        var renderer: PdfRenderer? = null
        try {
            outputDir.mkdirs()
            pfd = ParcelFileDescriptor.open(source, ParcelFileDescriptor.MODE_READ_ONLY)
            renderer = PdfRenderer(pfd)
            val total = renderer.pageCount
            for (i in 0 until total) {
                coroutineContext.ensureActive()
                renderer.openPage(i).use { page ->
                    val scale = (widthPx.toFloat() / page.width.coerceAtLeast(1)).coerceIn(0.5f, 3.5f)
                    val w = (page.width * scale).roundToInt().coerceAtLeast(1)
                    val h = (page.height * scale).roundToInt().coerceAtLeast(1)
                    val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
                    Canvas(bmp).drawColor(Color.WHITE)
                    page.render(bmp, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                    val ext = if (asPng) "png" else "jpg"
                    val outFile = File(outputDir, "${baseName}_page_${i + 1}.$ext")
                    ImageProcessingEngine.saveBitmap(bmp, outFile, isPng = asPng, jpegQuality = 90)
                    bmp.recycle()
                    results.add(outFile)
                }
                onProgress?.invoke((i + 1).toFloat() / total.coerceAtLeast(1))
            }
            AppResult.Success(results)
        } catch (cancel: kotlinx.coroutines.CancellationException) {
            throw cancel
        } catch (e: SecurityException) {
            AppResult.Error("This PDF is password-protected.", e)
        } catch (e: Exception) {
            AppResult.Error("PDF to image export failed: ${e.message}", e)
        } finally {
            runCatching { renderer?.close() }
            runCatching { pfd?.close() }
        }
    }

    /**
     * Safe image-based PDF compression. Strictly compares actual byte size and
     * reports `actuallyReduced = false` if compression did not shrink the PDF.
     */
    suspend fun optimizePdf(
        source: File,
        outputFile: File,
        maxWidthPx: Int = 1240,
        jpegQuality: Int = 62
    ): AppResult<PdfOptimizeResult> = withContext(Dispatchers.IO) {
        if (!source.exists()) return@withContext AppResult.Error("PDF file not found.")
        val originalBytes = source.length()
        val tempPdf = File(outputFile.parentFile ?: context.cacheDir, "opt_tmp_${System.currentTimeMillis()}.pdf")
        var pfd: ParcelFileDescriptor? = null
        var renderer: PdfRenderer? = null
        val pdfDoc = PdfDocument()
        try {
            pfd = ParcelFileDescriptor.open(source, ParcelFileDescriptor.MODE_READ_ONLY)
            renderer = PdfRenderer(pfd)
            val total = renderer.pageCount
            for (i in 0 until total) {
                coroutineContext.ensureActive()
                renderer.openPage(i).use { page ->
                    val scale = (maxWidthPx.toFloat() / page.width.coerceAtLeast(1)).coerceIn(0.5f, 2.0f)
                    val w = (page.width * scale).roundToInt().coerceAtLeast(1)
                    val h = (page.height * scale).roundToInt().coerceAtLeast(1)
                    val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
                    Canvas(bmp).drawColor(Color.WHITE)
                    page.render(bmp, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)

                    // Compress page bitmap via JPEG round-trip to strip redundant bloat
                    val baos = java.io.ByteArrayOutputStream()
                    bmp.compress(Bitmap.CompressFormat.JPEG, jpegQuality.coerceIn(30, 88), baos)
                    bmp.recycle()
                    val decodedBytes = baos.toByteArray()
                    val compactBmp = android.graphics.BitmapFactory.decodeByteArray(decodedBytes, 0, decodedBytes.size)
                        ?: throw IllegalStateException("Failed to re-encode page ${i + 1}.")

                    val pageInfo = PdfDocument.PageInfo.Builder(page.width, page.height, i + 1).create()
                    val outPage = pdfDoc.startPage(pageInfo)
                    outPage.canvas.drawColor(Color.WHITE)
                    outPage.canvas.drawBitmap(compactBmp, null, Rect(0, 0, page.width, page.height), null)
                    pdfDoc.finishPage(outPage)
                    compactBmp.recycle()
                }
            }
            tempPdf.parentFile?.mkdirs()
            FileOutputStream(tempPdf).use { pdfDoc.writeTo(it) }
            val newBytes = tempPdf.length()
            if (newBytes < originalBytes) {
                outputFile.parentFile?.mkdirs()
                tempPdf.copyTo(outputFile, overwrite = true)
                tempPdf.delete()
                AppResult.Success(
                    PdfOptimizeResult(outputFile, originalBytes, newBytes, actuallyReduced = true, pageCount = total)
                )
            } else {
                tempPdf.delete()
                AppResult.Success(
                    PdfOptimizeResult(source, originalBytes, originalBytes, actuallyReduced = false, pageCount = total)
                )
            }
        } catch (cancel: kotlinx.coroutines.CancellationException) {
            tempPdf.delete()
            throw cancel
        } catch (e: SecurityException) {
            tempPdf.delete()
            AppResult.Error("This PDF is password-protected.", e)
        } catch (e: Exception) {
            tempPdf.delete()
            AppResult.Error("PDF optimization failed: ${e.message}", e)
        } finally {
            pdfDoc.close()
            runCatching { renderer?.close() }
            runCatching { pfd?.close() }
        }
    }

    /**
     * Parses a user-entered page range string like "1-3, 5, 7" into ordered 1-based page numbers.
     */
    fun parsePageRanges(spec: String, maxPage: Int): List<Int> {
        if (spec.isBlank() || maxPage <= 0) return emptyList()
        val result = mutableListOf<Int>()
        spec.split(',', ';').forEach { token ->
            val trimmed = token.trim()
            if (trimmed.contains('-')) {
                val parts = trimmed.split('-').map { it.trim().toIntOrNull() }
                if (parts.size == 2 && parts[0] != null && parts[1] != null) {
                    val start = parts[0]!!.coerceIn(1, maxPage)
                    val end = parts[1]!!.coerceIn(1, maxPage)
                    if (start <= end) {
                        for (p in start..end) result.add(p)
                    } else {
                        for (p in start downTo end) result.add(p)
                    }
                }
            } else {
                trimmed.toIntOrNull()?.let { p ->
                    if (p in 1..maxPage) result.add(p)
                }
            }
        }
        return result.distinct()
    }
}

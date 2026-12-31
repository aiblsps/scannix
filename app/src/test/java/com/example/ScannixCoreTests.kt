package com.example

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import androidx.test.core.app.ApplicationProvider
import com.example.scannix.core.common.AppResult
import com.example.scannix.core.common.ByteFormatter
import com.example.scannix.core.common.FileNameSanitizer
import com.example.scannix.engine.compression.CompressionConfig
import com.example.scannix.engine.compression.CompressionPreset
import com.example.scannix.engine.compression.CompressionResult
import com.example.scannix.engine.compression.SmartCompressionEngine
import com.example.scannix.engine.image.ImageProcessingEngine
import com.example.scannix.engine.pdf.PdfCreateConfig
import com.example.scannix.engine.pdf.PdfCreatePage
import com.example.scannix.engine.pdf.PdfPageSize
import com.example.scannix.engine.pdf.PdfToolkitEngine
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import java.io.FileOutputStream

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class ScannixCoreTests {

    @Test
    fun `strict 200 KB rule equals 204800 bytes`() {
        assertEquals(204_800L, CompressionPreset.KB_200.maxBytes)
        assertEquals(204_800L, ByteFormatter.kbToMaxBytes(200))
        assertEquals(51_200L, CompressionPreset.KB_50.maxBytes)
        assertEquals(1_048_576L, CompressionPreset.MB_1.maxBytes)
    }

    @Test
    fun `filename sanitizer strips invalid characters cleanly`() {
        val raw = "  My/Scan:NID*2026?.pdf  "
        val clean = FileNameSanitizer.sanitize(raw)
        assertFalse(clean.contains("/"))
        assertFalse(clean.contains(":"))
        assertFalse(clean.contains("*"))
        assertFalse(clean.contains("?"))
        assertEquals("Scan_Test.pdf", FileNameSanitizer.ensureExtension("Scan Test.jpg", "pdf"))
        assertEquals("Fallback_Doc", FileNameSanitizer.sanitize("   ", "Fallback_Doc"))
    }

    @Test
    fun `aspect ratio preserved during progressive downscaling`() {
        val (w, h) = ImageProcessingEngine.computeAspectPreservedSize(
            origWidth = 4000,
            origHeight = 3000,
            scaleFactor = 0.5f,
            minSide = 240
        )
        assertEquals(2000, w)
        assertEquals(1500, h)
        assertEquals(4f / 3f, w.toFloat() / h.toFloat(), 0.01f)
    }

    @Test
    fun `inSampleSize scales large camera dimensions safely`() {
        val sample = ImageProcessingEngine.calculateInSampleSize(8000, 6000, 2000)
        assertTrue(sample >= 2)
        assertEquals(1, ImageProcessingEngine.calculateInSampleSize(1200, 900, 2000))
    }

    @Test
    fun `compression target validation bounds enforced`() {
        assertEquals(200, SmartCompressionEngine.validateCustomTargetKb("200"))
        assertEquals(50, SmartCompressionEngine.validateCustomTargetKb(" 50 "))
        assertNull(SmartCompressionEngine.validateCustomTargetKb("0"))
        assertNull(SmartCompressionEngine.validateCustomTargetKb("5"))
        assertNull(SmartCompressionEngine.validateCustomTargetKb("abc"))
    }

    @Test
    fun `smart compression engine verifies actual saved bytes for small and large images`() = runTest {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val srcFile = File.createTempFile("scannix_test_src_", ".jpg", context.cacheDir)
        val outFile = File.createTempFile("scannix_test_out_", ".jpg", context.cacheDir)
        try {
            // Draw textured document-like bitmap
            val bmp = Bitmap.createBitmap(1600, 1200, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(bmp)
            canvas.drawColor(Color.WHITE)
            val paint = Paint().apply {
                color = Color.DKGRAY
                textSize = 28f
            }
            for (y in 60 until 1180 step 40) {
                canvas.drawText("Scannix Test Document Line $y - Verify Exact 200 KB Rule", 40f, y.toFloat(), paint)
            }
            FileOutputStream(srcFile).use { bmp.compress(Bitmap.CompressFormat.JPEG, 98, it) }
            bmp.recycle()

            val result = SmartCompressionEngine.compressToTarget(
                sourceFile = srcFile,
                outputTempFile = outFile,
                config = CompressionConfig(targetKb = 200)
            )
            assertTrue("Expected Success but got $result", result is CompressionResult.Success)
            val success = result as CompressionResult.Success
            assertTrue(success.actualOutputBytes <= 204_800L)
            assertEquals(outFile.length(), success.actualOutputBytes)
            assertTrue(success.strictlyWithinTarget)
        } finally {
            srcFile.delete()
            outFile.delete()
        }
    }

    @Test
    fun `missing source file reports compression failure gracefully`() = runTest {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val missing = File(context.cacheDir, "does_not_exist_12345.jpg")
        val outFile = File(context.cacheDir, "missing_out.jpg")
        val res = SmartCompressionEngine.compressToTarget(missing, outFile, CompressionConfig(200))
        assertTrue(res is CompressionResult.Failure)
    }

    @Test
    fun `pdf page range parser handles ranges and invalid tokens`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val engine = PdfToolkitEngine(context)
        assertEquals(listOf(1, 2, 3, 5), engine.parsePageRanges("1-3, 5, 99", 10))
        assertEquals(emptyList<Int>(), engine.parsePageRanges("", 10))
        assertEquals(listOf(4, 3, 2), engine.parsePageRanges("4-2", 10))
    }

    @Test
    fun `pdf toolkit reads info rotates and splits real multi page pdf`() = runTest {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val engine = PdfToolkitEngine(context)
        val srcPdf = File.createTempFile("src_multi_", ".pdf", context.cacheDir)
        val splitPdf = File.createTempFile("split_out_", ".pdf", context.cacheDir)
        val rotatedPdf = File.createTempFile("rot_out_", ".pdf", context.cacheDir)
        try {
            com.tom_roush.pdfbox.pdmodel.PDDocument().use { doc ->
                doc.addPage(com.tom_roush.pdfbox.pdmodel.PDPage(com.tom_roush.pdfbox.pdmodel.common.PDRectangle.A4))
                doc.addPage(com.tom_roush.pdfbox.pdmodel.PDPage(com.tom_roush.pdfbox.pdmodel.common.PDRectangle.A4))
                doc.addPage(com.tom_roush.pdfbox.pdmodel.PDPage(com.tom_roush.pdfbox.pdmodel.common.PDRectangle.A4))
                doc.save(srcPdf)
            }
            assertTrue(srcPdf.length() > 0L)

            val infoRes = engine.readPdfInfo(srcPdf)
            assertTrue("readPdfInfo failed: $infoRes", infoRes is AppResult.Success)
            val info = (infoRes as AppResult.Success).data
            assertEquals(3, info.pageCount)
            assertFalse(info.isEncrypted)

            val splitRes = engine.splitPdf(srcPdf, listOf(1, 3), splitPdf)
            assertTrue("splitPdf failed: $splitRes", splitRes is AppResult.Success)
            val splitInfo = (engine.readPdfInfo(splitPdf) as AppResult.Success).data
            assertEquals(2, splitInfo.pageCount)

            val rotRes = engine.rotatePdf(srcPdf, 90, rotatedPdf)
            assertTrue("rotatePdf failed: $rotRes", rotRes is AppResult.Success)
            assertTrue(rotatedPdf.length() > 0L)
        } finally {
            srcPdf.delete()
            splitPdf.delete()
            rotatedPdf.delete()
        }
    }

    @Test
    fun `app name resource is Scannix`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        assertEquals("Scannix", context.getString(R.string.app_name))
    }
}

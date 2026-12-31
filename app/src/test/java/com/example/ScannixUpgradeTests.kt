package com.example

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Shader
import androidx.exifinterface.media.ExifInterface
import androidx.test.core.app.ApplicationProvider
import com.example.scannix.core.common.AppResult
import com.example.scannix.core.storage.FileStorageManager
import com.example.scannix.engine.compression.CompressionConfig
import com.example.scannix.engine.compression.CompressionResult
import com.example.scannix.engine.compression.SmartCompressionEngine
import com.example.scannix.engine.cv.DocumentEdgeDetector
import com.example.scannix.engine.cv.DocumentQuad
import com.example.scannix.engine.cv.PerspectiveCorrector
import com.example.scannix.engine.cv.Point2D
import com.example.scannix.engine.cv.QuadStabilityTracker
import com.example.scannix.engine.image.DocumentEnhancementFilters
import com.example.scannix.engine.image.EnhancementPreset
import com.example.scannix.engine.image.ImageEditState
import com.example.scannix.engine.image.ImageProcessingEngine
import com.example.scannix.engine.pdf.PdfToolkitEngine
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.PDPage
import com.tom_roush.pdfbox.pdmodel.common.PDRectangle
import kotlinx.coroutines.CancellationException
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
import java.nio.ByteBuffer
import kotlin.math.abs

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class ScannixUpgradeTests {

    // ---------- Edge Detection & Stability ----------

    @Test
    fun `edge detector locates bright rectangular document on dark desk`() {
        val w = 240
        val h = 180
        val gray = IntArray(w * h) { 35 } // dark desk
        // Draw bright white paper page occupying [0.20..0.80] x [0.15..0.85]
        for (y in (h * 0.15f).toInt()..(h * 0.85f).toInt()) {
            for (x in (w * 0.20f).toInt()..(w * 0.80f).toInt()) {
                gray[y * w + x] = 235
            }
        }
        val quad = DocumentEdgeDetector.detectFromGrayscale(gray, w, h)
        assertNotNull("Expected document quad to be detected", quad)
        quad!!
        assertTrue(quad.isConvex())
        assertTrue("Confidence too low: ${quad.confidence}", quad.confidence >= 0.35f)
        assertEquals(0.20f, quad.topLeft.x, 0.08f)
        assertEquals(0.15f, quad.topLeft.y, 0.08f)
        assertEquals(0.80f, quad.bottomRight.x, 0.08f)
        assertEquals(0.85f, quad.bottomRight.y, 0.08f)
    }

    @Test
    fun `edge detector rejects uniform blank frame without false positive`() {
        val w = 160
        val h = 120
        val flat = IntArray(w * h) { 128 }
        assertNull(DocumentEdgeDetector.detectFromGrayscale(flat, w, h))
    }

    @Test
    fun `edge detector handles luma plane rotation correctly`() {
        val w = 160
        val h = 120
        val bytes = ByteArray(w * h) { 30.toByte() }
        for (y in 20..100) {
            for (x in 30..130) {
                bytes[y * w + x] = 235.toByte()
            }
        }
        val quad = DocumentEdgeDetector.detectFromLumaPlane(
            yBuffer = ByteBuffer.wrap(bytes),
            width = w,
            height = h,
            rowStride = w,
            pixelStride = 1,
            rotationDegrees = 90
        )
        assertNotNull(quad)
        assertTrue(quad!!.isConvex())
    }

    @Test
    fun `stability tracker gates auto capture and respects cooldown`() {
        val tracker = QuadStabilityTracker(
            requiredStableFrames = 4,
            maxCornerDelta = 0.03f,
            autoCaptureCooldownMs = 1000L
        )
        val q = DocumentQuad.fullFrame(inset = 0.1f)
        assertFalse(tracker.update(q, nowMs = 100L).shouldAutoCapture)
        assertFalse(tracker.update(q, nowMs = 200L).shouldAutoCapture)
        assertFalse(tracker.update(q, nowMs = 300L).shouldAutoCapture)
        val fourth = tracker.update(q, nowMs = 400L)
        assertTrue("Expected auto-capture on 4th stable frame", fourth.shouldAutoCapture)

        // Cooldown prevents immediate re-trigger even if stable again
        for (t in listOf(500L, 600L, 700L, 800L)) {
            assertFalse(tracker.update(q, nowMs = t).shouldAutoCapture)
        }
    }

    // ---------- Corner Ordering & Perspective Correction ----------

    @Test
    fun `corner ordering sorts scrambled coordinates clockwise`() {
        val scrambled = listOf(
            Point2D(0.85f, 0.88f), // BR
            Point2D(0.12f, 0.14f), // TL
            Point2D(0.15f, 0.82f), // BL
            Point2D(0.88f, 0.18f)  // TR
        )
        val ordered = DocumentQuad.fromUnordered(scrambled)
        assertEquals(Point2D(0.12f, 0.14f), ordered.topLeft)
        assertEquals(Point2D(0.88f, 0.18f), ordered.topRight)
        assertEquals(Point2D(0.85f, 0.88f), ordered.bottomRight)
        assertEquals(Point2D(0.15f, 0.82f), ordered.bottomLeft)
        assertTrue(ordered.isConvex())
    }

    @Test
    fun `perspective corrector rejects degenerate collinear quad`() {
        val src = Bitmap.createBitmap(400, 300, Bitmap.Config.ARGB_8888)
        try {
            val degenerate = DocumentQuad(
                topLeft = Point2D(0.1f, 0.5f),
                topRight = Point2D(0.9f, 0.5f),
                bottomRight = Point2D(0.9f, 0.51f),
                bottomLeft = Point2D(0.1f, 0.51f)
            )
            val res = PerspectiveCorrector.warp(src, degenerate)
            assertTrue("Expected error for degenerate quad", res is AppResult.Error)
        } finally {
            src.recycle()
        }
    }

    @Test
    fun `perspective corrector warps portrait and landscape preserving source`() {
        val src = Bitmap.createBitmap(1000, 1000, Bitmap.Config.ARGB_8888)
        try {
            // Portrait quad
            val portraitQuad = DocumentQuad(
                topLeft = Point2D(0.25f, 0.10f),
                topRight = Point2D(0.75f, 0.12f),
                bottomRight = Point2D(0.80f, 0.90f),
                bottomLeft = Point2D(0.20f, 0.88f)
            )
            val pRes = PerspectiveCorrector.warp(src, portraitQuad, maxOutputDimension = 1200)
            assertTrue("Portrait warp failed: $pRes", pRes is AppResult.Success)
            val pBmp = (pRes as AppResult.Success).data
            assertTrue("Expected portrait output, got ${pBmp.width}x${pBmp.height}", pBmp.height > pBmp.width)
            assertFalse("Source bitmap must remain unrecycled", src.isRecycled)
            pBmp.recycle()

            // Landscape quad
            val landQuad = DocumentQuad(
                topLeft = Point2D(0.08f, 0.25f),
                topRight = Point2D(0.92f, 0.22f),
                bottomRight = Point2D(0.88f, 0.78f),
                bottomLeft = Point2D(0.12f, 0.75f)
            )
            val lRes = PerspectiveCorrector.warp(src, landQuad, maxOutputDimension = 1200)
            assertTrue("Landscape warp failed: $lRes", lRes is AppResult.Success)
            val lBmp = (lRes as AppResult.Success).data
            assertTrue("Expected landscape output, got ${lBmp.width}x${lBmp.height}", lBmp.width > lBmp.height)
            lBmp.recycle()
        } finally {
            src.recycle()
        }
    }

    // ---------- Image Enhancement & EXIF ----------

    @Test
    fun `adaptive threshold handles uneven lighting gradient`() {
        val w = 200
        val h = 120
        val pixels = IntArray(w * h) { idx ->
            val x = idx % w
            val y = idx / w
            // Dark ink bar spanning both lit left side and heavily shadowed right side
            if (x in 20..180 && y in 50..65) {
                Color.rgb(20, 20, 20)
            } else {
                // Smooth horizontal illumination gradient: 245 (left) -> 95 (right)
                val lum = (245f - (150f * x / (w - 1).toFloat())).toInt().coerceIn(0, 255)
                Color.rgb(lum, lum, lum)
            }
        }
        val bmp = Bitmap.createBitmap(pixels, w, h, Bitmap.Config.ARGB_8888)
        val out = DocumentEnhancementFilters.applyAdaptiveBlackAndWhiteThreshold(bmp, sensitivity = 0.14f)
        try {
            // Bright background sample on BOTH lit and shadowed sides should become white
            assertEquals("Lit bg should be white", Color.WHITE, out.getPixel(10, 10))
            assertEquals("Shadowed bg should be white", Color.WHITE, out.getPixel(185, 10))
            // Ink bar on BOTH sides should stay dark
            assertTrue("Lit ink should be dark", Color.red(out.getPixel(35, 57)) < 40)
            assertTrue("Shadowed ink should be dark", Color.red(out.getPixel(160, 57)) < 40)
        } finally {
            bmp.recycle()
            out.recycle()
        }
    }

    @Test
    fun `shadow reduction and photo safety behave as designed`() {
        val w = 160
        val h = 120
        val warmColor = Color.rgb(180, 160, 120)
        val warmPixels = IntArray(w * h) { warmColor }
        val src = Bitmap.createBitmap(warmPixels, w, h, Bitmap.Config.ARGB_8888)
        val outSafe = ImageProcessingEngine.applyEdits(
            src,
            ImageEditState(preset = EnhancementPreset.BLACK_AND_WHITE, preservePhotoSafety = true)
        )
        // Uneven illumination test for shadow reduction
        val gradPixels = IntArray(w * h) { idx ->
            val x = idx % w
            val lum = if (x < w / 2) 235 else 115
            Color.rgb(lum, lum, lum)
        }
        val gradSrc = Bitmap.createBitmap(gradPixels, w, h, Bitmap.Config.ARGB_8888)
        val outShadow = DocumentEnhancementFilters.applyShadowReduction(gradSrc, strength = 0.85f)
        try {
            // Photo-safe skips harsh B&W thresholding so color channels aren't forced to pure white/ink
            val px = outSafe.getPixel(80, 60)
            val r = Color.red(px)
            val b = Color.blue(px)
            assertTrue(
                "Expected warm non-thresholded pixel, got rgb($r, ${Color.green(px)}, $b)",
                abs(r - b) > 15 && r in 100..230
            )
            // Shadow reduction should brighten the shadowed side closer to the lit side
            val origShadowLum = Color.red(gradSrc.getPixel(130, 60))
            val cleanedShadowLum = Color.red(outShadow.getPixel(130, 60))
            assertTrue(
                "Expected shadow reduction to lift shadowed side from $origShadowLum, got $cleanedShadowLum",
                cleanedShadowLum > origShadowLum + 20
            )
        } finally {
            src.recycle()
            outSafe.recycle()
            gradSrc.recycle()
            outShadow.recycle()
        }
    }

    @Test
    fun `exif matrix supports all orientation tags`() {
        assertNull(ImageProcessingEngine.buildExifMatrix(ExifInterface.ORIENTATION_NORMAL))
        assertNotNull(ImageProcessingEngine.buildExifMatrix(ExifInterface.ORIENTATION_ROTATE_90))
        assertNotNull(ImageProcessingEngine.buildExifMatrix(ExifInterface.ORIENTATION_FLIP_HORIZONTAL))
        assertNotNull(ImageProcessingEngine.buildExifMatrix(ExifInterface.ORIENTATION_TRANSPOSE))
        assertNotNull(ImageProcessingEngine.buildExifMatrix(ExifInterface.ORIENTATION_TRANSVERSE))
    }

    // ---------- Compression Edge Cases ----------

    @Test
    fun `png with alpha flattens cleanly and obeys strict 200 KB cap`() = runTest {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val srcPng = File.createTempFile("alpha_src_", ".png", context.cacheDir)
        val outJpg = File.createTempFile("alpha_out_", ".jpg", context.cacheDir)
        try {
            val bmp = Bitmap.createBitmap(1000, 750, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(bmp)
            canvas.drawColor(Color.TRANSPARENT)
            val paint = Paint().apply { color = Color.rgb(12, 74, 50); textSize = 36f }
            for (y in 80 until 700 step 60) {
                canvas.drawText("Alpha PNG Doc Line $y", 60f, y.toFloat(), paint)
            }
            FileOutputStream(srcPng).use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
            bmp.recycle()

            val res = SmartCompressionEngine.compressToTarget(srcPng, outJpg, CompressionConfig(targetKb = 200))
            assertTrue("Expected Success, got $res", res is CompressionResult.Success)
            val ok = res as CompressionResult.Success
            assertTrue(ok.pngTransparencyNote)
            assertTrue(ok.actualOutputBytes <= 204_800L)
            assertEquals(outJpg.length(), ok.actualOutputBytes)
            assertTrue(ok.finalWidth > ok.finalHeight) // landscape preserved
        } finally {
            srcPng.delete()
            outJpg.delete()
        }
    }

    @Test
    fun `unachievable target removes partial temp file and returns failure`() = runTest {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val srcJpg = File.createTempFile("tiny_target_src_", ".jpg", context.cacheDir)
        val outJpg = File.createTempFile("tiny_target_out_", ".jpg", context.cacheDir)
        try {
            val bmp = Bitmap.createBitmap(800, 800, Bitmap.Config.ARGB_8888)
            // High-frequency checkerboard noise resists JPEG compression heavily
            for (y in 0 until 800) {
                for (x in 0 until 800) {
                    val v = ((x * 37 + y * 91 + (x xor y) * 13) and 0xFF)
                    bmp.setPixel(x, y, Color.rgb(v, (v * 3) and 0xFF, (255 - v)))
                }
            }
            FileOutputStream(srcJpg).use { bmp.compress(Bitmap.CompressFormat.JPEG, 98, it) }
            bmp.recycle()

            // Force impossible 1 KB target (1,024 bytes)
            val res = SmartCompressionEngine.compressToTarget(
                srcJpg,
                outJpg,
                CompressionConfig(targetKb = 1, minDimensionPx = 240, minJpegQuality = 40)
            )
            assertTrue("Expected Failure on impossible 1 KB target", res is CompressionResult.Failure)
            assertFalse("Partial output temp file must be deleted on failure", outJpg.exists())
        } finally {
            srcJpg.delete()
            outJpg.delete()
        }
    }

    // ---------- PDF Toolkit & Storage ----------

    @Test
    fun `pdf merge rearrange and corrupted file handling`() = runTest {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val engine = PdfToolkitEngine(context)
        val pdfA = File.createTempFile("merge_a_", ".pdf", context.cacheDir)
        val pdfB = File.createTempFile("merge_b_", ".pdf", context.cacheDir)
        val merged = File.createTempFile("merged_", ".pdf", context.cacheDir)
        val rearranged = File.createTempFile("rearr_", ".pdf", context.cacheDir)
        val bogus = File.createTempFile("corrupt_", ".pdf", context.cacheDir)
        try {
            PDDocument().use { d ->
                d.addPage(PDPage(PDRectangle.A4))
                d.addPage(PDPage(PDRectangle.A4))
                d.save(pdfA)
            }
            PDDocument().use { d ->
                d.addPage(PDPage(PDRectangle.A4))
                d.save(pdfB)
            }
            bogus.writeText("NOT_A_REAL_PDF_FILE")

            // Corrupted file returns AppResult.Error cleanly
            assertTrue(engine.readPdfInfo(bogus) is AppResult.Error)

            // Merge 2 + 1 = 3 pages
            val mergeRes = engine.mergePdfs(listOf(pdfA, pdfB), merged)
            assertTrue("Merge failed: $mergeRes", mergeRes is AppResult.Success)
            assertEquals(3, (engine.readPdfInfo(merged) as AppResult.Success).data.pageCount)

            // Rearrange (reorder + duplicate): [2, 0, 0] -> 3 pages
            val rearrRes = engine.rearrangePages(merged, listOf(2, 0, 0), rearranged)
            assertTrue("Rearrange failed: $rearrRes", rearrRes is AppResult.Success)
            assertEquals(3, (engine.readPdfInfo(rearranged) as AppResult.Success).data.pageCount)
        } finally {
            pdfA.delete()
            pdfB.delete()
            merged.delete()
            rearranged.delete()
            bogus.delete()
        }
    }

    @Test
    fun `file storage prevents filename collision and clears temp files`() = runTest {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val storage = FileStorageManager(context)
        val first = storage.createDocumentFile("CollisionTest", "pdf")
        first.writeText("a")
        val second = storage.createDocumentFile("CollisionTest", "pdf")
        try {
            assertTrue(first.name != second.name)
            val tmp = storage.createTempFile("cleanup_probe", "jpg")
            tmp.writeBytes(ByteArray(512))
            val freed = storage.clearTempFiles()
            assertTrue(freed >= 512L)
            assertFalse(tmp.exists())
        } finally {
            first.delete()
            second.delete()
        }
    }
}

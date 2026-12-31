package com.example.scannix.feature.camera

import android.Manifest
import android.content.pm.PackageManager
import android.util.Log
import android.view.ViewGroup
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.Camera
import androidx.camera.core.CameraSelector
import androidx.camera.core.FocusMeteringAction
import androidx.camera.core.ImageCapture
import androidx.camera.core.ImageCaptureException
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.AddPhotoAlternate
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.FlashAuto
import androidx.compose.material.icons.rounded.FlashOff
import androidx.compose.material.icons.rounded.FlashOn
import androidx.compose.material.icons.rounded.GridOff
import androidx.compose.material.icons.rounded.GridOn
import androidx.compose.material.icons.rounded.PictureAsPdf
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LocalLifecycleOwner
import coil.compose.AsyncImage
import com.example.scannix.core.designsystem.ScannixConfirmDialog
import com.example.scannix.core.designsystem.ScannixEmerald
import com.example.scannix.core.designsystem.ScannixEmeraldSoft
import com.example.scannix.core.designsystem.ScannixProgressDialog
import com.example.scannix.core.storage.FileStorageManager
import com.example.scannix.engine.cv.DocumentQuad
import com.example.scannix.engine.image.EnhancementPreset
import com.example.scannix.feature.editor.PerspectiveCropScreen
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.io.File
import java.util.concurrent.TimeUnit

private data class ScannedPageItem(
    val originalFile: File,
    val outputFile: File,
    val quad: DocumentQuad? = null,
    val preset: EnhancementPreset = EnhancementPreset.ORIGINAL
)

/**
 * 100% Offline built-in CameraX Smart Scanner (CamScanner-style workflow).
 *
 * 1. Clean live camera capture — NO distracting live edge-detection overlay while shooting.
 * 2. Immediately after shutter capture, automatically runs [PerspectiveCropScreen] which
 *    detects the 4 document corners offline, straightens the page automatically, and offers
 *    one-tap enhancement filters (Magic Color, Shadow Clean, Grayscale, Adaptive B&W),
 *    manual corner adjustment, rotate, and retake.
 * 3. Preserves each page's untouched original capture so re-cropping or switching filters
 *    never compounds image loss.
 */
@Composable
fun OfflineCameraScannerScreen(
    fileStorage: FileStorageManager,
    maxPages: Int,
    initialAutoCapture: Boolean = true,
    initialShowGrid: Boolean = false,
    onAutoCapturePrefChange: (Boolean) -> Unit = {},
    onGridPrefChange: (Boolean) -> Unit = {},
    onSaveImages: suspend (List<File>) -> Result<Long?>,
    onSavePdf: suspend (List<File>) -> Result<Long?>,
    onOpenGalleryImport: () -> Unit,
    onSavedOpenPreview: (Long) -> Unit,
    onBack: () -> Unit,
    onShowMessage: (String) -> Unit
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val scope = rememberCoroutineScope()

    var hasPermission by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED
        )
    }
    var cameraError by remember { mutableStateOf<String?>(null) }
    var bindTrigger by remember { mutableIntStateOf(0) }
    var flashMode by remember { mutableIntStateOf(ImageCapture.FLASH_MODE_AUTO) }
    var zoomRatio by remember { mutableFloatStateOf(0f) }
    // Reuses the persisted scanner preference as "Auto-Straighten After Capture"
    var autoStraightenEnabled by remember { mutableStateOf(initialAutoCapture) }
    var showGrid by remember { mutableStateOf(initialShowGrid) }
    var isCapturing by remember { mutableStateOf(false) }
    var isSaving by remember { mutableStateOf(false) }
    var showDiscardConfirm by remember { mutableStateOf(false) }
    var focusPoint by remember { mutableStateOf<Offset?>(null) }

    // Multi-page & post-capture Smart Scan state
    val capturedPages = remember { mutableStateListOf<ScannedPageItem>() }
    var pendingCaptureFile by remember { mutableStateOf<File?>(null) }
    var pendingReplaceIndex by remember { mutableIntStateOf(-1) }
    var reviewIndex by remember { mutableIntStateOf(-1) }
    var cropIndex by remember { mutableIntStateOf(-1) }
    var retakeReplaceIndex by remember { mutableIntStateOf(-1) }

    var boundCamera by remember { mutableStateOf<Camera?>(null) }
    var imageCapture by remember { mutableStateOf<ImageCapture?>(null) }
    var previewViewRef by remember { mutableStateOf<PreviewView?>(null) }

    fun deleteItemFiles(item: ScannedPageItem) {
        runCatching { if (item.originalFile.exists()) item.originalFile.delete() }
        if (item.outputFile.absolutePath != item.originalFile.absolutePath) {
            runCatching { if (item.outputFile.exists()) item.outputFile.delete() }
        }
    }

    fun cleanupTempPages() {
        pendingCaptureFile?.let { f -> runCatching { if (f.exists()) f.delete() } }
        pendingCaptureFile = null
        capturedPages.forEach(::deleteItemFiles)
        capturedPages.clear()
    }

    fun handleExitRequest() {
        if (capturedPages.isNotEmpty() || pendingCaptureFile != null) {
            showDiscardConfirm = true
        } else {
            onBack()
        }
    }

    BackHandler(enabled = cropIndex < 0 && reviewIndex < 0 && pendingCaptureFile == null) {
        handleExitRequest()
    }

    fun performCapture() {
        val cap = imageCapture ?: return
        if (isCapturing || isSaving) return
        if (retakeReplaceIndex < 0 && capturedPages.size >= maxPages) {
            onShowMessage("Maximum of $maxPages pages reached.")
            return
        }
        isCapturing = true
        val outFile = fileStorage.createTempFile("offline_scan_${capturedPages.size + 1}", "jpg")
        val options = ImageCapture.OutputFileOptions.Builder(outFile).build()
        cap.takePicture(
            options,
            ContextCompat.getMainExecutor(context),
            object : ImageCapture.OnImageSavedCallback {
                override fun onImageSaved(outputFileResults: ImageCapture.OutputFileResults) {
                    val replaceAt = retakeReplaceIndex
                    retakeReplaceIndex = -1
                    isCapturing = false

                    if (autoStraightenEnabled) {
                        // CamScanner flow: immediately open post-capture auto-detect & straighten
                        pendingReplaceIndex = replaceAt
                        pendingCaptureFile = outFile
                    } else {
                        val item = ScannedPageItem(originalFile = outFile, outputFile = outFile)
                        if (replaceAt in capturedPages.indices) {
                            val old = capturedPages[replaceAt]
                            capturedPages[replaceAt] = item
                            deleteItemFiles(old)
                            onShowMessage("Page ${replaceAt + 1} updated.")
                        } else {
                            capturedPages.add(item)
                        }
                    }
                }

                override fun onError(exception: ImageCaptureException) {
                    runCatching { outFile.delete() }
                    isCapturing = false
                    retakeReplaceIndex = -1
                    onShowMessage("Capture failed: ${exception.message}")
                }
            }
        )
    }

    val permissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        hasPermission = granted
    }

    LaunchedEffect(Unit) {
        if (!hasPermission) {
            permissionLauncher.launch(Manifest.permission.CAMERA)
        }
    }

    LaunchedEffect(zoomRatio, boundCamera) {
        boundCamera?.cameraControl?.setLinearZoom(zoomRatio.coerceIn(0f, 1f))
    }

    LaunchedEffect(flashMode, imageCapture) {
        imageCapture?.flashMode = flashMode
    }

    // Fade out tap-to-focus indicator cleanly
    LaunchedEffect(focusPoint) {
        if (focusPoint != null) {
            delay(900)
            focusPoint = null
        }
    }

    // Bind clean CameraX Preview + ImageCapture (no live edge-detection overlay)
    LaunchedEffect(hasPermission, previewViewRef, bindTrigger) {
        val pv = previewViewRef ?: return@LaunchedEffect
        if (!hasPermission) return@LaunchedEffect
        cameraError = null
        val providerFuture = ProcessCameraProvider.getInstance(context)
        providerFuture.addListener({
            runCatching {
                val provider = providerFuture.get()
                val preview = Preview.Builder().build().also {
                    it.surfaceProvider = pv.surfaceProvider
                }
                val capture = ImageCapture.Builder()
                    .setCaptureMode(ImageCapture.CAPTURE_MODE_MINIMIZE_LATENCY)
                    .setFlashMode(flashMode)
                    .build()

                provider.unbindAll()
                val camera = provider.bindToLifecycle(
                    lifecycleOwner,
                    CameraSelector.DEFAULT_BACK_CAMERA,
                    preview,
                    capture
                )
                boundCamera = camera
                imageCapture = capture
            }.onFailure { err ->
                Log.e("OfflineCamera", "Camera init failed", err)
                cameraError = "Camera unavailable on this device: ${err.message ?: "unknown error"}"
            }
        }, ContextCompat.getMainExecutor(context))
    }

    DisposableEffect(Unit) {
        onDispose {
            runCatching {
                ProcessCameraProvider.getInstance(context).get().unbindAll()
            }
        }
    }

    // 1. Immediate Post-Capture Smart Scan (auto-detects corners & straightens like CamScanner)
    val pendingFile = pendingCaptureFile
    if (pendingFile != null) {
        val wasKeptRef = remember(pendingFile.absolutePath) { java.util.concurrent.atomic.AtomicBoolean(false) }
        PerspectiveCropScreen(
            sourceFile = pendingFile,
            sourceDisplayName = "Scan_Page_${capturedPages.size + 1}",
            fileStorage = fileStorage,
            saveAsNewDocument = false,
            autoStartStraightened = true,
            onPageProcessed = { processedFile, usedQuad, usedPreset ->
                wasKeptRef.set(true)
                val newItem = ScannedPageItem(
                    originalFile = pendingFile,
                    outputFile = processedFile,
                    quad = usedQuad,
                    preset = usedPreset
                )
                val replaceAt = pendingReplaceIndex
                if (replaceAt in capturedPages.indices) {
                    val old = capturedPages[replaceAt]
                    capturedPages[replaceAt] = newItem
                    deleteItemFiles(old)
                } else {
                    capturedPages.add(newItem)
                }
            },
            onRetake = {
                val replaceAt = pendingReplaceIndex
                runCatching { if (pendingFile.exists()) pendingFile.delete() }
                pendingCaptureFile = null
                pendingReplaceIndex = -1
                retakeReplaceIndex = replaceAt
            },
            onBack = {
                if (!wasKeptRef.get()) {
                    runCatching { if (pendingFile.exists()) pendingFile.delete() }
                }
                pendingCaptureFile = null
                pendingReplaceIndex = -1
            },
            onShowMessage = onShowMessage
        )
        return
    }

    // 2. Re-editing an existing captured page always uses the untouched originalFile
    if (cropIndex in capturedPages.indices) {
        val currentIdx = cropIndex
        val pageItem = capturedPages[currentIdx]
        PerspectiveCropScreen(
            sourceFile = pageItem.originalFile,
            sourceDisplayName = "Scan_Page_${currentIdx + 1}",
            fileStorage = fileStorage,
            saveAsNewDocument = false,
            autoStartStraightened = false,
            initialQuad = pageItem.quad,
            initialPreset = pageItem.preset,
            onPageProcessed = { processedFile, usedQuad, usedPreset ->
                if (currentIdx in capturedPages.indices) {
                    val oldOut = capturedPages[currentIdx].outputFile
                    capturedPages[currentIdx] = capturedPages[currentIdx].copy(
                        outputFile = processedFile,
                        quad = usedQuad,
                        preset = usedPreset
                    )
                    if (oldOut.absolutePath != pageItem.originalFile.absolutePath &&
                        oldOut.absolutePath != processedFile.absolutePath
                    ) {
                        runCatching { if (oldOut.exists()) oldOut.delete() }
                    }
                }
            },
            onBack = { cropIndex = -1 },
            onShowMessage = onShowMessage
        )
        return
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black)
    ) {
        if (!hasPermission) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .background(MaterialTheme.colorScheme.background)
                    .padding(24.dp),
                verticalArrangement = Arrangement.Center,
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Text("Camera Permission Needed", style = MaterialTheme.typography.headlineSmall)
                Spacer(Modifier.height(8.dp))
                Text(
                    "Allow camera access to scan documents completely offline. No images ever leave your device.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(Modifier.height(20.dp))
                Button(onClick = { permissionLauncher.launch(Manifest.permission.CAMERA) }) {
                    Text("Allow Camera")
                }
                Spacer(Modifier.height(10.dp))
                OutlinedButton(onClick = onOpenGalleryImport) {
                    Icon(Icons.Rounded.AddPhotoAlternate, null, Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text("Import from Gallery")
                }
                Spacer(Modifier.height(10.dp))
                OutlinedButton(onClick = onBack) { Text("Back") }
            }
            return@Box
        }

        // Clean Live CameraX Preview + Tap-to-Focus (NO detection overlay while shooting)
        if (cameraError == null) {
            AndroidView(
                factory = { ctx ->
                    PreviewView(ctx).apply {
                        layoutParams = ViewGroup.LayoutParams(
                            ViewGroup.LayoutParams.MATCH_PARENT,
                            ViewGroup.LayoutParams.MATCH_PARENT
                        )
                        scaleType = PreviewView.ScaleType.FILL_CENTER
                        implementationMode = PreviewView.ImplementationMode.COMPATIBLE
                        previewViewRef = this
                    }
                },
                modifier = Modifier
                    .fillMaxSize()
                    .pointerInput(boundCamera, previewViewRef) {
                        detectTapGestures { offset ->
                            val pv = previewViewRef ?: return@detectTapGestures
                            val cam = boundCamera ?: return@detectTapGestures
                            focusPoint = offset
                            runCatching {
                                val point = pv.meteringPointFactory.createPoint(offset.x, offset.y)
                                val action = FocusMeteringAction.Builder(
                                    point,
                                    FocusMeteringAction.FLAG_AF or FocusMeteringAction.FLAG_AE
                                ).setAutoCancelDuration(3, TimeUnit.SECONDS).build()
                                cam.cameraControl.startFocusAndMetering(action)
                            }
                        }
                    }
            )
        } else {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(24.dp),
                verticalArrangement = Arrangement.Center,
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Text(
                    cameraError ?: "Camera unavailable",
                    color = Color.White,
                    style = MaterialTheme.typography.bodyMedium
                )
                Spacer(Modifier.height(16.dp))
                Button(
                    onClick = {
                        cameraError = null
                        bindTrigger++
                    },
                    modifier = Modifier.testTag("camera_retry_btn")
                ) {
                    Icon(Icons.Rounded.Refresh, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Retry Camera")
                }
                Spacer(Modifier.height(10.dp))
                OutlinedButton(onClick = onOpenGalleryImport) {
                    Text("Import from Gallery Instead", color = Color.White)
                }
            }
        }

        // Optional Rule-of-Thirds Grid + Tap-to-Focus Ring only
        if (cameraError == null && (showGrid || focusPoint != null)) {
            Canvas(modifier = Modifier.fillMaxSize()) {
                if (showGrid) {
                    val gridColor = Color.White.copy(alpha = 0.28f)
                    val strokeW = 1.dp.toPx()
                    drawLine(gridColor, Offset(size.width / 3f, 0f), Offset(size.width / 3f, size.height), strokeW)
                    drawLine(gridColor, Offset(size.width * 2f / 3f, 0f), Offset(size.width * 2f / 3f, size.height), strokeW)
                    drawLine(gridColor, Offset(0f, size.height / 3f), Offset(size.width, size.height / 3f), strokeW)
                    drawLine(gridColor, Offset(0f, size.height * 2f / 3f), Offset(size.width, size.height * 2f / 3f), strokeW)
                }
                focusPoint?.let { fp ->
                    drawCircle(
                        color = ScannixEmeraldSoft,
                        radius = 28.dp.toPx(),
                        center = fp,
                        style = Stroke(width = 2.dp.toPx())
                    )
                }
            }
        }

        // Top Bar Controls
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .align(Alignment.TopCenter)
                .background(Color.Black.copy(alpha = 0.52f))
                .padding(horizontal = 4.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            IconButton(onClick = { handleExitRequest() }, modifier = Modifier.testTag("camera_back_btn")) {
                Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Back", tint = Color.White)
            }
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text(
                    if (retakeReplaceIndex >= 0) "Retake Page ${retakeReplaceIndex + 1}" else "Smart Scan",
                    color = Color.White,
                    style = MaterialTheme.typography.titleSmall
                )
                Text(
                    if (autoStraightenEnabled) "Auto-straightens after capture" else "Manual crop mode",
                    color = ScannixEmeraldSoft,
                    style = MaterialTheme.typography.labelSmall
                )
            }
            Row {
                IconButton(
                    onClick = {
                        val next = !showGrid
                        showGrid = next
                        onGridPrefChange(next)
                    },
                    modifier = Modifier.testTag("camera_grid_btn")
                ) {
                    Icon(
                        if (showGrid) Icons.Rounded.GridOn else Icons.Rounded.GridOff,
                        contentDescription = "Toggle grid overlay",
                        tint = if (showGrid) ScannixEmeraldSoft else Color.White
                    )
                }
                IconButton(
                    onClick = {
                        val next = !autoStraightenEnabled
                        autoStraightenEnabled = next
                        onAutoCapturePrefChange(next)
                        onShowMessage(
                            if (next) "Auto-straighten after capture ON"
                            else "Auto-straighten after capture OFF"
                        )
                    },
                    modifier = Modifier.testTag("camera_autostraighten_btn")
                ) {
                    Icon(
                        Icons.Rounded.AutoAwesome,
                        contentDescription = if (autoStraightenEnabled) "Disable auto-straighten after capture" else "Enable auto-straighten after capture",
                        tint = if (autoStraightenEnabled) ScannixEmeraldSoft else Color.White.copy(alpha = 0.5f)
                    )
                }
                IconButton(
                    onClick = {
                        flashMode = when (flashMode) {
                            ImageCapture.FLASH_MODE_AUTO -> ImageCapture.FLASH_MODE_ON
                            ImageCapture.FLASH_MODE_ON -> ImageCapture.FLASH_MODE_OFF
                            else -> ImageCapture.FLASH_MODE_AUTO
                        }
                    },
                    modifier = Modifier.testTag("camera_flash_btn")
                ) {
                    Icon(
                        imageVector = when (flashMode) {
                            ImageCapture.FLASH_MODE_ON -> Icons.Rounded.FlashOn
                            ImageCapture.FLASH_MODE_OFF -> Icons.Rounded.FlashOff
                            else -> Icons.Rounded.FlashAuto
                        },
                        contentDescription = "Flash mode",
                        tint = Color.White
                    )
                }
            }
        }

        // Bottom Controls & Multi-page Strip
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .align(Alignment.BottomCenter)
                .background(Color.Black.copy(alpha = 0.78f))
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            if (cameraError == null) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text("1×", color = Color.White, style = MaterialTheme.typography.labelSmall)
                    Slider(
                        value = zoomRatio,
                        onValueChange = { zoomRatio = it },
                        modifier = Modifier.weight(1f)
                    )
                    Text("MAX", color = Color.White, style = MaterialTheme.typography.labelSmall)
                }
            }

            // Straightened Pages Thumbnail Strip
            if (capturedPages.isNotEmpty()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    capturedPages.forEachIndexed { idx, item ->
                        Box(
                            modifier = Modifier
                                .size(58.dp)
                                .clip(RoundedCornerShape(10.dp))
                                .border(1.5.dp, ScannixEmeraldSoft, RoundedCornerShape(10.dp))
                                .clickable { reviewIndex = idx }
                                .testTag("camera_thumb_$idx")
                        ) {
                            AsyncImage(
                                model = item.outputFile,
                                contentDescription = "Review captured page ${idx + 1}",
                                contentScale = ContentScale.Crop,
                                modifier = Modifier.fillMaxSize()
                            )
                            Surface(
                                shape = RoundedCornerShape(topEnd = 6.dp),
                                color = Color.Black.copy(alpha = 0.78f),
                                modifier = Modifier.align(Alignment.BottomStart)
                            ) {
                                Text(
                                    text = "${idx + 1}",
                                    color = Color.White,
                                    style = MaterialTheme.typography.labelSmall,
                                    modifier = Modifier.padding(horizontal = 5.dp, vertical = 1.dp)
                                )
                            }
                        }
                    }
                    Text(
                        text = "${capturedPages.size}/$maxPages pages\nTap to adjust",
                        color = Color.White.copy(alpha = 0.72f),
                        style = MaterialTheme.typography.labelSmall
                    )
                }
            }

            // Shutter Row
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                IconButton(
                    onClick = onOpenGalleryImport,
                    modifier = Modifier.testTag("camera_gallery_btn")
                ) {
                    Icon(Icons.Rounded.AddPhotoAlternate, "Import gallery", tint = Color.White, modifier = Modifier.size(28.dp))
                }

                // Clean Manual Shutter Button
                Box(
                    modifier = Modifier
                        .size(72.dp)
                        .clip(CircleShape)
                        .border(4.dp, Color.White, CircleShape)
                        .padding(6.dp)
                        .clip(CircleShape)
                        .background(if (isCapturing) ScannixEmeraldSoft else Color.White)
                        .clickable(
                            enabled = !isCapturing && cameraError == null &&
                                (retakeReplaceIndex >= 0 || capturedPages.size < maxPages)
                        ) { performCapture() }
                        .testTag("camera_shutter_btn")
                )

                // Done / Save Actions
                if (capturedPages.isNotEmpty()) {
                    Row(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
                        IconButton(
                            onClick = {
                                scope.launch {
                                    isSaving = true
                                    val filesToSave = capturedPages.map { it.outputFile }
                                    onSavePdf(filesToSave).onSuccess { id ->
                                        cleanupTempPages()
                                        isSaving = false
                                        onShowMessage("Saved PDF offline.")
                                        if (id != null) onSavedOpenPreview(id) else onBack()
                                    }.onFailure {
                                        isSaving = false
                                        onShowMessage("Save failed: ${it.message}")
                                    }
                                }
                            },
                            modifier = Modifier.testTag("camera_save_pdf_btn")
                        ) {
                            Icon(Icons.Rounded.PictureAsPdf, "Save as PDF", tint = ScannixEmeraldSoft, modifier = Modifier.size(26.dp))
                        }
                        Button(
                            onClick = {
                                scope.launch {
                                    isSaving = true
                                    val filesToSave = capturedPages.map { it.outputFile }
                                    onSaveImages(filesToSave).onSuccess { id ->
                                        cleanupTempPages()
                                        isSaving = false
                                        onShowMessage("Saved scanned images offline.")
                                        if (id != null) onSavedOpenPreview(id) else onBack()
                                    }.onFailure {
                                        isSaving = false
                                        onShowMessage("Save failed: ${it.message}")
                                    }
                                }
                            },
                            colors = ButtonDefaults.buttonColors(containerColor = ScannixEmerald),
                            modifier = Modifier.testTag("camera_done_btn")
                        ) {
                            Icon(Icons.Rounded.Check, null, tint = Color(0xFF042618), modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("Save", color = Color(0xFF042618))
                        }
                    }
                } else {
                    Spacer(Modifier.width(48.dp))
                }
            }
        }
    }

    // Full-page Capture Review Modal
    if (reviewIndex in capturedPages.indices) {
        val idx = reviewIndex
        CaptureReviewDialog(
            pageIndex = idx,
            totalPages = capturedPages.size,
            file = capturedPages[idx].outputFile,
            onMoveLeft = {
                if (idx > 0) {
                    val item = capturedPages.removeAt(idx)
                    capturedPages.add(idx - 1, item)
                    reviewIndex = idx - 1
                }
            },
            onMoveRight = {
                if (idx < capturedPages.lastIndex) {
                    val item = capturedPages.removeAt(idx)
                    capturedPages.add(idx + 1, item)
                    reviewIndex = idx + 1
                }
            },
            onPerspectiveCrop = {
                reviewIndex = -1
                cropIndex = idx
            },
            onRetake = {
                retakeReplaceIndex = idx
                reviewIndex = -1
                onShowMessage("Frame page ${idx + 1} again and tap shutter.")
            },
            onDelete = {
                val removed = capturedPages.removeAt(idx)
                deleteItemFiles(removed)
                reviewIndex = -1
                if (retakeReplaceIndex == idx) retakeReplaceIndex = -1
            },
            onDismiss = { reviewIndex = -1 }
        )
    }

    if (showDiscardConfirm) {
        ScannixConfirmDialog(
            title = "Discard Scanned Pages?",
            message = "You have ${capturedPages.size} unsaved page(s). Leaving now will delete them.",
            confirmLabel = "Discard",
            isDestructive = true,
            onConfirm = {
                showDiscardConfirm = false
                cleanupTempPages()
                onBack()
            },
            onDismiss = { showDiscardConfirm = false }
        )
    }

    if (isSaving) {
        ScannixProgressDialog(title = "Saving Offline", message = "Processing captured page(s)...")
    }
}

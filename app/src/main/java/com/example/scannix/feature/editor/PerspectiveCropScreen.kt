package com.example.scannix.feature.editor

import android.graphics.Bitmap
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.RotateRight
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.CameraAlt
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Crop
import androidx.compose.material.icons.rounded.CropFree
import androidx.compose.material.icons.rounded.Save
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathFillType
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.gestures.detectDragGestures
import com.example.scannix.core.common.AppResult
import com.example.scannix.core.common.FileNameSanitizer
import com.example.scannix.core.database.DocumentEntity
import com.example.scannix.core.database.DocumentType
import com.example.scannix.core.designsystem.InfoBanner
import com.example.scannix.core.designsystem.ScannixEmerald
import com.example.scannix.core.designsystem.ScannixEmeraldSoft
import com.example.scannix.core.designsystem.ScannixProgressDialog
import com.example.scannix.core.storage.FileStorageManager
import com.example.scannix.engine.cv.DocumentEdgeDetector
import com.example.scannix.engine.cv.DocumentQuad
import com.example.scannix.engine.cv.PerspectiveCorrector
import com.example.scannix.engine.cv.Point2D
import com.example.scannix.engine.image.EnhancementPreset
import com.example.scannix.engine.image.ImageEditState
import com.example.scannix.engine.image.ImageProcessingEngine
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.math.hypot
import kotlin.math.min

private data class QuickScanFilter(val preset: EnhancementPreset, val label: String)

private val QUICK_SCAN_FILTERS = listOf(
    QuickScanFilter(EnhancementPreset.ORIGINAL, "Original"),
    QuickScanFilter(EnhancementPreset.COLOR_DOCUMENT, "Magic Color"),
    QuickScanFilter(EnhancementPreset.SHADOW_CLEAN, "Shadow Clean"),
    QuickScanFilter(EnhancementPreset.GRAYSCALE, "Grayscale"),
    QuickScanFilter(EnhancementPreset.BLACK_AND_WHITE, "Adaptive B&W")
)

/**
 * CamScanner-style Smart Crop, Auto-Straighten & Quick Filter screen.
 *
 * - Supports post-capture automatic edge detection & immediate straightening
 *   when [autoStartStraightened] is true (zero live-camera distraction).
 * - Preserves the original uncropped photo so users can re-adjust corners
 *   or change filters non-destructively at any time.
 * - Reusable for both saved library [DocumentEntity] copies and inline camera captures.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PerspectiveCropScreen(
    sourceFile: File?,
    sourceDisplayName: String,
    fileStorage: FileStorageManager,
    saveAsNewDocument: Boolean = true,
    autoStartStraightened: Boolean = false,
    initialQuad: DocumentQuad? = null,
    initialPreset: EnhancementPreset = EnhancementPreset.ORIGINAL,
    onSaveNewDocument: (suspend (DocumentEntity) -> Long)? = null,
    onReplaceTempFile: (suspend (File) -> Unit)? = null,
    onPageProcessed: (suspend (File, DocumentQuad, EnhancementPreset) -> Unit)? = null,
    onRetake: (() -> Unit)? = null,
    onBack: () -> Unit,
    onShowMessage: (String) -> Unit
) {
    val scope = rememberCoroutineScope()
    var sourceBitmap by remember { mutableStateOf<Bitmap?>(null) }
    var warpedBaseBitmap by remember { mutableStateOf<Bitmap?>(null) }
    var displayWarpedBitmap by remember { mutableStateOf<Bitmap?>(null) }

    var isDetecting by remember { mutableStateOf(false) }
    var isFiltering by remember { mutableStateOf(false) }
    var isSaving by remember { mutableStateOf(false) }

    var detectionNote by remember { mutableStateOf<String?>(null) }
    var quad by remember { mutableStateOf(initialQuad ?: DocumentQuad.fullFrame(inset = 0.04f)) }
    var selectedPreset by remember { mutableStateOf(initialPreset) }
    var postRotationDeg by remember { mutableIntStateOf(0) }

    // Drag state: 0..3 = corner index, 4..7 = edge midpoint index (top, right, bottom, left)
    var activeHandleIdx by remember { mutableIntStateOf(-1) }
    var viewSize by remember { mutableStateOf(IntSize.Zero) }
    var showingWarped by remember { mutableStateOf(false) }

    BackHandler {
        if (showingWarped && !autoStartStraightened) {
            showingWarped = false
        } else {
            onBack()
        }
    }

    suspend fun renderFilteredPreview(base: Bitmap, preset: EnhancementPreset, rotationDeg: Int) {
        isFiltering = true
        val rendered = withContext(Dispatchers.Default) {
            val baseState = ImageProcessingEngine.applyPresetDefaults(
                ImageEditState(rotationDegrees = rotationDeg),
                preset
            )
            if (preset == EnhancementPreset.ORIGINAL && rotationDeg % 360 == 0) {
                base.copy(Bitmap.Config.ARGB_8888, false)
            } else {
                ImageProcessingEngine.applyEdits(base, baseState)
            }
        }
        val old = displayWarpedBitmap
        displayWarpedBitmap = rendered
        if (old != null && old !== rendered && !old.isRecycled) old.recycle()
        isFiltering = false
    }

    suspend fun warpAndShowPreview(bmp: Bitmap, targetQuad: DocumentQuad, preset: EnhancementPreset): Boolean {
        val res = withContext(Dispatchers.Default) {
            PerspectiveCorrector.warp(bmp, targetQuad, maxOutputDimension = 1800)
        }
        return when (res) {
            is AppResult.Success -> {
                val oldBase = warpedBaseBitmap
                warpedBaseBitmap = res.data
                if (oldBase != null && oldBase !== res.data && !oldBase.isRecycled) oldBase.recycle()
                showingWarped = true
                renderFilteredPreview(res.data, preset, postRotationDeg)
                true
            }
            is AppResult.Error -> {
                onShowMessage(res.message)
                false
            }
        }
    }

    suspend fun runAutoDetect(bmp: Bitmap, autoStraighten: Boolean) {
        isDetecting = true
        val detected = withContext(Dispatchers.Default) {
            DocumentEdgeDetector.detectFromBitmap(bmp)
        }
        isDetecting = false
        if (detected != null) {
            quad = detected
            val pct = (detected.confidence * 100).toInt()
            if (autoStraighten) {
                detectionNote = "Auto-detected & straightened ($pct%). Tap Adjust to refine corners."
                warpAndShowPreview(bmp, detected, selectedPreset)
            } else {
                detectionNote = "Corners detected ($pct%). Drag any corner or edge to adjust."
            }
        } else {
            quad = DocumentQuad.fullFrame(inset = 0.04f)
            showingWarped = false
            detectionNote = "No clear outer border detected. Drag the 4 corners to frame your document."
        }
    }

    LaunchedEffect(sourceFile?.absolutePath) {
        val file = sourceFile ?: return@LaunchedEffect
        val loaded = ImageProcessingEngine.decodeSampledBitmap(file, maxDimension = 1600)
        if (loaded != null) {
            sourceBitmap?.let { if (!it.isRecycled) it.recycle() }
            sourceBitmap = loaded
            if (initialQuad != null && !autoStartStraightened) {
                quad = initialQuad
                detectionNote = "Drag any corner or edge to refine the crop."
            } else if (initialQuad != null && autoStartStraightened) {
                quad = initialQuad
                detectionNote = "Showing your saved crop. Tap Adjust to refine corners."
                warpAndShowPreview(loaded, initialQuad, selectedPreset)
            } else {
                runAutoDetect(loaded, autoStraighten = autoStartStraightened)
            }
        } else {
            detectionNote = "Unable to decode source image."
        }
    }

    DisposableEffect(Unit) {
        onDispose {
            displayWarpedBitmap?.let { if (!it.isRecycled) it.recycle() }
            warpedBaseBitmap?.let { if (!it.isRecycled) it.recycle() }
            sourceBitmap?.let { if (!it.isRecycled) it.recycle() }
        }
    }

    val isQuadValid = remember(quad) {
        runCatching {
            DocumentQuad.fromUnordered(quad.corners).isValid(
                minArea = 0.015f,
                maxArea = 1.0f,
                minEdge = 0.05f,
                minAngleDeg = 18f,
                maxAngleDeg = 162f
            )
        }.getOrDefault(false)
    }

    fun imageRectInView(): Rect {
        val bmp = sourceBitmap ?: return Rect.Zero
        if (viewSize.width <= 0 || viewSize.height <= 0) return Rect.Zero
        val vw = viewSize.width.toFloat()
        val vh = viewSize.height.toFloat()
        val scale = min(vw / bmp.width.toFloat(), vh / bmp.height.toFloat())
        val dw = bmp.width * scale
        val dh = bmp.height * scale
        val left = (vw - dw) * 0.5f
        val top = (vh - dh) * 0.5f
        return Rect(left, top, left + dw, top + dh)
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        if (showingWarped) "Smart Scan Result" else "Adjust Corners",
                        style = MaterialTheme.typography.titleMedium
                    )
                },
                navigationIcon = {
                    IconButton(
                        onClick = {
                            if (showingWarped && !autoStartStraightened) showingWarped = false else onBack()
                        },
                        modifier = Modifier.testTag("perspective_back_btn")
                    ) {
                        Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Back")
                    }
                },
                actions = {
                    if (showingWarped) {
                        IconButton(
                            enabled = warpedBaseBitmap != null && !isFiltering,
                            onClick = {
                                val nextRot = (postRotationDeg + 90) % 360
                                postRotationDeg = nextRot
                                warpedBaseBitmap?.let { base ->
                                    scope.launch { renderFilteredPreview(base, selectedPreset, nextRot) }
                                }
                            },
                            modifier = Modifier.testTag("perspective_rotate_btn")
                        ) {
                            Icon(Icons.AutoMirrored.Rounded.RotateRight, contentDescription = "Rotate 90 degrees")
                        }
                    } else {
                        IconButton(
                            enabled = sourceBitmap != null && !isDetecting,
                            onClick = { sourceBitmap?.let { scope.launch { runAutoDetect(it, autoStraighten = false) } } },
                            modifier = Modifier.testTag("perspective_autodetect_btn")
                        ) {
                            Icon(Icons.Rounded.AutoAwesome, contentDescription = "Auto-detect corners")
                        }
                        IconButton(
                            onClick = {
                                quad = DocumentQuad.fullFrame(inset = 0.0f)
                                detectionNote = "Corners reset to full frame."
                            },
                            modifier = Modifier.testTag("perspective_reset_btn")
                        ) {
                            Icon(Icons.Rounded.CropFree, contentDescription = "Reset to full frame")
                        }
                    }
                }
            )
        }
    ) { padding ->
        if (sourceFile == null || !sourceFile.exists()) {
            Box(Modifier.fillMaxSize().padding(padding), contentAlignment = Alignment.Center) {
                Text("Source image not found.")
            }
            return@Scaffold
        }

        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .background(MaterialTheme.colorScheme.background)
        ) {
            detectionNote?.let { note ->
                Box(modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp)) {
                    InfoBanner(
                        text = if (isQuadValid || showingWarped) note
                        else "Corners cross or are too close together. Drag them to form a valid rectangle.",
                        containerColor = if (isQuadValid || showingWarped) MaterialTheme.colorScheme.secondaryContainer
                        else MaterialTheme.colorScheme.errorContainer,
                        contentColor = if (isQuadValid || showingWarped) MaterialTheme.colorScheme.onSecondaryContainer
                        else MaterialTheme.colorScheme.onErrorContainer
                    )
                }
            }

            // Main Interactive Canvas (Adjust Corners OR Straightened Preview)
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f)
                    .padding(horizontal = 14.dp, vertical = 8.dp)
                    .background(Color(0xFF0E1512), RoundedCornerShape(18.dp))
                    .onSizeChanged { viewSize = it }
                    .pointerInput(showingWarped, sourceBitmap, viewSize) {
                        if (showingWarped) return@pointerInput
                        detectDragGestures(
                            onDragStart = { startOffset ->
                                val rect = imageRectInView()
                                if (rect.width <= 1f || rect.height <= 1f) return@detectDragGestures
                                val corners = quad.corners.map {
                                    Offset(rect.left + it.x * rect.width, rect.top + it.y * rect.height)
                                }
                                val midpoints = (0..3).map { i ->
                                    val a = corners[i]
                                    val b = corners[(i + 1) % 4]
                                    Offset((a.x + b.x) * 0.5f, (a.y + b.y) * 0.5f)
                                }
                                var bestIdx = -1
                                var bestDist = 72.dp.toPx()
                                corners.forEachIndexed { idx, pt ->
                                    val d = hypot(startOffset.x - pt.x, startOffset.y - pt.y)
                                    if (d < bestDist) {
                                        bestDist = d
                                        bestIdx = idx
                                    }
                                }
                                if (bestIdx < 0) {
                                    midpoints.forEachIndexed { idx, pt ->
                                        val d = hypot(startOffset.x - pt.x, startOffset.y - pt.y)
                                        if (d < 56.dp.toPx()) {
                                            bestDist = d
                                            bestIdx = 4 + idx
                                        }
                                    }
                                }
                                activeHandleIdx = bestIdx
                            },
                            onDragEnd = { activeHandleIdx = -1 },
                            onDragCancel = { activeHandleIdx = -1 },
                            onDrag = { change, dragAmount ->
                                val idx = activeHandleIdx
                                if (idx !in 0..7) return@detectDragGestures
                                change.consume()
                                val rect = imageRectInView()
                                if (rect.width <= 1f || rect.height <= 1f) return@detectDragGestures
                                val list = quad.corners.toMutableList()
                                if (idx in 0..3) {
                                    val nx = ((change.position.x - rect.left) / rect.width).coerceIn(0f, 1f)
                                    val ny = ((change.position.y - rect.top) / rect.height).coerceIn(0f, 1f)
                                    list[idx] = Point2D(nx, ny)
                                } else {
                                    val edgeIdx = idx - 4
                                    val iA = edgeIdx
                                    val iB = (edgeIdx + 1) % 4
                                    val dx = dragAmount.x / rect.width
                                    val dy = dragAmount.y / rect.height
                                    list[iA] = Point2D((list[iA].x + dx).coerceIn(0f, 1f), (list[iA].y + dy).coerceIn(0f, 1f))
                                    list[iB] = Point2D((list[iB].x + dx).coerceIn(0f, 1f), (list[iB].y + dy).coerceIn(0f, 1f))
                                }
                                quad = DocumentQuad(
                                    topLeft = list[0],
                                    topRight = list[1],
                                    bottomRight = list[2],
                                    bottomLeft = list[3],
                                    confidence = quad.confidence
                                )
                            }
                        )
                    },
                contentAlignment = Alignment.Center
            ) {
                val displayBmp = if (showingWarped) displayWarpedBitmap ?: warpedBaseBitmap else sourceBitmap
                when {
                    isDetecting -> Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        CircularProgressIndicator(color = ScannixEmeraldSoft)
                        Spacer(Modifier.height(12.dp))
                        Text(
                            "Detecting corners & straightening…",
                            color = Color.White,
                            style = MaterialTheme.typography.bodyMedium
                        )
                    }
                    displayBmp == null || displayBmp.isRecycled -> CircularProgressIndicator(color = ScannixEmeraldSoft)
                    else -> {
                        Image(
                            bitmap = displayBmp.asImageBitmap(),
                            contentDescription = if (showingWarped) "Straightened document preview" else "Source image for corner adjustment",
                            contentScale = ContentScale.Fit,
                            modifier = Modifier.fillMaxSize()
                        )
                        if (isFiltering) {
                            CircularProgressIndicator(color = ScannixEmeraldSoft)
                        }
                        if (!showingWarped) {
                            val outlineColor = if (isQuadValid) ScannixEmeraldSoft else Color(0xFFF87171)
                            Canvas(modifier = Modifier.fillMaxSize()) {
                                val bmp = sourceBitmap ?: return@Canvas
                                val scale = min(size.width / bmp.width.toFloat(), size.height / bmp.height.toFloat())
                                val dw = bmp.width * scale
                                val dh = bmp.height * scale
                                val left = (size.width - dw) * 0.5f
                                val top = (size.height - dh) * 0.5f
                                val pts = quad.corners.map {
                                    Offset(left + it.x * dw, top + it.y * dh)
                                }

                                val quadPath = Path().apply {
                                    moveTo(pts[0].x, pts[0].y)
                                    lineTo(pts[1].x, pts[1].y)
                                    lineTo(pts[2].x, pts[2].y)
                                    lineTo(pts[3].x, pts[3].y)
                                    close()
                                }

                                // CamScanner-style dimmed cutout outside the detected paper
                                val scrimPath = Path().apply {
                                    fillType = PathFillType.EvenOdd
                                    addRect(Rect(left, top, left + dw, top + dh))
                                    addPath(quadPath)
                                }
                                drawPath(scrimPath, color = Color.Black.copy(alpha = 0.46f))

                                drawPath(
                                    quadPath,
                                    color = outlineColor,
                                    style = Stroke(width = 3.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)
                                )

                                // Edge midpoint pill handles for quick side shifting
                                for (i in 0..3) {
                                    val a = pts[i]
                                    val b = pts[(i + 1) % 4]
                                    val mid = Offset((a.x + b.x) * 0.5f, (a.y + b.y) * 0.5f)
                                    drawCircle(color = Color.White, radius = 6.dp.toPx(), center = mid)
                                    drawCircle(color = outlineColor, radius = 6.dp.toPx(), center = mid, style = Stroke(2.dp.toPx()))
                                }

                                // Draggable corner handles
                                pts.forEachIndexed { idx, p ->
                                    val isActive = idx == activeHandleIdx
                                    val outerR = if (isActive) 18.dp.toPx() else 13.dp.toPx()
                                    drawCircle(color = outlineColor.copy(alpha = 0.28f), radius = outerR + 6.dp.toPx(), center = p)
                                    drawCircle(color = Color.White, radius = outerR, center = p)
                                    drawCircle(color = outlineColor, radius = outerR, center = p, style = Stroke(3.dp.toPx()))
                                    drawCircle(color = outlineColor, radius = 4.dp.toPx(), center = p)
                                }
                            }
                        }
                    }
                }
            }

            // CamScanner-style quick filter strip when viewing straightened result
            if (showingWarped && warpedBaseBitmap != null) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState())
                        .padding(horizontal = 14.dp, vertical = 4.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    QUICK_SCAN_FILTERS.forEach { item ->
                        FilterChip(
                            selected = selectedPreset == item.preset,
                            enabled = !isFiltering && !isSaving,
                            onClick = {
                                if (selectedPreset != item.preset) {
                                    selectedPreset = item.preset
                                    warpedBaseBitmap?.let { base ->
                                        scope.launch { renderFilteredPreview(base, item.preset, postRotationDeg) }
                                    }
                                }
                            },
                            label = { Text(item.label, fontWeight = FontWeight.Medium) },
                            modifier = Modifier.testTag("smart_filter_${item.preset.name.lowercase()}")
                        )
                    }
                }
            }

            // Bottom Action Bar
            Surface(
                color = MaterialTheme.colorScheme.surface,
                tonalElevation = 2.dp,
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 14.dp, vertical = 12.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    if (!showingWarped) {
                        if (onRetake != null) {
                            OutlinedButton(
                                onClick = onRetake,
                                modifier = Modifier.weight(1f).testTag("perspective_retake_btn")
                            ) {
                                Icon(Icons.Rounded.CameraAlt, null, Modifier.size(18.dp))
                                Spacer(Modifier.width(4.dp))
                                Text("Retake")
                            }
                        } else {
                            OutlinedButton(
                                onClick = { quad = DocumentQuad.fullFrame(0f) },
                                modifier = Modifier.weight(1f).testTag("perspective_full_frame_btn")
                            ) {
                                Icon(Icons.Rounded.CropFree, null, Modifier.size(18.dp))
                                Spacer(Modifier.width(4.dp))
                                Text("Full")
                            }
                        }
                        Button(
                            enabled = isQuadValid && sourceBitmap != null && !isDetecting,
                            onClick = {
                                val src = sourceBitmap ?: return@Button
                                scope.launch {
                                    isSaving = true
                                    warpAndShowPreview(src, quad, selectedPreset)
                                    isSaving = false
                                }
                            },
                            colors = ButtonDefaults.buttonColors(containerColor = ScannixEmerald),
                            modifier = Modifier.weight(1.8f).testTag("perspective_preview_btn")
                        ) {
                            Icon(Icons.Rounded.Check, null, tint = Color(0xFF042618), modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Straighten", color = Color(0xFF042618), fontWeight = FontWeight.SemiBold)
                        }
                    } else {
                        if (onRetake != null) {
                            OutlinedButton(
                                onClick = onRetake,
                                modifier = Modifier.testTag("perspective_retake_preview_btn")
                            ) {
                                Icon(Icons.Rounded.CameraAlt, contentDescription = "Retake photo", modifier = Modifier.size(18.dp))
                            }
                        }
                        OutlinedButton(
                            onClick = {
                                showingWarped = false
                                detectionNote = "Drag any corner or edge, then tap Straighten."
                            },
                            modifier = Modifier.weight(1f).testTag("perspective_adjust_btn")
                        ) {
                            Icon(Icons.Rounded.Crop, null, Modifier.size(18.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("Adjust")
                        }
                        Button(
                            enabled = !isSaving && !isFiltering,
                            onClick = {
                                val file = sourceFile
                                val usedQuad = quad
                                val usedPreset = selectedPreset
                                val usedRot = postRotationDeg
                                scope.launch {
                                    isSaving = true
                                    runCatching {
                                        val fullSrc = ImageProcessingEngine.decodeSampledBitmap(file, maxDimension = 2600)
                                            ?: throw IllegalStateException("Unable to read full-resolution image.")
                                        val warpedRes = withContext(Dispatchers.Default) {
                                            PerspectiveCorrector.warp(fullSrc, usedQuad, maxOutputDimension = 2400)
                                        }
                                        fullSrc.recycle()
                                        val warpedBmp = when (warpedRes) {
                                            is AppResult.Success -> warpedRes.data
                                            is AppResult.Error -> throw IllegalStateException(warpedRes.message)
                                        }
                                        val finalBmp = withContext(Dispatchers.Default) {
                                            if (usedPreset == EnhancementPreset.ORIGINAL && usedRot % 360 == 0) {
                                                warpedBmp
                                            } else {
                                                val state = ImageProcessingEngine.applyPresetDefaults(
                                                    ImageEditState(rotationDegrees = usedRot),
                                                    usedPreset
                                                )
                                                ImageProcessingEngine.applyEdits(warpedBmp, state).also {
                                                    if (it !== warpedBmp && !warpedBmp.isRecycled) warpedBmp.recycle()
                                                }
                                            }
                                        }
                                        try {
                                            if (saveAsNewDocument && onSaveNewDocument != null) {
                                                val baseName = FileNameSanitizer.sanitize(sourceDisplayName.substringBeforeLast('.')) + "_cropped"
                                                val outFile = fileStorage.createDocumentFile(baseName, "jpg")
                                                val bytes = ImageProcessingEngine.saveBitmap(finalBmp, outFile, isPng = false, jpegQuality = 94)
                                                val thumb = fileStorage.saveBitmapAsThumbnail(finalBmp, baseName)
                                                onSaveNewDocument(
                                                    DocumentEntity(
                                                        name = outFile.name,
                                                        filePath = outFile.absolutePath,
                                                        thumbnailPath = thumb.absolutePath,
                                                        type = DocumentType.IMAGE,
                                                        mimeType = "image/jpeg",
                                                        sizeBytes = bytes,
                                                        width = finalBmp.width,
                                                        height = finalBmp.height,
                                                        category = "CROPPED"
                                                    )
                                                )
                                            } else {
                                                val outTemp = fileStorage.createTempFile("cropped_page", "jpg")
                                                ImageProcessingEngine.saveBitmap(finalBmp, outTemp, isPng = false, jpegQuality = 94)
                                                when {
                                                    onPageProcessed != null -> onPageProcessed(outTemp, usedQuad, usedPreset)
                                                    onReplaceTempFile != null -> onReplaceTempFile(outTemp)
                                                }
                                            }
                                        } finally {
                                            if (!finalBmp.isRecycled) finalBmp.recycle()
                                        }
                                    }.onSuccess {
                                        isSaving = false
                                        onShowMessage(
                                            if (saveAsNewDocument) "Straightened copy saved (original preserved)."
                                            else "Page straightened and added."
                                        )
                                        onBack()
                                    }.onFailure {
                                        isSaving = false
                                        onShowMessage("Crop failed: ${it.message}")
                                    }
                                }
                            },
                            colors = ButtonDefaults.buttonColors(containerColor = ScannixEmerald),
                            modifier = Modifier.weight(1.6f).testTag("perspective_save_btn")
                        ) {
                            Icon(Icons.Rounded.Save, null, tint = Color(0xFF042618), modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(5.dp))
                            Text(
                                if (saveAsNewDocument) "Save Copy" else "Keep Page",
                                color = Color(0xFF042618),
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                    }
                }
            }
        }
    }

    if (isSaving) {
        ScannixProgressDialog(title = "Applying Smart Scan", message = "Straightening document offline...")
    }
}

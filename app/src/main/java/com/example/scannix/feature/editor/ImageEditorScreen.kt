package com.example.scannix.feature.editor

import android.graphics.Bitmap
import androidx.compose.foundation.BorderStroke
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
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.Redo
import androidx.compose.material.icons.automirrored.rounded.RotateLeft
import androidx.compose.material.icons.automirrored.rounded.RotateRight
import androidx.compose.material.icons.automirrored.rounded.Undo
import androidx.compose.material.icons.rounded.Compare
import androidx.compose.material.icons.rounded.Crop
import androidx.compose.material.icons.rounded.Flip
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Save
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.example.scannix.core.common.FileNameSanitizer
import com.example.scannix.core.database.DocumentEntity
import com.example.scannix.core.database.DocumentType
import com.example.scannix.core.designsystem.ScannixProgressDialog
import com.example.scannix.core.storage.FileStorageManager
import com.example.scannix.engine.image.CropRatio
import com.example.scannix.engine.image.EnhancementPreset
import com.example.scannix.engine.image.ImageEditState
import com.example.scannix.engine.image.ImageProcessingEngine
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ImageEditorScreen(
    document: DocumentEntity?,
    fileStorage: FileStorageManager,
    onSaveNewDocument: suspend (DocumentEntity) -> Long,
    onOpenPerspectiveCrop: ((Long) -> Unit)? = null,
    onBack: () -> Unit,
    onShowMessage: (String) -> Unit
) {
    val scope = rememberCoroutineScope()
    var baseBitmap by remember { mutableStateOf<Bitmap?>(null) }
    var previewBitmap by remember { mutableStateOf<Bitmap?>(null) }
    var showOriginal by remember { mutableStateOf(false) }
    var isSaving by remember { mutableStateOf(false) }
    var activeTab by remember { mutableIntStateOf(0) } // 0=Presets, 1=Adjust, 2=Crop/Transform

    val undoStack = remember { mutableStateListOf<ImageEditState>() }
    val redoStack = remember { mutableStateListOf<ImageEditState>() }
    var editState by remember { mutableStateOf(ImageEditState()) }

    fun pushEdit(next: ImageEditState) {
        if (next == editState) return
        undoStack.add(editState)
        if (undoStack.size > 25) undoStack.removeAt(0)
        redoStack.clear()
        editState = next
    }

    LaunchedEffect(document?.id) {
        val doc = document ?: return@LaunchedEffect
        val loaded = ImageProcessingEngine.decodeSampledBitmap(File(doc.filePath), maxDimension = 1400)
        baseBitmap = loaded
    }

    LaunchedEffect(baseBitmap, editState) {
        val src = baseBitmap ?: return@LaunchedEffect
        val rendered = withContext(Dispatchers.Default) {
            ImageProcessingEngine.applyEdits(src, editState)
        }
        val old = previewBitmap
        previewBitmap = rendered
        if (old != null && old !== baseBitmap && !old.isRecycled) old.recycle()
    }

    DisposableEffect(Unit) {
        onDispose {
            previewBitmap?.let { if (it !== baseBitmap && !it.isRecycled) it.recycle() }
            baseBitmap?.let { if (!it.isRecycled) it.recycle() }
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Image Editor", style = MaterialTheme.typography.titleMedium) },
                navigationIcon = {
                    IconButton(onClick = onBack, modifier = Modifier.testTag("editor_back_btn")) {
                        Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Back")
                    }
                },
                actions = {
                    IconButton(
                        enabled = undoStack.isNotEmpty(),
                        onClick = {
                            if (undoStack.isNotEmpty()) {
                                redoStack.add(editState)
                                editState = undoStack.removeAt(undoStack.lastIndex)
                            }
                        }
                    ) { Icon(Icons.AutoMirrored.Rounded.Undo, contentDescription = "Undo") }
                    IconButton(
                        enabled = redoStack.isNotEmpty(),
                        onClick = {
                            if (redoStack.isNotEmpty()) {
                                undoStack.add(editState)
                                editState = redoStack.removeAt(redoStack.lastIndex)
                            }
                        }
                    ) { Icon(Icons.AutoMirrored.Rounded.Redo, contentDescription = "Redo") }
                    document?.let { doc ->
                        onOpenPerspectiveCrop?.let { openCrop ->
                            IconButton(
                                onClick = { openCrop(doc.id) },
                                modifier = Modifier.testTag("editor_perspective_btn")
                            ) {
                                Icon(Icons.Rounded.Crop, contentDescription = "Perspective crop")
                            }
                        }
                    }
                    IconButton(onClick = {
                        if (editState != ImageEditState()) pushEdit(ImageEditState())
                    }) { Icon(Icons.Rounded.Refresh, contentDescription = "Reset") }
                    IconButton(
                        onClick = { showOriginal = !showOriginal },
                        modifier = Modifier.testTag("editor_compare_btn")
                    ) {
                        Icon(
                            Icons.Rounded.Compare,
                            contentDescription = "Before/After comparison",
                            tint = if (showOriginal) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface
                        )
                    }
                }
            )
        }
    ) { padding ->
        if (document == null) {
            Box(Modifier.fillMaxSize().padding(padding), contentAlignment = Alignment.Center) {
                Text("No image selected.")
            }
            return@Scaffold
        }

        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .background(MaterialTheme.colorScheme.background)
        ) {
            // Preview Area
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f)
                    .padding(16.dp)
                    .clip(RoundedCornerShape(20.dp))
                    .background(MaterialTheme.colorScheme.surfaceVariant),
                contentAlignment = Alignment.Center
            ) {
                val bmp = if (showOriginal) baseBitmap else previewBitmap
                if (bmp != null && !bmp.isRecycled) {
                    Image(
                        bitmap = bmp.asImageBitmap(),
                        contentDescription = if (showOriginal) "Original image" else "Edited preview",
                        contentScale = ContentScale.Fit,
                        modifier = Modifier.fillMaxSize().padding(8.dp)
                    )
                    Surface(
                        shape = RoundedCornerShape(50),
                        color = MaterialTheme.colorScheme.surface.copy(alpha = 0.88f),
                        modifier = Modifier.align(Alignment.TopStart).padding(12.dp)
                    ) {
                        Text(
                            text = if (showOriginal) "ORIGINAL" else editState.preset.label.uppercase(),
                            style = MaterialTheme.typography.labelSmall,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                        )
                    }
                } else {
                    CircularProgressIndicator()
                }
            }

            // Control Tabs
            TabRow(selectedTabIndex = activeTab) {
                Tab(selected = activeTab == 0, onClick = { activeTab = 0 }, text = { Text("Presets") })
                Tab(selected = activeTab == 1, onClick = { activeTab = 1 }, text = { Text("Adjust") })
                Tab(selected = activeTab == 2, onClick = { activeTab = 2 }, text = { Text("Crop") })
            }

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(178.dp)
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 16.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                when (activeTab) {
                    0 -> {
                        Text("Enhancement Presets", style = MaterialTheme.typography.labelMedium)
                        Row(
                            modifier = Modifier.horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            EnhancementPreset.entries.forEach { preset ->
                                FilterChip(
                                    selected = editState.preset == preset,
                                    onClick = { pushEdit(ImageProcessingEngine.applyPresetDefaults(editState, preset)) },
                                    label = { Text(preset.label) }
                                )
                            }
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text("Photo / ID Safe Mode", style = MaterialTheme.typography.labelMedium)
                                Text(
                                    "Prevents aggressive B&W thresholding or harsh paper whitening",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            Switch(
                                checked = editState.preservePhotoSafety,
                                onCheckedChange = { safe ->
                                    pushEdit(editState.copy(preservePhotoSafety = safe))
                                },
                                modifier = Modifier.testTag("editor_photo_safe_switch")
                            )
                        }
                        Text(
                            "Non-destructive editing: your original file is preserved when saving.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    1 -> {
                        EditorSlider("Brightness", editState.brightness, -80f..80f) { v ->
                            editState = editState.copy(brightness = v)
                        }
                        EditorSlider("Contrast", editState.contrast, 0.5f..1.8f) { v ->
                            editState = editState.copy(contrast = v)
                        }
                        EditorSlider("Saturation", editState.saturation, 0f..2f) { v ->
                            editState = editState.copy(saturation = v)
                        }
                        EditorSlider("Sharpness", editState.sharpness, 0f..1f) { v ->
                            editState = editState.copy(sharpness = v)
                        }
                        EditorSlider("Shadow Reduction", editState.shadowReduction, 0f..1f) { v ->
                            editState = editState.copy(shadowReduction = v)
                        }
                        EditorSlider("Background Whiten", editState.backgroundWhiten, 0f..1f) { v ->
                            editState = editState.copy(backgroundWhiten = v)
                        }
                        EditorSlider("Noise Reduction", editState.denoise, 0f..1f) { v ->
                            editState = editState.copy(denoise = v)
                        }
                        if (editState.preset == EnhancementPreset.BLACK_AND_WHITE && !editState.preservePhotoSafety) {
                            EditorSlider("Adaptive B&W Sensitivity", editState.adaptiveBwSensitivity, 0.05f..0.28f) { v ->
                                editState = editState.copy(adaptiveBwSensitivity = v)
                            }
                        }
                    }
                    2 -> {
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Surface(
                                onClick = { pushEdit(editState.copy(rotationDegrees = editState.rotationDegrees - 90)) },
                                shape = RoundedCornerShape(12.dp),
                                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
                            ) {
                                Row(Modifier.padding(horizontal = 12.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                                    Icon(Icons.AutoMirrored.Rounded.RotateLeft, null, Modifier.size(18.dp))
                                    Spacer(Modifier.width(4.dp))
                                    Text("Left", style = MaterialTheme.typography.labelMedium)
                                }
                            }
                            Surface(
                                onClick = { pushEdit(editState.copy(rotationDegrees = editState.rotationDegrees + 90)) },
                                shape = RoundedCornerShape(12.dp),
                                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
                            ) {
                                Row(Modifier.padding(horizontal = 12.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                                    Icon(Icons.AutoMirrored.Rounded.RotateRight, null, Modifier.size(18.dp))
                                    Spacer(Modifier.width(4.dp))
                                    Text("Right", style = MaterialTheme.typography.labelMedium)
                                }
                            }
                            Surface(
                                onClick = { pushEdit(editState.copy(flipHorizontal = !editState.flipHorizontal)) },
                                shape = RoundedCornerShape(12.dp),
                                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
                            ) {
                                Row(Modifier.padding(horizontal = 12.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                                    Icon(Icons.Rounded.Flip, null, Modifier.size(18.dp))
                                    Spacer(Modifier.width(4.dp))
                                    Text("Flip H", style = MaterialTheme.typography.labelMedium)
                                }
                            }
                            Surface(
                                onClick = { pushEdit(editState.copy(flipVertical = !editState.flipVertical)) },
                                shape = RoundedCornerShape(12.dp),
                                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
                            ) {
                                Text("Flip V", style = MaterialTheme.typography.labelMedium, modifier = Modifier.padding(horizontal = 12.dp, vertical = 12.dp))
                            }
                        }
                        Row(
                            modifier = Modifier.horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            CropRatio.entries.forEach { ratio ->
                                FilterChip(
                                    selected = editState.cropRatio == ratio,
                                    onClick = { pushEdit(editState.copy(cropRatio = ratio)) },
                                    label = { Text(ratio.label) }
                                )
                            }
                        }
                        if (editState.cropRatio == CropRatio.FREE) {
                            EditorSlider("Crop Left", editState.customCropLeft, 0f..0.4f) { v ->
                                editState = editState.copy(customCropLeft = v)
                            }
                            EditorSlider("Crop Right", editState.customCropRight, 0.6f..1f) { v ->
                                editState = editState.copy(customCropRight = v)
                            }
                            EditorSlider("Crop Top", editState.customCropTop, 0f..0.4f) { v ->
                                editState = editState.copy(customCropTop = v)
                            }
                            EditorSlider("Crop Bottom", editState.customCropBottom, 0.6f..1f) { v ->
                                editState = editState.copy(customCropBottom = v)
                            }
                        }
                    }
                }
            }

            // Save Bar
            Surface(
                color = MaterialTheme.colorScheme.surface,
                tonalElevation = 2.dp,
                modifier = Modifier.fillMaxWidth()
            ) {
                Button(
                    onClick = {
                        scope.launch {
                            isSaving = true
                            runCatching {
                                val fullSrc = ImageProcessingEngine.decodeSampledBitmap(File(document.filePath), maxDimension = 2600)
                                    ?: throw IllegalStateException("Could not read original image.")
                                val finalBmp = withContext(Dispatchers.Default) {
                                    ImageProcessingEngine.applyEdits(fullSrc, editState)
                                }
                                if (finalBmp !== fullSrc) fullSrc.recycle()
                                val baseName = FileNameSanitizer.sanitize(document.name.substringBeforeLast('.')) + "_edited"
                                val outFile = fileStorage.createDocumentFile(baseName, "jpg")
                                val bytes = ImageProcessingEngine.saveBitmap(finalBmp, outFile, isPng = false, jpegQuality = 93)
                                val thumb = fileStorage.saveBitmapAsThumbnail(finalBmp, baseName)
                                val w = finalBmp.width
                                val h = finalBmp.height
                                finalBmp.recycle()
                                onSaveNewDocument(
                                    DocumentEntity(
                                        name = outFile.name,
                                        filePath = outFile.absolutePath,
                                        thumbnailPath = thumb.absolutePath,
                                        type = DocumentType.IMAGE,
                                        mimeType = "image/jpeg",
                                        sizeBytes = bytes,
                                        width = w,
                                        height = h,
                                        category = "EDITED"
                                    )
                                )
                            }.onSuccess {
                                isSaving = false
                                onShowMessage("Edited copy saved to Scannix library.")
                                onBack()
                            }.onFailure {
                                isSaving = false
                                onShowMessage("Save failed: ${it.message}")
                            }
                        }
                    },
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(16.dp)
                        .testTag("editor_save_btn")
                ) {
                    Icon(Icons.Rounded.Save, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text("Save Edited Copy")
                }
            }
        }
    }

    if (isSaving) {
        ScannixProgressDialog(title = "Applying Edits", message = "Rendering full-resolution copy offline...")
    }
}

@Composable
private fun EditorSlider(
    label: String,
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    onChange: (Float) -> Unit
) {
    Column {
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(label, style = MaterialTheme.typography.labelMedium)
            Text(String.format("%.2f", value), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary)
        }
        Slider(value = value, onValueChange = onChange, valueRange = range)
    }
}

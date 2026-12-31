package com.example.scannix.feature.compression

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.AddPhotoAlternate
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Compare
import androidx.compose.material.icons.rounded.Compress
import androidx.compose.material.icons.rounded.Save
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.Warning
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.example.scannix.core.common.ByteFormatter
import com.example.scannix.core.common.FileNameSanitizer
import com.example.scannix.core.database.DocumentEntity
import com.example.scannix.core.database.DocumentType
import com.example.scannix.core.designsystem.InfoBanner
import com.example.scannix.core.designsystem.MetricPill
import com.example.scannix.core.designsystem.ScannixAmber
import com.example.scannix.core.designsystem.ScannixAmberContainer
import com.example.scannix.core.designsystem.ScannixEmerald
import com.example.scannix.core.designsystem.ScannixProgressDialog
import com.example.scannix.core.storage.FileStorageManager
import com.example.scannix.engine.compression.CompressionConfig
import com.example.scannix.engine.compression.CompressionPreset
import com.example.scannix.engine.compression.CompressionResult
import com.example.scannix.engine.compression.SmartCompressionEngine
import com.example.scannix.engine.image.ImageProcessingEngine
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import java.io.File

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CompressionScreen(
    initialDocument: DocumentEntity?,
    defaultTargetKb: Int,
    fileStorage: FileStorageManager,
    onSaveCompressed: suspend (DocumentEntity) -> Long,
    onBack: () -> Unit,
    onShowMessage: (String) -> Unit
) {
    val scope = rememberCoroutineScope()
    val sources = remember {
        mutableStateListOf<File>().apply {
            initialDocument?.filePath?.let { p ->
                val f = File(p)
                if (f.exists()) add(f)
            }
        }
    }
    var selectedTargetKb by remember { mutableIntStateOf(defaultTargetKb.coerceIn(10, 5120)) }
    var customKbText by remember { mutableStateOf("") }
    var useCustom by remember { mutableStateOf(CompressionPreset.entries.none { it.targetKb == defaultTargetKb }) }
    var isProcessing by remember { mutableStateOf(false) }
    var progress by remember { mutableStateOf(0f) }
    val showOriginalByIdx = remember { mutableStateMapOf<Int, Boolean>() }
    val results = remember { mutableStateListOf<CompressionResult>() }
    var activeJob by remember { mutableStateOf<Job?>(null) }
    var errorMessage by remember { mutableStateOf<String?>(null) }

    fun clearResultTempFiles() {
        results.forEach { res ->
            if (res is CompressionResult.Success) {
                runCatching { res.outputFile.delete() }
            }
        }
        results.clear()
        showOriginalByIdx.clear()
    }

    val picker = rememberLauncherForActivityResult(
        ActivityResultContracts.PickMultipleVisualMedia(maxItems = 20)
    ) { uris ->
        if (uris.isNotEmpty()) {
            scope.launch {
                runCatching {
                    uris.forEach { uri ->
                        val temp = fileStorage.copyUriToTemp(uri, "compress_src", "jpg")
                        sources.add(temp)
                    }
                    results.clear()
                }.onFailure {
                    onShowMessage("Could not load selected images: ${it.message}")
                }
            }
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Smart Compression", style = MaterialTheme.typography.titleMedium) },
                navigationIcon = {
                    IconButton(onClick = onBack, modifier = Modifier.testTag("compress_back_btn")) {
                        Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Back")
                    }
                },
                actions = {
                    IconButton(
                        onClick = {
                            picker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                        },
                        modifier = Modifier.testTag("compress_add_images_btn")
                    ) {
                        Icon(Icons.Rounded.AddPhotoAlternate, contentDescription = "Add images")
                    }
                }
            )
        }
    ) { padding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .background(MaterialTheme.colorScheme.background),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            item {
                InfoBanner(
                    text = "Strict size guarantee: 200 KB means ≤ 204,800 verified bytes on disk. JPEG output preserves orientation and aspect ratio. Originals are never modified.",
                    icon = Icons.Rounded.Compress
                )
            }

            // Target Size Selector
            item {
                Surface(
                    shape = RoundedCornerShape(18.dp),
                    color = MaterialTheme.colorScheme.surface,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text("Target Maximum Size", style = MaterialTheme.typography.titleSmall)
                            Text(
                                text = "≤ ${ByteFormatter.formatExactKb(ByteFormatter.kbToMaxBytes(selectedTargetKb))}",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.primary
                            )
                        }
                        Row(
                            modifier = Modifier.horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            CompressionPreset.entries.forEach { preset ->
                                FilterChip(
                                    selected = !useCustom && selectedTargetKb == preset.targetKb,
                                    onClick = {
                                        useCustom = false
                                        selectedTargetKb = preset.targetKb
                                        results.clear()
                                    },
                                    label = { Text(preset.label) },
                                    modifier = Modifier.testTag("preset_${preset.targetKb}kb")
                                )
                            }
                            FilterChip(
                                selected = useCustom,
                                onClick = { useCustom = true },
                                label = { Text("Custom") },
                                modifier = Modifier.testTag("preset_custom")
                            )
                        }
                        if (useCustom) {
                            OutlinedTextField(
                                value = customKbText,
                                onValueChange = { raw ->
                                    customKbText = raw.filter { it.isDigit() }.take(5)
                                    SmartCompressionEngine.validateCustomTargetKb(customKbText)?.let {
                                        selectedTargetKb = it
                                        results.clear()
                                    }
                                },
                                label = { Text("Custom target (KB, 10–10240)") },
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                                singleLine = true,
                                modifier = Modifier.fillMaxWidth().testTag("custom_kb_input")
                            )
                        }
                    }
                }
            }

            // Source selector / preview
            if (sources.isEmpty()) {
                item {
                    OutlinedButton(
                        onClick = {
                            picker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                        },
                        shape = RoundedCornerShape(16.dp),
                        modifier = Modifier.fillMaxWidth().height(120.dp).testTag("compress_pick_btn")
                    ) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Icon(Icons.Rounded.AddPhotoAlternate, contentDescription = null, modifier = Modifier.size(32.dp))
                            Text("Select 1 or more images to compress")
                        }
                    }
                }
            } else {
                item {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("${sources.size} image(s) queued", style = MaterialTheme.typography.titleSmall)
                        OutlinedButton(onClick = { sources.clear(); clearResultTempFiles() }) {
                            Text("Clear")
                        }
                    }
                }
                item {
                    Button(
                        onClick = {
                            activeJob?.cancel()
                            activeJob = scope.launch {
                                errorMessage = null
                                clearResultTempFiles()
                                isProcessing = true
                                progress = 0f
                                val config = CompressionConfig(targetKb = selectedTargetKb)
                                try {
                                    sources.forEachIndexed { idx, srcFile ->
                                        val tempOut = fileStorage.createTempFile("cmp_${idx}", "jpg")
                                        val res = SmartCompressionEngine.compressToTarget(srcFile, tempOut, config)
                                        results.add(res)
                                        progress = (idx + 1).toFloat() / sources.size
                                    }
                                } catch (_: CancellationException) {
                                    errorMessage = "Compression cancelled. Partial temporary files were cleaned up."
                                } finally {
                                    isProcessing = false
                                    activeJob = null
                                }
                            }
                        },
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier.fillMaxWidth().testTag("compress_run_btn")
                    ) {
                        Icon(Icons.Rounded.Compress, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text("Compress to ≤ $selectedTargetKb KB")
                    }
                }
            }

            errorMessage?.let { msg ->
                item {
                    InfoBanner(
                        text = msg,
                        icon = Icons.Rounded.Warning,
                        containerColor = MaterialTheme.colorScheme.errorContainer,
                        contentColor = MaterialTheme.colorScheme.onErrorContainer
                    )
                }
            }

            // Preview & Results Cards
            if (results.isNotEmpty()) {
                items(results.indices.toList()) { idx ->
                    val res = results[idx]
                    val src = sources.getOrNull(idx)
                    when (res) {
                        is CompressionResult.Success -> {
                            Surface(
                                shape = RoundedCornerShape(18.dp),
                                color = MaterialTheme.colorScheme.surface,
                                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Column(
                                    modifier = Modifier.padding(14.dp),
                                    verticalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.SpaceBetween
                                    ) {
                                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                            Icon(Icons.Rounded.CheckCircle, null, tint = ScannixEmerald, modifier = Modifier.size(20.dp))
                                            Text(
                                                "Verified ≤ ${ByteFormatter.formatBytes(res.targetMaxBytes)}",
                                                style = MaterialTheme.typography.titleSmall,
                                                color = MaterialTheme.colorScheme.primary
                                            )
                                        }
                                        IconButton(onClick = {
                                            showOriginalByIdx[idx] = !(showOriginalByIdx[idx] ?: false)
                                        }) {
                                            Icon(Icons.Rounded.Compare, contentDescription = "Compare original vs compressed")
                                        }
                                    }

                                    val showThisOriginal = showOriginalByIdx[idx] ?: false
                                    Box(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .height(190.dp)
                                            .clip(RoundedCornerShape(14.dp))
                                            .background(MaterialTheme.colorScheme.surfaceVariant),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        val displayFile = if (showThisOriginal && src != null) src else res.outputFile
                                        AsyncImage(
                                            model = displayFile,
                                            contentDescription = if (showThisOriginal) "Original preview" else "Compressed preview",
                                            contentScale = ContentScale.Fit,
                                            modifier = Modifier.fillMaxSize()
                                        )
                                        Surface(
                                            shape = RoundedCornerShape(50),
                                            color = MaterialTheme.colorScheme.surface.copy(alpha = 0.9f),
                                            modifier = Modifier.align(Alignment.TopStart).padding(8.dp)
                                        ) {
                                            Text(
                                                if (showThisOriginal) "ORIGINAL" else "COMPRESSED (Q${res.usedQuality})",
                                                style = MaterialTheme.typography.labelSmall,
                                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                                            )
                                        }
                                    }

                                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                        MetricPill("Original", ByteFormatter.formatBytes(res.originalBytes), Modifier.weight(1f))
                                        MetricPill(
                                            "Final Size",
                                            ByteFormatter.formatBytes(res.actualOutputBytes),
                                            Modifier.weight(1f),
                                            valueColor = MaterialTheme.colorScheme.primary
                                        )
                                        MetricPill("Saved", "${res.reductionPercent}%", Modifier.weight(1f))
                                    }
                                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                        MetricPill(
                                            "Original Dim",
                                            FileNameSanitizer.formatDimensions(res.originalWidth, res.originalHeight),
                                            Modifier.weight(1f)
                                        )
                                        MetricPill(
                                            "Final Dim",
                                            FileNameSanitizer.formatDimensions(res.finalWidth, res.finalHeight),
                                            Modifier.weight(1f)
                                        )
                                    }
                                    if (res.readabilityWarning) {
                                        InfoBanner(
                                            text = "Heavy compression applied (Q${res.usedQuality}). Inspect fine text readability before submitting.",
                                            icon = Icons.Rounded.Warning,
                                            containerColor = ScannixAmberContainer,
                                            contentColor = ScannixAmber
                                        )
                                    }
                                    if (res.pngTransparencyNote) {
                                        InfoBanner(
                                            text = "PNG input was converted to JPEG; transparency was flattened onto white.",
                                            icon = Icons.Rounded.Warning
                                        )
                                    }
                                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                        Button(
                                            onClick = {
                                                scope.launch {
                                                    runCatching {
                                                        val stem = FileNameSanitizer.defaultScanName("Compressed_${selectedTargetKb}KB")
                                                        val saved = fileStorage.copyFileToDocuments(res.outputFile, stem, "jpg")
                                                        val thumb = ImageProcessingEngine.decodeSampledBitmap(saved, 360)?.let { bmp ->
                                                            val t = fileStorage.saveBitmapAsThumbnail(bmp, stem)
                                                            bmp.recycle()
                                                            t
                                                        }
                                                        onSaveCompressed(
                                                            DocumentEntity(
                                                                name = saved.name,
                                                                filePath = saved.absolutePath,
                                                                thumbnailPath = thumb?.absolutePath,
                                                                type = DocumentType.IMAGE,
                                                                mimeType = "image/jpeg",
                                                                sizeBytes = saved.length(),
                                                                width = res.finalWidth,
                                                                height = res.finalHeight,
                                                                category = "COMPRESSED"
                                                            )
                                                        )
                                                    }.onSuccess {
                                                        onShowMessage("Saved (${ByteFormatter.formatExactKb(res.actualOutputBytes)})")
                                                    }.onFailure {
                                                        onShowMessage("Save failed: ${it.message}")
                                                    }
                                                }
                                            },
                                            modifier = Modifier.weight(1f).testTag("compress_save_btn_$idx")
                                        ) {
                                            Icon(Icons.Rounded.Save, null, Modifier.size(16.dp))
                                            Spacer(Modifier.width(6.dp))
                                            Text("Save")
                                        }
                                        OutlinedButton(
                                            onClick = { fileStorage.shareFile(res.outputFile, "image/jpeg") },
                                            modifier = Modifier.weight(1f).testTag("compress_share_btn_$idx")
                                        ) {
                                            Icon(Icons.Rounded.Share, null, Modifier.size(16.dp))
                                            Spacer(Modifier.width(6.dp))
                                            Text("Share")
                                        }
                                    }
                                }
                            }
                        }
                        is CompressionResult.Failure -> {
                            InfoBanner(
                                text = res.message,
                                icon = Icons.Rounded.Warning,
                                containerColor = MaterialTheme.colorScheme.errorContainer,
                                contentColor = MaterialTheme.colorScheme.onErrorContainer
                            )
                        }
                    }
                }
            }
        }
    }

    if (isProcessing) {
        ScannixProgressDialog(
            title = "Optimizing Images",
            message = "Running binary-search quality optimization and byte verification...",
            progress = progress,
            onCancel = { activeJob?.cancel() }
        )
    }
}

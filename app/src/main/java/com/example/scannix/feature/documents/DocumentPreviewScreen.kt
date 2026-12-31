package com.example.scannix.feature.documents

import android.graphics.Bitmap
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Compress
import androidx.compose.material.icons.rounded.Crop
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.FavoriteBorder
import androidx.compose.material.icons.rounded.PictureAsPdf
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.TextFields
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.example.scannix.core.common.AppResult
import com.example.scannix.core.common.ByteFormatter
import com.example.scannix.core.common.DateFormatter
import com.example.scannix.core.common.FileNameSanitizer
import com.example.scannix.core.database.DocumentEntity
import com.example.scannix.core.database.DocumentType
import com.example.scannix.core.designsystem.MetricPill
import com.example.scannix.core.designsystem.ScannixConfirmDialog
import com.example.scannix.core.designsystem.ScannixEmerald
import com.example.scannix.core.storage.FileStorageManager
import com.example.scannix.engine.pdf.PdfToolkitEngine
import kotlinx.coroutines.launch
import java.io.File

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DocumentPreviewScreen(
    document: DocumentEntity?,
    pdfEngine: PdfToolkitEngine,
    fileStorage: FileStorageManager,
    onBack: () -> Unit,
    onToggleFavorite: (DocumentEntity) -> Unit,
    onDelete: (DocumentEntity) -> Unit,
    onOpenEditor: (Long) -> Unit,
    onOpenPerspectiveCrop: (Long) -> Unit,
    onOpenCompress: (Long) -> Unit,
    onOpenOcr: (Long) -> Unit,
    onOpenPdfTools: (Long) -> Unit,
    onShowMessage: (String) -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var showDeleteConfirm by remember { mutableStateOf(false) }

    val exportMime = document?.mimeType ?: "application/octet-stream"
    val exportLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument(exportMime)
    ) { uri ->
        val doc = document ?: return@rememberLauncherForActivityResult
        if (uri != null) {
            scope.launch {
                runCatching {
                    fileStorage.exportToSafUri(File(doc.filePath), uri)
                }.onSuccess { bytes ->
                    onShowMessage("Exported ${ByteFormatter.formatBytes(bytes)} successfully.")
                }.onFailure {
                    onShowMessage("Export failed: ${it.message}")
                }
            }
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        text = document?.name ?: "Preview",
                        maxLines = 1,
                        style = MaterialTheme.typography.titleMedium
                    )
                },
                navigationIcon = {
                    IconButton(onClick = onBack, modifier = Modifier.testTag("preview_back_btn")) {
                        Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Back")
                    }
                },
                actions = {
                    document?.let { doc ->
                        IconButton(onClick = { onToggleFavorite(doc) }) {
                            Icon(
                                if (doc.isFavorite) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder,
                                contentDescription = "Favorite",
                                tint = if (doc.isFavorite) ScannixEmerald else MaterialTheme.colorScheme.onSurface
                            )
                        }
                        IconButton(onClick = {
                            fileStorage.shareFile(File(doc.filePath), doc.mimeType)
                        }) {
                            Icon(Icons.Rounded.Share, contentDescription = "Share")
                        }
                        IconButton(onClick = { showDeleteConfirm = true }) {
                            Icon(Icons.Rounded.Delete, contentDescription = "Delete")
                        }
                    }
                }
            )
        }
    ) { padding ->
        if (document == null) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(padding),
                contentAlignment = Alignment.Center
            ) {
                Text("Document not found.", color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            return@Scaffold
        }

        val file = File(document.filePath)
        var pdfBitmap by remember(document.id) { mutableStateOf<Bitmap?>(null) }
        var pdfError by remember(document.id) { mutableStateOf<String?>(null) }
        var pdfLoading by remember(document.id) { mutableStateOf(false) }
        var pageIndex by remember(document.id) { mutableIntStateOf(0) }

        DisposableEffect(Unit) {
            onDispose { pdfBitmap?.recycle() }
        }

        LaunchedEffect(document.id, pageIndex) {
            if (document.type == DocumentType.PDF) {
                pdfLoading = true
                pdfError = null
                when (val res = pdfEngine.renderPage(file, pageIndex, 1240)) {
                    is AppResult.Success -> {
                        pdfBitmap?.recycle()
                        pdfBitmap = res.data
                    }
                    is AppResult.Error -> pdfError = res.message
                }
                pdfLoading = false
            }
        }

        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .background(MaterialTheme.colorScheme.background),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            item {
                Surface(
                    shape = RoundedCornerShape(20.dp),
                    color = MaterialTheme.colorScheme.surface,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(10.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        if (!file.exists()) {
                            Text(
                                "File missing from local storage.",
                                color = MaterialTheme.colorScheme.error,
                                modifier = Modifier.padding(32.dp)
                            )
                        } else if (document.type == DocumentType.IMAGE) {
                            AsyncImage(
                                model = file,
                                contentDescription = document.name,
                                contentScale = ContentScale.Fit,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(420.dp)
                                    .clip(RoundedCornerShape(14.dp))
                            )
                        } else {
                            Column(
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(10.dp),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                when {
                                    pdfLoading -> CircularProgressIndicator(modifier = Modifier.padding(48.dp))
                                    pdfError != null -> Text(
                                        pdfError ?: "Unable to render PDF",
                                        color = MaterialTheme.colorScheme.error,
                                        modifier = Modifier.padding(24.dp)
                                    )
                                    pdfBitmap != null -> Image(
                                        bitmap = pdfBitmap!!.asImageBitmap(),
                                        contentDescription = "PDF page ${pageIndex + 1}",
                                        contentScale = ContentScale.Fit,
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .height(420.dp)
                                            .clip(RoundedCornerShape(12.dp))
                                    )
                                }
                                if (document.pageCount > 1) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                                    ) {
                                        FilledTonalButton(
                                            enabled = pageIndex > 0,
                                            onClick = { pageIndex-- }
                                        ) { Text("Prev") }
                                        Text(
                                            "Page ${pageIndex + 1} / ${document.pageCount}",
                                            style = MaterialTheme.typography.labelLarge
                                        )
                                        FilledTonalButton(
                                            enabled = pageIndex < document.pageCount - 1,
                                            onClick = { pageIndex++ }
                                        ) { Text("Next") }
                                    }
                                }
                            }
                        }
                    }
                }
            }

            // Metrics Strip
            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    MetricPill("File Size", ByteFormatter.formatBytes(document.sizeBytes), Modifier.weight(1f))
                    MetricPill(
                        label = if (document.type == DocumentType.PDF) "Pages" else "Dimensions",
                        value = if (document.type == DocumentType.PDF) "${document.pageCount}"
                        else if (document.width > 0) FileNameSanitizer.formatDimensions(document.width, document.height)
                        else "Image",
                        modifier = Modifier.weight(1f)
                    )
                    MetricPill("Modified", DateFormatter.formatShort(document.updatedAt), Modifier.weight(1f))
                }
            }

            // Action Buttons
            item {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    if (document.type == DocumentType.IMAGE) {
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            FilledTonalButton(
                                onClick = { onOpenEditor(document.id) },
                                modifier = Modifier.weight(1f).testTag("preview_edit_btn")
                            ) {
                                Icon(Icons.Rounded.Edit, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("Edit")
                            }
                            FilledTonalButton(
                                onClick = { onOpenCompress(document.id) },
                                modifier = Modifier.weight(1f).testTag("preview_compress_btn")
                            ) {
                                Icon(Icons.Rounded.Compress, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("Compress")
                            }
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            FilledTonalButton(
                                onClick = { onOpenPerspectiveCrop(document.id) },
                                modifier = Modifier.fillMaxWidth().testTag("preview_crop_btn")
                            ) {
                                Icon(Icons.Rounded.Crop, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("Perspective Crop / Deskew")
                            }
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            FilledTonalButton(
                                onClick = { onOpenOcr(document.id) },
                                modifier = Modifier.weight(1f).testTag("preview_ocr_btn")
                            ) {
                                Icon(Icons.Rounded.TextFields, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("OCR Text")
                            }
                            FilledTonalButton(
                                onClick = {
                                    val ext = if (document.mimeType.contains("png")) "png" else "jpg"
                                    exportLauncher.launch(FileNameSanitizer.ensureExtension(document.name, ext))
                                },
                                modifier = Modifier.weight(1f).testTag("preview_export_btn")
                            ) {
                                Icon(Icons.Rounded.Download, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("Export")
                            }
                        }
                    } else {
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            FilledTonalButton(
                                onClick = { onOpenPdfTools(document.id) },
                                modifier = Modifier.weight(1f)
                            ) {
                                Icon(Icons.Rounded.PictureAsPdf, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("PDF Tools")
                            }
                            FilledTonalButton(
                                onClick = {
                                    exportLauncher.launch(FileNameSanitizer.ensureExtension(document.name, "pdf"))
                                },
                                modifier = Modifier.weight(1f)
                            ) {
                                Icon(Icons.Rounded.Download, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("Export PDF")
                            }
                        }
                    }
                }
            }

            if (!document.ocrText.isNullOrBlank()) {
                item {
                    Surface(
                        shape = RoundedCornerShape(16.dp),
                        color = MaterialTheme.colorScheme.surface,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.padding(14.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Text("Saved OCR Text", style = MaterialTheme.typography.titleSmall)
                            Text(
                                text = document.ocrText,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            }
        }
    }

    if (showDeleteConfirm && document != null) {
        ScannixConfirmDialog(
            title = "Delete Document?",
            message = "\"${document.name}\" will be removed from local storage.",
            confirmLabel = "Delete",
            isDestructive = true,
            onConfirm = {
                showDeleteConfirm = false
                onDelete(document)
                onBack()
            },
            onDismiss = { showDeleteConfirm = false }
        )
    }
}

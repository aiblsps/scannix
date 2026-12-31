package com.example.scannix.feature.pdf

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.RotateRight
import androidx.compose.material.icons.rounded.AddPhotoAlternate
import androidx.compose.material.icons.rounded.ArrowDownward
import androidx.compose.material.icons.rounded.ArrowUpward
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.PictureAsPdf
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.example.scannix.core.common.AppResult
import com.example.scannix.core.common.ByteFormatter
import com.example.scannix.core.common.FileNameSanitizer
import com.example.scannix.core.database.DocumentEntity
import com.example.scannix.core.database.DocumentType
import com.example.scannix.core.designsystem.ScannixProgressDialog
import com.example.scannix.core.settings.PdfOrientationPref
import com.example.scannix.core.settings.PdfPageSizePref
import com.example.scannix.core.storage.FileStorageManager
import com.example.scannix.engine.pdf.PdfCreateConfig
import com.example.scannix.engine.pdf.PdfCreatePage
import com.example.scannix.engine.pdf.PdfImageQuality
import com.example.scannix.engine.pdf.PdfOrientation
import com.example.scannix.engine.pdf.PdfPageSize
import com.example.scannix.engine.pdf.PdfToolkitEngine
import kotlinx.coroutines.launch
import java.io.File

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PdfCreatorScreen(
    defaultSize: PdfPageSizePref,
    defaultOrientation: PdfOrientationPref,
    pdfEngine: PdfToolkitEngine,
    fileStorage: FileStorageManager,
    onSaveDocument: suspend (DocumentEntity) -> Long,
    onOpenPreview: (Long) -> Unit,
    onBack: () -> Unit,
    onShowMessage: (String) -> Unit
) {
    val scope = rememberCoroutineScope()
    val pages = remember { mutableStateListOf<PdfCreatePage>() }
    var fileName by remember { mutableStateOf(FileNameSanitizer.defaultScanName("Scannix_PDF")) }
    var pageSize by remember {
        mutableStateOf(
            when (defaultSize) {
                PdfPageSizePref.A4 -> PdfPageSize.A4
                PdfPageSizePref.LETTER -> PdfPageSize.LETTER
                PdfPageSizePref.ORIGINAL -> PdfPageSize.ORIGINAL
            }
        )
    }
    var orientation by remember {
        mutableStateOf(
            if (defaultOrientation == PdfOrientationPref.LANDSCAPE) PdfOrientation.LANDSCAPE else PdfOrientation.PORTRAIT
        )
    }
    var marginPt by remember { mutableFloatStateOf(20f) }
    var imageQuality by remember { mutableStateOf(PdfImageQuality.OPTIMIZED) }
    var isBuilding by remember { mutableStateOf(false) }
    var progress by remember { mutableStateOf(0f) }

    val picker = rememberLauncherForActivityResult(
        ActivityResultContracts.PickMultipleVisualMedia(maxItems = 30)
    ) { uris ->
        if (uris.isNotEmpty()) {
            scope.launch {
                runCatching {
                    uris.forEach { uri ->
                        val temp = fileStorage.copyUriToTemp(uri, "pdf_page", "jpg")
                        pages.add(PdfCreatePage(temp))
                    }
                }.onFailure {
                    onShowMessage("Failed to import images: ${it.message}")
                }
            }
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Create PDF", style = MaterialTheme.typography.titleMedium) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Back")
                    }
                },
                actions = {
                    IconButton(
                        onClick = {
                            picker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                        },
                        modifier = Modifier.testTag("pdf_add_pages_btn")
                    ) {
                        Icon(Icons.Rounded.AddPhotoAlternate, contentDescription = "Add pages")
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
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            item {
                OutlinedTextField(
                    value = fileName,
                    onValueChange = { fileName = it },
                    label = { Text("PDF File Name") },
                    singleLine = true,
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.fillMaxWidth().testTag("pdf_filename_input")
                )
            }

            item {
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = MaterialTheme.colorScheme.surface,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("Page Size", style = MaterialTheme.typography.titleSmall)
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            PdfPageSize.entries.forEach { sz ->
                                FilterChip(
                                    selected = pageSize == sz,
                                    onClick = { pageSize = sz },
                                    label = { Text(sz.label) }
                                )
                            }
                        }
                        if (pageSize != PdfPageSize.ORIGINAL) {
                            Text("Orientation", style = MaterialTheme.typography.titleSmall)
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                PdfOrientation.entries.forEach { o ->
                                    FilterChip(
                                        selected = orientation == o,
                                        onClick = { orientation = o },
                                        label = { Text(o.label) }
                                    )
                                }
                            }
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                Text("Margins", style = MaterialTheme.typography.labelMedium)
                                Text("${marginPt.toInt()} pt", style = MaterialTheme.typography.labelSmall)
                            }
                            Slider(value = marginPt, onValueChange = { marginPt = it }, valueRange = 0f..72f)
                        }
                        Text("Image Quality", style = MaterialTheme.typography.titleSmall)
                        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            PdfImageQuality.entries.forEach { q ->
                                FilterChip(
                                    selected = imageQuality == q,
                                    onClick = { imageQuality = q },
                                    label = { Text(q.label) }
                                )
                            }
                        }
                    }
                }
            }

            item {
                OutlinedButton(
                    onClick = {
                        picker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                    },
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.fillMaxWidth().testTag("pdf_import_images_btn")
                ) {
                    Icon(Icons.Rounded.AddPhotoAlternate, null, Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text("Add Images (${pages.size} selected)")
                }
            }

            itemsIndexed(pages) { index, page ->
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = MaterialTheme.colorScheme.surface,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier.padding(10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        AsyncImage(
                            model = page.file,
                            contentDescription = "Page ${index + 1}",
                            contentScale = ContentScale.Crop,
                            modifier = Modifier
                                .size(54.dp)
                                .clip(RoundedCornerShape(10.dp))
                                .rotate(page.rotationDegrees.toFloat())
                        )
                        Spacer(Modifier.width(12.dp))
                        Column(Modifier.weight(1f)) {
                            Text("Page ${index + 1}", style = MaterialTheme.typography.titleSmall)
                            Text(ByteFormatter.formatBytes(page.file.length()), style = MaterialTheme.typography.bodySmall)
                        }
                        IconButton(onClick = {
                            pages[index] = page.copy(rotationDegrees = (page.rotationDegrees + 90) % 360)
                        }) { Icon(Icons.AutoMirrored.Rounded.RotateRight, contentDescription = "Rotate page") }
                        IconButton(enabled = index > 0, onClick = {
                            val item = pages.removeAt(index)
                            pages.add(index - 1, item)
                        }) { Icon(Icons.Rounded.ArrowUpward, contentDescription = "Move up") }
                        IconButton(enabled = index < pages.lastIndex, onClick = {
                            val item = pages.removeAt(index)
                            pages.add(index + 1, item)
                        }) { Icon(Icons.Rounded.ArrowDownward, contentDescription = "Move down") }
                        IconButton(onClick = { pages.removeAt(index) }) {
                            Icon(Icons.Rounded.Delete, contentDescription = "Remove page", tint = MaterialTheme.colorScheme.error)
                        }
                    }
                }
            }

            if (pages.isNotEmpty()) {
                item {
                    Button(
                        onClick = {
                            scope.launch {
                                isBuilding = true
                                progress = 0f
                                val outFile = fileStorage.createDocumentFile(fileName, "pdf")
                                val res = pdfEngine.createPdfFromImages(
                                    pages = pages.toList(),
                                    outputFile = outFile,
                                    config = PdfCreateConfig(
                                        pageSize = pageSize,
                                        orientation = orientation,
                                        marginPt = marginPt.toInt(),
                                        quality = imageQuality
                                    ),
                                    onProgress = { progress = it }
                                )
                                when (res) {
                                    is AppResult.Success -> {
                                        val thumbRes = pdfEngine.renderPage(outFile, 0, 360)
                                        val thumbPath = if (thumbRes is AppResult.Success) {
                                            val t = fileStorage.saveBitmapAsThumbnail(thumbRes.data, outFile.nameWithoutExtension)
                                            thumbRes.data.recycle()
                                            t.absolutePath
                                        } else null
                                        val docId = onSaveDocument(
                                            DocumentEntity(
                                                name = outFile.name,
                                                filePath = outFile.absolutePath,
                                                thumbnailPath = thumbPath,
                                                type = DocumentType.PDF,
                                                mimeType = "application/pdf",
                                                sizeBytes = outFile.length(),
                                                pageCount = pages.size,
                                                category = "PDF"
                                            )
                                        )
                                        isBuilding = false
                                        onShowMessage("PDF saved (${ByteFormatter.formatBytes(outFile.length())})")
                                        onOpenPreview(docId)
                                    }
                                    is AppResult.Error -> {
                                        isBuilding = false
                                        onShowMessage(res.message)
                                    }
                                }
                            }
                        },
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier.fillMaxWidth().testTag("pdf_generate_btn")
                    ) {
                        Icon(Icons.Rounded.PictureAsPdf, null, Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text("Generate PDF (${pages.size} pages)")
                    }
                }
            }
        }
    }

    if (isBuilding) {
        ScannixProgressDialog(
            title = "Generating PDF",
            message = "Rendering pages cleanly offline...",
            progress = progress
        )
    }
}

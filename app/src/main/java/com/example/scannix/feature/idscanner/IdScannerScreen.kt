package com.example.scannix.feature.idscanner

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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.AddPhotoAlternate
import androidx.compose.material.icons.rounded.Badge
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.PictureAsPdf
import androidx.compose.material3.Button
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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.example.scannix.core.common.AppResult
import com.example.scannix.core.common.FileNameSanitizer
import com.example.scannix.core.database.DocumentEntity
import com.example.scannix.core.database.DocumentType
import com.example.scannix.core.designsystem.InfoBanner
import com.example.scannix.core.designsystem.ScannixProgressDialog
import com.example.scannix.core.storage.FileStorageManager
import com.example.scannix.engine.image.ImageProcessingEngine
import com.example.scannix.engine.pdf.PdfCreateConfig
import com.example.scannix.engine.pdf.PdfCreatePage
import com.example.scannix.engine.pdf.PdfPageSize
import com.example.scannix.engine.pdf.PdfToolkitEngine
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

enum class IdPreset(val label: String, val ratioHint: String) {
    NID("National ID Card", "85.6 × 54 mm"),
    PASSPORT("Passport", "125 × 88 mm"),
    DRIVING_LICENCE("Driving Licence", "85.6 × 54 mm"),
    STUDENT_ID("Student ID", "85.6 × 54 mm"),
    BUSINESS_CARD("Business Card", "90 × 50 mm"),
    A4_DOC("A4 Document", "210 × 297 mm"),
    CUSTOM("Custom Document", "Original Ratio")
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun IdScannerScreen(
    fileStorage: FileStorageManager,
    pdfEngine: PdfToolkitEngine,
    onSaveDocument: suspend (DocumentEntity) -> Long,
    onOpenPreview: (Long) -> Unit,
    onBack: () -> Unit,
    onShowMessage: (String) -> Unit
) {
    val scope = rememberCoroutineScope()
    var selectedPreset by remember { mutableStateOf(IdPreset.NID) }
    var frontFile by remember { mutableStateOf<File?>(null) }
    var backFile by remember { mutableStateOf<File?>(null) }
    var pickingFront by remember { mutableStateOf(true) }
    var isExporting by remember { mutableStateOf(false) }

    val picker = rememberLauncherForActivityResult(
        ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        if (uri != null) {
            scope.launch {
                runCatching {
                    fileStorage.copyUriToTemp(uri, if (pickingFront) "id_front" else "id_back", "jpg")
                }.onSuccess { temp ->
                    if (pickingFront) frontFile = temp else backFile = temp
                }.onFailure {
                    onShowMessage("Failed to load image: ${it.message}")
                }
            }
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("ID Card & Presets", style = MaterialTheme.typography.titleMedium) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Back")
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
                    text = "Arranges your genuine front and back document photos neatly onto a single printable A4 sheet. Scannix never modifies or recreates official ID details.",
                    icon = Icons.Rounded.Badge
                )
            }

            item {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Document Preset", style = MaterialTheme.typography.titleSmall)
                    Row(
                        modifier = Modifier.horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        IdPreset.entries.forEach { preset ->
                            FilterChip(
                                selected = selectedPreset == preset,
                                onClick = { selectedPreset = preset },
                                label = { Text(preset.label) }
                            )
                        }
                    }
                    Text(
                        "Ratio guide: ${selectedPreset.ratioHint}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            item {
                IdSideCard(
                    title = "Front Side",
                    file = frontFile,
                    onPick = {
                        pickingFront = true
                        picker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                    },
                    testTag = "id_pick_front_btn"
                )
            }

            item {
                IdSideCard(
                    title = "Back Side",
                    file = backFile,
                    onPick = {
                        pickingFront = false
                        picker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                    },
                    testTag = "id_pick_back_btn"
                )
            }

            if (frontFile != null || backFile != null) {
                item {
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Button(
                            onClick = {
                                scope.launch {
                                    isExporting = true
                                    runCatching {
                                        val fBmp = frontFile?.let { ImageProcessingEngine.decodeSampledBitmap(it, 1600) }
                                        val bBmp = backFile?.let { ImageProcessingEngine.decodeSampledBitmap(it, 1600) }
                                        val sheet = withContext(Dispatchers.Default) {
                                            ImageProcessingEngine.composeIdCardSheet(fBmp, bBmp)
                                        }
                                        fBmp?.recycle()
                                        bBmp?.recycle()
                                        val stem = FileNameSanitizer.defaultScanName(selectedPreset.name)
                                        val outFile = fileStorage.createDocumentFile(stem, "jpg")
                                        val bytes = ImageProcessingEngine.saveBitmap(sheet, outFile, isPng = false, jpegQuality = 93)
                                        val thumb = fileStorage.saveBitmapAsThumbnail(sheet, stem)
                                        val w = sheet.width
                                        val h = sheet.height
                                        sheet.recycle()
                                        onSaveDocument(
                                            DocumentEntity(
                                                name = outFile.name,
                                                filePath = outFile.absolutePath,
                                                thumbnailPath = thumb.absolutePath,
                                                type = DocumentType.IMAGE,
                                                mimeType = "image/jpeg",
                                                sizeBytes = bytes,
                                                width = w,
                                                height = h,
                                                category = "ID_CARD"
                                            )
                                        )
                                    }.onSuccess { id ->
                                        isExporting = false
                                        onShowMessage("Saved ID sheet JPEG.")
                                        onOpenPreview(id)
                                    }.onFailure {
                                        isExporting = false
                                        onShowMessage("Export failed: ${it.message}")
                                    }
                                }
                            },
                            modifier = Modifier.weight(1f).testTag("id_export_jpg_btn")
                        ) {
                            Icon(Icons.Rounded.Image, null, Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Export JPEG")
                        }

                        OutlinedButton(
                            onClick = {
                                scope.launch {
                                    isExporting = true
                                    runCatching {
                                        val fBmp = frontFile?.let { ImageProcessingEngine.decodeSampledBitmap(it, 1600) }
                                        val bBmp = backFile?.let { ImageProcessingEngine.decodeSampledBitmap(it, 1600) }
                                        val sheet = withContext(Dispatchers.Default) {
                                            ImageProcessingEngine.composeIdCardSheet(fBmp, bBmp)
                                        }
                                        fBmp?.recycle()
                                        bBmp?.recycle()
                                        val tmpImg = fileStorage.createTempFile("id_sheet", "jpg")
                                        ImageProcessingEngine.saveBitmap(sheet, tmpImg, isPng = false, jpegQuality = 93)
                                        val thumb = fileStorage.saveBitmapAsThumbnail(sheet, "id_pdf")
                                        sheet.recycle()
                                        val stem = FileNameSanitizer.defaultScanName("${selectedPreset.name}_Sheet")
                                        val pdfOut = fileStorage.createDocumentFile(stem, "pdf")
                                        val res = pdfEngine.createPdfFromImages(
                                            pages = listOf(PdfCreatePage(tmpImg)),
                                            outputFile = pdfOut,
                                            config = PdfCreateConfig(pageSize = PdfPageSize.A4, marginPt = 0)
                                        )
                                        tmpImg.delete()
                                        if (res is AppResult.Error) throw IllegalStateException(res.message)
                                        onSaveDocument(
                                            DocumentEntity(
                                                name = pdfOut.name,
                                                filePath = pdfOut.absolutePath,
                                                thumbnailPath = thumb.absolutePath,
                                                type = DocumentType.PDF,
                                                mimeType = "application/pdf",
                                                sizeBytes = pdfOut.length(),
                                                pageCount = 1,
                                                category = "ID_CARD"
                                            )
                                        )
                                    }.onSuccess { id ->
                                        isExporting = false
                                        onShowMessage("Saved printable ID PDF.")
                                        onOpenPreview(id)
                                    }.onFailure {
                                        isExporting = false
                                        onShowMessage("PDF export failed: ${it.message}")
                                    }
                                }
                            },
                            modifier = Modifier.weight(1f).testTag("id_export_pdf_btn")
                        ) {
                            Icon(Icons.Rounded.PictureAsPdf, null, Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Export PDF")
                        }
                    }
                }
            }
        }
    }

    if (isExporting) {
        ScannixProgressDialog(title = "Arranging Sheet", message = "Composing front & back onto printable A4...")
    }
}

@Composable
private fun IdSideCard(
    title: String,
    file: File?,
    onPick: () -> Unit,
    testTag: String
) {
    Surface(
        onClick = onPick,
        shape = RoundedCornerShape(18.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        modifier = Modifier.fillMaxWidth().testTag(testTag)
    ) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(title, style = MaterialTheme.typography.titleSmall)
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(140.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(MaterialTheme.colorScheme.surfaceVariant),
                contentAlignment = Alignment.Center
            ) {
                if (file != null && file.exists()) {
                    AsyncImage(
                        model = file,
                        contentDescription = title,
                        contentScale = ContentScale.Fit,
                        modifier = Modifier.fillMaxSize()
                    )
                } else {
                    Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Icon(Icons.Rounded.AddPhotoAlternate, null, modifier = Modifier.size(28.dp), tint = MaterialTheme.colorScheme.primary)
                        Text("Tap to select $title image", style = MaterialTheme.typography.bodySmall)
                    }
                }
            }
        }
    }
}

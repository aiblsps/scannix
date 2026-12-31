package com.example.scannix.feature.pdf

import androidx.activity.compose.rememberLauncherForActivityResult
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
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.ArrowDownward
import androidx.compose.material.icons.rounded.ArrowUpward
import androidx.compose.material.icons.rounded.ContentCopy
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
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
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
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.example.scannix.core.common.AppResult
import com.example.scannix.core.common.ByteFormatter
import com.example.scannix.core.common.DateFormatter
import com.example.scannix.core.common.FileNameSanitizer
import com.example.scannix.core.database.DocumentEntity
import com.example.scannix.core.database.DocumentType
import com.example.scannix.core.designsystem.InfoBanner
import com.example.scannix.core.designsystem.MetricPill
import com.example.scannix.core.designsystem.ScannixProgressDialog
import com.example.scannix.core.storage.FileStorageManager
import com.example.scannix.engine.image.ImageProcessingEngine
import com.example.scannix.engine.pdf.PdfInfoData
import com.example.scannix.engine.pdf.PdfToolkitEngine
import kotlinx.coroutines.launch
import java.io.File

private enum class PdfToolTab(val key: String, val label: String) {
    MERGE("merge", "Merge"),
    SPLIT("split", "Split"),
    ROTATE("rotate", "Rotate"),
    PAGES("pages", "Pages"),
    TO_IMAGES("to_images", "To Images"),
    COMPRESS("compress", "Optimize"),
    INFO("info", "Info")
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PdfToolkitScreen(
    initialTool: String,
    initialDocument: DocumentEntity? = null,
    pdfEngine: PdfToolkitEngine,
    fileStorage: FileStorageManager,
    onSaveDocument: suspend (DocumentEntity) -> Long,
    onBack: () -> Unit,
    onShowMessage: (String) -> Unit
) {
    val scope = rememberCoroutineScope()
    var activeTab by remember {
        mutableStateOf(PdfToolTab.entries.find { it.key == initialTool } ?: PdfToolTab.MERGE)
    }
    val selectedPdfs = remember { mutableStateListOf<File>() }
    var splitRangeText by remember { mutableStateOf("1") }
    var rotateDegrees by remember { mutableIntStateOf(90) }
    var exportAsPng by remember { mutableStateOf(false) }
    var exportWidthPx by remember { mutableIntStateOf(1400) }
    var optimizeQuality by remember { mutableIntStateOf(62) }
    var pdfInfo by remember { mutableStateOf<PdfInfoData?>(null) }
    val pageOrder = remember { mutableStateListOf<Int>() }
    var isWorking by remember { mutableStateOf(false) }
    var statusNote by remember { mutableStateOf<String?>(null) }

    suspend fun refreshPrimaryInfo() {
        val primary = selectedPdfs.firstOrNull()
        if (primary == null) {
            pdfInfo = null
            pageOrder.clear()
            return
        }
        val infoRes = pdfEngine.readPdfInfo(primary)
        if (infoRes is AppResult.Success) {
            pdfInfo = infoRes.data
            pageOrder.clear()
            pageOrder.addAll(0 until infoRes.data.pageCount)
        } else if (infoRes is AppResult.Error) {
            pdfInfo = null
            pageOrder.clear()
            statusNote = infoRes.message
        }
    }

    LaunchedEffect(initialDocument?.id) {
        val doc = initialDocument ?: return@LaunchedEffect
        if (doc.type == DocumentType.PDF && selectedPdfs.isEmpty()) {
            val f = File(doc.filePath)
            if (f.exists()) {
                selectedPdfs.add(f)
                refreshPrimaryInfo()
            }
        }
    }

    val multiPdfPicker = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenMultipleDocuments()
    ) { uris ->
        if (uris.isNotEmpty()) {
            scope.launch {
                runCatching {
                    uris.forEach { uri ->
                        val temp = fileStorage.copyUriToTemp(uri, "pdf_in", "pdf")
                        selectedPdfs.add(temp)
                    }
                    if (selectedPdfs.isNotEmpty()) {
                        val infoRes = pdfEngine.readPdfInfo(selectedPdfs.first())
                        if (infoRes is AppResult.Success) {
                            pdfInfo = infoRes.data
                            pageOrder.clear()
                            pageOrder.addAll(0 until infoRes.data.pageCount)
                        }
                    }
                }.onFailure {
                    onShowMessage("Failed to load PDF: ${it.message}")
                }
            }
        }
    }

    suspend fun registerSavedPdf(file: File, category: String) {
        val infoRes = pdfEngine.readPdfInfo(file)
        val pages = if (infoRes is AppResult.Success) infoRes.data.pageCount else 1
        val thumbRes = pdfEngine.renderPage(file, 0, 360)
        val thumbPath = if (thumbRes is AppResult.Success) {
            val t = fileStorage.saveBitmapAsThumbnail(thumbRes.data, file.nameWithoutExtension)
            thumbRes.data.recycle()
            t.absolutePath
        } else null
        onSaveDocument(
            DocumentEntity(
                name = file.name,
                filePath = file.absolutePath,
                thumbnailPath = thumbPath,
                type = DocumentType.PDF,
                mimeType = "application/pdf",
                sizeBytes = file.length(),
                pageCount = pages,
                category = category
            )
        )
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("PDF Toolkit", style = MaterialTheme.typography.titleMedium) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Back")
                    }
                },
                actions = {
                    IconButton(
                        onClick = { multiPdfPicker.launch(arrayOf("application/pdf")) },
                        modifier = Modifier.testTag("pdf_toolkit_pick_btn")
                    ) {
                        Icon(Icons.Rounded.Add, contentDescription = "Pick PDFs")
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
            // Tool Tabs
            item {
                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    PdfToolTab.entries.forEach { tab ->
                        FilterChip(
                            selected = activeTab == tab,
                            onClick = {
                                activeTab = tab
                                statusNote = null
                            },
                            label = { Text(tab.label) },
                            modifier = Modifier.testTag("pdf_tab_${tab.key}")
                        )
                    }
                }
            }

            // Picker button
            item {
                OutlinedButton(
                    onClick = { multiPdfPicker.launch(arrayOf("application/pdf")) },
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.fillMaxWidth().testTag("pdf_select_file_btn")
                ) {
                    Icon(Icons.Rounded.PictureAsPdf, null, Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text(
                        if (selectedPdfs.isEmpty()) "Select PDF file(s)"
                        else "${selectedPdfs.size} PDF(s) loaded — Add more"
                    )
                }
            }

            itemsIndexed(selectedPdfs) { idx, file ->
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = MaterialTheme.colorScheme.surface,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Rounded.PictureAsPdf, null, tint = MaterialTheme.colorScheme.error)
                        Spacer(Modifier.width(10.dp))
                        Column(Modifier.weight(1f)) {
                            Text(file.name, style = MaterialTheme.typography.titleSmall, maxLines = 1)
                            Text(ByteFormatter.formatBytes(file.length()), style = MaterialTheme.typography.bodySmall)
                        }
                        if (activeTab == PdfToolTab.MERGE) {
                            IconButton(enabled = idx > 0, onClick = {
                                val f = selectedPdfs.removeAt(idx)
                                selectedPdfs.add(idx - 1, f)
                            }) { Icon(Icons.Rounded.ArrowUpward, "Move up") }
                            IconButton(enabled = idx < selectedPdfs.lastIndex, onClick = {
                                val f = selectedPdfs.removeAt(idx)
                                selectedPdfs.add(idx + 1, f)
                            }) { Icon(Icons.Rounded.ArrowDownward, "Move down") }
                        }
                        IconButton(onClick = {
                            val wasFirst = idx == 0
                            selectedPdfs.removeAt(idx)
                            if (wasFirst || selectedPdfs.isEmpty()) {
                                scope.launch { refreshPrimaryInfo() }
                            }
                        }) { Icon(Icons.Rounded.Delete, "Remove") }
                    }
                }
            }

            statusNote?.let { note ->
                item { InfoBanner(text = note) }
            }

            if (selectedPdfs.isNotEmpty()) {
                when (activeTab) {
                    PdfToolTab.MERGE -> item {
                        Button(
                            enabled = selectedPdfs.size >= 2,
                            onClick = {
                                scope.launch {
                                    isWorking = true
                                    val out = fileStorage.createDocumentFile(FileNameSanitizer.defaultScanName("Merged"), "pdf")
                                    when (val res = pdfEngine.mergePdfs(selectedPdfs.toList(), out)) {
                                        is AppResult.Success -> {
                                            registerSavedPdf(res.data, "MERGED")
                                            statusNote = "Merged PDF saved (${ByteFormatter.formatBytes(res.data.length())})."
                                        }
                                        is AppResult.Error -> statusNote = res.message
                                    }
                                    isWorking = false
                                }
                            },
                            modifier = Modifier.fillMaxWidth().testTag("pdf_merge_run_btn")
                        ) { Text("Merge ${selectedPdfs.size} PDFs") }
                    }

                    PdfToolTab.SPLIT -> item {
                        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            OutlinedTextField(
                                value = splitRangeText,
                                onValueChange = { splitRangeText = it },
                                label = { Text("Pages to extract (e.g. 1-3, 5)") },
                                supportingText = { Text("Document has ${pdfInfo?.pageCount ?: "?"} pages") },
                                singleLine = true,
                                modifier = Modifier.fillMaxWidth()
                            )
                            Button(
                                onClick = {
                                    scope.launch {
                                        isWorking = true
                                        val src = selectedPdfs.first()
                                        val maxP = pdfInfo?.pageCount ?: 100
                                        val pages = pdfEngine.parsePageRanges(splitRangeText, maxP)
                                        val out = fileStorage.createDocumentFile(FileNameSanitizer.defaultScanName("Split"), "pdf")
                                        when (val res = pdfEngine.splitPdf(src, pages, out)) {
                                            is AppResult.Success -> {
                                                registerSavedPdf(res.data, "SPLIT")
                                                statusNote = "Extracted ${pages.size} page(s) to ${res.data.name}."
                                            }
                                            is AppResult.Error -> statusNote = res.message
                                        }
                                        isWorking = false
                                    }
                                },
                                modifier = Modifier.fillMaxWidth()
                            ) { Text("Extract Selected Pages") }
                        }
                    }

                    PdfToolTab.ROTATE -> item {
                        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                listOf(90, 180, 270).forEach { deg ->
                                    FilterChip(
                                        selected = rotateDegrees == deg,
                                        onClick = { rotateDegrees = deg },
                                        label = { Text("${deg}°") }
                                    )
                                }
                            }
                            Button(
                                onClick = {
                                    scope.launch {
                                        isWorking = true
                                        val out = fileStorage.createDocumentFile(FileNameSanitizer.defaultScanName("Rotated"), "pdf")
                                        when (val res = pdfEngine.rotatePdf(selectedPdfs.first(), rotateDegrees, out)) {
                                            is AppResult.Success -> {
                                                registerSavedPdf(res.data, "ROTATED")
                                                statusNote = "Rotated PDF by ${rotateDegrees}° and saved."
                                            }
                                            is AppResult.Error -> statusNote = res.message
                                        }
                                        isWorking = false
                                    }
                                },
                                modifier = Modifier.fillMaxWidth()
                            ) { Text("Rotate All Pages ${rotateDegrees}°") }
                        }
                    }

                    PdfToolTab.PAGES -> {
                        itemsIndexed(pageOrder) { slot, origIdx ->
                            Surface(
                                shape = RoundedCornerShape(12.dp),
                                color = MaterialTheme.colorScheme.surface,
                                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Row(Modifier.padding(10.dp), verticalAlignment = Alignment.CenterVertically) {
                                    Text("Slot ${slot + 1}  →  Page ${origIdx + 1}", Modifier.weight(1f))
                                    IconButton(onClick = { pageOrder.add(slot + 1, origIdx) }) {
                                        Icon(Icons.Rounded.ContentCopy, "Duplicate page")
                                    }
                                    IconButton(enabled = slot > 0, onClick = {
                                        val p = pageOrder.removeAt(slot)
                                        pageOrder.add(slot - 1, p)
                                    }) { Icon(Icons.Rounded.ArrowUpward, "Move up") }
                                    IconButton(enabled = slot < pageOrder.lastIndex, onClick = {
                                        val p = pageOrder.removeAt(slot)
                                        pageOrder.add(slot + 1, p)
                                    }) { Icon(Icons.Rounded.ArrowDownward, "Move down") }
                                    IconButton(enabled = pageOrder.size > 1, onClick = { pageOrder.removeAt(slot) }) {
                                        Icon(Icons.Rounded.Delete, "Delete page", tint = MaterialTheme.colorScheme.error)
                                    }
                                }
                            }
                        }
                        item {
                            Button(
                                onClick = {
                                    scope.launch {
                                        isWorking = true
                                        val out = fileStorage.createDocumentFile(FileNameSanitizer.defaultScanName("Rearranged"), "pdf")
                                        when (val res = pdfEngine.rearrangePages(selectedPdfs.first(), pageOrder.toList(), out)) {
                                            is AppResult.Success -> {
                                                registerSavedPdf(res.data, "REARRANGED")
                                                statusNote = "Saved PDF with ${pageOrder.size} rearranged pages."
                                            }
                                            is AppResult.Error -> statusNote = res.message
                                        }
                                        isWorking = false
                                    }
                                },
                                modifier = Modifier.fillMaxWidth()
                            ) { Text("Save Rearranged PDF") }
                        }
                    }

                    PdfToolTab.TO_IMAGES -> item {
                        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                FilterChip(selected = !exportAsPng, onClick = { exportAsPng = false }, label = { Text("JPEG") })
                                FilterChip(selected = exportAsPng, onClick = { exportAsPng = true }, label = { Text("PNG") })
                            }
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                listOf(1000 to "Standard", 1400 to "HD", 2000 to "Print").forEach { (w, lbl) ->
                                    FilterChip(
                                        selected = exportWidthPx == w,
                                        onClick = { exportWidthPx = w },
                                        label = { Text("$lbl (${w}px)") }
                                    )
                                }
                            }
                            Button(
                                onClick = {
                                    scope.launch {
                                        isWorking = true
                                        val base = FileNameSanitizer.defaultScanName("PDF_Page")
                                        when (val res = pdfEngine.exportPdfToImages(
                                            selectedPdfs.first(),
                                            fileStorage.documentsDir,
                                            base,
                                            exportAsPng,
                                            exportWidthPx
                                        )) {
                                            is AppResult.Success -> {
                                                res.data.forEach { file ->
                                                    val mime = if (exportAsPng) "image/png" else "image/jpeg"
                                                    val bounds = ImageProcessingEngine.readImageBounds(file)
                                                    val thumb = ImageProcessingEngine.decodeSampledBitmap(file, 360)?.let { bmp ->
                                                        val t = fileStorage.saveBitmapAsThumbnail(bmp, file.nameWithoutExtension)
                                                        bmp.recycle()
                                                        t.absolutePath
                                                    }
                                                    onSaveDocument(
                                                        DocumentEntity(
                                                            name = file.name,
                                                            filePath = file.absolutePath,
                                                            thumbnailPath = thumb,
                                                            type = DocumentType.IMAGE,
                                                            mimeType = mime,
                                                            sizeBytes = file.length(),
                                                            width = bounds.width,
                                                            height = bounds.height,
                                                            category = "PDF_EXPORT"
                                                        )
                                                    )
                                                }
                                                statusNote = "Exported ${res.data.size} image(s) to Scannix library."
                                            }
                                            is AppResult.Error -> statusNote = res.message
                                        }
                                        isWorking = false
                                    }
                                },
                                modifier = Modifier.fillMaxWidth()
                            ) { Text("Export Pages to Images") }
                        }
                    }

                    PdfToolTab.COMPRESS -> item {
                        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            InfoBanner("Optimization compares exact output bytes and refuses to save a file larger than the original.")
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                listOf(78 to "Balanced", 62 to "Medium", 46 to "Strong").forEach { (q, lbl) ->
                                    FilterChip(
                                        selected = optimizeQuality == q,
                                        onClick = { optimizeQuality = q },
                                        label = { Text(lbl) }
                                    )
                                }
                            }
                            Button(
                                onClick = {
                                    scope.launch {
                                        isWorking = true
                                        val out = fileStorage.createDocumentFile(FileNameSanitizer.defaultScanName("Optimized"), "pdf")
                                        when (val res = pdfEngine.optimizePdf(selectedPdfs.first(), out, jpegQuality = optimizeQuality)) {
                                            is AppResult.Success -> {
                                                val r = res.data
                                                if (r.actuallyReduced) {
                                                    registerSavedPdf(r.outputFile, "OPTIMIZED_PDF")
                                                    val pct = ByteFormatter.reductionPercent(r.originalBytes, r.finalBytes)
                                                    statusNote = "Reduced by $pct%: ${ByteFormatter.formatBytes(r.originalBytes)} → ${ByteFormatter.formatBytes(r.finalBytes)}"
                                                } else {
                                                    statusNote = "This PDF is already compact (${ByteFormatter.formatBytes(r.originalBytes)}). No larger file was saved."
                                                }
                                            }
                                            is AppResult.Error -> statusNote = res.message
                                        }
                                        isWorking = false
                                    }
                                },
                                modifier = Modifier.fillMaxWidth()
                            ) { Text("Optimize PDF Size") }
                        }
                    }

                    PdfToolTab.INFO -> item {
                        val info = pdfInfo
                        if (info != null) {
                            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    MetricPill("Pages", "${info.pageCount}", Modifier.weight(1f))
                                    MetricPill("Size", ByteFormatter.formatBytes(info.fileSizeBytes), Modifier.weight(1f))
                                }
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    MetricPill("Dimensions", "${info.firstPageWidthPt} × ${info.firstPageHeightPt} pt", Modifier.weight(1f))
                                    MetricPill("Encrypted", if (info.isEncrypted) "Yes" else "No", Modifier.weight(1f))
                                }
                                MetricPill("Created / Modified", DateFormatter.formatDateTime(info.createdDateMillis), Modifier.fillMaxWidth())
                            }
                        } else {
                            InfoBanner("Inspecting PDF metadata...")
                        }
                    }
                }
            }
        }
    }

    if (isWorking) {
        ScannixProgressDialog(title = "Processing PDF", message = "Working offline on device...")
    }
}

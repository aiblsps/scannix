package com.example.scannix.feature.ocr

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.material.icons.rounded.AddPhotoAlternate
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Save
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.TextFields
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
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
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.example.scannix.core.common.AppResult
import com.example.scannix.core.database.DocumentEntity
import com.example.scannix.core.designsystem.InfoBanner
import com.example.scannix.core.designsystem.MetricPill
import com.example.scannix.core.designsystem.ScannixAmber
import com.example.scannix.core.designsystem.ScannixAmberContainer
import com.example.scannix.core.designsystem.ScannixProgressDialog
import com.example.scannix.core.storage.FileStorageManager
import com.example.scannix.engine.ocr.OcrEngine
import com.example.scannix.engine.ocr.OcrExtractionResult
import kotlinx.coroutines.launch
import java.io.File

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun OcrScreen(
    initialDocument: DocumentEntity?,
    fileStorage: FileStorageManager,
    onSaveOcrToDocument: suspend (Long, String) -> Unit,
    onBack: () -> Unit,
    onShowMessage: (String) -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var activeFile by remember { mutableStateOf(initialDocument?.filePath?.let { File(it) }?.takeIf { it.exists() }) }
    var isRunning by remember { mutableStateOf(false) }
    var result by remember { mutableStateOf<OcrExtractionResult?>(null) }
    var extractedText by remember { mutableStateOf(initialDocument?.ocrText.orEmpty()) }
    var searchKeyword by remember { mutableStateOf("") }

    suspend fun runOcr(file: File) {
        isRunning = true
        when (val res = OcrEngine.extractTextFromFile(file)) {
            is AppResult.Success -> {
                result = res.data
                extractedText = res.data.fullText
                if (initialDocument != null && file.absolutePath == initialDocument.filePath) {
                    onSaveOcrToDocument(initialDocument.id, res.data.fullText)
                }
                if (res.data.fullText.isBlank()) {
                    onShowMessage("No readable Latin/English text was detected in this image.")
                }
            }
            is AppResult.Error -> onShowMessage(res.message)
        }
        isRunning = false
    }

    LaunchedEffect(initialDocument?.id) {
        if (activeFile != null && extractedText.isBlank()) {
            runOcr(activeFile!!)
        }
    }

    val picker = rememberLauncherForActivityResult(
        ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        if (uri != null) {
            scope.launch {
                runCatching {
                    fileStorage.copyUriToTemp(uri, "ocr_src", "jpg")
                }.onSuccess { temp ->
                    activeFile = temp
                    runOcr(temp)
                }.onFailure {
                    onShowMessage("Failed to load image: ${it.message}")
                }
            }
        }
    }

    val matchCount = remember(extractedText, searchKeyword) {
        if (searchKeyword.isBlank() || extractedText.isBlank()) 0
        else Regex(Regex.escape(searchKeyword), RegexOption.IGNORE_CASE).findAll(extractedText).count()
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("OCR Text Recognition", style = MaterialTheme.typography.titleMedium) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Back")
                    }
                },
                actions = {
                    IconButton(onClick = {
                        picker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                    }) {
                        Icon(Icons.Rounded.AddPhotoAlternate, contentDescription = "Pick image")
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
                InfoBanner(
                    text = OcrEngine.BENGALI_SUPPORT_NOTE,
                    icon = Icons.Rounded.Info,
                    containerColor = ScannixAmberContainer,
                    contentColor = ScannixAmber
                )
            }

            if (activeFile != null) {
                item {
                    AsyncImage(
                        model = activeFile,
                        contentDescription = "OCR source image",
                        contentScale = ContentScale.Fit,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(180.dp)
                            .clip(RoundedCornerShape(16.dp))
                            .background(MaterialTheme.colorScheme.surfaceVariant)
                    )
                }
            }

            item {
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedButton(
                        onClick = {
                            picker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                        },
                        modifier = Modifier.weight(1f).testTag("ocr_pick_btn")
                    ) {
                        Icon(Icons.Rounded.AddPhotoAlternate, null, Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Pick Image")
                    }
                    Button(
                        enabled = activeFile != null,
                        onClick = { activeFile?.let { scope.launch { runOcr(it) } } },
                        modifier = Modifier.weight(1f).testTag("ocr_extract_btn")
                    ) {
                        Icon(Icons.Rounded.TextFields, null, Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Extract Text")
                    }
                }
            }

            result?.let { r ->
                item {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        MetricPill("Blocks", "${r.blockCount}", Modifier.weight(1f))
                        MetricPill("Lines", "${r.lineCount}", Modifier.weight(1f))
                        MetricPill("Words", "${r.wordCount}", Modifier.weight(1f))
                    }
                }
            }

            if (extractedText.isNotBlank()) {
                item {
                    OutlinedTextField(
                        value = searchKeyword,
                        onValueChange = { searchKeyword = it },
                        label = { Text("Search within text") },
                        leadingIcon = { Icon(Icons.Rounded.Search, null) },
                        supportingText = if (searchKeyword.isNotBlank()) {
                            { Text("$matchCount match(es) found") }
                        } else null,
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
                item {
                    OutlinedTextField(
                        value = extractedText,
                        onValueChange = { extractedText = it },
                        label = { Text("Recognized Text (Editable)") },
                        minLines = 6,
                        modifier = Modifier.fillMaxWidth().testTag("ocr_result_text")
                    )
                }
                item {
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Button(
                            onClick = {
                                val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                                cm.setPrimaryClip(ClipData.newPlainText("Scannix OCR", extractedText))
                                onShowMessage("Copied recognized text to clipboard.")
                            },
                            modifier = Modifier.weight(1f).testTag("ocr_copy_btn")
                        ) {
                            Icon(Icons.Rounded.ContentCopy, null, Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Copy")
                        }
                        OutlinedButton(
                            onClick = { fileStorage.shareText(extractedText) },
                            modifier = Modifier.weight(1f).testTag("ocr_share_btn")
                        ) {
                            Icon(Icons.Rounded.Share, null, Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Share")
                        }
                    }
                }
                if (initialDocument != null) {
                    item {
                        OutlinedButton(
                            onClick = {
                                scope.launch {
                                    onSaveOcrToDocument(initialDocument.id, extractedText)
                                    onShowMessage("OCR text saved to document.")
                                }
                            },
                            modifier = Modifier.fillMaxWidth().testTag("ocr_save_edits_btn")
                        ) {
                            Icon(Icons.Rounded.Save, null, Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Save OCR Text to Document")
                        }
                    }
                }
            }
        }
    }

    if (isRunning) {
        ScannixProgressDialog(title = "Recognizing Text", message = "Running local ML Kit OCR offline...")
    }
}

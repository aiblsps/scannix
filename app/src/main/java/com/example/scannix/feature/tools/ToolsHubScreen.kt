package com.example.scannix.feature.tools

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.RotateRight
import androidx.compose.material.icons.rounded.Badge
import androidx.compose.material.icons.rounded.CallSplit
import androidx.compose.material.icons.rounded.Collections
import androidx.compose.material.icons.rounded.Compress
import androidx.compose.material.icons.rounded.DocumentScanner
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.MergeType
import androidx.compose.material.icons.rounded.PictureAsPdf
import androidx.compose.material.icons.rounded.TextFields
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material.icons.rounded.ViewAgenda
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.example.scannix.core.designsystem.ScannixAmber
import com.example.scannix.core.designsystem.ScannixAmberContainer
import com.example.scannix.core.designsystem.ScannixRed
import com.example.scannix.core.designsystem.ScannixRedContainer
import com.example.scannix.core.designsystem.ScannixSectionHeader
import com.example.scannix.core.designsystem.ScannixSlateBlue
import com.example.scannix.core.designsystem.ScannixSlateBlueContainer
import com.example.scannix.core.strings.LocalScannixStrings

@Composable
fun ToolsHubScreen(
    onScanClick: () -> Unit,
    onCompressClick: () -> Unit,
    onCreatePdfClick: () -> Unit,
    onIdScanClick: () -> Unit,
    onOcrClick: () -> Unit,
    onPdfToolClick: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    val strings = LocalScannixStrings.current

    LazyColumn(
        modifier = modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        item {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(
                    text = strings.toolsTitle,
                    style = MaterialTheme.typography.headlineMedium,
                    color = MaterialTheme.colorScheme.onBackground
                )
                Text(
                    text = strings.toolsSubtitle,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }

        item { ScannixSectionHeader("Smart Scanning & Image") }

        item {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                ToolListRow(
                    title = "Offline Camera Scanner",
                    subtitle = "Real edge detection, auto-capture, perspective crop & multi-page PDF",
                    icon = Icons.Rounded.DocumentScanner,
                    tint = MaterialTheme.colorScheme.primary,
                    bg = MaterialTheme.colorScheme.secondaryContainer,
                    testTag = "tool_scanner",
                    onClick = onScanClick
                )
                ToolListRow(
                    title = "Smart Compression Engine",
                    subtitle = "Verified 50 KB / 100 KB / 200 KB / Custom size targets",
                    icon = Icons.Rounded.Compress,
                    tint = ScannixAmber,
                    bg = ScannixAmberContainer,
                    testTag = "tool_compress",
                    onClick = onCompressClick
                )
                ToolListRow(
                    title = "ID Card & Preset Studio",
                    subtitle = "NID, Passport, Driving Licence — front & back on one sheet",
                    icon = Icons.Rounded.Badge,
                    tint = ScannixSlateBlue,
                    bg = ScannixSlateBlueContainer,
                    testTag = "tool_id_studio",
                    onClick = onIdScanClick
                )
                ToolListRow(
                    title = "Offline OCR Text Extraction",
                    subtitle = "Local Latin/English recognition with copy & share",
                    icon = Icons.Rounded.TextFields,
                    tint = MaterialTheme.colorScheme.primary,
                    bg = MaterialTheme.colorScheme.secondaryContainer,
                    testTag = "tool_ocr",
                    onClick = onOcrClick
                )
            }
        }

        item { ScannixSectionHeader("PDF Toolkit") }

        item {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                ToolListRow(
                    title = "Images to PDF Creator",
                    subtitle = "Multi-page A4, Letter, or Original ratio with margins",
                    icon = Icons.Rounded.PictureAsPdf,
                    tint = ScannixRed,
                    bg = ScannixRedContainer,
                    testTag = "tool_images_to_pdf",
                    onClick = onCreatePdfClick
                )
                ToolListRow(
                    title = "Merge PDFs",
                    subtitle = "Combine multiple PDF documents preserving vector quality",
                    icon = Icons.Rounded.MergeType,
                    tint = ScannixRed,
                    bg = ScannixRedContainer,
                    testTag = "tool_merge_pdf",
                    onClick = { onPdfToolClick("merge") }
                )
                ToolListRow(
                    title = "Split & Extract Pages",
                    subtitle = "Extract selected pages or ranges (e.g. 1-3, 5)",
                    icon = Icons.Rounded.CallSplit,
                    tint = ScannixRed,
                    bg = ScannixRedContainer,
                    testTag = "tool_split_pdf",
                    onClick = { onPdfToolClick("split") }
                )
                ToolListRow(
                    title = "Rotate PDF",
                    subtitle = "Rotate all pages or specific page ranges by 90°/180°/270°",
                    icon = Icons.AutoMirrored.Rounded.RotateRight,
                    tint = ScannixRed,
                    bg = ScannixRedContainer,
                    testTag = "tool_rotate_pdf",
                    onClick = { onPdfToolClick("rotate") }
                )
                ToolListRow(
                    title = "PDF Page Manager",
                    subtitle = "Reorder, duplicate, or remove individual PDF pages",
                    icon = Icons.Rounded.ViewAgenda,
                    tint = ScannixSlateBlue,
                    bg = ScannixSlateBlueContainer,
                    testTag = "tool_page_manager",
                    onClick = { onPdfToolClick("pages") }
                )
                ToolListRow(
                    title = "PDF to Images",
                    subtitle = "Export PDF pages as JPEG or PNG at selected resolution",
                    icon = Icons.Rounded.Collections,
                    tint = ScannixAmber,
                    bg = ScannixAmberContainer,
                    testTag = "tool_pdf_to_images",
                    onClick = { onPdfToolClick("to_images") }
                )
                ToolListRow(
                    title = "PDF Compression",
                    subtitle = "Verified size optimization — never saves larger output",
                    icon = Icons.Rounded.Tune,
                    tint = MaterialTheme.colorScheme.primary,
                    bg = MaterialTheme.colorScheme.secondaryContainer,
                    testTag = "tool_pdf_compress",
                    onClick = { onPdfToolClick("compress") }
                )
                ToolListRow(
                    title = "PDF Inspector & Info",
                    subtitle = "View exact page count, size, dimensions, and encryption status",
                    icon = Icons.Rounded.Info,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    bg = MaterialTheme.colorScheme.surfaceVariant,
                    testTag = "tool_pdf_info",
                    onClick = { onPdfToolClick("info") }
                )
            }
        }
    }
}

@Composable
private fun ToolListRow(
    title: String,
    subtitle: String,
    icon: ImageVector,
    tint: Color,
    bg: Color,
    testTag: String,
    onClick: () -> Unit
) {
    Surface(
        onClick = onClick,
        modifier = Modifier
            .fillMaxWidth()
            .testTag(testTag),
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(44.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(bg),
                contentAlignment = Alignment.Center
            ) {
                Icon(icon, contentDescription = null, tint = tint, modifier = Modifier.size(22.dp))
            }
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                Text(title, style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onSurface)
                Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

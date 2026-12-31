package com.example.scannix.feature.home

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AddPhotoAlternate
import androidx.compose.material.icons.rounded.Badge
import androidx.compose.material.icons.rounded.Compress
import androidx.compose.material.icons.rounded.DocumentScanner
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.MergeType
import androidx.compose.material.icons.rounded.PictureAsPdf
import androidx.compose.material.icons.rounded.Storage
import androidx.compose.material.icons.rounded.TextFields
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.example.R
import com.example.scannix.core.common.ByteFormatter
import com.example.scannix.core.database.DocumentEntity
import com.example.scannix.core.designsystem.ScannixAmber
import com.example.scannix.core.designsystem.ScannixAmberContainer
import com.example.scannix.core.designsystem.ScannixDocumentRow
import com.example.scannix.core.designsystem.ScannixEmerald
import com.example.scannix.core.designsystem.ScannixEmeraldSoft
import com.example.scannix.core.designsystem.ScannixEmptyState
import com.example.scannix.core.designsystem.ScannixForest
import com.example.scannix.core.designsystem.ScannixForestDeep
import com.example.scannix.core.designsystem.ScannixQuickActionTile
import com.example.scannix.core.designsystem.ScannixRed
import com.example.scannix.core.designsystem.ScannixRedContainer
import com.example.scannix.core.designsystem.ScannixSectionHeader
import com.example.scannix.core.designsystem.ScannixSlateBlue
import com.example.scannix.core.designsystem.ScannixSlateBlueContainer
import com.example.scannix.core.storage.StorageStats
import com.example.scannix.core.strings.LocalScannixStrings

@Composable
fun HomeScreen(
    recentDocuments: List<DocumentEntity>,
    storageStats: StorageStats,
    totalDocsCount: Int,
    onScanClick: () -> Unit,
    onImportClick: () -> Unit,
    onCompressClick: () -> Unit,
    onCreatePdfClick: () -> Unit,
    onIdScanClick: () -> Unit,
    onOcrClick: () -> Unit,
    onMergePdfClick: () -> Unit,
    onViewAllDocs: () -> Unit,
    onOpenDocument: (DocumentEntity) -> Unit,
    onToggleFavorite: (DocumentEntity) -> Unit,
    modifier: Modifier = Modifier
) {
    val strings = LocalScannixStrings.current
    val isPreview = LocalInspectionMode.current

    LazyColumn(
        modifier = modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(18.dp)
    ) {
        // Brand Header
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(40.dp)
                            .clip(RoundedCornerShape(12.dp))
                            .background(ScannixForest),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.DocumentScanner,
                            contentDescription = strings.appName,
                            tint = ScannixEmeraldSoft,
                            modifier = Modifier.size(22.dp)
                        )
                    }
                    Column {
                        Text(
                            text = strings.appName,
                            style = MaterialTheme.typography.titleLarge,
                            color = MaterialTheme.colorScheme.onBackground,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            text = strings.tagline,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
                Surface(
                    shape = RoundedCornerShape(50),
                    color = MaterialTheme.colorScheme.secondaryContainer,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.2f))
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(5.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Lock,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(13.dp)
                        )
                        Text(
                            text = "Offline",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.primary,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                }
            }
        }

        // Hero Scan Banner
        item {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 176.dp)
                    .clip(RoundedCornerShape(24.dp))
                    .background(Brush.linearGradient(listOf(ScannixForestDeep, ScannixForest)))
                    .clickable(onClick = onScanClick)
                    .testTag("hero_scan_card")
            ) {
                AsyncImage(
                    model = R.drawable.img_scannix_hero,
                    contentDescription = "Scannix precision scanner banner",
                    placeholder = if (isPreview) painterResource(R.drawable.img_scannix_hero) else null,
                    error = if (isPreview) painterResource(R.drawable.img_scannix_hero) else null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize()
                )
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(
                            Brush.horizontalGradient(
                                listOf(
                                    ScannixForestDeep.copy(alpha = 0.90f),
                                    ScannixForest.copy(alpha = 0.45f),
                                    Color.Transparent
                                )
                            )
                        )
                )
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(20.dp),
                    verticalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(
                            text = strings.welcomeTitle,
                            style = MaterialTheme.typography.labelMedium,
                            color = ScannixEmeraldSoft
                        )
                        Text(
                            text = strings.scanDocument,
                            style = MaterialTheme.typography.headlineMedium,
                            color = Color.White
                        )
                        Text(
                            text = strings.scanSubtitle,
                            style = MaterialTheme.typography.bodySmall,
                            color = Color.White.copy(alpha = 0.82f)
                        )
                    }
                    Button(
                        onClick = onScanClick,
                        shape = RoundedCornerShape(14.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = ScannixEmerald,
                            contentColor = Color(0xFF042618)
                        ),
                        modifier = Modifier.testTag("hero_scan_button")
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.DocumentScanner,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(strings.scanDocument, fontWeight = FontWeight.Bold)
                    }
                }
            }
        }

        // Primary Action Grid (2x2)
        item {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    ScannixQuickActionTile(
                        title = strings.importImage,
                        subtitle = "Gallery picker",
                        icon = Icons.Rounded.AddPhotoAlternate,
                        tint = MaterialTheme.colorScheme.primary,
                        containerColor = MaterialTheme.colorScheme.secondaryContainer,
                        onClick = onImportClick,
                        testTag = "quick_import_button",
                        modifier = Modifier.weight(1f)
                    )
                    ScannixQuickActionTile(
                        title = strings.quickCompress,
                        subtitle = "Strict 200 KB cap",
                        icon = Icons.Rounded.Compress,
                        tint = ScannixAmber,
                        containerColor = ScannixAmberContainer,
                        onClick = onCompressClick,
                        testTag = "quick_compress_button",
                        modifier = Modifier.weight(1f)
                    )
                }
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    ScannixQuickActionTile(
                        title = strings.createPdf,
                        subtitle = "Multi-page A4",
                        icon = Icons.Rounded.PictureAsPdf,
                        tint = ScannixRed,
                        containerColor = ScannixRedContainer,
                        onClick = onCreatePdfClick,
                        testTag = "quick_pdf_button",
                        modifier = Modifier.weight(1f)
                    )
                    ScannixQuickActionTile(
                        title = strings.idCardScan,
                        subtitle = "Front & back sheet",
                        icon = Icons.Rounded.Badge,
                        tint = ScannixSlateBlue,
                        containerColor = ScannixSlateBlueContainer,
                        onClick = onIdScanClick,
                        testTag = "quick_id_button",
                        modifier = Modifier.weight(1f)
                    )
                }
            }
        }

        // Quick Tools Strip
        item {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                ScannixSectionHeader(title = strings.quickTools)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    QuickToolChip(
                        label = strings.ocrText,
                        icon = Icons.Rounded.TextFields,
                        onClick = onOcrClick,
                        testTag = "chip_ocr"
                    )
                    QuickToolChip(
                        label = "Merge PDFs",
                        icon = Icons.Rounded.MergeType,
                        onClick = onMergePdfClick,
                        testTag = "chip_merge_pdf"
                    )
                    QuickToolChip(
                        label = "Exact 200 KB",
                        icon = Icons.Rounded.Compress,
                        onClick = onCompressClick,
                        testTag = "chip_200kb"
                    )
                    QuickToolChip(
                        label = "NID / Passport",
                        icon = Icons.Rounded.Badge,
                        onClick = onIdScanClick,
                        testTag = "chip_id_preset"
                    )
                }
            }
        }

        // Storage Usage Card
        item {
            val totalUsed = storageStats.totalAppBytes
            val totalAvail = (storageStats.availableBytes + totalUsed).coerceAtLeast(1L)
            val usedFraction = (totalUsed.toFloat() / totalAvail.toFloat()).coerceIn(0f, 1f)
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(18.dp),
                color = MaterialTheme.colorScheme.surface,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(32.dp)
                                    .clip(CircleShape)
                                    .background(MaterialTheme.colorScheme.secondaryContainer),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Storage,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                            Column {
                                Text(
                                    text = strings.storageUsage,
                                    style = MaterialTheme.typography.titleSmall,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                                Text(
                                    text = "$totalDocsCount saved files • ${ByteFormatter.formatBytes(totalUsed)} used",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                        Text(
                            text = "${ByteFormatter.formatBytes(storageStats.availableBytes)} free",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                    LinearProgressIndicator(
                        progress = { usedFraction.coerceAtLeast(0.02f) },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(6.dp)
                            .clip(RoundedCornerShape(50)),
                        color = MaterialTheme.colorScheme.primary,
                        trackColor = MaterialTheme.colorScheme.surfaceVariant
                    )
                }
            }
        }

        // Recent Documents Section
        item {
            ScannixSectionHeader(
                title = strings.recentDocuments,
                actionLabel = if (recentDocuments.isNotEmpty()) strings.viewAll else null,
                onActionClick = onViewAllDocs
            )
        }

        if (recentDocuments.isEmpty()) {
            item {
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(20.dp),
                    color = MaterialTheme.colorScheme.surface,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
                ) {
                    ScannixEmptyState(
                        title = strings.emptyDocsTitle,
                        subtitle = strings.emptyDocsSubtitle,
                        actionLabel = strings.scanDocument,
                        onAction = onScanClick
                    )
                }
            }
        } else {
            items(recentDocuments.take(6), key = { it.id }) { doc ->
                ScannixDocumentRow(
                    document = doc,
                    onClick = { onOpenDocument(doc) },
                    onToggleFavorite = { onToggleFavorite(doc) }
                )
            }
        }
    }
}

@Composable
private fun QuickToolChip(
    label: String,
    icon: ImageVector,
    onClick: () -> Unit,
    testTag: String
) {
    Surface(
        onClick = onClick,
        modifier = Modifier.testTag(testTag),
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(18.dp)
            )
            Text(
                text = label,
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurface
            )
        }
    }
}

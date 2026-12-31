package com.example.scannix.feature.settings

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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.CleaningServices
import androidx.compose.material.icons.rounded.Fingerprint
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.example.scannix.core.common.ByteFormatter
import com.example.scannix.core.designsystem.InfoBanner
import com.example.scannix.core.designsystem.ScannixSectionHeader
import com.example.scannix.core.settings.AppLanguage
import com.example.scannix.core.settings.DefaultImageFormat
import com.example.scannix.core.settings.PdfOrientationPref
import com.example.scannix.core.settings.PdfPageSizePref
import com.example.scannix.core.settings.ScanQuality
import com.example.scannix.core.settings.ScannixSettings
import com.example.scannix.core.settings.ThemeMode
import com.example.scannix.core.storage.StorageStats
import com.example.scannix.core.strings.LocalScannixStrings

@Composable
fun SettingsScreen(
    settings: ScannixSettings,
    storageStats: StorageStats,
    onThemeChange: (ThemeMode) -> Unit,
    onLanguageChange: (AppLanguage) -> Unit,
    onScanQualityChange: (ScanQuality) -> Unit,
    onImageFormatChange: (DefaultImageFormat) -> Unit,
    onCompressionTargetChange: (Int) -> Unit,
    onPdfSizeChange: (PdfPageSizePref) -> Unit,
    onPdfOrientationChange: (PdfOrientationPref) -> Unit,
    onAutoSaveChange: (Boolean) -> Unit,
    onMaxScanPagesChange: (Int) -> Unit,
    onGalleryImportChange: (Boolean) -> Unit,
    onAppLockChange: (Boolean) -> Unit,
    onAutoCaptureChange: (Boolean) -> Unit = {},
    onScannerGridChange: (Boolean) -> Unit = {},
    onClearTempFiles: () -> Unit,
    onOpenPrivacy: () -> Unit,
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
            Text(
                text = strings.settingsTitle,
                style = MaterialTheme.typography.headlineMedium,
                color = MaterialTheme.colorScheme.onBackground
            )
        }

        item {
            SettingsCard("Appearance & Language") {
                Text("Theme", style = MaterialTheme.typography.labelMedium)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    ThemeMode.entries.forEach { mode ->
                        FilterChip(
                            selected = settings.themeMode == mode,
                            onClick = { onThemeChange(mode) },
                            label = { Text(mode.label) },
                            modifier = Modifier.testTag("theme_${mode.name.lowercase()}")
                        )
                    }
                }
                Text("Language", style = MaterialTheme.typography.labelMedium)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    AppLanguage.entries.forEach { lang ->
                        FilterChip(
                            selected = settings.language == lang,
                            onClick = { onLanguageChange(lang) },
                            label = { Text(lang.label) },
                            modifier = Modifier.testTag("lang_${lang.code}")
                        )
                    }
                }
            }
        }

        item {
            SettingsCard("Scanner Defaults") {
                Text("Default Scan Quality", style = MaterialTheme.typography.labelMedium)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    ScanQuality.entries.forEach { q ->
                        FilterChip(
                            selected = settings.defaultScanQuality == q,
                            onClick = { onScanQualityChange(q) },
                            label = { Text(q.label) }
                        )
                    }
                }
                Text("Default Image Format", style = MaterialTheme.typography.labelMedium)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    DefaultImageFormat.entries.forEach { fmt ->
                        FilterChip(
                            selected = settings.defaultImageFormat == fmt,
                            onClick = { onImageFormatChange(fmt) },
                            label = { Text(fmt.label) }
                        )
                    }
                }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text("Max Scan Pages", style = MaterialTheme.typography.labelMedium)
                    Text("${settings.maxScanPages} pages", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary)
                }
                Slider(
                    value = settings.maxScanPages.toFloat(),
                    onValueChange = { onMaxScanPagesChange(it.toInt()) },
                    valueRange = 1f..50f
                )
                ToggleRow("Auto-Straighten After Capture", settings.autoCaptureEnabled, onAutoCaptureChange)
                ToggleRow("Show Grid Overlay in Scanner", settings.showScannerGrid, onScannerGridChange)
                ToggleRow("Allow Gallery Import in Scanner", settings.galleryImportEnabled, onGalleryImportChange)
                ToggleRow("Auto-Save Completed Scans", settings.autoSaveScans, onAutoSaveChange)
            }
        }

        item {
            SettingsCard("Compression & PDF Defaults") {
                Text("Default Compression Target", style = MaterialTheme.typography.labelMedium)
                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    listOf(50, 100, 150, 200, 300, 500, 1024).forEach { kb ->
                        FilterChip(
                            selected = settings.defaultCompressionTargetKb == kb,
                            onClick = { onCompressionTargetChange(kb) },
                            label = { Text(if (kb == 1024) "1 MB" else "$kb KB") }
                        )
                    }
                }
                Text("Default PDF Page Size", style = MaterialTheme.typography.labelMedium)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    PdfPageSizePref.entries.forEach { sz ->
                        FilterChip(
                            selected = settings.defaultPdfPageSize == sz,
                            onClick = { onPdfSizeChange(sz) },
                            label = { Text(sz.label) }
                        )
                    }
                }
                Text("Default PDF Orientation", style = MaterialTheme.typography.labelMedium)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    PdfOrientationPref.entries.forEach { o ->
                        FilterChip(
                            selected = settings.defaultPdfOrientation == o,
                            onClick = { onPdfOrientationChange(o) },
                            label = { Text(o.label) }
                        )
                    }
                }
            }
        }

        item {
            SettingsCard(strings.privacyTitle) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
                        Icon(Icons.Rounded.Fingerprint, null, tint = MaterialTheme.colorScheme.primary)
                        Spacer(Modifier.width(10.dp))
                        Column {
                            Text("Biometric App Lock", style = MaterialTheme.typography.titleSmall)
                            Text("Require fingerprint / device lock on open", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                    Switch(
                        checked = settings.appLockEnabled,
                        onCheckedChange = onAppLockChange,
                        modifier = Modifier.testTag("settings_applock_switch")
                    )
                }
                OutlinedButton(
                    onClick = onOpenPrivacy,
                    modifier = Modifier.fillMaxWidth().testTag("settings_privacy_btn")
                ) {
                    Icon(Icons.Rounded.Shield, null, Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text("Privacy Information")
                }
            }
        }

        item {
            SettingsCard("Storage & Cache") {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text("Saved Documents", style = MaterialTheme.typography.bodyMedium)
                    Text(ByteFormatter.formatBytes(storageStats.documentsBytes), style = MaterialTheme.typography.labelSmall)
                }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text("Temporary Cache", style = MaterialTheme.typography.bodyMedium)
                    Text(ByteFormatter.formatBytes(storageStats.cacheBytes), style = MaterialTheme.typography.labelSmall)
                }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text("Free Device Space", style = MaterialTheme.typography.bodyMedium)
                    Text(ByteFormatter.formatBytes(storageStats.availableBytes), style = MaterialTheme.typography.labelSmall)
                }
                OutlinedButton(
                    onClick = onClearTempFiles,
                    modifier = Modifier.fillMaxWidth().testTag("settings_clear_cache_btn")
                ) {
                    Icon(Icons.Rounded.CleaningServices, null, Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text("Clear Temporary Files")
                }
            }
        }

        item {
            SettingsCard("About Scannix") {
                Text("Scannix — Professional Document Scanner & PDF Toolkit", style = MaterialTheme.typography.titleSmall)
                Text("Version 1.0.0 • Offline-First Edition", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                InfoBanner(
                    text = "Zero ads • Zero analytics • Zero cloud uploads • Powered by ML Kit, PDFBox & Android PdfDocument.",
                    icon = Icons.Rounded.Lock
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PrivacyInfoScreen(onBack: () -> Unit) {
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Privacy & Security", style = MaterialTheme.typography.titleMedium) },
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
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            item {
                InfoBanner(
                    text = "Scannix is engineered to operate 100% locally on your Android device. Your documents never leave your phone unless you explicitly share or export them.",
                    icon = Icons.Rounded.Shield
                )
            }
            item {
                SettingsCard("Local Processing") {
                    Text(
                        "• All scanning enhancements, smart image compression, PDF creation/merge/split/rotate operations, and OCR run locally on your device.\n" +
                            "• No backend servers, no Firebase, no cloud accounts, and no remote document storage.\n" +
                            "• No advertisements, no tracking SDKs, and no telemetry collection.",
                        style = MaterialTheme.typography.bodyMedium
                    )
                }
            }
            item {
                SettingsCard("Storage & Permissions") {
                    Text(
                        "• Documents are stored in app-private internal storage.\n" +
                            "• Gallery imports use Android's zero-permission Photo Picker.\n" +
                            "• Exports use the Storage Access Framework so you choose the exact save destination.\n" +
                            "• Optional Biometric App Lock uses AndroidX BiometricPrompt to protect access.",
                        style = MaterialTheme.typography.bodyMedium
                    )
                }
            }
            item {
                SettingsCard("Honest OCR Note") {
                    Text(
                        "On-device text recognition uses Google ML Kit's Latin/English script model locally. " +
                            "Bengali script is not included in ML Kit's offline text-recognition packages, so Scannix never claims unsupported Bengali OCR.",
                        style = MaterialTheme.typography.bodyMedium
                    )
                }
            }
        }
    }
}

@Composable
private fun SettingsCard(
    title: String,
    content: @Composable () -> Unit
) {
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
            Text(title, style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary)
            content()
        }
    }
}

@Composable
private fun ToggleRow(label: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Text(label, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
        Switch(checked = checked, onCheckedChange = onChange)
    }
}

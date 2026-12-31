package com.example.scannix.core.settings

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private val Context.scannixDataStore: DataStore<Preferences> by preferencesDataStore(name = "scannix_settings")

enum class ThemeMode(val label: String) {
    SYSTEM("System"),
    LIGHT("Light"),
    DARK("Dark")
}

enum class AppLanguage(val code: String, val label: String) {
    ENGLISH("en", "English"),
    BENGALI("bn", "বাংলা (Bengali)")
}

enum class ScanQuality(val label: String, val jpegQuality: Int) {
    HIGH("High", 94),
    BALANCED("Balanced", 86),
    COMPACT("Compact", 74)
}

enum class DefaultImageFormat(val ext: String, val label: String) {
    JPEG("jpg", "JPEG"),
    PNG("png", "PNG")
}

enum class PdfPageSizePref(val label: String) {
    A4("A4"),
    LETTER("Letter"),
    ORIGINAL("Original")
}

enum class PdfOrientationPref(val label: String) {
    PORTRAIT("Portrait"),
    LANDSCAPE("Landscape")
}

data class ScannixSettings(
    val themeMode: ThemeMode = ThemeMode.SYSTEM,
    val language: AppLanguage = AppLanguage.ENGLISH,
    val defaultScanQuality: ScanQuality = ScanQuality.HIGH,
    val defaultImageFormat: DefaultImageFormat = DefaultImageFormat.JPEG,
    val defaultCompressionTargetKb: Int = 200,
    val defaultPdfPageSize: PdfPageSizePref = PdfPageSizePref.A4,
    val defaultPdfOrientation: PdfOrientationPref = PdfOrientationPref.PORTRAIT,
    val autoSaveScans: Boolean = true,
    val maxScanPages: Int = 20,
    val galleryImportEnabled: Boolean = true,
    val appLockEnabled: Boolean = false,
    val autoCaptureEnabled: Boolean = true,
    val showScannerGrid: Boolean = false
)

class SettingsRepository(private val context: Context) {

    private object Keys {
        val THEME_MODE = stringPreferencesKey("theme_mode")
        val LANGUAGE = stringPreferencesKey("language")
        val SCAN_QUALITY = stringPreferencesKey("scan_quality")
        val IMAGE_FORMAT = stringPreferencesKey("image_format")
        val COMPRESSION_TARGET_KB = intPreferencesKey("compression_target_kb")
        val PDF_PAGE_SIZE = stringPreferencesKey("pdf_page_size")
        val PDF_ORIENTATION = stringPreferencesKey("pdf_orientation")
        val AUTO_SAVE = booleanPreferencesKey("auto_save")
        val MAX_SCAN_PAGES = intPreferencesKey("max_scan_pages")
        val GALLERY_IMPORT = booleanPreferencesKey("gallery_import")
        val APP_LOCK = booleanPreferencesKey("app_lock")
        val AUTO_CAPTURE = booleanPreferencesKey("auto_capture_enabled")
        val SCANNER_GRID = booleanPreferencesKey("scanner_grid_enabled")
    }

    val settingsFlow: Flow<ScannixSettings> = context.scannixDataStore.data.map { prefs ->
        ScannixSettings(
            themeMode = prefs[Keys.THEME_MODE]?.let { v -> runCatching { ThemeMode.valueOf(v) }.getOrNull() } ?: ThemeMode.SYSTEM,
            language = prefs[Keys.LANGUAGE]?.let { v -> runCatching { AppLanguage.valueOf(v) }.getOrNull() } ?: AppLanguage.ENGLISH,
            defaultScanQuality = prefs[Keys.SCAN_QUALITY]?.let { v -> runCatching { ScanQuality.valueOf(v) }.getOrNull() } ?: ScanQuality.HIGH,
            defaultImageFormat = prefs[Keys.IMAGE_FORMAT]?.let { v -> runCatching { DefaultImageFormat.valueOf(v) }.getOrNull() } ?: DefaultImageFormat.JPEG,
            defaultCompressionTargetKb = (prefs[Keys.COMPRESSION_TARGET_KB] ?: 200).coerceIn(10, 5120),
            defaultPdfPageSize = prefs[Keys.PDF_PAGE_SIZE]?.let { v -> runCatching { PdfPageSizePref.valueOf(v) }.getOrNull() } ?: PdfPageSizePref.A4,
            defaultPdfOrientation = prefs[Keys.PDF_ORIENTATION]?.let { v -> runCatching { PdfOrientationPref.valueOf(v) }.getOrNull() } ?: PdfOrientationPref.PORTRAIT,
            autoSaveScans = prefs[Keys.AUTO_SAVE] ?: true,
            maxScanPages = (prefs[Keys.MAX_SCAN_PAGES] ?: 20).coerceIn(1, 50),
            galleryImportEnabled = prefs[Keys.GALLERY_IMPORT] ?: true,
            appLockEnabled = prefs[Keys.APP_LOCK] ?: false,
            autoCaptureEnabled = prefs[Keys.AUTO_CAPTURE] ?: true,
            showScannerGrid = prefs[Keys.SCANNER_GRID] ?: false
        )
    }

    suspend fun setThemeMode(mode: ThemeMode) {
        context.scannixDataStore.edit { it[Keys.THEME_MODE] = mode.name }
    }

    suspend fun setLanguage(language: AppLanguage) {
        context.scannixDataStore.edit { it[Keys.LANGUAGE] = language.name }
    }

    suspend fun setScanQuality(quality: ScanQuality) {
        context.scannixDataStore.edit { it[Keys.SCAN_QUALITY] = quality.name }
    }

    suspend fun setImageFormat(format: DefaultImageFormat) {
        context.scannixDataStore.edit { it[Keys.IMAGE_FORMAT] = format.name }
    }

    suspend fun setCompressionTargetKb(targetKb: Int) {
        context.scannixDataStore.edit { it[Keys.COMPRESSION_TARGET_KB] = targetKb.coerceIn(10, 5120) }
    }

    suspend fun setPdfPageSize(size: PdfPageSizePref) {
        context.scannixDataStore.edit { it[Keys.PDF_PAGE_SIZE] = size.name }
    }

    suspend fun setPdfOrientation(orientation: PdfOrientationPref) {
        context.scannixDataStore.edit { it[Keys.PDF_ORIENTATION] = orientation.name }
    }

    suspend fun setAutoSave(enabled: Boolean) {
        context.scannixDataStore.edit { it[Keys.AUTO_SAVE] = enabled }
    }

    suspend fun setMaxScanPages(maxPages: Int) {
        context.scannixDataStore.edit { it[Keys.MAX_SCAN_PAGES] = maxPages.coerceIn(1, 50) }
    }

    suspend fun setGalleryImportEnabled(enabled: Boolean) {
        context.scannixDataStore.edit { it[Keys.GALLERY_IMPORT] = enabled }
    }

    suspend fun setAppLockEnabled(enabled: Boolean) {
        context.scannixDataStore.edit { it[Keys.APP_LOCK] = enabled }
    }

    suspend fun setAutoCaptureEnabled(enabled: Boolean) {
        context.scannixDataStore.edit { it[Keys.AUTO_CAPTURE] = enabled }
    }

    suspend fun setShowScannerGrid(enabled: Boolean) {
        context.scannixDataStore.edit { it[Keys.SCANNER_GRID] = enabled }
    }
}

package com.example.scannix

import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.example.scannix.core.common.AppResult
import com.example.scannix.core.common.FileNameSanitizer
import com.example.scannix.core.database.DocumentEntity
import com.example.scannix.core.database.DocumentType
import com.example.scannix.core.database.FolderEntity
import com.example.scannix.core.di.AppContainer
import com.example.scannix.core.settings.AppLanguage
import com.example.scannix.core.settings.DefaultImageFormat
import com.example.scannix.core.settings.PdfOrientationPref
import com.example.scannix.core.settings.PdfPageSizePref
import com.example.scannix.core.settings.ScanQuality
import com.example.scannix.core.settings.ScannixSettings
import com.example.scannix.core.settings.ThemeMode
import com.example.scannix.core.storage.StorageStats
import com.example.scannix.engine.image.ImageProcessingEngine
import com.example.scannix.engine.pdf.PdfCreateConfig
import com.example.scannix.engine.pdf.PdfCreatePage
import com.example.scannix.engine.pdf.PdfPageSize
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

class ScannixViewModel(val container: AppContainer) : ViewModel() {

    val documents: StateFlow<List<DocumentEntity>> = container.documentRepository.allDocuments
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val recentDocuments: StateFlow<List<DocumentEntity>> = container.documentRepository.recentDocuments
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val folders: StateFlow<List<FolderEntity>> = container.documentRepository.allFolders
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val settings: StateFlow<ScannixSettings> = container.settingsRepository.settingsFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), ScannixSettings())

    private val _storageStats = MutableStateFlow(StorageStats(0, 0, 0, 0))
    val storageStats: StateFlow<StorageStats> = _storageStats.asStateFlow()

    init {
        viewModelScope.launch {
            container.documentRepository.syncWithStorage()
            refreshStorageStats()
        }
    }

    fun refreshStorageStats() {
        viewModelScope.launch {
            _storageStats.value = container.fileStorage.computeStorageStats()
        }
    }

    suspend fun saveDocument(entity: DocumentEntity): Long {
        val id = container.documentRepository.addDocument(entity)
        refreshStorageStats()
        return id
    }

    fun toggleFavorite(document: DocumentEntity) {
        viewModelScope.launch { container.documentRepository.toggleFavorite(document) }
    }

    fun renameDocument(document: DocumentEntity, newName: String) {
        viewModelScope.launch { container.documentRepository.renameDocument(document.id, newName) }
    }

    fun deleteDocument(document: DocumentEntity) {
        viewModelScope.launch {
            container.documentRepository.deleteDocument(document)
            refreshStorageStats()
        }
    }

    fun deleteDocuments(docs: List<DocumentEntity>) {
        viewModelScope.launch {
            container.documentRepository.deleteDocuments(docs)
            refreshStorageStats()
        }
    }

    fun shareDocuments(docs: List<DocumentEntity>) {
        val files = docs.map { java.io.File(it.filePath) }
        container.fileStorage.shareMultipleFiles(files)
    }

    fun createFolder(name: String) {
        viewModelScope.launch { runCatching { container.documentRepository.createFolder(name) } }
    }

    fun deleteFolder(folder: FolderEntity) {
        viewModelScope.launch { container.documentRepository.deleteFolder(folder) }
    }

    fun moveToFolder(ids: List<Long>, folderId: Long?) {
        viewModelScope.launch { container.documentRepository.moveToFolder(ids, folderId) }
    }

    suspend fun saveOcrText(docId: Long, text: String) {
        container.documentRepository.updateOcrText(docId, text)
    }

    suspend fun saveCapturedPhoto(tempFile: java.io.File): Result<Long> = runCatching {
        require(tempFile.exists() && tempFile.length() > 0L) { "Captured photo is empty." }
        val stem = FileNameSanitizer.defaultScanName("Camera_Scan")
        val dest = container.fileStorage.copyFileToDocuments(tempFile, stem, "jpg")
        tempFile.delete()
        val bounds = ImageProcessingEngine.readImageBounds(dest)
        val thumb = ImageProcessingEngine.decodeSampledBitmap(dest, 360)?.let { bmp ->
            val t = container.fileStorage.saveBitmapAsThumbnail(bmp, stem)
            bmp.recycle()
            t
        }
        saveDocument(
            DocumentEntity(
                name = dest.name,
                filePath = dest.absolutePath,
                thumbnailPath = thumb?.absolutePath,
                type = DocumentType.IMAGE,
                mimeType = "image/jpeg",
                sizeBytes = dest.length(),
                width = bounds.width,
                height = bounds.height,
                category = "SCAN"
            )
        )
    }

    suspend fun importGalleryImages(uris: List<Uri>): Result<List<Long>> = runCatching {
        val ids = mutableListOf<Long>()
        uris.forEachIndexed { idx, uri ->
            val temp = container.fileStorage.copyUriToTemp(uri, "import_$idx", "jpg")
            val ext = temp.extension.lowercase().ifBlank { "jpg" }
            val stem = FileNameSanitizer.defaultScanName("Import_${idx + 1}")
            val dest = container.fileStorage.copyFileToDocuments(temp, stem, ext)
            temp.delete()
            val bounds = ImageProcessingEngine.readImageBounds(dest)
            val thumb = ImageProcessingEngine.decodeSampledBitmap(dest, 360)?.let { bmp ->
                val t = container.fileStorage.saveBitmapAsThumbnail(bmp, stem)
                bmp.recycle()
                t
            }
            val mime = if (ext == "png") "image/png" else "image/jpeg"
            val id = saveDocument(
                DocumentEntity(
                    name = dest.name,
                    filePath = dest.absolutePath,
                    thumbnailPath = thumb?.absolutePath,
                    type = DocumentType.IMAGE,
                    mimeType = mime,
                    sizeBytes = dest.length(),
                    width = bounds.width,
                    height = bounds.height,
                    category = "IMPORT"
                )
            )
            ids.add(id)
        }
        ids
    }

    suspend fun saveCapturedBatchAsImages(tempFiles: List<java.io.File>): Result<Long?> = runCatching {
        var firstSavedId: Long? = null
        tempFiles.forEachIndexed { idx, temp ->
            if (temp.exists() && temp.length() > 0L) {
                val stem = FileNameSanitizer.defaultScanName("Scan_P${idx + 1}")
                val dest = container.fileStorage.copyFileToDocuments(temp, stem, "jpg")
                temp.delete()
                val bounds = ImageProcessingEngine.readImageBounds(dest)
                val thumb = ImageProcessingEngine.decodeSampledBitmap(dest, 360)?.let { bmp ->
                    val t = container.fileStorage.saveBitmapAsThumbnail(bmp, stem)
                    bmp.recycle()
                    t
                }
                val id = saveDocument(
                    DocumentEntity(
                        name = dest.name,
                        filePath = dest.absolutePath,
                        thumbnailPath = thumb?.absolutePath,
                        type = DocumentType.IMAGE,
                        mimeType = "image/jpeg",
                        sizeBytes = dest.length(),
                        width = bounds.width,
                        height = bounds.height,
                        category = "SCAN"
                    )
                )
                if (firstSavedId == null) firstSavedId = id
            }
        }
        firstSavedId
    }

    suspend fun saveCapturedBatchAsPdf(tempFiles: List<java.io.File>): Result<Long?> = runCatching {
        val valid = tempFiles.filter { it.exists() && it.length() > 0L }
        require(valid.isNotEmpty()) { "No captured pages to save." }
        val stem = FileNameSanitizer.defaultScanName("Scan_PDF")
        val outPdf = container.fileStorage.createDocumentFile(stem, "pdf")
        val res = container.pdfEngine.createPdfFromImages(
            pages = valid.map { PdfCreatePage(it) },
            outputFile = outPdf,
            config = PdfCreateConfig(pageSize = PdfPageSize.A4)
        )
        valid.forEach { it.delete() }
        if (res is AppResult.Error) throw IllegalStateException(res.message)
        val thumbRes = container.pdfEngine.renderPage(outPdf, 0, 360)
        val thumbPath = if (thumbRes is AppResult.Success) {
            val t = container.fileStorage.saveBitmapAsThumbnail(thumbRes.data, stem)
            thumbRes.data.recycle()
            t.absolutePath
        } else null
        saveDocument(
            DocumentEntity(
                name = outPdf.name,
                filePath = outPdf.absolutePath,
                thumbnailPath = thumbPath,
                type = DocumentType.PDF,
                mimeType = "application/pdf",
                sizeBytes = outPdf.length(),
                pageCount = valid.size,
                category = "SCAN"
            )
        )
    }

    fun clearTempFiles(onDone: (Long) -> Unit) {
        viewModelScope.launch {
            val freed = container.fileStorage.clearTempFiles()
            refreshStorageStats()
            onDone(freed)
        }
    }

    // Settings updates
    fun setThemeMode(mode: ThemeMode) = viewModelScope.launch { container.settingsRepository.setThemeMode(mode) }
    fun setLanguage(lang: AppLanguage) = viewModelScope.launch { container.settingsRepository.setLanguage(lang) }
    fun setScanQuality(q: ScanQuality) = viewModelScope.launch { container.settingsRepository.setScanQuality(q) }
    fun setImageFormat(fmt: DefaultImageFormat) = viewModelScope.launch { container.settingsRepository.setImageFormat(fmt) }
    fun setCompressionTarget(kb: Int) = viewModelScope.launch { container.settingsRepository.setCompressionTargetKb(kb) }
    fun setPdfSize(sz: PdfPageSizePref) = viewModelScope.launch { container.settingsRepository.setPdfPageSize(sz) }
    fun setPdfOrientation(o: PdfOrientationPref) = viewModelScope.launch { container.settingsRepository.setPdfOrientation(o) }
    fun setAutoSave(enabled: Boolean) = viewModelScope.launch { container.settingsRepository.setAutoSave(enabled) }
    fun setMaxScanPages(max: Int) = viewModelScope.launch { container.settingsRepository.setMaxScanPages(max) }
    fun setGalleryImport(enabled: Boolean) = viewModelScope.launch { container.settingsRepository.setGalleryImportEnabled(enabled) }
    fun setAppLock(enabled: Boolean) = viewModelScope.launch { container.settingsRepository.setAppLockEnabled(enabled) }
    fun setAutoCaptureEnabled(enabled: Boolean) = viewModelScope.launch { container.settingsRepository.setAutoCaptureEnabled(enabled) }
    fun setShowScannerGrid(enabled: Boolean) = viewModelScope.launch { container.settingsRepository.setShowScannerGrid(enabled) }

    class Factory(private val container: AppContainer) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            return ScannixViewModel(container) as T
        }
    }
}

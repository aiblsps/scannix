package com.example.scannix.core.di

import android.content.Context
import com.example.scannix.core.database.DocumentRepository
import com.example.scannix.core.database.ScannixDatabase
import com.example.scannix.core.settings.SettingsRepository
import com.example.scannix.core.storage.FileStorageManager
import com.example.scannix.engine.pdf.PdfToolkitEngine

/**
 * Manual dependency container providing constructor-injected singletons
 * across ViewModels without annotation-processing overhead.
 */
class AppContainer(context: Context) {
    val appContext: Context = context.applicationContext
    val fileStorage = FileStorageManager(appContext)
    val database = ScannixDatabase.getInstance(appContext)
    val documentRepository = DocumentRepository(
        documentDao = database.documentDao(),
        folderDao = database.folderDao(),
        fileStorage = fileStorage
    )
    val settingsRepository = SettingsRepository(appContext)
    val pdfEngine = PdfToolkitEngine(appContext)
}

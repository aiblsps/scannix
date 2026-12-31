package com.example.scannix.core.database

import com.example.scannix.core.storage.FileStorageManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.withContext
import java.io.File

class DocumentRepository(
    private val documentDao: DocumentDao,
    private val folderDao: FolderDao,
    private val fileStorage: FileStorageManager
) {
    val allDocuments: Flow<List<DocumentEntity>> = documentDao.observeAll()
    val recentDocuments: Flow<List<DocumentEntity>> = documentDao.observeRecent(8)
    val allFolders: Flow<List<FolderEntity>> = folderDao.observeAll()
    val totalSizeBytes: Flow<Long> = documentDao.observeTotalSize()

    fun observeDocument(id: Long): Flow<DocumentEntity?> = documentDao.observeById(id)

    suspend fun getDocument(id: Long): DocumentEntity? = documentDao.getById(id)

    suspend fun addDocument(entity: DocumentEntity): Long = documentDao.insert(entity)

    suspend fun updateDocument(entity: DocumentEntity) = documentDao.update(entity)

    suspend fun renameDocument(id: Long, newName: String) {
        val clean = newName.trim()
        if (clean.isNotEmpty()) {
            documentDao.rename(id, clean)
        }
    }

    suspend fun toggleFavorite(document: DocumentEntity) {
        documentDao.setFavorite(document.id, !document.isFavorite)
    }

    suspend fun updateOcrText(id: Long, text: String) {
        documentDao.updateOcrText(id, text)
    }

    suspend fun moveToFolder(ids: List<Long>, folderId: Long?) {
        if (ids.isNotEmpty()) {
            documentDao.moveToFolder(ids, folderId)
        }
    }

    suspend fun deleteDocument(document: DocumentEntity) = withContext(Dispatchers.IO) {
        documentDao.delete(document)
        fileStorage.deleteFileSafely(document.filePath)
        fileStorage.deleteFileSafely(document.thumbnailPath)
    }

    suspend fun deleteDocuments(documents: List<DocumentEntity>) = withContext(Dispatchers.IO) {
        if (documents.isEmpty()) return@withContext
        documentDao.deleteByIds(documents.map { it.id })
        documents.forEach { doc ->
            fileStorage.deleteFileSafely(doc.filePath)
            fileStorage.deleteFileSafely(doc.thumbnailPath)
        }
    }

    suspend fun createFolder(name: String): Long {
        val clean = name.trim()
        require(clean.isNotEmpty()) { "Folder name cannot be empty." }
        return folderDao.insert(FolderEntity(name = clean))
    }

    suspend fun renameFolder(folder: FolderEntity, newName: String) {
        val clean = newName.trim()
        if (clean.isNotEmpty()) {
            folderDao.update(folder.copy(name = clean))
        }
    }

    suspend fun deleteFolder(folder: FolderEntity) {
        folderDao.clearDocumentsFromFolder(folder.id)
        folderDao.delete(folder)
    }

    /**
     * Reconciles database entries against actual files on disk, removing orphaned metadata
     * for files that were moved or deleted outside the app.
     */
    suspend fun syncWithStorage(): Int = withContext(Dispatchers.IO) {
        var removed = 0
        val docs = documentDao.getAllSnapshot()
        docs.forEach { doc ->
            val exists = File(doc.filePath).exists()
            if (!exists) {
                documentDao.delete(doc)
                fileStorage.deleteFileSafely(doc.thumbnailPath)
                removed++
            }
        }
        removed
    }
}

package com.example.scannix.core.database

import androidx.room.Entity
import androidx.room.PrimaryKey

enum class DocumentType {
    IMAGE,
    PDF
}

@Entity(tableName = "documents")
data class DocumentEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val name: String,
    val filePath: String,
    val thumbnailPath: String? = null,
    val type: DocumentType,
    val mimeType: String,
    val sizeBytes: Long,
    val pageCount: Int = 1,
    val width: Int = 0,
    val height: Int = 0,
    val folderId: Long? = null,
    val isFavorite: Boolean = false,
    val category: String = "SCAN",
    val ocrText: String? = null,
    val createdAt: Long = System.currentTimeMillis(),
    val updatedAt: Long = System.currentTimeMillis()
)

@Entity(tableName = "folders")
data class FolderEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val name: String,
    val createdAt: Long = System.currentTimeMillis()
)

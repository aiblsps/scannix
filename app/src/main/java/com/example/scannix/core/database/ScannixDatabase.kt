package com.example.scannix.core.database

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.TypeConverter
import androidx.room.TypeConverters

class DocumentTypeConverters {
    @TypeConverter
    fun fromType(value: DocumentType): String = value.name

    @TypeConverter
    fun toType(value: String): DocumentType = runCatching {
        DocumentType.valueOf(value)
    }.getOrDefault(DocumentType.IMAGE)
}

@Database(
    entities = [DocumentEntity::class, FolderEntity::class],
    version = 1,
    exportSchema = false
)
@TypeConverters(DocumentTypeConverters::class)
abstract class ScannixDatabase : RoomDatabase() {
    abstract fun documentDao(): DocumentDao
    abstract fun folderDao(): FolderDao

    companion object {
        @Volatile
        private var INSTANCE: ScannixDatabase? = null

        fun getInstance(context: Context): ScannixDatabase {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: Room.databaseBuilder(
                    context.applicationContext,
                    ScannixDatabase::class.java,
                    "scannix_documents.db"
                ).build().also { INSTANCE = it }
            }
        }
    }
}

package com.example.scannix.core.storage

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import androidx.core.content.FileProvider
import com.example.scannix.core.common.FileNameSanitizer
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream

data class StorageStats(
    val documentsBytes: Long,
    val exportsBytes: Long,
    val cacheBytes: Long,
    val availableBytes: Long
) {
    val totalAppBytes: Long get() = documentsBytes + exportsBytes + cacheBytes
}

class FileStorageManager(private val context: Context) {

    val documentsDir: File
        get() = File(context.filesDir, "documents").apply { mkdirs() }

    val exportsDir: File
        get() = File(context.filesDir, "exports").apply { mkdirs() }

    val thumbnailsDir: File
        get() = File(context.filesDir, "thumbnails").apply { mkdirs() }

    val tempDir: File
        get() = File(context.cacheDir, "scannix_temp").apply { mkdirs() }

    fun createDocumentFile(baseName: String, extension: String): File {
        val safeName = FileNameSanitizer.ensureExtension(baseName, extension)
        var target = File(documentsDir, safeName)
        var counter = 1
        val stem = safeName.substringBeforeLast('.')
        val ext = safeName.substringAfterLast('.')
        while (target.exists()) {
            target = File(documentsDir, "${stem}_$counter.$ext")
            counter++
        }
        return target
    }

    fun createTempFile(prefix: String, extension: String): File {
        val cleanExt = extension.trimStart('.').ifBlank { "tmp" }
        return File.createTempFile("${prefix}_", ".$cleanExt", tempDir)
    }

    fun createThumbnailFile(docBaseName: String): File {
        val safeStem = FileNameSanitizer.sanitize(docBaseName)
        return File(thumbnailsDir, "${safeStem}_${System.currentTimeMillis()}.jpg")
    }

    suspend fun copyUriToTemp(uri: Uri, prefix: String = "import", fallbackExt: String = "bin"): File =
        withContext(Dispatchers.IO) {
            val mime = context.contentResolver.getType(uri)
            val ext = when {
                mime?.contains("pdf") == true -> "pdf"
                mime?.contains("png") == true -> "png"
                mime?.contains("webp") == true -> "webp"
                mime?.contains("jpeg") == true || mime?.contains("jpg") == true -> "jpg"
                else -> fallbackExt
            }
            val dest = createTempFile(prefix, ext)
            context.contentResolver.openInputStream(uri)?.use { input ->
                FileOutputStream(dest).use { output ->
                    input.copyTo(output, bufferSize = 16 * 1024)
                }
            } ?: throw IllegalStateException("Unable to read selected file.")
            dest
        }

    suspend fun copyFileToDocuments(source: File, desiredName: String, extension: String): File =
        withContext(Dispatchers.IO) {
            val dest = createDocumentFile(desiredName, extension)
            FileInputStream(source).use { input ->
                FileOutputStream(dest).use { output ->
                    input.copyTo(output, bufferSize = 16 * 1024)
                }
            }
            dest
        }

    suspend fun saveBitmapAsThumbnail(bitmap: Bitmap, baseName: String, maxSize: Int = 360): File =
        withContext(Dispatchers.IO) {
            val file = createThumbnailFile(baseName)
            val w = bitmap.width.coerceAtLeast(1)
            val h = bitmap.height.coerceAtLeast(1)
            val scale = (maxSize.toFloat() / maxOf(w, h)).coerceAtMost(1f)
            val scaled = if (scale < 1f) {
                Bitmap.createScaledBitmap(bitmap, (w * scale).toInt().coerceAtLeast(1), (h * scale).toInt().coerceAtLeast(1), true)
            } else {
                bitmap
            }
            try {
                FileOutputStream(file).use { out ->
                    scaled.compress(Bitmap.CompressFormat.JPEG, 78, out)
                }
            } finally {
                if (scaled !== bitmap) scaled.recycle()
            }
            file
        }

    suspend fun exportToSafUri(sourceFile: File, targetUri: Uri): Long =
        withContext(Dispatchers.IO) {
            require(sourceFile.exists()) { "Source file no longer exists." }
            var copied = 0L
            context.contentResolver.openOutputStream(targetUri, "wt")?.use { out ->
                FileInputStream(sourceFile).use { input ->
                    copied = input.copyTo(out, bufferSize = 16 * 1024)
                }
            } ?: throw IllegalStateException("Unable to write to destination location.")
            copied
        }

    fun getShareUri(file: File): Uri {
        val authority = "${context.packageName}.fileprovider"
        return FileProvider.getUriForFile(context, authority, file)
    }

    fun shareFile(file: File, mimeType: String, chooserTitle: String = "Share Document") {
        val uri = getShareUri(file)
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = mimeType
            putExtra(Intent.EXTRA_STREAM, uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        val chooser = Intent.createChooser(intent, chooserTitle).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(chooser)
    }

    fun shareMultipleFiles(files: List<File>, chooserTitle: String = "Share Documents") {
        val valid = files.filter { it.exists() }
        if (valid.isEmpty()) return
        if (valid.size == 1) {
            val f = valid.first()
            val mime = if (f.extension.equals("pdf", true)) "application/pdf" else "image/*"
            shareFile(f, mime, chooserTitle)
            return
        }
        val uris = ArrayList<Uri>(valid.map { getShareUri(it) })
        val allPdf = valid.all { it.extension.equals("pdf", true) }
        val allImg = valid.all { !it.extension.equals("pdf", true) }
        val mime = when {
            allPdf -> "application/pdf"
            allImg -> "image/*"
            else -> "*/*"
        }
        val intent = Intent(Intent.ACTION_SEND_MULTIPLE).apply {
            type = mime
            putParcelableArrayListExtra(Intent.EXTRA_STREAM, uris)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        val chooser = Intent.createChooser(intent, chooserTitle).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(chooser)
    }

    fun shareText(text: String, title: String = "Share Extracted Text") {
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_TEXT, text)
        }
        val chooser = Intent.createChooser(intent, title).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(chooser)
    }

    suspend fun deleteFileSafely(path: String?) = withContext(Dispatchers.IO) {
        if (path.isNullOrBlank()) return@withContext
        runCatching {
            val file = File(path)
            if (file.exists()) file.delete()
        }
    }

    suspend fun clearTempFiles(): Long = withContext(Dispatchers.IO) {
        val freed = directorySize(tempDir)
        tempDir.listFiles()?.forEach { runCatching { it.deleteRecursively() } }
        freed
    }

    suspend fun computeStorageStats(): StorageStats = withContext(Dispatchers.IO) {
        StorageStats(
            documentsBytes = directorySize(documentsDir),
            exportsBytes = directorySize(exportsDir),
            cacheBytes = directorySize(tempDir) + directorySize(thumbnailsDir),
            availableBytes = context.filesDir.usableSpace
        )
    }

    private fun directorySize(dir: File): Long {
        if (!dir.exists()) return 0L
        return dir.walkTopDown().filter { it.isFile }.sumOf { it.length() }
    }
}

package com.example.scannix.core.common

import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.abs

sealed interface AppResult<out T> {
    data class Success<T>(val data: T) : AppResult<T>
    data class Error(val message: String, val cause: Throwable? = null) : AppResult<Nothing>
}

object ByteFormatter {
    const val KB_BYTES = 1024L
    const val MB_BYTES = 1024L * 1024L

    fun formatBytes(bytes: Long): String {
        val safe = bytes.coerceAtLeast(0L)
        return when {
            safe < KB_BYTES -> "$safe B"
            safe < MB_BYTES -> String.format(Locale.US, "%.1f KB", safe.toDouble() / KB_BYTES)
            else -> String.format(Locale.US, "%.2f MB", safe.toDouble() / MB_BYTES)
        }
    }

    fun formatExactKb(bytes: Long): String {
        val safe = bytes.coerceAtLeast(0L)
        return String.format(Locale.US, "%.1f KB (%,d B)", safe.toDouble() / KB_BYTES, safe)
    }

    fun reductionPercent(originalBytes: Long, compressedBytes: Long): Int {
        if (originalBytes <= 0L) return 0
        val diff = originalBytes - compressedBytes
        return ((diff.toDouble() / originalBytes.toDouble()) * 100.0).toInt().coerceIn(-999, 100)
    }

    fun kbToMaxBytes(kb: Int): Long = kb.coerceAtLeast(1).toLong() * KB_BYTES
}

object DateFormatter {
    fun formatShort(timestampMillis: Long): String {
        val sdf = SimpleDateFormat("dd MMM yyyy", Locale.getDefault())
        return sdf.format(Date(timestampMillis))
    }

    fun formatDateTime(timestampMillis: Long): String {
        val sdf = SimpleDateFormat("dd MMM yyyy, HH:mm", Locale.getDefault())
        return sdf.format(Date(timestampMillis))
    }

    fun formatFileStamp(timestampMillis: Long = System.currentTimeMillis()): String {
        val sdf = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US)
        return sdf.format(Date(timestampMillis))
    }
}

object FileNameSanitizer {
    private val INVALID_CHARS = Regex("[\\\\/:*?\"<>|\\p{Cntrl}]")

    fun sanitize(raw: String, fallback: String = "Scannix_Doc"): String {
        val cleaned = raw.trim()
            .replace(INVALID_CHARS, "_")
            .replace(Regex("\\s+"), "_")
            .trim('_', '.')
        return if (cleaned.isBlank()) fallback else cleaned.take(80)
    }

    fun ensureExtension(name: String, extension: String): String {
        val ext = extension.trimStart('.').lowercase(Locale.US)
        val base = sanitize(name.substringBeforeLast('.', name))
        return "$base.$ext"
    }

    fun defaultScanName(prefix: String = "Scan"): String {
        return "${sanitize(prefix, "Scan")}_${DateFormatter.formatFileStamp()}"
    }

    fun formatDimensions(width: Int, height: Int): String = "${abs(width)} × ${abs(height)} px"
}

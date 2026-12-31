package com.example.util

import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.util.Log
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import java.io.File
import java.io.FileOutputStream
import java.io.PrintWriter
import java.io.StringWriter
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Offline, zero-permission diagnostic & crash logger that saves timestamped app events,
 * Camera2/OpenGL/encoder errors, and uncaught exceptions into a persistent local file
 * ready to export to Downloads/CineLUT_Log_*.txt or share directly.
 */
object AppLogger {

    private const val MAX_FILE_BYTES = 512 * 1024L
    private const val TRIM_KEEP_BYTES = 256 * 1024L
    private const val LOG_DIR_NAME = "logs"
    private const val LOG_FILE_NAME = "cinelut_diagnostics.log"

    private val lock = Any()
    private var logFile: File? = null
    private var crashHandlerInstalled = false
    private var initialized = false

    private val _revision = MutableStateFlow(0)
    val revision: StateFlow<Int> = _revision

    private fun nowStamp(): String =
        SimpleDateFormat("yyyy-MM-dd HH:mm:ss.SSS", Locale.US).format(Date())

    private fun fileStamp(): String =
        SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())

    fun init(context: Context) {
        synchronized(lock) {
            if (initialized) return
            val dir = File(context.applicationContext.filesDir, LOG_DIR_NAME).apply { mkdirs() }
            logFile = File(dir, LOG_FILE_NAME)
            initialized = true
            installCrashHandlerLocked()
        }
        i("AppLogger", "=== CineLUT session started === ${deviceSummaryLine()}")
    }

    private fun installCrashHandlerLocked() {
        if (crashHandlerInstalled) return
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, throwable ->
            try {
                writeLine(
                    level = "FATAL",
                    tag = "UncaughtException",
                    message = "Thread=${thread.name} | ${deviceSummaryLine()}",
                    throwable = throwable
                )
            } catch (_: Exception) {
            }
            previous?.uncaughtException(thread, throwable)
        }
        crashHandlerInstalled = true
    }

    fun i(tag: String, message: String) {
        Log.i(tag, message)
        writeLine("INFO", tag, message, null)
    }

    fun w(tag: String, message: String, throwable: Throwable? = null) {
        if (throwable != null) Log.w(tag, message, throwable) else Log.w(tag, message)
        writeLine("WARN", tag, message, throwable)
    }

    fun e(tag: String, message: String, throwable: Throwable? = null) {
        if (throwable != null) Log.e(tag, message, throwable) else Log.e(tag, message)
        writeLine("ERROR", tag, message, throwable)
    }

    private fun writeLine(level: String, tag: String, message: String, throwable: Throwable?) {
        val file = logFile ?: return
        val entry = buildString {
            append('[')
            append(nowStamp())
            append("] [")
            append(level)
            append('/')
            append(tag)
            append("] ")
            append(message)
            append('\n')
            if (throwable != null) {
                val sw = StringWriter()
                throwable.printStackTrace(PrintWriter(sw))
                append(sw.toString())
                if (!endsWith('\n')) append('\n')
            }
        }
        synchronized(lock) {
            try {
                if (!file.parentFile!!.exists()) file.parentFile!!.mkdirs()
                if (file.exists() && file.length() > MAX_FILE_BYTES) {
                    val bytes = file.readBytes()
                    val start = (bytes.size - TRIM_KEEP_BYTES.toInt()).coerceAtLeast(0)
                    file.writeBytes(bytes.copyOfRange(start, bytes.size))
                }
                FileOutputStream(file, true).use { out ->
                    out.write(entry.toByteArray(Charsets.UTF_8))
                    out.flush()
                }
                _revision.value = _revision.value + 1
            } catch (_: Exception) {
            }
        }
    }

    fun getFileSizeBytes(): Long = synchronized(lock) {
        logFile?.takeIf { it.exists() }?.length() ?: 0L
    }

    fun getRecentLines(maxLines: Int = 20): String = synchronized(lock) {
        val file = logFile ?: return@synchronized ""
        if (!file.exists()) return@synchronized ""
        return@synchronized try {
            val lines = file.readLines(Charsets.UTF_8)
            lines.takeLast(maxLines).joinToString("\n")
        } catch (_: Exception) {
            ""
        }
    }

    fun clear() {
        synchronized(lock) {
            try {
                logFile?.writeText("", Charsets.UTF_8)
                _revision.value = _revision.value + 1
            } catch (_: Exception) {
            }
        }
        i("AppLogger", "Log cleared by user")
    }

    fun buildReportText(extraDiagnostics: String = ""): String = synchronized(lock) {
        val header = buildString {
            appendLine("======================================")
            appendLine("CineLUT Diagnostic Error Report")
            appendLine("Generated: ${nowStamp()}")
            appendLine("Device: ${Build.MANUFACTURER} ${Build.MODEL}")
            appendLine("Brand/Hardware: ${Build.BRAND} / ${Build.HARDWARE}")
            appendLine("Android: ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT})")
            appendLine("ABIs: ${Build.SUPPORTED_ABIS.joinToString(", ")}")
            if (extraDiagnostics.isNotBlank()) {
                appendLine("--- Camera2 Diagnostics ---")
                appendLine(extraDiagnostics.trim())
            }
            appendLine("======================================")
            appendLine()
        }
        val body = try {
            logFile?.takeIf { it.exists() }?.readText(Charsets.UTF_8).orEmpty()
        } catch (_: Exception) {
            "(تعذر قراءة ملف السجل)"
        }
        header + body.ifBlank { "(لا توجد أخطاء أو أحداث مسجّلة حتى الآن)" }
    }

    /**
     * Zero-permission export to public Downloads folder on Android 10+ (API 29+).
     * Returns pair of (Uri, displayFileName) on success, or null if unsupported/failed.
     */
    fun exportToDownloads(context: Context, extraDiagnostics: String = ""): Pair<Uri, String>? {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return null
        val filename = "CineLUT_Log_${fileStamp()}.txt"
        val report = buildReportText(extraDiagnostics)
        val values = ContentValues().apply {
            put(MediaStore.Downloads.DISPLAY_NAME, filename)
            put(MediaStore.Downloads.MIME_TYPE, "text/plain")
            put(MediaStore.Downloads.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS)
            put(MediaStore.Downloads.IS_PENDING, 1)
        }
        val resolver = context.contentResolver
        val uri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values) ?: return null
        return try {
            resolver.openOutputStream(uri)?.use { out ->
                out.write(report.toByteArray(Charsets.UTF_8))
                out.flush()
            }
            values.clear()
            values.put(MediaStore.Downloads.IS_PENDING, 0)
            resolver.update(uri, values, null, null)
            i("AppLogger", "Exported diagnostic log to Downloads/$filename")
            uri to filename
        } catch (e: Exception) {
            resolver.delete(uri, null, null)
            Log.e("AppLogger", "exportToDownloads failed", e)
            null
        }
    }

    fun writeReportToUri(context: Context, uri: Uri, extraDiagnostics: String = ""): Boolean {
        return try {
            val report = buildReportText(extraDiagnostics)
            context.contentResolver.openOutputStream(uri)?.use { out ->
                out.write(report.toByteArray(Charsets.UTF_8))
                out.flush()
            }
            true
        } catch (e: Exception) {
            Log.e("AppLogger", "writeReportToUri failed", e)
            false
        }
    }

    fun suggestedFileName(): String = "CineLUT_Log_${fileStamp()}.txt"

    private fun deviceSummaryLine(): String =
        "${Build.MANUFACTURER} ${Build.MODEL} | Android ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT}) | ${Build.HARDWARE}"
}

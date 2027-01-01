package com.example.camera

import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.util.Log
import com.example.util.AppLogger
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Zero-permission MediaStore writer for saving JPEG photos, RAW DNG files, and MP4 videos
 * cleanly into Pictures/CineLUT and Movies/CineLUT on Android 10–15+.
 */
object MediaOutputHelper {

    private fun timestamp(): String =
        SimpleDateFormat("yyyyMMdd_HHmmss_SSS", Locale.US).format(Date())

    data class CapturedPhotoItem(
        val uri: Uri,
        val displayName: String,
        val dateAddedSec: Long
    )

    /**
     * Zero-copy fast writer for raw hardware JPEG bytes (used when no LUT needs CPU baking).
     * Completes in ~20-50ms without decoding or re-compressing a 12MP Bitmap.
     */
    suspend fun saveRawJpegBytesToGallery(
        context: Context,
        jpegBytes: ByteArray,
        tag: String = "ORG"
    ): Uri? = withContext(Dispatchers.IO) {
        val filename = "CineLUT_${tag}_${timestamp()}.jpg"
        val values = ContentValues().apply {
            put(MediaStore.Images.Media.DISPLAY_NAME, filename)
            put(MediaStore.Images.Media.MIME_TYPE, "image/jpeg")
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                put(MediaStore.Images.Media.RELATIVE_PATH, "${Environment.DIRECTORY_PICTURES}/CineLUT")
                put(MediaStore.Images.Media.IS_PENDING, 1)
            }
        }
        val resolver = context.contentResolver
        val uri = resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values)
            ?: return@withContext null
        try {
            resolver.openOutputStream(uri)?.use { out ->
                out.write(jpegBytes)
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                values.clear()
                values.put(MediaStore.Images.Media.IS_PENDING, 0)
                resolver.update(uri, values, null, null)
            }
            uri
        } catch (e: Exception) {
            AppLogger.e("MediaOutputHelper", "saveRawJpegBytesToGallery failed", e)
            resolver.delete(uri, null, null)
            null
        }
    }

    /**
     * Queries photos saved by THIS app inside Pictures/CineLUT without requiring broad storage permissions.
     */
    suspend fun queryOwnCapturedPhotos(context: Context, limit: Int = 24): List<CapturedPhotoItem> =
        withContext(Dispatchers.IO) {
            val results = mutableListOf<CapturedPhotoItem>()
            try {
                val projection = arrayOf(
                    MediaStore.Images.Media._ID,
                    MediaStore.Images.Media.DISPLAY_NAME,
                    MediaStore.Images.Media.DATE_ADDED,
                    MediaStore.Images.Media.MIME_TYPE
                )
                val selection = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    "${MediaStore.Images.Media.RELATIVE_PATH} LIKE ? AND ${MediaStore.Images.Media.MIME_TYPE} IN ('image/jpeg','image/png')"
                } else {
                    "${MediaStore.Images.Media.DISPLAY_NAME} LIKE ? AND ${MediaStore.Images.Media.MIME_TYPE} IN ('image/jpeg','image/png')"
                }
                val args = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    arrayOf("%CineLUT%")
                } else {
                    arrayOf("CineLUT_%")
                }
                val sort = "${MediaStore.Images.Media.DATE_ADDED} DESC"
                context.contentResolver.query(
                    MediaStore.Images.Media.EXTERNAL_CONTENT_URI,
                    projection,
                    selection,
                    args,
                    sort
                )?.use { cursor ->
                    val idCol = cursor.getColumnIndexOrThrow(MediaStore.Images.Media._ID)
                    val nameCol = cursor.getColumnIndexOrThrow(MediaStore.Images.Media.DISPLAY_NAME)
                    val dateCol = cursor.getColumnIndexOrThrow(MediaStore.Images.Media.DATE_ADDED)
                    while (cursor.moveToNext() && results.size < limit) {
                        val id = cursor.getLong(idCol)
                        val uri = android.content.ContentUris.withAppendedId(
                            MediaStore.Images.Media.EXTERNAL_CONTENT_URI,
                            id
                        )
                        results.add(
                            CapturedPhotoItem(
                                uri = uri,
                                displayName = cursor.getString(nameCol) ?: "CineLUT",
                                dateAddedSec = cursor.getLong(dateCol)
                            )
                        )
                    }
                }
            } catch (e: Exception) {
                AppLogger.w("MediaOutputHelper", "queryOwnCapturedPhotos failed", e)
            }
            results
        }

    suspend fun saveJpegToGallery(
        context: Context,
        bitmap: Bitmap,
        tag: String = "IMG",
        quality: Int = 92
    ): Uri? = withContext(Dispatchers.IO) {
        val filename = "CineLUT_${tag}_${timestamp()}.jpg"
        val values = ContentValues().apply {
            put(MediaStore.Images.Media.DISPLAY_NAME, filename)
            put(MediaStore.Images.Media.MIME_TYPE, "image/jpeg")
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                put(MediaStore.Images.Media.RELATIVE_PATH, "${Environment.DIRECTORY_PICTURES}/CineLUT")
                put(MediaStore.Images.Media.IS_PENDING, 1)
            }
        }
        val resolver = context.contentResolver
        val uri = resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values)
            ?: return@withContext null
        try {
            resolver.openOutputStream(uri)?.use { out ->
                bitmap.compress(Bitmap.CompressFormat.JPEG, quality, out)
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                values.clear()
                values.put(MediaStore.Images.Media.IS_PENDING, 0)
                resolver.update(uri, values, null, null)
            }
            uri
        } catch (e: Exception) {
            AppLogger.e("MediaOutputHelper", "saveJpegToGallery failed", e)
            resolver.delete(uri, null, null)
            null
        }
    }

    suspend fun saveDngBytesToGallery(
        context: Context,
        dngWriter: (java.io.OutputStream) -> Unit
    ): Uri? = withContext(Dispatchers.IO) {
        val filename = "CineLUT_RAW_${timestamp()}.dng"
        val values = ContentValues().apply {
            put(MediaStore.Images.Media.DISPLAY_NAME, filename)
            put(MediaStore.Images.Media.MIME_TYPE, "image/x-adobe-dng")
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                put(MediaStore.Images.Media.RELATIVE_PATH, "${Environment.DIRECTORY_PICTURES}/CineLUT")
                put(MediaStore.Images.Media.IS_PENDING, 1)
            }
        }
        val resolver = context.contentResolver
        val uri = resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values)
            ?: return@withContext null
        try {
            resolver.openOutputStream(uri)?.use { out -> dngWriter(out) }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                values.clear()
                values.put(MediaStore.Images.Media.IS_PENDING, 0)
                resolver.update(uri, values, null, null)
            }
            uri
        } catch (e: Exception) {
            AppLogger.e("MediaOutputHelper", "saveDngBytesToGallery failed", e)
            resolver.delete(uri, null, null)
            null
        }
    }

    fun createTempVideoFile(context: Context): File {
        val dir = File(context.cacheDir, "videos").apply { mkdirs() }
        return File(dir, "CineLUT_VID_${timestamp()}.mp4")
    }

    suspend fun publishVideoToGallery(context: Context, sourceFile: File): Uri? =
        withContext(Dispatchers.IO) {
            if (!sourceFile.exists() || sourceFile.length() == 0L) return@withContext null
            val filename = sourceFile.name
            val values = ContentValues().apply {
                put(MediaStore.Video.Media.DISPLAY_NAME, filename)
                put(MediaStore.Video.Media.MIME_TYPE, "video/mp4")
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    put(MediaStore.Video.Media.RELATIVE_PATH, "${Environment.DIRECTORY_MOVIES}/CineLUT")
                    put(MediaStore.Video.Media.IS_PENDING, 1)
                }
            }
            val resolver = context.contentResolver
            val uri = resolver.insert(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, values)
                ?: return@withContext null
            try {
                resolver.openOutputStream(uri)?.use { out ->
                    sourceFile.inputStream().use { input -> input.copyTo(out) }
                }
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    values.clear()
                    values.put(MediaStore.Video.Media.IS_PENDING, 0)
                    resolver.update(uri, values, null, null)
                }
                sourceFile.delete()
                uri
            } catch (e: Exception) {
                AppLogger.e("MediaOutputHelper", "publishVideoToGallery failed", e)
                resolver.delete(uri, null, null)
                null
            }
        }

    suspend fun saveCubeToDownloads(
        context: Context,
        displayName: String,
        writerBlock: (java.io.OutputStream) -> Unit
    ): Pair<Uri?, String?> = withContext(Dispatchers.IO) {
        val safeBase = displayName.replace(Regex("[^A-Za-z0-9_\\-\\u0600-\\u06FF ]"), "")
            .trim().replace(" ", "_").take(36).ifEmpty { "CineLUT_Recipe" }
        val filename = "${safeBase}_${timestamp()}.cube"
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val values = ContentValues().apply {
                put(MediaStore.Downloads.DISPLAY_NAME, filename)
                put(MediaStore.Downloads.MIME_TYPE, "application/octet-stream")
                put(MediaStore.Downloads.RELATIVE_PATH, "${Environment.DIRECTORY_DOWNLOADS}/CineLUT")
                put(MediaStore.Downloads.IS_PENDING, 1)
            }
            val resolver = context.contentResolver
            val uri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
                ?: return@withContext (null to null)
            try {
                resolver.openOutputStream(uri)?.use(writerBlock)
                values.clear()
                values.put(MediaStore.Downloads.IS_PENDING, 0)
                resolver.update(uri, values, null, null)
                uri to filename
            } catch (e: Exception) {
                AppLogger.e("MediaOutputHelper", "saveCubeToDownloads failed", e)
                resolver.delete(uri, null, null)
                null to null
            }
        } else {
            try {
                val dir = File(context.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS), "CineLUT").apply { mkdirs() }
                val file = File(dir, filename)
                file.outputStream().use(writerBlock)
                Uri.fromFile(file) to filename
            } catch (e: Exception) {
                AppLogger.e("MediaOutputHelper", "saveCubeToDownloads legacy failed", e)
                null to null
            }
        }
    }
}

package com.yucheb.shutterrelay.core.transfer

import android.content.ContentValues
import android.content.Context
import android.media.MediaScannerConnection
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import com.yucheb.shutterrelay.core.Diag
import com.yucheb.shutterrelay.core.model.MediaItem
import com.yucheb.shutterrelay.core.model.MediaKind
import java.io.File

object MediaSaver {

    fun save(context: Context, temp: File, item: MediaItem): Uri? {
        if (!temp.exists() || temp.length() == 0L) return null
        return runCatching { saveInternal(context, temp, item) }
            .onFailure { Diag.log("SAVE", "exception ${item.name}: ${it.message}") }
            .getOrNull()
    }

    private fun saveInternal(context: Context, temp: File, item: MediaItem): Uri? {
        val mime = mimeOf(item)
        val isVideo = item.kind == MediaKind.VIDEO
        val isRaw = item.kind == MediaKind.RAW

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            // RAW must go to Download/Documents: MediaStore.Files rejects Pictures for this MIME.
            if (isRaw) {
                val uri = insertAndCopy(
                    context,
                    MediaStore.Downloads.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY),
                    "Download/ShutterRelay",
                    mime,
                    item.name,
                    temp,
                )
                if (uri != null) return uri
            }
            val collection = if (isVideo) {
                MediaStore.Video.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
            } else {
                MediaStore.Images.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
            }
            val relative = if (isVideo) "Movies/ShutterRelay" else "Pictures/ShutterRelay"
            return insertAndCopy(context, collection, relative, mime, item.name, temp)
        }

        @Suppress("DEPRECATION")
        val base = when {
            isRaw -> Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS)
            isVideo -> Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_MOVIES)
            else -> Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_PICTURES)
        }
        val dir = File(base, "ShutterRelay").apply { mkdirs() }
        val target = uniqueFile(dir, item.name)
        return runCatching {
            temp.inputStream().use { input -> target.outputStream().use { input.copyTo(it, 256 * 1024) } }
            MediaScannerConnection.scanFile(context, arrayOf(target.absolutePath), arrayOf(mime), null)
            Uri.fromFile(target)
        }.getOrNull()
    }

    private fun insertAndCopy(
        context: Context,
        collection: Uri,
        relativePath: String,
        mime: String,
        name: String,
        temp: File,
    ): Uri? {
        val resolver = context.contentResolver
        val values = ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, name)
            put(MediaStore.MediaColumns.MIME_TYPE, mime)
            put(MediaStore.MediaColumns.RELATIVE_PATH, relativePath)
            put(MediaStore.MediaColumns.IS_PENDING, 1)
        }
        val uri = runCatching { resolver.insert(collection, values) }.getOrNull() ?: return null
        return runCatching {
            resolver.openOutputStream(uri)?.use { out ->
                temp.inputStream().use { input -> input.copyTo(out, 256 * 1024) }
            } ?: error("openOutputStream returned null")
            values.clear()
            values.put(MediaStore.MediaColumns.IS_PENDING, 0)
            resolver.update(uri, values, null, null)
            uri
        }.onFailure {
            Diag.log("SAVE", "insert failed $name: ${it.message}")
            runCatching { resolver.delete(uri, null, null) }
        }.getOrNull()
    }

    private fun uniqueFile(dir: File, name: String): File {
        var candidate = File(dir, name)
        if (!candidate.exists()) return candidate
        val dot = name.lastIndexOf('.')
        val stem = if (dot > 0) name.substring(0, dot) else name
        val ext = if (dot > 0) name.substring(dot) else ""
        var i = 1
        while (candidate.exists()) {
            candidate = File(dir, "$stem ($i)$ext")
            i++
        }
        return candidate
    }

    private fun mimeOf(item: MediaItem): String = when {
        item.kind == MediaKind.VIDEO -> if (item.name.endsWith(".mov", true)) "video/quicktime" else "video/mp4"
        item.kind == MediaKind.RAW -> "image/x-nikon-nef"
        item.name.endsWith(".heif", true) || item.name.endsWith(".heic", true) -> "image/heif"
        else -> "image/jpeg"
    }
}

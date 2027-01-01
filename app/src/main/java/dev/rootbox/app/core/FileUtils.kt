package dev.rootbox.app.core

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import java.io.File
import java.io.FileOutputStream

object FileUtils {
    fun readTextFromUri(context: Context, uri: Uri, maxBytes: Int = 4 * 1024 * 1024): Result<String> {
        return runCatching {
            context.contentResolver.openInputStream(uri)?.use { input ->
                val data = input.readBytes()
                if (data.size > maxBytes) {
                    throw IllegalStateException("File exceeds ${maxBytes / (1024 * 1024)} MB safety limit.")
                }
                data.toString(Charsets.UTF_8)
            } ?: throw IllegalStateException("Could not open selected file.")
        }
    }

    fun writeTextToUri(context: Context, uri: Uri, content: String): Result<Unit> {
        return runCatching {
            context.contentResolver.openOutputStream(uri, "wt")?.use { output ->
                output.write(content.toByteArray(Charsets.UTF_8))
                output.flush()
            } ?: throw IllegalStateException("Could not write to selected location.")
        }
    }

    fun copyUriToCacheFile(context: Context, uri: Uri, fileName: String): Result<File> {
        return runCatching {
            val safeName = fileName.replace(Regex("[^A-Za-z0-9._-]"), "_").ifBlank { "upload.bin" }
            val outDir = File(context.cacheDir, "staged").apply { mkdirs() }
            val outFile = File(outDir, safeName)
            context.contentResolver.openInputStream(uri)?.use { input ->
                FileOutputStream(outFile).use { output ->
                    input.copyTo(output)
                }
            } ?: throw IllegalStateException("Could not read selected file.")
            outFile
        }
    }

    fun getDisplayName(context: Context, uri: Uri): String {
        return runCatching {
            context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
                if (cursor.moveToFirst()) {
                    val idx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                    if (idx >= 0) cursor.getString(idx) else null
                } else null
            }
        }.getOrNull() ?: uri.lastPathSegment?.substringAfterLast('/') ?: "file"
    }
}

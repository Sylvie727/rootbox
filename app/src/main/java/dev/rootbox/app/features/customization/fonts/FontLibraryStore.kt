package dev.rootbox.app.features.customization.fonts

import android.content.Context
import android.graphics.Typeface
import android.net.Uri
import android.provider.OpenableColumns
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.security.MessageDigest
import java.util.UUID

sealed class FontImportResult {
    data class Success(val font: ImportedFont, val alreadyExisted: Boolean) : FontImportResult()
    data class Failure(val message: String) : FontImportResult()
}

class FontLibraryStore(private val context: Context) {

    private val libraryDir: File
        get() = File(context.filesDir, "fonts_library").apply { mkdirs() }

    private val indexFile: File
        get() = File(libraryDir, "index.json")

    fun loadAll(): List<ImportedFont> {
        if (!indexFile.exists()) return emptyList()
        return try {
            val arr = JSONArray(indexFile.readText())
            buildList {
                for (i in 0 until arr.length()) {
                    val obj = arr.optJSONObject(i) ?: continue
                    val font = fromJson(obj) ?: continue
                    if (File(font.storedPath).exists()) add(font)
                }
            }.sortedByDescending { it.importedAtMs }
        } catch (_: Exception) {
            emptyList()
        }
    }

    fun importFromUri(uri: Uri): FontImportResult {
        val displayName = resolveDisplayName(uri) ?: "ImportedFont.ttf"
        val tempFile = File(context.cacheDir, "font_import_${UUID.randomUUID()}.tmp")
        return try {
            val input = context.contentResolver.openInputStream(uri)
                ?: return FontImportResult.Failure("Could not open the selected file.")
            input.use { src ->
                FileOutputStream(tempFile).use { dst ->
                    val buffer = ByteArray(16 * 1024)
                    var total = 0L
                    while (true) {
                        val read = src.read(buffer)
                        if (read <= 0) break
                        total += read
                        if (total > 40L * 1024L * 1024L) {
                            return FontImportResult.Failure("Font file exceeds the 40 MB safety limit.")
                        }
                        dst.write(buffer, 0, read)
                    }
                }
            }
            importVerifiedFile(tempFile, displayName)
        } catch (e: Exception) {
            FontImportResult.Failure("Failed to import font: ${e.message ?: "Unknown error"}")
        } finally {
            tempFile.delete()
        }
    }

    fun importFromFile(sourceFile: File, displayName: String = sourceFile.name): FontImportResult {
        return importVerifiedFile(sourceFile, displayName)
    }

    private fun importVerifiedFile(tempFile: File, displayName: String): FontImportResult {
        val parsed = FontParser.parse(tempFile, displayName)
        if (parsed is FontParseResult.Invalid) {
            return FontImportResult.Failure(parsed.reason)
        }
        val metadata = (parsed as FontParseResult.Valid).metadata

        val nativeOk = try {
            val tf = Typeface.createFromFile(tempFile)
            tf != null && tf != Typeface.DEFAULT
        } catch (_: Exception) {
            false
        }
        if (!nativeOk) {
            return FontImportResult.Failure(
                "Android could not load this font file with its text renderer. Try another .ttf or .otf file."
            )
        }

        val sha256 = sha256Of(tempFile)
        val existing = loadAll().firstOrNull { it.sha256 == sha256 }
        if (existing != null) {
            return FontImportResult.Success(existing, alreadyExisted = true)
        }

        val id = UUID.randomUUID().toString().take(12)
        val targetFile = File(libraryDir, "$id.${metadata.format.extension}")
        tempFile.copyTo(targetFile, overwrite = true)

        val sanitizedName = sanitizeFileName(displayName, metadata.format.extension)
        val font = ImportedFont(
            id = id,
            fileName = sanitizedName,
            storedPath = targetFile.absolutePath,
            sha256 = sha256,
            metadata = metadata,
            importedAtMs = System.currentTimeMillis()
        )
        saveAll(listOf(font) + loadAll())
        return FontImportResult.Success(font, alreadyExisted = false)
    }

    fun deleteFont(fontId: String): List<ImportedFont> {
        val current = loadAll()
        current.firstOrNull { it.id == fontId }?.let { File(it.storedPath).delete() }
        val updated = current.filterNot { it.id == fontId }
        saveAll(updated)
        return updated
    }

    private fun saveAll(fonts: List<ImportedFont>) {
        val arr = JSONArray()
        fonts.forEach { arr.put(toJson(it)) }
        val tmp = File(libraryDir, "index.json.tmp")
        tmp.writeText(arr.toString(2))
        tmp.renameTo(indexFile)
    }

    private fun toJson(font: ImportedFont): JSONObject = JSONObject().apply {
        put("id", font.id)
        put("fileName", font.fileName)
        put("storedPath", font.storedPath)
        put("sha256", font.sha256)
        put("importedAtMs", font.importedAtMs)
        put("metadata", JSONObject().apply {
            put("format", font.metadata.format.name)
            put("familyName", font.metadata.familyName)
            put("subfamilyName", font.metadata.subfamilyName)
            put("fullName", font.metadata.fullName)
            put("postScriptName", font.metadata.postScriptName)
            put("versionString", font.metadata.versionString)
            put("weightClass", font.metadata.weightClass)
            put("isItalic", font.metadata.isItalic)
            put("isVariable", font.metadata.isVariable)
            put("fileSizeBytes", font.metadata.fileSizeBytes)
        })
    }

    private fun fromJson(obj: JSONObject): ImportedFont? = try {
        val metaObj = obj.getJSONObject("metadata")
        val format = FontFormat.valueOf(metaObj.optString("format", "TTF"))
        ImportedFont(
            id = obj.getString("id"),
            fileName = obj.getString("fileName"),
            storedPath = obj.getString("storedPath"),
            sha256 = obj.getString("sha256"),
            importedAtMs = obj.optLong("importedAtMs", 0L),
            metadata = FontMetadata(
                format = format,
                familyName = metaObj.optString("familyName", "Imported Font"),
                subfamilyName = metaObj.optString("subfamilyName", "Regular"),
                fullName = metaObj.optString("fullName", "Imported Font"),
                postScriptName = metaObj.optString("postScriptName", ""),
                versionString = metaObj.optString("versionString", ""),
                weightClass = metaObj.optInt("weightClass", 400),
                isItalic = metaObj.optBoolean("isItalic", false),
                isVariable = metaObj.optBoolean("isVariable", false),
                fileSizeBytes = metaObj.optLong("fileSizeBytes", 0L)
            )
        )
    } catch (_: Exception) {
        null
    }

    private fun resolveDisplayName(uri: Uri): String? = runCatching {
        context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
            if (cursor.moveToFirst()) {
                val idx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                if (idx >= 0) cursor.getString(idx) else null
            } else null
        }
    }.getOrNull()

    private fun sha256Of(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        file.inputStream().use { input ->
            val buf = ByteArray(16 * 1024)
            while (true) {
                val n = input.read(buf)
                if (n <= 0) break
                digest.update(buf, 0, n)
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }

    private fun sanitizeFileName(raw: String, ext: String): String {
        val base = raw.substringBeforeLast('.').replace(Regex("[^A-Za-z0-9._ -]"), "_").trim()
        return "${base.ifBlank { "Font" }.take(48)}.$ext"
    }
}

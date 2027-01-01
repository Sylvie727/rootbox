package dev.rootbox.app.features.customization.bootanim

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.provider.OpenableColumns
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.security.MessageDigest
import java.util.UUID
import java.util.zip.CRC32
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import java.util.zip.ZipOutputStream

sealed class BootAnimImportResult {
    data class Success(val item: ImportedBootAnim, val alreadyExisted: Boolean) : BootAnimImportResult()
    data class Failure(val message: String) : BootAnimImportResult()
}

class BootAnimStore(private val context: Context) {

    private val libraryDir: File
        get() = File(context.filesDir, "bootanim_library").apply { mkdirs() }

    private val indexFile: File
        get() = File(libraryDir, "index.json")

    fun loadAll(): List<ImportedBootAnim> {
        if (!indexFile.exists()) return emptyList()
        return try {
            val arr = JSONArray(indexFile.readText())
            buildList {
                for (i in 0 until arr.length()) {
                    val obj = arr.optJSONObject(i) ?: continue
                    val item = fromJson(obj) ?: continue
                    if (File(item.storedPath).exists()) add(item)
                }
            }.sortedByDescending { it.importedAtMs }
        } catch (_: Exception) {
            emptyList()
        }
    }

    fun importFromUri(uri: Uri): BootAnimImportResult {
        val displayName = resolveDisplayName(uri) ?: "bootanimation.zip"
        val tempFile = File(context.cacheDir, "bootanim_import_${UUID.randomUUID()}.tmp")
        return try {
            val input = context.contentResolver.openInputStream(uri)
                ?: return BootAnimImportResult.Failure("Could not open selected ZIP file.")
            input.use { src ->
                FileOutputStream(tempFile).use { dst ->
                    val buf = ByteArray(32 * 1024)
                    var total = 0L
                    while (true) {
                        val n = src.read(buf)
                        if (n <= 0) break
                        total += n
                        if (total > BootAnimParser.MAX_ZIP_BYTES) {
                            return BootAnimImportResult.Failure("ZIP exceeds the 100 MB safety limit.")
                        }
                        dst.write(buf, 0, n)
                    }
                }
            }
            importVerifiedFile(tempFile, displayName)
        } catch (e: Exception) {
            BootAnimImportResult.Failure("Failed to import boot animation: ${e.message ?: "Unknown error"}")
        } finally {
            tempFile.delete()
        }
    }

    fun importFromFile(sourceFile: File, displayName: String = sourceFile.name): BootAnimImportResult {
        return importVerifiedFile(sourceFile, displayName, sourceKind = "ZIP")
    }

    fun importConvertedZip(zipFile: File, originalDisplayName: String, sourceKind: BootAnimSourceKind): BootAnimImportResult {
        return importVerifiedFile(zipFile, originalDisplayName, sourceKind = sourceKind.badgeLabel)
    }

    fun stageUriToCache(uri: Uri): Result<Triple<File, String, BootAnimSourceKind>> = runCatching {
        val displayName = resolveDisplayName(uri) ?: "bootanimation"
        val mime = runCatching { context.contentResolver.getType(uri) }.getOrNull()
        val tempFile = File(context.cacheDir, "bootanim_stage_${UUID.randomUUID()}.tmp")
        try {
            val input = context.contentResolver.openInputStream(uri)
                ?: throw IllegalStateException("Could not open selected file.")
            input.use { src ->
                FileOutputStream(tempFile).use { dst ->
                    val buf = ByteArray(32 * 1024)
                    var total = 0L
                    while (true) {
                        val n = src.read(buf)
                        if (n <= 0) break
                        total += n
                        if (total > BootAnimParser.MAX_ZIP_BYTES) {
                            throw IllegalArgumentException("File exceeds the 100 MB safety limit.")
                        }
                        dst.write(buf, 0, n)
                    }
                }
            }
            val header = readHeaderBytes(tempFile)
            val kind = BootAnimMediaConverter.detectSourceKind(displayName, mime, header)
            if (kind == BootAnimSourceKind.UNSUPPORTED) {
                tempFile.delete()
                throw IllegalArgumentException("Unsupported file type. Pick a bootanimation.zip, GIF, or MP4 video.")
            }
            if (kind == BootAnimSourceKind.GIF && tempFile.length() > GifFrameDecoder.MAX_GIF_BYTES) {
                tempFile.delete()
                throw IllegalArgumentException("GIF exceeds the 50 MB safety limit.")
            }
            Triple(tempFile, displayName, kind)
        } catch (e: Exception) {
            tempFile.delete()
            throw e
        }
    }

    fun readHeaderBytes(file: File, maxBytes: Int = 16): ByteArray = runCatching {
        file.inputStream().use { ins ->
            val buf = ByteArray(maxBytes)
            val n = ins.read(buf)
            if (n > 0) buf.copyOf(n) else ByteArray(0)
        }
    }.getOrDefault(ByteArray(0))

    private fun importVerifiedFile(
        tempFile: File,
        rawDisplayName: String,
        sourceKind: String = "ZIP"
    ): BootAnimImportResult {
        val parsed = BootAnimParser.parseZip(tempFile)
        if (parsed is BootAnimParseResult.Invalid) {
            return BootAnimImportResult.Failure(parsed.reason)
        }
        val valid = parsed as BootAnimParseResult.Valid

        val id = UUID.randomUUID().toString().take(12)
        val targetZip = File(libraryDir, "$id.zip")
        var repacked = false

        if (valid.metadata.isStoredUncompressed && !valid.needsDescNormalization) {
            tempFile.copyTo(targetZip, overwrite = true)
        } else {
            // Android's native bootanimation binary requires STORED (uncompressed) entries.
            // Also normalizes desc.txt (LF line endings, trailing newline, inline #RRGGBB).
            repackAsStored(tempFile, targetZip)
            repacked = true
        }

        val sha256 = sha256Of(targetZip)
        val existing = loadAll().firstOrNull { it.sha256 == sha256 }
        if (existing != null) {
            targetZip.delete()
            return BootAnimImportResult.Success(existing, alreadyExisted = true)
        }

        val thumbPath = valid.previewEntryName?.let { entryName ->
            extractThumbnail(targetZip, entryName, File(libraryDir, "${id}_thumb.png"))
        }

        val cleanDisplay = rawDisplayName.substringBeforeLast('.')
            .replace('_', ' ')
            .trim()
            .ifBlank { "Boot Animation" }
            .take(48)

        val item = ImportedBootAnim(
            id = id,
            displayName = cleanDisplay,
            fileName = sanitizeZipName(rawDisplayName),
            storedPath = targetZip.absolutePath,
            thumbnailPath = thumbPath,
            sha256 = sha256,
            metadata = valid.metadata.copy(
                isStoredUncompressed = true,
                wasRepackedStored = repacked,
                fileSizeBytes = targetZip.length(),
                sourceKind = sourceKind
            ),
            importedAtMs = System.currentTimeMillis()
        )
        saveAll(listOf(item) + loadAll())
        return BootAnimImportResult.Success(item, alreadyExisted = false)
    }

    private fun repackAsStored(srcZipFile: File, dstZipFile: File) {
        ZipFile(srcZipFile).use { src ->
            ZipOutputStream(FileOutputStream(dstZipFile).buffered()).use { out ->
                out.setMethod(ZipOutputStream.STORED)
                val entries = src.entries()
                while (entries.hasMoreElements()) {
                    val entry = entries.nextElement()
                    if (entry.isDirectory || !BootAnimParser.isSafeZipEntryPath(entry.name)) continue
                    val rawBytes = src.getInputStream(entry).use { it.readBytes() }
                    val entryName = entry.name.trimStart('/')
                    val data = if (entryName.equals("desc.txt", ignoreCase = true)) {
                        BootAnimParser.normalizeDescTxt(rawBytes.toString(Charsets.UTF_8)).toByteArray(Charsets.UTF_8)
                    } else {
                        rawBytes
                    }
                    val crc = CRC32().apply { update(data) }
                    val stored = ZipEntry(entryName).apply {
                        method = ZipEntry.STORED
                        size = data.size.toLong()
                        compressedSize = data.size.toLong()
                        this.crc = crc.value
                    }
                    out.putNextEntry(stored)
                    out.write(data)
                    out.closeEntry()
                }
            }
        }
    }

    private fun extractThumbnail(zipFile: File, entryName: String, outFile: File): String? {
        return runCatching {
            ZipFile(zipFile).use { zip ->
                val entry = zip.getEntry(entryName) ?: return null
                val raw = zip.getInputStream(entry).use { it.readBytes() }
                val opts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                BitmapFactory.decodeByteArray(raw, 0, raw.size, opts)
                var sample = 1
                val maxSide = maxOf(opts.outWidth, opts.outHeight)
                while (maxSide / sample > 480) sample *= 2

                val decodeOpts = BitmapFactory.Options().apply { inSampleSize = sample }
                val bitmap = BitmapFactory.decodeByteArray(raw, 0, raw.size, decodeOpts) ?: return null
                FileOutputStream(outFile).use { fos ->
                    bitmap.compress(Bitmap.CompressFormat.PNG, 90, fos)
                }
                bitmap.recycle()
                outFile.absolutePath
            }
        }.getOrNull()
    }

    fun deleteItem(id: String): List<ImportedBootAnim> {
        val current = loadAll()
        current.firstOrNull { it.id == id }?.let { item ->
            File(item.storedPath).delete()
            item.thumbnailPath?.let { File(it).delete() }
        }
        val updated = current.filterNot { it.id == id }
        saveAll(updated)
        return updated
    }

    private fun saveAll(items: List<ImportedBootAnim>) {
        val arr = JSONArray()
        items.forEach { arr.put(toJson(it)) }
        val tmp = File(libraryDir, "index.json.tmp")
        tmp.writeText(arr.toString(2))
        tmp.renameTo(indexFile)
    }

    private fun toJson(item: ImportedBootAnim): JSONObject = JSONObject().apply {
        put("id", item.id)
        put("displayName", item.displayName)
        put("fileName", item.fileName)
        put("storedPath", item.storedPath)
        put("thumbnailPath", item.thumbnailPath ?: "")
        put("sha256", item.sha256)
        put("importedAtMs", item.importedAtMs)
        put("metadata", JSONObject().apply {
            put("width", item.metadata.width)
            put("height", item.metadata.height)
            put("fps", item.metadata.fps)
            put("backgroundHex", item.metadata.backgroundHex ?: "")
            put("totalFrames", item.metadata.totalFrames)
            put("isStoredUncompressed", item.metadata.isStoredUncompressed)
            put("wasRepackedStored", item.metadata.wasRepackedStored)
            put("fileSizeBytes", item.metadata.fileSizeBytes)
            put("sourceKind", item.metadata.sourceKind)
            put("parts", JSONArray().apply {
                item.metadata.parts.forEach { p ->
                    put(JSONObject().apply {
                        put("type", p.type)
                        put("repeatCount", p.repeatCount)
                        put("pauseFrames", p.pauseFrames)
                        put("folder", p.folder)
                        put("frameCount", p.frameCount)
                    })
                }
            })
        })
    }

    private fun fromJson(obj: JSONObject): ImportedBootAnim? = try {
        val metaObj = obj.getJSONObject("metadata")
        val partsArr = metaObj.optJSONArray("parts") ?: JSONArray()
        val parts = buildList {
            for (i in 0 until partsArr.length()) {
                val p = partsArr.optJSONObject(i) ?: continue
                add(
                    BootAnimPart(
                        type = p.optString("type", "p"),
                        repeatCount = p.optInt("repeatCount", 1),
                        pauseFrames = p.optInt("pauseFrames", 0),
                        folder = p.optString("folder", "part0"),
                        frameCount = p.optInt("frameCount", 0)
                    )
                )
            }
        }
        ImportedBootAnim(
            id = obj.getString("id"),
            displayName = obj.optString("displayName", "Boot Animation"),
            fileName = obj.optString("fileName", "bootanimation.zip"),
            storedPath = obj.getString("storedPath"),
            thumbnailPath = obj.optString("thumbnailPath", "").ifBlank { null },
            sha256 = obj.optString("sha256", ""),
            importedAtMs = obj.optLong("importedAtMs", 0L),
            metadata = BootAnimMetadata(
                width = metaObj.optInt("width", 1080),
                height = metaObj.optInt("height", 2400),
                fps = metaObj.optInt("fps", 30),
                backgroundHex = metaObj.optString("backgroundHex", "").ifBlank { null },
                parts = parts,
                totalFrames = metaObj.optInt("totalFrames", 0),
                isStoredUncompressed = metaObj.optBoolean("isStoredUncompressed", true),
                wasRepackedStored = metaObj.optBoolean("wasRepackedStored", false),
                fileSizeBytes = metaObj.optLong("fileSizeBytes", 0L),
                sourceKind = metaObj.optString("sourceKind", "ZIP").ifBlank { "ZIP" }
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
            val buf = ByteArray(32 * 1024)
            while (true) {
                val n = input.read(buf)
                if (n <= 0) break
                digest.update(buf, 0, n)
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }

    private fun sanitizeZipName(raw: String): String {
        val base = raw.substringBeforeLast('.').replace(Regex("[^A-Za-z0-9._ -]"), "_").trim()
        return "${base.ifBlank { "bootanimation" }.take(48)}.zip"
    }
}

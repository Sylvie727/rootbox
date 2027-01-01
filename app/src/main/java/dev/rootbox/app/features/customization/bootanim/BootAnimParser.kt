package dev.rootbox.app.features.customization.bootanim

import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipFile

sealed class BootAnimParseResult {
    data class Valid(
        val metadata: BootAnimMetadata,
        val previewEntryName: String?,
        val needsDescNormalization: Boolean = false
    ) : BootAnimParseResult()
    data class Invalid(val reason: String) : BootAnimParseResult()
}

object BootAnimParser {
    const val MAX_ZIP_BYTES = 100L * 1024L * 1024L // 100 MB safety cap
    private const val MIN_ZIP_BYTES = 128L
    private const val MAX_ENTRIES = 4000
    private const val MAX_UNCOMPRESSED_BYTES = 350L * 1024L * 1024L

    private val IMAGE_EXTENSIONS = setOf("png", "jpg", "jpeg", "webp")
    private val HEX_BG_REGEX = Regex("^#?[0-9A-Fa-f]{6}$")

    /**
     * Normalizes desc.txt for strict compatibility with AOSP BootAnimation::parseAnimationDesc():
     * - Converts CRLF/CR to LF
     * - Folds standalone #RRGGBB lines onto part lines (p/c/f), since AOSP ignores standalone hex lines
     * - Always guarantees a trailing '\n' (AOSP stops parsing at strstr(s, "\n") == nullptr)
     */
    fun normalizeDescTxt(raw: String): String {
        val lf = raw.replace("\r\n", "\n").replace("\r", "\n")
        val lines = lf.lineSequence()
            .map { it.trim() }
            .filter { it.isNotEmpty() && (!it.startsWith("#") || HEX_BG_REGEX.matches(it)) }
            .toList()
        if (lines.isEmpty()) return lf.trimEnd() + "\n"

        var pendingHex: String? = null
        val out = mutableListOf<String>()
        out.add(lines.first())
        for (i in 1 until lines.size) {
            val line = lines[i]
            val tokens = line.split(Regex("\\s+"))
            if (tokens.size == 1 && HEX_BG_REGEX.matches(tokens[0])) {
                pendingHex = if (tokens[0].startsWith("#")) tokens[0] else "#${tokens[0]}"
                continue
            }
            val first = tokens.firstOrNull()
            if ((first == "p" || first == "c" || first == "f") && tokens.size >= 4) {
                val hasInlineHex = tokens.drop(4).any { it.startsWith("#") && HEX_BG_REGEX.matches(it) }
                if (!hasInlineHex && pendingHex != null) {
                    val insertIdx = if (first == "f" && tokens.size >= 5 && tokens[4].toIntOrNull() != null) 5 else 4
                    val mutable = tokens.toMutableList()
                    mutable.add(insertIdx.coerceAtMost(mutable.size), pendingHex)
                    out.add(mutable.joinToString(" "))
                } else {
                    out.add(tokens.joinToString(" "))
                }
            } else {
                out.add(line)
            }
        }
        return out.joinToString("\n") + "\n"
    }

    fun parseDescTxt(raw: String): Result<Triple<Triple<Int, Int, Int>, String?, List<BootAnimPart>>> = runCatching {
        val lines = raw.lineSequence()
            .map { it.trim() }
            .filter { it.isNotEmpty() && (!it.startsWith("#") || HEX_BG_REGEX.matches(it)) }
            .toList()
        if (lines.isEmpty()) throw IllegalArgumentException("desc.txt is empty.")

        val headerTokens = lines.first().split(Regex("\\s+"))
        if (headerTokens.size < 3) {
            throw IllegalArgumentException("desc.txt header must be '<width> <height> <fps>'.")
        }
        val width = headerTokens[0].toIntOrNull()
            ?: throw IllegalArgumentException("Invalid boot animation width '${headerTokens[0]}'.")
        val height = headerTokens[1].toIntOrNull()
            ?: throw IllegalArgumentException("Invalid boot animation height '${headerTokens[1]}'.")
        val fps = headerTokens[2].toIntOrNull()
            ?: throw IllegalArgumentException("Invalid boot animation FPS '${headerTokens[2]}'.")

        if (width !in 64..8192 || height !in 64..8192) {
            throw IllegalArgumentException("Resolution ${width}x${height} is outside safe bounds (64–8192).")
        }
        if (fps !in 1..120) {
            throw IllegalArgumentException("FPS $fps is outside safe bounds (1–120).")
        }

        var bgHex: String? = null
        val parts = mutableListOf<BootAnimPart>()

        for (i in 1 until lines.size) {
            val tokens = lines[i].split(Regex("\\s+"))
            if (tokens.isEmpty()) continue
            val first = tokens[0]
            if (tokens.size == 1 && HEX_BG_REGEX.matches(first)) {
                bgHex = if (first.startsWith("#")) first else "#$first"
                continue
            }
            if ((first == "p" || first == "c" || first == "f") && tokens.size >= 4) {
                val count = tokens[1].toIntOrNull() ?: 1
                val pause = tokens[2].toIntOrNull() ?: 0
                val folder = tokens[3].trim('/')
                if (folder.isEmpty() || folder.contains("..") || folder.contains('\\')) {
                    throw IllegalArgumentException("Unsafe part folder path '$folder' in desc.txt.")
                }
                val inlineHex = tokens.drop(4).firstOrNull { it.startsWith("#") && HEX_BG_REGEX.matches(it) }
                if (inlineHex != null && bgHex == null) {
                    bgHex = inlineHex
                }
                parts.add(BootAnimPart(type = first, repeatCount = count.coerceAtLeast(0), pauseFrames = pause.coerceAtLeast(0), folder = folder))
            }
        }
        if (parts.isEmpty()) {
            throw IllegalArgumentException("desc.txt defines no animation part directives (p/c/f).")
        }
        Triple(Triple(width, height, fps), bgHex, parts)
    }

    fun isSafeZipEntryPath(name: String): Boolean {
        if (name.isEmpty() || name.startsWith("/") || name.startsWith("\\")) return false
        if (name.contains('\u0000') || name.contains('\\')) return false
        return name.split('/').none { it == ".." }
    }

    fun parseZip(file: File): BootAnimParseResult {
        if (!file.exists() || !file.isFile) {
            return BootAnimParseResult.Invalid("Selected file does not exist.")
        }
        val size = file.length()
        if (size < MIN_ZIP_BYTES) {
            return BootAnimParseResult.Invalid("File is too small to be a valid bootanimation.zip.")
        }
        if (size > MAX_ZIP_BYTES) {
            return BootAnimParseResult.Invalid("ZIP exceeds the 100 MB safety limit.")
        }

        return try {
            ZipFile(file).use { zip ->
                val entries = zip.entries()
                var count = 0
                var totalUncompressed = 0L
                var allStored = true
                var descEntry: ZipEntry? = null
                val folderFrames = HashMap<String, MutableList<String>>()

                while (entries.hasMoreElements()) {
                    val entry = entries.nextElement()
                    count++
                    if (count > MAX_ENTRIES) {
                        return BootAnimParseResult.Invalid("ZIP contains too many entries (max $MAX_ENTRIES).")
                    }
                    if (!isSafeZipEntryPath(entry.name)) {
                        return BootAnimParseResult.Invalid("ZIP contains an unsafe path entry: ${entry.name}")
                    }
                    if (entry.isDirectory) continue

                    val entrySize = entry.size
                    if (entrySize > 0) {
                        totalUncompressed += entrySize
                        if (totalUncompressed > MAX_UNCOMPRESSED_BYTES) {
                            return BootAnimParseResult.Invalid("ZIP uncompressed content exceeds 350 MB safety cap.")
                        }
                    }

                    if (entry.method != ZipEntry.STORED) {
                        allStored = false
                    }

                    val normalizedName = entry.name.trimStart('/')
                    if (normalizedName.equals("desc.txt", ignoreCase = true)) {
                        descEntry = entry
                    } else if (normalizedName.contains('/')) {
                        val folder = normalizedName.substringBeforeLast('/').trim('/')
                        val ext = normalizedName.substringAfterLast('.', "").lowercase()
                        if (ext in IMAGE_EXTENSIONS) {
                            folderFrames.getOrPut(folder) { mutableListOf() }.add(normalizedName)
                        }
                    }
                }

                val desc = descEntry
                    ?: return BootAnimParseResult.Invalid("Missing desc.txt at the root of bootanimation.zip.")
                val descText = zip.getInputStream(desc).bufferedReader(Charsets.UTF_8).use { it.readText() }
                val normalizedDesc = normalizeDescTxt(descText)
                val needsDescNorm = descText != normalizedDesc
                val parsed = parseDescTxt(descText)
                    .getOrElse { return BootAnimParseResult.Invalid(it.message ?: "Invalid desc.txt.") }

                val (dims, bgHex, rawParts) = parsed
                var totalFrames = 0
                var previewEntry: String? = null
                val enrichedParts = rawParts.map { part ->
                    val frames = folderFrames[part.folder]?.sorted().orEmpty()
                    if (previewEntry == null && frames.isNotEmpty()) {
                        previewEntry = frames.first()
                    }
                    totalFrames += frames.size
                    part.copy(frameCount = frames.size)
                }

                if (totalFrames == 0) {
                    return BootAnimParseResult.Invalid(
                        "No valid PNG/JPG/WEBP frame images found matching the folders in desc.txt."
                    )
                }

                BootAnimParseResult.Valid(
                    metadata = BootAnimMetadata(
                        width = dims.first,
                        height = dims.second,
                        fps = dims.third,
                        backgroundHex = bgHex,
                        parts = enrichedParts,
                        totalFrames = totalFrames,
                        isStoredUncompressed = allStored,
                        wasRepackedStored = false,
                        fileSizeBytes = size
                    ),
                    previewEntryName = previewEntry,
                    needsDescNormalization = needsDescNorm
                )
            }
        } catch (e: Exception) {
            BootAnimParseResult.Invalid("Could not read ZIP file: ${e.message ?: "Corrupted archive"}")
        }
    }
}

package dev.rootbox.app.features.files

import java.util.Locale

object FileExplorerParsers {

    val DEFAULT_BOOKMARKS = listOf(
        FileBookmark("Root", "/"),
        FileBookmark("SDCard", "/sdcard"),
        FileBookmark("Data", "/data"),
        FileBookmark("ADB Root", "/data/adb"),
        FileBookmark("Modules", "/data/adb/modules"),
        FileBookmark("System", "/system"),
        FileBookmark("Product", "/product"),
        FileBookmark("Vendor", "/vendor"),
        FileBookmark("Etc", "/etc"),
        FileBookmark("Tmp", "/data/local/tmp")
    )

    private val PROTECTED_ROOTS = setOf(
        "/",
        "/system",
        "/system_ext",
        "/vendor",
        "/product",
        "/odm",
        "/apex",
        "/data",
        "/data/adb",
        "/data/adb/modules",
        "/data/app",
        "/data/data",
        "/data/system",
        "/data/user",
        "/data/user_de",
        "/proc",
        "/sys",
        "/dev",
        "/etc",
        "/boot",
        "/metadata",
        "/mnt",
        "/storage",
        "/sdcard"
    )

    private val READ_ONLY_PREFIXES = listOf("/proc", "/sys", "/dev")
    private val OCTAL_REGEX = Regex("^0?[0-7]{3,4}$")
    private val CHOWN_REGEX = Regex("^[A-Za-z0-9_.-]+(:[A-Za-z0-9_.-]+)?$")

    private val ISO_DATE_LINE = Regex(
        "^([dbclps\\-][rwxstST\\-]{9}[+@.]?)\\s+\\d+\\s+(\\S+)\\s+(\\S+)\\s+(?:(\\d+,\\s*\\d+)|(\\d+))\\s+(\\d{4}-\\d{2}-\\d{2}\\s+\\d{2}:\\d{2}(?::\\d{2})?(?:\\.\\d+)?(?:\\s+[+-]\\d{4})?)\\s+(.*)$"
    )

    private val TRAD_DATE_LINE = Regex(
        "^([dbclps\\-][rwxstST\\-]{9}[+@.]?)\\s+\\d+\\s+(\\S+)\\s+(\\S+)\\s+(?:(\\d+,\\s*\\d+)|(\\d+))\\s+([A-Z][a-z]{2}\\s+\\d{1,2}\\s+(?:\\d{2}:\\d{2}|\\d{4}))\\s+(.*)$"
    )

    fun normalizePath(raw: String): String {
        val trimmed = raw.trim().replace('\\', '/')
        if (trimmed.isBlank() || trimmed == "/") return "/"
        val parts = mutableListOf<String>()
        for (segment in trimmed.split('/')) {
            when {
                segment.isEmpty() || segment == "." -> continue
                segment == ".." -> if (parts.isNotEmpty()) parts.removeAt(parts.lastIndex)
                else -> parts.add(segment)
            }
        }
        return if (parts.isEmpty()) "/" else "/" + parts.joinToString("/")
    }

    fun parentPath(path: String): String {
        val norm = normalizePath(path)
        if (norm == "/") return "/"
        val idx = norm.lastIndexOf('/')
        return if (idx <= 0) "/" else norm.substring(0, idx)
    }

    fun joinPath(dir: String, name: String): String {
        val base = normalizePath(dir)
        val cleanName = name.trim().trimStart('/')
        if (cleanName.isEmpty()) return base
        return if (base == "/") "/$cleanName" else "$base/$cleanName"
    }

    fun isProtectedSystemPath(path: String): Boolean {
        val norm = normalizePath(path)
        return norm in PROTECTED_ROOTS
    }

    fun isVirtualReadOnlyPath(path: String): Boolean {
        val norm = normalizePath(path)
        return READ_ONLY_PREFIXES.any { norm == it || norm.startsWith("$it/") }
    }

    fun isValidEntryName(name: String): Boolean {
        if (name.isBlank() || name == "." || name == "..") return false
        if (name.contains('/') || name.contains('\u0000') || name.contains('\n')) return false
        return name.length <= 255
    }

    fun isValidChmodOctal(raw: String): Boolean = OCTAL_REGEX.matches(raw.trim())

    fun normalizeChmodOctal(raw: String): String {
        val t = raw.trim()
        return if (t.length == 3) "0$t" else t
    }

    fun isValidChownSpec(raw: String): Boolean = CHOWN_REGEX.matches(raw.trim())

    fun symbolicModeToOctal(mode: String): String {
        if (mode.length < 10) return "0644"
        val chars = mode.substring(1, 10)
        var special = 0
        var owner = 0
        var group = 0
        var other = 0

        if (chars[0] == 'r') owner += 4
        if (chars[1] == 'w') owner += 2
        when (chars[2]) {
            'x' -> owner += 1
            's' -> { owner += 1; special += 4 }
            'S' -> special += 4
        }

        if (chars[3] == 'r') group += 4
        if (chars[4] == 'w') group += 2
        when (chars[5]) {
            'x' -> group += 1
            's' -> { group += 1; special += 2 }
            'S' -> special += 2
        }

        if (chars[6] == 'r') other += 4
        if (chars[7] == 'w') other += 2
        when (chars[8]) {
            'x' -> other += 1
            't' -> { other += 1; special += 1 }
            'T' -> special += 1
        }
        return "$special$owner$group$other"
    }

    fun formatFileSize(bytes: Long): String {
        if (bytes < 0) return "—"
        if (bytes < 1024) return "$bytes B"
        val kb = bytes / 1024.0
        if (kb < 1024) return String.format(Locale.US, "%.1f KB", kb)
        val mb = kb / 1024.0
        if (mb < 1024) return String.format(Locale.US, "%.1f MB", mb)
        val gb = mb / 1024.0
        return String.format(Locale.US, "%.2f GB", gb)
    }

    fun parseLsOutput(directory: String, raw: String): List<RootFileEntry> {
        val base = normalizePath(directory)
        val result = ArrayList<RootFileEntry>(64)

        for (line in raw.lineSequence()) {
            val trimmed = line.trimEnd('\r')
            if (trimmed.isBlank() || trimmed.startsWith("total ")) continue

            val match = ISO_DATE_LINE.matchEntire(trimmed) ?: TRAD_DATE_LINE.matchEntire(trimmed) ?: continue
            val modeRaw = match.groupValues[1]
            val owner = match.groupValues[2]
            val group = match.groupValues[3]
            val sizeStr = match.groupValues[5]
            val dateStr = match.groupValues[6].replace(Regex("\\s+"), " ").trim()
            val nameField = match.groupValues[7]

            val type = when (modeRaw.firstOrNull()) {
                'd' -> FileEntryType.DIRECTORY
                '-' -> FileEntryType.FILE
                'l' -> FileEntryType.SYMLINK
                'b' -> FileEntryType.BLOCK_DEVICE
                'c' -> FileEntryType.CHAR_DEVICE
                'p' -> FileEntryType.FIFO
                's' -> FileEntryType.SOCKET
                else -> FileEntryType.OTHER
            }

            val name: String
            val symlinkTarget: String?
            if (type == FileEntryType.SYMLINK) {
                val arrowIdx = nameField.indexOf(" -> ")
                if (arrowIdx >= 0) {
                    name = nameField.substring(0, arrowIdx)
                    symlinkTarget = nameField.substring(arrowIdx + 4)
                } else {
                    name = nameField
                    symlinkTarget = null
                }
            } else {
                name = nameField
                symlinkTarget = null
            }

            if (name.isEmpty() || name == "." || name == "..") continue

            val modeSym = if (modeRaw.length >= 10) modeRaw.substring(0, 10) else modeRaw
            result.add(
                RootFileEntry(
                    name = name,
                    fullPath = joinPath(base, name),
                    type = type,
                    permissionsSymbolic = modeSym,
                    octalMode = symbolicModeToOctal(modeSym),
                    owner = owner,
                    group = group,
                    sizeBytes = sizeStr.toLongOrNull() ?: -1L,
                    modifiedLabel = dateStr,
                    symlinkTarget = symlinkTarget
                )
            )
        }
        return result
    }

    fun sortEntries(entries: List<RootFileEntry>, mode: FileSortMode): List<RootFileEntry> {
        val dirFirst = compareBy<RootFileEntry> { if (it.isDirectory) 0 else 1 }
        val comparator = when (mode) {
            FileSortMode.NAME_ASC -> dirFirst.thenBy { it.nameLower }
            FileSortMode.NAME_DESC -> dirFirst.thenByDescending { it.nameLower }
            FileSortMode.SIZE_DESC -> dirFirst.thenByDescending { it.sizeBytes }.thenBy { it.nameLower }
            FileSortMode.MODIFIED_DESC -> dirFirst.thenByDescending { it.modifiedLabel }.thenBy { it.nameLower }
            FileSortMode.TYPE -> dirFirst.thenBy { it.type.ordinal }.thenBy { it.name.substringAfterLast('.', "").lowercase() }.thenBy { it.nameLower }
        }
        return entries.sortedWith(comparator)
    }

    fun breadcrumbs(path: String): List<Pair<String, String>> {
        val norm = normalizePath(path)
        if (norm == "/") return listOf("/" to "/")
        val crumbs = mutableListOf("/" to "/")
        var acc = ""
        for (seg in norm.trimStart('/').split('/')) {
            if (seg.isEmpty()) continue
            acc = "$acc/$seg"
            crumbs.add(seg to acc)
        }
        return crumbs
    }

    /** Parses octal string like "0755" or "755" into 9 permission booleans (or/ow/ox/gr/gw/gx/tr/tw/tx). */
    fun octalToPermissions(raw: String): BooleanArray {
        val norm = normalizeChmodOctal(raw)
        val last3 = norm.takeLast(3)
        val o = last3.getOrNull(0)?.digitToIntOrNull(8) ?: 6
        val g = last3.getOrNull(1)?.digitToIntOrNull(8) ?: 4
        val t = last3.getOrNull(2)?.digitToIntOrNull(8) ?: 4
        return booleanArrayOf(
            (o and 4) != 0, (o and 2) != 0, (o and 1) != 0,
            (g and 4) != 0, (g and 2) != 0, (g and 1) != 0,
            (t and 4) != 0, (t and 2) != 0, (t and 1) != 0
        )
    }

    fun permissionsToOctal(bits: BooleanArray, special: Int = 0): String {
        val o = (if (bits.getOrElse(0) { false }) 4 else 0) +
            (if (bits.getOrElse(1) { false }) 2 else 0) +
            (if (bits.getOrElse(2) { false }) 1 else 0)
        val g = (if (bits.getOrElse(3) { false }) 4 else 0) +
            (if (bits.getOrElse(4) { false }) 2 else 0) +
            (if (bits.getOrElse(5) { false }) 1 else 0)
        val t = (if (bits.getOrElse(6) { false }) 4 else 0) +
            (if (bits.getOrElse(7) { false }) 2 else 0) +
            (if (bits.getOrElse(8) { false }) 1 else 0)
        return "${special.coerceIn(0, 7)}$o$g$t"
    }
}

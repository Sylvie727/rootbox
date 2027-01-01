package dev.rootbox.app.features.files

enum class FileEntryType {
    DIRECTORY,
    FILE,
    SYMLINK,
    BLOCK_DEVICE,
    CHAR_DEVICE,
    FIFO,
    SOCKET,
    OTHER
}

enum class FileSortMode(val label: String) {
    NAME_ASC("Name A–Z"),
    NAME_DESC("Name Z–A"),
    SIZE_DESC("Largest"),
    MODIFIED_DESC("Newest"),
    TYPE("Type")
}

enum class ClipboardMode {
    COPY,
    MOVE
}

data class FileClipboard(
    val sourcePath: String,
    val sourceName: String,
    val isDirectory: Boolean,
    val mode: ClipboardMode
)

data class RootFileEntry(
    val name: String,
    val fullPath: String,
    val type: FileEntryType,
    val permissionsSymbolic: String,
    val octalMode: String,
    val owner: String,
    val group: String,
    val sizeBytes: Long,
    val modifiedLabel: String,
    val symlinkTarget: String? = null,
    val isHidden: Boolean = name.startsWith(".")
) {
    val nameLower: String = name.lowercase()
    val isDirectory: Boolean get() = type == FileEntryType.DIRECTORY
    val isSymlink: Boolean get() = type == FileEntryType.SYMLINK
    val isProbablyText: Boolean
        get() {
            if (type == FileEntryType.DIRECTORY) return false
            val ext = name.substringAfterLast('.', "").lowercase()
            return ext in TEXT_EXTENSIONS ||
                nameLower in KNOWN_TEXT_NAMES ||
                (sizeBytes in 0..256_000L && ext.isEmpty())
        }

    val isFontFile: Boolean
        get() {
            val ext = name.substringAfterLast('.', "").lowercase()
            return ext == "ttf" || ext == "otf"
        }

    val isBootAnimZip: Boolean
        get() = nameLower.endsWith(".zip") &&
            (nameLower.contains("bootanim") || nameLower.contains("boot_anim") || fullPath.contains("/media/"))

    val isGifOrVideo: Boolean
        get() {
            val ext = name.substringAfterLast('.', "").lowercase()
            return ext in BOOT_ANIM_MEDIA_EXTENSIONS
        }

    val isBootAnimImportable: Boolean
        get() = isBootAnimZip || isGifOrVideo

    private companion object {
        val BOOT_ANIM_MEDIA_EXTENSIONS = setOf("gif", "mp4", "m4v", "mov", "webm", "mkv")
        val TEXT_EXTENSIONS = setOf(
            "txt", "md", "sh", "bash", "zsh", "prop", "conf", "cfg", "ini", "json", "xml",
            "yaml", "yml", "toml", "log", "rc", "csv", "tsv", "py", "kt", "java", "c", "h",
            "cpp", "js", "ts", "css", "html", "sql", "gradle", "kts", "rules", "list", "env",
            "policy", "cil", "te", "fstab", "hosts"
        )
        val KNOWN_TEXT_NAMES = setOf(
            "hosts", "fstab", "build.prop", "default.prop", "cmdline", "version", "cpuinfo",
            "meminfo", "mounts", "filesystems", "modules", "loadavg", "uptime", "stat",
            ".bashrc", ".zshrc", ".profile", ".gitignore", ".nomedia", "customize.sh", "service.sh",
            "post-fs-data.sh", "uninstall.sh", "module.prop"
        )
    }
}

data class FileBookmark(
    val label: String,
    val path: String
)

data class FileDirectoryState(
    val currentPath: String = "/",
    val entries: List<RootFileEntry> = emptyList(),
    val totalRawCount: Int = 0,
    val hiddenCount: Int = 0,
    val isTruncated: Boolean = false,
    val isMountReadOnly: Boolean = false,
    val mountPoint: String = "",
    val errorMessage: String? = null
)

data class FileDetails(
    val entry: RootFileEntry,
    val realPath: String = "",
    val octalMode: String = entry.octalMode,
    val ownerNumeric: String = entry.owner,
    val groupNumeric: String = entry.group,
    val selinuxContext: String = "",
    val sha256: String? = null,
    val exactSizeBytes: Long = entry.sizeBytes
)

data class TextFileBuffer(
    val path: String,
    val name: String,
    val content: String,
    val isReadOnlyHint: Boolean,
    val originalModeOctal: String = ""
)

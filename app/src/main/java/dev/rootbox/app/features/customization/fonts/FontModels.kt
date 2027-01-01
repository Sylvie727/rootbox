package dev.rootbox.app.features.customization.fonts

enum class FontFormat(val extension: String, val label: String) {
    TTF("ttf", "TTF"),
    OTF("otf", "OTF")
}

data class FontMetadata(
    val format: FontFormat,
    val familyName: String,
    val subfamilyName: String,
    val fullName: String,
    val postScriptName: String,
    val versionString: String,
    val weightClass: Int,
    val isItalic: Boolean,
    val isVariable: Boolean,
    val fileSizeBytes: Long
)

data class ImportedFont(
    val id: String,
    val fileName: String,
    val storedPath: String,
    val sha256: String,
    val metadata: FontMetadata,
    val importedAtMs: Long
) {
    val displayName: String
        get() = metadata.familyName.ifBlank { fileName.substringBeforeLast('.') }

    val styleLabel: String
        get() = buildString {
            append(metadata.subfamilyName.ifBlank { "Regular" })
            if (metadata.isVariable && !contains("Variable", ignoreCase = true)) {
                append(" • Variable")
            }
        }
}

enum class FontSlot(
    val id: String,
    val label: String,
    val description: String,
    val required: Boolean = false
) {
    REGULAR("regular", "Regular", "Primary body & UI text", required = true),
    MEDIUM("medium", "Medium", "Subheadings, tabs, buttons"),
    BOLD("bold", "Bold", "Titles, emphasis, strong labels"),
    LIGHT("light", "Light / Thin", "Subtle display text"),
    ITALIC("italic", "Italic", "Slanted body emphasis"),
    BOLD_ITALIC("bold_italic", "Bold Italic", "Strong slanted text"),
    MONOSPACE("monospace", "Monospace", "Code blocks & terminal text")
}

enum class FontModuleStatus(val label: String) {
    NOT_INSTALLED("Stock / Not Installed"),
    ACTIVE("Active"),
    DISABLED("Disabled (Stock)"),
    PENDING_REMOVAL("Pending Removal (Reboot)"),
    PENDING_REBOOT("Installed (Reboot to Apply)")
}

enum class TargetPartition(val moduleSubDir: String, val systemDir: String) {
    SYSTEM("system/fonts", "/system/fonts"),
    PRODUCT("system/product/fonts", "/product/fonts")
}

enum class TargetCategory(val label: String) {
    SYSTEM_UI("System UI"),
    OEM_BRAND("OEM Brand"),
    MONOSPACE("Monospace"),
    LOCK_CLOCK("Lock Clock")
}

data class FontTarget(
    val fileName: String,
    val partition: TargetPartition,
    val category: TargetCategory,
    val preferredSlot: FontSlot
) {
    val moduleRelativePath: String get() = "${partition.moduleSubDir}/$fileName"
    val absoluteSystemPath: String get() = "${partition.systemDir}/$fileName"
}

data class PlannedFontReplacement(
    val target: FontTarget,
    val sourceFilePath: String,
    val sourceDisplayName: String
)

data class FontApplyConfig(
    val quickMode: Boolean = true,
    val quickFontId: String? = null,
    val slotAssignments: Map<FontSlot, String> = emptyMap(),
    val includeSystemUi: Boolean = true,
    val includeOemBrandFonts: Boolean = true,
    val includeMonospace: Boolean = false,
    val includeLockClock: Boolean = false
)

data class ActiveFontModuleInfo(
    val fontName: String,
    val appliedAtMs: Long,
    val fileCount: Int,
    val modeLabel: String,
    val status: FontModuleStatus
)

data class FontEnvironmentState(
    val status: FontModuleStatus = FontModuleStatus.NOT_INSTALLED,
    val activeModule: ActiveFontModuleInfo? = null,
    val hasStockBackup: Boolean = false,
    val detectedTargets: List<FontTarget> = emptyList(),
    val oemFontFamily: String? = null,
    val isProbed: Boolean = false
)

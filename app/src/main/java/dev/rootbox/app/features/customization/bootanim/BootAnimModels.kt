package dev.rootbox.app.features.customization.bootanim

enum class BootAnimModuleStatus(val label: String) {
    NOT_INSTALLED("Stock / Not Installed"),
    ACTIVE("Active"),
    DISABLED("Disabled (Stock)"),
    PENDING_REMOVAL("Pending Removal (Reboot)"),
    PENDING_REBOOT("Installed (Reboot to Apply)")
}

data class BootAnimPart(
    val type: String, // "p", "c", "f"
    val repeatCount: Int, // 0 = loop until boot finishes
    val pauseFrames: Int,
    val folder: String,
    val frameCount: Int = 0
)

data class BootAnimMetadata(
    val width: Int,
    val height: Int,
    val fps: Int,
    val backgroundHex: String? = null,
    val parts: List<BootAnimPart> = emptyList(),
    val totalFrames: Int = 0,
    val isStoredUncompressed: Boolean = true,
    val wasRepackedStored: Boolean = false,
    val fileSizeBytes: Long = 0L,
    val sourceKind: String = "ZIP"
) {
    val resolutionLabel: String get() = "${width}×${height}"
    val durationEstimateSec: Float get() = if (fps > 0) totalFrames.toFloat() / fps.toFloat() else 0f
}

data class ImportedBootAnim(
    val id: String,
    val displayName: String,
    val fileName: String,
    val storedPath: String,
    val thumbnailPath: String?,
    val sha256: String,
    val metadata: BootAnimMetadata,
    val importedAtMs: Long
)

data class ActiveBootAnimInfo(
    val name: String,
    val targetSystemPath: String,
    val resolution: String,
    val fps: Int,
    val appliedAtMs: Long,
    val status: BootAnimModuleStatus
)

data class BootAnimEnvironmentState(
    val status: BootAnimModuleStatus = BootAnimModuleStatus.NOT_INSTALLED,
    val activeModule: ActiveBootAnimInfo? = null,
    val detectedTargetPath: String = "/product/media/bootanimation.zip",
    val detectedTargetPaths: List<String> = emptyList(),
    val activeThemeProp: String = "",
    val apexOverridePath: String? = null,
    val isOverlayMounted: Boolean? = null,
    val bootLogSummary: String = "",
    val stockFileExists: Boolean = false,
    val isProbed: Boolean = false
) {
    val effectiveTargets: List<String>
        get() = detectedTargetPaths.ifEmpty { listOf(detectedTargetPath) }
}

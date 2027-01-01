package dev.rootbox.app.core

object RootDetector {

    data class ProbeOutput(
        val magiskVersion: String = "",
        val ksudVersion: String = "",
        val apdVersion: String = "",
        val suVersion: String = "",
        val hasMagiskDir: Boolean = false,
        val hasKsuDir: Boolean = false,
        val hasApatchDir: Boolean = false,
        val hasSuperSuBinary: Boolean = false,
        val hasModulesDir: Boolean = false,
        val resetpropPath: String = "",
        val busyboxPath: String = "",
        val selinuxMode: String = "Unknown",
        val kernelVersion: String = "",
        val uptimeSeconds: Long = -1L,
        val hasMagiskCli: Boolean = false,
        val hasKsudCli: Boolean = false,
        val hasApdCli: Boolean = false
    )

    fun classifyManager(probe: ProbeOutput): Pair<RootManager, String> {
        val magiskV = probe.magiskVersion.trim()
        if (magiskV.isNotBlank() || probe.hasMagiskDir) {
            return RootManager.MAGISK to magiskV.ifBlank { "Installed" }
        }

        val ksudV = probe.ksudVersion.trim()
        if (ksudV.isNotBlank() || probe.hasKsuDir) {
            val lower = ksudV.lowercase()
            val mgr = when {
                lower.contains("sukisu") -> RootManager.SUKISU
                lower.contains("next") || lower.contains("ksun") -> RootManager.KERNELSU_NEXT
                else -> RootManager.KERNELSU
            }
            return mgr to ksudV.ifBlank { "Installed" }
        }

        val apdV = probe.apdVersion.trim()
        if (apdV.isNotBlank() || probe.hasApatchDir) {
            return RootManager.APATCH to apdV.ifBlank { "Installed" }
        }

        val suV = probe.suVersion.trim()
        val suLower = suV.lowercase()
        if (suLower.contains("supersu") || probe.hasSuperSuBinary) {
            return RootManager.SUPERSU to suV.ifBlank { "SuperSU" }
        }
        if (suLower.contains("lineage") || suLower.contains("cm-su") || suLower.contains("addonsu")) {
            return RootManager.LINEAGE_SU to suV.ifBlank { "Built-in su" }
        }

        return RootManager.GENERIC_SU to suV.ifBlank { "uid=0 granted" }
    }

    fun chooseModuleBackend(probe: ProbeOutput, manager: RootManager): ModuleInstallBackend {
        return when {
            manager == RootManager.MAGISK && probe.hasMagiskCli -> ModuleInstallBackend.MAGISK_CLI
            (manager == RootManager.KERNELSU ||
                manager == RootManager.KERNELSU_NEXT ||
                manager == RootManager.SUKISU) && probe.hasKsudCli -> ModuleInstallBackend.KSU_CLI
            manager == RootManager.APATCH && probe.hasApdCli -> ModuleInstallBackend.APATCH_CLI
            probe.hasMagiskCli -> ModuleInstallBackend.MAGISK_CLI
            probe.hasKsudCli -> ModuleInstallBackend.KSU_CLI
            probe.hasApdCli -> ModuleInstallBackend.APATCH_CLI
            probe.hasModulesDir -> ModuleInstallBackend.SYSTEMLESS_DIR
            else -> ModuleInstallBackend.NONE
        }
    }

    fun formatUptime(seconds: Long): String {
        if (seconds < 0) return "—"
        val days = seconds / 86400
        val hours = (seconds % 86400) / 3600
        val mins = (seconds % 3600) / 60
        return buildString {
            if (days > 0) append("${days}d ")
            if (hours > 0 || days > 0) append("${hours}h ")
            append("${mins}m")
        }.trim()
    }

    fun parseKeyValueSections(raw: String): Map<String, String> {
        val map = mutableMapOf<String, String>()
        var currentKey: String? = null
        val buffer = StringBuilder()

        fun flush() {
            val k = currentKey ?: return
            map[k] = buffer.toString().trim()
            buffer.setLength(0)
        }

        raw.lineSequence().forEach { line ->
            val trimmed = line.trim()
            if (trimmed.startsWith("<<<") && trimmed.endsWith(">>>") && trimmed.length > 6) {
                flush()
                currentKey = trimmed.substring(3, trimmed.length - 3)
            } else if (currentKey != null) {
                if (buffer.isNotEmpty()) buffer.append('\n')
                buffer.append(line)
            }
        }
        flush()
        return map
    }
}

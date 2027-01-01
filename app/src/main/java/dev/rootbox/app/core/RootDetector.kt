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

    data class RomProbeInput(
        val manufacturer: String = "",
        val model: String = "",
        val displayId: String = "",
        val incremental: String = "",
        val flavor: String = "",
        val description: String = "",
        val fingerprint: String = "",
        val buildUser: String = "",
        val buildHost: String = "",
        val buildTags: String = "",
        val modVersion: String = "",
        val props: Map<String, String> = emptyMap(),
        val hasGrapheneosMarker: Boolean = false,
        val hasCalyxosMarker: Boolean = false,
        val hasHardenedMalloc: Boolean = false
    )

    fun classifyRom(input: RomProbeInput): RomInfo {
        fun prop(key: String): String = input.props[key].orEmpty().trim()
        val haystack = buildString {
            append(input.displayId).append(' ')
            append(input.flavor).append(' ')
            append(input.description).append(' ')
            append(input.fingerprint).append(' ')
            append(input.buildUser).append(' ')
            append(input.buildHost).append(' ')
            append(input.modVersion).append(' ')
            input.props.values.forEach { append(it).append(' ') }
        }.lowercase()

        val grapheneVersion = prop("ro.grapheneos.version")
            .ifBlank { prop("ro.grapheneos.build_number") }
        val hasGrapheneBuildNum = Regex("^20\\d{8}$").matches(input.incremental.trim()) ||
            Regex("^20\\d{8}$").matches(input.displayId.trim())
        if (
            grapheneVersion.isNotBlank() ||
            input.hasGrapheneosMarker ||
            haystack.contains("grapheneos") ||
            input.buildUser.equals("grapheneos", ignoreCase = true) ||
            input.buildHost.contains("grapheneos", ignoreCase = true) ||
            (input.hasHardenedMalloc && hasGrapheneBuildNum)
        ) {
            val ver = grapheneVersion
                .ifBlank { input.incremental.trim().takeIf { Regex("^20\\d{8}$").matches(it) }.orEmpty() }
                .ifBlank { input.displayId.trim() }
            return RomInfo(
                family = RomFamily.GRAPHENEOS,
                name = "GrapheneOS",
                version = ver,
                isHardenedMalloc = input.hasHardenedMalloc
            )
        }

        val calyxVer = prop("ro.calyxos.version")
        if (calyxVer.isNotBlank() || input.hasCalyxosMarker || haystack.contains("calyxos")) {
            return RomInfo(RomFamily.CALYXOS, "CalyxOS", calyxVer.ifBlank { input.displayId }, input.hasHardenedMalloc)
        }

        val divestVer = prop("ro.divestos.version")
        if (divestVer.isNotBlank() || haystack.contains("divestos")) {
            return RomInfo(RomFamily.DIVESTOS, "DivestOS", divestVer.ifBlank { input.displayId }, input.hasHardenedMalloc)
        }

        val lineageVer = prop("ro.lineage.display.version").ifBlank { prop("ro.lineage.version") }
            .ifBlank { prop("ro.cm.version") }
        if (haystack.contains("foundation.e") || haystack.contains("/e/os") || lineageVer.startsWith("e-", ignoreCase = true)) {
            return RomInfo(RomFamily.E_OS, "/e/OS", lineageVer.ifBlank { input.displayId }, input.hasHardenedMalloc)
        }

        val crDroidVer = prop("ro.crdroid.display.version").ifBlank { prop("ro.crdroid.version") }
        if (crDroidVer.isNotBlank() || haystack.contains("crdroid")) {
            return RomInfo(RomFamily.CRDROID, "crDroid", crDroidVer.ifBlank { input.displayId }, input.hasHardenedMalloc)
        }

        val rrVer = prop("ro.rr.version").ifBlank { prop("ro.resurrection.version") }
        if (rrVer.isNotBlank() || haystack.contains("resurrection") || haystack.contains("rr_")) {
            return RomInfo(RomFamily.RESURRECTION_REMIX, "Resurrection Remix", rrVer.ifBlank { input.displayId }, input.hasHardenedMalloc)
        }

        val evoVer = prop("ro.evolution.build.version").ifBlank { prop("ro.evolution.version") }
        if (evoVer.isNotBlank() || haystack.contains("evolution_x") || haystack.contains("evolutionx") || haystack.contains("evolution-x")) {
            return RomInfo(RomFamily.EVOLUTION_X, "Evolution X", evoVer.ifBlank { input.displayId }, input.hasHardenedMalloc)
        }

        val derpVer = prop("ro.derpfest.version")
        if (derpVer.isNotBlank() || haystack.contains("derpfest")) {
            return RomInfo(RomFamily.DERPFEST, "DerpFest", derpVer.ifBlank { input.displayId }, input.hasHardenedMalloc)
        }

        val risingVer = prop("ro.rising.version")
        if (risingVer.isNotBlank() || haystack.contains("risingos")) {
            return RomInfo(RomFamily.RISINGOS, "RisingOS", risingVer.ifBlank { input.displayId }, input.hasHardenedMalloc)
        }

        val matrixxVer = prop("ro.matrixx.version")
        if (matrixxVer.isNotBlank() || haystack.contains("matrixx")) {
            return RomInfo(RomFamily.MATRIXX, "Project Matrixx", matrixxVer.ifBlank { input.displayId }, input.hasHardenedMalloc)
        }

        val paVer = prop("ro.pa.version").ifBlank { prop("ro.aospa.version") }
        if (paVer.isNotBlank() || haystack.contains("aospa") || haystack.contains("paranoid")) {
            return RomInfo(RomFamily.PARANOID_ANDROID, "Paranoid Android", paVer.ifBlank { input.displayId }, input.hasHardenedMalloc)
        }

        val pixelOsVer = prop("ro.pixelos.version")
        if (pixelOsVer.isNotBlank() || haystack.contains("pixelos")) {
            return RomInfo(RomFamily.PIXEL_OS, "PixelOS", pixelOsVer.ifBlank { input.displayId }, input.hasHardenedMalloc)
        }

        val peVer = prop("ro.pixelexperience.version").ifBlank { prop("org.pixelexperience.version") }
        if (peVer.isNotBlank() || haystack.contains("pixelexperience")) {
            return RomInfo(RomFamily.PIXEL_EXPERIENCE, "Pixel Experience", peVer.ifBlank { input.displayId }, input.hasHardenedMalloc)
        }

        val arrowVer = prop("ro.arrow.version")
        if (arrowVer.isNotBlank() || haystack.contains("arrowos")) {
            return RomInfo(RomFamily.ARROWOS, "ArrowOS", arrowVer.ifBlank { input.displayId }, input.hasHardenedMalloc)
        }

        if (lineageVer.isNotBlank() || haystack.contains("lineageos") || haystack.contains("lineage_")) {
            val cmVer = prop("ro.cm.version").ifBlank { prop("ro.cm.display.version") }
            val isCm = (cmVer.isNotBlank() && prop("ro.lineage.version").isBlank() && prop("ro.lineage.display.version").isBlank()) ||
                haystack.contains("cyanogen") || haystack.contains("cm_")
            return if (isCm) {
                RomInfo(RomFamily.CYANOGENMOD, "CyanogenMod", cmVer.ifBlank { lineageVer }.ifBlank { input.displayId }, input.hasHardenedMalloc)
            } else {
                RomInfo(RomFamily.LINEAGEOS, "LineageOS", lineageVer.ifBlank { input.displayId }, input.hasHardenedMalloc)
            }
        }

        val cmOnlyVer = prop("ro.cm.version").ifBlank { prop("ro.cm.display.version") }
        if (cmOnlyVer.isNotBlank() || haystack.contains("cyanogenmod") || haystack.contains("cyanogen")) {
            return RomInfo(RomFamily.CYANOGENMOD, "CyanogenMod", cmOnlyVer.ifBlank { input.displayId }, input.hasHardenedMalloc)
        }

        val oneUi = prop("ro.build.version.oneui")
        if (oneUi.isNotBlank() || input.manufacturer.equals("samsung", ignoreCase = true)) {
            val label = if (oneUi.isNotBlank()) "Samsung One UI" else "Samsung Android"
            return RomInfo(RomFamily.ONEUI, label, oneUi.ifBlank { input.displayId }, input.hasHardenedMalloc)
        }

        val harmonyVer = prop("hw_sc.build.platform.version").ifBlank { prop("ro.build.version.harmonyos") }
        val emuiVer = prop("ro.build.version.emui")
        if (harmonyVer.isNotBlank() || emuiVer.isNotBlank() || input.manufacturer.equals("huawei", ignoreCase = true)) {
            val label = if (harmonyVer.isNotBlank()) "Huawei HarmonyOS" else "Huawei EMUI"
            val ver = harmonyVer.ifBlank { emuiVer }.ifBlank { input.displayId }
            return RomInfo(RomFamily.HUAWEI, label, ver, input.hasHardenedMalloc)
        }

        val vrOsVer = prop("ro.vros.version").ifBlank { prop("ro.build.branch") }
        val isMetaHeadset = input.manufacturer.equals("oculus", ignoreCase = true) ||
            input.manufacturer.equals("meta", ignoreCase = true) ||
            prop("ro.vros.version").isNotBlank() ||
            haystack.contains("com.oculus.") ||
            haystack.contains("horizonos") ||
            haystack.contains("vros") ||
            input.model.contains("quest", ignoreCase = true) && (
                input.manufacturer.equals("oculus", ignoreCase = true) ||
                    input.manufacturer.equals("meta", ignoreCase = true) ||
                    haystack.contains("oculus")
                )
        if (isMetaHeadset) {
            return RomInfo(
                RomFamily.META_HORIZON_OS,
                "Meta Horizon OS",
                vrOsVer.ifBlank { input.displayId },
                input.hasHardenedMalloc
            )
        }

        val hyperOs = prop("ro.mi.os.version.name").ifBlank { prop("ro.miui.ui.version.name") }
        if (hyperOs.isNotBlank()) {
            val label = if (prop("ro.mi.os.version.name").isNotBlank()) "HyperOS" else "MIUI"
            return RomInfo(RomFamily.HYPEROS, label, hyperOs, input.hasHardenedMalloc)
        }

        val oplus = prop("ro.build.version.oplusrom").ifBlank { prop("ro.oxygen.version") }
        if (oplus.isNotBlank()) {
            val label = if (prop("ro.oxygen.version").isNotBlank()) "OxygenOS" else "ColorOS"
            return RomInfo(RomFamily.OXYGENOS, label, oplus, input.hasHardenedMalloc)
        }

        if (input.modVersion.isNotBlank() || input.buildTags.contains("test-keys", ignoreCase = true)) {
            val isPlainAosp = input.flavor.startsWith("aosp_", ignoreCase = true) ||
                input.flavor.startsWith("sdk_", ignoreCase = true) ||
                input.description.contains("aosp_", ignoreCase = true) ||
                input.displayId.startsWith("aosp_", ignoreCase = true)
            if (isPlainAosp && input.modVersion.isBlank()) {
                return RomInfo(RomFamily.AOSP, "AOSP", input.displayId, input.hasHardenedMalloc)
            }
            return RomInfo(
                family = RomFamily.AOSP_CUSTOM,
                name = "Custom AOSP ROM",
                version = input.modVersion.ifBlank { input.displayId },
                isHardenedMalloc = input.hasHardenedMalloc
            )
        }

        if (input.manufacturer.equals("google", ignoreCase = true) && input.model.contains("pixel", ignoreCase = true)) {
            return RomInfo(RomFamily.STOCK_PIXEL, "Stock Pixel Android", input.displayId, input.hasHardenedMalloc)
        }

        val isCleanAosp = input.flavor.startsWith("aosp_", ignoreCase = true) ||
            input.description.startsWith("aosp_", ignoreCase = true) ||
            input.fingerprint.startsWith("Android/aosp_", ignoreCase = true)
        if (isCleanAosp) {
            return RomInfo(RomFamily.AOSP, "AOSP", input.displayId, input.hasHardenedMalloc)
        }

        return RomInfo(RomFamily.UNKNOWN, "Unknown", input.displayId, input.hasHardenedMalloc)
    }

    fun parseRomProps(raw: String): Map<String, String> {
        val map = mutableMapOf<String, String>()
        raw.lineSequence().forEach { line ->
            val idx = line.indexOf('=')
            if (idx > 0) {
                val k = line.substring(0, idx).trim()
                val v = line.substring(idx + 1).trim()
                if (k.isNotEmpty() && v.isNotEmpty()) map[k] = v
            }
        }
        return map
    }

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

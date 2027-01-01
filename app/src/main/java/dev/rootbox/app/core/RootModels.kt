package dev.rootbox.app.core

enum class RootManager(val displayName: String) {
    NONE("No Root"),
    MAGISK("Magisk"),
    KERNELSU("KernelSU"),
    KERNELSU_NEXT("KernelSU Next"),
    SUKISU("SukiSU"),
    APATCH("APatch"),
    SUPERSU("SuperSU"),
    LINEAGE_SU("LineageOS / Built-in su"),
    GENERIC_SU("Generic Root (su)")
}

enum class SuInvocationMode(val displayName: String, val flagSummary: String) {
    AUTO("Auto (Recommended)", "Tries -mm, -M, -c, then stdin"),
    MOUNT_MASTER("Mount Master (-mm)", "su -mm -c sh"),
    LEGACY_MASTER("Legacy Master (-M)", "su -M -c sh"),
    STANDARD_C("Standard (-c sh)", "su -c sh"),
    INTERACTIVE("Plain stdin", "su")
}

enum class ModuleInstallBackend(val displayName: String) {
    MAGISK_CLI("magisk --install-module"),
    KSU_CLI("ksud module install"),
    APATCH_CLI("apd module install"),
    SYSTEMLESS_DIR("/data/adb/modules (manual)"),
    NONE("Unavailable on this root method")
}

data class SuConfig(
    val customSuPath: String = "",
    val invocationMode: SuInvocationMode = SuInvocationMode.AUTO
)

data class ShellResult(
    val exitCode: Int,
    val stdout: String,
    val stderr: String,
    val durationMs: Long = 0L,
    val usedCommand: String = ""
) {
    val isSuccess: Boolean get() = exitCode == 0

    fun combinedOutput(): String {
        return buildString {
            if (stdout.isNotBlank()) append(stdout)
            if (stderr.isNotBlank()) {
                if (isNotEmpty()) append("\n")
                append("[stderr] ").append(stderr)
            }
        }
    }
}

data class RootCapabilities(
    val hasAdbModulesDir: Boolean = false,
    val moduleInstallBackend: ModuleInstallBackend = ModuleInstallBackend.NONE,
    val hasResetprop: Boolean = false,
    val resetpropPath: String = "",
    val hasBusybox: Boolean = false,
    val busyboxPath: String = "",
    val mountMasterSupported: Boolean = false,
    val selinuxMode: String = "Unknown"
)

enum class RomFamily(val displayName: String, val isCustom: Boolean) {
    GRAPHENEOS("GrapheneOS", true),
    CALYXOS("CalyxOS", true),
    LINEAGEOS("LineageOS", true),
    CYANOGENMOD("CyanogenMod", true),
    RESURRECTION_REMIX("Resurrection Remix", true),
    CRDROID("crDroid", true),
    EVOLUTION_X("Evolution X", true),
    DERPFEST("DerpFest", true),
    PIXEL_OS("PixelOS", true),
    PIXEL_EXPERIENCE("Pixel Experience", true),
    PARANOID_ANDROID("Paranoid Android", true),
    E_OS("/e/OS", true),
    DIVESTOS("DivestOS", true),
    ARROWOS("ArrowOS", true),
    RISINGOS("RisingOS", true),
    MATRIXX("Project Matrixx", true),
    AOSP_CUSTOM("Custom ROM", true),
    AOSP("AOSP", false),
    STOCK_PIXEL("Stock Pixel Android", false),
    ONEUI("Samsung Android (One UI)", false),
    HUAWEI("Huawei (EMUI / HarmonyOS)", false),
    META_HORIZON_OS("Meta Horizon OS", false),
    OXYGENOS("OxygenOS / ColorOS", false),
    HYPEROS("HyperOS / MIUI", false),
    UNKNOWN("Unknown", false)
}

data class RomInfo(
    val family: RomFamily = RomFamily.UNKNOWN,
    val name: String = "Unknown",
    val version: String = "",
    val isHardenedMalloc: Boolean = false
)

data class RootEnvironment(
    val hasRoot: Boolean = false,
    val manager: RootManager = RootManager.NONE,
    val managerVersion: String = "",
    val activeSuPath: String = "",
    val activeSuInvocation: String = "",
    val androidVersion: String = "",
    val sdkInt: Int = 0,
    val deviceModel: String = "",
    val kernelVersion: String = "",
    val cpuAbi: String = "",
    val buildFingerprint: String = "",
    val uptimeLabel: String = "",
    val capabilities: RootCapabilities = RootCapabilities(),
    val rom: RomInfo = RomInfo(),
    val diagnosticMessage: String = ""
)

enum class PowerAction(val label: String, val subtitle: String, val command: String) {
    SOFT_REBOOT(
        "Soft Reboot",
        "Restarts Android framework (Zygote) without full reboot",
        "setprop ctl.restart zygote"
    ),
    REBOOT(
        "Reboot",
        "Standard full device restart",
        "svc power reboot || reboot"
    ),
    RECOVERY(
        "Reboot Recovery",
        "Reboots into recovery mode (TWRP / stock / OrangeFox)",
        "svc power reboot recovery || reboot recovery"
    ),
    BOOTLOADER(
        "Reboot Bootloader",
        "Reboots into fastboot / bootloader mode",
        "svc power reboot bootloader || reboot bootloader"
    ),
    FASTBOOTD(
        "Reboot Fastbootd",
        "Reboots into userspace fastbootd",
        "reboot fastboot"
    ),
    SHUTDOWN(
        "Power Off",
        "Safely shuts down the device",
        "svc power shutdown || reboot -p"
    )
}

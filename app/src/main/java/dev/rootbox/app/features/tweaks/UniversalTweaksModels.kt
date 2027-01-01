package dev.rootbox.app.features.tweaks

enum class SettingsNamespace(val cliName: String, val label: String) {
    GLOBAL("global", "Global"),
    SYSTEM("system", "System"),
    SECURE("secure", "Secure")
}

enum class SpoofBatteryStatus(val code: Int, val label: String) {
    CHARGING(2, "Charging"),
    DISCHARGING(3, "Discharging"),
    NOT_CHARGING(4, "Not Charging"),
    FULL(5, "Full")
}

enum class SpoofPowerSource(val label: String) {
    UNPLUG("Unplugged"),
    AC("AC"),
    USB("USB"),
    WIRELESS("Wireless")
}

enum class ThermalOverrideLevel(val code: Int, val label: String, val isExtreme: Boolean = false) {
    NONE(0, "None (Normal)"),
    LIGHT(1, "Light"),
    MODERATE(2, "Moderate"),
    SEVERE(3, "Severe"),
    CRITICAL(4, "Critical", isExtreme = true),
    EMERGENCY(5, "Emergency", isExtreme = true),
    SHUTDOWN(6, "Shutdown", isExtreme = true)
}

data class BatterySpoofState(
    val supported: Boolean = false,
    val preferredTool: String = "dumpsys battery",
    val currentLevel: Int = -1,
    val currentTempC: Float = 0f,
    val currentStatus: String = "Unknown",
    val currentPowerSource: String = "Unknown",
    val isSpoofActive: Boolean = false,
    val supportsTempSet: Boolean = false
)

data class ThermalSpoofState(
    val supported: Boolean = false,
    val currentStatusLabel: String = "Unknown",
    val overrideCode: Int? = null
)

data class UniversalSettingsState(
    val batterySaver: Boolean = false,
    val airplaneMode: Boolean = false,
    val wifiEnabled: Boolean = false,
    val mobileDataEnabled: Boolean = false,
    val adbEnabled: Boolean = false,
    val devOptionsEnabled: Boolean = false,
    val showTouches: Boolean = false,
    val stayOnCharging: Boolean = false,
    val freeformWindows: Boolean = false,
    val forceDesktopMode: Boolean = false,
    val fontScale: String = "1.0",
    val screenTimeoutMs: Long = 60_000L,
    val windowAnimScale: String = "1.0",
    val transitionAnimScale: String = "1.0",
    val animatorDurationScale: String = "1.0",
    val batterySpoof: BatterySpoofState = BatterySpoofState(),
    val thermalSpoof: ThermalSpoofState = ThermalSpoofState()
)

data class SettingEntry(
    val namespace: SettingsNamespace,
    val key: String,
    val value: String
)

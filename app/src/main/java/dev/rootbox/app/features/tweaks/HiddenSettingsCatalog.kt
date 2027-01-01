package dev.rootbox.app.features.tweaks

enum class DangerLevel(val label: String, val rank: Int) {
    SAFE("Safe", 0),
    CAUTION("Caution", 1),
    DANGER("Danger", 2)
}

enum class DangerSortOrder(val label: String) {
    SAFEST_FIRST("Safe → Danger"),
    DANGEROUS_FIRST("Danger → Safe"),
    CATEGORY("Category")
}

data class HiddenSwitchDef(
    val id: String,
    val title: String,
    val category: String,
    val namespace: SettingsNamespace,
    val key: String,
    val danger: DangerLevel,
    val onValue: String = "1",
    val offValue: String = "0",
    val note: String = ""
)

data class HiddenChoiceDef(
    val id: String,
    val title: String,
    val category: String,
    val namespace: SettingsNamespace,
    val key: String,
    val danger: DangerLevel,
    val choices: List<Pair<String, String>>, // value to label
    val note: String = ""
)

data class DeviceConfigEntry(
    val namespace: String,
    val key: String,
    val value: String
)

object HiddenSettingsCatalog {

    val SWITCHES: List<HiddenSwitchDef> = listOf(
        // Safe display / UX toggles
        HiddenSwitchDef("auto_rotate", "Auto-Rotate Screen", "Display & UI", SettingsNamespace.SYSTEM, "accelerometer_rotation", DangerLevel.SAFE, note = "Enable/disable sensor rotation"),
        HiddenSwitchDef("show_touches", "Show Taps", "Display & UI", SettingsNamespace.SYSTEM, "show_touches", DangerLevel.SAFE, note = "Visual touch indicator overlay"),
        HiddenSwitchDef("hard_kb_ime", "On-Screen KB w/ Hardware KB", "Display & UI", SettingsNamespace.SECURE, "show_ime_with_hard_keyboard", DangerLevel.SAFE, note = "Keep soft keyboard visible"),
        HiddenSwitchDef("battery_saver", "Battery Saver", "Battery & Radios", SettingsNamespace.GLOBAL, "low_power", DangerLevel.SAFE, note = "Master low_power flag"),
        HiddenSwitchDef("adaptive_battery", "Adaptive Battery", "Battery & Radios", SettingsNamespace.GLOBAL, "adaptive_battery_management_enabled", DangerLevel.SAFE, note = "ML background app throttling"),
        HiddenSwitchDef("app_standby", "App Standby Buckets", "Battery & Radios", SettingsNamespace.GLOBAL, "app_standby_enabled", DangerLevel.SAFE, note = "Limit idle background apps"),
        HiddenSwitchDef("wifi_scan", "Always-On Wi-Fi Scan", "Battery & Radios", SettingsNamespace.GLOBAL, "wifi_scan_always_enabled", DangerLevel.SAFE, note = "Location scan even when Wi-Fi is off"),
        HiddenSwitchDef("ble_scan", "Always-On BLE Scan", "Battery & Radios", SettingsNamespace.GLOBAL, "ble_scan_always_enabled", DangerLevel.SAFE, note = "Bluetooth scan even when BT is off"),
        HiddenSwitchDef("pointer_loc", "Pointer Location HUD", "Display & UI", SettingsNamespace.SYSTEM, "pointer_location", DangerLevel.SAFE, note = "Live touch coordinates bar"),
        HiddenSwitchDef("stay_awake", "Stay Awake While Charging", "Battery & Radios", SettingsNamespace.GLOBAL, "stay_on_while_plugged_in", DangerLevel.SAFE, onValue = "7", offValue = "0", note = "AC + USB + Wireless"),

        // Caution — changes layout/windowing/battery/connectivity behavior
        HiddenSwitchDef("force_resizable", "Force Resizable Activities", "Display & UI", SettingsNamespace.GLOBAL, "force_resizable_activities", DangerLevel.CAUTION, note = "Allow split-screen / resize on apps that block it"),
        HiddenSwitchDef("non_resizable_mw", "Non-Resizable Multi-Window", "Display & UI", SettingsNamespace.GLOBAL, "enable_non_resizable_multi_window", DangerLevel.CAUTION, note = "Android 12+ multi-window override"),
        HiddenSwitchDef("freeform", "Freeform Windows", "Display & UI", SettingsNamespace.GLOBAL, "enable_freeform_support", DangerLevel.CAUTION, note = "Desktop-style floating windows"),
        HiddenSwitchDef("desktop_mode", "Force Desktop Mode", "Display & UI", SettingsNamespace.GLOBAL, "force_desktop_mode_on_external_displays", DangerLevel.CAUTION, note = "External display desktop UI"),
        HiddenSwitchDef("force_rtl", "Force RTL Layout", "Display & UI", SettingsNamespace.GLOBAL, "development_force_rtl", DangerLevel.CAUTION, note = "Mirror UI right-to-left"),
        HiddenSwitchDef("mobile_always_on", "Mobile Data Always Active", "Battery & Radios", SettingsNamespace.GLOBAL, "mobile_data_always_on", DangerLevel.CAUTION, note = "Faster Wi-Fi ↔ cellular handoff (uses more battery)"),
        HiddenSwitchDef("dont_keep", "Don't Keep Activities", "Battery & Radios", SettingsNamespace.GLOBAL, "always_finish_activities", DangerLevel.CAUTION, note = "Destroys apps immediately on leave (breaks multitasking)"),
        HiddenSwitchDef("dev_opts", "Developer Options", "Developer & Security", SettingsNamespace.GLOBAL, "development_settings_enabled", DangerLevel.CAUTION, note = "Show/hide Developer menu"),
        HiddenSwitchDef("captive_portal", "Captive Portal Detection", "Developer & Security", SettingsNamespace.GLOBAL, "captive_portal_detection_enabled", DangerLevel.CAUTION, note = "Disable to stop Wi-Fi '!' check"),

        // Danger — weakens security, exposes ADB, or relaxes OS API isolation
        HiddenSwitchDef("adb_enabled", "USB Debugging (ADB)", "Developer & Security", SettingsNamespace.GLOBAL, "adb_enabled", DangerLevel.DANGER, note = "Allows full ADB access over USB"),
        HiddenSwitchDef("adb_wifi", "Wireless Debugging", "Developer & Security", SettingsNamespace.GLOBAL, "adb_wifi_enabled", DangerLevel.DANGER, note = "Exposes wireless ADB on your local network"),
        HiddenSwitchDef("adb_verify", "Verify ADB Installs", "Developer & Security", SettingsNamespace.GLOBAL, "verifier_verify_adb_installs", DangerLevel.DANGER, note = "Disabling skips sideload safety scanning"),
        HiddenSwitchDef("pkg_verifier", "Package Verifier", "Developer & Security", SettingsNamespace.GLOBAL, "package_verifier_enable", DangerLevel.DANGER, note = "Disabling turns off global app verification"),
        HiddenSwitchDef("hidden_api_allow", "Allow Hidden APIs", "Developer & Security", SettingsNamespace.GLOBAL, "hidden_api_policy", DangerLevel.DANGER, onValue = "1", offValue = "0", note = "Bypasses Android non-SDK API restrictions")
    )

    val CHOICES: List<HiddenChoiceDef> = listOf(
        HiddenChoiceDef(
            id = "user_rotation",
            title = "Forced Screen Rotation",
            category = "Display & UI",
            namespace = SettingsNamespace.SYSTEM,
            key = "user_rotation",
            danger = DangerLevel.SAFE,
            choices = listOf("0" to "0°", "1" to "90°", "2" to "180°", "3" to "270°"),
            note = "Applies when auto-rotate is off"
        ),
        HiddenChoiceDef(
            id = "status_bar_preset",
            title = "Status Bar Icon Tuner (icon_blacklist)",
            category = "Display & UI",
            namespace = SettingsNamespace.SECURE,
            key = "icon_blacklist",
            danger = DangerLevel.SAFE,
            choices = listOf(
                "" to "Show All",
                "alarm_clock,volume" to "Clean",
                "alarm_clock,volume,vpn,bluetooth,nfc" to "Minimal",
                "rotate,alarm_clock,volume,vpn,bluetooth,nfc,cast,hotspot" to "Ultra Clean"
            ),
            note = "Hides selected icons system-wide on most ROMs"
        ),
        HiddenChoiceDef(
            id = "refresh_peak",
            title = "Peak Refresh Rate Lock",
            category = "Display & UI",
            namespace = SettingsNamespace.SYSTEM,
            key = "peak_refresh_rate",
            danger = DangerLevel.SAFE,
            choices = listOf("60.0" to "60 Hz", "90.0" to "90 Hz", "120.0" to "120 Hz", "144.0" to "144 Hz"),
            note = "Only applies rates supported by your panel"
        ),
        HiddenChoiceDef(
            id = "refresh_min",
            title = "Minimum Refresh Rate",
            category = "Display & UI",
            namespace = SettingsNamespace.SYSTEM,
            key = "min_refresh_rate",
            danger = DangerLevel.CAUTION,
            choices = listOf("0.0" to "Auto", "60.0" to "60 Hz", "90.0" to "90 Hz", "120.0" to "120 Hz"),
            note = "Higher min Hz increases battery drain"
        ),
        HiddenChoiceDef(
            id = "immersive",
            title = "Immersive Mode Policy",
            category = "Display & UI",
            namespace = SettingsNamespace.GLOBAL,
            key = "policy_control",
            danger = DangerLevel.CAUTION,
            choices = listOf(
                "" to "Normal",
                "immersive.status=*" to "Hide Status",
                "immersive.navigation=*" to "Hide Nav",
                "immersive.full=*" to "Full Immersive"
            ),
            note = "Supported on Android 8–10 (ignored on some 11+ ROMs)"
        ),
        HiddenChoiceDef(
            id = "cached_freezer",
            title = "Cached App Freezer",
            category = "Battery & Radios",
            namespace = SettingsNamespace.GLOBAL,
            key = "cached_apps_freezer",
            danger = DangerLevel.CAUTION,
            choices = listOf("device_default" to "Default", "enabled" to "Enabled", "disabled" to "Disabled"),
            note = "Android 11+ kernel cgroup freezer"
        ),
        HiddenChoiceDef(
            id = "private_dns_mode",
            title = "Private DNS Mode",
            category = "Developer & Security",
            namespace = SettingsNamespace.GLOBAL,
            key = "private_dns_mode",
            danger = DangerLevel.CAUTION,
            choices = listOf("off" to "Off", "opportunistic" to "Auto", "hostname" to "Custom Host"),
            note = "Wrong hostname can block internet access"
        ),
        HiddenChoiceDef(
            id = "captive_mode",
            title = "Captive Portal Mode",
            category = "Developer & Security",
            namespace = SettingsNamespace.GLOBAL,
            key = "captive_portal_mode",
            danger = DangerLevel.CAUTION,
            choices = listOf("0" to "Ignore", "1" to "Prompt", "2" to "Avoid"),
            note = "How Android handles Wi-Fi portals"
        ),
        HiddenChoiceDef(
            id = "overlay_display",
            title = "Simulated Secondary Display",
            category = "Display & UI",
            namespace = SettingsNamespace.GLOBAL,
            key = "overlay_display_devices",
            danger = DangerLevel.DANGER,
            choices = listOf("null" to "None", "1280x720/213" to "720p", "1920x1080/320" to "1080p"),
            note = "Spawns an overlay display; can obscure touch UI on small screens"
        )
    )

    fun sortSwitches(items: List<HiddenSwitchDef>, order: DangerSortOrder, filter: DangerLevel?): List<HiddenSwitchDef> {
        val filtered = if (filter == null) items else items.filter { it.danger == filter }
        return when (order) {
            DangerSortOrder.SAFEST_FIRST -> filtered.sortedWith(compareBy({ it.danger.rank }, { it.category }, { it.title }))
            DangerSortOrder.DANGEROUS_FIRST -> filtered.sortedWith(compareByDescending<HiddenSwitchDef> { it.danger.rank }.thenBy { it.category }.thenBy { it.title })
            DangerSortOrder.CATEGORY -> filtered.sortedWith(compareBy({ it.category }, { it.danger.rank }, { it.title }))
        }
    }

    fun sortChoices(items: List<HiddenChoiceDef>, order: DangerSortOrder, filter: DangerLevel?): List<HiddenChoiceDef> {
        val filtered = if (filter == null) items else items.filter { it.danger == filter }
        return when (order) {
            DangerSortOrder.SAFEST_FIRST -> filtered.sortedWith(compareBy({ it.danger.rank }, { it.category }, { it.title }))
            DangerSortOrder.DANGEROUS_FIRST -> filtered.sortedWith(compareByDescending<HiddenChoiceDef> { it.danger.rank }.thenBy { it.category }.thenBy { it.title })
            DangerSortOrder.CATEGORY -> filtered.sortedWith(compareBy({ it.category }, { it.danger.rank }, { it.title }))
        }
    }

    val COMMON_DEVICE_CONFIG_NAMESPACES = listOf(
        "all",
        "activity_manager",
        "window_manager",
        "systemui",
        "privacy",
        "connectivity",
        "battery_saver",
        "device_idle",
        "runtime_native",
        "launcher",
        "notification_assistant"
    )

    fun parseDeviceConfigList(raw: String): List<DeviceConfigEntry> {
        return raw.lineSequence()
            .mapNotNull { line ->
                val trimmed = line.trim()
                val slash = trimmed.indexOf('/')
                val eq = trimmed.indexOf('=')
                if (slash <= 0 || eq <= slash + 1) return@mapNotNull null
                val ns = trimmed.substring(0, slash).trim()
                val key = trimmed.substring(slash + 1, eq).trim()
                val value = trimmed.substring(eq + 1)
                if (ns.isBlank() || key.isBlank()) null else DeviceConfigEntry(ns, key, value)
            }
            .sortedWith(compareBy({ it.namespace }, { it.key }))
            .toList()
    }
}

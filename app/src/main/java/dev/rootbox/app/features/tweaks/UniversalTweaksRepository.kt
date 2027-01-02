package dev.rootbox.app.features.tweaks

import dev.rootbox.app.core.RootDetector
import dev.rootbox.app.core.RootShell
import dev.rootbox.app.core.ShellEscape
import dev.rootbox.app.core.ShellResult
import dev.rootbox.app.features.scripts.SystemTweakState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

data class TweaksBundle(
    val displayState: SystemTweakState,
    val universalState: UniversalSettingsState,
    val hiddenValuesMap: Map<String, String>
)

class UniversalTweaksRepository {
    @Volatile
    private var cachedBatteryHelp: String? = null

    @Volatile
    private var cachedThermalHelp: String? = null

    fun clearCapabilityCache() {
        cachedBatteryHelp = null
        cachedThermalHelp = null
    }

    /**
     * Fetches display tweaks, universal switches, spoof status, and full settings maps in a
     * single root shell round-trip instead of 3 separate `su` calls and ~20 `settings get` calls.
     */
    suspend fun loadTweaksBundle(): TweaksBundle = withContext(Dispatchers.IO) {
        val needBatHelp = cachedBatteryHelp == null
        val needThHelp = cachedThermalHelp == null
        val script = buildString {
            appendLine("echo \"<<<GLOBAL>>>\"")
            appendLine("settings list global 2>/dev/null || true")
            appendLine("echo \"<<<SYSTEM>>>\"")
            appendLine("settings list system 2>/dev/null || true")
            appendLine("echo \"<<<SECURE>>>\"")
            appendLine("settings list secure 2>/dev/null || true")
            appendLine("echo \"<<<DENSITY>>>\"")
            appendLine("wm density 2>/dev/null || true")
            appendLine("echo \"<<<SIZE>>>\"")
            appendLine("wm size 2>/dev/null || true")
            appendLine("echo \"<<<ADB_PORT>>>\"")
            appendLine("getprop service.adb.tcp.port 2>/dev/null || true")
            appendLine("echo \"<<<WIFI_IP>>>\"")
            appendLine("ip -4 addr show wlan0 2>/dev/null | grep -oE 'inet [0-9.]+' | head -n 1 | cut -d' ' -f2")
            appendLine("echo \"<<<SELINUX>>>\"")
            appendLine("getenforce 2>/dev/null || true")
            appendLine("echo \"<<<BAT_DUMP>>>\"")
            appendLine("dumpsys battery 2>/dev/null || true")
            if (needBatHelp) {
                appendLine("echo \"<<<BAT_HELP>>>\"")
                appendLine("cmd battery help 2>&1 || true")
            }
            if (needThHelp) {
                appendLine("echo \"<<<TH_HELP>>>\"")
                appendLine("cmd thermalservice help 2>&1 || true")
            }
            appendLine("echo \"<<<TH_DUMP>>>\"")
            appendLine("dumpsys thermalservice 2>/dev/null | head -n 45 || true")
        }

        val sections = RootDetector.parseKeyValueSections(RootShell.run(script, timeoutSeconds = 12).stdout)
        if (needBatHelp) cachedBatteryHelp = sections["BAT_HELP"].orEmpty()
        if (needThHelp) cachedThermalHelp = sections["TH_HELP"].orEmpty()

        val map = HashMap<String, String>(512)
        fun ingest(ns: String, raw: String) {
            raw.lineSequence().forEach { line ->
                val idx = line.indexOf('=')
                if (idx > 0) {
                    map["$ns:${line.substring(0, idx).trim()}"] = line.substring(idx + 1)
                }
            }
        }
        ingest("global", sections["GLOBAL"].orEmpty())
        ingest("system", sections["SYSTEM"].orEmpty())
        ingest("secure", sections["SECURE"].orEmpty())

        fun isOn(ns: String, key: String): Boolean {
            val v = map["$ns:$key"]?.trim()
            return v != null && v != "0" && v != "null" && v.isNotBlank()
        }

        fun cleanStr(ns: String, key: String, default: String): String {
            val v = map["$ns:$key"]?.trim()
            return if (v.isNullOrBlank() || v == "null") default else v
        }

        val densityLines = sections["DENSITY"].orEmpty()
        val physicalDensity = Regex("Physical density:\\s*(\\d+)").find(densityLines)?.groupValues?.get(1).orEmpty()
        val overrideDensity = Regex("Override density:\\s*(\\d+)").find(densityLines)?.groupValues?.get(1).orEmpty()

        val sizeLines = sections["SIZE"].orEmpty()
        val physicalSize = Regex("Physical size:\\s*([0-9x]+)").find(sizeLines)?.groupValues?.get(1).orEmpty()
        val overrideSize = Regex("Override size:\\s*([0-9x]+)").find(sizeLines)?.groupValues?.get(1).orEmpty()

        val winAnim = cleanStr("global", "window_animation_scale", "1.0")
        val transAnim = cleanStr("global", "transition_animation_scale", "1.0")
        val animDur = cleanStr("global", "animator_duration_scale", "1.0")

        val displayState = SystemTweakState(
            windowAnimScale = winAnim,
            transitionAnimScale = transAnim,
            animatorDurationScale = animDur,
            displayDensity = physicalDensity,
            overrideDensity = overrideDensity,
            displaySize = physicalSize,
            overrideSize = overrideSize,
            adbTcpPort = sections["ADB_PORT"].orEmpty().trim().ifBlank { "-1" },
            wifiIp = sections["WIFI_IP"].orEmpty().trim(),
            showTouches = isOn("system", "show_touches"),
            stayOnCharging = (map["global:stay_on_while_plugged_in"]?.trim()?.toIntOrNull() ?: 0) > 0,
            selinuxMode = sections["SELINUX"].orEmpty().trim().ifBlank { "Unknown" }
        )

        val batterySpoof = UniversalTweaksParsers.parseBatterySpoofState(
            dumpsysOutput = sections["BAT_DUMP"].orEmpty(),
            cmdBatteryHelp = cachedBatteryHelp.orEmpty()
        )
        val thermalSpoof = UniversalTweaksParsers.parseThermalSpoofState(
            helpOutput = cachedThermalHelp.orEmpty(),
            dumpsysThermal = sections["TH_DUMP"].orEmpty()
        )

        val universalState = UniversalSettingsState(
            batterySaver = isOn("global", "low_power"),
            airplaneMode = isOn("global", "airplane_mode_on"),
            wifiEnabled = isOn("global", "wifi_on"),
            mobileDataEnabled = isOn("global", "mobile_data"),
            adbEnabled = isOn("global", "adb_enabled"),
            devOptionsEnabled = isOn("global", "development_settings_enabled"),
            showTouches = isOn("system", "show_touches"),
            stayOnCharging = isOn("global", "stay_on_while_plugged_in"),
            freeformWindows = isOn("global", "enable_freeform_support"),
            forceDesktopMode = isOn("global", "force_desktop_mode_on_external_displays"),
            fontScale = cleanStr("system", "font_scale", "1.0"),
            screenTimeoutMs = cleanStr("system", "screen_off_timeout", "60000").toLongOrNull() ?: 60_000L,
            windowAnimScale = winAnim,
            transitionAnimScale = transAnim,
            animatorDurationScale = animDur,
            batterySpoof = batterySpoof,
            thermalSpoof = thermalSpoof
        )

        TweaksBundle(
            displayState = displayState,
            universalState = universalState,
            hiddenValuesMap = map
        )
    }

    suspend fun loadState(): UniversalSettingsState = withContext(Dispatchers.IO) {
        val script = """
            echo "<<<GLOBAL_LP>>>"
            settings get global low_power 2>/dev/null
            echo "<<<GLOBAL_AIR>>>"
            settings get global airplane_mode_on 2>/dev/null
            echo "<<<GLOBAL_WIFI>>>"
            settings get global wifi_on 2>/dev/null
            echo "<<<GLOBAL_DATA>>>"
            settings get global mobile_data 2>/dev/null
            echo "<<<GLOBAL_ADB>>>"
            settings get global adb_enabled 2>/dev/null
            echo "<<<GLOBAL_DEV>>>"
            settings get global development_settings_enabled 2>/dev/null
            echo "<<<SYS_TOUCH>>>"
            settings get system show_touches 2>/dev/null
            echo "<<<GLOBAL_STAY>>>"
            settings get global stay_on_while_plugged_in 2>/dev/null
            echo "<<<GLOBAL_FREEFORM>>>"
            settings get global enable_freeform_support 2>/dev/null
            echo "<<<GLOBAL_DESKTOP>>>"
            settings get global force_desktop_mode_on_external_displays 2>/dev/null
            echo "<<<SYS_FONT>>>"
            settings get system font_scale 2>/dev/null
            echo "<<<SYS_TIMEOUT>>>"
            settings get system screen_off_timeout 2>/dev/null
            echo "<<<ANIM_W>>>"
            settings get global window_animation_scale 2>/dev/null
            echo "<<<ANIM_T>>>"
            settings get global transition_animation_scale 2>/dev/null
            echo "<<<ANIM_D>>>"
            settings get global animator_duration_scale 2>/dev/null
            echo "<<<BAT_DUMP>>>"
            dumpsys battery 2>/dev/null || true
            echo "<<<BAT_HELP>>>"
            cmd battery help 2>&1 || true
            echo "<<<TH_HELP>>>"
            cmd thermalservice help 2>&1 || true
            echo "<<<TH_DUMP>>>"
            dumpsys thermalservice 2>/dev/null | head -n 45 || true
        """.trimIndent()

        val sections = RootDetector.parseKeyValueSections(RootShell.run(script, timeoutSeconds = 12).stdout)

        fun isOn(key: String): Boolean {
            val v = sections[key]?.trim()
            return v != null && v != "0" && v != "null" && v.isNotBlank()
        }

        fun cleanStr(key: String, default: String): String {
            val v = sections[key]?.trim()
            return if (v.isNullOrBlank() || v == "null") default else v
        }

        val batterySpoof = UniversalTweaksParsers.parseBatterySpoofState(
            dumpsysOutput = sections["BAT_DUMP"].orEmpty(),
            cmdBatteryHelp = sections["BAT_HELP"].orEmpty()
        )
        val thermalSpoof = UniversalTweaksParsers.parseThermalSpoofState(
            helpOutput = sections["TH_HELP"].orEmpty(),
            dumpsysThermal = sections["TH_DUMP"].orEmpty()
        )

        UniversalSettingsState(
            batterySaver = isOn("GLOBAL_LP"),
            airplaneMode = isOn("GLOBAL_AIR"),
            wifiEnabled = isOn("GLOBAL_WIFI"),
            mobileDataEnabled = isOn("GLOBAL_DATA"),
            adbEnabled = isOn("GLOBAL_ADB"),
            devOptionsEnabled = isOn("GLOBAL_DEV"),
            showTouches = isOn("SYS_TOUCH"),
            stayOnCharging = isOn("GLOBAL_STAY"),
            freeformWindows = isOn("GLOBAL_FREEFORM"),
            forceDesktopMode = isOn("GLOBAL_DESKTOP"),
            fontScale = cleanStr("SYS_FONT", "1.0"),
            screenTimeoutMs = cleanStr("SYS_TIMEOUT", "60000").toLongOrNull() ?: 60_000L,
            windowAnimScale = cleanStr("ANIM_W", "1.0"),
            transitionAnimScale = cleanStr("ANIM_T", "1.0"),
            animatorDurationScale = cleanStr("ANIM_D", "1.0"),
            batterySpoof = batterySpoof,
            thermalSpoof = thermalSpoof
        )
    }

    suspend fun putSetting(namespace: SettingsNamespace, key: String, value: String): ShellResult =
        withContext(Dispatchers.IO) {
            val k = key.trim()
            if (k.isBlank() || !Regex("^[A-Za-z0-9._-]+$").matches(k)) {
                return@withContext ShellResult(1, "", "Invalid setting key.")
            }
            RootShell.run("settings put ${namespace.cliName} ${ShellEscape.quote(k)} ${ShellEscape.quote(value)}")
        }

    suspend fun deleteSetting(namespace: SettingsNamespace, key: String): ShellResult =
        withContext(Dispatchers.IO) {
            val k = key.trim()
            if (k.isBlank() || !Regex("^[A-Za-z0-9._-]+$").matches(k)) {
                return@withContext ShellResult(1, "", "Invalid setting key.")
            }
            RootShell.run("settings delete ${namespace.cliName} ${ShellEscape.quote(k)}")
        }

    suspend fun listSettings(namespace: SettingsNamespace): List<SettingEntry> =
        withContext(Dispatchers.IO) {
            val res = RootShell.run("settings list ${namespace.cliName}", timeoutSeconds = 12)
            UniversalTweaksParsers.parseSettingsList(res.stdout, namespace)
        }

    suspend fun setAirplaneMode(enabled: Boolean): ShellResult = withContext(Dispatchers.IO) {
        val flag = if (enabled) 1 else 0
        val boolStr = if (enabled) "true" else "false"
        RootShell.run(
            "settings put global airplane_mode_on $flag && " +
                "am broadcast -a android.intent.action.AIRPLANE_MODE --ez state $boolStr 2>/dev/null || true"
        )
    }

    suspend fun setWifi(enabled: Boolean): ShellResult = withContext(Dispatchers.IO) {
        RootShell.run("svc wifi ${if (enabled) "enable" else "disable"}")
    }

    suspend fun setMobileData(enabled: Boolean): ShellResult = withContext(Dispatchers.IO) {
        RootShell.run("svc data ${if (enabled) "enable" else "disable"}")
    }

    suspend fun setBatterySaver(enabled: Boolean): ShellResult = withContext(Dispatchers.IO) {
        val v = if (enabled) 1 else 0
        RootShell.run("settings put global low_power $v && settings put global low_power_sticky $v")
    }

    suspend fun applyBatterySpoof(
        level: Int? = null,
        tempCelsius: Float? = null,
        status: SpoofBatteryStatus? = null,
        powerSource: SpoofPowerSource? = null
    ): ShellResult = withContext(Dispatchers.IO) {
        val commands = mutableListOf<String>()
        if (level != null) {
            val clamped = level.coerceIn(0, 100)
            commands.add("(cmd battery set level $clamped 2>/dev/null || dumpsys battery set level $clamped)")
        }
        if (tempCelsius != null) {
            val tenths = UniversalTweaksParsers.celsiusToTenths(tempCelsius)
            commands.add("(cmd battery set temp $tenths 2>/dev/null || dumpsys battery set temp $tenths)")
        }
        if (status != null) {
            commands.add("(cmd battery set status ${status.code} 2>/dev/null || dumpsys battery set status ${status.code})")
        }
        if (powerSource != null) {
            val powerCmd = when (powerSource) {
                SpoofPowerSource.UNPLUG -> "(cmd battery unplug 2>/dev/null || dumpsys battery unplug)"
                SpoofPowerSource.AC -> "(cmd battery set ac 1 2>/dev/null || dumpsys battery set ac 1) && (cmd battery set usb 0 2>/dev/null || dumpsys battery set usb 0) && (cmd battery set wireless 0 2>/dev/null || dumpsys battery set wireless 0)"
                SpoofPowerSource.USB -> "(cmd battery set ac 0 2>/dev/null || dumpsys battery set ac 0) && (cmd battery set usb 1 2>/dev/null || dumpsys battery set usb 1) && (cmd battery set wireless 0 2>/dev/null || dumpsys battery set wireless 0)"
                SpoofPowerSource.WIRELESS -> "(cmd battery set ac 0 2>/dev/null || dumpsys battery set ac 0) && (cmd battery set usb 0 2>/dev/null || dumpsys battery set usb 0) && (cmd battery set wireless 1 2>/dev/null || dumpsys battery set wireless 1)"
            }
            commands.add(powerCmd)
        }
        if (commands.isEmpty()) {
            return@withContext ShellResult(1, "", "Nothing to spoof.")
        }
        commands.add("echo 'Battery spoof applied. Use Reset to restore real sensor values.'")
        RootShell.run(commands.joinToString(" && "), timeoutSeconds = 10)
    }

    suspend fun resetBatterySpoof(): ShellResult = withContext(Dispatchers.IO) {
        RootShell.run("(cmd battery reset 2>/dev/null || dumpsys battery reset) && echo 'Battery reset to real hardware readings.'")
    }

    suspend fun applyThermalOverride(level: ThermalOverrideLevel): ShellResult = withContext(Dispatchers.IO) {
        RootShell.run("cmd thermalservice override-status ${level.code} && echo 'Thermal status override set to ${level.label} (${level.code})'")
    }

    suspend fun resetThermalOverride(): ShellResult = withContext(Dispatchers.IO) {
        RootShell.run("cmd thermalservice reset && echo 'Thermal override reset to real hardware status.'")
    }

    suspend fun loadHiddenValuesMap(): Map<String, String> = withContext(Dispatchers.IO) {
        val keysByNs = buildString {
            appendLine("echo \"<<<GLOBAL>>>\"")
            appendLine("settings list global 2>/dev/null || true")
            appendLine("echo \"<<<SYSTEM>>>\"")
            appendLine("settings list system 2>/dev/null || true")
            appendLine("echo \"<<<SECURE>>>\"")
            appendLine("settings list secure 2>/dev/null || true")
        }
        val sections = RootDetector.parseKeyValueSections(RootShell.run(keysByNs, timeoutSeconds = 12).stdout)
        val map = mutableMapOf<String, String>()
        mapOf(
            "global" to sections["GLOBAL"].orEmpty(),
            "system" to sections["SYSTEM"].orEmpty(),
            "secure" to sections["SECURE"].orEmpty()
        ).forEach { (ns, raw) ->
            raw.lineSequence().forEach { line ->
                val idx = line.indexOf('=')
                if (idx > 0) {
                    map["$ns:${line.substring(0, idx).trim()}"] = line.substring(idx + 1)
                }
            }
        }
        map
    }

    suspend fun listDeviceConfig(namespace: String = "all"): List<DeviceConfigEntry> =
        withContext(Dispatchers.IO) {
            val nsArg = if (namespace.isBlank() || namespace == "all") "" else ShellEscape.quote(namespace.trim())
            val cmd = "device_config list $nsArg 2>/dev/null || cmd device_config list $nsArg 2>/dev/null || true"
            val res = RootShell.run(cmd, timeoutSeconds = 15)
            HiddenSettingsCatalog.parseDeviceConfigList(res.stdout)
        }

    suspend fun putDeviceConfig(namespace: String, key: String, value: String): ShellResult =
        withContext(Dispatchers.IO) {
            val qNs = ShellEscape.quote(namespace.trim())
            val qKey = ShellEscape.quote(key.trim())
            val qVal = ShellEscape.quote(value)
            RootShell.run("device_config put $qNs $qKey $qVal || cmd device_config put $qNs $qKey $qVal")
        }

    suspend fun deleteDeviceConfig(namespace: String, key: String): ShellResult =
        withContext(Dispatchers.IO) {
            val qNs = ShellEscape.quote(namespace.trim())
            val qKey = ShellEscape.quote(key.trim())
            RootShell.run("device_config delete $qNs $qKey || cmd device_config delete $qNs $qKey")
        }

    suspend fun runDeviceIdleAction(action: String): ShellResult = withContext(Dispatchers.IO) {
        val safeAction = when (action) {
            "force-idle" -> "force-idle"
            "unforce" -> "unforce"
            "step" -> "step"
            "enable" -> "enable"
            "disable" -> "disable"
            else -> return@withContext ShellResult(1, "", "Unsupported deviceidle action.")
        }
        RootShell.run("dumpsys deviceidle $safeAction")
    }

    suspend fun runStatusBarExpand(command: String): ShellResult = withContext(Dispatchers.IO) {
        val safe = when (command) {
            "expand-notifications", "expand-settings", "collapse" -> command
            else -> return@withContext ShellResult(1, "", "Unsupported statusbar command.")
        }
        RootShell.run("cmd statusbar $safe")
    }

    suspend fun setForceRotation(rotationIndex: Int?): ShellResult = withContext(Dispatchers.IO) {
        if (rotationIndex == null) {
            RootShell.run(
                "(wm user-rotation free 2>/dev/null || true) && " +
                    "settings put system accelerometer_rotation 1 && " +
                    "echo 'Rotation unlocked (auto-rotate ON)'"
            )
        } else {
            val r = rotationIndex.coerceIn(0, 3)
            val deg = r * 90
            RootShell.run(
                "settings put system accelerometer_rotation 0 && " +
                    "settings put system user_rotation $r && " +
                    "(wm user-rotation lock $r 2>/dev/null || true) && " +
                    "echo 'Locked rotation to ${deg}°'"
            )
        }
    }

    suspend fun setFixedToUserRotation(mode: String): ShellResult = withContext(Dispatchers.IO) {
        val safe = when (mode) {
            "enabled", "disabled", "default", "enabled_if_no_auto_rotation" -> mode
            else -> return@withContext ShellResult(1, "", "Invalid rotation mode.")
        }
        RootShell.run("wm fixed-to-user-rotation $safe && echo 'fixed-to-user-rotation → $safe'")
    }

    suspend fun setIgnoreOrientationRequest(ignore: Boolean): ShellResult = withContext(Dispatchers.IO) {
        val flag = if (ignore) "true" else "false"
        RootShell.run("wm set-ignore-orientation-request $flag && echo 'ignore-orientation-request → $flag'")
    }
}

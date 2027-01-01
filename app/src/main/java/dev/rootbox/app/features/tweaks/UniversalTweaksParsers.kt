package dev.rootbox.app.features.tweaks

object UniversalTweaksParsers {

    fun parseSettingsList(raw: String, namespace: SettingsNamespace): List<SettingEntry> {
        return raw.lineSequence()
            .mapNotNull { line ->
                val idx = line.indexOf('=')
                if (idx <= 0) return@mapNotNull null
                val key = line.substring(0, idx).trim()
                val value = line.substring(idx + 1)
                if (key.isEmpty()) null else SettingEntry(namespace, key, value)
            }
            .sortedBy { it.key.lowercase() }
            .toList()
    }

    fun parseBatterySpoofState(
        dumpsysOutput: String,
        cmdBatteryHelp: String
    ): BatterySpoofState {
        val map = mutableMapOf<String, String>()
        dumpsysOutput.lineSequence().forEach { line ->
            val idx = line.indexOf(':')
            if (idx <= 0) return@forEach
            map[line.substring(0, idx).trim().lowercase()] = line.substring(idx + 1).trim()
        }

        val level = map["level"]?.toIntOrNull() ?: -1
        val tempRaw = map["temperature"]?.toFloatOrNull() ?: 0f
        val tempC = if (tempRaw >= 100f || tempRaw <= -100f) tempRaw / 10f else tempRaw
        val statusCode = map["status"]?.toIntOrNull()
        val statusLabel = when (statusCode) {
            2 -> "Charging"
            3 -> "Discharging"
            4 -> "Not Charging"
            5 -> "Full"
            else -> map["status"] ?: "Unknown"
        }

        val powerSource = buildList {
            if (map["ac powered"].equals("true", true)) add("AC")
            if (map["usb powered"].equals("true", true)) add("USB")
            if (map["wireless powered"].equals("true", true)) add("Wireless")
        }.joinToString(" + ").ifBlank { "Battery" }

        val updatesStopped = map["updates stopped"].equals("true", true)
        val hasCmdBattery = cmdBatteryHelp.contains("set", ignoreCase = true) &&
            cmdBatteryHelp.contains("reset", ignoreCase = true)
        val supportsTemp = cmdBatteryHelp.contains("temp", ignoreCase = true) || dumpsysOutput.contains("temperature", true)
        val supported = dumpsysOutput.isNotBlank() || hasCmdBattery

        return BatterySpoofState(
            supported = supported,
            preferredTool = if (hasCmdBattery) "cmd battery" else "dumpsys battery",
            currentLevel = level,
            currentTempC = tempC,
            currentStatus = statusLabel,
            currentPowerSource = powerSource,
            isSpoofActive = updatesStopped,
            supportsTempSet = supportsTemp
        )
    }

    fun parseThermalSpoofState(helpOutput: String, dumpsysThermal: String): ThermalSpoofState {
        val supported = helpOutput.contains("override-status", ignoreCase = true)
        val statusMatch = Regex("""Thermal Status:\s*(\d+)""", RegexOption.IGNORE_CASE).find(dumpsysThermal)
        val code = statusMatch?.groupValues?.get(1)?.toIntOrNull()
        val label = code?.let { c ->
            ThermalOverrideLevel.entries.firstOrNull { it.code == c }?.label ?: "Code $c"
        } ?: if (supported) "Normal / Unset" else "Not supported by OS"

        val hasOverride = dumpsysThermal.contains("mThermalStatusOverride", ignoreCase = true) ||
            dumpsysThermal.contains("override", ignoreCase = true)

        return ThermalSpoofState(
            supported = supported,
            currentStatusLabel = label,
            overrideCode = if (hasOverride) code else null
        )
    }

    fun celsiusToTenths(celsius: Float): Int {
        return (celsius * 10f).toInt().coerceIn(-200, 1000)
    }

    fun formatTimeoutLabel(ms: Long): String {
        val sec = ms / 1000L
        return when {
            sec >= 60 && sec % 60 == 0L -> "${sec / 60}m"
            sec > 0 -> "${sec}s"
            else -> "${ms}ms"
        }
    }
}

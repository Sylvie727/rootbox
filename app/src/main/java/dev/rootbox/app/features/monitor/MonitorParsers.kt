package dev.rootbox.app.features.monitor

object MonitorParsers {

    fun parseCpuStatLine(procStat: String): CpuStatCounters? {
        val line = procStat.lineSequence().firstOrNull { it.startsWith("cpu ") } ?: return null
        val parts = line.trim().split(Regex("\\s+")).drop(1).mapNotNull { it.toLongOrNull() }
        if (parts.size < 4) return null
        val total = parts.sum()
        val idle = parts[3] + (parts.getOrNull(4) ?: 0L)
        return CpuStatCounters(total = total, idle = idle)
    }

    fun computeCpuPercent(prev: CpuStatCounters?, curr: CpuStatCounters?): Float {
        if (prev == null || curr == null) return 0f
        val dTotal = curr.total - prev.total
        val dIdle = curr.idle - prev.idle
        if (dTotal <= 0L) return 0f
        val active = (dTotal - dIdle).coerceAtLeast(0L)
        return ((active.toFloat() / dTotal.toFloat()) * 100f).coerceIn(0f, 100f)
    }

    fun parseMeminfo(raw: String): MemorySnapshot {
        val valuesKb = mutableMapOf<String, Long>()
        raw.lineSequence().forEach { line ->
            val idx = line.indexOf(':')
            if (idx <= 0) return@forEach
            val key = line.substring(0, idx).trim()
            val num = line.substring(idx + 1).trim().split(Regex("\\s+")).firstOrNull()?.toLongOrNull()
            if (num != null) valuesKb[key] = num
        }
        val totalKb = valuesKb["MemTotal"] ?: 0L
        val availableKb = valuesKb["MemAvailable"]
            ?: ((valuesKb["MemFree"] ?: 0L) + (valuesKb["Buffers"] ?: 0L) + (valuesKb["Cached"] ?: 0L))
        val usedKb = (totalKb - availableKb).coerceAtLeast(0L)
        val swapTotalKb = valuesKb["SwapTotal"] ?: 0L
        val swapFreeKb = valuesKb["SwapFree"] ?: 0L
        val cachedKb = valuesKb["Cached"] ?: 0L

        return MemorySnapshot(
            ramTotalMb = totalKb / 1024L,
            ramUsedMb = usedKb / 1024L,
            ramAvailableMb = availableKb / 1024L,
            swapTotalMb = swapTotalKb / 1024L,
            swapUsedMb = (swapTotalKb - swapFreeKb).coerceAtLeast(0L) / 1024L,
            cachedMb = cachedKb / 1024L
        )
    }

    fun parseThermalZones(raw: String): List<ThermalZone> {
        val zones = mutableListOf<ThermalZone>()
        raw.lineSequence().forEach { line ->
            val parts = line.split("|")
            if (parts.size < 2) return@forEach
            val name = parts[0].trim().ifBlank { "Sensor" }
            if (!isTemperatureZoneName(name)) return@forEach
            val rawNum = parts[1].trim().toFloatOrNull() ?: return@forEach
            val celsius = when {
                rawNum >= 1000f -> rawNum / 1000f
                rawNum >= 200f -> rawNum / 10f
                else -> rawNum
            }
            if (celsius in 5f..135f) {
                zones.add(ThermalZone(name = name, tempCelsius = celsius))
            }
        }
        return zones
            .sortedWith(compareByDescending<ThermalZone> { it.tempCelsius }.thenBy { it.name.lowercase() })
            .distinctBy { it.name.lowercase() }
    }

    /**
     * Returns all valid temperature sensors for Home Temp card rotation, sorted hottest first with
     * unique names. Appends the `dumpsys battery` reading when no sysfs `battery` thermal zone exists.
     */
    fun buildRotatableThermalZones(
        thermalZones: List<ThermalZone>,
        batteryTempCelsius: Float
    ): List<ThermalZone> {
        val sorted = thermalZones
            .sortedWith(compareByDescending<ThermalZone> { it.tempCelsius }.thenBy { it.name.lowercase() })
            .distinctBy { it.name.lowercase() }
        val hasBatteryZone = sorted.any {
            val lower = it.name.trim().lowercase()
            lower == "battery" || lower == "batt" || lower == "battery_therm" || lower == "batt_therm"
        }
        return if (!hasBatteryZone && batteryTempCelsius in 5f..135f) {
            (sorted + ThermalZone(name = "battery", tempCelsius = batteryTempCelsius))
                .sortedWith(compareByDescending<ThermalZone> { it.tempCelsius }.thenBy { it.name.lowercase() })
        } else {
            sorted
        }
    }

    /**
     * Resolves the active index in [zones] by [selectedName] (case-insensitive), falling back
     * to index 0 (hottest sensor) when unset or when that sensor is no longer present.
     */
    fun resolveThermalZoneIndex(zones: List<ThermalZone>, selectedName: String?): Int {
        if (zones.isEmpty()) return -1
        if (selectedName.isNullOrBlank()) return 0
        val idx = zones.indexOfFirst { it.name.equals(selectedName, ignoreCase = true) }
        return if (idx >= 0) idx else 0
    }

    /**
     * Steps forward or backward through [zones] with wrap-around, returning the newly selected zone.
     */
    fun stepThermalZone(zones: List<ThermalZone>, selectedName: String?, delta: Int): ThermalZone? {
        if (zones.isEmpty()) return null
        val currentIdx = resolveThermalZoneIndex(zones, selectedName)
        val size = zones.size
        val nextIdx = ((currentIdx + delta) % size + size) % size
        return zones[nextIdx]
    }

    private val NON_TEMP_THERMAL_ZONE_REGEX = Regex(
        "(?:^|[_\\-.])(adc|raw|mv|uv|ma|ua|ohm|ohms|resistance|vbat|ibat|vbus|ibus|cycle|cycles|count|counter|voltage|volt|curr|current|amp|amps|capacity|percent|pct|status|health|present|online|flag|mode|state)(?:$|[_\\-.]|[0-9])|(?:battery|batt)[_\\-.]soc(?:$|[_\\-.]|[0-9])",
        RegexOption.IGNORE_CASE
    )

    /**
     * Rejects non-temperature sysfs pseudo-zones exposed under /sys/class/thermal/thermal_zone*
     * (for example Pixel/Tensor's `battery_cycle` charge cycle counter and `usbc_therm_adc` raw
     * ADC channel), even when the zone name contains `therm` or `temp`, while preserving real
     * calibrated thermistors such as `battery`, `soc_therm`, `usb_pwr_therm`, `usb_pwr_therm2`,
     * `BIG`, `MID`, `LITTLE`, and `skin-therm`.
     */
    internal fun isTemperatureZoneName(name: String): Boolean {
        val normalized = name.trim().lowercase()
        if (normalized.isEmpty()) return false
        return !NON_TEMP_THERMAL_ZONE_REGEX.containsMatchIn(normalized)
    }

    fun parseCores(raw: String, availableGovernorsOut: MutableList<String>? = null): List<CoreInfo> {
        val cores = mutableListOf<CoreInfo>()
        raw.lineSequence().forEach { line ->
            val trimmed = line.trim()
            if (trimmed.startsWith("GOVS|")) {
                val govs = trimmed.removePrefix("GOVS|").trim().split(Regex("\\s+")).filter { it.isNotBlank() }
                availableGovernorsOut?.addAll(govs.distinct())
                return@forEach
            }
            val parts = trimmed.split("|")
            if (parts.size < 6) return@forEach
            val idx = parts[0].toIntOrNull() ?: return@forEach
            val online = parts[1].trim() != "0"
            val curMhz = (parts[2].trim().toLongOrNull() ?: 0L).div(1000L).toInt()
            val minMhz = (parts[3].trim().toLongOrNull() ?: 0L).div(1000L).toInt()
            val maxMhz = (parts[4].trim().toLongOrNull() ?: 0L).div(1000L).toInt()
            val gov = parts[5].trim().ifBlank { "—" }
            cores.add(
                CoreInfo(
                    index = idx,
                    online = online,
                    currentFreqMhz = curMhz,
                    minFreqMhz = minMhz,
                    maxFreqMhz = maxMhz,
                    governor = gov
                )
            )
        }
        return cores.sortedBy { it.index }
    }

    fun parseDfStorage(raw: String): List<StorageInfo> {
        val targets = listOf("/data", "/system", "/product", "/vendor", "/storage/emulated")
        val seen = mutableSetOf<String>()
        val result = mutableListOf<StorageInfo>()

        raw.lineSequence().forEach { line ->
            val cols = line.trim().split(Regex("\\s+"))
            if (cols.size < 6) return@forEach
            val mount = cols[5]
            if (mount !in targets && !mount.startsWith("/data")) return@forEach
            if (!seen.add(mount)) return@forEach
            val totalKb = cols[1].toLongOrNull() ?: return@forEach
            val usedKb = cols[2].toLongOrNull() ?: return@forEach
            val availKb = cols[3].toLongOrNull() ?: return@forEach
            if (totalKb <= 0L) return@forEach
            val kbPerGb = 1024f * 1024f
            result.add(
                StorageInfo(
                    mountPoint = mount,
                    totalGb = totalKb / kbPerGb,
                    usedGb = usedKb / kbPerGb,
                    availableGb = availKb / kbPerGb
                )
            )
        }
        return result.sortedByDescending { it.totalGb }
    }

    fun parseBatteryDump(raw: String): BatteryInfo {
        val map = mutableMapOf<String, String>()
        raw.lineSequence().forEach { line ->
            val idx = line.indexOf(':')
            if (idx <= 0) return@forEach
            map[line.substring(0, idx).trim().lowercase()] = line.substring(idx + 1).trim()
        }
        val level = map["level"]?.toIntOrNull() ?: -1
        val tempRaw = map["temperature"]?.toFloatOrNull() ?: 0f
        val tempC = if (tempRaw >= 100f) tempRaw / 10f else tempRaw
        val voltage = map["voltage"]?.toIntOrNull() ?: 0
        val statusCode = map["status"]?.toIntOrNull()
        val healthCode = map["health"]?.toIntOrNull()

        val status = when (statusCode) {
            2 -> "Charging"
            3 -> "Discharging"
            4 -> "Not Charging"
            5 -> "Full"
            else -> map["status"] ?: "Unknown"
        }
        val health = when (healthCode) {
            2 -> "Good"
            3 -> "Overheat"
            4 -> "Dead"
            5 -> "Over Voltage"
            7 -> "Cold"
            else -> map["health"] ?: "Unknown"
        }

        return BatteryInfo(
            levelPercent = level,
            tempCelsius = tempC,
            voltageMv = voltage,
            status = status,
            health = health,
            technology = map["technology"].orEmpty()
        )
    }

    private val THREADTIME_REGEX = Regex(
        """^(\d{2}-\d{2}\s+\d{2}:\d{2}:\d{2}\.\d{3})\s+\d+\s+\d+\s+([VDIWEF])\s+([^:]+):\s*(.*)$"""
    )

    private val DMESG_REGEX = Regex("""^\[\s*([0-9.]+)\]\s*(.*)$""")

    fun parseLogLines(raw: String, source: LogSource): List<LogEntry> {
        return raw.lineSequence()
            .filter { it.isNotBlank() }
            .map { line ->
                if (source == LogSource.KERNEL) {
                    val m = DMESG_REGEX.matchEntire(line)
                    val level = when {
                        line.contains("error", true) || line.contains("fail", true) -> LogLevel.ERROR
                        line.contains("warn", true) -> LogLevel.WARN
                        else -> LogLevel.INFO
                    }
                    LogEntry(
                        raw = line,
                        timestamp = m?.groupValues?.get(1)?.let { "${it}s" }.orEmpty(),
                        level = level,
                        tag = "kernel",
                        message = m?.groupValues?.get(2) ?: line
                    )
                } else {
                    val m = THREADTIME_REGEX.matchEntire(line)
                    if (m != null) {
                        val level = when (m.groupValues[2]) {
                            "V" -> LogLevel.VERBOSE
                            "D" -> LogLevel.DEBUG
                            "I" -> LogLevel.INFO
                            "W" -> LogLevel.WARN
                            "E" -> LogLevel.ERROR
                            "F" -> LogLevel.FATAL
                            else -> LogLevel.INFO
                        }
                        LogEntry(
                            raw = line,
                            timestamp = m.groupValues[1],
                            level = level,
                            tag = m.groupValues[3].trim(),
                            message = m.groupValues[4]
                        )
                    } else {
                        LogEntry(
                            raw = line,
                            timestamp = "",
                            level = LogLevel.INFO,
                            tag = source.label,
                            message = line
                        )
                    }
                }
            }
            .toList()
    }
}

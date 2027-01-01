package dev.rootbox.app.features.monitor

data class CpuStatCounters(
    val total: Long,
    val idle: Long
)

data class CoreInfo(
    val index: Int,
    val online: Boolean,
    val currentFreqMhz: Int,
    val minFreqMhz: Int,
    val maxFreqMhz: Int,
    val governor: String
)

data class ThermalZone(
    val name: String,
    val tempCelsius: Float
)

data class MemorySnapshot(
    val ramTotalMb: Long = 0,
    val ramUsedMb: Long = 0,
    val ramAvailableMb: Long = 0,
    val swapTotalMb: Long = 0,
    val swapUsedMb: Long = 0,
    val cachedMb: Long = 0
) {
    val ramUsedFraction: Float
        get() = if (ramTotalMb > 0) (ramUsedMb.toFloat() / ramTotalMb).coerceIn(0f, 1f) else 0f
}

data class StorageInfo(
    val mountPoint: String,
    val totalGb: Float,
    val usedGb: Float,
    val availableGb: Float
) {
    val usedFraction: Float
        get() = if (totalGb > 0f) (usedGb / totalGb).coerceIn(0f, 1f) else 0f
}

data class BatteryInfo(
    val levelPercent: Int = -1,
    val tempCelsius: Float = 0f,
    val voltageMv: Int = 0,
    val status: String = "Unknown",
    val health: String = "Unknown",
    val technology: String = ""
)

data class SystemSnapshot(
    val timestampMs: Long = System.currentTimeMillis(),
    val cpuUsagePercent: Float = 0f,
    val cores: List<CoreInfo> = emptyList(),
    val availableGovernors: List<String> = emptyList(),
    val thermalZones: List<ThermalZone> = emptyList(),
    val memory: MemorySnapshot = MemorySnapshot(),
    val storage: List<StorageInfo> = emptyList(),
    val battery: BatteryInfo = BatteryInfo(),
    val uptimeLabel: String = "—",
    val loadAverage: String = ""
) {
    val hottestTempC: Float?
        get() = thermalZones.maxByOrNull { it.tempCelsius }?.tempCelsius
            ?: battery.tempCelsius.takeIf { it > 0f }
}

enum class LogLevel(val code: String, val priority: Int) {
    VERBOSE("V", 0),
    DEBUG("D", 1),
    INFO("I", 2),
    WARN("W", 3),
    ERROR("E", 4),
    FATAL("F", 5)
}

enum class LogSource(val label: String, val bufferArg: String) {
    MAIN("Main", "main"),
    SYSTEM("System", "system"),
    CRASH("Crash", "crash"),
    KERNEL("Kernel (dmesg)", "dmesg")
}

data class LogEntry(
    val raw: String,
    val timestamp: String,
    val level: LogLevel,
    val tag: String,
    val message: String
)

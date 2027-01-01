package dev.rootbox.app.features.monitor

import dev.rootbox.app.core.RootDetector
import dev.rootbox.app.core.RootShell
import dev.rootbox.app.core.ShellEscape
import dev.rootbox.app.core.ShellResult
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

class MonitorRepository {
    private var previousCpuStat: CpuStatCounters? = null

    suspend fun collectSnapshot(): SystemSnapshot = withContext(Dispatchers.IO) {
        val script = """
            echo "<<<STAT>>>"
            IFS= read -r _stat < /proc/stat 2>/dev/null && echo "${'$'}_stat"
            echo "<<<LOAD>>>"
            read -r _l1 _l2 _l3 _rest < /proc/loadavg 2>/dev/null && echo "${'$'}_l1 ${'$'}_l2 ${'$'}_l3"
            echo "<<<UPTIME>>>"
            read -r _up _rest < /proc/uptime 2>/dev/null && echo "${'$'}{_up%%.*}"
            echo "<<<MEM>>>"
            cat /proc/meminfo 2>/dev/null || true
            echo "<<<CORES>>>"
            if [ -f /sys/devices/system/cpu/cpu0/cpufreq/scaling_available_governors ]; then
              IFS= read -r _govs < /sys/devices/system/cpu/cpu0/cpufreq/scaling_available_governors 2>/dev/null && echo "GOVS|${'$'}_govs"
            fi
            for cpu in /sys/devices/system/cpu/cpu[0-9]*; do
              [ -d "${'$'}cpu" ] || continue
              idx=${'$'}{cpu##*cpu}
              online=1
              [ -r "${'$'}cpu/online" ] && read -r online < "${'$'}cpu/online" 2>/dev/null
              cur=0; min=0; max=0; gov=""
              [ -r "${'$'}cpu/cpufreq/scaling_cur_freq" ] && read -r cur < "${'$'}cpu/cpufreq/scaling_cur_freq" 2>/dev/null
              [ -r "${'$'}cpu/cpufreq/cpuinfo_min_freq" ] && read -r min < "${'$'}cpu/cpufreq/cpuinfo_min_freq" 2>/dev/null
              [ -r "${'$'}cpu/cpufreq/cpuinfo_max_freq" ] && read -r max < "${'$'}cpu/cpufreq/cpuinfo_max_freq" 2>/dev/null
              [ -r "${'$'}cpu/cpufreq/scaling_governor" ] && read -r gov < "${'$'}cpu/cpufreq/scaling_governor" 2>/dev/null
              echo "${'$'}idx|${'$'}online|${'$'}cur|${'$'}min|${'$'}max|${'$'}gov"
            done
            echo "<<<THERMAL>>>"
            for z in /sys/class/thermal/thermal_zone*; do
              [ -d "${'$'}z" ] || continue
              t="${'$'}{z##*/}"; v=""
              [ -r "${'$'}z/type" ] && IFS= read -r t < "${'$'}z/type" 2>/dev/null
              [ -r "${'$'}z/temp" ] && read -r v < "${'$'}z/temp" 2>/dev/null
              [ -n "${'$'}v" ] && echo "${'$'}t|${'$'}v"
            done
            echo "<<<DF>>>"
            df -k 2>/dev/null || true
            echo "<<<BATTERY>>>"
            dumpsys battery 2>/dev/null || true
        """.trimIndent()

        val result = RootShell.run(script, timeoutSeconds = 10)
        val sections = RootDetector.parseKeyValueSections(result.stdout)

        val currentCpu = MonitorParsers.parseCpuStatLine(sections["STAT"].orEmpty())
        val cpuPercent = MonitorParsers.computeCpuPercent(previousCpuStat, currentCpu)
        previousCpuStat = currentCpu

        val availableGovernors = mutableListOf<String>()
        val cores = MonitorParsers.parseCores(sections["CORES"].orEmpty(), availableGovernors)
        val thermals = MonitorParsers.parseThermalZones(sections["THERMAL"].orEmpty()).take(14)
        val mem = MonitorParsers.parseMeminfo(sections["MEM"].orEmpty())
        val storage = MonitorParsers.parseDfStorage(sections["DF"].orEmpty())
        val battery = MonitorParsers.parseBatteryDump(sections["BATTERY"].orEmpty())
        val uptimeSec = sections["UPTIME"]?.toLongOrNull() ?: -1L

        SystemSnapshot(
            timestampMs = System.currentTimeMillis(),
            cpuUsagePercent = cpuPercent,
            cores = cores,
            availableGovernors = availableGovernors.distinct(),
            thermalZones = thermals,
            memory = mem,
            storage = storage,
            battery = battery,
            uptimeLabel = RootDetector.formatUptime(uptimeSec),
            loadAverage = sections["LOAD"].orEmpty().trim()
        )
    }

    suspend fun setCpuGovernor(governor: String): ShellResult = withContext(Dispatchers.IO) {
        val safeGov = ShellEscape.quote(governor.trim())
        val cmd = """
            applied=0
            for g in /sys/devices/system/cpu/cpu*/cpufreq/scaling_governor; do
              if [ -w "${'$'}g" ] || chmod 644 "${'$'}g" 2>/dev/null; then
                if echo $safeGov > "${'$'}g" 2>/dev/null; then
                  applied=$((applied + 1))
                fi
              fi
            done
            if [ "${'$'}applied" -gt 0 ]; then
              echo "Applied governor $governor to ${'$'}applied core(s)."
              exit 0
            else
              echo "Governor could not be written on this kernel." >&2
              exit 1
            fi
        """.trimIndent()
        RootShell.run(cmd, timeoutSeconds = 10)
    }

    suspend fun fetchLogs(source: LogSource, lineCount: Int = 250): Result<List<LogEntry>> = withContext(Dispatchers.IO) {
        val count = lineCount.coerceIn(50, 1000)
        val cmd = if (source == LogSource.KERNEL) {
            "dmesg 2>/dev/null | tail -n $count"
        } else {
            "logcat -b ${ShellEscape.quote(source.bufferArg)} -d -v threadtime -t $count"
        }
        val res = RootShell.run(cmd, timeoutSeconds = 12)
        if (!res.isSuccess && res.stdout.isBlank()) {
            Result.failure(IllegalStateException(res.stderr.ifBlank { "Unable to read ${source.label} logs." }))
        } else {
            Result.success(MonitorParsers.parseLogLines(res.stdout, source).asReversed())
        }
    }

    suspend fun clearLogcat(): ShellResult = withContext(Dispatchers.IO) {
        RootShell.run("logcat -c", timeoutSeconds = 8)
    }
}

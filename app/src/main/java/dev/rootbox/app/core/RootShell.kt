package dev.rootbox.app.core

import android.os.Build
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.util.concurrent.TimeUnit

object RootShell {
    private const val MAX_OUTPUT_BYTES = 2 * 1024 * 1024 // 2 MiB safety cap

    private val CANDIDATE_SU_PATHS = listOf(
        "su",
        "/system/xbin/su",
        "/system/bin/su",
        "/sbin/su",
        "/debug_ramdisk/su",
        "/data/adb/ksu/bin/su",
        "/data/adb/ap/bin/su",
        "/data/adb/magisk/su",
        "/su/bin/su",
        "/vendor/bin/su"
    )

    @Volatile
    private var config: SuConfig = SuConfig()

    @Volatile
    private var cachedCommand: List<String>? = null

    @Volatile
    private var cachedSuPath: String = ""

    @Volatile
    private var cachedMountMaster: Boolean = false

    fun updateConfig(newConfig: SuConfig) {
        if (config != newConfig) {
            config = newConfig
            resetCache()
        }
    }

    fun getConfig(): SuConfig = config

    fun resetCache() {
        cachedCommand = null
        cachedSuPath = ""
        cachedMountMaster = false
    }

    private fun buildCandidateCommands(): List<Pair<String, List<String>>> {
        val currentCfg = config
        val paths = buildList {
            val custom = currentCfg.customSuPath.trim()
            if (custom.isNotEmpty()) add(custom)
            CANDIDATE_SU_PATHS.forEach { if (it !in this) add(it) }
        }

        val candidates = mutableListOf<Pair<String, List<String>>>()
        val cached = cachedCommand
        if (cached != null && currentCfg.customSuPath.isBlank()) {
            candidates.add(cachedSuPath.ifBlank { cached.first() } to cached)
        } else if (cached != null && cached.first() == currentCfg.customSuPath.trim()) {
            candidates.add(cachedSuPath.ifBlank { cached.first() } to cached)
        }

        val modeLists: (String) -> List<List<String>> = { suPath ->
            when (currentCfg.invocationMode) {
                SuInvocationMode.AUTO -> listOf(
                    listOf(suPath, "-mm", "-c", "sh"),
                    listOf(suPath, "-M", "-c", "sh"),
                    listOf(suPath, "-c", "sh"),
                    listOf(suPath)
                )
                SuInvocationMode.MOUNT_MASTER -> listOf(listOf(suPath, "-mm", "-c", "sh"))
                SuInvocationMode.LEGACY_MASTER -> listOf(listOf(suPath, "-M", "-c", "sh"))
                SuInvocationMode.STANDARD_C -> listOf(listOf(suPath, "-c", "sh"))
                SuInvocationMode.INTERACTIVE -> listOf(listOf(suPath))
            }
        }

        for (suPath in paths) {
            for (args in modeLists(suPath)) {
                if (candidates.none { it.second == args }) {
                    candidates.add(suPath to args)
                }
            }
            // If user explicitly set a custom path, try only that path first before falling back only in AUTO
            if (currentCfg.customSuPath.isNotBlank() && suPath == currentCfg.customSuPath.trim() && currentCfg.invocationMode != SuInvocationMode.AUTO) {
                break
            }
        }
        return candidates
    }

    private fun readBounded(stream: InputStream, buffer: ByteArrayOutputStream) {
        val chunk = ByteArray(8192)
        var total = 0
        var truncated = false
        while (true) {
            val read = stream.read(chunk)
            if (read <= 0) break
            val remaining = MAX_OUTPUT_BYTES - total
            if (remaining > 0) {
                val toWrite = minOf(read, remaining)
                buffer.write(chunk, 0, toWrite)
                total += toWrite
            } else if (!truncated) {
                val marker = "\n... [output truncated at 2 MB]".toByteArray(Charsets.UTF_8)
                buffer.write(marker)
                truncated = true
            }
        }
    }

    private fun executeOnce(args: List<String>, command: String, timeoutSeconds: Long): ShellResult {
        val startMs = System.currentTimeMillis()
        val label = args.joinToString(" ")
        return try {
            val process = ProcessBuilder(args).start()
            val stdoutBuf = ByteArrayOutputStream()
            val stderrBuf = ByteArrayOutputStream()

            val outThread = Thread {
                runCatching { readBounded(process.inputStream, stdoutBuf) }
            }.apply { isDaemon = true; start() }
            val errThread = Thread {
                runCatching { readBounded(process.errorStream, stderrBuf) }
            }.apply { isDaemon = true; start() }

            runCatching {
                process.outputStream.bufferedWriter(Charsets.UTF_8).use { writer ->
                    writer.write(command)
                    writer.newLine()
                    writer.write("exit $?")
                    writer.newLine()
                    writer.flush()
                }
            }

            val finished = process.waitFor(timeoutSeconds, TimeUnit.SECONDS)
            if (!finished) {
                process.destroyForcibly()
                return ShellResult(
                    exitCode = -1,
                    stdout = stdoutBuf.toString(Charsets.UTF_8.name()).trim(),
                    stderr = "Timed out after ${timeoutSeconds}s.",
                    durationMs = System.currentTimeMillis() - startMs,
                    usedCommand = label
                )
            }
            outThread.join(1500)
            errThread.join(1500)

            ShellResult(
                exitCode = process.exitValue(),
                stdout = stdoutBuf.toString(Charsets.UTF_8.name()).trim(),
                stderr = stderrBuf.toString(Charsets.UTF_8.name()).trim(),
                durationMs = System.currentTimeMillis() - startMs,
                usedCommand = label
            )
        } catch (e: Exception) {
            ShellResult(
                exitCode = -1,
                stdout = "",
                stderr = e.message ?: "Failed to execute $label",
                durationMs = System.currentTimeMillis() - startMs,
                usedCommand = label
            )
        }
    }

    /** Executes a shell command with the cached working su method (or probes automatically). */
    fun run(command: String, timeoutSeconds: Long = 20): ShellResult {
        val active = cachedCommand
        if (active != null) {
            return executeOnce(active, command, timeoutSeconds)
        }
        val probed = probeWorkingSu(timeoutSeconds = minOf(timeoutSeconds, 10L))
        if (!probed.isSuccess) return probed
        val verified = cachedCommand ?: return probed
        return executeOnce(verified, command, timeoutSeconds)
    }

    /** Runs a non-root shell command safely (useful for read-only fallbacks). */
    fun runUnprivileged(command: String, timeoutSeconds: Long = 10): ShellResult {
        return executeOnce(listOf("sh", "-c", command), "", timeoutSeconds)
    }

    /** Probes all candidate su paths & invocation flags until one actually yields uid=0. */
    private fun probeWorkingSu(timeoutSeconds: Long = 8): ShellResult {
        resetCache()
        var lastResult = ShellResult(-1, "", "No working su binary found on this device.")
        for ((suPath, args) in buildCandidateCommands()) {
            val res = executeOnce(args, "id -u", timeoutSeconds)
            val firstLine = res.stdout.lineSequence().firstOrNull()?.trim()
            if (res.isSuccess && firstLine == "0") {
                cachedCommand = args
                cachedSuPath = suPath
                cachedMountMaster = args.contains("-mm") || args.contains("-M")
                return res
            }
            // Keep most informative failure (prefer permission denied over binary missing)
            val isMissing = res.stderr.contains("No such file", ignoreCase = true) ||
                res.stderr.contains("error=2", ignoreCase = true) ||
                res.stderr.contains("not found", ignoreCase = true)
            if (!isMissing || lastResult.stderr.contains("No working su")) {
                lastResult = res
            }
        }
        return lastResult
    }

    suspend fun detectEnvironment(): RootEnvironment = withContext(Dispatchers.IO) {
        val deviceModel = "${Build.MANUFACTURER} ${Build.MODEL}".trim()
        val androidVersion = Build.VERSION.RELEASE ?: "Unknown"
        val sdkInt = Build.VERSION.SDK_INT
        val cpuAbi = Build.SUPPORTED_ABIS.firstOrNull() ?: "unknown"
        val fingerprint = Build.FINGERPRINT ?: ""

        val probeId = probeWorkingSu(timeoutSeconds = 10)
        val hasRoot = probeId.isSuccess && probeId.stdout.lineSequence().firstOrNull()?.trim() == "0"
        if (!hasRoot) {
            return@withContext RootEnvironment(
                hasRoot = false,
                manager = RootManager.NONE,
                androidVersion = androidVersion,
                sdkInt = sdkInt,
                deviceModel = deviceModel,
                cpuAbi = cpuAbi,
                buildFingerprint = fingerprint,
                diagnosticMessage = probeId.stderr.ifBlank {
                    "Grant root access in Magisk, KernelSU, APatch, or your su manager. If using a custom su binary path, set it in Su Settings."
                }
            )
        }

        val activeSuCmd = cachedCommand?.joinToString(" ") ?: "su"
        val probeScript = """
            echo "<<<MAGISK_V>>>"
            (magisk -v || /data/adb/magisk/magisk -v || true) 2>/dev/null | head -n 1
            echo "<<<MAGISK_CLI>>>"
            if command -v magisk >/dev/null 2>&1 || [ -x /data/adb/magisk/magisk ]; then echo "1"; else echo "0"; fi
            echo "<<<MAGISK_DIR>>>"
            if [ -d /data/adb/magisk ]; then echo "1"; else echo "0"; fi
            echo "<<<KSUD_V>>>"
            (if [ -x /data/adb/ksud ]; then /data/adb/ksud -V; elif command -v ksud >/dev/null 2>&1; then ksud -V; fi || true) 2>/dev/null | head -n 1
            echo "<<<KSUD_CLI>>>"
            if [ -x /data/adb/ksud ] || command -v ksud >/dev/null 2>&1; then echo "1"; else echo "0"; fi
            echo "<<<KSU_DIR>>>"
            if [ -d /data/adb/ksu ]; then echo "1"; else echo "0"; fi
            echo "<<<APD_V>>>"
            (if [ -x /data/adb/apd ]; then /data/adb/apd -V; elif command -v apd >/dev/null 2>&1; then apd -V; fi || true) 2>/dev/null | head -n 1
            echo "<<<APD_CLI>>>"
            if [ -x /data/adb/apd ] || command -v apd >/dev/null 2>&1; then echo "1"; else echo "0"; fi
            echo "<<<AP_DIR>>>"
            if [ -d /data/adb/ap ]; then echo "1"; else echo "0"; fi
            echo "<<<SU_V>>>"
            (${ShellEscape.quote(cachedSuPath.ifBlank { "su" })} -v || true) 2>/dev/null | head -n 1
            echo "<<<SUPERSU_BIN>>>"
            if [ -e /system/xbin/daemonsu ] || [ -d /su ]; then echo "1"; else echo "0"; fi
            echo "<<<MODULES_DIR>>>"
            if [ -d /data/adb/modules ]; then echo "1"; else echo "0"; fi
            echo "<<<RESETPROP>>>"
            for p in /data/adb/magisk/resetprop /data/adb/ksu/bin/resetprop /data/adb/ap/bin/resetprop; do
              if [ -x "${'$'}p" ]; then echo "${'$'}p"; break; fi
            done
            if command -v resetprop >/dev/null 2>&1; then command -v resetprop; fi
            echo "<<<BUSYBOX>>>"
            for p in /data/adb/magisk/busybox /data/adb/ksu/bin/busybox /data/adb/ap/bin/busybox; do
              if [ -x "${'$'}p" ]; then echo "${'$'}p"; break; fi
            done
            if command -v busybox >/dev/null 2>&1; then command -v busybox; fi
            echo "<<<SELINUX>>>"
            getenforce 2>/dev/null || echo "Unknown"
            echo "<<<KERNEL>>>"
            uname -r 2>/dev/null || cat /proc/version 2>/dev/null | head -n 1
            echo "<<<UPTIME>>>"
            cut -d' ' -f1 /proc/uptime 2>/dev/null | cut -d'.' -f1
        """.trimIndent()

        val probeResult = run(probeScript, timeoutSeconds = 12)
        val sections = RootDetector.parseKeyValueSections(probeResult.stdout)

        val resetpropPath = sections["RESETPROP"].orEmpty().lineSequence().firstOrNull { it.isNotBlank() }.orEmpty()
        val busyboxPath = sections["BUSYBOX"].orEmpty().lineSequence().firstOrNull { it.isNotBlank() }.orEmpty()

        val probeOutput = RootDetector.ProbeOutput(
            magiskVersion = sections["MAGISK_V"].orEmpty(),
            ksudVersion = sections["KSUD_V"].orEmpty(),
            apdVersion = sections["APD_V"].orEmpty(),
            suVersion = sections["SU_V"].orEmpty(),
            hasMagiskDir = sections["MAGISK_DIR"] == "1",
            hasKsuDir = sections["KSU_DIR"] == "1",
            hasApatchDir = sections["AP_DIR"] == "1",
            hasSuperSuBinary = sections["SUPERSU_BIN"] == "1",
            hasModulesDir = sections["MODULES_DIR"] == "1",
            resetpropPath = resetpropPath,
            busyboxPath = busyboxPath,
            selinuxMode = sections["SELINUX"].orEmpty().ifBlank { "Unknown" },
            kernelVersion = sections["KERNEL"].orEmpty(),
            uptimeSeconds = sections["UPTIME"]?.toLongOrNull() ?: -1L,
            hasMagiskCli = sections["MAGISK_CLI"] == "1",
            hasKsudCli = sections["KSUD_CLI"] == "1",
            hasApdCli = sections["APD_CLI"] == "1"
        )

        val (manager, managerVersion) = RootDetector.classifyManager(probeOutput)
        val backend = RootDetector.chooseModuleBackend(probeOutput, manager)

        RootEnvironment(
            hasRoot = true,
            manager = manager,
            managerVersion = managerVersion,
            activeSuPath = cachedSuPath.ifBlank { "su" },
            activeSuInvocation = activeSuCmd,
            androidVersion = androidVersion,
            sdkInt = sdkInt,
            deviceModel = deviceModel,
            kernelVersion = probeOutput.kernelVersion,
            cpuAbi = cpuAbi,
            buildFingerprint = fingerprint,
            uptimeLabel = RootDetector.formatUptime(probeOutput.uptimeSeconds),
            capabilities = RootCapabilities(
                hasAdbModulesDir = probeOutput.hasModulesDir,
                moduleInstallBackend = backend,
                hasResetprop = resetpropPath.isNotBlank(),
                resetpropPath = resetpropPath,
                hasBusybox = busyboxPath.isNotBlank(),
                busyboxPath = busyboxPath,
                mountMasterSupported = cachedMountMaster,
                selinuxMode = probeOutput.selinuxMode
            )
        )
    }

    suspend fun runAsync(command: String, timeoutSeconds: Long = 20): ShellResult =
        withContext(Dispatchers.IO) { run(command, timeoutSeconds) }
}

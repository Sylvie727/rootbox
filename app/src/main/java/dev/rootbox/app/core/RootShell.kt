package dev.rootbox.app.core

import android.os.Build
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.BufferedReader
import java.io.BufferedWriter
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.io.InputStreamReader
import java.io.OutputStreamWriter
import java.util.UUID
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException

object RootShell {
    private const val MAX_OUTPUT_BYTES = 2 * 1024 * 1024 // 2 MiB safety cap
    private const val MAX_OUTPUT_CHARS = 1024 * 1024 // 1M chars safety cap for persistent reader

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

    private val sessionLock = Any()
    private var activeSession: PersistentSession? = null

    private val ioExecutor = Executors.newCachedThreadPool { runnable ->
        Thread(runnable, "rootbox-su-io").apply { isDaemon = true }
    }

    private class PersistentSession(
        val args: List<String>,
        val process: Process,
        val writer: BufferedWriter,
        val stdoutReader: BufferedReader,
        val stderrBuffer: StringBuilder,
        val stderrThread: Thread
    ) {
        val label: String = args.joinToString(" ")

        fun isAlive(): Boolean = runCatching { process.isAlive }.getOrDefault(false)

        fun drainStderr(): String = synchronized(stderrBuffer) {
            if (stderrBuffer.isEmpty()) return ""
            val text = stderrBuffer.toString().trim()
            stderrBuffer.setLength(0)
            text
        }

        fun close() {
            runCatching {
                writer.write("\nexit\n")
                writer.flush()
            }
            runCatching { writer.close() }
            runCatching { stdoutReader.close() }
            runCatching { process.destroy() }
            if (runCatching { process.isAlive }.getOrDefault(false)) {
                runCatching { process.destroyForcibly() }
            }
        }
    }

    fun updateConfig(newConfig: SuConfig) {
        if (config != newConfig) {
            config = newConfig
            resetCache()
        }
    }

    fun getConfig(): SuConfig = config

    fun resetCache() {
        synchronized(sessionLock) {
            activeSession?.close()
            activeSession = null
            cachedCommand = null
            cachedSuPath = ""
            cachedMountMaster = false
        }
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
            if (currentCfg.customSuPath.isNotBlank() && suPath == currentCfg.customSuPath.trim() && currentCfg.invocationMode != SuInvocationMode.AUTO) {
                break
            }
        }
        return candidates
    }

    private fun openPersistentSession(args: List<String>): PersistentSession {
        val process = ProcessBuilder(args).start()
        val stderrBuffer = StringBuilder(256)
        val stderrThread = Thread({
            runCatching {
                BufferedReader(InputStreamReader(process.errorStream, Charsets.UTF_8)).use { errReader ->
                    val buf = CharArray(2048)
                    while (true) {
                        val n = errReader.read(buf)
                        if (n <= 0) break
                        synchronized(stderrBuffer) {
                            val remain = 16_384 - stderrBuffer.length
                            if (remain > 0) {
                                stderrBuffer.append(buf, 0, minOf(n, remain))
                            }
                        }
                    }
                }
            }
        }, "rootbox-su-err").apply {
            isDaemon = true
            start()
        }
        return PersistentSession(
            args = args,
            process = process,
            writer = BufferedWriter(OutputStreamWriter(process.outputStream, Charsets.UTF_8)),
            stdoutReader = BufferedReader(InputStreamReader(process.inputStream, Charsets.UTF_8), 16_384),
            stderrBuffer = stderrBuffer,
            stderrThread = stderrThread
        )
    }

    private fun runInSession(
        session: PersistentSession,
        command: String,
        timeoutSeconds: Long
    ): ShellResult {
        val startMs = System.currentTimeMillis()
        val token = UUID.randomUUID().toString().replace("-", "").take(12)
        val startMarker = "__RB_START_${token}__"
        val endPrefix = "__RB_END_${token}:"

        // Discard any leftover stderr from prior command
        session.drainStderr()

        val future = ioExecutor.submit<Pair<Int, String>> {
            session.writer.write("echo '$startMarker'\n")
            session.writer.write(command)
            if (!command.endsWith("\n")) session.writer.newLine()
            session.writer.write("__rb_rc=\$?\n")
            session.writer.write("echo '${endPrefix}'\"\$__rb_rc\"'__'\n")
            session.writer.flush()

            var started = false
            var truncated = false
            val out = StringBuilder(512)
            while (true) {
                val line = session.stdoutReader.readLine() ?: throw IllegalStateException("Root shell closed.")
                if (!started) {
                    if (line == startMarker) started = true
                    continue
                }
                if (line.startsWith(endPrefix) && line.endsWith("__")) {
                    val codeStr = line.removePrefix(endPrefix).removeSuffix("__")
                    val code = codeStr.toIntOrNull() ?: 0
                    return@submit code to out.toString().trim()
                }
                if (out.length < MAX_OUTPUT_CHARS) {
                    val remain = MAX_OUTPUT_CHARS - out.length
                    if (line.length <= remain) {
                        out.append(line).append('\n')
                    } else {
                        out.append(line, 0, remain).append("\n... [output truncated]")
                        truncated = true
                    }
                } else if (!truncated) {
                    out.append("\n... [output truncated]")
                    truncated = true
                }
            }
            @Suppress("UNREACHABLE_CODE")
            -1 to ""
        }

        return try {
            val (exitCode, stdout) = future.get(timeoutSeconds, TimeUnit.SECONDS)
            val stderr = session.drainStderr()
            ShellResult(
                exitCode = exitCode,
                stdout = stdout,
                stderr = stderr,
                durationMs = System.currentTimeMillis() - startMs,
                usedCommand = session.label
            )
        } catch (e: TimeoutException) {
            future.cancel(true)
            session.close()
            ShellResult(
                exitCode = -1,
                stdout = "",
                stderr = "Timed out after ${timeoutSeconds}s.",
                durationMs = System.currentTimeMillis() - startMs,
                usedCommand = session.label
            )
        } catch (e: Exception) {
            val stderr = session.drainStderr()
            session.close()
            ShellResult(
                exitCode = -1,
                stdout = "",
                stderr = stderr.ifBlank { e.cause?.message ?: e.message ?: "Root shell failed." },
                durationMs = System.currentTimeMillis() - startMs,
                usedCommand = session.label
            )
        }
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

            val outFuture = ioExecutor.submit { runCatching { readBounded(process.inputStream, stdoutBuf) } }
            val errFuture = ioExecutor.submit { runCatching { readBounded(process.errorStream, stderrBuf) } }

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
            runCatching { outFuture.get(1500, TimeUnit.MILLISECONDS) }
            runCatching { errFuture.get(1500, TimeUnit.MILLISECONDS) }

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

    /**
     * Executes a command inside the persistent root shell session (reusing a single authenticated
     * `su` process to eliminate repeated fork/IPC lag). Falls back cleanly if the session dies.
     */
    fun run(command: String, timeoutSeconds: Long = 20): ShellResult {
        synchronized(sessionLock) {
            val existing = activeSession
            if (existing != null && existing.isAlive()) {
                val res = runInSession(existing, command, timeoutSeconds)
                if (existing.isAlive()) return res
                activeSession = null
                // If timed out explicitly, don't immediately re-run the same hanging command.
                if (res.stderr.startsWith("Timed out")) return res
            } else if (existing != null) {
                existing.close()
                activeSession = null
            }

            val targetArgs = cachedCommand ?: run {
                val probed = probeWorkingSu(timeoutSeconds = minOf(timeoutSeconds, 10L))
                if (!probed.isSuccess) return probed
                cachedCommand ?: return probed
            }

            // Re-open persistent session for fast subsequent commands.
            val fresh = runCatching { openPersistentSession(targetArgs) }.getOrNull()
            if (fresh != null) {
                val check = runInSession(fresh, command, timeoutSeconds)
                if (fresh.isAlive()) {
                    activeSession = fresh
                    return check
                }
                fresh.close()
                if (check.stderr.startsWith("Timed out")) return check
            }

            // Safe one-shot fallback if the ROM's su wrapper refuses interactive stdin reuse.
            return executeOnce(targetArgs, command, timeoutSeconds)
        }
    }

    /** Runs a non-root shell command safely (useful for read-only fallbacks). */
    fun runUnprivileged(command: String, timeoutSeconds: Long = 10): ShellResult {
        return executeOnce(listOf("sh", "-c", command), "", timeoutSeconds)
    }

    /** Probes candidate su paths & flags until one actually yields uid=0, keeping it open. */
    private fun probeWorkingSu(timeoutSeconds: Long = 8): ShellResult {
        activeSession?.close()
        activeSession = null
        cachedCommand = null
        cachedSuPath = ""
        cachedMountMaster = false

        var lastResult = ShellResult(-1, "", "No working su binary found on this device.")
        for ((suPath, args) in buildCandidateCommands()) {
            // Try opening as a persistent session directly to avoid paying su startup cost twice!
            val session = runCatching { openPersistentSession(args) }.getOrNull()
            if (session != null) {
                val res = runInSession(session, "id -u", timeoutSeconds)
                val firstLine = res.stdout.lineSequence().firstOrNull()?.trim()
                if (res.isSuccess && firstLine == "0" && session.isAlive()) {
                    cachedCommand = args
                    cachedSuPath = suPath
                    cachedMountMaster = args.contains("-mm") || args.contains("-M")
                    activeSession = session
                    return res
                }
                session.close()
                if (res.isSuccess && firstLine == "0") {
                    cachedCommand = args
                    cachedSuPath = suPath
                    cachedMountMaster = args.contains("-mm") || args.contains("-M")
                    return res
                }
                val isMissing = res.stderr.contains("No such file", ignoreCase = true) ||
                    res.stderr.contains("error=2", ignoreCase = true) ||
                    res.stderr.contains("not found", ignoreCase = true)
                if (!isMissing || lastResult.stderr.contains("No working su")) {
                    lastResult = res
                }
                continue
            }

            val res = executeOnce(args, "id -u", timeoutSeconds)
            val firstLine = res.stdout.lineSequence().firstOrNull()?.trim()
            if (res.isSuccess && firstLine == "0") {
                cachedCommand = args
                cachedSuPath = suPath
                cachedMountMaster = args.contains("-mm") || args.contains("-M")
                return res
            }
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

        val probeId = synchronized(sessionLock) { probeWorkingSu(timeoutSeconds = 10) }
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
            uname -r 2>/dev/null || head -n 1 /proc/version 2>/dev/null
            echo "<<<UPTIME>>>"
            read -r _up _rest < /proc/uptime 2>/dev/null && echo "${'$'}{_up%%.*}"
            echo "<<<ROM_PROPS>>>"
            for k in \
              ro.build.display.id ro.build.version.incremental ro.build.flavor ro.build.description \
              ro.build.user ro.build.host ro.build.tags ro.modversion \
              ro.grapheneos.version ro.grapheneos.build_number \
              ro.calyxos.version ro.divestos.version \
              ro.lineage.version ro.lineage.display.version ro.cm.version ro.cm.display.version \
              ro.rr.version ro.resurrection.version \
              ro.crdroid.version ro.crdroid.display.version \
              ro.evolution.version ro.evolution.build.version \
              ro.derpfest.version ro.rising.version ro.matrixx.version \
              ro.pa.version ro.aospa.version ro.pixelos.version \
              ro.pixelexperience.version org.pixelexperience.version ro.arrow.version \
              ro.build.version.oneui ro.mi.os.version.name ro.miui.ui.version.name \
              ro.build.version.oplusrom ro.oxygen.version \
              ro.build.version.emui ro.build.version.harmonyos hw_sc.build.platform.version \
              ro.vros.version ro.build.branch; do
              _v=$(getprop "${'$'}k" 2>/dev/null)
              [ -n "${'$'}_v" ] && echo "${'$'}k=${'$'}_v"
            done
            echo "<<<ROM_MARKERS>>>"
            if [ -e /system/lib64/libhardened_malloc.so ] || [ -e /system/lib/libhardened_malloc.so ]; then echo "HMALLOC=1"; else echo "HMALLOC=0"; fi
            if [ -d /system_ext/priv-app/AppStore ] || [ -e /system/etc/permissions/privapp-permissions-app.grapheneos.apps.xml ] || [ -d /product/priv-app/AppStore ] || [ -d /system/priv-app/AppStore ] || [ -e /system_ext/etc/permissions/privapp-permissions-grapheneos.xml ] || pm path app.grapheneos.apps >/dev/null 2>&1 || pm path app.grapheneos.info >/dev/null 2>&1 || pm path app.grapheneos.setupwizard >/dev/null 2>&1; then echo "GRAPHENE=1"; else echo "GRAPHENE=0"; fi
            if pm path org.calyxos.bellis >/dev/null 2>&1 || pm path org.calyxos.setupwizard >/dev/null 2>&1; then echo "CALYX=1"; else echo "CALYX=0"; fi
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

        val romProps = RootDetector.parseRomProps(sections["ROM_PROPS"].orEmpty())
        val markerProps = RootDetector.parseRomProps(sections["ROM_MARKERS"].orEmpty())
        val romInfo = RootDetector.classifyRom(
            RootDetector.RomProbeInput(
                manufacturer = Build.MANUFACTURER.orEmpty(),
                model = Build.MODEL.orEmpty(),
                displayId = romProps["ro.build.display.id"].orEmpty().ifBlank { Build.DISPLAY.orEmpty() },
                incremental = romProps["ro.build.version.incremental"].orEmpty().ifBlank { Build.VERSION.INCREMENTAL.orEmpty() },
                flavor = romProps["ro.build.flavor"].orEmpty(),
                description = romProps["ro.build.description"].orEmpty(),
                fingerprint = fingerprint,
                buildUser = romProps["ro.build.user"].orEmpty().ifBlank { Build.USER.orEmpty() },
                buildHost = romProps["ro.build.host"].orEmpty().ifBlank { Build.HOST.orEmpty() },
                buildTags = romProps["ro.build.tags"].orEmpty().ifBlank { Build.TAGS.orEmpty() },
                modVersion = romProps["ro.modversion"].orEmpty(),
                props = romProps,
                hasGrapheneosMarker = markerProps["GRAPHENE"] == "1",
                hasCalyxosMarker = markerProps["CALYX"] == "1",
                hasHardenedMalloc = markerProps["HMALLOC"] == "1"
            )
        )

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
            ),
            rom = romInfo
        )
    }

    suspend fun runAsync(command: String, timeoutSeconds: Long = 20): ShellResult =
        withContext(Dispatchers.IO) { run(command, timeoutSeconds) }
}

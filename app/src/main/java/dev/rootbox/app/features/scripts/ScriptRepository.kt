package dev.rootbox.app.features.scripts

import dev.rootbox.app.core.BackupStore
import dev.rootbox.app.core.RootDetector
import dev.rootbox.app.core.RootShell
import dev.rootbox.app.core.ShellEscape
import dev.rootbox.app.core.ShellResult
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

class ScriptRepository(private val store: BackupStore) {

    fun loadScripts(): List<SavedScript> {
        val arr = store.loadJsonArray(BackupStore.KEY_SAVED_SCRIPTS)
        if (arr.length() == 0) {
            val defaults = defaultStarterScripts()
            saveScripts(defaults)
            return defaults
        }
        val list = mutableListOf<SavedScript>()
        for (i in 0 until arr.length()) {
            val obj = arr.optJSONObject(i) ?: continue
            list.add(
                SavedScript(
                    id = obj.optString("id", UUID.randomUUID().toString()),
                    name = obj.optString("name", "Untitled Script"),
                    description = obj.optString("description", ""),
                    content = obj.optString("content", ""),
                    tag = obj.optString("tag", "Utility"),
                    requireConfirm = obj.optBoolean("requireConfirm", false),
                    isBuiltIn = obj.optBoolean("isBuiltIn", false)
                )
            )
        }
        return list
    }

    fun saveScripts(scripts: List<SavedScript>) {
        val arr = JSONArray()
        scripts.forEach { s ->
            arr.put(
                JSONObject().apply {
                    put("id", s.id)
                    put("name", s.name)
                    put("description", s.description)
                    put("content", s.content)
                    put("tag", s.tag)
                    put("requireConfirm", s.requireConfirm)
                    put("isBuiltIn", s.isBuiltIn)
                }
            )
        }
        store.saveJsonArray(BackupStore.KEY_SAVED_SCRIPTS, arr)
    }

    fun loadHistory(): List<ScriptRunRecord> {
        val arr = store.loadJsonArray(BackupStore.KEY_SCRIPT_HISTORY)
        val list = mutableListOf<ScriptRunRecord>()
        for (i in 0 until arr.length()) {
            val obj = arr.optJSONObject(i) ?: continue
            list.add(
                ScriptRunRecord(
                    scriptName = obj.optString("scriptName", "Command"),
                    commandPreview = obj.optString("commandPreview", ""),
                    exitCode = obj.optInt("exitCode", -1),
                    durationMs = obj.optLong("durationMs", 0L),
                    outputSnippet = obj.optString("outputSnippet", ""),
                    fullOutput = obj.optString("fullOutput", ""),
                    usedSu = obj.optString("usedSu", "su"),
                    timestampMs = obj.optLong("timestampMs", 0L)
                )
            )
        }
        return list
    }

    fun appendHistory(record: ScriptRunRecord, maxItems: Int = 25): List<ScriptRunRecord> {
        val updated = (listOf(record) + loadHistory()).take(maxItems)
        val arr = JSONArray()
        updated.forEach { r ->
            arr.put(
                JSONObject().apply {
                    put("scriptName", r.scriptName)
                    put("commandPreview", r.commandPreview.take(160))
                    put("exitCode", r.exitCode)
                    put("durationMs", r.durationMs)
                    put("outputSnippet", r.outputSnippet.take(240))
                    put("fullOutput", r.fullOutput.take(8000))
                    put("usedSu", r.usedSu)
                    put("timestampMs", r.timestampMs)
                }
            )
        }
        store.saveJsonArray(BackupStore.KEY_SCRIPT_HISTORY, arr)
        return updated
    }

    fun clearHistory() {
        store.saveJsonArray(BackupStore.KEY_SCRIPT_HISTORY, JSONArray())
    }

    suspend fun runScript(name: String, content: String, timeoutSeconds: Long = 30): ScriptRunRecord =
        withContext(Dispatchers.IO) {
            val normalized = content.replace("\r\n", "\n")
            val result = RootShell.run(normalized, timeoutSeconds = timeoutSeconds)
            val combined = result.combinedOutput().ifBlank { "(no output)" }
            val record = ScriptRunRecord(
                scriptName = name,
                commandPreview = normalized.lineSequence().firstOrNull { it.isNotBlank() }.orEmpty(),
                exitCode = result.exitCode,
                durationMs = result.durationMs,
                outputSnippet = combined.lineSequence().take(2).joinToString(" | "),
                fullOutput = combined,
                usedSu = result.usedCommand.ifBlank { "su" },
                timestampMs = System.currentTimeMillis()
            )
            appendHistory(record)
            record
        }

    suspend fun loadTweakState(): SystemTweakState = withContext(Dispatchers.IO) {
        val cmd = """
            echo "<<<WIN_ANIM>>>"
            settings get global window_animation_scale 2>/dev/null
            echo "<<<TRANS_ANIM>>>"
            settings get global transition_animation_scale 2>/dev/null
            echo "<<<ANIM_DUR>>>"
            settings get global animator_duration_scale 2>/dev/null
            echo "<<<DENSITY>>>"
            wm density 2>/dev/null
            echo "<<<SIZE>>>"
            wm size 2>/dev/null
            echo "<<<ADB_PORT>>>"
            getprop service.adb.tcp.port 2>/dev/null
            echo "<<<WIFI_IP>>>"
            ip -4 addr show wlan0 2>/dev/null | grep -oE 'inet [0-9.]+' | head -n 1 | cut -d' ' -f2
            echo "<<<TOUCHES>>>"
            settings get system show_touches 2>/dev/null
            echo "<<<STAY_ON>>>"
            settings get global stay_on_while_plugged_in 2>/dev/null
            echo "<<<SELINUX>>>"
            getenforce 2>/dev/null
        """.trimIndent()
        val s = RootDetector.parseKeyValueSections(RootShell.run(cmd, 10).stdout)

        fun cleanScale(raw: String?): String {
            val v = raw?.trim()
            return if (v.isNullOrBlank() || v == "null") "1.0" else v
        }

        val densityLines = s["DENSITY"].orEmpty()
        val physicalDensity = Regex("Physical density:\\s*(\\d+)").find(densityLines)?.groupValues?.get(1).orEmpty()
        val overrideDensity = Regex("Override density:\\s*(\\d+)").find(densityLines)?.groupValues?.get(1).orEmpty()

        val sizeLines = s["SIZE"].orEmpty()
        val physicalSize = Regex("Physical size:\\s*([0-9x]+)").find(sizeLines)?.groupValues?.get(1).orEmpty()
        val overrideSize = Regex("Override size:\\s*([0-9x]+)").find(sizeLines)?.groupValues?.get(1).orEmpty()

        SystemTweakState(
            windowAnimScale = cleanScale(s["WIN_ANIM"]),
            transitionAnimScale = cleanScale(s["TRANS_ANIM"]),
            animatorDurationScale = cleanScale(s["ANIM_DUR"]),
            displayDensity = physicalDensity,
            overrideDensity = overrideDensity,
            displaySize = physicalSize,
            overrideSize = overrideSize,
            adbTcpPort = s["ADB_PORT"].orEmpty().ifBlank { "-1" },
            wifiIp = s["WIFI_IP"].orEmpty(),
            showTouches = s["TOUCHES"]?.trim() == "1",
            stayOnCharging = (s["STAY_ON"]?.trim()?.toIntOrNull() ?: 0) > 0,
            selinuxMode = s["SELINUX"].orEmpty().ifBlank { "Unknown" }
        )
    }

    suspend fun setAnimationScales(scale: String): ShellResult = withContext(Dispatchers.IO) {
        val q = ShellEscape.quote(scale)
        RootShell.run(
            "settings put global window_animation_scale $q && " +
                "settings put global transition_animation_scale $q && " +
                "settings put global animator_duration_scale $q && echo 'Animation scales set to $scale'"
        )
    }

    suspend fun setDisplayDensity(dpi: Int?): ShellResult = withContext(Dispatchers.IO) {
        if (dpi == null) {
            RootShell.run("wm density reset && echo 'Display density reset to physical default'")
        } else {
            val safe = dpi.coerceIn(160, 720)
            RootShell.run("wm density $safe && echo 'Display density set to $safe'")
        }
    }

    suspend fun setDisplaySize(size: String?): ShellResult = withContext(Dispatchers.IO) {
        if (size.isNullOrBlank()) {
            RootShell.run("wm size reset && echo 'Display size reset to physical default'")
        } else {
            val trimmed = size.trim()
            if (!Regex("^\\d{3,4}x\\d{3,4}$").matches(trimmed)) {
                return@withContext ShellResult(1, "", "Use format WIDTHxHEIGHT (e.g. 1080x2400).")
            }
            RootShell.run("wm size $trimmed && echo 'Display size set to $trimmed'")
        }
    }

    suspend fun setAdbOverTcp(enabled: Boolean, port: Int = 5555): ShellResult = withContext(Dispatchers.IO) {
        val p = if (enabled) port.coerceIn(1024, 65535) else -1
        RootShell.run(
            "setprop service.adb.tcp.port $p && stop adbd && start adbd && " +
                if (enabled) "echo 'ADB TCP enabled on port $p'" else "echo 'ADB TCP disabled'"
        )
    }

    suspend fun setSelinuxPermissive(permissive: Boolean): ShellResult = withContext(Dispatchers.IO) {
        val flag = if (permissive) "0" else "1"
        RootShell.run("setenforce $flag && getenforce")
    }

    suspend fun setShowTouches(enabled: Boolean): ShellResult = withContext(Dispatchers.IO) {
        RootShell.run("settings put system show_touches ${if (enabled) 1 else 0}")
    }

    suspend fun setStayOnCharging(enabled: Boolean): ShellResult = withContext(Dispatchers.IO) {
        RootShell.run("settings put global stay_on_while_plugged_in ${if (enabled) 7 else 0}")
    }

    suspend fun trimSystemCaches(): ShellResult = withContext(Dispatchers.IO) {
        RootShell.run("pm trim-caches 999G 2>/dev/null || true; sm fstrim 2>/dev/null || true; echo 'Cache trim & fstrim requested.'", 45)
    }

    suspend fun fetchSystemProperties(): List<SystemProperty> = withContext(Dispatchers.IO) {
        val res = RootShell.run("getprop", timeoutSeconds = 10)
        val propRegex = Regex("^\\[([^\\]]+)]:\\s*\\[(.*)]$")
        res.stdout.lineSequence()
            .mapNotNull { line ->
                val m = propRegex.matchEntire(line.trim()) ?: return@mapNotNull null
                SystemProperty(m.groupValues[1], m.groupValues[2])
            }
            .sortedBy { it.key }
            .toList()
    }

    suspend fun setResetprop(resetpropPath: String, key: String, value: String): ShellResult = withContext(Dispatchers.IO) {
        val bin = resetpropPath.ifBlank { "resetprop" }
        val cmd = "${ShellEscape.quote(bin)} ${ShellEscape.quote(key.trim())} ${ShellEscape.quote(value)}"
        RootShell.run(cmd, timeoutSeconds = 10)
    }

    companion object {
        fun defaultStarterScripts(): List<SavedScript> = listOf(
            SavedScript(
                id = "builtin_sysinfo",
                name = "System Info Report",
                description = "Model, Android version, kernel, root ID, SELinux, and ABI.",
                tag = "Diagnostics",
                isBuiltIn = true,
                content = """
                    echo "ID: $(id)"
                    echo "Model: $(getprop ro.product.manufacturer) $(getprop ro.product.model)"
                    echo "Android: $(getprop ro.build.version.release) (SDK $(getprop ro.build.version.sdk))"
                    echo "Patch: $(getprop ro.build.version.security_patch)"
                    echo "Kernel: $(uname -a)"
                    echo "ABI: $(getprop ro.product.cpu.abi)"
                    echo "SELinux: $(getenforce)"
                    echo "Bootloader: $(getprop ro.boot.verifiedbootstate)"
                """.trimIndent()
            ),
            SavedScript(
                id = "builtin_top_cpu",
                name = "Top CPU Processes",
                description = "Shows the 15 busiest processes right now.",
                tag = "Performance",
                isBuiltIn = true,
                content = "ps -A -o PID,USER,%CPU,%MEM,NAME 2>/dev/null | head -n 16 || top -n 1 -b | head -n 20"
            ),
            SavedScript(
                id = "builtin_mounts",
                name = "Active Mounts & Overlays",
                description = "Inspects /data, /system, and overlay/module mounts.",
                tag = "Diagnostics",
                isBuiltIn = true,
                content = "mount | grep -E ' (/|/system|/product|/vendor|/data|overlay|magisk|ksu|apatch) ' | head -n 40"
            ),
            SavedScript(
                id = "builtin_drop_caches",
                name = "Drop Linux Page Caches",
                description = "Syncs storage buffers and releases clean kernel page caches.",
                tag = "Memory",
                requireConfirm = true,
                isBuiltIn = true,
                content = """
                    echo "Before:"
                    grep -E 'MemAvailable|Cached' /proc/meminfo
                    sync
                    echo 3 > /proc/sys/vm/drop_caches
                    echo "After:"
                    grep -E 'MemAvailable|Cached' /proc/meminfo
                """.trimIndent()
            ),
            SavedScript(
                id = "builtin_battery",
                name = "Battery Health Dump",
                description = "Displays full dumpsys battery diagnostics and charge counters.",
                tag = "Battery",
                isBuiltIn = true,
                content = "dumpsys battery"
            ),
            SavedScript(
                id = "builtin_network",
                name = "Network & DNS Check",
                description = "Lists IP addresses, active routes, and DNS properties.",
                tag = "Network",
                isBuiltIn = true,
                content = """
                    echo "=== Interfaces ==="
                    ip -4 addr show | grep -E '^[0-9]+:|inet '
                    echo "=== DNS Props ==="
                    getprop | grep -i dns | head -n 20
                """.trimIndent()
            ),
            SavedScript(
                id = "builtin_avc",
                name = "Recent SELinux Denials",
                description = "Checks dmesg for recent AVC denied audit events.",
                tag = "Security",
                isBuiltIn = true,
                content = "echo \"Mode: $(getenforce)\"; dmesg 2>/dev/null | grep -i 'avc:  denied' | tail -n 25 || echo 'No recent AVC denials found.'"
            )
        )
    }
}

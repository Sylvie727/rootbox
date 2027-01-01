package dev.rootbox.app.features.apps

import android.content.Context
import android.content.pm.PackageManager
import dev.rootbox.app.core.BackupStore
import dev.rootbox.app.core.RootDetector
import dev.rootbox.app.core.RootShell
import dev.rootbox.app.core.ShellEscape
import dev.rootbox.app.core.ShellResult
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject

class AppManagerRepository(
    private val context: Context,
    private val store: BackupStore
) {
    suspend fun loadApps(): Result<List<ManagedApp>> = withContext(Dispatchers.IO) {
        val cmd = """
            echo "<<<CURRENT>>>"
            pm list packages -f 2>/dev/null || true
            echo "<<<ALL_USER>>>"
            pm list packages -f -u 2>/dev/null || true
            echo "<<<DISABLED>>>"
            pm list packages -d 2>/dev/null || true
            echo "<<<SYSTEM>>>"
            pm list packages -s 2>/dev/null || true
        """.trimIndent()
        val res = RootShell.run(cmd, timeoutSeconds = 20)
        if (!res.isSuccess && res.stdout.isBlank()) {
            return@withContext Result.failure(
                IllegalStateException(res.stderr.ifBlank { "Could not query installed packages." })
            )
        }

        val sections = RootDetector.parseKeyValueSections(res.stdout)
        val currentMap = AppParsers.parsePmListWithPaths(sections["CURRENT"].orEmpty())
        val allMap = AppParsers.parsePmListWithPaths(sections["ALL_USER"].orEmpty())
        val disabledSet = AppParsers.parsePmListSimple(sections["DISABLED"].orEmpty())
        val systemSet = AppParsers.parsePmListSimple(sections["SYSTEM"].orEmpty())

        val combined = LinkedHashMap<String, String>()
        combined.putAll(allMap)
        combined.putAll(currentMap)

        val pm = context.packageManager
        val labelCache = HashMap<String, String>(512)
        runCatching {
            @Suppress("DEPRECATION")
            val installed = pm.getInstalledApplications(
                PackageManager.MATCH_UNINSTALLED_PACKAGES or PackageManager.MATCH_DISABLED_COMPONENTS
            )
            installed.forEach { info ->
                val pkg = info.packageName
                val label = runCatching { pm.getApplicationLabel(info).toString() }.getOrNull()
                if (!label.isNullOrBlank()) labelCache[pkg] = label
            }
        }

        val apps = combined.entries.map { (pkg, path) ->
            val isSystem = (pkg in systemSet) || AppParsers.isSystemApkPath(path)
            val isUninstalled = pkg !in currentMap
            val isDisabled = pkg in disabledSet
            val label = labelCache[pkg] ?: AppParsers.fallbackLabel(pkg)
            val (risk, reason) = AppParsers.classifyRisk(pkg, isSystem)
            ManagedApp(
                packageName = pkg,
                label = label,
                apkPath = path,
                isSystem = isSystem,
                isDisabled = isDisabled,
                isUninstalledForUser0 = isUninstalled,
                riskLevel = risk,
                riskReason = reason
            )
        }.sortedWith(compareBy({ it.isUninstalledForUser0 }, { it.labelLower }, { it.packageName }))

        Result.success(apps)
    }

    suspend fun setAppDisabled(pkg: String, disabled: Boolean): ShellResult = withContext(Dispatchers.IO) {
        if (!ShellEscape.isValidPackageName(pkg)) return@withContext ShellResult(1, "", "Invalid package name.")
        val q = ShellEscape.quote(pkg)
        val cmd = if (disabled) {
            "pm disable-user --user 0 $q"
        } else {
            "pm enable --user 0 $q || pm enable $q"
        }
        RootShell.run(cmd, timeoutSeconds = 12)
    }

    suspend fun forceStop(pkg: String): ShellResult = withContext(Dispatchers.IO) {
        if (!ShellEscape.isValidPackageName(pkg)) return@withContext ShellResult(1, "", "Invalid package name.")
        RootShell.run("am force-stop ${ShellEscape.quote(pkg)} && echo 'Force stopped $pkg'", timeoutSeconds = 10)
    }

    suspend fun clearCache(pkg: String): ShellResult = withContext(Dispatchers.IO) {
        if (!ShellEscape.isValidPackageName(pkg)) return@withContext ShellResult(1, "", "Invalid package name.")
        val q = ShellEscape.quote(pkg)
        val cmd = """
            if pm clear --cache-only --user 0 $q 2>/dev/null; then
              exit 0
            fi
            rm -rf /data/user/0/$q/cache/* /data/data/$q/cache/* /data/user/0/$q/code_cache/* 2>/dev/null || true
            echo "Cleared cache directories for $pkg"
        """.trimIndent()
        RootShell.run(cmd, timeoutSeconds = 12)
    }

    suspend fun uninstallForUser0(pkg: String): ShellResult = withContext(Dispatchers.IO) {
        if (!ShellEscape.isValidPackageName(pkg)) return@withContext ShellResult(1, "", "Invalid package name.")
        RootShell.run("pm uninstall -k --user 0 ${ShellEscape.quote(pkg)}", timeoutSeconds = 15)
    }

    suspend fun restoreForUser0(pkg: String): ShellResult = withContext(Dispatchers.IO) {
        if (!ShellEscape.isValidPackageName(pkg)) return@withContext ShellResult(1, "", "Invalid package name.")
        RootShell.run("cmd package install-existing --user 0 ${ShellEscape.quote(pkg)} || pm install-existing ${ShellEscape.quote(pkg)}", timeoutSeconds = 15)
    }

    fun loadActionLog(): List<AppActionLog> {
        val arr = store.loadJsonArray(BackupStore.KEY_DEBLOAT_LOG)
        val result = mutableListOf<AppActionLog>()
        for (i in 0 until arr.length()) {
            val obj = arr.optJSONObject(i) ?: continue
            result.add(
                AppActionLog(
                    packageName = obj.optString("pkg"),
                    appLabel = obj.optString("label"),
                    actionType = obj.optString("action"),
                    timestampMs = obj.optLong("ts")
                )
            )
        }
        return result
    }

    fun appendActionLog(entry: AppActionLog): List<AppActionLog> {
        val updated = (listOf(entry) + loadActionLog()).take(50)
        val arr = JSONArray()
        updated.forEach { e ->
            arr.put(
                JSONObject().apply {
                    put("pkg", e.packageName)
                    put("label", e.appLabel)
                    put("action", e.actionType)
                    put("ts", e.timestampMs)
                }
            )
        }
        store.saveJsonArray(BackupStore.KEY_DEBLOAT_LOG, arr)
        return updated
    }

    fun exportFrozenSnapshotJson(apps: List<ManagedApp>): String {
        val disabled = apps.filter { it.isDisabled }.map { it.packageName }.sorted()
        val uninstalled = apps.filter { it.isUninstalledForUser0 }.map { it.packageName }.sorted()
        return JSONObject().apply {
            put("app", "RootBox")
            put("formatVersion", 1)
            put("exportedAtMs", System.currentTimeMillis())
            put("disabled", JSONArray(disabled))
            put("uninstalledUser0", JSONArray(uninstalled))
        }.toString(2)
    }

    fun parseFrozenSnapshotJson(raw: String): Result<Pair<List<String>, List<String>>> = runCatching {
        val obj = JSONObject(raw)
        val disabledArr = obj.optJSONArray("disabled") ?: JSONArray()
        val uninstalledArr = obj.optJSONArray("uninstalledUser0") ?: JSONArray()
        val disabled = (0 until disabledArr.length()).mapNotNull { disabledArr.optString(it).takeIf(ShellEscape::isValidPackageName) }
        val uninstalled = (0 until uninstalledArr.length()).mapNotNull { uninstalledArr.optString(it).takeIf(ShellEscape::isValidPackageName) }
        disabled to uninstalled
    }
}

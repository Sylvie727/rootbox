package dev.rootbox.app.features.customization.fonts

import android.content.Context
import dev.rootbox.app.core.RootEnvironment
import dev.rootbox.app.core.RootShell
import dev.rootbox.app.core.ShellEscape
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.OutputStream
import java.util.zip.Deflater
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

sealed class CustomApplyResult {
    data class Success(val itemCount: Int, val message: String) : CustomApplyResult()
    data class Failure(val reason: String) : CustomApplyResult()
}

object FontModuleManager {
    // Keep TypeRoot module ID for seamless compatibility with existing TypeRoot installs.
    const val MODULE_ID = "typeroot_font"
    const val MODULE_DIR = "/data/adb/modules/$MODULE_ID"
    const val MODULE_TMP_DIR = "/data/adb/modules/.${MODULE_ID}_tmp"
    const val BACKUP_DIR = "/data/adb/typeroot_backup"
    const val BACKUP_FONTS_XML_PATH = "$BACKUP_DIR/fonts.xml.orig"
    const val BACKUP_MANIFEST_PATH = "$BACKUP_DIR/backup_manifest.json"
    const val ACTIVE_STATE_PATH = "$BACKUP_DIR/active_state.json"

    private const val MODULE_VERSION = "2.0.0"
    private const val MODULE_VERSION_CODE = "2"

    suspend fun probeState(): FontEnvironmentState = withContext(Dispatchers.IO) {
        val script = """
            echo "<<<SYS_FONTS>>>"
            ls -1 /system/fonts 2>/dev/null || true
            echo "<<<PROD_FONTS>>>"
            ls -1 /product/fonts 2>/dev/null || true
            echo "<<<MOD_EXISTS>>>"
            [ -d ${ShellEscape.quote(MODULE_DIR)} ] && echo "1" || echo "0"
            echo "<<<MOD_DISABLE>>>"
            [ -f ${ShellEscape.quote("$MODULE_DIR/disable")} ] && echo "1" || echo "0"
            echo "<<<MOD_REMOVE>>>"
            [ -f ${ShellEscape.quote("$MODULE_DIR/remove")} ] && echo "1" || echo "0"
            echo "<<<MOD_PENDING>>>"
            [ -f ${ShellEscape.quote("$MODULE_DIR/.pending_reboot")} ] && echo "1" || echo "0"
            echo "<<<BACKUP_OK>>>"
            [ -f ${ShellEscape.quote(BACKUP_FONTS_XML_PATH)} ] && echo "1" || echo "0"
            echo "<<<ACTIVE_JSON>>>"
            cat ${ShellEscape.quote(ACTIVE_STATE_PATH)} 2>/dev/null || true
        """.trimIndent()

        val res = RootShell.run(script, timeoutSeconds = 12)
        val out = res.stdout
        fun section(start: String, end: String?): String {
            val after = out.substringAfter(start, "")
            return if (end == null) after.trim() else after.substringBefore(end).trim()
        }

        val sysFiles = section("<<<SYS_FONTS>>>", "<<<PROD_FONTS>>>").lineSequence().filter { it.isNotBlank() }.toList()
        val prodFiles = section("<<<PROD_FONTS>>>", "<<<MOD_EXISTS>>>").lineSequence().filter { it.isNotBlank() }.toList()
        val targets = FontTargetPlanner.classifyDiscoveredFiles(sysFiles, prodFiles)
            .ifEmpty { FontTargetPlanner.fallbackTargets() }

        val exists = section("<<<MOD_EXISTS>>>", "<<<MOD_DISABLE>>>") == "1"
        val disabled = section("<<<MOD_DISABLE>>>", "<<<MOD_REMOVE>>>") == "1"
        val remove = section("<<<MOD_REMOVE>>>", "<<<MOD_PENDING>>>") == "1"
        val pending = section("<<<MOD_PENDING>>>", "<<<BACKUP_OK>>>") == "1"
        val backupOk = section("<<<BACKUP_OK>>>", "<<<ACTIVE_JSON>>>") == "1"
        val activeRaw = section("<<<ACTIVE_JSON>>>", null)

        val status = when {
            !exists -> FontModuleStatus.NOT_INSTALLED
            remove -> FontModuleStatus.PENDING_REMOVAL
            disabled -> FontModuleStatus.DISABLED
            pending -> FontModuleStatus.PENDING_REBOOT
            else -> FontModuleStatus.ACTIVE
        }

        val activeInfo = if (exists && activeRaw.isNotBlank()) {
            runCatching {
                val obj = JSONObject(activeRaw)
                ActiveFontModuleInfo(
                    fontName = obj.optString("fontName", "Custom Font"),
                    appliedAtMs = obj.optLong("appliedAtMs", 0L),
                    fileCount = obj.optInt("fileCount", 0),
                    modeLabel = obj.optString("modeLabel", "Quick"),
                    status = status
                )
            }.getOrNull()
        } else null

        FontEnvironmentState(
            status = status,
            activeModule = activeInfo,
            hasStockBackup = backupOk,
            detectedTargets = targets,
            oemFontFamily = FontTargetPlanner.detectOemLabel(targets),
            isProbed = true
        )
    }

    fun buildModuleProp(fontName: String, fileCount: Int): String = buildString {
        appendLine("id=$MODULE_ID")
        appendLine("name=RootBox Font ($fontName)")
        appendLine("version=v$MODULE_VERSION")
        appendLine("versionCode=$MODULE_VERSION_CODE")
        appendLine("author=RootBox (TypeRoot)")
        appendLine("description=Systemless custom font ($fontName) replacing $fileCount target(s). Disable or remove in RootBox or your root manager to restore stock fonts.")
    }

    fun buildCustomizeSh(): String = """
        #!/system/bin/sh
        ui_print "Installing RootBox (TypeRoot) custom font module..."
        set_perm_recursive "${'$'}MODPATH/system" 0 0 0755 0644
        chcon -R u:object_r:system_file:s0 "${'$'}MODPATH/system" 2>/dev/null || true
        ui_print "Done! Reboot your device to apply the new font."
    """.trimIndent() + "\n"

    fun buildServiceSh(): String = """
        #!/system/bin/sh
        MODDIR=${'$'}{0%/*}
        rm -f "${'$'}MODDIR/.pending_reboot"
    """.trimIndent() + "\n"

    fun buildUninstallSh(): String = """
        #!/system/bin/sh
        rm -f $ACTIVE_STATE_PATH
    """.trimIndent() + "\n"

    fun buildUpdateBinary(): String = """
        #!/sbin/sh
        OUTFD=${'$'}2
        ZIPFILE=${'$'}3
        ui_print() { echo "ui_print ${'$'}1" > /proc/self/fd/${'$'}OUTFD; echo "ui_print" > /proc/self/fd/${'$'}OUTFD; }
        require_new_magisk() {
          ui_print "Please install this ZIP from Magisk, KernelSU, or APatch Manager."
          exit 1
        }
        [ -f /data/adb/magisk/util_functions.sh ] || require_new_magisk
        . /data/adb/magisk/util_functions.sh
        install_module
        exit 0
    """.trimIndent() + "\n"

    fun writeModuleZip(
        outputStream: OutputStream,
        fontName: String,
        replacements: List<PlannedFontReplacement>
    ) {
        ZipOutputStream(outputStream.buffered()).use { zip ->
            zip.setLevel(Deflater.DEFAULT_COMPRESSION)
            fun addText(path: String, text: String) {
                zip.putNextEntry(ZipEntry(path))
                zip.write(text.toByteArray(Charsets.UTF_8))
                zip.closeEntry()
            }
            addText("META-INF/com/google/android/update-binary", buildUpdateBinary())
            addText("META-INF/com/google/android/updater-script", "#MAGISK\n")
            addText("module.prop", buildModuleProp(fontName, replacements.size))
            addText("customize.sh", buildCustomizeSh())
            addText("service.sh", buildServiceSh())
            addText("uninstall.sh", buildUninstallSh())

            val seen = HashSet<String>()
            for (item in replacements) {
                val entryPath = item.target.moduleRelativePath
                if (!seen.add(entryPath)) continue
                val src = File(item.sourceFilePath)
                if (!src.exists()) continue
                zip.putNextEntry(ZipEntry(entryPath))
                src.inputStream().use { it.copyTo(zip) }
                zip.closeEntry()
            }
        }
    }

    suspend fun installSystemlessly(
        context: Context,
        environment: RootEnvironment,
        fontName: String,
        modeLabel: String,
        replacements: List<PlannedFontReplacement>
    ): CustomApplyResult = withContext(Dispatchers.IO) {
        if (!environment.hasRoot) return@withContext CustomApplyResult.Failure("Root access is required.")
        if (replacements.isEmpty()) return@withContext CustomApplyResult.Failure("No matching font targets selected.")

        val stageDir = File(context.cacheDir, "font_mod_stage").apply {
            deleteRecursively()
            mkdirs()
        }
        return@withContext try {
            val modulePropFile = File(stageDir, "module.prop").apply { writeText(buildModuleProp(fontName, replacements.size)) }
            val customizeFile = File(stageDir, "customize.sh").apply { writeText(buildCustomizeSh()) }
            val uninstallFile = File(stageDir, "uninstall.sh").apply { writeText(buildUninstallSh()) }
            val serviceFile = File(stageDir, "service.sh").apply { writeText(buildServiceSh()) }

            val now = System.currentTimeMillis()
            val backupManifestFile = File(stageDir, "backup_manifest.json").apply {
                writeText(JSONObject().apply {
                    put("createdAtMs", now)
                    put("androidVersion", environment.androidVersion)
                    put("deviceModel", environment.deviceModel)
                    put("fontsXmlBackedUp", true)
                    put("replacedTargets", JSONArray(replacements.map { it.target.absoluteSystemPath }))
                }.toString(2))
            }
            val activeStateFile = File(stageDir, "active_state.json").apply {
                writeText(JSONObject().apply {
                    put("fontName", fontName)
                    put("appliedAtMs", now)
                    put("fileCount", replacements.size)
                    put("modeLabel", modeLabel)
                }.toString(2))
            }

            val script = buildString {
                appendLine("mkdir -p ${ShellEscape.quote(BACKUP_DIR)}")
                appendLine("chmod 0755 ${ShellEscape.quote(BACKUP_DIR)}")
                appendLine(
                    "if [ ! -f ${ShellEscape.quote(BACKUP_FONTS_XML_PATH)} ] && [ -f /system/etc/fonts.xml ]; then " +
                        "cp -f /system/etc/fonts.xml ${ShellEscape.quote(BACKUP_FONTS_XML_PATH)} && chmod 0644 ${ShellEscape.quote(BACKUP_FONTS_XML_PATH)}; fi"
                )
                appendLine(
                    "if [ ! -f ${ShellEscape.quote(BACKUP_MANIFEST_PATH)} ]; then " +
                        "cp -f ${ShellEscape.quote(backupManifestFile.absolutePath)} ${ShellEscape.quote(BACKUP_MANIFEST_PATH)} && chmod 0644 ${ShellEscape.quote(BACKUP_MANIFEST_PATH)}; fi"
                )
                appendLine("mkdir -p /data/adb/modules")
                appendLine("rm -rf ${ShellEscape.quote(MODULE_TMP_DIR)}")
                appendLine("mkdir -p ${ShellEscape.quote(MODULE_TMP_DIR)}")
                appendLine("cp -f ${ShellEscape.quote(modulePropFile.absolutePath)} ${ShellEscape.quote("$MODULE_TMP_DIR/module.prop")}")
                appendLine("cp -f ${ShellEscape.quote(customizeFile.absolutePath)} ${ShellEscape.quote("$MODULE_TMP_DIR/customize.sh")}")
                appendLine("cp -f ${ShellEscape.quote(uninstallFile.absolutePath)} ${ShellEscape.quote("$MODULE_TMP_DIR/uninstall.sh")}")
                appendLine("cp -f ${ShellEscape.quote(serviceFile.absolutePath)} ${ShellEscape.quote("$MODULE_TMP_DIR/service.sh")}")
                appendLine("chmod 0644 ${ShellEscape.quote("$MODULE_TMP_DIR/module.prop")}")
                appendLine("chmod 0755 ${ShellEscape.quote("$MODULE_TMP_DIR/customize.sh")} ${ShellEscape.quote("$MODULE_TMP_DIR/service.sh")} ${ShellEscape.quote("$MODULE_TMP_DIR/uninstall.sh")}")

                val createdDirs = HashSet<String>()
                var copiedCount = 0
                for (item in replacements) {
                    val srcFile = File(item.sourceFilePath)
                    if (!srcFile.exists()) continue
                    val dstDir = "$MODULE_TMP_DIR/${item.target.partition.moduleSubDir}"
                    if (createdDirs.add(dstDir)) appendLine("mkdir -p ${ShellEscape.quote(dstDir)}")
                    val dstPath = "$dstDir/${item.target.fileName}"
                    appendLine("cp -f ${ShellEscape.quote(srcFile.absolutePath)} ${ShellEscape.quote(dstPath)} && chmod 0644 ${ShellEscape.quote(dstPath)}")
                    copiedCount++
                }
                if (copiedCount == 0) {
                    return@withContext CustomApplyResult.Failure("No valid source font files found.")
                }

                appendLine("chown -R 0:0 ${ShellEscape.quote(MODULE_TMP_DIR)}")
                appendLine("find ${ShellEscape.quote("$MODULE_TMP_DIR/system")} -type d -exec chmod 0755 {} +")
                appendLine("find ${ShellEscape.quote("$MODULE_TMP_DIR/system")} -type f -exec chmod 0644 {} +")
                appendLine("chcon -R u:object_r:system_file:s0 ${ShellEscape.quote("$MODULE_TMP_DIR/system")} 2>/dev/null || true")
                appendLine("touch ${ShellEscape.quote("$MODULE_TMP_DIR/.pending_reboot")} && chmod 0644 ${ShellEscape.quote("$MODULE_TMP_DIR/.pending_reboot")}")
                appendLine("rm -rf ${ShellEscape.quote(MODULE_DIR)} && mv ${ShellEscape.quote(MODULE_TMP_DIR)} ${ShellEscape.quote(MODULE_DIR)}")
                appendLine("cp -f ${ShellEscape.quote(activeStateFile.absolutePath)} ${ShellEscape.quote(ACTIVE_STATE_PATH)} && chmod 0644 ${ShellEscape.quote(ACTIVE_STATE_PATH)}")
                appendLine("sync && echo OK_COUNT=$copiedCount")
            }

            val result = RootShell.run("( set -e; $script )", timeoutSeconds = 60)
            if (!result.isSuccess) {
                return@withContext CustomApplyResult.Failure(
                    "Font install failed (exit ${result.exitCode}): ${result.stderr.ifBlank { result.stdout }}"
                )
            }
            val count = Regex("OK_COUNT=(\\d+)").find(result.stdout)?.groupValues?.get(1)?.toIntOrNull()
                ?: replacements.size
            CustomApplyResult.Success(count, "Installed $fontName across $count target(s). Reboot to apply.")
        } catch (e: Exception) {
            CustomApplyResult.Failure("Failed to install font module: ${e.message ?: "Unknown error"}")
        } finally {
            stageDir.deleteRecursively()
        }
    }

    suspend fun setModuleEnabled(enabled: Boolean): CustomApplyResult = withContext(Dispatchers.IO) {
        val disablePath = ShellEscape.quote("$MODULE_DIR/disable")
        val cmd = if (enabled) {
            "if [ -d ${ShellEscape.quote(MODULE_DIR)} ]; then rm -f $disablePath && sync && echo OK; else echo MISSING; fi"
        } else {
            "if [ -d ${ShellEscape.quote(MODULE_DIR)} ]; then touch $disablePath && chmod 0644 $disablePath && sync && echo OK; else echo MISSING; fi"
        }
        val res = RootShell.run(cmd)
        when {
            !res.isSuccess -> CustomApplyResult.Failure("Could not update font module: ${res.stderr}")
            res.stdout.contains("MISSING") -> CustomApplyResult.Failure("No font module is installed.")
            enabled -> CustomApplyResult.Success(0, "Font module enabled. Reboot to apply.")
            else -> CustomApplyResult.Success(0, "Font module disabled. Reboot to restore stock fonts.")
        }
    }

    suspend fun restoreStockFonts(): CustomApplyResult = withContext(Dispatchers.IO) {
        val cmd = """
            if [ -d ${ShellEscape.quote(MODULE_DIR)} ]; then
              touch ${ShellEscape.quote("$MODULE_DIR/remove")}
              rm -rf ${ShellEscape.quote(MODULE_DIR)}
            fi
            rm -rf ${ShellEscape.quote(MODULE_TMP_DIR)}
            rm -f ${ShellEscape.quote(ACTIVE_STATE_PATH)}
            sync && echo OK
        """.trimIndent()
        val res = RootShell.run(cmd)
        if (!res.isSuccess) {
            CustomApplyResult.Failure("Failed to restore stock fonts: ${res.stderr.ifBlank { res.stdout }}")
        } else {
            CustomApplyResult.Success(0, "Font module removed. Reboot to restore stock fonts.")
        }
    }
}

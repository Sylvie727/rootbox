package dev.rootbox.app.features.customization.bootanim

import android.content.Context
import dev.rootbox.app.core.RootEnvironment
import dev.rootbox.app.core.RootShell
import dev.rootbox.app.core.ShellEscape
import dev.rootbox.app.features.customization.fonts.CustomApplyResult
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.io.OutputStream
import java.util.zip.Deflater
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

object BootAnimModuleManager {
    const val MODULE_ID = "rootbox_bootanim"
    const val MODULE_DIR = "/data/adb/modules/$MODULE_ID"
    const val MODULE_TMP_DIR = "/data/adb/modules/.${MODULE_ID}_tmp"
    const val STATE_DIR = "/data/adb/rootbox_bootanim"
    const val ACTIVE_STATE_PATH = "$STATE_DIR/active_state.json"

    private const val MODULE_VERSION = "2.0.0"
    private const val MODULE_VERSION_CODE = "1"

    private val CANDIDATE_TARGET_PATHS = listOf(
        "/product/media/bootanimation.zip",
        "/system/media/bootanimation.zip",
        "/system_ext/media/bootanimation.zip",
        "/oem/media/bootanimation.zip"
    )

    private fun moduleRelativePathFor(targetSystemPath: String): String {
        val clean = targetSystemPath.trimStart('/')
        return if (clean.startsWith("system/")) clean else "system/$clean"
    }

    suspend fun probeState(): BootAnimEnvironmentState = withContext(Dispatchers.IO) {
        val checkTargets = CANDIDATE_TARGET_PATHS.joinToString("\n") { p ->
            "if [ -f ${ShellEscape.quote(p)} ]; then echo \"$p\"; fi"
        }
        val script = """
            echo "<<<TARGETS>>>"
            $checkTargets
            echo "<<<MOD_EXISTS>>>"
            [ -d ${ShellEscape.quote(MODULE_DIR)} ] && echo "1" || echo "0"
            echo "<<<MOD_DISABLE>>>"
            [ -f ${ShellEscape.quote("$MODULE_DIR/disable")} ] && echo "1" || echo "0"
            echo "<<<MOD_REMOVE>>>"
            [ -f ${ShellEscape.quote("$MODULE_DIR/remove")} ] && echo "1" || echo "0"
            echo "<<<MOD_PENDING>>>"
            [ -f ${ShellEscape.quote("$MODULE_DIR/.pending_reboot")} ] && echo "1" || echo "0"
            echo "<<<ACTIVE_JSON>>>"
            cat ${ShellEscape.quote(ACTIVE_STATE_PATH)} 2>/dev/null || true
        """.trimIndent()

        val res = RootShell.run(script, timeoutSeconds = 12)
        val out = res.stdout
        fun section(start: String, end: String?): String {
            val after = out.substringAfter(start, "")
            return if (end == null) after.trim() else after.substringBefore(end).trim()
        }

        val foundTargets = section("<<<TARGETS>>>", "<<<MOD_EXISTS>>>")
            .lineSequence().map { it.trim() }.filter { it.isNotBlank() }.toList()
        val chosenTarget = foundTargets.firstOrNull() ?: "/product/media/bootanimation.zip"

        val exists = section("<<<MOD_EXISTS>>>", "<<<MOD_DISABLE>>>") == "1"
        val disabled = section("<<<MOD_DISABLE>>>", "<<<MOD_REMOVE>>>") == "1"
        val remove = section("<<<MOD_REMOVE>>>", "<<<MOD_PENDING>>>") == "1"
        val pending = section("<<<MOD_PENDING>>>", "<<<ACTIVE_JSON>>>") == "1"
        val activeRaw = section("<<<ACTIVE_JSON>>>", null)

        val status = when {
            !exists -> BootAnimModuleStatus.NOT_INSTALLED
            remove -> BootAnimModuleStatus.PENDING_REMOVAL
            disabled -> BootAnimModuleStatus.DISABLED
            pending -> BootAnimModuleStatus.PENDING_REBOOT
            else -> BootAnimModuleStatus.ACTIVE
        }

        val activeInfo = if (exists && activeRaw.isNotBlank()) {
            runCatching {
                val obj = JSONObject(activeRaw)
                ActiveBootAnimInfo(
                    name = obj.optString("name", "Custom Boot Animation"),
                    targetSystemPath = obj.optString("targetSystemPath", chosenTarget),
                    resolution = obj.optString("resolution", ""),
                    fps = obj.optInt("fps", 30),
                    appliedAtMs = obj.optLong("appliedAtMs", 0L),
                    status = status
                )
            }.getOrNull()
        } else null

        BootAnimEnvironmentState(
            status = status,
            activeModule = activeInfo,
            detectedTargetPath = chosenTarget,
            stockFileExists = foundTargets.isNotEmpty(),
            isProbed = true
        )
    }

    fun buildModuleProp(name: String, targetPath: String): String = buildString {
        appendLine("id=$MODULE_ID")
        appendLine("name=RootBox Boot Animation ($name)")
        appendLine("version=v$MODULE_VERSION")
        appendLine("versionCode=$MODULE_VERSION_CODE")
        appendLine("author=RootBox")
        appendLine("description=Systemless custom boot animation overlaying $targetPath. Disable or remove in RootBox or your root manager to restore stock.")
    }

    fun buildCustomizeSh(): String = """
        #!/system/bin/sh
        ui_print "Installing RootBox systemless boot animation..."
        set_perm_recursive "${'$'}MODPATH/system" 0 0 0755 0644
        chcon -R u:object_r:system_file:s0 "${'$'}MODPATH/system" 2>/dev/null || true
        ui_print "Done! Reboot to see your new boot animation."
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
        item: ImportedBootAnim,
        targetSystemPath: String
    ) {
        val src = File(item.storedPath)
        val entryRel = moduleRelativePathFor(targetSystemPath)
        ZipOutputStream(outputStream.buffered()).use { zip ->
            zip.setLevel(Deflater.NO_COMPRESSION) // keep bootanimation.zip stored cleanly inside module zip
            fun addText(path: String, text: String) {
                zip.putNextEntry(ZipEntry(path))
                zip.write(text.toByteArray(Charsets.UTF_8))
                zip.closeEntry()
            }
            addText("META-INF/com/google/android/update-binary", buildUpdateBinary())
            addText("META-INF/com/google/android/updater-script", "#MAGISK\n")
            addText("module.prop", buildModuleProp(item.displayName, targetSystemPath))
            addText("customize.sh", buildCustomizeSh())
            addText("service.sh", buildServiceSh())
            addText("uninstall.sh", buildUninstallSh())
            zip.putNextEntry(ZipEntry(entryRel))
            src.inputStream().use { it.copyTo(zip) }
            zip.closeEntry()
        }
    }

    suspend fun installSystemlessly(
        context: Context,
        environment: RootEnvironment,
        item: ImportedBootAnim,
        targetSystemPath: String
    ): CustomApplyResult = withContext(Dispatchers.IO) {
        if (!environment.hasRoot) return@withContext CustomApplyResult.Failure("Root access is required.")
        val srcZip = File(item.storedPath)
        if (!srcZip.exists()) return@withContext CustomApplyResult.Failure("Boot animation file missing from library.")

        val relPath = moduleRelativePathFor(targetSystemPath)
        val dstSubDir = relPath.substringBeforeLast('/')
        val stageDir = File(context.cacheDir, "bootanim_mod_stage").apply {
            deleteRecursively()
            mkdirs()
        }

        return@withContext try {
            val propFile = File(stageDir, "module.prop").apply { writeText(buildModuleProp(item.displayName, targetSystemPath)) }
            val customizeFile = File(stageDir, "customize.sh").apply { writeText(buildCustomizeSh()) }
            val serviceFile = File(stageDir, "service.sh").apply { writeText(buildServiceSh()) }
            val uninstallFile = File(stageDir, "uninstall.sh").apply { writeText(buildUninstallSh()) }
            val activeFile = File(stageDir, "active_state.json").apply {
                writeText(JSONObject().apply {
                    put("name", item.displayName)
                    put("targetSystemPath", targetSystemPath)
                    put("resolution", item.metadata.resolutionLabel)
                    put("fps", item.metadata.fps)
                    put("appliedAtMs", System.currentTimeMillis())
                }.toString(2))
            }

            val targetDirInMod = "$MODULE_TMP_DIR/$dstSubDir"
            val targetZipInMod = "$MODULE_TMP_DIR/$relPath"
            val script = """
                mkdir -p ${ShellEscape.quote(STATE_DIR)} && chmod 0755 ${ShellEscape.quote(STATE_DIR)}
                mkdir -p /data/adb/modules
                rm -rf ${ShellEscape.quote(MODULE_TMP_DIR)}
                mkdir -p ${ShellEscape.quote(targetDirInMod)}
                cp -f ${ShellEscape.quote(propFile.absolutePath)} ${ShellEscape.quote("$MODULE_TMP_DIR/module.prop")}
                cp -f ${ShellEscape.quote(customizeFile.absolutePath)} ${ShellEscape.quote("$MODULE_TMP_DIR/customize.sh")}
                cp -f ${ShellEscape.quote(serviceFile.absolutePath)} ${ShellEscape.quote("$MODULE_TMP_DIR/service.sh")}
                cp -f ${ShellEscape.quote(uninstallFile.absolutePath)} ${ShellEscape.quote("$MODULE_TMP_DIR/uninstall.sh")}
                chmod 0644 ${ShellEscape.quote("$MODULE_TMP_DIR/module.prop")}
                chmod 0755 ${ShellEscape.quote("$MODULE_TMP_DIR/customize.sh")} ${ShellEscape.quote("$MODULE_TMP_DIR/service.sh")} ${ShellEscape.quote("$MODULE_TMP_DIR/uninstall.sh")}
                cp -f ${ShellEscape.quote(srcZip.absolutePath)} ${ShellEscape.quote(targetZipInMod)}
                chmod 0644 ${ShellEscape.quote(targetZipInMod)}
                chown -R 0:0 ${ShellEscape.quote(MODULE_TMP_DIR)}
                find ${ShellEscape.quote("$MODULE_TMP_DIR/system")} -type d -exec chmod 0755 {} +
                find ${ShellEscape.quote("$MODULE_TMP_DIR/system")} -type f -exec chmod 0644 {} +
                chcon -R u:object_r:system_file:s0 ${ShellEscape.quote("$MODULE_TMP_DIR/system")} 2>/dev/null || true
                touch ${ShellEscape.quote("$MODULE_TMP_DIR/.pending_reboot")} && chmod 0644 ${ShellEscape.quote("$MODULE_TMP_DIR/.pending_reboot")}
                rm -rf ${ShellEscape.quote(MODULE_DIR)} && mv ${ShellEscape.quote(MODULE_TMP_DIR)} ${ShellEscape.quote(MODULE_DIR)}
                cp -f ${ShellEscape.quote(activeFile.absolutePath)} ${ShellEscape.quote(ACTIVE_STATE_PATH)} && chmod 0644 ${ShellEscape.quote(ACTIVE_STATE_PATH)}
                sync && echo OK
            """.trimIndent()

            val res = RootShell.run("( set -e; $script )", timeoutSeconds = 60)
            if (!res.isSuccess) {
                CustomApplyResult.Failure("Install failed (exit ${res.exitCode}): ${res.stderr.ifBlank { res.stdout }}")
            } else {
                CustomApplyResult.Success(1, "Installed \"${item.displayName}\" systemlessly to $targetSystemPath. Reboot to preview.")
            }
        } catch (e: Exception) {
            CustomApplyResult.Failure("Failed to install boot animation: ${e.message ?: "Unknown error"}")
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
            !res.isSuccess -> CustomApplyResult.Failure("Could not update module: ${res.stderr}")
            res.stdout.contains("MISSING") -> CustomApplyResult.Failure("No boot animation module installed.")
            enabled -> CustomApplyResult.Success(0, "Boot animation enabled. Reboot to apply.")
            else -> CustomApplyResult.Success(0, "Boot animation disabled. Reboot to restore stock.")
        }
    }

    suspend fun restoreStock(): CustomApplyResult = withContext(Dispatchers.IO) {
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
            CustomApplyResult.Failure("Failed to restore stock boot animation: ${res.stderr.ifBlank { res.stdout }}")
        } else {
            CustomApplyResult.Success(0, "Boot animation module removed. Reboot to restore stock.")
        }
    }
}

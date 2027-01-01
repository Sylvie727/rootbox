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

    private const val MODULE_VERSION = "2.1.1"
    private const val MODULE_VERSION_CODE = "3"
    const val APEX_BOOTANIM_PATH = "/apex/com.android.bootanimation/etc/bootanimation.zip"

    private val CANDIDATE_TARGET_PATHS = listOf(
        "/product/media/bootanimation-dark.zip",
        "/product/media/bootanimation.zip",
        "/oem/media/bootanimation-dark.zip",
        "/oem/media/bootanimation.zip",
        "/system/media/bootanimation-dark.zip",
        "/system/media/bootanimation.zip",
        "/system_ext/media/bootanimation-dark.zip",
        "/system_ext/media/bootanimation.zip"
    )

    private val SAFE_PROP_FILENAME = Regex("^[A-Za-z0-9._-]+\\.zip$")

    private fun sanitizeProductBootAnimProp(rawProp: String): String? {
        val trimmed = rawProp.trim()
        if (trimmed.isEmpty() || trimmed.contains('/') || trimmed.contains("..")) return null
        return if (SAFE_PROP_FILENAME.matches(trimmed)) trimmed else null
    }

    /**
     * Matches AOSP BootAnimation::findBootAnimationFile() lookup order:
     *   1) /product/media/<ro.product.bootanim.file> (if set)
     *   2) /product/media/bootanimation-dark.zip (when ro.boot.theme=1 or present)
     *   3) /product/media/bootanimation.zip
     *   4) Any existing /oem/media, /system/media, /system_ext/media bootanimation*.zip
     * Overlaying every matching target guarantees both light and dark themes play the custom animation.
     */
    fun resolveTargetPaths(
        foundTargets: List<String>,
        bootTheme: String,
        productBootAnimProp: String
    ): List<String> {
        val out = LinkedHashSet<String>()
        sanitizeProductBootAnimProp(productBootAnimProp)?.let { fileName ->
            out.add("/product/media/$fileName")
        }
        val isDarkTheme = bootTheme.trim() == "1"
        if (isDarkTheme) {
            out.add("/product/media/bootanimation-dark.zip")
        }
        foundTargets
            .map { it.trim() }
            .filter { it.startsWith("/product/media/") || it.startsWith("/oem/media/") || it.startsWith("/system/media/") || it.startsWith("/system_ext/media/") }
            .forEach { out.add(it) }

        if (out.isEmpty()) {
            out.add("/product/media/bootanimation-dark.zip")
            out.add("/product/media/bootanimation.zip")
        } else if (out.any { it.startsWith("/product/media/") }) {
            // Always cover both bootanimation.zip and bootanimation-dark.zip in /product/media
            // (zero extra disk space via hard link) so Pixel/GrapheneOS dark & light boot themes both work.
            out.add("/product/media/bootanimation-dark.zip")
            out.add("/product/media/bootanimation.zip")
        }
        return out.toList()
    }

    private fun moduleRelativePathFor(targetSystemPath: String): String {
        val clean = targetSystemPath.trimStart('/')
        return if (clean.startsWith("system/")) clean else "system/$clean"
    }

    suspend fun probeState(): BootAnimEnvironmentState = withContext(Dispatchers.IO) {
        val checkTargets = CANDIDATE_TARGET_PATHS.joinToString("\n") { p ->
            "if [ -f ${ShellEscape.quote(p)} ]; then echo \"$p\"; fi"
        }
        val script = """
            echo "<<<PROP_THEME>>>"
            getprop ro.boot.theme 2>/dev/null || true
            echo "<<<PROP_FILE>>>"
            getprop ro.product.bootanim.file 2>/dev/null || true
            echo "<<<APEX>>>"
            [ -f ${ShellEscape.quote(APEX_BOOTANIM_PATH)} ] && echo "${APEX_BOOTANIM_PATH}" || true
            echo "<<<TARGETS>>>"
            $checkTargets
            PROP_F="$(getprop ro.product.bootanim.file 2>/dev/null | tr -d '\r\n')"
            if [ -n "${'$'}PROP_F" ] && [ -f "/product/media/${'$'}PROP_F" ]; then echo "/product/media/${'$'}PROP_F"; fi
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
            echo "<<<LIVE_SHA>>>"
            THEME="$(getprop ro.boot.theme 2>/dev/null | tr -d '\r\n')"
            PRIMARY="/product/media/bootanimation.zip"
            if [ -n "${'$'}PROP_F" ] && [ -f "/product/media/${'$'}PROP_F" ]; then
              PRIMARY="/product/media/${'$'}PROP_F"
            elif [ "${'$'}THEME" = "1" ] && [ -f "/product/media/bootanimation-dark.zip" ]; then
              PRIMARY="/product/media/bootanimation-dark.zip"
            elif [ ! -f "${'$'}PRIMARY" ]; then
              for c in /product/media/bootanimation-dark.zip /oem/media/bootanimation.zip /system/media/bootanimation.zip /system_ext/media/bootanimation.zip; do
                if [ -f "${'$'}c" ]; then PRIMARY="${'$'}c"; break; fi
              done
            fi
            if [ -f "${'$'}PRIMARY" ]; then sha256sum "${'$'}PRIMARY" 2>/dev/null | awk '{print $1}' || true; fi
        """.trimIndent()

        val res = RootShell.run(script, timeoutSeconds = 15)
        val out = res.stdout
        fun section(start: String, end: String?): String {
            val after = out.substringAfter(start, "")
            return if (end == null) after.trim() else after.substringBefore(end).trim()
        }

        val bootTheme = section("<<<PROP_THEME>>>", "<<<PROP_FILE>>>")
        val propFile = section("<<<PROP_FILE>>>", "<<<APEX>>>")
        val apexPath = section("<<<APEX>>>", "<<<TARGETS>>>").ifBlank { null }
        val foundTargets = section("<<<TARGETS>>>", "<<<MOD_EXISTS>>>")
            .lineSequence().map { it.trim() }.filter { it.isNotBlank() }.distinct().toList()
        val resolvedTargets = resolveTargetPaths(foundTargets, bootTheme, propFile)
        val chosenTarget = resolvedTargets.firstOrNull() ?: "/product/media/bootanimation.zip"

        val exists = section("<<<MOD_EXISTS>>>", "<<<MOD_DISABLE>>>") == "1"
        val disabled = section("<<<MOD_DISABLE>>>", "<<<MOD_REMOVE>>>") == "1"
        val remove = section("<<<MOD_REMOVE>>>", "<<<MOD_PENDING>>>") == "1"
        val pending = section("<<<MOD_PENDING>>>", "<<<ACTIVE_JSON>>>") == "1"
        val activeRaw = section("<<<ACTIVE_JSON>>>", "<<<LIVE_SHA>>>")
        val liveSha = section("<<<LIVE_SHA>>>", null).lowercase()

        val status = when {
            !exists -> BootAnimModuleStatus.NOT_INSTALLED
            remove -> BootAnimModuleStatus.PENDING_REMOVAL
            disabled -> BootAnimModuleStatus.DISABLED
            pending -> BootAnimModuleStatus.PENDING_REBOOT
            else -> BootAnimModuleStatus.ACTIVE
        }

        var expectedSha = ""
        val activeInfo = if (exists && activeRaw.isNotBlank()) {
            runCatching {
                val obj = JSONObject(activeRaw)
                expectedSha = obj.optString("zipSha256", "").lowercase()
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

        val overlayMounted = if (status == BootAnimModuleStatus.ACTIVE && expectedSha.isNotBlank() && liveSha.isNotBlank()) {
            liveSha == expectedSha
        } else {
            null
        }

        val themeLabel = buildString {
            if (bootTheme == "1") append("dark (ro.boot.theme=1)")
            else if (bootTheme.isNotBlank()) append("theme=$bootTheme")
            sanitizeProductBootAnimProp(propFile)?.let {
                if (isNotEmpty()) append(" • ")
                append("prop=$it")
            }
        }

        BootAnimEnvironmentState(
            status = status,
            activeModule = activeInfo,
            detectedTargetPath = chosenTarget,
            detectedTargetPaths = resolvedTargets,
            activeThemeProp = themeLabel,
            apexOverridePath = apexPath,
            isOverlayMounted = overlayMounted,
            stockFileExists = foundTargets.isNotEmpty(),
            isProbed = true
        )
    }

    fun buildModuleProp(name: String, targetPaths: List<String>): String = buildString {
        appendLine("id=$MODULE_ID")
        appendLine("name=RootBox Boot Animation ($name)")
        appendLine("version=v$MODULE_VERSION")
        appendLine("versionCode=$MODULE_VERSION_CODE")
        appendLine("author=RootBox")
        appendLine("description=Systemless custom boot animation overlaying ${targetPaths.joinToString(", ")}. Disable or remove in RootBox or your root manager to restore stock.")
    }

    fun buildCustomizeSh(): String = """
        #!/system/bin/sh
        ui_print "Installing RootBox systemless boot animation..."
        PRIMARY=""
        for f in "${'$'}MODPATH/system/product/media/bootanimation.zip" "${'$'}MODPATH/system/product/media/bootanimation-dark.zip" "${'$'}MODPATH/system/media/bootanimation.zip"; do
          if [ -f "${'$'}f" ]; then PRIMARY="${'$'}f"; break; fi
        done
        if [ -n "${'$'}PRIMARY" ]; then
          PROP_FILE="$(getprop ro.product.bootanim.file 2>/dev/null | tr -d '\r\n')"
          case "${'$'}PROP_FILE" in
            ""|*/*|*..*) ;;
            *.zip)
              mkdir -p "${'$'}MODPATH/system/product/media"
              DST="${'$'}MODPATH/system/product/media/${'$'}PROP_FILE"
              [ "${'$'}DST" != "${'$'}PRIMARY" ] && (ln -f "${'$'}PRIMARY" "${'$'}DST" 2>/dev/null || cp -f "${'$'}PRIMARY" "${'$'}DST")
              ;;
          esac
          for p in /product/media/bootanimation-dark.zip /product/media/bootanimation.zip /oem/media/bootanimation-dark.zip /oem/media/bootanimation.zip /system/media/bootanimation-dark.zip /system/media/bootanimation.zip /system_ext/media/bootanimation-dark.zip /system_ext/media/bootanimation.zip; do
            if [ -f "${'$'}p" ]; then
              rel="${'$'}{p#/}"
              case "${'$'}rel" in system/*) ;; *) rel="system/${'$'}rel" ;; esac
              DST="${'$'}MODPATH/${'$'}rel"
              if [ ! -f "${'$'}DST" ]; then
                mkdir -p "${'$'}{DST%/*}"
                ln -f "${'$'}PRIMARY" "${'$'}DST" 2>/dev/null || cp -f "${'$'}PRIMARY" "${'$'}DST"
              fi
            fi
          done
        fi
        chmod 0755 "${'$'}MODPATH"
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
        targetSystemPaths: List<String>
    ) {
        val src = File(item.storedPath)
        val targets = targetSystemPaths.ifEmpty { listOf("/product/media/bootanimation-dark.zip", "/product/media/bootanimation.zip") }.distinct()
        ZipOutputStream(outputStream.buffered()).use { zip ->
            zip.setLevel(Deflater.NO_COMPRESSION) // keep bootanimation.zip stored cleanly inside module zip
            fun addText(path: String, text: String) {
                zip.putNextEntry(ZipEntry(path))
                zip.write(text.toByteArray(Charsets.UTF_8))
                zip.closeEntry()
            }
            addText("META-INF/com/google/android/update-binary", buildUpdateBinary())
            addText("META-INF/com/google/android/updater-script", "#MAGISK\n")
            addText("module.prop", buildModuleProp(item.displayName, targets))
            addText("customize.sh", buildCustomizeSh())
            addText("service.sh", buildServiceSh())
            addText("uninstall.sh", buildUninstallSh())
            // Store the bootanimation ZIP at the primary targets; customize.sh hard-links any extra device-specific paths on flash.
            val primaryEntries = targets.take(2)
            primaryEntries.forEach { target ->
                zip.putNextEntry(ZipEntry(moduleRelativePathFor(target)))
                src.inputStream().use { it.copyTo(zip) }
                zip.closeEntry()
            }
        }
    }

    suspend fun installSystemlessly(
        context: Context,
        environment: RootEnvironment,
        item: ImportedBootAnim,
        targetSystemPaths: List<String>
    ): CustomApplyResult = withContext(Dispatchers.IO) {
        if (!environment.hasRoot) return@withContext CustomApplyResult.Failure("Root access is required.")
        val srcZip = File(item.storedPath)
        if (!srcZip.exists()) return@withContext CustomApplyResult.Failure("Boot animation file missing from library.")

        val targets = targetSystemPaths.ifEmpty { listOf("/product/media/bootanimation-dark.zip", "/product/media/bootanimation.zip") }.distinct()
        val primaryTarget = targets.first()
        val primaryRelPath = moduleRelativePathFor(primaryTarget)
        val stageDir = File(context.cacheDir, "bootanim_mod_stage").apply {
            deleteRecursively()
            mkdirs()
        }

        return@withContext try {
            val propFile = File(stageDir, "module.prop").apply { writeText(buildModuleProp(item.displayName, targets)) }
            val customizeFile = File(stageDir, "customize.sh").apply { writeText(buildCustomizeSh()) }
            val serviceFile = File(stageDir, "service.sh").apply { writeText(buildServiceSh()) }
            val uninstallFile = File(stageDir, "uninstall.sh").apply { writeText(buildUninstallSh()) }
            val activeFile = File(stageDir, "active_state.json").apply {
                writeText(JSONObject().apply {
                    put("name", item.displayName)
                    put("targetSystemPath", primaryTarget)
                    put("targetSystemPaths", org.json.JSONArray(targets))
                    put("zipSha256", item.sha256)
                    put("zipSize", srcZip.length())
                    put("resolution", item.metadata.resolutionLabel)
                    put("fps", item.metadata.fps)
                    put("appliedAtMs", System.currentTimeMillis())
                }.toString(2))
            }

            val primaryZipInMod = "$MODULE_TMP_DIR/$primaryRelPath"
            val copyTargetsScript = buildString {
                targets.forEachIndexed { idx, target ->
                    val rel = moduleRelativePathFor(target)
                    val dstSubDir = "$MODULE_TMP_DIR/${rel.substringBeforeLast('/')}"
                    val dstZip = "$MODULE_TMP_DIR/$rel"
                    appendLine("mkdir -p ${ShellEscape.quote(dstSubDir)}")
                    if (idx == 0) {
                        appendLine("cp -f ${ShellEscape.quote(srcZip.absolutePath)} ${ShellEscape.quote(dstZip)}")
                    } else {
                        appendLine("ln -f ${ShellEscape.quote(primaryZipInMod)} ${ShellEscape.quote(dstZip)} 2>/dev/null || cp -f ${ShellEscape.quote(primaryZipInMod)} ${ShellEscape.quote(dstZip)}")
                    }
                    appendLine("chmod 0644 ${ShellEscape.quote(dstZip)}")
                }
            }.trimEnd()
            val contextScript = targets.joinToString("\n") { target ->
                val rel = moduleRelativePathFor(target)
                val dstZip = "$MODULE_TMP_DIR/$rel"
                """
                CTX="$(ls -Zd ${ShellEscape.quote(target)} 2>/dev/null | awk '{print $1}')"
                if [ -n "${'$'}CTX" ] && [ "${'$'}CTX" != "?" ]; then
                  chcon "${'$'}CTX" ${ShellEscape.quote(dstZip)} 2>/dev/null || chcon u:object_r:system_file:s0 ${ShellEscape.quote(dstZip)} 2>/dev/null || true
                fi
                """.trimIndent()
            }

            val script = """
                mkdir -p ${ShellEscape.quote(STATE_DIR)} && chmod 0755 ${ShellEscape.quote(STATE_DIR)}
                mkdir -p /data/adb/modules
                rm -rf ${ShellEscape.quote(MODULE_TMP_DIR)}
                mkdir -p ${ShellEscape.quote(MODULE_TMP_DIR)}
                cp -f ${ShellEscape.quote(propFile.absolutePath)} ${ShellEscape.quote("$MODULE_TMP_DIR/module.prop")}
                cp -f ${ShellEscape.quote(customizeFile.absolutePath)} ${ShellEscape.quote("$MODULE_TMP_DIR/customize.sh")}
                cp -f ${ShellEscape.quote(serviceFile.absolutePath)} ${ShellEscape.quote("$MODULE_TMP_DIR/service.sh")}
                cp -f ${ShellEscape.quote(uninstallFile.absolutePath)} ${ShellEscape.quote("$MODULE_TMP_DIR/uninstall.sh")}
                chmod 0644 ${ShellEscape.quote("$MODULE_TMP_DIR/module.prop")}
                chmod 0755 ${ShellEscape.quote("$MODULE_TMP_DIR/customize.sh")} ${ShellEscape.quote("$MODULE_TMP_DIR/service.sh")} ${ShellEscape.quote("$MODULE_TMP_DIR/uninstall.sh")}
                $copyTargetsScript
                chown -R 0:0 ${ShellEscape.quote(MODULE_TMP_DIR)}
                chmod 0755 ${ShellEscape.quote(MODULE_TMP_DIR)}
                find ${ShellEscape.quote("$MODULE_TMP_DIR/system")} -type d -exec chmod 0755 {} +
                find ${ShellEscape.quote("$MODULE_TMP_DIR/system")} -type f -exec chmod 0644 {} +
                chcon -R u:object_r:system_file:s0 ${ShellEscape.quote("$MODULE_TMP_DIR/system")} 2>/dev/null || true
                $contextScript
                touch ${ShellEscape.quote("$MODULE_TMP_DIR/.pending_reboot")} && chmod 0644 ${ShellEscape.quote("$MODULE_TMP_DIR/.pending_reboot")}
                rm -rf ${ShellEscape.quote(MODULE_DIR)} && mv ${ShellEscape.quote(MODULE_TMP_DIR)} ${ShellEscape.quote(MODULE_DIR)}
                cp -f ${ShellEscape.quote(activeFile.absolutePath)} ${ShellEscape.quote(ACTIVE_STATE_PATH)} && chmod 0644 ${ShellEscape.quote(ACTIVE_STATE_PATH)}
                sync && echo OK
            """.trimIndent()

            val res = RootShell.run("( set -e; $script )", timeoutSeconds = 60)
            if (!res.isSuccess) {
                CustomApplyResult.Failure("Install failed (exit ${res.exitCode}): ${res.stderr.ifBlank { res.stdout }}")
            } else {
                CustomApplyResult.Success(targets.size, "Installed \"${item.displayName}\" across ${targets.size} target path(s). Reboot to preview.")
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

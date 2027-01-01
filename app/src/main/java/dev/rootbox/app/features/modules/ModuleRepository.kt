package dev.rootbox.app.features.modules

import dev.rootbox.app.core.ModuleInstallBackend
import dev.rootbox.app.core.RootDetector
import dev.rootbox.app.core.RootShell
import dev.rootbox.app.core.ShellEscape
import dev.rootbox.app.core.ShellResult
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

class ModuleRepository {

    companion object {
        const val MODULES_DIR = "/data/adb/modules"
        const val ROOTBOX_HOSTS_MODULE_ID = "rootbox_hosts"
        const val ROOTBOX_HOSTS_DIR = "$MODULES_DIR/$ROOTBOX_HOSTS_MODULE_ID"
        const val ROOTBOX_HOSTS_FILE = "$ROOTBOX_HOSTS_DIR/system/etc/hosts"
        const val MAGISK_HOSTS_FILE = "$MODULES_DIR/hosts/system/etc/hosts"
        const val SYSTEM_HOSTS_FILE = "/system/etc/hosts"
        const val HOSTS_BACKUP_FILE = "/data/adb/rootbox_hosts.bak"
        private const val DEFAULT_HOSTS = "127.0.0.1 localhost\n::1 ip6-localhost\n"
    }

    suspend fun listModules(): Result<List<RootModule>> = withContext(Dispatchers.IO) {
        val script = """
            if [ ! -d $MODULES_DIR ]; then
              echo "<<<NO_MODULES_DIR>>>"
              exit 0
            fi
            for d in $MODULES_DIR/*; do
              [ -d "${'$'}d" ] || continue
              id=$(basename "${'$'}d")
              echo "<<<MOD_BEGIN>>>"
              echo "ID=${'$'}id"
              echo "PATH=${'$'}d"
              if [ -f "${'$'}d/disable" ]; then echo "DISABLED=1"; else echo "DISABLED=0"; fi
              if [ -f "${'$'}d/remove" ]; then echo "REMOVE=1"; else echo "REMOVE=0"; fi
              if [ -f "${'$'}d/update" ]; then echo "UPDATE=1"; else echo "UPDATE=0"; fi
              if [ -f "${'$'}d/skip_mount" ]; then echo "SKIP=1"; else echo "SKIP=0"; fi
              echo "---PROP---"
              cat "${'$'}d/module.prop" 2>/dev/null || true
              echo "<<<MOD_END>>>"
            done
        """.trimIndent()

        val res = RootShell.run(script, timeoutSeconds = 12)
        if (!res.isSuccess && res.stdout.isBlank()) {
            return@withContext Result.failure(
                IllegalStateException(res.stderr.ifBlank { "Unable to list modules." })
            )
        }
        if (res.stdout.contains("<<<NO_MODULES_DIR>>>")) {
            return@withContext Result.success(emptyList())
        }

        val modules = mutableListOf<RootModule>()
        val blocks = res.stdout.split("<<<MOD_BEGIN>>>").drop(1)
        for (block in blocks) {
            val body = block.substringBefore("<<<MOD_END>>>")
            val header = body.substringBefore("---PROP---")
            val propText = body.substringAfter("---PROP---", "")

            val meta = mutableMapOf<String, String>()
            header.lineSequence().forEach { line ->
                val idx = line.indexOf('=')
                if (idx > 0) meta[line.substring(0, idx).trim()] = line.substring(idx + 1).trim()
            }
            val id = meta["ID"].orEmpty()
            if (id.isBlank()) continue
            val prop = ModuleParsers.parseModuleProp(id, propText)
            modules.add(
                RootModule(
                    id = id,
                    name = prop["name"]?.takeIf { it.isNotBlank() } ?: id,
                    version = prop["version"]?.takeIf { it.isNotBlank() } ?: "—",
                    versionCode = prop["versionCode"].orEmpty(),
                    author = prop["author"]?.takeIf { it.isNotBlank() } ?: "Unknown",
                    description = prop["description"].orEmpty(),
                    isDisabled = meta["DISABLED"] == "1",
                    isPendingRemove = meta["REMOVE"] == "1",
                    isPendingUpdate = meta["UPDATE"] == "1",
                    skipMount = meta["SKIP"] == "1",
                    modulePath = meta["PATH"] ?: "$MODULES_DIR/$id"
                )
            )
        }
        Result.success(modules.sortedBy { it.name.lowercase() })
    }

    suspend fun toggleModuleDisabled(moduleId: String, disable: Boolean): ShellResult = withContext(Dispatchers.IO) {
        if (!ShellEscape.isValidModuleId(moduleId)) return@withContext ShellResult(1, "", "Invalid module ID.")
        val marker = ShellEscape.quote("$MODULES_DIR/$moduleId/disable")
        val cmd = if (disable) "touch $marker" else "rm -f $marker"
        RootShell.run(cmd, timeoutSeconds = 8)
    }

    suspend fun toggleModuleRemove(moduleId: String, markRemove: Boolean): ShellResult = withContext(Dispatchers.IO) {
        if (!ShellEscape.isValidModuleId(moduleId)) return@withContext ShellResult(1, "", "Invalid module ID.")
        val marker = ShellEscape.quote("$MODULES_DIR/$moduleId/remove")
        val cmd = if (markRemove) "touch $marker" else "rm -f $marker"
        RootShell.run(cmd, timeoutSeconds = 8)
    }

    suspend fun installModuleZip(zipFile: File, backend: ModuleInstallBackend): ShellResult = withContext(Dispatchers.IO) {
        if (!zipFile.exists()) return@withContext ShellResult(1, "", "Module ZIP file not found.")
        val stagePath = "/data/local/tmp/rootbox_mod_install.zip"
        val src = ShellEscape.quote(zipFile.absolutePath)
        val dst = ShellEscape.quote(stagePath)

        val installCmd = when (backend) {
            ModuleInstallBackend.MAGISK_CLI ->
                "if command -v magisk >/dev/null 2>&1; then magisk --install-module $dst; else /data/adb/magisk/magisk --install-module $dst; fi"
            ModuleInstallBackend.KSU_CLI ->
                "if [ -x /data/adb/ksud ]; then /data/adb/ksud module install $dst; else ksud module install $dst; fi"
            ModuleInstallBackend.APATCH_CLI ->
                "if [ -x /data/adb/apd ]; then /data/adb/apd module install $dst; else apd module install $dst; fi"
            else -> return@withContext ShellResult(
                1,
                "",
                "Automatic module ZIP flashing requires Magisk, KernelSU, or APatch CLI."
            )
        }

        val fullCmd = """
            cp $src $dst || exit 1
            chmod 644 $dst
            $installCmd
            code=${'$'}?
            rm -f $dst
            exit ${'$'}code
        """.trimIndent()

        RootShell.run(fullCmd, timeoutSeconds = 120)
    }

    suspend fun loadHostsStatus(): HostsStatus = withContext(Dispatchers.IO) {
        val probeCmd = """
            echo "<<<MOD_DIR>>>"
            if [ -d $MODULES_DIR ]; then echo "1"; else echo "0"; fi
            echo "<<<ACTIVE>>>"
            if [ -f $ROOTBOX_HOSTS_FILE ]; then
              echo "$ROOTBOX_HOSTS_FILE"
            elif [ -f $MAGISK_HOSTS_FILE ]; then
              echo "$MAGISK_HOSTS_FILE"
            else
              echo "$SYSTEM_HOSTS_FILE"
            fi
            echo "<<<BAK>>>"
            if [ -f $HOSTS_BACKUP_FILE ]; then echo "1"; else echo "0"; fi
            echo "<<<CONTENT>>>"
            if [ -f $ROOTBOX_HOSTS_FILE ]; then
              cat $ROOTBOX_HOSTS_FILE 2>/dev/null || true
            elif [ -f $MAGISK_HOSTS_FILE ]; then
              cat $MAGISK_HOSTS_FILE 2>/dev/null || true
            else
              cat $SYSTEM_HOSTS_FILE 2>/dev/null || true
            fi
        """.trimIndent()

        val res = RootShell.run(probeCmd, timeoutSeconds = 12)
        val sections = RootDetector.parseKeyValueSections(res.stdout)
        val systemlessAvailable = sections["MOD_DIR"] == "1"
        val activePath = sections["ACTIVE"].orEmpty().ifBlank { SYSTEM_HOSTS_FILE }
        val isSystemless = activePath != SYSTEM_HOSTS_FILE
        val hasBackup = sections["BAK"] == "1"
        val content = sections["CONTENT"].orEmpty()
        val (totalLines, blockedCount, entries) = ModuleParsers.parseHostsEntries(content, maxEntries = 300)

        HostsStatus(
            activePath = activePath,
            isSystemless = isSystemless,
            systemlessAvailable = systemlessAvailable,
            totalLines = totalLines,
            blockedCount = blockedCount,
            customEntriesCount = entries.count { it.host != "localhost" && it.host != "ip6-localhost" },
            hasBackup = hasBackup,
            entries = entries
        )
    }

    suspend fun enableSystemlessHostsModule(): ShellResult = withContext(Dispatchers.IO) {
        val cmd = """
            if [ ! -d $MODULES_DIR ]; then
              echo "No /data/adb/modules directory found." >&2
              exit 1
            fi
            mkdir -p $ROOTBOX_HOSTS_DIR/system/etc
            if [ ! -f $HOSTS_BACKUP_FILE ]; then
              cp $SYSTEM_HOSTS_FILE $HOSTS_BACKUP_FILE 2>/dev/null || true
            fi
            if [ ! -f $ROOTBOX_HOSTS_FILE ]; then
              if [ -f $MAGISK_HOSTS_FILE ]; then
                cp $MAGISK_HOSTS_FILE $ROOTBOX_HOSTS_FILE
              elif [ -f $SYSTEM_HOSTS_FILE ]; then
                cp $SYSTEM_HOSTS_FILE $ROOTBOX_HOSTS_FILE
              else
                printf '127.0.0.1 localhost\n::1 ip6-localhost\n' > $ROOTBOX_HOSTS_FILE
              fi
            fi
            cat > $ROOTBOX_HOSTS_DIR/module.prop <<'EOF'
id=rootbox_hosts
name=RootBox Systemless Hosts
version=v1.0
versionCode=1
author=RootBox
description=Systemless /etc/hosts overlay managed by RootBox (Magisk / KernelSU / APatch).
EOF
            chmod 644 $ROOTBOX_HOSTS_DIR/module.prop $ROOTBOX_HOSTS_FILE
            rm -f $ROOTBOX_HOSTS_DIR/disable $ROOTBOX_HOSTS_DIR/remove
            chcon u:object_r:system_file:s0 $ROOTBOX_HOSTS_FILE 2>/dev/null || true
            echo "Systemless hosts module enabled. Reboot once to mount if newly created."
        """.trimIndent()
        RootShell.run(cmd, timeoutSeconds = 15)
    }

    suspend fun writeHostsContent(newContent: String, targetPath: String, allowDirectSystemWrite: Boolean): ShellResult =
        withContext(Dispatchers.IO) {
            val normalized = newContent.replace("\r\n", "\n").trimEnd() + "\n"
            val tmpFile = "/data/local/tmp/rootbox_hosts.new"
            val qTmp = ShellEscape.quote(tmpFile)
            val qTarget = ShellEscape.quote(targetPath)

            val mountRwStep = if (targetPath == SYSTEM_HOSTS_FILE) {
                if (!allowDirectSystemWrite) {
                    return@withContext ShellResult(
                        1,
                        "",
                        "Enable Systemless Hosts module first to keep /system clean."
                    )
                }
                "mount -o rw,remount /system 2>/dev/null || mount -o rw,remount / 2>/dev/null || true"
            } else {
                "mkdir -p $(dirname $qTarget)"
            }

            // Write via heredoc using a guaranteed unique delimiter
            val delimiter = "ROOTBOX_HOSTS_EOF_${System.currentTimeMillis()}"
            val cmd = """
                if [ ! -f $HOSTS_BACKUP_FILE ]; then
                  cp $qTarget $HOSTS_BACKUP_FILE 2>/dev/null || cp $SYSTEM_HOSTS_FILE $HOSTS_BACKUP_FILE 2>/dev/null || true
                fi
                cat <<'$delimiter' > $qTmp
$normalized$delimiter
                $mountRwStep
                cp $qTmp $qTarget || { rm -f $qTmp; exit 1; }
                chmod 644 $qTarget
                chcon u:object_r:system_file:s0 $qTarget 2>/dev/null || true
                rm -f $qTmp
                echo "Updated $targetPath"
            """.trimIndent()

            RootShell.run(cmd, timeoutSeconds = 20)
        }

    suspend fun readHostsRaw(path: String): String = withContext(Dispatchers.IO) {
        RootShell.run("cat ${ShellEscape.quote(path)} 2>/dev/null || true", timeoutSeconds = 10).stdout
    }

    suspend fun restoreHostsBackup(targetPath: String, allowDirectSystemWrite: Boolean): ShellResult =
        withContext(Dispatchers.IO) {
            val backupRaw = RootShell.run("cat $HOSTS_BACKUP_FILE 2>/dev/null || true").stdout
            val content = backupRaw.ifBlank { DEFAULT_HOSTS }
            writeHostsContent(content, targetPath, allowDirectSystemWrite)
        }
}

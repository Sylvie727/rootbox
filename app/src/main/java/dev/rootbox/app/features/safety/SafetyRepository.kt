package dev.rootbox.app.features.safety

import dev.rootbox.app.core.RootDetector
import dev.rootbox.app.core.RootEnvironment
import dev.rootbox.app.core.RootManager
import dev.rootbox.app.core.RootShell
import dev.rootbox.app.core.ShellEscape
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

class SafetyRepository {
    suspend fun auditRootAccess(environment: RootEnvironment): RootAuditSnapshot = withContext(Dispatchers.IO) {
        if (!environment.hasRoot) {
            return@withContext RootAuditSnapshot(environment.manager, false, message = "Root access is not available.")
        }
        if (environment.manager != RootManager.MAGISK) {
            return@withContext RootAuditSnapshot(
                environment.manager,
                false,
                message = "${environment.manager.displayName} does not expose a verified RootBox grant-list interface. Open its manager to review permissions."
            )
        }
        val result = RootShell.run(
            "echo '<<<POLICY_BEGIN>>>'; " +
                "if command -v magisk >/dev/null 2>&1; then magisk --sqlite 'SELECT uid,policy,until,logging,notification FROM policies WHERE policy=2;'; " +
                "elif [ -x /data/adb/magisk/magisk ]; then /data/adb/magisk/magisk --sqlite 'SELECT uid,policy,until,logging,notification FROM policies WHERE policy=2;'; " +
                "else echo 'ROOTBOX_MAGISK_CLI_MISSING'; exit 127; fi; " +
                "echo '<<<POLICY_END>>>'; echo '<<<PACKAGES_BEGIN>>>'; pm list packages -U 2>/dev/null; echo '<<<PACKAGES_END>>>'",
            timeoutSeconds = 12
        )
        val sections = RootDetector.parseKeyValueSections(result.stdout)
        val policyOutput = sections["POLICY_BEGIN"].orEmpty()
        val packageOutput = sections["PACKAGES_BEGIN"].orEmpty()
        val ok = result.isSuccess && "ROOTBOX_MAGISK_CLI_MISSING" !in policyOutput &&
            "Error" !in policyOutput && "error" !in policyOutput
        if (!ok) {
            RootAuditSnapshot(
                environment.manager,
                true,
                message = result.stderr.ifBlank { policyOutput.trim().ifBlank { "Magisk grant data could not be read." } },
                checkedAtMs = System.currentTimeMillis()
            )
        } else {
            RootAuditSnapshot(
                environment.manager,
                true,
                grants = SafetyParsers.parseMagiskGrants(policyOutput, packageOutput),
                message = "Magisk policies table • policy=2 grants",
                checkedAtMs = System.currentTimeMillis()
            )
        }
    }

    suspend fun previewCleanup(): List<CleanupTarget> = withContext(Dispatchers.IO) {
        val result = RootShell.run(
            "for p in /data/local/tmp/rootbox_mod_install.zip /data/local/tmp/rootbox_hosts.new; do " +
                "if [ -f \"\$p\" ]; then n=\$(wc -c < \"\$p\" 2>/dev/null); " +
                "case \"\$p\" in /data/local/tmp/rootbox_mod_install.zip|/data/local/tmp/rootbox_hosts.new) " +
                "echo \"ROOTBOX_FILE|\$p|\${n:-0}\";; esac; fi; done",
            timeoutSeconds = 10
        )
        if (!result.isSuccess) emptyList() else SafetyParsers.parseCleanupPreview(result.stdout)
    }

    suspend fun cleanSelected(targets: List<CleanupTarget>): Boolean = withContext(Dispatchers.IO) {
        val paths = targets.map(CleanupTarget::path).distinct().filter(SafetyParsers::isSafeCleanupPath)
        if (paths.isEmpty()) return@withContext true
        val command = paths.joinToString(" && ") { path ->
            "rm -f ${ShellEscape.quote(path)}"
        } + " && sync"
        RootShell.run(command, timeoutSeconds = 12).isSuccess
    }

    companion object {
        fun managerPackages(manager: RootManager): List<String> = when (manager) {
            RootManager.MAGISK -> listOf("com.topjohnwu.magisk")
            RootManager.KERNELSU, RootManager.KERNELSU_NEXT, RootManager.SUKISU -> listOf("me.weishu.kernelsu")
            RootManager.APATCH -> listOf("me.bmax.apatch")
            RootManager.SUPERSU -> listOf("eu.chainfire.supersu")
            else -> emptyList()
        }
    }
}

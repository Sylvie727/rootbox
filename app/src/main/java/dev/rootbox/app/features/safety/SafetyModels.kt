package dev.rootbox.app.features.safety

import dev.rootbox.app.core.RootEnvironment
import dev.rootbox.app.core.RootManager
import dev.rootbox.app.core.ShellEscape

/** A locally stored change with a single validated restore command. */
data class ChangeRecord(
    val id: String,
    val title: String,
    val oldValue: String,
    val newValue: String,
    val timestampMs: Long,
    val restoreCommand: String,
    val risky: Boolean = false,
    val rollbackAtMs: Long = 0L,
    val status: ChangeStatus = ChangeStatus.APPLIED
)

enum class ChangeStatus {
    APPLIED,
    PENDING_CONFIRMATION,
    CONFIRMED,
    RESTORED,
    AUTO_REVERTED,
    RESTORE_FAILED
}

data class CompatibilityBadge(
    val label: String,
    val value: String,
    val detail: String
)

data class RootGrant(
    val packageName: String,
    val uid: Int,
    val validUntil: Long,
    val loggingEnabled: Boolean,
    val notificationEnabled: Boolean
)

data class RootAuditSnapshot(
    val manager: RootManager,
    val supported: Boolean,
    val grants: List<RootGrant> = emptyList(),
    val message: String = "",
    val checkedAtMs: Long = 0L
)

data class CleanupTarget(
    val path: String,
    val sizeBytes: Long
)

object SafetyParsers {
    private val safeCleanupPaths = setOf(
        "/data/local/tmp/rootbox_mod_install.zip",
        "/data/local/tmp/rootbox_hosts.new"
    )

    fun compatibilityBadges(environment: RootEnvironment): List<CompatibilityBadge> {
        val rom = environment.rom.name.ifBlank { environment.rom.family.displayName }
        val romVersion = environment.rom.version.takeIf(String::isNotBlank)?.let { " • $it" }.orEmpty()
        val hardened = if (environment.rom.isHardenedMalloc) " • hardened_malloc" else ""
        val android = environment.androidVersion.ifBlank { "Unknown" }
        val api = environment.sdkInt.takeIf { it > 0 }?.let { "API $it" }.orEmpty()
        val root = if (environment.hasRoot) environment.manager.displayName else "No root grant"
        val rootDetail = if (environment.hasRoot) {
            listOf(environment.managerVersion, environment.activeSuPath).filter(String::isNotBlank).joinToString(" • ")
                .ifBlank { "Root shell detected" }
        } else "Grant root to enable privileged tools"
        return listOf(
            CompatibilityBadge("ROM", "$rom$romVersion$hardened", if (environment.rom.family.isCustom) "Custom ROM detected" else "Device ROM detected"),
            CompatibilityBadge("Android", listOf(android, api).filter(String::isNotBlank).joinToString(" • "), "SDK-aware feature checks"),
            CompatibilityBadge("Root", root, rootDetail),
            CompatibilityBadge("Device", environment.deviceModel.ifBlank { "Unknown device" }, environment.cpuAbi.ifBlank { "Hardware profile detected" })
        )
    }

    /** Parses Magisk's documented key=value pipe output and `pm list packages -U` output. */
    fun parseMagiskGrants(policyOutput: String, packagesOutput: String): List<RootGrant> {
        val uidToPackages = linkedMapOf<Int, MutableList<String>>()
        packagesOutput.lineSequence().forEach { line ->
            val packageName = Regex("(?:^|\\s)package:([^\\s]+)").find(line)?.groupValues?.get(1)
                ?: Regex("^([^\\s]+)\\s+uid[:=](\\d+)$").matchEntire(line.trim())?.groupValues?.get(1)
                ?: return@forEach
            val uid = Regex("\\buid[:=](\\d+)\\b").find(line)?.groupValues?.get(1)?.toIntOrNull()
                ?: return@forEach
            uidToPackages.getOrPut(uid) { mutableListOf() }.add(packageName)
        }

        val grants = mutableListOf<RootGrant>()
        policyOutput.lineSequence().forEach { line ->
            val fields = line.trim().split('|').mapNotNull { part ->
                val index = part.indexOf('=')
                if (index <= 0) null else part.substring(0, index).trim() to part.substring(index + 1).trim()
            }.toMap()
            val uid = fields["uid"]?.toIntOrNull() ?: return@forEach
            if (fields["policy"]?.toIntOrNull() != 2) return@forEach
            uidToPackages[uid].orEmpty().forEach { packageName ->
                grants += RootGrant(
                    packageName = packageName,
                    uid = uid,
                    validUntil = fields["until"]?.toLongOrNull() ?: 0L,
                    loggingEnabled = fields["logging"] == "1",
                    notificationEnabled = fields["notification"] == "1"
                )
            }
        }
        return grants.distinctBy { it.packageName }.sortedBy { it.packageName.lowercase() }
    }

    /** Keeps cleanup constrained to the two exact RootBox staging paths; arbitrary output is ignored. */
    fun parseCleanupPreview(output: String): List<CleanupTarget> = output.lineSequence()
        .mapNotNull { line ->
            val fields = line.trim().split('|')
            if (fields.size != 3 || fields[0] != "ROOTBOX_FILE") return@mapNotNull null
            val path = fields[1]
            if (path !in safeCleanupPaths) return@mapNotNull null
            val size = fields[2].toLongOrNull()?.coerceAtLeast(0L) ?: return@mapNotNull null
            CleanupTarget(path, size)
        }
        .distinctBy { it.path }
        .sortedBy { it.path }
        .toList()

    fun isSafeCleanupPath(path: String): Boolean = path in safeCleanupPaths

    fun settingsRestoreCommand(namespace: String, key: String, oldValue: String?): String? {
        if (namespace !in setOf("global", "system", "secure") || !Regex("^[A-Za-z0-9._-]+$").matches(key)) return null
        val qKey = ShellEscape.quote(key)
        return if (oldValue == null || oldValue == "null") {
            "settings delete $namespace $qKey"
        } else {
            "settings put $namespace $qKey ${ShellEscape.quote(oldValue)}"
        }
    }

    fun rollbackDeadline(nowMs: Long, risky: Boolean): Long = if (risky) nowMs + RISK_ROLLBACK_WINDOW_MS else 0L

    const val RISK_ROLLBACK_WINDOW_MS: Long = 30_000L
}

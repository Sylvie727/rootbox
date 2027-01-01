package dev.rootbox.app.features.modules

data class RootModule(
    val id: String,
    val name: String,
    val version: String,
    val versionCode: String,
    val author: String,
    val description: String,
    val isDisabled: Boolean,
    val isPendingRemove: Boolean,
    val isPendingUpdate: Boolean,
    val skipMount: Boolean,
    val modulePath: String
)

data class HostsEntry(
    val ip: String,
    val host: String,
    val comment: String = ""
) {
    val isBlocking: Boolean get() = ip == "0.0.0.0" || ip == "127.0.0.1"
}

data class HostsStatus(
    val activePath: String = "/system/etc/hosts",
    val isSystemless: Boolean = false,
    val systemlessAvailable: Boolean = false,
    val totalLines: Int = 0,
    val blockedCount: Int = 0,
    val customEntriesCount: Int = 0,
    val hasBackup: Boolean = false,
    val entries: List<HostsEntry> = emptyList()
)

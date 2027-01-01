package dev.rootbox.app.features.apps

enum class AppRiskLevel(val label: String) {
    SAFE_OPTIONAL("Optional"),
    STANDARD("Standard"),
    CAUTION("Caution"),
    CRITICAL("Protected")
}

enum class AppFilter(val label: String) {
    ALL("All"),
    USER("User"),
    SYSTEM("System"),
    FROZEN("Frozen"),
    UNINSTALLED("Uninstalled")
}

data class ManagedApp(
    val packageName: String,
    val label: String,
    val apkPath: String,
    val isSystem: Boolean,
    val isDisabled: Boolean,
    val isUninstalledForUser0: Boolean,
    val riskLevel: AppRiskLevel,
    val riskReason: String = ""
) {
    val labelLower: String = label.lowercase()
    val packageLower: String = packageName.lowercase()
}

data class AppActionLog(
    val packageName: String,
    val appLabel: String,
    val actionType: String, // FREEZE, UNFREEZE, UNINSTALL, RESTORE
    val timestampMs: Long = System.currentTimeMillis()
)

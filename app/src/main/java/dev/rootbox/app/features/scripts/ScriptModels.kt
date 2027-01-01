package dev.rootbox.app.features.scripts

data class SavedScript(
    val id: String,
    val name: String,
    val description: String,
    val content: String,
    val tag: String = "Utility",
    val requireConfirm: Boolean = false,
    val isBuiltIn: Boolean = false
)

data class ScriptRunRecord(
    val scriptName: String,
    val commandPreview: String,
    val exitCode: Int,
    val durationMs: Long,
    val outputSnippet: String,
    val fullOutput: String,
    val usedSu: String,
    val timestampMs: Long = System.currentTimeMillis()
)

data class SystemTweakState(
    val windowAnimScale: String = "1.0",
    val transitionAnimScale: String = "1.0",
    val animatorDurationScale: String = "1.0",
    val displayDensity: String = "",
    val overrideDensity: String = "",
    val displaySize: String = "",
    val overrideSize: String = "",
    val adbTcpPort: String = "-1",
    val wifiIp: String = "",
    val showTouches: Boolean = false,
    val stayOnCharging: Boolean = false,
    val selinuxMode: String = "Unknown"
)

data class SystemProperty(
    val key: String,
    val value: String
)

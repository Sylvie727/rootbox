package dev.rootbox.app.ui

import android.app.Application
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import dev.rootbox.app.core.BackupStore
import dev.rootbox.app.core.FileUtils
import dev.rootbox.app.core.PowerAction
import dev.rootbox.app.core.RootEnvironment
import dev.rootbox.app.core.RootShell
import dev.rootbox.app.core.SuConfig
import dev.rootbox.app.features.apps.AppActionLog
import dev.rootbox.app.features.apps.AppFilter
import dev.rootbox.app.features.apps.AppManagerRepository
import dev.rootbox.app.features.apps.ManagedApp
import dev.rootbox.app.features.customization.bootanim.BootAnimEnvironmentState
import dev.rootbox.app.features.customization.bootanim.BootAnimConvertOptions
import dev.rootbox.app.features.customization.bootanim.BootAnimImportResult
import dev.rootbox.app.features.customization.bootanim.BootAnimMediaConverter
import dev.rootbox.app.features.customization.bootanim.BootAnimModuleManager
import dev.rootbox.app.features.customization.bootanim.BootAnimSourceKind
import dev.rootbox.app.features.customization.bootanim.BootAnimStore
import dev.rootbox.app.features.customization.bootanim.ImportedBootAnim
import dev.rootbox.app.features.customization.bootanim.MediaProbeInfo
import dev.rootbox.app.features.customization.fonts.CustomApplyResult
import dev.rootbox.app.features.customization.fonts.FontApplyConfig
import dev.rootbox.app.features.customization.fonts.FontEnvironmentState
import dev.rootbox.app.features.customization.fonts.FontImportResult
import dev.rootbox.app.features.customization.fonts.FontLibraryStore
import dev.rootbox.app.features.customization.fonts.FontModuleManager
import dev.rootbox.app.features.customization.fonts.FontSlot
import dev.rootbox.app.features.customization.fonts.FontTargetPlanner
import dev.rootbox.app.features.customization.fonts.ImportedFont
import dev.rootbox.app.features.files.ClipboardMode
import dev.rootbox.app.features.files.FileClipboard
import dev.rootbox.app.features.files.FileDetails
import dev.rootbox.app.features.files.FileDirectoryState
import dev.rootbox.app.features.files.FileExplorerParsers
import dev.rootbox.app.features.files.FileExplorerRepository
import dev.rootbox.app.features.files.RootFileEntry
import dev.rootbox.app.features.files.TextFileBuffer
import dev.rootbox.app.features.modules.HostsStatus
import dev.rootbox.app.features.modules.ModuleParsers
import dev.rootbox.app.features.modules.ModuleRepository
import dev.rootbox.app.features.modules.RootModule
import dev.rootbox.app.features.monitor.LogEntry
import dev.rootbox.app.features.monitor.LogLevel
import dev.rootbox.app.features.monitor.LogSource
import dev.rootbox.app.features.monitor.MonitorRepository
import dev.rootbox.app.features.monitor.SystemSnapshot
import dev.rootbox.app.features.scripts.SavedScript
import dev.rootbox.app.features.scripts.ScriptRepository
import dev.rootbox.app.features.scripts.ScriptRunRecord
import dev.rootbox.app.features.scripts.SystemProperty
import dev.rootbox.app.features.scripts.SystemTweakState
import dev.rootbox.app.features.tweaks.DeviceConfigEntry
import dev.rootbox.app.features.tweaks.SettingEntry
import dev.rootbox.app.features.tweaks.SettingsNamespace
import dev.rootbox.app.features.tweaks.SpoofBatteryStatus
import dev.rootbox.app.features.tweaks.SpoofPowerSource
import dev.rootbox.app.features.tweaks.ThermalOverrideLevel
import dev.rootbox.app.features.tweaks.UniversalSettingsState
import dev.rootbox.app.features.tweaks.UniversalTweaksRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.util.UUID
import java.util.concurrent.atomic.AtomicBoolean

enum class RootBoxTab(val label: String) {
    HOME("Home"),
    MONITOR("Monitor"),
    FILES("Files"),
    CUSTOM("Custom"),
    TOOLS("Tools")
}

enum class CustomSubTab(val label: String) {
    FONTS("Fonts"),
    BOOT_ANIM("Boot Anim"),
    DISPLAY("Display")
}

enum class ToolsSubTab(val label: String) {
    TWEAKS("Tweaks"),
    APPS("Apps"),
    MODULES("Modules")
}

data class RootBoxUiState(
    val selectedTab: RootBoxTab = RootBoxTab.HOME,
    val customSubTab: CustomSubTab = CustomSubTab.FONTS,
    val toolsSubTab: ToolsSubTab = ToolsSubTab.TWEAKS,
    val isRefreshingRoot: Boolean = false,
    val hasCompletedInitialProbe: Boolean = false,
    val environment: RootEnvironment = RootEnvironment(),
    val suConfig: SuConfig = SuConfig(),
    val pendingReboot: Boolean = false,
    val snackbarMessage: String? = null,
    val busyActionLabel: String? = null,

    // Monitor
    val snapshot: SystemSnapshot = SystemSnapshot(),
    val selectedThermalZone: String? = null,
    val monitorRefreshIntervalSec: Int = 2,
    val logSource: LogSource = LogSource.MAIN,
    val logMinLevel: LogLevel = LogLevel.VERBOSE,
    val logSearch: String = "",
    val logs: List<LogEntry> = emptyList(),
    val isLoadingLogs: Boolean = false,

    // Scripts & Tweaks
    val scripts: List<SavedScript> = emptyList(),
    val scriptHistory: List<ScriptRunRecord> = emptyList(),
    val lastScriptResult: ScriptRunRecord? = null,
    val isRunningScript: Boolean = false,
    val tweakState: SystemTweakState = SystemTweakState(),
    val universalSettings: UniversalSettingsState = UniversalSettingsState(),
    val hiddenValuesMap: Map<String, String> = emptyMap(),
    val deviceConfigNamespace: String = "activity_manager",
    val deviceConfigEntries: List<DeviceConfigEntry> = emptyList(),
    val isLoadingDeviceConfig: Boolean = false,
    val settingsNamespace: SettingsNamespace = SettingsNamespace.GLOBAL,
    val settingsEntries: List<SettingEntry> = emptyList(),
    val isLoadingSettings: Boolean = false,
    val properties: List<SystemProperty> = emptyList(),
    val isLoadingProperties: Boolean = false,

    // Apps
    val apps: List<ManagedApp> = emptyList(),
    val isLoadingApps: Boolean = false,
    val appFilter: AppFilter = AppFilter.ALL,
    val appSearch: String = "",
    val appActionLog: List<AppActionLog> = emptyList(),

    // Modules & Hosts
    val modules: List<RootModule> = emptyList(),
    val isLoadingModules: Boolean = false,
    val hostsStatus: HostsStatus = HostsStatus(),
    val isLoadingHosts: Boolean = false,
    val lastModuleInstallLog: String? = null,

    // Root File Explorer
    val fileDir: FileDirectoryState = FileDirectoryState(),
    val isLoadingFiles: Boolean = false,
    val showHiddenFiles: Boolean = true,
    val fileClipboard: FileClipboard? = null,
    val activeTextEditor: TextFileBuffer? = null,
    val activeFileDetails: FileDetails? = null,

    // Customization — Fonts (TypeRoot)
    val fontEnv: FontEnvironmentState = FontEnvironmentState(),
    val fontLibrary: List<ImportedFont> = emptyList(),
    val fontConfig: FontApplyConfig = FontApplyConfig(),

    // Customization — Boot Animation
    val bootAnimEnv: BootAnimEnvironmentState = BootAnimEnvironmentState(),
    val bootAnimLibrary: List<ImportedBootAnim> = emptyList(),
    val selectedBootAnimId: String? = null,
    val pendingBootAnimMedia: PendingBootAnimMedia? = null
)

data class PendingBootAnimMedia(
    val stagedPath: String,
    val displayName: String,
    val kind: BootAnimSourceKind,
    val probe: MediaProbeInfo,
    val switchToBootAnim: Boolean = false
)

class MainViewModel(application: Application) : AndroidViewModel(application) {
    private val store = BackupStore(application)
    private val monitorRepo = MonitorRepository()
    private val scriptRepo = ScriptRepository(store)
    private val tweaksRepo = UniversalTweaksRepository()
    private val appRepo = AppManagerRepository(application, store)
    private val moduleRepo = ModuleRepository()
    private val fileRepo = FileExplorerRepository()
    private val fontStore = FontLibraryStore(application)
    private val bootAnimStore = BootAnimStore(application)
    private var bootAnimConvertJob: Job? = null
    private val cancelBootAnimConvert = AtomicBoolean(false)
    private val isRefreshingSnapshot = AtomicBoolean(false)
    private val isRefreshingLogs = AtomicBoolean(false)
    private val isRefreshingTweaks = AtomicBoolean(false)

    @Volatile
    private var lastSnapshotAtMs: Long = 0L

    @Volatile
    private var lastTweaksAtMs: Long = 0L

    private val _state = MutableStateFlow(
        run {
            val savedFonts = fontStore.loadAll()
            val savedAnims = bootAnimStore.loadAll()
            RootBoxUiState(
                suConfig = store.loadSuConfig(),
                scripts = scriptRepo.loadScripts(),
                scriptHistory = scriptRepo.loadHistory(),
                appActionLog = appRepo.loadActionLog(),
                fontLibrary = savedFonts,
                fontConfig = FontApplyConfig(quickFontId = savedFonts.firstOrNull()?.id),
                bootAnimLibrary = savedAnims,
                selectedBootAnimId = savedAnims.firstOrNull()?.id
            )
        }
    )
    val state: StateFlow<RootBoxUiState> = _state.asStateFlow()

    init {
        RootShell.updateConfig(store.loadSuConfig())
        refreshEnvironment()
    }

    fun selectTab(tab: RootBoxTab) {
        if (_state.value.selectedTab != tab) {
            _state.update { it.copy(selectedTab = tab) }
        }
        val env = _state.value.environment
        if (!env.hasRoot) return
        val now = System.currentTimeMillis()
        when (tab) {
            RootBoxTab.HOME -> {
                if (now - lastSnapshotAtMs > 3_000L) refreshMonitorSnapshot()
                if (now - lastTweaksAtMs > 4_000L) refreshTweaks()
            }
            RootBoxTab.MONITOR -> if (now - lastSnapshotAtMs > 2_000L) refreshMonitorSnapshot()
            RootBoxTab.FILES -> {
                if (_state.value.fileDir.entries.isEmpty() && _state.value.fileDir.errorMessage == null) {
                    browseDirectory(_state.value.fileDir.currentPath)
                }
            }
            RootBoxTab.CUSTOM -> {
                when (_state.value.customSubTab) {
                    CustomSubTab.FONTS -> if (!_state.value.fontEnv.isProbed) refreshFontEnvironment()
                    CustomSubTab.BOOT_ANIM -> if (!_state.value.bootAnimEnv.isProbed) refreshBootAnimEnvironment()
                    CustomSubTab.DISPLAY -> if (now - lastTweaksAtMs > 4_000L) refreshTweaks()
                }
            }
            RootBoxTab.TOOLS -> {
                hydrateToolsSubTab(_state.value.toolsSubTab, now)
            }
        }
    }

    fun selectCustomSubTab(subTab: CustomSubTab) {
        _state.update { it.copy(customSubTab = subTab) }
        if (!_state.value.environment.hasRoot) return
        when (subTab) {
            CustomSubTab.FONTS -> if (!_state.value.fontEnv.isProbed) refreshFontEnvironment()
            CustomSubTab.BOOT_ANIM -> if (!_state.value.bootAnimEnv.isProbed) refreshBootAnimEnvironment()
            CustomSubTab.DISPLAY -> if (System.currentTimeMillis() - lastTweaksAtMs > 4_000L) refreshTweaks()
        }
    }

    fun selectToolsSubTab(subTab: ToolsSubTab) {
        _state.update { it.copy(toolsSubTab = subTab) }
        if (!_state.value.environment.hasRoot) return
        hydrateToolsSubTab(subTab, System.currentTimeMillis())
    }

    fun jumpToCustom(subTab: CustomSubTab) {
        _state.update { it.copy(selectedTab = RootBoxTab.CUSTOM, customSubTab = subTab) }
        selectCustomSubTab(subTab)
    }

    fun jumpToTools(subTab: ToolsSubTab) {
        _state.update { it.copy(selectedTab = RootBoxTab.TOOLS, toolsSubTab = subTab) }
        selectToolsSubTab(subTab)
    }

    private fun hydrateToolsSubTab(subTab: ToolsSubTab, now: Long) {
        when (subTab) {
            ToolsSubTab.TWEAKS -> {
                if (now - lastTweaksAtMs > 4_000L) refreshTweaks()
                if (_state.value.settingsEntries.isEmpty()) loadSettingsList(_state.value.settingsNamespace)
                if (_state.value.properties.isEmpty()) loadSystemProperties()
            }
            ToolsSubTab.APPS -> if (_state.value.apps.isEmpty()) refreshApps()
            ToolsSubTab.MODULES -> {
                if (_state.value.modules.isEmpty()) refreshModules()
                if (_state.value.hostsStatus.totalLines == 0) refreshHosts()
            }
        }
    }

    fun clearSnackbar() {
        _state.update { it.copy(snackbarMessage = null) }
    }

    private fun postMessage(msg: String) {
        _state.update { it.copy(snackbarMessage = msg) }
    }

    fun refreshEnvironment() {
        viewModelScope.launch {
            _state.update { it.copy(isRefreshingRoot = true) }
            val env = RootShell.detectEnvironment()
            _state.update {
                it.copy(
                    environment = env,
                    isRefreshingRoot = false,
                    hasCompletedInitialProbe = true
                )
            }
            if (env.hasRoot) {
                // Run initial hydration sequentially on the persistent su session to prevent
                // lock contention and startup jank.
                if (isRefreshingSnapshot.compareAndSet(false, true)) {
                    try {
                        val snap = monitorRepo.collectSnapshot()
                        lastSnapshotAtMs = System.currentTimeMillis()
                        _state.update { it.copy(snapshot = snap) }
                    } finally {
                        isRefreshingSnapshot.set(false)
                    }
                }
                loadTweaksInternal()
                val status = moduleRepo.loadHostsStatus()
                _state.update { it.copy(hostsStatus = status, isLoadingHosts = false) }
            }
        }
    }

    fun updateSuConfig(config: SuConfig) {
        store.saveSuConfig(config)
        RootShell.updateConfig(config)
        tweaksRepo.clearCapabilityCache()
        _state.update { it.copy(suConfig = config) }
        refreshEnvironment()
        postMessage("Updated su configuration and re-probed root.")
    }

    fun executePowerAction(action: PowerAction) {
        viewModelScope.launch {
            _state.update { it.copy(busyActionLabel = action.label) }
            val res = RootShell.runAsync(action.command, timeoutSeconds = 10)
            _state.update { it.copy(busyActionLabel = null, pendingReboot = if (res.isSuccess) false else it.pendingReboot) }
            if (res.isSuccess) {
                postMessage("${action.label} triggered.")
            } else {
                postMessage("${action.label} failed: ${res.stderr.ifBlank { "Exit ${res.exitCode}" }}")
            }
        }
    }

    // --- Monitor & Logcat ---

    fun refreshMonitorSnapshot() {
        if (!_state.value.environment.hasRoot) return
        if (!isRefreshingSnapshot.compareAndSet(false, true)) return
        viewModelScope.launch {
            try {
                val snap = monitorRepo.collectSnapshot()
                lastSnapshotAtMs = System.currentTimeMillis()
                _state.update { it.copy(snapshot = snap) }
            } finally {
                isRefreshingSnapshot.set(false)
            }
        }
    }

    fun setMonitorInterval(seconds: Int) {
        _state.update { it.copy(monitorRefreshIntervalSec = seconds) }
    }

    fun selectThermalZone(name: String?) {
        _state.update { it.copy(selectedThermalZone = name) }
    }

    fun setCpuGovernor(governor: String) {
        viewModelScope.launch {
            val res = monitorRepo.setCpuGovernor(governor)
            postMessage(if (res.isSuccess) res.stdout.ifBlank { "Set governor to $governor" } else res.stderr.ifBlank { "Failed to set governor" })
            refreshMonitorSnapshot()
        }
    }

    fun selectLogSource(source: LogSource) {
        _state.update { it.copy(logSource = source) }
        refreshLogs()
    }

    fun setLogMinLevel(level: LogLevel) {
        _state.update { it.copy(logMinLevel = level) }
    }

    fun setLogSearch(query: String) {
        _state.update { it.copy(logSearch = query) }
    }

    fun refreshLogs() {
        if (!isRefreshingLogs.compareAndSet(false, true)) return
        viewModelScope.launch {
            try {
                _state.update { it.copy(isLoadingLogs = true) }
                val source = _state.value.logSource
                monitorRepo.fetchLogs(source, lineCount = 300)
                    .onSuccess { entries -> _state.update { it.copy(logs = entries, isLoadingLogs = false) } }
                    .onFailure { err ->
                        _state.update { it.copy(isLoadingLogs = false) }
                        postMessage(err.message ?: "Failed to load logs")
                    }
            } finally {
                isRefreshingLogs.set(false)
            }
        }
    }

    fun clearLogcat() {
        viewModelScope.launch {
            val res = monitorRepo.clearLogcat()
            postMessage(if (res.isSuccess) "Logcat buffer cleared." else res.stderr.ifBlank { "Failed to clear logcat." })
            refreshLogs()
        }
    }

    fun exportLogsToUri(uri: Uri) {
        viewModelScope.launch {
            val s = _state.value
            val filtered = s.logs.filter { entry ->
                entry.level.priority >= s.logMinLevel.priority &&
                    (s.logSearch.isBlank() || entry.raw.contains(s.logSearch, ignoreCase = true))
            }
            val text = filtered.joinToString("\n") { it.raw }
            FileUtils.writeTextToUri(getApplication(), uri, text)
                .onSuccess { postMessage("Exported ${filtered.size} log lines.") }
                .onFailure { postMessage(it.message ?: "Failed to export logs.") }
        }
    }

    // --- Scripts ---

    fun runScript(name: String, content: String, timeoutSeconds: Long = 30) {
        if (content.isBlank()) {
            postMessage("Script is empty.")
            return
        }
        viewModelScope.launch {
            _state.update { it.copy(isRunningScript = true) }
            val record = scriptRepo.runScript(name, content, timeoutSeconds)
            _state.update {
                it.copy(
                    isRunningScript = false,
                    lastScriptResult = record,
                    scriptHistory = scriptRepo.loadHistory()
                )
            }
            postMessage(
                if (record.exitCode == 0) "$name finished (${record.durationMs}ms)"
                else "$name exited with code ${record.exitCode}"
            )
        }
    }

    fun saveScript(script: SavedScript) {
        val current = _state.value.scripts.toMutableList()
        val idx = current.indexOfFirst { it.id == script.id }
        if (idx >= 0) current[idx] = script else current.add(0, script)
        scriptRepo.saveScripts(current)
        _state.update { it.copy(scripts = current) }
        postMessage("Saved \"${script.name}\".")
    }

    fun deleteScript(id: String) {
        val updated = _state.value.scripts.filterNot { it.id == id }
        scriptRepo.saveScripts(updated)
        _state.update { it.copy(scripts = updated) }
        postMessage("Script deleted.")
    }

    fun clearScriptHistory() {
        scriptRepo.clearHistory()
        _state.update { it.copy(scriptHistory = emptyList()) }
        postMessage("Run history cleared.")
    }

    fun importScriptFromUri(uri: Uri) {
        viewModelScope.launch {
            val ctx = getApplication<Application>()
            val displayName = FileUtils.getDisplayName(ctx, uri).removeSuffix(".sh").ifBlank { "Imported Script" }
            FileUtils.readTextFromUri(ctx, uri)
                .onSuccess { text ->
                    val newScript = SavedScript(
                        id = UUID.randomUUID().toString(),
                        name = displayName,
                        description = "Imported from file",
                        content = text,
                        tag = "Imported",
                        requireConfirm = true
                    )
                    saveScript(newScript)
                }
                .onFailure { postMessage(it.message ?: "Failed to import script.") }
        }
    }

    fun exportScriptToUri(uri: Uri, script: SavedScript) {
        viewModelScope.launch {
            FileUtils.writeTextToUri(getApplication(), uri, script.content)
                .onSuccess { postMessage("Exported ${script.name}.sh") }
                .onFailure { postMessage(it.message ?: "Failed to export script.") }
        }
    }

    // --- Universal Tweaks & Spoofing ---

    fun refreshTweaks() {
        if (!_state.value.environment.hasRoot) return
        viewModelScope.launch {
            loadTweaksInternal()
        }
    }

    private suspend fun loadTweaksInternal() {
        if (!isRefreshingTweaks.compareAndSet(false, true)) return
        try {
            val bundle = tweaksRepo.loadTweaksBundle()
            lastTweaksAtMs = System.currentTimeMillis()
            _state.update {
                it.copy(
                    tweakState = bundle.displayState,
                    universalSettings = bundle.universalState,
                    hiddenValuesMap = bundle.hiddenValuesMap,
                    environment = it.environment.copy(
                        capabilities = it.environment.capabilities.copy(
                            selinuxMode = bundle.displayState.selinuxMode.ifBlank { it.environment.capabilities.selinuxMode }
                        )
                    )
                )
            }
        } finally {
            isRefreshingTweaks.set(false)
        }
    }

    fun selectDeviceConfigNamespace(ns: String) {
        _state.update { it.copy(deviceConfigNamespace = ns) }
        loadDeviceConfig(ns)
    }

    fun loadDeviceConfig(ns: String = _state.value.deviceConfigNamespace) {
        viewModelScope.launch {
            _state.update { it.copy(isLoadingDeviceConfig = true) }
            val list = tweaksRepo.listDeviceConfig(ns)
            _state.update { it.copy(deviceConfigEntries = list, isLoadingDeviceConfig = false) }
        }
    }

    fun updateDeviceConfigEntry(namespace: String, key: String, value: String) {
        viewModelScope.launch {
            val res = tweaksRepo.putDeviceConfig(namespace, key, value)
            postMessage(if (res.isSuccess) "Updated $namespace/$key" else res.stderr.ifBlank { "device_config write failed" })
            if (res.isSuccess) loadDeviceConfig()
        }
    }

    fun deleteDeviceConfigEntry(namespace: String, key: String) {
        viewModelScope.launch {
            val res = tweaksRepo.deleteDeviceConfig(namespace, key)
            postMessage(if (res.isSuccess) "Deleted $namespace/$key" else res.stderr.ifBlank { "device_config delete failed" })
            if (res.isSuccess) loadDeviceConfig()
        }
    }

    fun runDeviceIdleAction(action: String) = runTweak("Doze: $action") {
        tweaksRepo.runDeviceIdleAction(action)
    }

    fun setForceRotation(rotationIndex: Int?) = runTweak(
        if (rotationIndex == null) "Rotation → Auto" else "Rotation locked → ${rotationIndex * 90}°"
    ) {
        tweaksRepo.setForceRotation(rotationIndex)
    }

    fun setFixedToUserRotation(mode: String) = runTweak("Fixed-to-user-rotation → $mode") {
        tweaksRepo.setFixedToUserRotation(mode)
    }

    fun setIgnoreOrientationRequest(ignore: Boolean) = runTweak(
        if (ignore) "Ignoring app orientation locks" else "Respecting app orientation locks"
    ) {
        tweaksRepo.setIgnoreOrientationRequest(ignore)
    }

    fun setAnimationScales(scale: String) = runTweak("Animation scales → $scale") {
        scriptRepo.setAnimationScales(scale)
    }

    fun setDisplayDensity(dpi: Int?) = runTweak(if (dpi == null) "Reset display DPI" else "Set DPI → $dpi") {
        scriptRepo.setDisplayDensity(dpi)
    }

    fun setDisplaySize(size: String?) = runTweak(if (size.isNullOrBlank()) "Reset display size" else "Set size → $size") {
        scriptRepo.setDisplaySize(size)
    }

    fun setAdbOverTcp(enabled: Boolean) = runTweak(if (enabled) "ADB TCP enabled" else "ADB TCP disabled") {
        scriptRepo.setAdbOverTcp(enabled)
    }

    fun setSelinuxPermissive(permissive: Boolean) = runTweak(
        if (permissive) "SELinux → Permissive" else "SELinux → Enforcing"
    ) {
        scriptRepo.setSelinuxPermissive(permissive)
    }

    fun trimCaches() = runTweak("Cache trim finished") {
        scriptRepo.trimSystemCaches()
    }

    fun setBatterySaver(enabled: Boolean) = runTweak(if (enabled) "Battery Saver ON" else "Battery Saver OFF") {
        tweaksRepo.setBatterySaver(enabled)
    }

    fun setAirplaneMode(enabled: Boolean) = runTweak(if (enabled) "Airplane Mode ON" else "Airplane Mode OFF") {
        tweaksRepo.setAirplaneMode(enabled)
    }

    fun setWifi(enabled: Boolean) = runTweak(if (enabled) "Wi-Fi ON" else "Wi-Fi OFF") {
        tweaksRepo.setWifi(enabled)
    }

    fun setMobileData(enabled: Boolean) = runTweak(if (enabled) "Mobile Data ON" else "Mobile Data OFF") {
        tweaksRepo.setMobileData(enabled)
    }

    fun setSettingSwitch(namespace: SettingsNamespace, key: String, value: String, label: String) =
        runTweak(label) { tweaksRepo.putSetting(namespace, key, value) }

    fun applyBatterySpoof(
        level: Int? = null,
        tempCelsius: Float? = null,
        status: SpoofBatteryStatus? = null,
        powerSource: SpoofPowerSource? = null
    ) = runTweak("Battery spoof applied") {
        tweaksRepo.applyBatterySpoof(level, tempCelsius, status, powerSource)
    }

    fun resetBatterySpoof() = runTweak("Battery reset to real hardware") {
        tweaksRepo.resetBatterySpoof()
    }

    fun applyThermalOverride(level: ThermalOverrideLevel) = runTweak("Thermal status → ${level.label}") {
        tweaksRepo.applyThermalOverride(level)
    }

    fun resetThermalOverride() = runTweak("Thermal override reset") {
        tweaksRepo.resetThermalOverride()
    }

    private fun runTweak(successLabel: String, block: suspend () -> dev.rootbox.app.core.ShellResult) {
        viewModelScope.launch {
            val res = block()
            if (res.isSuccess) {
                postMessage(successLabel)
                refreshTweaks()
            } else {
                postMessage(res.stderr.ifBlank { "Action failed (exit ${res.exitCode})" })
            }
        }
    }

    // --- Settings Explorer & Props ---

    fun selectSettingsNamespace(ns: SettingsNamespace) {
        _state.update { it.copy(settingsNamespace = ns) }
        loadSettingsList(ns)
    }

    fun loadSettingsList(ns: SettingsNamespace = _state.value.settingsNamespace) {
        viewModelScope.launch {
            _state.update { it.copy(isLoadingSettings = true) }
            val list = tweaksRepo.listSettings(ns)
            _state.update { it.copy(settingsEntries = list, isLoadingSettings = false) }
        }
    }

    fun updateSettingEntry(ns: SettingsNamespace, key: String, value: String) {
        viewModelScope.launch {
            val res = tweaksRepo.putSetting(ns, key, value)
            postMessage(if (res.isSuccess) "Updated ${ns.cliName}/$key" else res.stderr.ifBlank { "Failed to write setting." })
            if (res.isSuccess) {
                loadSettingsList(ns)
                refreshTweaks()
            }
        }
    }

    fun deleteSettingEntry(ns: SettingsNamespace, key: String) {
        viewModelScope.launch {
            val res = tweaksRepo.deleteSetting(ns, key)
            postMessage(if (res.isSuccess) "Deleted ${ns.cliName}/$key" else res.stderr.ifBlank { "Failed to delete setting." })
            if (res.isSuccess) loadSettingsList(ns)
        }
    }

    fun loadSystemProperties() {
        viewModelScope.launch {
            _state.update { it.copy(isLoadingProperties = true) }
            val props = scriptRepo.fetchSystemProperties()
            _state.update { it.copy(properties = props, isLoadingProperties = false) }
        }
    }

    fun setResetprop(key: String, value: String) {
        viewModelScope.launch {
            val path = _state.value.environment.capabilities.resetpropPath
            val res = scriptRepo.setResetprop(path, key, value)
            postMessage(if (res.isSuccess) "Updated $key via resetprop" else res.stderr.ifBlank { "resetprop failed" })
            if (res.isSuccess) loadSystemProperties()
        }
    }

    // --- Apps (Freezer / Debloater) ---

    fun refreshApps() {
        viewModelScope.launch {
            _state.update { it.copy(isLoadingApps = true) }
            appRepo.loadApps()
                .onSuccess { list -> _state.update { it.copy(apps = list, isLoadingApps = false) } }
                .onFailure { err ->
                    _state.update { it.copy(isLoadingApps = false) }
                    postMessage(err.message ?: "Failed to load apps.")
                }
        }
    }

    fun setAppFilter(filter: AppFilter) = _state.update { it.copy(appFilter = filter) }
    fun setAppSearch(query: String) = _state.update { it.copy(appSearch = query) }

    fun toggleFreezeApp(app: ManagedApp) {
        viewModelScope.launch {
            val targetDisabled = !app.isDisabled
            val res = appRepo.setAppDisabled(app.packageName, targetDisabled)
            if (res.isSuccess) {
                val action = if (targetDisabled) "FREEZE" else "UNFREEZE"
                val log = appRepo.appendActionLog(AppActionLog(app.packageName, app.label, action))
                _state.update { it.copy(appActionLog = log) }
                postMessage(if (targetDisabled) "Froze ${app.label}" else "Unfroze ${app.label}")
                refreshApps()
            } else {
                postMessage(res.stderr.ifBlank { "Failed to update ${app.packageName}" })
            }
        }
    }

    fun forceStopApp(app: ManagedApp) {
        viewModelScope.launch {
            val res = appRepo.forceStop(app.packageName)
            postMessage(if (res.isSuccess) "Force stopped ${app.label}" else res.stderr.ifBlank { "Force stop failed" })
        }
    }

    fun clearAppCache(app: ManagedApp) {
        viewModelScope.launch {
            val res = appRepo.clearCache(app.packageName)
            postMessage(if (res.isSuccess) "Cleared cache for ${app.label}" else res.stderr.ifBlank { "Clear cache failed" })
        }
    }

    fun uninstallAppForUser0(app: ManagedApp) {
        viewModelScope.launch {
            val res = appRepo.uninstallForUser0(app.packageName)
            if (res.isSuccess) {
                val log = appRepo.appendActionLog(AppActionLog(app.packageName, app.label, "UNINSTALL"))
                _state.update { it.copy(appActionLog = log) }
                postMessage("Uninstalled ${app.label} for user 0 (reversible).")
                refreshApps()
            } else {
                postMessage(res.stderr.ifBlank { "Uninstall failed" })
            }
        }
    }

    fun restoreAppForUser0(pkg: String, label: String) {
        viewModelScope.launch {
            val res = appRepo.restoreForUser0(pkg)
            if (res.isSuccess) {
                val log = appRepo.appendActionLog(AppActionLog(pkg, label, "RESTORE"))
                _state.update { it.copy(appActionLog = log) }
                postMessage("Restored $label for user 0.")
                refreshApps()
            } else {
                postMessage(res.stderr.ifBlank { "Restore failed" })
            }
        }
    }

    fun exportFrozenBackup(uri: Uri) {
        viewModelScope.launch {
            val json = appRepo.exportFrozenSnapshotJson(_state.value.apps)
            FileUtils.writeTextToUri(getApplication(), uri, json)
                .onSuccess { postMessage("Exported app state backup JSON.") }
                .onFailure { postMessage(it.message ?: "Backup failed.") }
        }
    }

    fun importFrozenBackup(uri: Uri) {
        viewModelScope.launch {
            FileUtils.readTextFromUri(getApplication(), uri)
                .onSuccess { text ->
                    appRepo.parseFrozenSnapshotJson(text)
                        .onSuccess { (disabledList, _) ->
                            var ok = 0
                            disabledList.forEach { pkg ->
                                if (appRepo.setAppDisabled(pkg, true).isSuccess) ok++
                            }
                            postMessage("Re-froze $ok of ${disabledList.size} apps from backup.")
                            refreshApps()
                        }
                        .onFailure { postMessage("Invalid backup JSON.") }
                }
                .onFailure { postMessage(it.message ?: "Could not read backup file.") }
        }
    }

    // --- Modules & Hosts ---

    fun refreshModules() {
        viewModelScope.launch {
            _state.update { it.copy(isLoadingModules = true) }
            moduleRepo.listModules()
                .onSuccess { list -> _state.update { it.copy(modules = list, isLoadingModules = false) } }
                .onFailure { err ->
                    _state.update { it.copy(isLoadingModules = false) }
                    postMessage(err.message ?: "Failed to load modules.")
                }
        }
    }

    fun toggleModuleDisabled(module: RootModule) {
        viewModelScope.launch {
            val res = moduleRepo.toggleModuleDisabled(module.id, !module.isDisabled)
            if (res.isSuccess) {
                _state.update { it.copy(pendingReboot = true) }
                postMessage("${module.name} will be ${if (!module.isDisabled) "disabled" else "enabled"} after reboot.")
                refreshModules()
            } else {
                postMessage(res.stderr.ifBlank { "Module toggle failed." })
            }
        }
    }

    fun toggleModuleRemove(module: RootModule) {
        viewModelScope.launch {
            val res = moduleRepo.toggleModuleRemove(module.id, !module.isPendingRemove)
            if (res.isSuccess) {
                _state.update { it.copy(pendingReboot = true) }
                postMessage(if (!module.isPendingRemove) "${module.name} queued for removal." else "Removal cancelled for ${module.name}.")
                refreshModules()
            } else {
                postMessage(res.stderr.ifBlank { "Remove toggle failed." })
            }
        }
    }

    fun installModuleZipFromUri(uri: Uri) {
        viewModelScope.launch {
            val ctx = getApplication<Application>()
            val name = FileUtils.getDisplayName(ctx, uri)
            val staged = FileUtils.copyUriToCacheFile(ctx, uri, name)
                .getOrElse {
                    postMessage(it.message ?: "Failed to stage ZIP.")
                    return@launch
                }
            _state.update { it.copy(busyActionLabel = "Installing $name…", lastModuleInstallLog = null) }
            val backend = _state.value.environment.capabilities.moduleInstallBackend
            val res = moduleRepo.installModuleZip(staged, backend)
            staged.delete()
            _state.update {
                it.copy(
                    busyActionLabel = null,
                    lastModuleInstallLog = res.combinedOutput().ifBlank { if (res.isSuccess) "Install completed." else "Install failed." },
                    pendingReboot = if (res.isSuccess) true else it.pendingReboot
                )
            }
            postMessage(if (res.isSuccess) "Installed $name. Reboot to activate." else "Module install failed.")
            refreshModules()
        }
    }

    fun dismissModuleInstallLog() {
        _state.update { it.copy(lastModuleInstallLog = null) }
    }

    fun refreshHosts() {
        viewModelScope.launch {
            _state.update { it.copy(isLoadingHosts = true) }
            val status = moduleRepo.loadHostsStatus()
            _state.update { it.copy(hostsStatus = status, isLoadingHosts = false) }
        }
    }

    fun enableSystemlessHosts() {
        viewModelScope.launch {
            val res = moduleRepo.enableSystemlessHostsModule()
            if (res.isSuccess) {
                _state.update { it.copy(pendingReboot = true) }
                postMessage("Systemless hosts enabled.")
                refreshModules()
                refreshHosts()
            } else {
                postMessage(res.stderr.ifBlank { "Could not enable systemless hosts." })
            }
        }
    }

    fun addHostsRule(ip: String, host: String, allowDirectSystemWrite: Boolean) {
        viewModelScope.launch {
            val h = host.trim()
            val addr = ip.trim().ifBlank { "0.0.0.0" }
            if (!dev.rootbox.app.core.ShellEscape.isValidHostToken(h) || !dev.rootbox.app.core.ShellEscape.isValidHostToken(addr)) {
                postMessage("Enter a valid IP and hostname.")
                return@launch
            }
            val target = _state.value.hostsStatus.activePath
            val currentRaw = moduleRepo.readHostsRaw(target)
            val updated = ModuleParsers.appendHostsRule(currentRaw, addr, h)
            val res = moduleRepo.writeHostsContent(updated, target, allowDirectSystemWrite)
            postMessage(if (res.isSuccess) "Added $addr $h" else res.stderr.ifBlank { "Failed to update hosts." })
            if (res.isSuccess) refreshHosts()
        }
    }

    fun deleteHostsRule(host: String, allowDirectSystemWrite: Boolean) {
        viewModelScope.launch {
            val target = _state.value.hostsStatus.activePath
            val currentRaw = moduleRepo.readHostsRaw(target)
            val updated = ModuleParsers.removeHostsRule(currentRaw, host)
            val res = moduleRepo.writeHostsContent(updated, target, allowDirectSystemWrite)
            postMessage(if (res.isSuccess) "Removed $host" else res.stderr.ifBlank { "Failed to remove rule." })
            if (res.isSuccess) refreshHosts()
        }
    }

    fun importHostsFromUri(uri: Uri, allowDirectSystemWrite: Boolean) {
        viewModelScope.launch {
            FileUtils.readTextFromUri(getApplication(), uri, maxBytes = 8 * 1024 * 1024)
                .onSuccess { text ->
                    val target = _state.value.hostsStatus.activePath
                    val res = moduleRepo.writeHostsContent(text, target, allowDirectSystemWrite)
                    postMessage(if (res.isSuccess) "Imported hosts file." else res.stderr.ifBlank { "Import failed." })
                    if (res.isSuccess) refreshHosts()
                }
                .onFailure { postMessage(it.message ?: "Failed to read hosts file.") }
        }
    }

    fun exportHostsToUri(uri: Uri) {
        viewModelScope.launch {
            val raw = moduleRepo.readHostsRaw(_state.value.hostsStatus.activePath)
            FileUtils.writeTextToUri(getApplication(), uri, raw)
                .onSuccess { postMessage("Exported current hosts file.") }
                .onFailure { postMessage(it.message ?: "Export failed.") }
        }
    }

    fun restoreHostsBackup(allowDirectSystemWrite: Boolean) {
        viewModelScope.launch {
            val res = moduleRepo.restoreHostsBackup(_state.value.hostsStatus.activePath, allowDirectSystemWrite)
            postMessage(if (res.isSuccess) "Restored original hosts backup." else res.stderr.ifBlank { "Restore failed." })
            if (res.isSuccess) refreshHosts()
        }
    }

    // --- Root File Explorer ---

    fun browseDirectory(path: String) {
        val normalized = FileExplorerParsers.normalizePath(path)
        viewModelScope.launch {
            _state.update { it.copy(isLoadingFiles = true) }
            val dirState = fileRepo.listDirectory(normalized)
            _state.update { it.copy(fileDir = dirState, isLoadingFiles = false) }
        }
    }

    fun toggleShowHiddenFiles() {
        _state.update { it.copy(showHiddenFiles = !it.showHiddenFiles) }
    }

    fun openFileOrSymlink(entry: RootFileEntry) {
        viewModelScope.launch {
            val details = fileRepo.loadDetails(entry, computeSha256 = false)
            val targetPath = details.realPath.ifBlank { entry.symlinkTarget ?: entry.fullPath }
            val check = RootShell.run("[ -d ${dev.rootbox.app.core.ShellEscape.quote(targetPath)} ] && echo DIR || echo FILE", timeoutSeconds = 8)
            if (check.stdout.trim() == "DIR") {
                browseDirectory(targetPath)
            } else {
                openTextEditor(entry.copy(fullPath = targetPath))
            }
        }
    }

    fun openTextEditor(entry: RootFileEntry) {
        viewModelScope.launch {
            _state.update { it.copy(busyActionLabel = "Opening ${entry.name}…") }
            val res = fileRepo.readTextFile(entry)
            _state.update { it.copy(busyActionLabel = null) }
            res.onSuccess { buf -> _state.update { it.copy(activeTextEditor = buf) } }
                .onFailure { err -> postMessage(err.message ?: "Could not open file.") }
        }
    }

    fun closeTextEditor() {
        _state.update { it.copy(activeTextEditor = null) }
    }

    fun saveTextEditor(buffer: TextFileBuffer, newContent: String) {
        viewModelScope.launch {
            val ctx = getApplication<Application>()
            _state.update { it.copy(busyActionLabel = "Saving ${buffer.name}…") }
            val res = fileRepo.writeTextFile(ctx.cacheDir, buffer.path, newContent, buffer.originalModeOctal)
            _state.update { it.copy(busyActionLabel = null) }
            if (res.isSuccess) {
                _state.update { it.copy(activeTextEditor = null) }
                postMessage("Saved ${buffer.name}")
                browseDirectory(_state.value.fileDir.currentPath)
            } else {
                postMessage(res.stderr.ifBlank { "Save failed (exit ${res.exitCode})." })
            }
        }
    }

    fun openFileDetails(entry: RootFileEntry, computeSha256: Boolean) {
        viewModelScope.launch {
            _state.update { it.copy(busyActionLabel = "Inspecting ${entry.name}…") }
            val details = fileRepo.loadDetails(entry, computeSha256 = computeSha256)
            _state.update { it.copy(busyActionLabel = null, activeFileDetails = details) }
        }
    }

    fun closeFileDetails() {
        _state.update { it.copy(activeFileDetails = null) }
    }

    fun createFolderInCurrentDir(name: String) {
        val dir = _state.value.fileDir.currentPath
        viewModelScope.launch {
            val res = fileRepo.createDirectory(dir, name)
            postMessage(if (res.isSuccess) "Created folder $name" else res.stderr.ifBlank { "Could not create folder." })
            if (res.isSuccess) browseDirectory(dir)
        }
    }

    fun createFileInCurrentDir(name: String) {
        val dir = _state.value.fileDir.currentPath
        viewModelScope.launch {
            val res = fileRepo.createFile(dir, name)
            postMessage(if (res.isSuccess) "Created file $name" else res.stderr.ifBlank { "Could not create file." })
            if (res.isSuccess) browseDirectory(dir)
        }
    }

    fun renameRootEntry(entry: RootFileEntry, newName: String) {
        val dir = _state.value.fileDir.currentPath
        viewModelScope.launch {
            val res = fileRepo.rename(entry.fullPath, newName)
            postMessage(if (res.isSuccess) "Renamed to $newName" else res.stderr.ifBlank { "Rename failed." })
            if (res.isSuccess) browseDirectory(dir)
        }
    }

    fun deleteRootEntry(entry: RootFileEntry) {
        val dir = _state.value.fileDir.currentPath
        viewModelScope.launch {
            val res = fileRepo.delete(entry.fullPath)
            postMessage(if (res.isSuccess) "Deleted ${entry.name}" else res.stderr.ifBlank { "Delete failed." })
            if (res.isSuccess) browseDirectory(dir)
        }
    }

    fun setFileClipboard(entry: RootFileEntry, mode: ClipboardMode) {
        _state.update {
            it.copy(
                fileClipboard = FileClipboard(
                    sourcePath = entry.fullPath,
                    sourceName = entry.name,
                    isDirectory = entry.isDirectory,
                    mode = mode
                )
            )
        }
        postMessage(if (mode == ClipboardMode.COPY) "Copied ${entry.name}" else "Cut ${entry.name}")
    }

    fun clearFileClipboard() {
        _state.update { it.copy(fileClipboard = null) }
    }

    fun pasteFileClipboard() {
        val clip = _state.value.fileClipboard ?: return
        val dir = _state.value.fileDir.currentPath
        viewModelScope.launch {
            _state.update { it.copy(busyActionLabel = "${if (clip.mode == ClipboardMode.COPY) "Copying" else "Moving"} ${clip.sourceName}…") }
            val res = fileRepo.paste(clip, dir)
            _state.update { it.copy(busyActionLabel = null) }
            if (res.isSuccess) {
                if (clip.mode == ClipboardMode.MOVE) _state.update { it.copy(fileClipboard = null) }
                postMessage("${if (clip.mode == ClipboardMode.COPY) "Copied" else "Moved"} ${clip.sourceName}")
                browseDirectory(dir)
            } else {
                postMessage(res.stderr.ifBlank { "Paste failed." })
            }
        }
    }

    fun chmodRootEntry(entry: RootFileEntry, octal: String, recursive: Boolean) {
        val dir = _state.value.fileDir.currentPath
        viewModelScope.launch {
            val res = fileRepo.chmod(entry.fullPath, octal, recursive)
            postMessage(if (res.isSuccess) "chmod $octal ${entry.name}" else res.stderr.ifBlank { "chmod failed." })
            if (res.isSuccess) browseDirectory(dir)
        }
    }

    fun chownRootEntry(entry: RootFileEntry, ownerGroup: String, recursive: Boolean) {
        val dir = _state.value.fileDir.currentPath
        viewModelScope.launch {
            val res = fileRepo.chown(entry.fullPath, ownerGroup, recursive)
            postMessage(if (res.isSuccess) "chown $ownerGroup ${entry.name}" else res.stderr.ifBlank { "chown failed." })
            if (res.isSuccess) browseDirectory(dir)
        }
    }

    fun importFileIntoCurrentDir(uri: Uri) {
        val dir = _state.value.fileDir.currentPath
        viewModelScope.launch {
            val ctx = getApplication<Application>()
            val name = FileUtils.getDisplayName(ctx, uri)
            _state.update { it.copy(busyActionLabel = "Importing $name…") }
            val staged = FileUtils.copyUriToCacheFile(ctx, uri, name)
                .getOrElse {
                    _state.update { s -> s.copy(busyActionLabel = null) }
                    postMessage(it.message ?: "Could not read selected file.")
                    return@launch
                }
            val res = fileRepo.importLocalFile(staged, dir, name)
            staged.delete()
            _state.update { it.copy(busyActionLabel = null) }
            postMessage(if (res.isSuccess) "Imported $name" else res.stderr.ifBlank { "Import failed." })
            if (res.isSuccess) browseDirectory(dir)
        }
    }

    fun exportRootFileToUri(entry: RootFileEntry, uri: Uri) {
        viewModelScope.launch {
            val ctx = getApplication<Application>()
            _state.update { it.copy(busyActionLabel = "Exporting ${entry.name}…") }
            val staged = fileRepo.copyToCacheForExport(entry.fullPath, ctx.cacheDir, entry.name)
            val copyOutcome = staged.mapCatching { file ->
                try {
                    ctx.contentResolver.openOutputStream(uri, "w")?.use { out ->
                        file.inputStream().use { input -> input.copyTo(out) }
                    } ?: throw IllegalStateException("Could not open export destination.")
                } finally {
                    file.delete()
                }
            }
            _state.update { it.copy(busyActionLabel = null) }
            copyOutcome
                .onSuccess { postMessage("Exported ${entry.name}") }
                .onFailure { postMessage(it.message ?: "Export failed.") }
        }
    }

    fun remountCurrentMount(readWrite: Boolean) {
        val mp = _state.value.fileDir.mountPoint
        if (mp.isBlank()) return
        val dir = _state.value.fileDir.currentPath
        viewModelScope.launch {
            val res = fileRepo.remountReadWrite(mp, readWrite)
            postMessage(
                if (res.isSuccess) "Remounted $mp as ${if (readWrite) "RW" else "RO"}"
                else "Remount failed: ${res.stderr.ifBlank { "Partition may be read-only (EROFS/dm-verity)." }}"
            )
            browseDirectory(dir)
        }
    }

    // --- Customization: Fonts (TypeRoot) ---

    fun refreshFontEnvironment() {
        if (!_state.value.environment.hasRoot) return
        viewModelScope.launch {
            val envState = FontModuleManager.probeState()
            _state.update { it.copy(fontEnv = envState) }
        }
    }

    fun importFontFromUri(uri: Uri) {
        viewModelScope.launch {
            _state.update { it.copy(busyActionLabel = "Validating font…") }
            val result = withContext(Dispatchers.IO) { fontStore.importFromUri(uri) }
            handleFontImportResult(result)
        }
    }

    fun importFontFromRootPath(entry: RootFileEntry) {
        viewModelScope.launch {
            val ctx = getApplication<Application>()
            _state.update { it.copy(busyActionLabel = "Importing ${entry.name}…") }
            val staged = fileRepo.copyToCacheForExport(entry.fullPath, ctx.cacheDir, entry.name)
            val result = staged.fold(
                onSuccess = { file ->
                    try {
                        withContext(Dispatchers.IO) { fontStore.importFromFile(file, entry.name) }
                    } finally {
                        file.delete()
                    }
                },
                onFailure = { FontImportResult.Failure(it.message ?: "Could not read font file.") }
            )
            handleFontImportResult(result, switchToFonts = true)
        }
    }

    private fun handleFontImportResult(result: FontImportResult, switchToFonts: Boolean = false) {
        val updated = fontStore.loadAll()
        _state.update { s ->
            val newQuick = when (result) {
                is FontImportResult.Success -> result.font.id
                is FontImportResult.Failure -> s.fontConfig.quickFontId
            }
            s.copy(
                busyActionLabel = null,
                fontLibrary = updated,
                fontConfig = s.fontConfig.copy(quickFontId = newQuick ?: updated.firstOrNull()?.id),
                selectedTab = if (switchToFonts && result is FontImportResult.Success) RootBoxTab.CUSTOM else s.selectedTab,
                customSubTab = if (switchToFonts && result is FontImportResult.Success) CustomSubTab.FONTS else s.customSubTab
            )
        }
        when (result) {
            is FontImportResult.Success -> {
                if (switchToFonts && !_state.value.fontEnv.isProbed) refreshFontEnvironment()
                postMessage(if (result.alreadyExisted) "${result.font.displayName} is already in your library." else "Imported ${result.font.displayName}")
            }
            is FontImportResult.Failure -> postMessage(result.message)
        }
    }

    fun selectQuickFont(fontId: String) {
        _state.update { it.copy(fontConfig = it.fontConfig.copy(quickFontId = fontId)) }
    }

    fun setFontQuickMode(quickMode: Boolean) {
        _state.update { s ->
            val updatedSlots = if (!quickMode && s.fontConfig.slotAssignments[FontSlot.REGULAR] == null && s.fontConfig.quickFontId != null) {
                s.fontConfig.slotAssignments + (FontSlot.REGULAR to s.fontConfig.quickFontId)
            } else s.fontConfig.slotAssignments
            s.copy(fontConfig = s.fontConfig.copy(quickMode = quickMode, slotAssignments = updatedSlots))
        }
    }

    fun setFontSlotAssignment(slot: FontSlot, fontId: String?) {
        _state.update { s ->
            val map = s.fontConfig.slotAssignments.toMutableMap()
            if (fontId == null) map.remove(slot) else map[slot] = fontId
            s.copy(fontConfig = s.fontConfig.copy(slotAssignments = map))
        }
    }

    fun updateFontTargets(
        systemUi: Boolean = _state.value.fontConfig.includeSystemUi,
        oem: Boolean = _state.value.fontConfig.includeOemBrandFonts,
        mono: Boolean = _state.value.fontConfig.includeMonospace,
        clock: Boolean = _state.value.fontConfig.includeLockClock
    ) {
        _state.update {
            it.copy(
                fontConfig = it.fontConfig.copy(
                    includeSystemUi = systemUi,
                    includeOemBrandFonts = oem,
                    includeMonospace = mono,
                    includeLockClock = clock
                )
            )
        }
    }

    fun deleteFont(fontId: String) {
        val updated = fontStore.deleteFont(fontId)
        _state.update { s ->
            s.copy(
                fontLibrary = updated,
                fontConfig = s.fontConfig.copy(
                    quickFontId = if (s.fontConfig.quickFontId == fontId) updated.firstOrNull()?.id else s.fontConfig.quickFontId,
                    slotAssignments = s.fontConfig.slotAssignments.filterValues { it != fontId }
                )
            )
        }
        postMessage("Removed font from library.")
    }

    fun applyFontSystemlessly() {
        val s = _state.value
        val targets = s.fontEnv.detectedTargets.ifEmpty { FontTargetPlanner.fallbackTargets() }
        val plan = FontTargetPlanner.planReplacements(s.fontConfig, s.fontLibrary, targets)
        if (plan.isEmpty()) {
            postMessage("Import and select a font first.")
            return
        }
        val fontName = plan.first().sourceDisplayName
        val modeLabel = if (s.fontConfig.quickMode) "Quick" else "Advanced"
        viewModelScope.launch {
            _state.update { it.copy(busyActionLabel = "Installing $fontName…") }
            val res = FontModuleManager.installSystemlessly(getApplication(), s.environment, fontName, modeLabel, plan)
            _state.update { it.copy(busyActionLabel = null) }
            when (res) {
                is CustomApplyResult.Success -> {
                    _state.update { it.copy(pendingReboot = true) }
                    postMessage(res.message)
                    refreshFontEnvironment()
                }
                is CustomApplyResult.Failure -> postMessage(res.reason)
            }
        }
    }

    fun exportFontModuleZip(uri: Uri) {
        val s = _state.value
        val targets = s.fontEnv.detectedTargets.ifEmpty { FontTargetPlanner.fallbackTargets() }
        val plan = FontTargetPlanner.planReplacements(s.fontConfig, s.fontLibrary, targets)
        if (plan.isEmpty()) {
            postMessage("Import and select a font first.")
            return
        }
        val fontName = plan.first().sourceDisplayName
        viewModelScope.launch {
            _state.update { it.copy(busyActionLabel = "Exporting font module ZIP…") }
            val outcome = withContext(Dispatchers.IO) {
                runCatching {
                    getApplication<Application>().contentResolver.openOutputStream(uri, "w")?.use { out ->
                        FontModuleManager.writeModuleZip(out, fontName, plan)
                    } ?: throw IllegalStateException("Could not open ZIP destination.")
                }
            }
            _state.update { it.copy(busyActionLabel = null) }
            outcome.onSuccess { postMessage("Exported flashable font ZIP ($fontName).") }
                .onFailure { postMessage(it.message ?: "Export failed.") }
        }
    }

    fun setFontModuleEnabled(enabled: Boolean) {
        viewModelScope.launch {
            val res = FontModuleManager.setModuleEnabled(enabled)
            when (res) {
                is CustomApplyResult.Success -> {
                    _state.update { it.copy(pendingReboot = true) }
                    postMessage(res.message)
                    refreshFontEnvironment()
                }
                is CustomApplyResult.Failure -> postMessage(res.reason)
            }
        }
    }

    fun restoreStockFonts() {
        viewModelScope.launch {
            val res = FontModuleManager.restoreStockFonts()
            when (res) {
                is CustomApplyResult.Success -> {
                    _state.update { it.copy(pendingReboot = true) }
                    postMessage(res.message)
                    refreshFontEnvironment()
                }
                is CustomApplyResult.Failure -> postMessage(res.reason)
            }
        }
    }

    // --- Customization: Boot Animation ---

    fun refreshBootAnimEnvironment() {
        if (!_state.value.environment.hasRoot) return
        viewModelScope.launch {
            val envState = BootAnimModuleManager.probeState()
            _state.update { it.copy(bootAnimEnv = envState) }
        }
    }

    fun importBootAnimFromUri(uri: Uri) {
        viewModelScope.launch {
            _state.update { it.copy(busyActionLabel = "Inspecting selected file…") }
            val staged = withContext(Dispatchers.IO) { bootAnimStore.stageUriToCache(uri) }
            staged.fold(
                onSuccess = { (file, name, kind) ->
                    if (kind == BootAnimSourceKind.ZIP) {
                        _state.update { it.copy(busyActionLabel = "Validating & repacking bootanimation.zip…") }
                        val result = try {
                            withContext(Dispatchers.IO) { bootAnimStore.importFromFile(file, name) }
                        } finally {
                            file.delete()
                        }
                        handleBootAnimImportResult(result)
                    } else {
                        val probe = withContext(Dispatchers.IO) { BootAnimMediaConverter.probeMedia(file, kind) }
                        _state.update {
                            it.copy(
                                busyActionLabel = null,
                                pendingBootAnimMedia = PendingBootAnimMedia(
                                    stagedPath = file.absolutePath,
                                    displayName = name,
                                    kind = kind,
                                    probe = probe,
                                    switchToBootAnim = false
                                )
                            )
                        }
                    }
                },
                onFailure = { err ->
                    _state.update { it.copy(busyActionLabel = null) }
                    postMessage(err.message ?: "Failed to read selected file.")
                }
            )
        }
    }

    fun importBootAnimFromRootPath(entry: RootFileEntry) {
        viewModelScope.launch {
            val ctx = getApplication<Application>()
            _state.update { it.copy(busyActionLabel = "Importing ${entry.name}…") }
            val staged = fileRepo.copyToCacheForExport(entry.fullPath, ctx.cacheDir, entry.name)
            staged.fold(
                onSuccess = { file ->
                    val header = withContext(Dispatchers.IO) { bootAnimStore.readHeaderBytes(file) }
                    val kind = BootAnimMediaConverter.detectSourceKind(entry.name, null, header)
                    when (kind) {
                        BootAnimSourceKind.ZIP -> {
                            val result = try {
                                withContext(Dispatchers.IO) { bootAnimStore.importFromFile(file, entry.name) }
                            } finally {
                                file.delete()
                            }
                            handleBootAnimImportResult(result, switchToBootAnim = true)
                        }
                        BootAnimSourceKind.GIF, BootAnimSourceKind.VIDEO -> {
                            val probe = withContext(Dispatchers.IO) { BootAnimMediaConverter.probeMedia(file, kind) }
                            _state.update {
                                it.copy(
                                    busyActionLabel = null,
                                    pendingBootAnimMedia = PendingBootAnimMedia(
                                        stagedPath = file.absolutePath,
                                        displayName = entry.name,
                                        kind = kind,
                                        probe = probe,
                                        switchToBootAnim = true
                                    )
                                )
                            }
                        }
                        BootAnimSourceKind.UNSUPPORTED -> {
                            file.delete()
                            _state.update { it.copy(busyActionLabel = null) }
                            postMessage("Unsupported file type. Pick a bootanimation.zip, GIF, or MP4 video.")
                        }
                    }
                },
                onFailure = { err ->
                    _state.update { it.copy(busyActionLabel = null) }
                    postMessage(err.message ?: "Could not read selected file.")
                }
            )
        }
    }

    fun dismissPendingBootAnimMedia() {
        val pending = _state.value.pendingBootAnimMedia
        if (pending != null) {
            File(pending.stagedPath).delete()
        }
        _state.update { it.copy(pendingBootAnimMedia = null) }
    }

    fun convertAndImportBootAnim(options: BootAnimConvertOptions) {
        val pending = _state.value.pendingBootAnimMedia ?: return
        _state.update { it.copy(pendingBootAnimMedia = null, busyActionLabel = "Preparing ${pending.kind.badgeLabel} converter…") }
        cancelBootAnimConvert.set(false)
        bootAnimConvertJob?.cancel()
        bootAnimConvertJob = viewModelScope.launch {
            val ctx = getApplication<Application>()
            val srcFile = File(pending.stagedPath)
            val outZip = File(ctx.cacheDir, "bootanim_conv_${UUID.randomUUID()}.zip")
            try {
                val convertResult = withContext(Dispatchers.IO) {
                    val onProgress: (Int, Int, String) -> Unit = { _, _, label ->
                        _state.update { it.copy(busyActionLabel = label) }
                    }
                    val cancelled: () -> Boolean = { cancelBootAnimConvert.get() }
                    if (pending.kind == BootAnimSourceKind.GIF) {
                        BootAnimMediaConverter.convertGifToBootAnimZip(srcFile, outZip, options, onProgress, cancelled)
                    } else {
                        BootAnimMediaConverter.convertVideoToBootAnimZip(srcFile, outZip, options, onProgress, cancelled)
                    }
                }
                convertResult.fold(
                    onSuccess = {
                        _state.update { it.copy(busyActionLabel = "Finalizing bootanimation.zip…") }
                        val importRes = withContext(Dispatchers.IO) {
                            bootAnimStore.importConvertedZip(outZip, pending.displayName, pending.kind)
                        }
                        handleBootAnimImportResult(importRes, switchToBootAnim = pending.switchToBootAnim)
                    },
                    onFailure = { err ->
                        _state.update { it.copy(busyActionLabel = null) }
                        postMessage(err.message ?: "Failed to convert ${pending.kind.badgeLabel}.")
                    }
                )
            } finally {
                srcFile.delete()
                outZip.delete()
            }
        }
    }

    private fun handleBootAnimImportResult(result: BootAnimImportResult, switchToBootAnim: Boolean = false) {
        val updated = bootAnimStore.loadAll()
        _state.update { s ->
            val newId = when (result) {
                is BootAnimImportResult.Success -> result.item.id
                is BootAnimImportResult.Failure -> s.selectedBootAnimId
            }
            s.copy(
                busyActionLabel = null,
                bootAnimLibrary = updated,
                selectedBootAnimId = newId ?: updated.firstOrNull()?.id,
                selectedTab = if (switchToBootAnim && result is BootAnimImportResult.Success) RootBoxTab.CUSTOM else s.selectedTab,
                customSubTab = if (switchToBootAnim && result is BootAnimImportResult.Success) CustomSubTab.BOOT_ANIM else s.customSubTab
            )
        }
        when (result) {
            is BootAnimImportResult.Success -> {
                if (switchToBootAnim && !_state.value.bootAnimEnv.isProbed) refreshBootAnimEnvironment()
                val note = if (result.item.metadata.wasRepackedStored) " (repacked as STORED)" else ""
                postMessage(
                    if (result.alreadyExisted) "${result.item.displayName} is already in your library."
                    else "Imported ${result.item.displayName}$note"
                )
            }
            is BootAnimImportResult.Failure -> postMessage(result.message)
        }
    }

    fun selectBootAnim(id: String) {
        _state.update { it.copy(selectedBootAnimId = id) }
    }

    fun deleteBootAnim(id: String) {
        val updated = bootAnimStore.deleteItem(id)
        _state.update { s ->
            s.copy(
                bootAnimLibrary = updated,
                selectedBootAnimId = if (s.selectedBootAnimId == id) updated.firstOrNull()?.id else s.selectedBootAnimId
            )
        }
        postMessage("Removed boot animation from library.")
    }

    fun applyBootAnimSystemlessly(item: ImportedBootAnim) {
        val targets = _state.value.bootAnimEnv.effectiveTargets
        viewModelScope.launch {
            _state.update { it.copy(busyActionLabel = "Installing ${item.displayName}…") }
            val res = BootAnimModuleManager.installSystemlessly(getApplication(), _state.value.environment, item, targets)
            _state.update { it.copy(busyActionLabel = null) }
            when (res) {
                is CustomApplyResult.Success -> {
                    _state.update { it.copy(pendingReboot = true) }
                    postMessage(res.message)
                    refreshBootAnimEnvironment()
                }
                is CustomApplyResult.Failure -> postMessage(res.reason)
            }
        }
    }

    fun exportBootAnimModuleZip(item: ImportedBootAnim, uri: Uri) {
        val targets = _state.value.bootAnimEnv.effectiveTargets
        viewModelScope.launch {
            _state.update { it.copy(busyActionLabel = "Exporting boot animation ZIP…") }
            val outcome = withContext(Dispatchers.IO) {
                runCatching {
                    getApplication<Application>().contentResolver.openOutputStream(uri, "w")?.use { out ->
                        BootAnimModuleManager.writeModuleZip(out, item, targets)
                    } ?: throw IllegalStateException("Could not open ZIP destination.")
                }
            }
            _state.update { it.copy(busyActionLabel = null) }
            outcome.onSuccess { postMessage("Exported flashable boot animation ZIP.") }
                .onFailure { postMessage(it.message ?: "Export failed.") }
        }
    }

    fun setBootAnimModuleEnabled(enabled: Boolean) {
        viewModelScope.launch {
            val res = BootAnimModuleManager.setModuleEnabled(enabled)
            when (res) {
                is CustomApplyResult.Success -> {
                    _state.update { it.copy(pendingReboot = true) }
                    postMessage(res.message)
                    refreshBootAnimEnvironment()
                }
                is CustomApplyResult.Failure -> postMessage(res.reason)
            }
        }
    }

    fun restoreStockBootAnim() {
        viewModelScope.launch {
            val res = BootAnimModuleManager.restoreStock()
            when (res) {
                is CustomApplyResult.Success -> {
                    _state.update { it.copy(pendingReboot = true) }
                    postMessage(res.message)
                    refreshBootAnimEnvironment()
                }
                is CustomApplyResult.Failure -> postMessage(res.reason)
            }
        }
    }

    // --- Display convenience ---

    fun setDarkMode(mode: String) {
        if (mode !in setOf("yes", "no", "auto")) return
        runTweak("Dark mode → $mode") {
            RootShell.run("cmd uimode night $mode", timeoutSeconds = 8)
        }
    }
}

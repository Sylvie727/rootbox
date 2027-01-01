package dev.rootbox.app.ui.screens

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.FileUpload
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Save
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import dev.rootbox.app.features.scripts.SavedScript
import dev.rootbox.app.features.scripts.SystemProperty
import dev.rootbox.app.features.tweaks.DangerLevel
import dev.rootbox.app.features.tweaks.DangerSortOrder
import dev.rootbox.app.features.tweaks.DeviceConfigEntry
import dev.rootbox.app.features.tweaks.HiddenSettingsCatalog
import dev.rootbox.app.features.tweaks.HiddenSwitchDef
import dev.rootbox.app.features.tweaks.SettingEntry
import dev.rootbox.app.features.tweaks.SettingsNamespace
import dev.rootbox.app.features.tweaks.SpoofBatteryStatus
import dev.rootbox.app.features.tweaks.SpoofPowerSource
import dev.rootbox.app.features.tweaks.ThermalOverrideLevel
import dev.rootbox.app.features.tweaks.UniversalTweaksParsers
import dev.rootbox.app.ui.MainViewModel
import dev.rootbox.app.ui.RootBoxUiState
import dev.rootbox.app.ui.components.ConfirmActionDialog
import dev.rootbox.app.ui.components.EmptyStateCard
import dev.rootbox.app.ui.components.MonospaceOutputBox
import dev.rootbox.app.ui.components.SectionHeader
import dev.rootbox.app.ui.components.StatusPill
import java.util.Locale
import java.util.UUID

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ScriptsScreen(
    state: RootBoxUiState,
    viewModel: MainViewModel
) {
    var subTab by remember { mutableIntStateOf(0) }
    val context = LocalContext.current

    var quickCmd by remember { mutableStateOf("id && getenforce") }
    var editingScript by remember { mutableStateOf<SavedScript?>(null) }
    var pendingConfirmScript by remember { mutableStateOf<SavedScript?>(null) }
    var pendingExportScript by remember { mutableStateOf<SavedScript?>(null) }

    val importScriptLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) viewModel.importScriptFromUri(uri)
    }

    val exportScriptLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("text/x-shellscript")
    ) { uri ->
        val s = pendingExportScript
        pendingExportScript = null
        if (uri != null && s != null) viewModel.exportScriptToUri(uri, s)
    }

    if (!state.environment.hasRoot) {
        Column(modifier = Modifier.fillMaxSize().padding(16.dp)) {
            EmptyStateCard(
                title = "Root Required",
                body = "Grant root access to run shell scripts, toggle hidden Android settings, spoof battery/thermal states, and edit device_config flags.",
                icon = Icons.Rounded.Shield,
                actionLabel = "Retry Probe",
                onAction = { viewModel.refreshEnvironment() }
            )
        }
        return
    }

    Column(modifier = Modifier.fillMaxSize()) {
        TabRow(selectedTabIndex = subTab) {
            Tab(selected = subTab == 0, onClick = { subTab = 0 }, text = { Text("Scripts") })
            Tab(selected = subTab == 1, onClick = { subTab = 1 }, text = { Text("Hidden & Spoof") })
            Tab(selected = subTab == 2, onClick = { subTab = 2 }, text = { Text("Tables & Flags") })
        }

        when (subTab) {
            0 -> {
                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    item {
                        Card(modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(18.dp)) {
                            Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                Text("Quick Root Command", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                                OutlinedTextField(
                                    value = quickCmd,
                                    onValueChange = { quickCmd = it },
                                    placeholder = { Text("Enter shell command…") },
                                    textStyle = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
                                    modifier = Modifier.fillMaxWidth(),
                                    minLines = 2,
                                    maxLines = 4
                                )
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Button(
                                        onClick = { viewModel.runScript("Quick Command", quickCmd) },
                                        enabled = !state.isRunningScript && quickCmd.isNotBlank()
                                    ) {
                                        Icon(Icons.Rounded.PlayArrow, contentDescription = null, modifier = Modifier.size(18.dp))
                                        Spacer(modifier = Modifier.width(4.dp))
                                        Text(if (state.isRunningScript) "Running…" else "Run")
                                    }
                                    OutlinedButton(onClick = {
                                        editingScript = SavedScript(
                                            id = UUID.randomUUID().toString(),
                                            name = "",
                                            description = "",
                                            content = "#!/system/bin/sh\n"
                                        )
                                    }) {
                                        Icon(Icons.Rounded.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                                        Spacer(modifier = Modifier.width(4.dp))
                                        Text("New Script")
                                    }
                                    IconButton(onClick = { importScriptLauncher.launch(arrayOf("*/*")) }) {
                                        Icon(Icons.Rounded.FileUpload, contentDescription = "Import .sh")
                                    }
                                }
                            }
                        }
                    }

                    state.lastScriptResult?.let { last ->
                        item {
                            Card(modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(18.dp)) {
                                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Column(modifier = Modifier.weight(1f)) {
                                            Text("Output: ${last.scriptName}", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                                            Text(
                                                "${last.usedSu} • ${last.durationMs}ms",
                                                style = MaterialTheme.typography.labelSmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant
                                            )
                                        }
                                        StatusPill(
                                            text = "exit ${last.exitCode}",
                                            containerColor = if (last.exitCode == 0) {
                                                MaterialTheme.colorScheme.primaryContainer
                                            } else {
                                                MaterialTheme.colorScheme.errorContainer
                                            },
                                            contentColor = if (last.exitCode == 0) {
                                                MaterialTheme.colorScheme.onPrimaryContainer
                                            } else {
                                                MaterialTheme.colorScheme.onErrorContainer
                                            }
                                        )
                                        IconButton(onClick = {
                                            val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                                            cm.setPrimaryClip(ClipData.newPlainText("RootBox Output", last.fullOutput))
                                        }) {
                                            Icon(Icons.Rounded.ContentCopy, contentDescription = "Copy output")
                                        }
                                    }
                                    MonospaceOutputBox(last.fullOutput, maxHeightDp = 240)
                                }
                            }
                        }
                    }

                    item { SectionHeader("Saved Scripts", "${state.scripts.size} scripts") }

                    items(state.scripts, key = { it.id }) { script ->
                        Card(modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(16.dp)) {
                            Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(script.name, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                                        if (script.description.isNotBlank()) {
                                            Text(
                                                script.description,
                                                style = MaterialTheme.typography.bodySmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant
                                            )
                                        }
                                    }
                                    StatusPill(
                                        script.tag,
                                        MaterialTheme.colorScheme.surfaceVariant,
                                        MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Button(
                                        onClick = {
                                            if (script.requireConfirm) pendingConfirmScript = script
                                            else viewModel.runScript(script.name, script.content)
                                        },
                                        enabled = !state.isRunningScript
                                    ) {
                                        Icon(Icons.Rounded.PlayArrow, contentDescription = null, modifier = Modifier.size(16.dp))
                                        Spacer(modifier = Modifier.width(4.dp))
                                        Text("Run")
                                    }
                                    Row {
                                        IconButton(onClick = { editingScript = script }) {
                                            Icon(Icons.Rounded.Edit, contentDescription = "Edit")
                                        }
                                        IconButton(onClick = {
                                            pendingExportScript = script
                                            exportScriptLauncher.launch("${script.name.replace(' ', '_').lowercase()}.sh")
                                        }) {
                                            Icon(Icons.Rounded.Save, contentDescription = "Export")
                                        }
                                        if (!script.isBuiltIn) {
                                            IconButton(onClick = { viewModel.deleteScript(script.id) }) {
                                                Icon(Icons.Rounded.Delete, contentDescription = "Delete")
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }

                    if (state.scriptHistory.isNotEmpty()) {
                        item {
                            SectionHeader(
                                title = "Run History",
                                trailing = {
                                    TextButton(onClick = { viewModel.clearScriptHistory() }) {
                                        Text("Clear")
                                    }
                                }
                            )
                        }
                        items(
                            items = state.scriptHistory.take(10),
                            key = { "${it.timestampMs}:${it.scriptName}:${it.exitCode}" }
                        ) { rec ->
                            Card(
                                modifier = Modifier.fillMaxWidth(),
                                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f)),
                                shape = RoundedCornerShape(12.dp)
                            ) {
                                Column(modifier = Modifier.padding(10.dp)) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween
                                    ) {
                                        Text(rec.scriptName, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold)
                                        Text("exit ${rec.exitCode} • ${rec.durationMs}ms", style = MaterialTheme.typography.labelSmall)
                                    }
                                    Text(
                                        rec.outputSnippet,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 2
                                    )
                                }
                            }
                        }
                    }
                }
            }

            1 -> HiddenAndSpoofSubTab(state = state, viewModel = viewModel)
            2 -> SettingsAndPropsSubTab(state = state, viewModel = viewModel)
        }
    }

    editingScript?.let { script ->
        ScriptEditorDialog(
            initial = script,
            onSave = {
                viewModel.saveScript(it)
                editingScript = null
            },
            onDismiss = { editingScript = null }
        )
    }

    pendingConfirmScript?.let { script ->
        ConfirmActionDialog(
            title = "Run \"${script.name}\"?",
            message = "${script.description}\n\nThis script is marked for confirmation before running as root.",
            confirmLabel = "Run as root",
            onConfirm = {
                pendingConfirmScript = null
                viewModel.runScript(script.name, script.content)
            },
            onDismiss = { pendingConfirmScript = null }
        )
    }
}

@Composable
private fun dangerColors(level: DangerLevel): Pair<Color, Color> {
    return when (level) {
        DangerLevel.SAFE -> MaterialTheme.colorScheme.primaryContainer to MaterialTheme.colorScheme.onPrimaryContainer
        DangerLevel.CAUTION -> MaterialTheme.colorScheme.tertiary.copy(alpha = 0.22f) to MaterialTheme.colorScheme.onSurface
        DangerLevel.DANGER -> MaterialTheme.colorScheme.errorContainer to MaterialTheme.colorScheme.onErrorContainer
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun HiddenAndSpoofSubTab(
    state: RootBoxUiState,
    viewModel: MainViewModel
) {
    val universal = state.universalSettings
    val bat = universal.batterySpoof
    val th = universal.thermalSpoof
    val display = state.tweakState
    val hiddenMap = state.hiddenValuesMap

    var sortOrder by remember { mutableStateOf(DangerSortOrder.SAFEST_FIRST) }
    var dangerFilter by remember { mutableStateOf<DangerLevel?>(null) }
    var searchHidden by remember { mutableStateOf("") }

    var spoofLevel by remember(bat.currentLevel) {
        mutableFloatStateOf(if (bat.currentLevel in 0..100) bat.currentLevel.toFloat() else 80f)
    }
    var spoofTempC by remember(bat.currentTempC) {
        mutableFloatStateOf(if (bat.currentTempC in -10f..80f && bat.currentTempC != 0f) bat.currentTempC else 25f)
    }
    var selectedStatus by remember { mutableStateOf<SpoofBatteryStatus?>(null) }
    var selectedSource by remember { mutableStateOf<SpoofPowerSource?>(null) }
    var pendingExtremeThermal by remember { mutableStateOf<ThermalOverrideLevel?>(null) }
    var pendingDangerSwitch by remember { mutableStateOf<Pair<HiddenSwitchDef, Boolean>?>(null) }
    var dnsHostInput by remember(hiddenMap["global:private_dns_specifier"]) {
        mutableStateOf(hiddenMap["global:private_dns_specifier"].orEmpty())
    }
    var dpiInput by remember(display.overrideDensity, display.displayDensity) {
        mutableStateOf(display.overrideDensity.ifBlank { display.displayDensity })
    }
    var sizeInput by remember(display.overrideSize, display.displaySize) {
        mutableStateOf(display.overrideSize.ifBlank { display.displaySize })
    }

    val sortedSwitches = remember(sortOrder, dangerFilter, searchHidden) {
        val base = if (searchHidden.isBlank()) HiddenSettingsCatalog.SWITCHES
        else HiddenSettingsCatalog.SWITCHES.filter {
            it.title.contains(searchHidden, true) || it.key.contains(searchHidden, true) || it.note.contains(searchHidden, true)
        }
        HiddenSettingsCatalog.sortSwitches(base, sortOrder, dangerFilter)
    }

    val sortedChoices = remember(sortOrder, dangerFilter, searchHidden) {
        val base = if (searchHidden.isBlank()) HiddenSettingsCatalog.CHOICES
        else HiddenSettingsCatalog.CHOICES.filter {
            it.title.contains(searchHidden, true) || it.key.contains(searchHidden, true) || it.note.contains(searchHidden, true)
        }
        HiddenSettingsCatalog.sortChoices(base, sortOrder, dangerFilter)
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        // Danger Level Sort & Filter Bar
        item {
            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(18.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f))
            ) {
                Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    OutlinedTextField(
                        value = searchHidden,
                        onValueChange = { searchHidden = it },
                        placeholder = { Text("Search hidden settings (rotate, dns, freezer…)") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    Text("Danger Filter", style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.SemiBold)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        FilterChip(selected = dangerFilter == null, onClick = { dangerFilter = null }, label = { Text("All") })
                        DangerLevel.entries.forEach { lvl ->
                            FilterChip(
                                selected = dangerFilter == lvl,
                                onClick = { dangerFilter = if (dangerFilter == lvl) null else lvl },
                                label = { Text(lvl.label) }
                            )
                        }
                    }
                    Text("Sort Order", style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.SemiBold)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        DangerSortOrder.entries.forEach { order ->
                            FilterChip(
                                selected = sortOrder == order,
                                onClick = { sortOrder = order },
                                label = { Text(order.label) }
                            )
                        }
                    }
                }
            }
        }

        // Force Rotate Control Card
        if (dangerFilter == null || dangerFilter == DangerLevel.SAFE || dangerFilter == DangerLevel.CAUTION) {
            item {
                Card(modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(18.dp)) {
                    Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text("Force Rotate", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                            val dc = dangerColors(DangerLevel.SAFE)
                            StatusPill("Safe", dc.first, dc.second)
                        }
                        Text(
                            "Override orientation lock even inside portrait-locked apps.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            OutlinedButton(onClick = { viewModel.setForceRotation(null) }) { Text("Auto") }
                            OutlinedButton(onClick = { viewModel.setForceRotation(0) }) { Text("0°") }
                            OutlinedButton(onClick = { viewModel.setForceRotation(1) }) { Text("90°") }
                            OutlinedButton(onClick = { viewModel.setForceRotation(2) }) { Text("180°") }
                            OutlinedButton(onClick = { viewModel.setForceRotation(3) }) { Text("270°") }
                        }
                        Text("Fixed-to-user-rotation (wm)", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            listOf("default" to "Default", "enabled" to "Force User Rot", "disabled" to "App Decides").forEach { (mode, lbl) ->
                                FilterChip(selected = false, onClick = { viewModel.setFixedToUserRotation(mode) }, label = { Text(lbl) })
                            }
                        }
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            OutlinedButton(onClick = { viewModel.setIgnoreOrientationRequest(true) }) { Text("Ignore App Lock (12+)") }
                            OutlinedButton(onClick = { viewModel.setIgnoreOrientationRequest(false) }) { Text("Respect App Lock") }
                        }
                    }
                }
            }
        }

        // Battery Spoof Card
        if (dangerFilter == null || dangerFilter == DangerLevel.CAUTION) {
            item {
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(18.dp),
                    colors = if (bat.isSpoofActive) {
                        CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.tertiary.copy(alpha = 0.14f))
                    } else CardDefaults.cardColors()
                ) {
                    Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text("Battery Spoof", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                                Text(
                                    if (bat.supported) "${bat.preferredTool} • Live: ${bat.currentLevel}% / ${String.format(Locale.US, "%.1f°C", bat.currentTempC)} (${bat.currentStatus}, ${bat.currentPowerSource})"
                                    else "Not exposed by this Android build.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            if (bat.isSpoofActive) {
                                StatusPill("ACTIVE", MaterialTheme.colorScheme.tertiary, MaterialTheme.colorScheme.onTertiary)
                            } else {
                                val dc = dangerColors(DangerLevel.CAUTION)
                                StatusPill("Caution", dc.first, dc.second)
                            }
                        }

                        if (bat.supported) {
                            Column {
                                Text("Level: ${spoofLevel.toInt()}%", style = MaterialTheme.typography.labelLarge)
                                Slider(value = spoofLevel, onValueChange = { spoofLevel = it }, valueRange = 0f..100f)
                            }
                            if (bat.supportsTempSet) {
                                Column {
                                    Text(
                                        "Temperature: ${String.format(Locale.US, "%.1f°C", spoofTempC)} (raw ${UniversalTweaksParsers.celsiusToTenths(spoofTempC)})",
                                        style = MaterialTheme.typography.labelLarge
                                    )
                                    Slider(value = spoofTempC, onValueChange = { spoofTempC = it }, valueRange = 0f..65f)
                                }
                            }
                            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                SpoofBatteryStatus.entries.forEach { s ->
                                    FilterChip(
                                        selected = selectedStatus == s,
                                        onClick = { selectedStatus = if (selectedStatus == s) null else s },
                                        label = { Text(s.label) }
                                    )
                                }
                            }
                            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                SpoofPowerSource.entries.forEach { src ->
                                    FilterChip(
                                        selected = selectedSource == src,
                                        onClick = { selectedSource = if (selectedSource == src) null else src },
                                        label = { Text(src.label) }
                                    )
                                }
                            }
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                Button(onClick = {
                                    viewModel.applyBatterySpoof(
                                        level = spoofLevel.toInt(),
                                        tempCelsius = if (bat.supportsTempSet) spoofTempC else null,
                                        status = selectedStatus,
                                        powerSource = selectedSource
                                    )
                                }) { Text("Apply Spoof") }
                                OutlinedButton(onClick = { viewModel.resetBatterySpoof() }) { Text("Reset Real") }
                            }
                        }
                    }
                }
            }
        }

        // Thermal Service Status Spoof
        if (dangerFilter == null || dangerFilter == DangerLevel.DANGER || dangerFilter == DangerLevel.CAUTION) {
            item {
                Card(modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(18.dp)) {
                    Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text("Thermal Status Override", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                                Text(
                                    if (th.supported) "cmd thermalservice • Current: ${th.currentStatusLabel}"
                                    else "Not supported on this Android build (requires Android 10+ thermalservice).",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            val dc = dangerColors(if (th.overrideCode != null) DangerLevel.DANGER else DangerLevel.CAUTION)
                            StatusPill(if (th.overrideCode != null) "OVERRIDE" else "Caution/Danger", dc.first, dc.second)
                        }
                        if (th.supported) {
                            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                ThermalOverrideLevel.entries.forEach { lvl ->
                                    FilterChip(
                                        selected = th.overrideCode == lvl.code,
                                        onClick = {
                                            if (lvl.isExtreme) pendingExtremeThermal = lvl
                                            else viewModel.applyThermalOverride(lvl)
                                        },
                                        label = { Text(lvl.label) }
                                    )
                                }
                            }
                            OutlinedButton(onClick = { viewModel.resetThermalOverride() }) { Text("Reset Thermal Override") }
                        }
                    }
                }
            }
        }

        // Doze / deviceidle hidden controls
        if (dangerFilter == null || dangerFilter == DangerLevel.CAUTION) {
            item {
                Card(modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(18.dp)) {
                    Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            Text("Doze Mode (deviceidle)", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                            val dc = dangerColors(DangerLevel.CAUTION)
                            StatusPill("Caution", dc.first, dc.second)
                        }
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            listOf("force-idle" to "Force Doze", "unforce" to "Unforce", "step" to "Step", "enable" to "Enable", "disable" to "Disable").forEach { (cmd, lbl) ->
                                OutlinedButton(onClick = { viewModel.runDeviceIdleAction(cmd) }) { Text(lbl) }
                            }
                        }
                    }
                }
            }
        }

        // Danger-sorted Hidden Android Switches
        if (sortedSwitches.isNotEmpty()) {
            item {
                SectionHeader("Hidden Android Switches", "${sortedSwitches.size} toggles • Sorted: ${sortOrder.label}")
            }
            items(sortedSwitches, key = { it.id }) { sw ->
                val raw = hiddenMap["${sw.namespace.cliName}:${sw.key}"]
                val checked = raw != null && raw == sw.onValue
                val dc = dangerColors(sw.danger)
                Card(modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(14.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 10.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f).padding(end = 8.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                Text(sw.title, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
                                StatusPill(sw.danger.label, dc.first, dc.second)
                            }
                            Text(
                                "${sw.namespace.cliName}/${sw.key} • ${sw.note}",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Switch(
                            checked = checked,
                            onCheckedChange = { enable ->
                                if (sw.danger == DangerLevel.DANGER) {
                                    pendingDangerSwitch = sw to enable
                                } else {
                                    viewModel.setSettingSwitch(
                                        sw.namespace,
                                        sw.key,
                                        if (enable) sw.onValue else sw.offValue,
                                        "${sw.title} → ${if (enable) "ON" else "OFF"}"
                                    )
                                }
                            }
                        )
                    }
                }
            }
        }

        // Danger-sorted Hidden Presets / Choices
        if (sortedChoices.isNotEmpty()) {
            item {
                SectionHeader("Hidden OS Presets", "${sortedChoices.size} presets • Sorted: ${sortOrder.label}")
            }
            items(sortedChoices, key = { it.id }) { ch ->
                val currentVal = hiddenMap["${ch.namespace.cliName}:${ch.key}"].orEmpty()
                val dc = dangerColors(ch.danger)
                Card(modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(16.dp)) {
                    Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(ch.title, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                            StatusPill(ch.danger.label, dc.first, dc.second)
                        }
                        Text(
                            "${ch.namespace.cliName}/${ch.key} • ${ch.note}",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            ch.choices.forEach { (value, label) ->
                                FilterChip(
                                    selected = currentVal == value,
                                    onClick = { viewModel.setSettingSwitch(ch.namespace, ch.key, value, "${ch.title} → $label") },
                                    label = { Text(label) }
                                )
                            }
                        }
                        if (ch.id == "private_dns_mode") {
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                                OutlinedTextField(
                                    value = dnsHostInput,
                                    onValueChange = { dnsHostInput = it },
                                    label = { Text("DNS hostname") },
                                    placeholder = { Text("dns.adguard-dns.com") },
                                    singleLine = true,
                                    modifier = Modifier.weight(1f)
                                )
                                Button(onClick = {
                                    viewModel.setSettingSwitch(SettingsNamespace.GLOBAL, "private_dns_specifier", dnsHostInput.trim(), "DNS host → ${dnsHostInput.trim()}")
                                    viewModel.setSettingSwitch(SettingsNamespace.GLOBAL, "private_dns_mode", "hostname", "Private DNS → Custom Host")
                                }) { Text("Set") }
                            }
                        }
                    }
                }
            }
        }

        // System Display Parameters
        item { SectionHeader("Display & Timing Parameters") }
        item {
            Card(modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(18.dp)) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Column {
                        Text("Font Scale (current: ${universal.fontScale}x)", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            listOf("0.85", "0.95", "1.0", "1.15", "1.30").forEach { scale ->
                                FilterChip(
                                    selected = universal.fontScale == scale,
                                    onClick = { viewModel.setSettingSwitch(SettingsNamespace.SYSTEM, "font_scale", scale, "Font scale → ${scale}x") },
                                    label = { Text("${scale}x") }
                                )
                            }
                        }
                    }

                    Column {
                        Text(
                            "Screen Timeout (current: ${UniversalTweaksParsers.formatTimeoutLabel(universal.screenTimeoutMs)})",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold
                        )
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            listOf(15_000L to "15s", 30_000L to "30s", 60_000L to "1m", 120_000L to "2m", 300_000L to "5m", 600_000L to "10m", 1_800_000L to "30m").forEach { (ms, label) ->
                                FilterChip(
                                    selected = universal.screenTimeoutMs == ms,
                                    onClick = { viewModel.setSettingSwitch(SettingsNamespace.SYSTEM, "screen_off_timeout", ms.toString(), "Screen timeout → $label") },
                                    label = { Text(label) }
                                )
                            }
                        }
                    }

                    Column {
                        Text("Animation Scales (current: ${display.windowAnimScale}x)", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            listOf("0.0" to "Off", "0.25" to "0.25x", "0.5" to "0.5x", "1.0" to "1x", "1.5" to "1.5x", "2.0" to "2x").forEach { (v, lbl) ->
                                FilterChip(
                                    selected = display.windowAnimScale == v || (v == "0.0" && display.windowAnimScale == "0"),
                                    onClick = { viewModel.setAnimationScales(v) },
                                    label = { Text(lbl) }
                                )
                            }
                        }
                    }

                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(
                            "Display Density (DPI) — Physical: ${display.displayDensity.ifBlank { "—" }}" +
                                if (display.overrideDensity.isNotBlank()) " • Override: ${display.overrideDensity}" else "",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                            OutlinedTextField(
                                value = dpiInput,
                                onValueChange = { dpiInput = it.filter(Char::isDigit) },
                                label = { Text("DPI") },
                                singleLine = true,
                                modifier = Modifier.weight(1f)
                            )
                            Button(onClick = { dpiInput.toIntOrNull()?.let { viewModel.setDisplayDensity(it) } }) { Text("Set") }
                            OutlinedButton(onClick = { viewModel.setDisplayDensity(null) }) { Text("Reset") }
                        }
                    }

                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(
                            "Display Resolution — Physical: ${display.displaySize.ifBlank { "—" }}" +
                                if (display.overrideSize.isNotBlank()) " • Override: ${display.overrideSize}" else "",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                            OutlinedTextField(
                                value = sizeInput,
                                onValueChange = { sizeInput = it },
                                label = { Text("WxH") },
                                placeholder = { Text("1080x2400") },
                                singleLine = true,
                                modifier = Modifier.weight(1f)
                            )
                            Button(onClick = { viewModel.setDisplaySize(sizeInput) }) { Text("Set") }
                            OutlinedButton(onClick = { viewModel.setDisplaySize(null) }) { Text("Reset") }
                        }
                    }
                }
            }
        }
    }

    pendingExtremeThermal?.let { level ->
        ConfirmActionDialog(
            title = "Apply ${level.label} Thermal Override?",
            message = "Setting thermal status to ${level.label} (${level.code}) may aggressively throttle the device or trigger an emergency thermal shutdown. Continue?",
            confirmLabel = "Apply Override",
            isDestructive = true,
            onConfirm = {
                pendingExtremeThermal = null
                viewModel.applyThermalOverride(level)
            },
            onDismiss = { pendingExtremeThermal = null }
        )
    }

    pendingDangerSwitch?.let { (sw, enable) ->
        ConfirmActionDialog(
            title = "Change ${sw.title}?",
            message = "Danger level: DANGER\nKey: ${sw.namespace.cliName}/${sw.key}\n\n${sw.note}",
            confirmLabel = if (enable) "Enable" else "Disable",
            isDestructive = true,
            onConfirm = {
                pendingDangerSwitch = null
                viewModel.setSettingSwitch(
                    sw.namespace,
                    sw.key,
                    if (enable) sw.onValue else sw.offValue,
                    "${sw.title} → ${if (enable) "ON" else "OFF"}"
                )
            },
            onDismiss = { pendingDangerSwitch = null }
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SettingsAndPropsSubTab(
    state: RootBoxUiState,
    viewModel: MainViewModel
) {
    var mode by remember { mutableIntStateOf(0) } // 0 = settings, 1 = device_config, 2 = props
    var search by remember { mutableStateOf("") }
    var editingSetting by remember { mutableStateOf<SettingEntry?>(null) }
    var editingFlag by remember { mutableStateOf<DeviceConfigEntry?>(null) }
    var editingProp by remember { mutableStateOf<SystemProperty?>(null) }

    LaunchedEffect(mode) {
        if (mode == 0 && state.settingsEntries.isEmpty()) viewModel.loadSettingsList()
        if (mode == 1 && state.deviceConfigEntries.isEmpty()) viewModel.loadDeviceConfig()
        if (mode == 2 && state.properties.isEmpty()) viewModel.loadSystemProperties()
    }

    Column(modifier = Modifier.fillMaxSize().padding(horizontal = 14.dp, vertical = 10.dp)) {
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.Center) {
            FilterChip(selected = mode == 0, onClick = { mode = 0 }, label = { Text("Settings") })
            FilterChip(selected = mode == 1, onClick = { mode = 1 }, label = { Text("device_config") })
            FilterChip(selected = mode == 2, onClick = { mode = 2 }, label = { Text("Props") })
            IconButton(onClick = {
                when (mode) {
                    0 -> viewModel.loadSettingsList()
                    1 -> viewModel.loadDeviceConfig()
                    else -> viewModel.loadSystemProperties()
                }
            }) {
                Icon(Icons.Rounded.Refresh, contentDescription = "Refresh")
            }
        }

        when (mode) {
            0 -> {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    SettingsNamespace.entries.forEach { ns ->
                        FilterChip(
                            selected = state.settingsNamespace == ns,
                            onClick = { viewModel.selectSettingsNamespace(ns) },
                            label = { Text(ns.label) }
                        )
                    }
                }
                Spacer(modifier = Modifier.height(6.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    OutlinedTextField(
                        value = search,
                        onValueChange = { search = it },
                        placeholder = { Text("Search ${state.settingsNamespace.cliName} settings…") },
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                    OutlinedButton(onClick = { editingSetting = SettingEntry(state.settingsNamespace, "", "") }) { Text("Add") }
                }
                Spacer(modifier = Modifier.height(8.dp))
                val filtered = remember(state.settingsEntries, search) {
                    if (search.isBlank()) state.settingsEntries
                    else state.settingsEntries.filter { it.key.contains(search, true) || it.value.contains(search, true) }
                }
                LazyColumn(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    items(filtered, key = { "${it.namespace.cliName}:${it.key}" }) { entry ->
                        Surface(
                            color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f),
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.fillMaxWidth().clickable { editingSetting = entry }
                        ) {
                            Column(modifier = Modifier.padding(10.dp)) {
                                Text(entry.key, style = MaterialTheme.typography.labelLarge, fontFamily = FontFamily.Monospace)
                                Text(entry.value.ifBlank { "(empty)" }, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 2)
                            }
                        }
                    }
                }
            }

            1 -> {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    HiddenSettingsCatalog.COMMON_DEVICE_CONFIG_NAMESPACES.take(6).forEach { ns ->
                        FilterChip(
                            selected = state.deviceConfigNamespace == ns,
                            onClick = { viewModel.selectDeviceConfigNamespace(ns) },
                            label = { Text(ns) }
                        )
                    }
                }
                Spacer(modifier = Modifier.height(6.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    OutlinedTextField(
                        value = search,
                        onValueChange = { search = it },
                        placeholder = { Text("Search hidden feature flags…") },
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                    OutlinedButton(onClick = {
                        editingFlag = DeviceConfigEntry(
                            if (state.deviceConfigNamespace == "all") "activity_manager" else state.deviceConfigNamespace,
                            "",
                            ""
                        )
                    }) { Text("Add") }
                }
                Spacer(modifier = Modifier.height(8.dp))
                val filtered = remember(state.deviceConfigEntries, search) {
                    if (search.isBlank()) state.deviceConfigEntries
                    else state.deviceConfigEntries.filter {
                        it.namespace.contains(search, true) || it.key.contains(search, true) || it.value.contains(search, true)
                    }
                }
                LazyColumn(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    items(filtered, key = { "${it.namespace}/${it.key}" }) { flag ->
                        Surface(
                            color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f),
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.fillMaxWidth().clickable { editingFlag = flag }
                        ) {
                            Column(modifier = Modifier.padding(10.dp)) {
                                Text("${flag.namespace}/${flag.key}", style = MaterialTheme.typography.labelLarge, fontFamily = FontFamily.Monospace)
                                Text(flag.value.ifBlank { "(empty)" }, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 2)
                            }
                        }
                    }
                }
            }

            else -> {
                OutlinedTextField(
                    value = search,
                    onValueChange = { search = it },
                    placeholder = { Text("Search getprop keys or values…") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                if (!state.environment.capabilities.hasResetprop) {
                    Spacer(modifier = Modifier.height(6.dp))
                    Text(
                        "Read-only getprop mode (resetprop not detected on this root method).",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Spacer(modifier = Modifier.height(8.dp))
                val filtered = remember(state.properties, search) {
                    if (search.isBlank()) state.properties
                    else state.properties.filter { it.key.contains(search, true) || it.value.contains(search, true) }
                }
                LazyColumn(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    items(filtered, key = { it.key }) { prop ->
                        Surface(
                            color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f),
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.fillMaxWidth().clickable(enabled = state.environment.capabilities.hasResetprop) {
                                editingProp = prop
                            }
                        ) {
                            Column(modifier = Modifier.padding(10.dp)) {
                                Text(prop.key, style = MaterialTheme.typography.labelLarge, fontFamily = FontFamily.Monospace)
                                Text(prop.value.ifBlank { "(empty)" }, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 2)
                            }
                        }
                    }
                }
            }
        }
    }

    editingSetting?.let { entry ->
        var keyText by remember { mutableStateOf(entry.key) }
        var valText by remember { mutableStateOf(entry.value) }
        val isExisting = entry.key.isNotBlank()
        AlertDialog(
            onDismissRequest = { editingSetting = null },
            title = { Text(if (isExisting) "Edit ${entry.namespace.label} Setting" else "Add ${entry.namespace.label} Setting") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(value = keyText, onValueChange = { keyText = it }, label = { Text("Key") }, enabled = !isExisting, singleLine = true, modifier = Modifier.fillMaxWidth())
                    OutlinedTextField(value = valText, onValueChange = { valText = it }, label = { Text("Value") }, modifier = Modifier.fillMaxWidth())
                }
            },
            confirmButton = {
                Button(onClick = {
                    viewModel.updateSettingEntry(entry.namespace, keyText.trim(), valText)
                    editingSetting = null
                }) { Text("Save") }
            },
            dismissButton = {
                Row {
                    if (isExisting) {
                        TextButton(onClick = {
                            viewModel.deleteSettingEntry(entry.namespace, entry.key)
                            editingSetting = null
                        }) { Text("Delete", color = MaterialTheme.colorScheme.error) }
                    }
                    TextButton(onClick = { editingSetting = null }) { Text("Cancel") }
                }
            }
        )
    }

    editingFlag?.let { flag ->
        var nsText by remember { mutableStateOf(flag.namespace) }
        var keyText by remember { mutableStateOf(flag.key) }
        var valText by remember { mutableStateOf(flag.value) }
        val isExisting = flag.key.isNotBlank()
        AlertDialog(
            onDismissRequest = { editingFlag = null },
            title = { Text(if (isExisting) "Edit device_config Flag" else "Add device_config Flag") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(value = nsText, onValueChange = { nsText = it }, label = { Text("Namespace") }, enabled = !isExisting, singleLine = true, modifier = Modifier.fillMaxWidth())
                    OutlinedTextField(value = keyText, onValueChange = { keyText = it }, label = { Text("Key") }, enabled = !isExisting, singleLine = true, modifier = Modifier.fillMaxWidth())
                    OutlinedTextField(value = valText, onValueChange = { valText = it }, label = { Text("Value") }, modifier = Modifier.fillMaxWidth())
                }
            },
            confirmButton = {
                Button(onClick = {
                    viewModel.updateDeviceConfigEntry(nsText.trim(), keyText.trim(), valText)
                    editingFlag = null
                }) { Text("Apply") }
            },
            dismissButton = {
                Row {
                    if (isExisting) {
                        TextButton(onClick = {
                            viewModel.deleteDeviceConfigEntry(flag.namespace, flag.key)
                            editingFlag = null
                        }) { Text("Delete", color = MaterialTheme.colorScheme.error) }
                    }
                    TextButton(onClick = { editingFlag = null }) { Text("Cancel") }
                }
            }
        )
    }

    editingProp?.let { prop ->
        var valText by remember { mutableStateOf(prop.value) }
        AlertDialog(
            onDismissRequest = { editingProp = null },
            title = { Text("Edit via resetprop") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(prop.key, fontFamily = FontFamily.Monospace, style = MaterialTheme.typography.labelMedium)
                    OutlinedTextField(value = valText, onValueChange = { valText = it }, label = { Text("New value") }, modifier = Modifier.fillMaxWidth())
                    Text("Warning: changing system properties may affect apps or boot behavior.", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            },
            confirmButton = {
                Button(onClick = {
                    viewModel.setResetprop(prop.key, valText)
                    editingProp = null
                }) { Text("Apply") }
            },
            dismissButton = {
                TextButton(onClick = { editingProp = null }) { Text("Cancel") }
            }
        )
    }
}

@Composable
private fun ScriptEditorDialog(
    initial: SavedScript,
    onSave: (SavedScript) -> Unit,
    onDismiss: () -> Unit
) {
    var name by remember { mutableStateOf(initial.name) }
    var description by remember { mutableStateOf(initial.description) }
    var tag by remember { mutableStateOf(initial.tag) }
    var content by remember { mutableStateOf(initial.content) }
    var requireConfirm by remember { mutableStateOf(initial.requireConfirm) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (initial.name.isBlank()) "New Root Script" else "Edit Script") },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedTextField(value = name, onValueChange = { name = it }, label = { Text("Name") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(value = description, onValueChange = { description = it }, label = { Text("Description") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(value = tag, onValueChange = { tag = it }, label = { Text("Tag") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(
                    value = content,
                    onValueChange = { content = it },
                    label = { Text("Shell script") },
                    textStyle = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
                    minLines = 5,
                    maxLines = 10,
                    modifier = Modifier.fillMaxWidth()
                )
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.clickable { requireConfirm = !requireConfirm }) {
                    Checkbox(checked = requireConfirm, onCheckedChange = { requireConfirm = it })
                    Text("Ask confirmation before running", style = MaterialTheme.typography.bodySmall)
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    onSave(
                        initial.copy(
                            name = name.trim().ifBlank { "Untitled Script" },
                            description = description.trim(),
                            tag = tag.trim().ifBlank { "Custom" },
                            content = content,
                            requireConfirm = requireConfirm,
                            isBuiltIn = false
                        )
                    )
                },
                enabled = content.isNotBlank()
            ) { Text("Save") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        }
    )
}

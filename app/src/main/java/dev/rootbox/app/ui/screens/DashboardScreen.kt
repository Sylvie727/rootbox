package dev.rootbox.app.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Apps
import androidx.compose.material.icons.rounded.BatteryChargingFull
import androidx.compose.material.icons.rounded.ChevronLeft
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.CleaningServices
import androidx.compose.material.icons.rounded.DeviceThermostat
import androidx.compose.material.icons.rounded.Extension
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.FontDownload
import androidx.compose.material.icons.rounded.Memory
import androidx.compose.material.icons.rounded.Movie
import androidx.compose.material.icons.rounded.PowerSettingsNew
import androidx.compose.material.icons.rounded.Security
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material.icons.rounded.Storage
import androidx.compose.material.icons.rounded.Terminal
import androidx.compose.material.icons.rounded.Wifi
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.rootbox.app.features.monitor.MonitorParsers
import dev.rootbox.app.ui.MainViewModel
import dev.rootbox.app.ui.CustomSubTab
import dev.rootbox.app.ui.RootBoxTab
import dev.rootbox.app.ui.RootBoxUiState
import dev.rootbox.app.ui.ToolsSubTab
import dev.rootbox.app.ui.components.ConfirmActionDialog
import dev.rootbox.app.ui.components.MetricMiniCard
import dev.rootbox.app.ui.components.SectionHeader
import dev.rootbox.app.ui.components.StatusPill
import java.util.Locale

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun DashboardScreen(
    state: RootBoxUiState,
    viewModel: MainViewModel,
    onOpenSuConfig: () -> Unit,
    onOpenPowerMenu: () -> Unit,
    onJumpToTab: (RootBoxTab) -> Unit
) {
    val env = state.environment
    val snap = state.snapshot
    val universal = state.universalSettings
    val tweaks = state.tweakState
    var showSelinuxWarning by remember { mutableStateOf(false) }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        // Root status hero
        item {
            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(22.dp),
                colors = CardDefaults.cardColors(
                    containerColor = if (env.hasRoot) {
                        MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f)
                    } else {
                        MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.7f)
                    }
                )
            ) {
                Column(modifier = Modifier.padding(18.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = if (env.hasRoot) env.manager.displayName else "Root Access Needed",
                                style = MaterialTheme.typography.headlineSmall,
                                fontWeight = FontWeight.Bold
                            )
                            Text(
                                text = if (env.hasRoot) {
                                    "${env.managerVersion} • ${env.deviceModel}"
                                } else {
                                    env.diagnosticMessage.ifBlank { "Grant su permission to unlock RootBox." }
                                },
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Icon(
                            imageVector = if (env.hasRoot) Icons.Rounded.Shield else Icons.Rounded.Security,
                            contentDescription = null,
                            modifier = Modifier.size(34.dp),
                            tint = if (env.hasRoot) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error
                        )
                    }

                    if (env.hasRoot) {
                        Spacer(modifier = Modifier.height(12.dp))
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            StatusPill("uid=0", MaterialTheme.colorScheme.surface, MaterialTheme.colorScheme.primary)
                            StatusPill(
                                if (env.rom.family.isCustom) env.rom.name else "ROM: ${env.rom.name}",
                                if (env.rom.family.isCustom) MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.surface,
                                if (env.rom.family.isCustom) MaterialTheme.colorScheme.onSecondaryContainer else MaterialTheme.colorScheme.onSurface
                            )
                            if (env.rom.isHardenedMalloc) {
                                StatusPill("hardened_malloc", MaterialTheme.colorScheme.surface, MaterialTheme.colorScheme.primary)
                            }
                            StatusPill(
                                "SELinux: ${env.capabilities.selinuxMode}",
                                MaterialTheme.colorScheme.surface,
                                MaterialTheme.colorScheme.onSurface
                            )
                            StatusPill(
                                if (env.capabilities.hasAdbModulesDir) "Modules OK" else "No Module Daemon",
                                MaterialTheme.colorScheme.surface,
                                MaterialTheme.colorScheme.onSurface
                            )
                            if (env.capabilities.hasResetprop) {
                                StatusPill("resetprop", MaterialTheme.colorScheme.surface, MaterialTheme.colorScheme.onSurface)
                            }
                            if (env.capabilities.mountMasterSupported) {
                                StatusPill("Mount Master", MaterialTheme.colorScheme.surface, MaterialTheme.colorScheme.onSurface)
                            }
                            if (env.capabilities.hasBusybox) {
                                StatusPill("BusyBox", MaterialTheme.colorScheme.surface, MaterialTheme.colorScheme.onSurface)
                            }
                        }

                        Spacer(modifier = Modifier.height(10.dp))
                        Text(
                            text = buildString {
                                append(env.rom.name)
                                if (env.rom.version.isNotBlank()) append(" ${env.rom.version}")
                                append(" • Android ${env.androidVersion} (SDK ${env.sdkInt})")
                                append(" • ${env.cpuAbi} • Kernel ${env.kernelVersion.ifBlank { "—" }}")
                                append(" • Up ${env.uptimeLabel}")
                            },
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    } else {
                        Spacer(modifier = Modifier.height(12.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Button(onClick = { viewModel.refreshEnvironment() }) {
                                Text("Retry Root Probe")
                            }
                            OutlinedButton(onClick = onOpenSuConfig) {
                                Text("Custom su Path")
                            }
                        }
                    }
                }
            }
        }

        if (env.hasRoot && (universal.batterySpoof.isSpoofActive || universal.thermalSpoof.overrideCode != null)) {
            item {
                Surface(
                    color = MaterialTheme.colorScheme.tertiary.copy(alpha = 0.16f),
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 14.dp, vertical = 10.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("Spoof Override Active", fontWeight = FontWeight.SemiBold, style = MaterialTheme.typography.labelLarge)
                            val notes = buildList {
                                if (universal.batterySpoof.isSpoofActive) {
                                    add("Battery: ${universal.batterySpoof.currentLevel}% / ${String.format(Locale.US, "%.1f°C", universal.batterySpoof.currentTempC)}")
                                }
                                if (universal.thermalSpoof.overrideCode != null) {
                                    add("Thermal: ${universal.thermalSpoof.currentStatusLabel}")
                                }
                            }
                            Text(notes.joinToString(" • "), style = MaterialTheme.typography.bodySmall)
                        }
                        OutlinedButton(onClick = {
                            if (universal.batterySpoof.isSpoofActive) viewModel.resetBatterySpoof()
                            if (universal.thermalSpoof.overrideCode != null) viewModel.resetThermalOverride()
                        }) {
                            Text("Reset")
                        }
                    }
                }
            }
        }

        if (env.hasRoot) {
            item {
                Card(modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(18.dp)) {
                    Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("Quick Jump", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            AssistChip(
                                onClick = { onJumpToTab(RootBoxTab.FILES) },
                                label = { Text("Files") },
                                leadingIcon = { Icon(Icons.Rounded.Folder, contentDescription = null, modifier = Modifier.size(16.dp)) }
                            )
                            AssistChip(
                                onClick = { viewModel.jumpToCustom(CustomSubTab.FONTS) },
                                label = { Text("Fonts") },
                                leadingIcon = { Icon(Icons.Rounded.FontDownload, contentDescription = null, modifier = Modifier.size(16.dp)) }
                            )
                            AssistChip(
                                onClick = { viewModel.jumpToCustom(CustomSubTab.BOOT_ANIM) },
                                label = { Text("Boot Anim") },
                                leadingIcon = { Icon(Icons.Rounded.Movie, contentDescription = null, modifier = Modifier.size(16.dp)) }
                            )
                            AssistChip(
                                onClick = { viewModel.jumpToTools(ToolsSubTab.APPS) },
                                label = { Text("Apps") },
                                leadingIcon = { Icon(Icons.Rounded.Apps, contentDescription = null, modifier = Modifier.size(16.dp)) }
                            )
                            AssistChip(
                                onClick = { viewModel.jumpToTools(ToolsSubTab.MODULES) },
                                label = { Text("Modules") },
                                leadingIcon = { Icon(Icons.Rounded.Extension, contentDescription = null, modifier = Modifier.size(16.dp)) }
                            )
                        }
                    }
                }
            }

            item {
                SectionHeader(
                    title = "Live Vitals",
                    subtitle = if (snap.loadAverage.isNotBlank()) "Load avg ${snap.loadAverage}" else null,
                    trailing = {
                        OutlinedButton(onClick = { onJumpToTab(RootBoxTab.MONITOR) }) {
                            Text("Monitor")
                        }
                    }
                )
            }

            item {
                val dataStorage = snap.storage.firstOrNull { it.mountPoint == "/data" } ?: snap.storage.firstOrNull()
                val rotatableZones = remember(snap.thermalZones, snap.battery.tempCelsius) {
                    MonitorParsers.buildRotatableThermalZones(snap.thermalZones, snap.battery.tempCelsius)
                }
                val activeZoneIdx = MonitorParsers.resolveThermalZoneIndex(rotatableZones, state.selectedThermalZone)
                val activeZone = rotatableZones.getOrNull(activeZoneIdx)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(IntrinsicSize.Min),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    MetricMiniCard(
                        label = "CPU",
                        value = "${String.format(Locale.US, "%.0f%%", snap.cpuUsagePercent)}",
                        detail = "${snap.cores.count { it.online }}/${snap.cores.size.coerceAtLeast(1)} cores",
                        icon = Icons.Rounded.Speed,
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxHeight()
                    )
                    TempRotatorCard(
                        value = activeZone?.let { String.format(Locale.US, "%.1f°C", it.tempCelsius) } ?: "—",
                        sensorName = activeZone?.name ?: "No sensor",
                        positionLabel = if (rotatableZones.size > 1) "${activeZoneIdx + 1}/${rotatableZones.size}" else null,
                        canRotate = rotatableZones.size > 1,
                        onPrevious = {
                            MonitorParsers.stepThermalZone(rotatableZones, state.selectedThermalZone, -1)
                                ?.let { viewModel.selectThermalZone(it.name) }
                        },
                        onNext = {
                            MonitorParsers.stepThermalZone(rotatableZones, state.selectedThermalZone, 1)
                                ?.let { viewModel.selectThermalZone(it.name) }
                        },
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxHeight()
                    )
                }
                Spacer(modifier = Modifier.height(10.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    MetricMiniCard(
                        label = "RAM",
                        value = if (snap.memory.ramTotalMb > 0) "${(snap.memory.ramUsedFraction * 100).toInt()}%" else "—",
                        detail = if (snap.memory.ramTotalMb > 0) "${snap.memory.ramUsedMb}/${snap.memory.ramTotalMb} MB" else null,
                        icon = Icons.Rounded.Memory,
                        modifier = Modifier.weight(1f)
                    )
                    MetricMiniCard(
                        label = "Battery",
                        value = if (snap.battery.levelPercent >= 0) "${snap.battery.levelPercent}%" else "—",
                        detail = "${snap.battery.status} • ${String.format(Locale.US, "%.1f°C", snap.battery.tempCelsius)}",
                        icon = Icons.Rounded.BatteryChargingFull,
                        modifier = Modifier.weight(1f)
                    )
                }
                if (dataStorage != null) {
                    Spacer(modifier = Modifier.height(10.dp))
                    MetricMiniCard(
                        label = "Storage (${dataStorage.mountPoint})",
                        value = "${String.format(Locale.US, "%.1f", dataStorage.availableGb)} GB free",
                        detail = "${String.format(Locale.US, "%.1f / %.1f GB used", dataStorage.usedGb, dataStorage.totalGb)}",
                        icon = Icons.Rounded.Storage,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            }

            item {
                SectionHeader(
                    title = "Quick Switches",
                    subtitle = "Universal OS controls — works on any rooted ROM",
                    trailing = {
                        OutlinedButton(onClick = { onJumpToTab(RootBoxTab.TOOLS) }) {
                            Text("All Tools")
                        }
                    }
                )
            }

            item {
                val isPermissive = env.capabilities.selinuxMode.equals("Permissive", ignoreCase = true)
                val adbTcpOn = (tweaks.adbTcpPort.toIntOrNull() ?: -1) > 0
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(18.dp)
                ) {
                    Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        QuickSwitchRow(
                            title = "SELinux Permissive",
                            subtitle = "Current: ${env.capabilities.selinuxMode} (resets on reboot)",
                            checked = isPermissive,
                            onCheckedChange = { wantPermissive ->
                                if (wantPermissive) showSelinuxWarning = true
                                else viewModel.setSelinuxPermissive(false)
                            }
                        )
                        QuickSwitchRow(
                            title = "ADB over Wi-Fi (port 5555)",
                            subtitle = if (adbTcpOn && tweaks.wifiIp.isNotBlank()) "adb connect ${tweaks.wifiIp}:5555" else "Toggle TCP/IP wireless debugging",
                            checked = adbTcpOn,
                            onCheckedChange = { viewModel.setAdbOverTcp(it) }
                        )
                        QuickSwitchRow(
                            title = "Battery Saver",
                            subtitle = "global/low_power",
                            checked = universal.batterySaver,
                            onCheckedChange = { viewModel.setBatterySaver(it) }
                        )
                        QuickSwitchRow(
                            title = "Wi-Fi",
                            subtitle = "svc wifi enable/disable",
                            checked = universal.wifiEnabled,
                            onCheckedChange = { viewModel.setWifi(it) }
                        )
                        QuickSwitchRow(
                            title = "Airplane Mode",
                            subtitle = "global/airplane_mode_on + broadcast",
                            checked = universal.airplaneMode,
                            onCheckedChange = { viewModel.setAirplaneMode(it) }
                        )
                    }
                }
            }

            item {
                Card(modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(18.dp)) {
                    Column(modifier = Modifier.padding(14.dp)) {
                        Text("Animation Speed", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                        Spacer(modifier = Modifier.height(8.dp))
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            listOf("0.0" to "Off", "0.5" to "0.5x", "1.0" to "1x", "1.5" to "1.5x").forEach { (value, label) ->
                                FilterChip(
                                    selected = tweaks.windowAnimScale == value || (value == "0.0" && tweaks.windowAnimScale == "0"),
                                    onClick = { viewModel.setAnimationScales(value) },
                                    label = { Text(label) }
                                )
                            }
                        }
                    }
                }
            }

            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    OutlinedButton(
                        onClick = { viewModel.openCleanupPreview() },
                        modifier = Modifier.weight(1f)
                    ) {
                        Icon(Icons.Rounded.CleaningServices, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Cleanup Preview")
                    }
                    OutlinedButton(
                        onClick = onOpenPowerMenu,
                        modifier = Modifier.weight(1f)
                    ) {
                        Icon(Icons.Rounded.PowerSettingsNew, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Power Menu")
                    }
                }
            }

            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    OutlinedButton(
                        onClick = onOpenSuConfig,
                        modifier = Modifier.weight(1f)
                    ) {
                        Icon(Icons.Rounded.Terminal, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Su Settings")
                    }
                    Button(
                        onClick = { onJumpToTab(RootBoxTab.TOOLS) },
                        modifier = Modifier.weight(1f)
                    ) {
                        Icon(Icons.Rounded.Wifi, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Spoof & Tweaks")
                    }
                }
            }
        }
    }

    if (showSelinuxWarning) {
        ConfirmActionDialog(
            title = "Switch SELinux to Permissive?",
            message = "Permissive mode logs denials without enforcing them. Useful for debugging, and it automatically resets back to Enforcing after a reboot.",
            confirmLabel = "Set Permissive",
            isDestructive = true,
            onConfirm = {
                showSelinuxWarning = false
                viewModel.setSelinuxPermissive(true)
            },
            onDismiss = { showSelinuxWarning = false }
        )
    }
}

@Composable
private fun TempRotatorCard(
    value: String,
    sensorName: String,
    positionLabel: String?,
    canRotate: Boolean,
    onPrevious: () -> Unit,
    onNext: () -> Unit,
    modifier: Modifier = Modifier
) {
    Card(
        modifier = modifier
            .clip(RoundedCornerShape(16.dp))
            .then(if (canRotate) Modifier.clickable(onClick = onNext) else Modifier),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.65f)
        ),
        shape = RoundedCornerShape(16.dp)
    ) {
        Column(modifier = Modifier.padding(12.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.DeviceThermostat,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp),
                        tint = MaterialTheme.colorScheme.primary
                    )
                    Text(
                        text = "Temp",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                if (canRotate && positionLabel != null) {
                    Surface(
                        color = MaterialTheme.colorScheme.surface.copy(alpha = 0.8f),
                        shape = RoundedCornerShape(999.dp)
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(
                                imageVector = Icons.Rounded.ChevronLeft,
                                contentDescription = "Previous thermal sensor",
                                modifier = Modifier
                                    .size(18.dp)
                                    .clip(RoundedCornerShape(999.dp))
                                    .clickable(onClick = onPrevious)
                                    .padding(1.dp),
                                tint = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Text(
                                text = positionLabel,
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                fontWeight = FontWeight.Medium,
                                maxLines = 1
                            )
                            Icon(
                                imageVector = Icons.Rounded.ChevronRight,
                                contentDescription = "Next thermal sensor",
                                modifier = Modifier
                                    .size(18.dp)
                                    .clip(RoundedCornerShape(999.dp))
                                    .clickable(onClick = onNext)
                                    .padding(1.dp),
                                tint = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            }
            Spacer(modifier = Modifier.height(6.dp))
            Text(
                text = value,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = sensorName,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun QuickSwitchRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
            Text(title, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
            Text(subtitle, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Switch(checked = checked, onCheckedChange = onCheckedChange)
    }
}

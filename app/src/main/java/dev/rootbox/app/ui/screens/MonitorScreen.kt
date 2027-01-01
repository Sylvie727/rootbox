package dev.rootbox.app.ui.screens

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.DeleteSweep
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Save
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import dev.rootbox.app.features.monitor.LogLevel
import dev.rootbox.app.features.monitor.LogSource
import dev.rootbox.app.ui.MainViewModel
import dev.rootbox.app.ui.RootBoxUiState
import dev.rootbox.app.ui.components.EmptyStateCard
import dev.rootbox.app.ui.components.SectionHeader
import dev.rootbox.app.ui.components.StatusPill
import kotlinx.coroutines.delay
import java.util.Locale

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun MonitorScreen(
    state: RootBoxUiState,
    viewModel: MainViewModel
) {
    var subTab by remember { mutableIntStateOf(0) }
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current

    val exportLogsLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("text/plain")
    ) { uri ->
        if (uri != null) viewModel.exportLogsToUri(uri)
    }

    // Auto-refresh hardware stats only while viewing the Hardware sub-tab
    // and automatically pause when the app moves to the background.
    LaunchedEffect(subTab, state.monitorRefreshIntervalSec, state.environment.hasRoot, lifecycleOwner) {
        if (!state.environment.hasRoot || subTab != 0 || state.monitorRefreshIntervalSec <= 0) return@LaunchedEffect
        lifecycleOwner.lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            while (true) {
                viewModel.refreshMonitorSnapshot()
                delay(state.monitorRefreshIntervalSec * 1000L)
            }
        }
    }

    LaunchedEffect(subTab, state.environment.hasRoot) {
        if (state.environment.hasRoot && subTab == 1 && state.logs.isEmpty()) {
            viewModel.refreshLogs()
        }
    }

    if (!state.environment.hasRoot) {
        Column(modifier = Modifier.fillMaxSize().padding(16.dp)) {
            EmptyStateCard(
                title = "Root Required",
                body = "Grant root access to monitor CPU clocks, thermal zones, battery telemetry, and logcat/dmesg.",
                icon = Icons.Rounded.Shield,
                actionLabel = "Retry Probe",
                onAction = { viewModel.refreshEnvironment() }
            )
        }
        return
    }

    Column(modifier = Modifier.fillMaxSize()) {
        TabRow(selectedTabIndex = subTab) {
            Tab(selected = subTab == 0, onClick = { subTab = 0 }, text = { Text("Hardware") })
            Tab(selected = subTab == 1, onClick = { subTab = 1 }, text = { Text("Logcat & dmesg") })
        }

        if (subTab == 0) {
            val snap = state.snapshot
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                item {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("Refresh Interval", style = MaterialTheme.typography.labelLarge)
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            listOf(1 to "1s", 2 to "2s", 5 to "5s", 0 to "Pause").forEach { (sec, label) ->
                                FilterChip(
                                    selected = state.monitorRefreshIntervalSec == sec,
                                    onClick = { viewModel.setMonitorInterval(sec) },
                                    label = { Text(label) }
                                )
                            }
                        }
                    }
                }

                // CPU & Governors
                item {
                    Card(modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(18.dp)) {
                        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text("CPU Usage", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                                Text(
                                    String.format(Locale.US, "%.1f%%", snap.cpuUsagePercent),
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.primary
                                )
                            }
                            LinearProgressIndicator(
                                progress = { (snap.cpuUsagePercent / 100f).coerceIn(0f, 1f) },
                                modifier = Modifier.fillMaxWidth().height(8.dp)
                            )
                            if (snap.loadAverage.isNotBlank()) {
                                Text(
                                    "Load average: ${snap.loadAverage} • Uptime: ${snap.uptimeLabel}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }

                            if (snap.availableGovernors.isNotEmpty()) {
                                Spacer(modifier = Modifier.height(4.dp))
                                Text("CPU Governor (tap to apply across cores)", style = MaterialTheme.typography.labelMedium)
                                val activeGov = snap.cores.firstOrNull { it.online }?.governor.orEmpty()
                                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                    snap.availableGovernors.forEach { gov ->
                                        FilterChip(
                                            selected = gov == activeGov,
                                            onClick = { viewModel.setCpuGovernor(gov) },
                                            label = { Text(gov) }
                                        )
                                    }
                                }
                            }
                        }
                    }
                }

                // Per-core clocks
                if (snap.cores.isNotEmpty()) {
                    item {
                        SectionHeader("Per-Core Clocks")
                    }
                    item {
                        Card(modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(18.dp)) {
                            Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                snap.cores.forEach { core ->
                                    val fraction = if (core.maxFreqMhz > 0 && core.online) {
                                        (core.currentFreqMhz.toFloat() / core.maxFreqMhz).coerceIn(0f, 1f)
                                    } else 0f
                                    Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            horizontalArrangement = Arrangement.SpaceBetween
                                        ) {
                                            Text("CPU ${core.index} (${core.governor})", style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.Medium)
                                            Text(
                                                if (core.online) "${core.currentFreqMhz} / ${core.maxFreqMhz} MHz" else "Offline",
                                                style = MaterialTheme.typography.labelSmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant
                                            )
                                        }
                                        LinearProgressIndicator(
                                            progress = { fraction },
                                            modifier = Modifier.fillMaxWidth().height(5.dp)
                                        )
                                    }
                                }
                            }
                        }
                    }
                }

                // Memory & Swap
                item {
                    Card(modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(18.dp)) {
                        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                Text("Memory (RAM)", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                                Text(
                                    "${snap.memory.ramUsedMb} / ${snap.memory.ramTotalMb} MB",
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = FontWeight.SemiBold
                                )
                            }
                            LinearProgressIndicator(
                                progress = { snap.memory.ramUsedFraction },
                                modifier = Modifier.fillMaxWidth().height(8.dp)
                            )
                            Text(
                                "Available: ${snap.memory.ramAvailableMb} MB • Cache: ${snap.memory.cachedMb} MB",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            if (snap.memory.swapTotalMb > 0) {
                                val swapFrac = (snap.memory.swapUsedMb.toFloat() / snap.memory.swapTotalMb).coerceIn(0f, 1f)
                                Spacer(modifier = Modifier.height(4.dp))
                                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                    Text("Swap / ZRAM", style = MaterialTheme.typography.bodySmall)
                                    Text("${snap.memory.swapUsedMb} / ${snap.memory.swapTotalMb} MB", style = MaterialTheme.typography.labelSmall)
                                }
                                LinearProgressIndicator(progress = { swapFrac }, modifier = Modifier.fillMaxWidth().height(6.dp))
                            }
                        }
                    }
                }

                // Battery health
                item {
                    Card(modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(18.dp)) {
                        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text("Battery Telemetry", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                            Text(
                                "${snap.battery.levelPercent}% • ${snap.battery.status} • Health: ${snap.battery.health}",
                                style = MaterialTheme.typography.bodySmall
                            )
                            Text(
                                "Temp: ${String.format(Locale.US, "%.1f°C", snap.battery.tempCelsius)} • Voltage: ${snap.battery.voltageMv} mV" +
                                    if (snap.battery.technology.isNotBlank()) " • ${snap.battery.technology}" else "",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }

                // Thermal zones
                if (snap.thermalZones.isNotEmpty()) {
                    item {
                        SectionHeader(
                            "Thermal Zones",
                            "Sorted hottest first • ${snap.thermalZones.size} sensor${if (snap.thermalZones.size == 1) "" else "s"}"
                        )
                    }
                    item {
                        Card(modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(18.dp)) {
                            Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                snap.thermalZones.forEach { z ->
                                    val hotColor = when {
                                        z.tempCelsius >= 70f -> MaterialTheme.colorScheme.error
                                        z.tempCelsius >= 50f -> MaterialTheme.colorScheme.tertiary
                                        else -> MaterialTheme.colorScheme.primary
                                    }
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween
                                    ) {
                                        Text(z.name, style = MaterialTheme.typography.bodySmall)
                                        Text(
                                            String.format(Locale.US, "%.1f°C", z.tempCelsius),
                                            style = MaterialTheme.typography.bodySmall,
                                            fontWeight = FontWeight.Bold,
                                            color = hotColor
                                        )
                                    }
                                }
                            }
                        }
                    }
                }

                // Storage
                if (snap.storage.isNotEmpty()) {
                    item { SectionHeader("Partitions & Storage") }
                    item {
                        Card(modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(18.dp)) {
                            Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                snap.storage.forEach { st ->
                                    Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                            Text(st.mountPoint, style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.Medium)
                                            Text(
                                                String.format(Locale.US, "%.1f / %.1f GB (%.1f free)", st.usedGb, st.totalGb, st.availableGb),
                                                style = MaterialTheme.typography.labelSmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant
                                            )
                                        }
                                        LinearProgressIndicator(progress = { st.usedFraction }, modifier = Modifier.fillMaxWidth().height(6.dp))
                                    }
                                }
                            }
                        }
                    }
                }
            }
        } else {
            // Logcat & dmesg sub-tab
            val filteredLogs = remember(state.logs, state.logMinLevel, state.logSearch) {
                val q = state.logSearch.trim().lowercase()
                state.logs.filter { entry ->
                    entry.level.priority >= state.logMinLevel.priority &&
                        (q.isEmpty() || entry.raw.contains(q, ignoreCase = true))
                }
            }

            Column(modifier = Modifier.fillMaxSize().padding(horizontal = 12.dp, vertical = 8.dp)) {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    LogSource.entries.forEach { source ->
                        FilterChip(
                            selected = state.logSource == source,
                            onClick = { viewModel.selectLogSource(source) },
                            label = { Text(source.label) }
                        )
                    }
                }
                Spacer(modifier = Modifier.height(6.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    OutlinedTextField(
                        value = state.logSearch,
                        onValueChange = { viewModel.setLogSearch(it) },
                        placeholder = { Text("Filter tag or text…") },
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                    IconButton(onClick = { viewModel.refreshLogs() }) {
                        Icon(Icons.Rounded.Refresh, contentDescription = "Refresh logs")
                    }
                    IconButton(onClick = {
                        val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                        val text = filteredLogs.joinToString("\n") { it.raw }
                        cm.setPrimaryClip(ClipData.newPlainText("RootBox Logs", text))
                    }) {
                        Icon(Icons.Rounded.ContentCopy, contentDescription = "Copy logs")
                    }
                    IconButton(onClick = { exportLogsLauncher.launch("rootbox-${state.logSource.bufferArg}.log") }) {
                        Icon(Icons.Rounded.Save, contentDescription = "Export logs")
                    }
                    if (state.logSource != LogSource.KERNEL) {
                        IconButton(onClick = { viewModel.clearLogcat() }) {
                            Icon(Icons.Rounded.DeleteSweep, contentDescription = "Clear logcat")
                        }
                    }
                }
                Spacer(modifier = Modifier.height(4.dp))
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf(LogLevel.VERBOSE, LogLevel.DEBUG, LogLevel.INFO, LogLevel.WARN, LogLevel.ERROR).forEach { lvl ->
                        FilterChip(
                            selected = state.logMinLevel == lvl,
                            onClick = { viewModel.setLogMinLevel(lvl) },
                            label = { Text("${lvl.code}+") }
                        )
                    }
                    Spacer(modifier = Modifier.width(4.dp))
                    Text(
                        "${filteredLogs.size} lines",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.align(Alignment.CenterVertically)
                    )
                }
                Spacer(modifier = Modifier.height(6.dp))

                LazyColumn(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    itemsIndexed(
                        items = filteredLogs,
                        key = { idx, entry -> "${idx}:${entry.timestamp}:${entry.tag}:${entry.message.hashCode()}" }
                    ) { _, entry ->
                        val badgeColor = when (entry.level) {
                            LogLevel.ERROR, LogLevel.FATAL -> Color(0xFFC62828)
                            LogLevel.WARN -> Color(0xFFB45309)
                            LogLevel.INFO -> MaterialTheme.colorScheme.primary
                            else -> MaterialTheme.colorScheme.onSurfaceVariant
                        }
                        Card(
                            modifier = Modifier.fillMaxWidth(),
                            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f)),
                            shape = RoundedCornerShape(10.dp)
                        ) {
                            Column(modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    StatusPill(entry.level.code, badgeColor.copy(alpha = 0.16f), badgeColor)
                                    Text(
                                        entry.tag,
                                        style = MaterialTheme.typography.labelSmall,
                                        fontWeight = FontWeight.SemiBold,
                                        maxLines = 1
                                    )
                                    if (entry.timestamp.isNotBlank()) {
                                        Text(
                                            entry.timestamp,
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                }
                                Text(
                                    entry.message,
                                    fontFamily = FontFamily.Monospace,
                                    fontSize = 11.sp,
                                    lineHeight = 14.sp
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

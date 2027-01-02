package dev.rootbox.app.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CleaningServices
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.OpenInNew
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Restore
import androidx.compose.material.icons.rounded.Security
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import dev.rootbox.app.features.safety.ChangeStatus
import dev.rootbox.app.features.safety.CleanupTarget
import dev.rootbox.app.features.safety.SafetyParsers
import dev.rootbox.app.core.RootEnvironment
import dev.rootbox.app.ui.MainViewModel
import dev.rootbox.app.ui.RootBoxUiState
import kotlinx.coroutines.delay
import java.text.DateFormat
import java.util.Date
import kotlin.math.ceil

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SafetyScreen(state: RootBoxUiState, viewModel: MainViewModel) {
    var selectedPaths by remember { mutableStateOf<Set<String>>(emptySet()) }
    var nowMs by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(state.cleanupTargets) { selectedPaths = emptySet() }
    LaunchedEffect(state.changeJournal) {
        while (state.changeJournal.any { it.status == ChangeStatus.PENDING_CONFIRMATION }) {
            nowMs = System.currentTimeMillis()
            delay(1_000L)
        }
    }

    if (!state.environment.hasRoot) {
        Column(modifier = Modifier.fillMaxSize().padding(16.dp)) {
            Text("Safety Center", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
            DeviceCompatibilityCard(state.environment)
            EmptyStateCard(
                title = "Root Required",
                body = "Grant RootBox root access to audit grants, preview cleanup targets, and restore changes.",
                icon = Icons.Rounded.Security,
                actionLabel = "Retry Probe",
                onAction = { viewModel.refreshEnvironment() }
            )
        }
        return
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = androidx.compose.foundation.layout.PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            Text("Safety Center", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
            Text(
                "Device-aware checks, reversible tweaks, and previews before cleanup.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }

        item {
            DeviceCompatibilityCard(state.environment)
        }

        item {
            SafetyCard(title = "Root access audit", subtitle = "Granted apps and manager controls") {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Button(onClick = { viewModel.refreshRootAudit() }, enabled = !state.isLoadingSafety) {
                        androidx.compose.material3.Icon(Icons.Rounded.Refresh, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.size(5.dp))
                        Text("Audit")
                    }
                    OutlinedButton(onClick = { viewModel.openRootManager() }) {
                        androidx.compose.material3.Icon(Icons.Rounded.OpenInNew, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.size(5.dp))
                        Text("Open ${state.environment.manager.displayName}")
                    }
                }
                state.rootAudit?.let { audit ->
                    Text(audit.message, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    if (audit.supported && audit.grants.isEmpty()) {
                        Text("No apps with an active grant were found.", style = MaterialTheme.typography.bodySmall)
                    }
                    audit.grants.forEach { grant ->
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(grant.packageName, style = MaterialTheme.typography.bodyMedium, fontFamily = FontFamily.Monospace)
                                Text("UID ${grant.uid}", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            Column(horizontalAlignment = Alignment.End) {
                                Text("GRANTED", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.Bold)
                                Text("log ${if (grant.loggingEnabled) "on" else "off"} · notify ${if (grant.notificationEnabled) "on" else "off"}", style = MaterialTheme.typography.labelSmall)
                            }
                        }
                    }
                } ?: Text("Run an audit to read the installed root manager's grant list.", style = MaterialTheme.typography.bodySmall)
            }
        }

        item {
            SafetyCard(title = "Safe cleanup preview", subtitle = "Only RootBox's named temporary staging files") {
                Text(
                    "This preview never removes Android or other apps' caches. Select the exact RootBox leftovers below, then choose Remove.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                OutlinedButton(onClick = { viewModel.previewCleanup() }, enabled = !state.isLoadingSafety) {
                    androidx.compose.material3.Icon(Icons.Rounded.Refresh, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.size(5.dp))
                    Text("Refresh preview")
                }
                if (state.cleanupTargets.isEmpty()) {
                    Text("No matching leftovers found in /data/local/tmp.", style = MaterialTheme.typography.bodySmall)
                } else {
                    state.cleanupTargets.forEach { target ->
                        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                            Checkbox(
                                checked = target.path in selectedPaths,
                                onCheckedChange = { checked ->
                                    selectedPaths = if (checked) selectedPaths + target.path else selectedPaths - target.path
                                }
                            )
                            Column(modifier = Modifier.weight(1f)) {
                                Text(target.path, style = MaterialTheme.typography.bodySmall, fontFamily = FontFamily.Monospace)
                                Text(formatBytes(target.sizeBytes), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                    }
                    Button(
                        onClick = { viewModel.cleanSelected(state.cleanupTargets.filter { it.path in selectedPaths }) },
                        enabled = selectedPaths.isNotEmpty() && !state.isLoadingSafety
                    ) {
                        androidx.compose.material3.Icon(Icons.Rounded.CleaningServices, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.size(5.dp))
                        Text("Remove ${selectedPaths.size} selected")
                    }
                }
            }
        }

        item {
            SafetyCard(title = "Change journal", subtitle = "Before/after values stay on this device") {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    androidx.compose.material3.Icon(Icons.Rounded.History, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                    Spacer(Modifier.size(6.dp))
                    Text(
                        "Tracked RootBox tweak changes are saved locally. Risky changes auto-restore after 30 seconds unless kept; pending timers resume on the next launch. One-shot Doze actions and custom scripts are not journaled.",
                        style = MaterialTheme.typography.bodySmall
                    )
                }
            }
        }

        if (state.changeJournal.isEmpty()) {
            item {
                Text("No changes recorded yet.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        } else {
            items(state.changeJournal.take(30), key = { it.id }) { record ->
                val pending = record.status == ChangeStatus.PENDING_CONFIRMATION
                val seconds = if (pending) ceil((record.rollbackAtMs - nowMs).coerceAtLeast(0L) / 1_000.0).toInt() else 0
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(16.dp),
                    colors = CardDefaults.cardColors(
                        containerColor = if (pending) MaterialTheme.colorScheme.tertiaryContainer.copy(alpha = 0.65f)
                        else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f)
                    )
                ) {
                    Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                            Text(record.title, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                            Text(if (pending) "REVERT IN ${seconds}s" else record.status.name.replace('_', ' '), style = MaterialTheme.typography.labelSmall, color = if (pending) MaterialTheme.colorScheme.tertiary else MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        Text("Before: ${record.oldValue}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Text("After: ${record.newValue}", style = MaterialTheme.typography.bodySmall)
                        Text(DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.SHORT).format(Date(record.timestampMs)), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        if (pending || record.status == ChangeStatus.APPLIED || record.status == ChangeStatus.CONFIRMED) {
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                if (pending) {
                                    Button(onClick = { viewModel.confirmChange(record.id) }) { Text("Keep working") }
                                }
                                TextButton(onClick = { viewModel.restoreChange(record.id) }) {
                                    androidx.compose.material3.Icon(Icons.Rounded.Restore, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(Modifier.size(4.dp))
                                    Text("Restore")
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun DeviceCompatibilityCard(environment: RootEnvironment) {
    SafetyCard(title = "Device compatibility", subtitle = "Detected from this device") {
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            SafetyParsers.compatibilityBadges(environment).forEach { badge ->
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = MaterialTheme.colorScheme.secondaryContainer
                ) {
                    Column(modifier = Modifier.padding(horizontal = 12.dp, vertical = 9.dp)) {
                        Text(badge.label.uppercase(), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSecondaryContainer)
                        Text(badge.value, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.onSecondaryContainer)
                        Text(badge.detail, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSecondaryContainer)
                    }
                }
            }
        }
    }
}

@Composable
private fun SafetyCard(title: String, subtitle: String, content: @Composable () -> Unit) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.42f))
    ) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(9.dp)) {
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                Text(subtitle, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            content()
        }
    }
}

private fun formatBytes(bytes: Long): String = when {
    bytes >= 1024L * 1024L -> "%.1f MiB".format(bytes / (1024.0 * 1024.0))
    bytes >= 1024L -> "%.1f KiB".format(bytes / 1024.0)
    else -> "$bytes bytes"
}

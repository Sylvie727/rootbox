package dev.rootbox.app.ui.screens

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
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Extension
import androidx.compose.material.icons.rounded.FileDownload
import androidx.compose.material.icons.rounded.FileUpload
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Restore
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.Checkbox
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import dev.rootbox.app.core.ModuleInstallBackend
import dev.rootbox.app.ui.MainViewModel
import dev.rootbox.app.ui.RootBoxUiState
import dev.rootbox.app.ui.components.EmptyStateCard
import dev.rootbox.app.ui.components.MonospaceOutputBox
import dev.rootbox.app.ui.components.SectionHeader
import dev.rootbox.app.ui.components.StatusPill

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ModulesScreen(
    state: RootBoxUiState,
    viewModel: MainViewModel
) {
    var subTab by remember { mutableIntStateOf(0) }
    var allowDirectHosts by remember { mutableStateOf(false) }

    val installZipLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) viewModel.installModuleZipFromUri(uri)
    }

    val importHostsLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) viewModel.importHostsFromUri(uri, allowDirectHosts)
    }

    val exportHostsLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("text/plain")
    ) { uri ->
        if (uri != null) viewModel.exportHostsToUri(uri)
    }

    if (!state.environment.hasRoot) {
        Column(modifier = Modifier.fillMaxSize().padding(16.dp)) {
            EmptyStateCard(
                title = "Root Required",
                body = "Grant root access to manage Magisk / KernelSU / APatch modules and systemless hosts.",
                icon = Icons.Rounded.Shield,
                actionLabel = "Retry Probe",
                onAction = { viewModel.refreshEnvironment() }
            )
        }
        return
    }

    Column(modifier = Modifier.fillMaxSize()) {
        TabRow(selectedTabIndex = subTab) {
            Tab(selected = subTab == 0, onClick = { subTab = 0 }, text = { Text("Modules") })
            Tab(selected = subTab == 1, onClick = { subTab = 1 }, text = { Text("Hosts Manager") })
        }

        if (subTab == 0) {
            val backend = state.environment.capabilities.moduleInstallBackend
            val canInstallZip = backend == ModuleInstallBackend.MAGISK_CLI ||
                backend == ModuleInstallBackend.KSU_CLI ||
                backend == ModuleInstallBackend.APATCH_CLI

            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                item {
                    Card(modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(18.dp)) {
                        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text("Module Backend", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                            Text(
                                "${state.environment.manager.displayName} • Installer: ${backend.displayName}",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                Button(
                                    onClick = { installZipLauncher.launch(arrayOf("application/zip", "*/*")) },
                                    enabled = canInstallZip
                                ) {
                                    Icon(Icons.Rounded.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                                    Spacer(modifier = Modifier.width(4.dp))
                                    Text("Install ZIP")
                                }
                                OutlinedButton(onClick = { viewModel.refreshModules() }) {
                                    Icon(Icons.Rounded.Refresh, contentDescription = null, modifier = Modifier.size(18.dp))
                                    Spacer(modifier = Modifier.width(4.dp))
                                    Text("Refresh")
                                }
                            }
                        }
                    }
                }

                if (!state.environment.capabilities.hasAdbModulesDir) {
                    item {
                        EmptyStateCard(
                            title = "No Systemless Module Daemon Detected",
                            body = "This root method (${state.environment.manager.displayName}) does not expose /data/adb/modules. Script runner, monitor, app freezer, and universal settings still work completely.",
                            icon = Icons.Rounded.Extension
                        )
                    }
                } else if (state.modules.isEmpty() && !state.isLoadingModules) {
                    item {
                        EmptyStateCard(
                            title = "No Modules Installed",
                            body = "Install a Magisk, KernelSU, or APatch ZIP above, or enable Systemless Hosts from the Hosts Manager tab.",
                            icon = Icons.Rounded.Extension
                        )
                    }
                } else {
                    items(state.modules, key = { it.id }) { mod ->
                        Card(modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(16.dp)) {
                            Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                                        Text(mod.name, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                                        Text(
                                            "${mod.version} • by ${mod.author}",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                    Switch(
                                        checked = !mod.isDisabled,
                                        onCheckedChange = { viewModel.toggleModuleDisabled(mod) }
                                    )
                                }
                                if (mod.description.isNotBlank()) {
                                    Text(mod.description, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                                FlowRow(
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                    verticalArrangement = Arrangement.spacedBy(4.dp)
                                ) {
                                    StatusPill(mod.id, MaterialTheme.colorScheme.surfaceVariant, MaterialTheme.colorScheme.onSurfaceVariant)
                                    if (mod.isPendingRemove) {
                                        StatusPill("Pending removal", MaterialTheme.colorScheme.errorContainer, MaterialTheme.colorScheme.onErrorContainer)
                                    } else if (mod.isDisabled) {
                                        StatusPill("Disabled", MaterialTheme.colorScheme.secondaryContainer, MaterialTheme.colorScheme.onSecondaryContainer)
                                    } else {
                                        StatusPill("Active", MaterialTheme.colorScheme.primaryContainer, MaterialTheme.colorScheme.onPrimaryContainer)
                                    }
                                    if (mod.isPendingUpdate) {
                                        StatusPill("Update queued", MaterialTheme.colorScheme.tertiary.copy(alpha = 0.2f), MaterialTheme.colorScheme.onSurface)
                                    }
                                }
                                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                                    TextButton(onClick = { viewModel.toggleModuleRemove(mod) }) {
                                        Icon(
                                            imageVector = if (mod.isPendingRemove) Icons.Rounded.Restore else Icons.Rounded.Delete,
                                            contentDescription = null,
                                            modifier = Modifier.size(16.dp)
                                        )
                                        Spacer(modifier = Modifier.width(4.dp))
                                        Text(if (mod.isPendingRemove) "Undo Remove" else "Remove on Reboot")
                                    }
                                }
                            }
                        }
                    }
                }
            }
        } else {
            val hosts = state.hostsStatus
            var newIp by remember { mutableStateOf("0.0.0.0") }
            var newHost by remember { mutableStateOf("") }
            var searchHost by remember { mutableStateOf("") }

            val filteredEntries = remember(hosts.entries, searchHost) {
                if (searchHost.isBlank()) hosts.entries
                else hosts.entries.filter {
                    it.host.contains(searchHost, true) || it.ip.contains(searchHost, true)
                }
            }

            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                item {
                    Card(modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(18.dp)) {
                        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text("Hosts Status", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                                    Text(hosts.activePath, fontFamily = FontFamily.Monospace, style = MaterialTheme.typography.labelSmall)
                                }
                                StatusPill(
                                    text = if (hosts.isSystemless) "Systemless" else "Direct /system",
                                    containerColor = if (hosts.isSystemless) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.tertiary.copy(alpha = 0.2f),
                                    contentColor = if (hosts.isSystemless) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurface
                                )
                            }
                            Text(
                                "${hosts.totalLines} lines • ${hosts.blockedCount} blocked hostnames" +
                                    if (hosts.hasBackup) " • Backup saved" else "",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )

                            if (!hosts.isSystemless && hosts.systemlessAvailable) {
                                Button(onClick = { viewModel.enableSystemlessHosts() }) {
                                    Text("Enable Systemless Hosts Module")
                                }
                            } else if (!hosts.isSystemless) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Checkbox(checked = allowDirectHosts, onCheckedChange = { allowDirectHosts = it })
                                    Text(
                                        "Allow direct /system/etc/hosts write (no module dir found)",
                                        style = MaterialTheme.typography.bodySmall
                                    )
                                }
                            }

                            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                OutlinedButton(onClick = { importHostsLauncher.launch(arrayOf("text/plain", "*/*")) }) {
                                    Icon(Icons.Rounded.FileUpload, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(modifier = Modifier.width(4.dp))
                                    Text("Import Hosts")
                                }
                                OutlinedButton(onClick = { exportHostsLauncher.launch("hosts.txt") }) {
                                    Icon(Icons.Rounded.FileDownload, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(modifier = Modifier.width(4.dp))
                                    Text("Export")
                                }
                                OutlinedButton(onClick = { viewModel.restoreHostsBackup(allowDirectHosts) }) {
                                    Text("Restore Default")
                                }
                            }
                        }
                    }
                }

                item {
                    Card(modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(18.dp)) {
                        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text("Add Host Rule", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                OutlinedTextField(
                                    value = newIp,
                                    onValueChange = { newIp = it },
                                    label = { Text("IP") },
                                    singleLine = true,
                                    modifier = Modifier.weight(0.38f)
                                )
                                OutlinedTextField(
                                    value = newHost,
                                    onValueChange = { newHost = it },
                                    label = { Text("Domain") },
                                    placeholder = { Text("ads.example.com") },
                                    singleLine = true,
                                    modifier = Modifier.weight(0.62f)
                                )
                            }
                            Button(
                                onClick = {
                                    viewModel.addHostsRule(newIp, newHost, allowDirectHosts)
                                    newHost = ""
                                },
                                enabled = newHost.isNotBlank()
                            ) { Text("Add Rule") }
                        }
                    }
                }

                item {
                    SectionHeader("Entries (showing up to 300)")
                    OutlinedTextField(
                        value = searchHost,
                        onValueChange = { searchHost = it },
                        placeholder = { Text("Search host entries…") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                }

                itemsIndexed(
                    items = filteredEntries,
                    key = { idx, entry -> "${idx}:${entry.ip}:${entry.host}" }
                ) { _, entry ->
                    Card(modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(12.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(entry.host, fontFamily = FontFamily.Monospace, style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.Medium)
                                Text(entry.ip, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            if (entry.host != "localhost" && entry.host != "ip6-localhost") {
                                IconButton(onClick = { viewModel.deleteHostsRule(entry.host, allowDirectHosts) }) {
                                    Icon(Icons.Rounded.Delete, contentDescription = "Remove rule")
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    state.lastModuleInstallLog?.let { log ->
        AlertDialog(
            onDismissRequest = { viewModel.dismissModuleInstallLog() },
            title = { Text("Module Installer Output") },
            text = { MonospaceOutputBox(log, maxHeightDp = 300) },
            confirmButton = {
                Button(onClick = { viewModel.dismissModuleInstallLog() }) { Text("Done") }
            }
        )
    }
}

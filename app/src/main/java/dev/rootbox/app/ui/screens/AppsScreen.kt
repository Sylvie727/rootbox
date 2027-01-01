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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.FileDownload
import androidx.compose.material.icons.rounded.FileUpload
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.rootbox.app.features.apps.AppFilter
import dev.rootbox.app.features.apps.AppRiskLevel
import dev.rootbox.app.features.apps.ManagedApp
import dev.rootbox.app.ui.MainViewModel
import dev.rootbox.app.ui.RootBoxUiState
import dev.rootbox.app.ui.components.ConfirmActionDialog
import dev.rootbox.app.ui.components.EmptyStateCard
import dev.rootbox.app.ui.components.StatusPill

@OptIn(ExperimentalLayoutApi::class, ExperimentalMaterial3Api::class)
@Composable
fun AppsScreen(
    state: RootBoxUiState,
    viewModel: MainViewModel
) {
    val context = LocalContext.current
    var selectedApp by remember { mutableStateOf<ManagedApp?>(null) }
    var pendingCriticalAction by remember { mutableStateOf<Pair<ManagedApp, String>?>(null) }
    var sortMode by remember { mutableStateOf("SAFE_FIRST") } // SAFE_FIRST, RISK_FIRST, NAME

    val exportBackupLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/json")
    ) { uri ->
        if (uri != null) viewModel.exportFrozenBackup(uri)
    }

    val importBackupLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) viewModel.importFrozenBackup(uri)
    }

    if (!state.environment.hasRoot) {
        Column(modifier = Modifier.fillMaxSize().padding(16.dp)) {
            EmptyStateCard(
                title = "Root Required",
                body = "Grant root access to freeze apps, clear caches, and safely debloat packages for user 0.",
                icon = Icons.Rounded.Shield,
                actionLabel = "Retry Probe",
                onAction = { viewModel.refreshEnvironment() }
            )
        }
        return
    }

    val filteredApps = remember(state.apps, state.appFilter, state.appSearch) {
        val base = state.apps.filter { app ->
            val matchesFilter = when (state.appFilter) {
                AppFilter.ALL -> true
                AppFilter.USER -> !app.isSystem && !app.isUninstalledForUser0
                AppFilter.SYSTEM -> app.isSystem && !app.isUninstalledForUser0
                AppFilter.FROZEN -> app.isDisabled && !app.isUninstalledForUser0
                AppFilter.UNINSTALLED -> app.isUninstalledForUser0
            }
            val q = state.appSearch.trim()
            val matchesQuery = q.isEmpty() ||
                app.label.contains(q, ignoreCase = true) ||
                app.packageName.contains(q, ignoreCase = true)
            matchesFilter && matchesQuery
        }
        when (sortMode) {
            "SAFE_FIRST" -> base.sortedWith(compareBy({ it.riskLevel.ordinal }, { it.label.lowercase() }))
            "RISK_FIRST" -> base.sortedWith(compareByDescending<ManagedApp> { it.riskLevel.ordinal }.thenBy { it.label.lowercase() })
            else -> base.sortedBy { it.label.lowercase() }
        }
    }

    Column(modifier = Modifier.fillMaxSize().padding(horizontal = 14.dp, vertical = 10.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            OutlinedTextField(
                value = state.appSearch,
                onValueChange = { viewModel.setAppSearch(it) },
                placeholder = { Text("Search apps or packages…") },
                singleLine = true,
                modifier = Modifier.weight(1f)
            )
            IconButton(onClick = { viewModel.refreshApps() }) {
                Icon(Icons.Rounded.Refresh, contentDescription = "Refresh apps")
            }
            IconButton(onClick = { exportBackupLauncher.launch("rootbox-apps-backup.json") }) {
                Icon(Icons.Rounded.FileDownload, contentDescription = "Export backup")
            }
            IconButton(onClick = { importBackupLauncher.launch(arrayOf("application/json", "*/*")) }) {
                Icon(Icons.Rounded.FileUpload, contentDescription = "Import backup")
            }
        }

        Spacer(modifier = Modifier.height(6.dp))
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            AppFilter.entries.forEach { filter ->
                FilterChip(
                    selected = state.appFilter == filter,
                    onClick = { viewModel.setAppFilter(filter) },
                    label = { Text(filter.label) }
                )
            }
        }
        Spacer(modifier = Modifier.height(4.dp))
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(
                "Sort:",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.align(Alignment.CenterVertically)
            )
            listOf("SAFE_FIRST" to "Safe → Danger", "RISK_FIRST" to "Danger → Safe", "NAME" to "A–Z").forEach { (id, lbl) ->
                FilterChip(
                    selected = sortMode == id,
                    onClick = { sortMode = id },
                    label = { Text(lbl) }
                )
            }
        }

        if (state.isLoadingApps) {
            Spacer(modifier = Modifier.height(6.dp))
            LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
        }

        Spacer(modifier = Modifier.height(6.dp))
        Text(
            "${filteredApps.size} packages • Tap an app for freeze / debloat actions",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Spacer(modifier = Modifier.height(6.dp))

        LazyColumn(
            modifier = Modifier.weight(1f),
            contentPadding = PaddingValues(bottom = 12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            items(filteredApps, key = { it.packageName }) { app ->
                val riskColors = when (app.riskLevel) {
                    AppRiskLevel.CRITICAL -> MaterialTheme.colorScheme.errorContainer to MaterialTheme.colorScheme.onErrorContainer
                    AppRiskLevel.CAUTION -> MaterialTheme.colorScheme.tertiary.copy(alpha = 0.2f) to MaterialTheme.colorScheme.onSurface
                    AppRiskLevel.STANDARD -> MaterialTheme.colorScheme.surfaceVariant to MaterialTheme.colorScheme.onSurfaceVariant
                    AppRiskLevel.SAFE_OPTIONAL -> MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.7f) to MaterialTheme.colorScheme.onPrimaryContainer
                }
                Card(
                    modifier = Modifier.fillMaxWidth().clickable { selectedApp = app },
                    shape = RoundedCornerShape(14.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(12.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                            Text(
                                app.label,
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                app.packageName,
                                style = MaterialTheme.typography.labelSmall,
                                fontFamily = FontFamily.Monospace,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                            when {
                                app.isUninstalledForUser0 -> StatusPill("Uninstalled", MaterialTheme.colorScheme.errorContainer, MaterialTheme.colorScheme.onErrorContainer)
                                app.isDisabled -> StatusPill("Frozen", MaterialTheme.colorScheme.secondaryContainer, MaterialTheme.colorScheme.onSecondaryContainer)
                                app.isSystem -> StatusPill(app.riskLevel.label, riskColors.first, riskColors.second)
                                else -> StatusPill("User", MaterialTheme.colorScheme.surfaceVariant, MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                    }
                }
            }
        }
    }

    selectedApp?.let { app ->
        ModalBottomSheet(onDismissRequest = { selectedApp = null }) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp)
                    .padding(bottom = 28.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text(app.label, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                Text(app.packageName, fontFamily = FontFamily.Monospace, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                if (app.apkPath.isNotBlank()) {
                    Text(app.apkPath, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                StatusPill(
                    text = "${if (app.isSystem) "System" else "User"} • ${app.riskLevel.label}: ${app.riskReason}",
                    containerColor = if (app.riskLevel == AppRiskLevel.CRITICAL) MaterialTheme.colorScheme.errorContainer else MaterialTheme.colorScheme.surfaceVariant,
                    contentColor = if (app.riskLevel == AppRiskLevel.CRITICAL) MaterialTheme.colorScheme.onErrorContainer else MaterialTheme.colorScheme.onSurfaceVariant
                )

                Spacer(modifier = Modifier.height(4.dp))

                if (app.isUninstalledForUser0) {
                    Button(
                        onClick = {
                            selectedApp = null
                            viewModel.restoreAppForUser0(app.packageName, app.label)
                        },
                        modifier = Modifier.fillMaxWidth()
                    ) { Text("Restore App for User 0") }
                } else {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                        Button(
                            onClick = {
                                if (!app.isDisabled && app.riskLevel == AppRiskLevel.CRITICAL) {
                                    selectedApp = null
                                    pendingCriticalAction = app to "FREEZE"
                                } else {
                                    selectedApp = null
                                    viewModel.toggleFreezeApp(app)
                                }
                            },
                            modifier = Modifier.weight(1f)
                        ) {
                            Text(if (app.isDisabled) "Unfreeze" else "Freeze")
                        }
                        OutlinedButton(
                            onClick = {
                                selectedApp = null
                                viewModel.forceStopApp(app)
                            },
                            modifier = Modifier.weight(1f)
                        ) {
                            Text("Force Stop")
                        }
                    }

                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                        OutlinedButton(
                            onClick = {
                                selectedApp = null
                                viewModel.clearAppCache(app)
                            },
                            modifier = Modifier.weight(1f)
                        ) {
                            Text("Clear Cache")
                        }
                        OutlinedButton(
                            onClick = {
                                val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                                cm.setPrimaryClip(ClipData.newPlainText("Package", app.packageName))
                            },
                            modifier = Modifier.weight(1f)
                        ) {
                            Text("Copy Package")
                        }
                    }

                    Button(
                        onClick = {
                            selectedApp = null
                            pendingCriticalAction = app to "UNINSTALL"
                        },
                        colors = ButtonDefaults.buttonColors(
                            containerColor = MaterialTheme.colorScheme.errorContainer,
                            contentColor = MaterialTheme.colorScheme.onErrorContainer
                        ),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text("Uninstall for User 0 (Reversible)")
                    }
                }
            }
        }
    }

    pendingCriticalAction?.let { (app, action) ->
        val isFreeze = action == "FREEZE"
        val title = if (isFreeze) "Freeze Protected App?" else "Uninstall ${app.label} for User 0?"
        val msg = if (isFreeze) {
            "${app.packageName} is flagged as a critical OS component. Freezing it can cause crashes or bootloops."
        } else {
            "Removes ${app.packageName} for user 0 only (keeps APK in /system so you can restore anytime via RootBox)." +
                if (app.riskLevel == AppRiskLevel.CRITICAL) "\n\nWARNING: This package is marked CRITICAL — removing it can break Android." else ""
        }
        ConfirmActionDialog(
            title = title,
            message = msg,
            confirmLabel = if (isFreeze) "Freeze Anyway" else "Uninstall (User 0)",
            isDestructive = true,
            onConfirm = {
                pendingCriticalAction = null
                if (isFreeze) viewModel.toggleFreezeApp(app)
                else viewModel.uninstallAppForUser0(app)
            },
            onDismiss = { pendingCriticalAction = null }
        )
    }
}

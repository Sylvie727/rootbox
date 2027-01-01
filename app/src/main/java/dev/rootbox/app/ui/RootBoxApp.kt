package dev.rootbox.app.ui

import android.app.Activity
import android.content.Intent
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Build
import androidx.compose.material.icons.rounded.Dashboard
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.MonitorHeart
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material.icons.rounded.PowerSettingsNew
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Terminal
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.rootbox.app.core.PowerAction
import dev.rootbox.app.core.SuConfig
import dev.rootbox.app.core.SuInvocationMode
import dev.rootbox.app.ui.components.ConfirmActionDialog
import dev.rootbox.app.ui.components.StatusPill
import dev.rootbox.app.ui.screens.AccessDeniedScreen
import dev.rootbox.app.ui.screens.CustomizationScreen
import dev.rootbox.app.ui.screens.DashboardScreen
import dev.rootbox.app.ui.screens.FilesScreen
import dev.rootbox.app.ui.screens.MonitorScreen
import dev.rootbox.app.ui.screens.ToolsHubScreen

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun RootBoxApp(viewModel: MainViewModel) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val snackbarHostState = remember { SnackbarHostState() }
    val context = LocalContext.current

    var showSuConfigDialog by remember { mutableStateOf(false) }
    var showPowerDialog by remember { mutableStateOf(false) }
    var pendingPowerAction by remember { mutableStateOf<PowerAction?>(null) }

    val isRootMissing = state.hasCompletedInitialProbe && !state.environment.hasRoot

    val restartApp: () -> Unit = {
        val launchIntent = context.packageManager.getLaunchIntentForPackage(context.packageName)
        if (launchIntent != null) {
            launchIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
            context.startActivity(launchIntent)
        }
        (context as? Activity)?.finishAffinity()
        Runtime.getRuntime().exit(0)
    }

    LaunchedEffect(state.snackbarMessage) {
        val msg = state.snackbarMessage ?: return@LaunchedEffect
        snackbarHostState.showSnackbar(msg)
        viewModel.clearSnackbar()
    }

    Scaffold(
        snackbarHost = { SnackbarHost(snackbarHostState) },
        topBar = {
            TopAppBar(
                title = {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(
                            text = "RootBox",
                            fontWeight = FontWeight.Bold
                        )
                        if (state.environment.hasRoot) {
                            StatusPill(
                                text = state.environment.manager.displayName,
                                containerColor = MaterialTheme.colorScheme.primaryContainer,
                                contentColor = MaterialTheme.colorScheme.onPrimaryContainer
                            )
                        }
                    }
                },
                actions = {
                    IconButton(onClick = { showSuConfigDialog = true }) {
                        Icon(Icons.Rounded.Terminal, contentDescription = "Su Settings")
                    }
                    IconButton(onClick = { viewModel.refreshEnvironment() }) {
                        if (state.isRefreshingRoot) {
                            CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                        } else {
                            Icon(Icons.Rounded.Refresh, contentDescription = "Refresh Root")
                        }
                    }
                    if (state.environment.hasRoot) {
                        IconButton(onClick = { showPowerDialog = true }) {
                            Icon(Icons.Rounded.PowerSettingsNew, contentDescription = "Power Menu")
                        }
                    }
                }
            )
        },
        bottomBar = {
            if (state.environment.hasRoot) {
                NavigationBar {
                    RootBoxTab.entries.forEach { tab ->
                        val icon = when (tab) {
                            RootBoxTab.HOME -> Icons.Rounded.Dashboard
                            RootBoxTab.MONITOR -> Icons.Rounded.MonitorHeart
                            RootBoxTab.FILES -> Icons.Rounded.Folder
                            RootBoxTab.CUSTOM -> Icons.Rounded.Palette
                            RootBoxTab.TOOLS -> Icons.Rounded.Build
                        }
                        NavigationBarItem(
                            selected = state.selectedTab == tab,
                            onClick = { viewModel.selectTab(tab) },
                            icon = { Icon(icon, contentDescription = tab.label) },
                            label = { Text(tab.label, maxLines = 1) }
                        )
                    }
                }
            }
        }
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
        ) {
            if (state.pendingReboot) {
                Surface(
                    color = MaterialTheme.colorScheme.tertiary.copy(alpha = 0.16f),
                    contentColor = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 8.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "Reboot needed to apply module changes",
                            style = MaterialTheme.typography.bodySmall,
                            fontWeight = FontWeight.Medium,
                            modifier = Modifier.weight(1f)
                        )
                        TextButton(onClick = { pendingPowerAction = PowerAction.REBOOT }) {
                            Text("Reboot")
                        }
                    }
                }
            }

            if (state.busyActionLabel != null) {
                Surface(
                    color = MaterialTheme.colorScheme.secondaryContainer,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                        Text(state.busyActionLabel.orEmpty(), style = MaterialTheme.typography.bodySmall)
                    }
                }
            }

            Box(modifier = Modifier.weight(1f)) {
                when {
                    !state.hasCompletedInitialProbe -> {
                        Column(
                            modifier = Modifier.fillMaxSize(),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.Center
                        ) {
                            CircularProgressIndicator()
                            Spacer(modifier = Modifier.height(14.dp))
                            Text(
                                text = "Checking root access…",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                    isRootMissing -> {
                        AccessDeniedScreen(
                            diagnosticMessage = state.environment.diagnosticMessage,
                            isChecking = state.isRefreshingRoot,
                            onRestartApp = restartApp,
                            onRetryProbe = { viewModel.refreshEnvironment() },
                            onOpenSuConfig = { showSuConfigDialog = true }
                        )
                    }
                    else -> when (state.selectedTab) {
                        RootBoxTab.HOME -> DashboardScreen(
                            state = state,
                            viewModel = viewModel,
                            onOpenSuConfig = { showSuConfigDialog = true },
                            onOpenPowerMenu = { showPowerDialog = true },
                            onJumpToTab = { viewModel.selectTab(it) }
                        )
                        RootBoxTab.MONITOR -> MonitorScreen(state = state, viewModel = viewModel)
                        RootBoxTab.FILES -> FilesScreen(state = state, viewModel = viewModel)
                        RootBoxTab.CUSTOM -> CustomizationScreen(state = state, viewModel = viewModel)
                        RootBoxTab.TOOLS -> ToolsHubScreen(state = state, viewModel = viewModel)
                    }
                }
            }
        }
    }

    if (showSuConfigDialog) {
        SuConfigDialog(
            current = state.suConfig,
            activePath = state.environment.activeSuPath,
            activeInvocation = state.environment.activeSuInvocation,
            onSave = {
                viewModel.updateSuConfig(it)
                showSuConfigDialog = false
            },
            onDismiss = { showSuConfigDialog = false }
        )
    }

    if (showPowerDialog) {
        AlertDialog(
            onDismissRequest = { showPowerDialog = false },
            title = { Text("Power Menu") },
            text = {
                Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                    PowerAction.entries.forEachIndexed { idx, action ->
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    showPowerDialog = false
                                    pendingPowerAction = action
                                }
                                .padding(vertical = 10.dp)
                        ) {
                            Text(
                                text = action.label,
                                style = MaterialTheme.typography.bodyLarge,
                                fontWeight = FontWeight.Medium,
                                color = if (action == PowerAction.SHUTDOWN) {
                                    MaterialTheme.colorScheme.error
                                } else {
                                    MaterialTheme.colorScheme.onSurface
                                }
                            )
                            Text(
                                text = action.subtitle,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        if (idx < PowerAction.entries.lastIndex) {
                            HorizontalDivider()
                        }
                    }
                }
            },
            confirmButton = {},
            dismissButton = {
                TextButton(onClick = { showPowerDialog = false }) { Text("Close") }
            }
        )
    }

    pendingPowerAction?.let { action ->
        ConfirmActionDialog(
            title = "Confirm ${action.label}",
            message = "${action.subtitle}\n\nCommand: ${action.command}",
            confirmLabel = action.label,
            isDestructive = action == PowerAction.SHUTDOWN,
            onConfirm = {
                pendingPowerAction = null
                viewModel.executePowerAction(action)
            },
            onDismiss = { pendingPowerAction = null }
        )
    }
}

@Composable
private fun SuConfigDialog(
    current: SuConfig,
    activePath: String,
    activeInvocation: String,
    onSave: (SuConfig) -> Unit,
    onDismiss: () -> Unit
) {
    var customPath by remember { mutableStateOf(current.customSuPath) }
    var selectedMode by remember { mutableStateOf(current.invocationMode) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Universal Root (su) Settings") },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                if (activeInvocation.isNotBlank()) {
                    Surface(
                        color = MaterialTheme.colorScheme.surfaceVariant,
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(modifier = Modifier.padding(10.dp)) {
                            Text("Active root command", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            Text(activeInvocation, style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.SemiBold)
                            if (activePath.isNotBlank()) {
                                Text("Binary: $activePath", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                    }
                }

                OutlinedTextField(
                    value = customPath,
                    onValueChange = { customPath = it },
                    label = { Text("Custom su binary path (optional)") },
                    placeholder = { Text("Leave blank for auto-discovery") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )

                Text(
                    text = "Invocation mode",
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.SemiBold
                )

                SuInvocationMode.entries.forEach { mode ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { selectedMode = mode }
                            .padding(vertical = 2.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        RadioButton(selected = selectedMode == mode, onClick = { selectedMode = mode })
                        Spacer(modifier = Modifier.width(6.dp))
                        Column {
                            Text(mode.displayName, style = MaterialTheme.typography.bodyMedium)
                            Text(mode.flagSummary, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
            }
        },
        confirmButton = {
            Button(onClick = { onSave(SuConfig(customSuPath = customPath.trim(), invocationMode = selectedMode)) }) {
                Text("Apply & Probe")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        }
    )
}

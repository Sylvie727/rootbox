package dev.rootbox.app.ui.screens

import android.graphics.BitmapFactory
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.FontDownload
import androidx.compose.material.icons.rounded.Movie
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Restore
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.rootbox.app.features.customization.bootanim.BootAnimModuleStatus
import dev.rootbox.app.features.customization.bootanim.ImportedBootAnim
import dev.rootbox.app.features.customization.fonts.FontModuleStatus
import dev.rootbox.app.features.customization.fonts.FontSlot
import dev.rootbox.app.features.customization.fonts.FontTargetPlanner
import dev.rootbox.app.features.customization.fonts.ImportedFont
import dev.rootbox.app.features.files.FileExplorerParsers
import dev.rootbox.app.ui.CustomSubTab
import dev.rootbox.app.ui.MainViewModel
import dev.rootbox.app.ui.RootBoxUiState
import dev.rootbox.app.ui.components.ConfirmActionDialog
import dev.rootbox.app.ui.components.EmptyStateCard
import dev.rootbox.app.ui.components.FontPreviewCard
import dev.rootbox.app.ui.components.SectionHeader
import dev.rootbox.app.ui.components.StatusPill
import java.io.File
import java.util.Locale

@Composable
fun CustomizationScreen(
    state: RootBoxUiState,
    viewModel: MainViewModel
) {
    LaunchedEffect(state.customSubTab) {
        when (state.customSubTab) {
            CustomSubTab.FONTS -> if (!state.fontEnv.isProbed) viewModel.refreshFontEnvironment()
            CustomSubTab.BOOT_ANIM -> if (!state.bootAnimEnv.isProbed) viewModel.refreshBootAnimEnvironment()
            CustomSubTab.DISPLAY -> Unit
        }
    }

    Column(modifier = Modifier.fillMaxSize()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            CustomSubTab.entries.forEach { sub ->
                FilterChip(
                    selected = state.customSubTab == sub,
                    onClick = { viewModel.selectCustomSubTab(sub) },
                    label = { Text(sub.label, maxLines = 1) }
                )
            }
        }

        when (state.customSubTab) {
            CustomSubTab.FONTS -> FontsSubScreen(state = state, viewModel = viewModel)
            CustomSubTab.BOOT_ANIM -> BootAnimSubScreen(state = state, viewModel = viewModel)
            CustomSubTab.DISPLAY -> DisplaySubScreen(state = state, viewModel = viewModel)
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun FontsSubScreen(
    state: RootBoxUiState,
    viewModel: MainViewModel
) {
    var sampleText by remember { mutableStateOf("The quick brown fox jumps over the lazy dog.") }
    var sampleSize by remember { mutableFloatStateOf(18f) }
    var showRestoreConfirm by remember { mutableStateOf(false) }

    val importLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) viewModel.importFontFromUri(uri)
    }

    val exportZipLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/zip")) { uri ->
        if (uri != null) viewModel.exportFontModuleZip(uri)
    }

    val selectedFont = state.fontLibrary.firstOrNull {
        if (state.fontConfig.quickMode) it.id == state.fontConfig.quickFontId
        else it.id == state.fontConfig.slotAssignments[FontSlot.REGULAR]
    } ?: state.fontLibrary.firstOrNull()

    val plannedCount = remember(state.fontConfig, state.fontLibrary, state.fontEnv.detectedTargets) {
        FontTargetPlanner.planReplacements(
            config = state.fontConfig,
            library = state.fontLibrary,
            availableTargets = state.fontEnv.detectedTargets.ifEmpty { FontTargetPlanner.fallbackTargets() }
        ).size
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        // Active status card
        item {
            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(20.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f))
            ) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("Systemless Font Changer", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                            Text("Powered by TypeRoot • Magisk / KSU / APatch", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        IconButton(onClick = { viewModel.refreshFontEnvironment() }) {
                            Icon(Icons.Rounded.Refresh, contentDescription = "Refresh font status")
                        }
                    }

                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        StatusPill(state.fontEnv.status.label, MaterialTheme.colorScheme.surface, MaterialTheme.colorScheme.primary)
                        state.fontEnv.oemFontFamily?.let {
                            StatusPill(it, MaterialTheme.colorScheme.surface, MaterialTheme.colorScheme.onSurface)
                        }
                        if (state.fontEnv.hasStockBackup) {
                            StatusPill("Stock fonts.xml backed up", MaterialTheme.colorScheme.surface, MaterialTheme.colorScheme.onSurface)
                        }
                    }

                    state.fontEnv.activeModule?.let { info ->
                        Text(
                            text = "Active: ${info.fontName} (${info.fileCount} files • ${info.modeLabel})",
                            style = MaterialTheme.typography.bodySmall
                        )
                    }

                    if (state.fontEnv.status != FontModuleStatus.NOT_INSTALLED) {
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            val isDisabled = state.fontEnv.status == FontModuleStatus.DISABLED
                            OutlinedButton(
                                onClick = { viewModel.setFontModuleEnabled(isDisabled) },
                                modifier = Modifier.weight(1f)
                            ) {
                                Text(if (isDisabled) "Enable" else "Disable")
                            }
                            OutlinedButton(
                                onClick = { showRestoreConfirm = true },
                                modifier = Modifier.weight(1f)
                            ) {
                                Icon(Icons.Rounded.Restore, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(4.dp))
                                Text("Stock")
                            }
                        }
                    }
                }
            }
        }

        // Live preview card
        item {
            FontPreviewCard(
                font = selectedFont,
                sampleText = sampleText,
                sampleSizeSp = sampleSize,
                onSampleTextChange = { sampleText = it },
                onSampleSizeChange = { sampleSize = it }
            )
        }

        // Library header + import
        item {
            SectionHeader(
                title = "Font Library (${state.fontLibrary.size})",
                subtitle = "Verified .ttf and .otf files stored locally offline",
                trailing = {
                    Button(onClick = { importLauncher.launch(arrayOf("*/*")) }) {
                        Icon(Icons.Rounded.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("Import")
                    }
                }
            )
        }

        if (state.fontLibrary.isEmpty()) {
            item {
                EmptyStateCard(
                    title = "No Fonts Imported",
                    body = "Import any .ttf or .otf font file (or tap one inside the Files tab) to preview and apply it systemlessly.",
                    icon = Icons.Rounded.FontDownload,
                    actionLabel = "Import .ttf / .otf",
                    onAction = { importLauncher.launch(arrayOf("*/*")) }
                )
            }
        } else {
            items(state.fontLibrary, key = { it.id }) { font ->
                val isSelected = if (state.fontConfig.quickMode) {
                    state.fontConfig.quickFontId == font.id
                } else {
                    state.fontConfig.slotAssignments[FontSlot.REGULAR] == font.id
                }
                FontLibraryRow(
                    font = font,
                    selected = isSelected,
                    onSelect = { viewModel.selectQuickFont(font.id) },
                    onDelete = { viewModel.deleteFont(font.id) }
                )
            }
        }

        // Mode & Target options
        item {
            Card(modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(18.dp)) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Apply Mode & Targets", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilterChip(
                            selected = state.fontConfig.quickMode,
                            onClick = { viewModel.setFontQuickMode(true) },
                            label = { Text("Quick (All)") }
                        )
                        FilterChip(
                            selected = !state.fontConfig.quickMode,
                            onClick = { viewModel.setFontQuickMode(false) },
                            label = { Text("Advanced Slots") }
                        )
                    }

                    if (!state.fontConfig.quickMode && state.fontLibrary.isNotEmpty()) {
                        FontSlot.entries.forEach { slot ->
                            SlotPickerRow(
                                slot = slot,
                                selectedId = state.fontConfig.slotAssignments[slot],
                                library = state.fontLibrary,
                                onPick = { fontId -> viewModel.setFontSlotAssignment(slot, fontId) }
                            )
                        }
                    }

                    ToggleLine("System UI (Roboto)", state.fontConfig.includeSystemUi) {
                        viewModel.updateFontTargets(systemUi = it)
                    }
                    ToggleLine("OEM Brand (Google Sans, MiSans, One UI)", state.fontConfig.includeOemBrandFonts) {
                        viewModel.updateFontTargets(oem = it)
                    }
                    ToggleLine("Monospace fonts", state.fontConfig.includeMonospace) {
                        viewModel.updateFontTargets(mono = it)
                    }
                    ToggleLine("Lock screen clock font", state.fontConfig.includeLockClock) {
                        viewModel.updateFontTargets(clock = it)
                    }

                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                        Button(
                            onClick = { viewModel.applyFontSystemlessly() },
                            enabled = plannedCount > 0,
                            modifier = Modifier.weight(1f)
                        ) {
                            Text("Apply ($plannedCount)")
                        }
                        OutlinedButton(
                            onClick = { exportZipLauncher.launch("RootBox-Font-Module.zip") },
                            enabled = plannedCount > 0,
                            modifier = Modifier.weight(1f)
                        ) {
                            Icon(Icons.Rounded.Download, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("Export ZIP")
                        }
                    }
                }
            }
        }
    }

    if (showRestoreConfirm) {
        ConfirmActionDialog(
            title = "Restore Stock Fonts?",
            message = "Removes the systemless font module (/data/adb/modules/typeroot_font). Reboot to return to stock fonts.",
            confirmLabel = "Restore Stock",
            isDestructive = true,
            onConfirm = { showRestoreConfirm = false; viewModel.restoreStockFonts() },
            onDismiss = { showRestoreConfirm = false }
        )
    }
}

@Composable
private fun FontLibraryRow(
    font: ImportedFont,
    selected: Boolean,
    onSelect: () -> Unit,
    onDelete: () -> Unit
) {
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onSelect),
        shape = RoundedCornerShape(14.dp),
        colors = CardDefaults.cardColors(
            containerColor = if (selected) MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.65f)
            else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f)
        )
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Icon(
                imageVector = if (selected) Icons.Rounded.CheckCircle else Icons.Rounded.FontDownload,
                contentDescription = null,
                tint = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
            )
            Column(modifier = Modifier.weight(1f)) {
                Text(font.displayName, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(
                    "${font.styleLabel} • ${font.metadata.format.label} • ${FileExplorerParsers.formatFileSize(font.metadata.fileSizeBytes)}",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            IconButton(onClick = onDelete, modifier = Modifier.size(32.dp)) {
                Icon(Icons.Rounded.Delete, contentDescription = "Delete font", modifier = Modifier.size(18.dp))
            }
        }
    }
}

@Composable
private fun SlotPickerRow(
    slot: FontSlot,
    selectedId: String?,
    library: List<ImportedFont>,
    onPick: (String?) -> Unit
) {
    var expanded by remember { mutableStateOf(false) }
    val selectedName = library.firstOrNull { it.id == selectedId }?.displayName ?: if (slot.required) "Select…" else "Fallback to Regular"
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable { expanded = true }
            .padding(vertical = 4.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(slot.label, style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.Medium)
            Text(slot.description, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Box {
            StatusPill(selectedName, MaterialTheme.colorScheme.surfaceVariant, MaterialTheme.colorScheme.onSurface)
            DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
                if (!slot.required) {
                    DropdownMenuItem(text = { Text("Fallback to Regular") }, onClick = { onPick(null); expanded = false })
                }
                library.forEach { font ->
                    DropdownMenuItem(
                        text = { Text("${font.displayName} (${font.styleLabel})") },
                        onClick = { onPick(font.id); expanded = false }
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun BootAnimSubScreen(
    state: RootBoxUiState,
    viewModel: MainViewModel
) {
    var showRestoreConfirm by remember { mutableStateOf(false) }
    val importLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) viewModel.importBootAnimFromUri(uri)
    }
    val exportZipLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/zip")) { uri ->
        val selected = state.bootAnimLibrary.firstOrNull { it.id == state.selectedBootAnimId }
        if (uri != null && selected != null) viewModel.exportBootAnimModuleZip(selected, uri)
    }

    val selectedItem = state.bootAnimLibrary.firstOrNull { it.id == state.selectedBootAnimId }
        ?: state.bootAnimLibrary.firstOrNull()

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(20.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f))
            ) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("Systemless Boot Animation", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                            Text("Auto-validates desc.txt & repacks as STORED", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        IconButton(onClick = { viewModel.refreshBootAnimEnvironment() }) {
                            Icon(Icons.Rounded.Refresh, contentDescription = "Refresh bootanim status")
                        }
                    }

                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        StatusPill(state.bootAnimEnv.status.label, MaterialTheme.colorScheme.surface, MaterialTheme.colorScheme.primary)
                        StatusPill("Target: ${state.bootAnimEnv.detectedTargetPath}", MaterialTheme.colorScheme.surface, MaterialTheme.colorScheme.onSurface)
                    }

                    state.bootAnimEnv.activeModule?.let { info ->
                        Text(
                            text = "Active: ${info.name} (${info.resolution} @ ${info.fps} FPS)",
                            style = MaterialTheme.typography.bodySmall
                        )
                    }

                    if (state.bootAnimEnv.status != BootAnimModuleStatus.NOT_INSTALLED) {
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            val isDisabled = state.bootAnimEnv.status == BootAnimModuleStatus.DISABLED
                            OutlinedButton(
                                onClick = { viewModel.setBootAnimModuleEnabled(isDisabled) },
                                modifier = Modifier.weight(1f)
                            ) {
                                Text(if (isDisabled) "Enable" else "Disable")
                            }
                            OutlinedButton(
                                onClick = { showRestoreConfirm = true },
                                modifier = Modifier.weight(1f)
                            ) {
                                Icon(Icons.Rounded.Restore, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(4.dp))
                                Text("Stock")
                            }
                        }
                    }
                }
            }
        }

        // Selected preview card
        selectedItem?.let { item ->
            item {
                BootAnimPreviewCard(
                    item = item,
                    targetPath = state.bootAnimEnv.detectedTargetPath,
                    onApply = { viewModel.applyBootAnimSystemlessly(item) },
                    onExportZip = { exportZipLauncher.launch("RootBox-BootAnim-Module.zip") }
                )
            }
        }

        item {
            SectionHeader(
                title = "Boot Animation Library (${state.bootAnimLibrary.size})",
                subtitle = "Valid bootanimation.zip packages stored uncompressed",
                trailing = {
                    Button(onClick = { importLauncher.launch(arrayOf("application/zip", "*/*")) }) {
                        Icon(Icons.Rounded.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("Import")
                    }
                }
            )
        }

        if (state.bootAnimLibrary.isEmpty()) {
            item {
                EmptyStateCard(
                    title = "No Boot Animations Imported",
                    body = "Import a valid bootanimation.zip (must contain desc.txt and frame folders). Compressed ZIPs are automatically repacked as uncompressed STORED for Android compatibility.",
                    icon = Icons.Rounded.Movie,
                    actionLabel = "Import bootanimation.zip",
                    onAction = { importLauncher.launch(arrayOf("application/zip", "*/*")) }
                )
            }
        } else {
            items(state.bootAnimLibrary, key = { it.id }) { item ->
                BootAnimLibraryRow(
                    item = item,
                    selected = selectedItem?.id == item.id,
                    onSelect = { viewModel.selectBootAnim(item.id) },
                    onDelete = { viewModel.deleteBootAnim(item.id) }
                )
            }
        }
    }

    if (showRestoreConfirm) {
        ConfirmActionDialog(
            title = "Restore Stock Boot Animation?",
            message = "Removes /data/adb/modules/rootbox_bootanim. /system and /product were never modified. Reboot to restore stock.",
            confirmLabel = "Restore Stock",
            isDestructive = true,
            onConfirm = { showRestoreConfirm = false; viewModel.restoreStockBootAnim() },
            onDismiss = { showRestoreConfirm = false }
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun BootAnimPreviewCard(
    item: ImportedBootAnim,
    targetPath: String,
    onApply: () -> Unit,
    onExportZip: () -> Unit
) {
    val thumb = remember(item.thumbnailPath) {
        item.thumbnailPath?.let { path ->
            runCatching { BitmapFactory.decodeFile(path)?.asImageBitmap() }.getOrNull()
        }
    }
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f))
    ) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(item.displayName, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
            if (thumb != null) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(170.dp)
                        .clip(RoundedCornerShape(14.dp))
                        .background(MaterialTheme.colorScheme.surface),
                    contentAlignment = Alignment.Center
                ) {
                    Image(
                        bitmap = thumb,
                        contentDescription = "First frame preview",
                        contentScale = ContentScale.Fit,
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(8.dp)
                    )
                }
            }
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                StatusPill(item.metadata.resolutionLabel, MaterialTheme.colorScheme.surface, MaterialTheme.colorScheme.primary)
                StatusPill("${item.metadata.fps} FPS", MaterialTheme.colorScheme.surface, MaterialTheme.colorScheme.onSurface)
                StatusPill("${item.metadata.totalFrames} frames", MaterialTheme.colorScheme.surface, MaterialTheme.colorScheme.onSurface)
                StatusPill(FileExplorerParsers.formatFileSize(item.metadata.fileSizeBytes), MaterialTheme.colorScheme.surface, MaterialTheme.colorScheme.onSurface)
                StatusPill(
                    if (item.metadata.wasRepackedStored) "Repacked STORED" else "STORED OK",
                    MaterialTheme.colorScheme.surface,
                    MaterialTheme.colorScheme.primary
                )
            }
            Text(
                text = "Will overlay $targetPath • ${item.metadata.parts.size} part(s) • ~${String.format(Locale.US, "%.1fs", item.metadata.durationEstimateSec)}",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                Button(onClick = onApply, modifier = Modifier.weight(1f)) {
                    Text("Apply Systemlessly")
                }
                OutlinedButton(onClick = onExportZip, modifier = Modifier.weight(1f)) {
                    Icon(Icons.Rounded.Download, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("Export ZIP")
                }
            }
        }
    }
}

@Composable
private fun BootAnimLibraryRow(
    item: ImportedBootAnim,
    selected: Boolean,
    onSelect: () -> Unit,
    onDelete: () -> Unit
) {
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onSelect),
        shape = RoundedCornerShape(14.dp),
        colors = CardDefaults.cardColors(
            containerColor = if (selected) MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.65f)
            else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f)
        )
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Icon(
                imageVector = if (selected) Icons.Rounded.CheckCircle else Icons.Rounded.Movie,
                contentDescription = null,
                tint = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
            )
            Column(modifier = Modifier.weight(1f)) {
                Text(item.displayName, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(
                    "${item.metadata.resolutionLabel} • ${item.metadata.fps} FPS • ${item.metadata.totalFrames} frames • ${FileExplorerParsers.formatFileSize(item.metadata.fileSizeBytes)}",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            IconButton(onClick = onDelete, modifier = Modifier.size(32.dp)) {
                Icon(Icons.Rounded.Delete, contentDescription = "Delete boot animation", modifier = Modifier.size(18.dp))
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun DisplaySubScreen(
    state: RootBoxUiState,
    viewModel: MainViewModel
) {
    var dpiInput by remember { mutableStateOf("") }
    var sizeInput by remember { mutableStateOf("") }
    val tweaks = state.tweakState

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            Card(modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(18.dp)) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Font Scale", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf("0.85", "0.95", "1.0", "1.1", "1.2", "1.3").forEach { scale ->
                            FilterChip(
                                selected = state.hiddenValuesMap["system/font_scale"] == scale,
                                onClick = {
                                    viewModel.setSettingSwitch(
                                        dev.rootbox.app.features.tweaks.SettingsNamespace.SYSTEM,
                                        "font_scale",
                                        scale,
                                        "Font scale → ${scale}x"
                                    )
                                },
                                label = { Text("${scale}x") }
                            )
                        }
                    }
                }
            }
        }

        item {
            Card(modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(18.dp)) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Display Density (DPI)", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                    Text("Current: ${tweaks.displayDensity.ifBlank { "default" }}", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf(320, 360, 392, 411, 440, 480).forEach { dpi ->
                            FilterChip(
                                selected = false,
                                onClick = { viewModel.setDisplayDensity(dpi) },
                                label = { Text("$dpi") }
                            )
                        }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                        OutlinedTextField(
                            value = dpiInput,
                            onValueChange = { dpiInput = it.filter(Char::isDigit).take(4) },
                            label = { Text("Custom DPI") },
                            singleLine = true,
                            modifier = Modifier.weight(1f)
                        )
                        Button(onClick = { dpiInput.toIntOrNull()?.let { viewModel.setDisplayDensity(it) } }, enabled = dpiInput.toIntOrNull() != null) {
                            Text("Set")
                        }
                        OutlinedButton(onClick = { viewModel.setDisplayDensity(null) }) { Text("Reset") }
                    }
                }
            }
        }

        item {
            Card(modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(18.dp)) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Display Resolution", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                    Text("Current: ${tweaks.displaySize.ifBlank { "default" }}", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                        OutlinedTextField(
                            value = sizeInput,
                            onValueChange = { sizeInput = it },
                            label = { Text("e.g. 1080x2400") },
                            singleLine = true,
                            modifier = Modifier.weight(1f)
                        )
                        Button(onClick = { viewModel.setDisplaySize(sizeInput.trim()) }, enabled = sizeInput.contains('x', ignoreCase = true)) {
                            Text("Set")
                        }
                        OutlinedButton(onClick = { viewModel.setDisplaySize(null) }) { Text("Reset") }
                    }
                }
            }
        }

        item {
            Card(modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(18.dp)) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Animation Speed", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf("0.0" to "Off", "0.25" to "0.25x", "0.5" to "0.5x", "1.0" to "1x", "1.5" to "1.5x", "2.0" to "2x").forEach { (value, label) ->
                            FilterChip(
                                selected = tweaks.windowAnimScale == value,
                                onClick = { viewModel.setAnimationScales(value) },
                                label = { Text(label) }
                            )
                        }
                    }
                    Spacer(Modifier.height(4.dp))
                    Text("Forced Rotation", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf(null to "Auto", 0 to "0°", 1 to "90°", 2 to "180°", 3 to "270°").forEach { (rot, label) ->
                            FilterChip(
                                selected = false,
                                onClick = { viewModel.setForceRotation(rot) },
                                label = { Text(label) }
                            )
                        }
                    }
                    Spacer(Modifier.height(4.dp))
                    Text("Dark Mode (cmd uimode)", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf("yes" to "Dark", "no" to "Light", "auto" to "Auto").forEach { (mode, label) ->
                            FilterChip(
                                selected = false,
                                onClick = { viewModel.setDarkMode(mode) },
                                label = { Text(label) }
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ToggleLine(
    label: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(label, style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(1f))
        Switch(checked = checked, onCheckedChange = onCheckedChange)
    }
}

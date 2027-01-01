package dev.rootbox.app.ui.screens

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ArrowUpward
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.ContentCut
import androidx.compose.material.icons.rounded.ContentPaste
import androidx.compose.material.icons.rounded.CreateNewFolder
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.DriveFileRenameOutline
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.FontDownload
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Link
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.LockOpen
import androidx.compose.material.icons.rounded.Movie
import androidx.compose.material.icons.rounded.NoteAdd
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Security
import androidx.compose.material.icons.rounded.Sort
import androidx.compose.material.icons.rounded.UploadFile
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.rootbox.app.features.files.ClipboardMode
import dev.rootbox.app.features.files.FileDetails
import dev.rootbox.app.features.files.FileEntryType
import dev.rootbox.app.features.files.FileExplorerParsers
import dev.rootbox.app.features.files.FileSortMode
import dev.rootbox.app.features.files.RootFileEntry
import dev.rootbox.app.ui.MainViewModel
import dev.rootbox.app.ui.RootBoxUiState
import dev.rootbox.app.ui.components.ConfirmActionDialog
import dev.rootbox.app.ui.components.EmptyStateCard
import dev.rootbox.app.ui.components.StatusPill

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun FilesScreen(
    state: RootBoxUiState,
    viewModel: MainViewModel
) {
    val context = LocalContext.current
    val dirState = state.fileDir

    var showSearch by remember { mutableStateOf(false) }
    var searchQuery by remember { mutableStateOf("") }
    var sortMode by remember { mutableStateOf(FileSortMode.NAME_ASC) }
    var showSortMenu by remember { mutableStateOf(false) }
    var showJumpDialog by remember { mutableStateOf(false) }
    var showNewFolderDialog by remember { mutableStateOf(false) }
    var showNewFileDialog by remember { mutableStateOf(false) }
    var showRemountDialog by remember { mutableStateOf(false) }

    var actionEntry by remember { mutableStateOf<RootFileEntry?>(null) }
    var renameTarget by remember { mutableStateOf<RootFileEntry?>(null) }
    var deleteTarget by remember { mutableStateOf<RootFileEntry?>(null) }
    var chmodTarget by remember { mutableStateOf<RootFileEntry?>(null) }
    var chownTarget by remember { mutableStateOf<RootFileEntry?>(null) }
    var exportTarget by remember { mutableStateOf<RootFileEntry?>(null) }

    val importFileLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) viewModel.importFileIntoCurrentDir(uri)
    }

    val exportFileLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("*/*")) { uri ->
        val target = exportTarget
        exportTarget = null
        if (uri != null && target != null) {
            viewModel.exportRootFileToUri(target, uri)
        }
    }

    LaunchedEffect(Unit) {
        if (dirState.entries.isEmpty() && dirState.errorMessage == null && !state.isLoadingFiles) {
            viewModel.browseDirectory(dirState.currentPath)
        }
    }

    val visibleEntries = remember(dirState.entries, state.showHiddenFiles, searchQuery, sortMode) {
        val q = searchQuery.trim().lowercase()
        val filtered = dirState.entries.filter { entry ->
            (state.showHiddenFiles || !entry.isHidden) &&
                (q.isEmpty() || entry.nameLower.contains(q))
        }
        FileExplorerParsers.sortEntries(filtered, sortMode)
    }

    Column(modifier = Modifier.fillMaxSize()) {
        // Toolbar
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 8.dp, vertical = 2.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(
                onClick = { viewModel.browseDirectory(FileExplorerParsers.parentPath(dirState.currentPath)) },
                enabled = dirState.currentPath != "/"
            ) {
                Icon(Icons.Rounded.ArrowUpward, contentDescription = "Parent folder")
            }
            Text(
                text = dirState.currentPath,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier
                    .weight(1f)
                    .clickable { showJumpDialog = true }
                    .padding(horizontal = 4.dp, vertical = 8.dp)
            )
            IconButton(onClick = { viewModel.toggleShowHiddenFiles() }) {
                Icon(
                    imageVector = if (state.showHiddenFiles) Icons.Rounded.Visibility else Icons.Rounded.VisibilityOff,
                    contentDescription = if (state.showHiddenFiles) "Hide dotfiles" else "Show dotfiles",
                    tint = if (state.showHiddenFiles) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            IconButton(onClick = { showSearch = !showSearch; if (!showSearch) searchQuery = "" }) {
                Icon(Icons.Rounded.Search, contentDescription = "Search folder")
            }
            IconButton(onClick = { showSortMenu = true }) {
                Icon(Icons.Rounded.Sort, contentDescription = "Sort")
                DropdownMenu(expanded = showSortMenu, onDismissRequest = { showSortMenu = false }) {
                    FileSortMode.entries.forEach { mode ->
                        DropdownMenuItem(
                            text = { Text(if (mode == sortMode) "✓ ${mode.label}" else mode.label) },
                            onClick = { sortMode = mode; showSortMenu = false }
                        )
                    }
                }
            }
            IconButton(onClick = { viewModel.browseDirectory(dirState.currentPath) }) {
                Icon(Icons.Rounded.Refresh, contentDescription = "Refresh")
            }
        }

        // Breadcrumbs + status badges
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState())
                .padding(horizontal = 12.dp, vertical = 2.dp),
            horizontalArrangement = Arrangement.spacedBy(4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            FileExplorerParsers.breadcrumbs(dirState.currentPath).forEachIndexed { idx, (label, path) ->
                if (idx > 0) {
                    Text("/", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                TextButton(
                    onClick = { viewModel.browseDirectory(path) },
                    contentPadding = PaddingValues(horizontal = 6.dp, vertical = 0.dp)
                ) {
                    Text(label, style = MaterialTheme.typography.labelMedium, maxLines = 1)
                }
            }
        }

        // Bookmarks
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState())
                .padding(horizontal = 12.dp, vertical = 2.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            FileExplorerParsers.DEFAULT_BOOKMARKS.forEach { bm ->
                FilterChip(
                    selected = dirState.currentPath == bm.path,
                    onClick = { viewModel.browseDirectory(bm.path) },
                    label = { Text(bm.label, maxLines = 1) }
                )
            }
        }

        // Quick action row
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState())
                .padding(horizontal = 12.dp, vertical = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            AssistChip(
                onClick = { showNewFolderDialog = true },
                label = { Text("Folder") },
                leadingIcon = { Icon(Icons.Rounded.CreateNewFolder, contentDescription = null, modifier = Modifier.size(16.dp)) }
            )
            AssistChip(
                onClick = { showNewFileDialog = true },
                label = { Text("File") },
                leadingIcon = { Icon(Icons.Rounded.NoteAdd, contentDescription = null, modifier = Modifier.size(16.dp)) }
            )
            AssistChip(
                onClick = { importFileLauncher.launch(arrayOf("*/*")) },
                label = { Text("Import") },
                leadingIcon = { Icon(Icons.Rounded.UploadFile, contentDescription = null, modifier = Modifier.size(16.dp)) }
            )
            if (dirState.mountPoint.isNotBlank()) {
                AssistChip(
                    onClick = { showRemountDialog = true },
                    label = { Text(if (dirState.isMountReadOnly) "RO → RW" else "RW Mount") },
                    leadingIcon = {
                        Icon(
                            if (dirState.isMountReadOnly) Icons.Rounded.Lock else Icons.Rounded.LockOpen,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp)
                        )
                    }
                )
            }
            StatusPill(
                text = if (state.showHiddenFiles) "${visibleEntries.size} shown (${dirState.hiddenCount} hidden)" else "${visibleEntries.size} shown",
                containerColor = MaterialTheme.colorScheme.surfaceVariant,
                contentColor = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }

        if (showSearch) {
            OutlinedTextField(
                value = searchQuery,
                onValueChange = { searchQuery = it },
                placeholder = { Text("Filter current folder…") },
                singleLine = true,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 4.dp)
            )
        }

        // Sticky clipboard banner
        state.fileClipboard?.let { clip ->
            Surface(
                color = MaterialTheme.colorScheme.secondaryContainer,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 4.dp),
                shape = RoundedCornerShape(12.dp)
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(
                        imageVector = if (clip.mode == ClipboardMode.COPY) Icons.Rounded.ContentCopy else Icons.Rounded.ContentCut,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                    Text(
                        text = "${if (clip.mode == ClipboardMode.COPY) "Copy" else "Move"}: ${clip.sourceName}",
                        style = MaterialTheme.typography.labelLarge,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )
                    TextButton(onClick = { viewModel.pasteFileClipboard() }) {
                        Icon(Icons.Rounded.ContentPaste, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("Paste Here")
                    }
                    IconButton(onClick = { viewModel.clearFileClipboard() }, modifier = Modifier.size(28.dp)) {
                        Icon(Icons.Rounded.Close, contentDescription = "Clear", modifier = Modifier.size(16.dp))
                    }
                }
            }
        }

        if (dirState.isTruncated) {
            Text(
                text = "Showing first ${dirState.entries.size} of ${dirState.totalRawCount} items for smooth performance.",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 2.dp)
            )
        }

        when {
            state.isLoadingFiles -> {
                Column(
                    modifier = Modifier.fillMaxSize(),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center
                ) {
                    CircularProgressIndicator()
                    Spacer(Modifier.height(10.dp))
                    Text("Loading ${dirState.currentPath}…", style = MaterialTheme.typography.bodySmall)
                }
            }
            dirState.errorMessage != null -> {
                Column(modifier = Modifier.padding(16.dp)) {
                    EmptyStateCard(
                        title = "Cannot Open Folder",
                        body = dirState.errorMessage,
                        icon = Icons.Rounded.Lock,
                        actionLabel = "Go to Root /",
                        onAction = { viewModel.browseDirectory("/") }
                    )
                }
            }
            visibleEntries.isEmpty() -> {
                Column(modifier = Modifier.padding(16.dp)) {
                    EmptyStateCard(
                        title = if (searchQuery.isNotBlank()) "No Matches" else "Empty Folder",
                        body = if (!state.showHiddenFiles && dirState.hiddenCount > 0) {
                            "${dirState.hiddenCount} hidden dotfile(s) present. Tap the eye icon to show them."
                        } else {
                            "No files found in ${dirState.currentPath}."
                        },
                        icon = Icons.Rounded.Folder,
                        actionLabel = if (!state.showHiddenFiles && dirState.hiddenCount > 0) "Show Hidden Files" else null,
                        onAction = { viewModel.toggleShowHiddenFiles() }
                    )
                }
            }
            else -> {
                LazyColumn(
                    modifier = Modifier.weight(1f),
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    items(visibleEntries, key = { it.fullPath }) { entry ->
                        FileRowCard(
                            entry = entry,
                            onOpen = {
                                when {
                                    entry.isDirectory -> viewModel.browseDirectory(entry.fullPath)
                                    entry.isSymlink && entry.symlinkTarget != null -> {
                                        viewModel.openFileOrSymlink(entry)
                                    }
                                    entry.isProbablyText -> viewModel.openTextEditor(entry)
                                    else -> actionEntry = entry
                                }
                            },
                            onMenu = { actionEntry = entry }
                        )
                    }
                }
            }
        }
    }

    // Jump to path dialog
    if (showJumpDialog) {
        var pathText by remember { mutableStateOf(dirState.currentPath) }
        AlertDialog(
            onDismissRequest = { showJumpDialog = false },
            title = { Text("Jump to Path") },
            text = {
                OutlinedTextField(
                    value = pathText,
                    onValueChange = { pathText = it },
                    label = { Text("Absolute path") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
            },
            confirmButton = {
                Button(onClick = { showJumpDialog = false; viewModel.browseDirectory(pathText) }) {
                    Text("Open")
                }
            },
            dismissButton = { TextButton(onClick = { showJumpDialog = false }) { Text("Cancel") } }
        )
    }

    if (showNewFolderDialog) {
        NameInputDialog(
            title = "New Folder",
            label = "Folder name",
            initial = "",
            onConfirm = { name -> showNewFolderDialog = false; viewModel.createFolderInCurrentDir(name) },
            onDismiss = { showNewFolderDialog = false }
        )
    }

    if (showNewFileDialog) {
        NameInputDialog(
            title = "New File",
            label = "File name (e.g. .nomedia or test.sh)",
            initial = "",
            onConfirm = { name -> showNewFileDialog = false; viewModel.createFileInCurrentDir(name) },
            onDismiss = { showNewFileDialog = false }
        )
    }

    if (showRemountDialog) {
        val wantRw = dirState.isMountReadOnly
        ConfirmActionDialog(
            title = if (wantRw) "Remount ${dirState.mountPoint} as RW?" else "Remount ${dirState.mountPoint} as RO?",
            message = if (wantRw) {
                "Attempts `mount -o remount,rw ${dirState.mountPoint}`. Note: modern GrapheneOS / Pixel / A/B Android devices use read-only EROFS or dm-verity for /system and /product; use systemless modules for permanent changes."
            } else {
                "Restores ${dirState.mountPoint} to read-only mode."
            },
            confirmLabel = if (wantRw) "Remount RW" else "Remount RO",
            isDestructive = wantRw,
            onConfirm = { showRemountDialog = false; viewModel.remountCurrentMount(wantRw) },
            onDismiss = { showRemountDialog = false }
        )
    }

    // Entry actions dialog
    actionEntry?.let { entry ->
        AlertDialog(
            onDismissRequest = { actionEntry = null },
            title = {
                Text(entry.name, maxLines = 2, overflow = TextOverflow.Ellipsis)
            },
            text = {
                Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                    if (entry.isDirectory || entry.isSymlink) {
                        FileActionItem("Open", Icons.Rounded.Folder) {
                            actionEntry = null
                            if (entry.isDirectory) viewModel.browseDirectory(entry.fullPath)
                            else viewModel.openFileOrSymlink(entry)
                        }
                    }
                    if (!entry.isDirectory) {
                        FileActionItem("View / Edit as Text", Icons.Rounded.Edit) {
                            actionEntry = null
                            viewModel.openTextEditor(entry)
                        }
                    }
                    if (entry.isFontFile) {
                        FileActionItem("Import into Fonts (Customization)", Icons.Rounded.FontDownload) {
                            actionEntry = null
                            viewModel.importFontFromRootPath(entry)
                        }
                    }
                    if (entry.isBootAnimImportable) {
                        FileActionItem(
                            label = if (entry.isGifOrVideo) "Convert & Import as Boot Animation" else "Import as Boot Animation",
                            icon = Icons.Rounded.Movie
                        ) {
                            actionEntry = null
                            viewModel.importBootAnimFromRootPath(entry)
                        }
                    }
                    FileActionItem("Copy", Icons.Rounded.ContentCopy) {
                        actionEntry = null
                        viewModel.setFileClipboard(entry, ClipboardMode.COPY)
                    }
                    FileActionItem("Cut / Move", Icons.Rounded.ContentCut) {
                        actionEntry = null
                        viewModel.setFileClipboard(entry, ClipboardMode.MOVE)
                    }
                    FileActionItem("Rename", Icons.Rounded.DriveFileRenameOutline) {
                        actionEntry = null
                        renameTarget = entry
                    }
                    FileActionItem("Permissions (chmod)", Icons.Rounded.Security) {
                        actionEntry = null
                        chmodTarget = entry
                    }
                    FileActionItem("Owner / Group (chown)", Icons.Rounded.Person) {
                        actionEntry = null
                        chownTarget = entry
                    }
                    if (!entry.isDirectory) {
                        FileActionItem("Export to Device Storage", Icons.Rounded.UploadFile) {
                            actionEntry = null
                            exportTarget = entry
                            exportFileLauncher.launch(entry.name)
                        }
                    }
                    FileActionItem("Properties & SHA-256", Icons.Rounded.Info) {
                        actionEntry = null
                        viewModel.openFileDetails(entry, computeSha256 = !entry.isDirectory)
                    }
                    FileActionItem("Copy Full Path", Icons.Rounded.ContentCopy) {
                        actionEntry = null
                        val cb = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                        cb.setPrimaryClip(ClipData.newPlainText("Path", entry.fullPath))
                    }
                    HorizontalDivider(modifier = Modifier.padding(vertical = 4.dp))
                    FileActionItem(
                        label = if (FileExplorerParsers.isProtectedSystemPath(entry.fullPath)) "Delete (Protected)" else "Delete",
                        icon = Icons.Rounded.Delete,
                        isDestructive = true
                    ) {
                        actionEntry = null
                        deleteTarget = entry
                    }
                }
            },
            confirmButton = {},
            dismissButton = { TextButton(onClick = { actionEntry = null }) { Text("Close") } }
        )
    }

    renameTarget?.let { entry ->
        NameInputDialog(
            title = "Rename",
            label = "New name",
            initial = entry.name,
            onConfirm = { newName -> renameTarget = null; viewModel.renameRootEntry(entry, newName) },
            onDismiss = { renameTarget = null }
        )
    }

    deleteTarget?.let { entry ->
        val protected = FileExplorerParsers.isProtectedSystemPath(entry.fullPath)
        ConfirmActionDialog(
            title = if (protected) "Protected Path Blocked" else "Delete \"${entry.name}\"?",
            message = if (protected) {
                "${entry.fullPath} is a critical Android system directory. RootBox blocks deletion to prevent bricking."
            } else {
                "Permanently deletes ${entry.fullPath}${if (entry.isDirectory) " and ALL contents inside" else ""} using root."
            },
            confirmLabel = if (protected) "OK" else "Delete",
            isDestructive = !protected,
            onConfirm = {
                deleteTarget = null
                if (!protected) viewModel.deleteRootEntry(entry)
            },
            onDismiss = { deleteTarget = null }
        )
    }

    chmodTarget?.let { entry ->
        ChmodDialog(
            entry = entry,
            onApply = { octal, recursive ->
                chmodTarget = null
                viewModel.chmodRootEntry(entry, octal, recursive)
            },
            onDismiss = { chmodTarget = null }
        )
    }

    chownTarget?.let { entry ->
        var spec by remember { mutableStateOf("${entry.owner}:${entry.group}") }
        var recursive by remember { mutableStateOf(false) }
        AlertDialog(
            onDismissRequest = { chownTarget = null },
            title = { Text("Owner / Group (chown)") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(entry.fullPath, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    OutlinedTextField(
                        value = spec,
                        onValueChange = { spec = it },
                        label = { Text("owner:group (e.g. 0:0, system:system)") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        listOf("0:0", "1000:1000", "media_rw:media_rw").forEach { preset ->
                            FilterChip(selected = spec == preset, onClick = { spec = preset }, label = { Text(preset) })
                        }
                    }
                    if (entry.isDirectory) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Checkbox(checked = recursive, onCheckedChange = { recursive = it })
                            Text("Apply recursively (-R)", style = MaterialTheme.typography.bodySmall)
                        }
                    }
                }
            },
            confirmButton = {
                Button(onClick = { chownTarget = null; viewModel.chownRootEntry(entry, spec, recursive) }) {
                    Text("Apply")
                }
            },
            dismissButton = { TextButton(onClick = { chownTarget = null }) { Text("Cancel") } }
        )
    }

    // Properties & Hash modal
    state.activeFileDetails?.let { details ->
        FileDetailsDialog(
            details = details,
            onCopyHash = { hash ->
                val cb = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                cb.setPrimaryClip(ClipData.newPlainText("SHA-256", hash))
            },
            onDismiss = { viewModel.closeFileDetails() }
        )
    }

    // Built-in Text Editor modal
    state.activeTextEditor?.let { buffer ->
        var text by remember(buffer.path) { mutableStateOf(buffer.content) }
        AlertDialog(
            onDismissRequest = { viewModel.closeTextEditor() },
            title = {
                Column {
                    Text(buffer.name, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(buffer.path, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (buffer.isReadOnlyHint) {
                        StatusPill("Virtual / kernel file — write carefully", MaterialTheme.colorScheme.tertiary.copy(alpha = 0.2f), MaterialTheme.colorScheme.onSurface)
                    }
                    OutlinedTextField(
                        value = text,
                        onValueChange = { text = it },
                        textStyle = TextStyle(fontFamily = FontFamily.Monospace, fontSize = 11.5.sp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 180.dp, max = 380.dp)
                    )
                    Text(
                        "${text.length} chars • ${text.lineSequence().count()} lines",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            },
            confirmButton = {
                Button(onClick = { viewModel.saveTextEditor(buffer, text) }) { Text("Save") }
            },
            dismissButton = {
                TextButton(onClick = { viewModel.closeTextEditor() }) { Text("Close") }
            }
        )
    }
}

@Composable
private fun FileRowCard(
    entry: RootFileEntry,
    onOpen: () -> Unit,
    onMenu: () -> Unit
) {
    val icon = when {
        entry.isDirectory -> Icons.Rounded.Folder
        entry.isSymlink -> Icons.Rounded.Link
        entry.isFontFile -> Icons.Rounded.FontDownload
        entry.isBootAnimZip -> Icons.Rounded.Movie
        else -> Icons.Rounded.Description
    }
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .alpha(if (entry.isHidden) 0.78f else 1f)
            .clickable(onClick = onOpen),
        shape = RoundedCornerShape(14.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f))
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = if (entry.isDirectory) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(24.dp)
            )
            Column(modifier = Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(
                        text = entry.name,
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = if (entry.isDirectory) FontWeight.SemiBold else FontWeight.Medium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false)
                    )
                    if (entry.isHidden) {
                        StatusPill("hidden", MaterialTheme.colorScheme.surface, MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
                val meta = buildString {
                    append(entry.permissionsSymbolic)
                    append(" • ")
                    append("${entry.owner}:${entry.group}")
                    if (!entry.isDirectory && entry.sizeBytes >= 0) {
                        append(" • ")
                        append(FileExplorerParsers.formatFileSize(entry.sizeBytes))
                    }
                    if (!entry.symlinkTarget.isNullOrBlank()) {
                        append(" → ${entry.symlinkTarget}")
                    }
                }
                Text(
                    text = meta,
                    style = MaterialTheme.typography.labelSmall,
                    fontFamily = FontFamily.Monospace,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            IconButton(onClick = onMenu, modifier = Modifier.size(34.dp)) {
                Icon(Icons.Rounded.Info, contentDescription = "Actions", modifier = Modifier.size(18.dp))
            }
        }
    }
}

@Composable
private fun FileActionItem(
    label: String,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    isDestructive: Boolean = false,
    onClick: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(vertical = 10.dp, horizontal = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = if (isDestructive) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary,
            modifier = Modifier.size(20.dp)
        )
        Text(
            text = label,
            style = MaterialTheme.typography.bodyMedium,
            color = if (isDestructive) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface
        )
    }
}

@Composable
private fun NameInputDialog(
    title: String,
    label: String,
    initial: String,
    onConfirm: (String) -> Unit,
    onDismiss: () -> Unit
) {
    var value by remember { mutableStateOf(initial) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            OutlinedTextField(
                value = value,
                onValueChange = { value = it },
                label = { Text(label) },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )
        },
        confirmButton = {
            Button(onClick = { onConfirm(value.trim()) }, enabled = value.isNotBlank()) { Text("Confirm") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } }
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ChmodDialog(
    entry: RootFileEntry,
    onApply: (String, Boolean) -> Unit,
    onDismiss: () -> Unit
) {
    var bits by remember { mutableStateOf(FileExplorerParsers.octalToPermissions(entry.octalMode)) }
    var special by remember { mutableIntStateOf(entry.octalMode.takeIf { it.length == 4 }?.first()?.digitToIntOrNull(8) ?: 0) }
    var octalText by remember { mutableStateOf(entry.octalMode) }
    var recursive by remember { mutableStateOf(false) }

    fun updateBit(idx: Int, checked: Boolean) {
        val copy = bits.copyOf()
        copy[idx] = checked
        bits = copy
        octalText = FileExplorerParsers.permissionsToOctal(copy, special)
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Permissions (chmod)") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(entry.fullPath, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                OutlinedTextField(
                    value = octalText,
                    onValueChange = { input ->
                        octalText = input.filter { it in '0'..'7' }.take(4)
                        if (FileExplorerParsers.isValidChmodOctal(octalText)) {
                            bits = FileExplorerParsers.octalToPermissions(octalText)
                            special = FileExplorerParsers.normalizeChmodOctal(octalText).first().digitToIntOrNull(8) ?: 0
                        }
                    },
                    label = { Text("Octal mode (e.g. 0644, 0755)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf("0644", "0755", "0600", "0700", "0777").forEach { p ->
                        FilterChip(
                            selected = octalText == p,
                            onClick = {
                                octalText = p
                                bits = FileExplorerParsers.octalToPermissions(p)
                                special = 0
                            },
                            label = { Text(p) }
                        )
                    }
                }
                listOf("Owner" to 0, "Group" to 3, "Other" to 6).forEach { (label, offset) ->
                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                        Text(label, style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.Medium, modifier = Modifier.width(56.dp))
                        Checkbox(checked = bits[offset], onCheckedChange = { updateBit(offset, it) })
                        Text("R", style = MaterialTheme.typography.labelSmall)
                        Checkbox(checked = bits[offset + 1], onCheckedChange = { updateBit(offset + 1, it) })
                        Text("W", style = MaterialTheme.typography.labelSmall)
                        Checkbox(checked = bits[offset + 2], onCheckedChange = { updateBit(offset + 2, it) })
                        Text("X", style = MaterialTheme.typography.labelSmall)
                    }
                }
                if (entry.isDirectory) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(checked = recursive, onCheckedChange = { recursive = it })
                        Text("Apply recursively (-R)", style = MaterialTheme.typography.bodySmall)
                    }
                }
            }
        },
        confirmButton = {
            Button(
                onClick = { onApply(octalText, recursive) },
                enabled = FileExplorerParsers.isValidChmodOctal(octalText)
            ) { Text("Apply") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } }
    )
}

@Composable
private fun FileDetailsDialog(
    details: FileDetails,
    onCopyHash: (String) -> Unit,
    onDismiss: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("File Properties") },
        text = {
            SelectionContainer {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.verticalScroll(rememberScrollState())) {
                    DetailLine("Name", details.entry.name)
                    DetailLine("Path", details.entry.fullPath)
                    if (details.realPath.isNotBlank() && details.realPath != details.entry.fullPath) {
                        DetailLine("Real Path", details.realPath)
                    }
                    DetailLine("Type", details.entry.type.name)
                    DetailLine("Size", "${FileExplorerParsers.formatFileSize(details.exactSizeBytes)} (${details.exactSizeBytes} B)")
                    DetailLine("Permissions", "${details.entry.permissionsSymbolic} (${details.octalMode})")
                    DetailLine("Owner:Group", "${details.entry.owner}:${details.entry.group} (${details.ownerNumeric}:${details.groupNumeric})")
                    DetailLine("Modified", details.entry.modifiedLabel)
                    if (details.selinuxContext.isNotBlank()) {
                        DetailLine("SELinux", details.selinuxContext)
                    }
                    details.sha256?.let { hash ->
                        DetailLine("SHA-256", hash)
                        OutlinedButton(onClick = { onCopyHash(hash) }) {
                            Icon(Icons.Rounded.ContentCopy, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Copy SHA-256")
                        }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Close") } }
    )
}

@Composable
private fun DetailLine(label: String, value: String) {
    Column {
        Text(label, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(value, style = MaterialTheme.typography.bodySmall, fontFamily = FontFamily.Monospace)
    }
}

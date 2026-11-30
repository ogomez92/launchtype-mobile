package com.oriolgomez.launchtype.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.ScrollableTabRow
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.oriolgomez.launchtype.AppModel
import com.oriolgomez.launchtype.model.EditorSheet
import com.oriolgomez.launchtype.model.Mode

/**
 * The single screen: mode tabs, the always-focused search field, and the
 * results list. Screen reader reading order is title, add, backup menu,
 * tabs, field, results. The header carries the mode-dependent Add button
 * and the backup menu (export everything as a zip, import a backup zip,
 * import a vault folder from the desktop app).
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LaunchtypeScreen(
    model: AppModel,
    onOpenUrl: (String) -> Unit,
    onExportBackup: () -> Unit,
    onImportBackup: () -> Unit,
    onImportVault: () -> Unit,
    onSaveVaultFile: (fileName: String) -> Unit,
    onPickVaultFile: () -> Unit,
) {
    val focusRequester = remember { FocusRequester() }
    val keyboard = LocalSoftwareKeyboardController.current

    // The keyboard must never drop: typing is the whole interface. Whenever
    // nothing is presented over the list, the field takes focus back.
    val somethingPresented = model.editor != null ||
        model.pendingVaultDeletion != null ||
        model.vaultOrphanWarning != null ||
        model.pendingVaultImport != null ||
        model.vaultErrorMessage != null ||
        model.backupErrorMessage != null ||
        model.calendarAlert != null
    LaunchedEffect(somethingPresented, model.focusSignal, model.mode) {
        if (!somethingPresented) {
            try {
                focusRequester.requestFocus()
                keyboard?.show()
            } catch (error: IllegalStateException) {
                // Not attached yet; the next recomposition tries again.
            }
        }
    }

    // A vault file entry to save out, or a new one waiting for its document:
    // both go through the system's pickers, which only the activity can open.
    LaunchedEffect(model.pendingVaultSave) {
        model.pendingVaultSave?.let { onSaveVaultFile(it.fileName) }
    }
    LaunchedEffect(model.pendingVaultFileAdd) {
        if (model.pendingVaultFileAdd != null) {
            onPickVaultFile()
        }
    }

    // A command whose `{{query}}` answers came in through a dialog.
    LaunchedEffect(model.pendingUrl) {
        model.pendingUrl?.let { url ->
            model.pendingUrl = null
            onOpenUrl(url)
        }
    }

    fun open(url: String?) {
        if (url != null) {
            onOpenUrl(url)
        }
        model.requestSearchFocus()
    }

    Scaffold(
        contentWindowInsets = WindowInsets.safeDrawing,
        topBar = {
            TopAppBar(
                title = { Text("Launchtype") },
                actions = {
                    if (EditorSheet.newItem(model.mode) != null) {
                        IconButton(onClick = { model.add() }) {
                            Icon(Icons.Filled.Add, contentDescription = "Add ${model.mode.itemName}")
                        }
                    }
                    BackupMenu(onExportBackup, onImportBackup, onImportVault)
                },
            )
        },
    ) { padding ->
        Column(
            modifier = Modifier
                .padding(padding)
                .fillMaxSize(),
        ) {
            ModeTabs(selected = model.mode, onSelect = { model.selectMode(it) })
            SearchField(
                query = model.query,
                mode = model.mode,
                onQueryChange = { model.updateQuery(it) },
                focusRequester = focusRequester,
                onGo = { open(model.activateFirst()) },
            )
            ResultsList(
                items = model.results,
                onActivate = { open(model.activate(it)) },
                onEdit = { model.edit(it) },
                onDelete = { model.delete(it) },
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }

    EditorSheetHost(model)
    VaultPrompts(model)
}

/** The mode selector. Tabs get native screen reader semantics for free:
 * "Commands, tab, 1 of 6, selected". */
@Composable
private fun ModeTabs(selected: Mode, onSelect: (Mode) -> Unit) {
    ScrollableTabRow(selectedTabIndex = selected.ordinal, edgePadding = 0.dp) {
        for (mode in Mode.entries) {
            Tab(
                selected = mode == selected,
                onClick = { onSelect(mode) },
                text = { Text(mode.title) },
            )
        }
    }
}

/** The search field, which is the whole interface. Focused on launch and
 * after every mode switch; Go runs the first result and the keyboard stays
 * up. */
@Composable
private fun SearchField(
    query: String,
    mode: Mode,
    onQueryChange: (String) -> Unit,
    focusRequester: FocusRequester,
    onGo: () -> Unit,
) {
    val description = "Search ${mode.title.lowercase()}"
    OutlinedTextField(
        value = query,
        onValueChange = onQueryChange,
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 8.dp)
            .focusRequester(focusRequester)
            .semantics { contentDescription = description },
        label = { Text("Search") },
        singleLine = true,
        keyboardOptions = KeyboardOptions(
            capitalization = KeyboardCapitalization.None,
            autoCorrectEnabled = false,
            keyboardType = KeyboardType.Text,
            imeAction = ImeAction.Go,
        ),
        keyboardActions = KeyboardActions(onGo = { onGo() }),
    )
}

@Composable
private fun BackupMenu(
    onExportBackup: () -> Unit,
    onImportBackup: () -> Unit,
    onImportVault: () -> Unit,
) {
    var open by remember { mutableStateOf(false) }
    IconButton(onClick = { open = true }) {
        Icon(Icons.Filled.MoreVert, contentDescription = "Backup")
    }
    DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
        DropdownMenuItem(
            text = { Text("Export all data") },
            onClick = {
                open = false
                onExportBackup()
            },
        )
        DropdownMenuItem(
            text = { Text("Import backup") },
            onClick = {
                open = false
                onImportBackup()
            },
        )
        DropdownMenuItem(
            text = { Text("Import vault folder") },
            onClick = {
                open = false
                onImportVault()
            },
        )
    }
}

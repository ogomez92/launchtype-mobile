package com.oriolgomez.launchtype.ui

import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import com.oriolgomez.launchtype.AppModel

/**
 * The vault's alerts: the three questions that must be asked before
 * something irreversible, and the failures worth interrupting for. Plus the
 * backup failure alert, which is the same shape.
 */
@Composable
fun VaultPrompts(model: AppModel) {
    model.pendingVaultDeletion?.let { entry ->
        ConfirmDialog(
            title = "Delete vault entry",
            message = "Delete ${entry.name} from the vault? The secret in it cannot be recovered afterwards.",
            confirmLabel = "Delete",
            onConfirm = { model.confirmVaultDeletion() },
            onCancel = { model.pendingVaultDeletion = null },
        )
    }
    model.vaultOrphanWarning?.let { count ->
        ConfirmDialog(
            title = "Vault key file missing",
            message = "The vault folder holds $count encrypted files, but the key file that goes with them " +
                "is missing, so nothing can open them any more. Set up a new, empty vault anyway?",
            confirmLabel = "Set up a new vault",
            onConfirm = { model.confirmVaultSetup() },
            onCancel = { model.vaultOrphanWarning = null },
        )
    }
    model.pendingVaultImport?.let { candidate ->
        ConfirmDialog(
            title = "Replace this device's vault?",
            message = "There is already a vault on this device. Importing ${candidate.entryCount} entries " +
                "over it replaces its key file, and any entries already here will stop opening.",
            confirmLabel = "Replace",
            onConfirm = { model.confirmVaultImport() },
            onCancel = { model.pendingVaultImport = null },
        )
    }
    model.vaultErrorMessage?.let { message ->
        MessageDialog(title = "Vault", message = message) { model.vaultErrorMessage = null }
    }
    model.backupErrorMessage?.let { message ->
        MessageDialog(title = "Backup", message = message) { model.backupErrorMessage = null }
    }
    model.calendarAlert?.let { (title, message) ->
        MessageDialog(title = title, message = message) { model.calendarAlert = null }
    }
}

@Composable
private fun ConfirmDialog(
    title: String,
    message: String,
    confirmLabel: String,
    onConfirm: () -> Unit,
    onCancel: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onCancel,
        title = { Text(title, modifier = Modifier.semantics { heading() }) },
        text = { Text(message) },
        confirmButton = { TextButton(onClick = onConfirm) { Text(confirmLabel) } },
        dismissButton = { TextButton(onClick = onCancel) { Text("Cancel") } },
    )
}

@Composable
private fun MessageDialog(title: String, message: String, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title, modifier = Modifier.semantics { heading() }) },
        text = { Text(message) },
        confirmButton = { TextButton(onClick = onDismiss) { Text("OK") } },
    )
}

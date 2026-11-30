package com.oriolgomez.launchtype.ui

import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import com.oriolgomez.launchtype.vault.VaultSession
import kotlinx.coroutines.launch

/**
 * Ask for the master password to open the vault.
 *
 * It stays up while the password is being stretched (that takes seconds at
 * the cost the vault is written with, and a launcher that appears to have
 * frozen is worse than one that says what it is doing) and stays up again
 * if the password was wrong, so trying again is one field away.
 */
@Composable
fun VaultUnlockDialog(onUnlock: suspend (String) -> Boolean, onDismiss: () -> Unit) {
    var password by remember { mutableStateOf("") }
    var unlocking by remember { mutableStateOf(false) }
    var wrongPassword by remember { mutableStateOf(false) }
    var showPassword by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val first = rememberInitialFocus()

    fun unlock() {
        if (password.isEmpty() || unlocking) {
            return
        }
        scope.launch {
            unlocking = true
            val opened = onUnlock(password)
            unlocking = false
            if (opened) {
                onDismiss()
            } else {
                wrongPassword = true
                password = ""
                try {
                    first.requestFocus()
                } catch (error: IllegalStateException) {
                    // The field is still there to tap.
                }
            }
        }
    }

    FormDialog(
        title = "Unlock the Vault",
        confirmLabel = "Unlock",
        confirmEnabled = password.isNotEmpty() && !unlocking,
        onConfirm = ::unlock,
        onDismiss = onDismiss,
        dismissEnabled = !unlocking,
    ) {
        PasswordField(
            value = password,
            onValueChange = { password = it },
            label = "Master password",
            visible = showPassword,
            modifier = Modifier.initialFocus(first),
            imeAction = ImeAction.Go,
            onImeAction = ::unlock,
            enabled = !unlocking,
        )
        CheckboxRow("Show password", showPassword, enabled = !unlocking) { showPassword = it }
        if (wrongPassword) {
            Text(
                "That is not the master password.",
                color = MaterialTheme.colorScheme.error,
                modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
            )
        }
        if (unlocking) {
            Working("Unlocking")
        }
    }
}

/** What the password sheet is for. */
enum class PasswordPurpose(val title: String, val help: String) {
    SETUP(
        "Set Up the Vault",
        "This password encrypts everything you put in the vault, and it is the only way back in: " +
            "it is not stored anywhere and cannot be recovered or reset. Keep the whole vault folder " +
            "together when you back it up or move it to another device.",
    ),
    CHANGE(
        "Change the Master Password",
        "The entries themselves are not re-encrypted, so this is quick. " +
            "Everything in the vault will need the new password from now on.",
    ),
}

/**
 * Choose a master password: for a vault that does not exist yet, or to
 * replace the one it has.
 *
 * The confirmation field is not ceremony here: there is no reset and no
 * recovery, so a password typed wrong once is a vault nobody can open again.
 */
@Composable
fun VaultPasswordDialog(
    purpose: PasswordPurpose,
    onSubmit: suspend (current: String, new: String) -> Boolean,
    onDismiss: () -> Unit,
) {
    var current by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var confirmation by remember { mutableStateOf("") }
    var working by remember { mutableStateOf(false) }
    var failed by remember { mutableStateOf(false) }
    var showPasswords by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val first = rememberInitialFocus()

    val minimum = VaultSession.MINIMUM_PASSWORD_LENGTH
    val isValid = password.length >= minimum &&
        password == confirmation &&
        (purpose == PasswordPurpose.SETUP || current.isNotEmpty())

    val footer = when {
        failed -> if (purpose == PasswordPurpose.CHANGE) {
            "That is not the current master password."
        } else {
            "The vault could not be set up."
        }
        password.isNotEmpty() && password.length < minimum -> "At least $minimum characters."
        confirmation.isNotEmpty() && confirmation != password -> "The two passwords do not match."
        else -> "At least $minimum characters, typed twice."
    }

    fun submit() {
        if (!isValid || working) {
            return
        }
        scope.launch {
            working = true
            val accepted = onSubmit(current, password)
            working = false
            if (accepted) {
                onDismiss()
            } else {
                failed = true
                current = ""
                try {
                    first.requestFocus()
                } catch (error: IllegalStateException) {
                    // The field is still there to tap.
                }
            }
        }
    }

    FormDialog(
        title = purpose.title,
        confirmLabel = "Save",
        confirmEnabled = isValid && !working,
        onConfirm = ::submit,
        onDismiss = onDismiss,
        dismissEnabled = !working,
    ) {
        Text(purpose.help, style = MaterialTheme.typography.bodySmall)
        if (purpose == PasswordPurpose.CHANGE) {
            PasswordField(
                value = current,
                onValueChange = { current = it },
                label = "Current master password",
                visible = showPasswords,
                modifier = Modifier.initialFocus(first),
                enabled = !working,
            )
        }
        PasswordField(
            value = password,
            onValueChange = { password = it },
            label = "New master password",
            visible = showPasswords,
            modifier = if (purpose == PasswordPurpose.SETUP) Modifier.initialFocus(first) else Modifier,
            enabled = !working,
        )
        PasswordField(
            value = confirmation,
            onValueChange = { confirmation = it },
            label = "Type it again",
            visible = showPasswords,
            imeAction = ImeAction.Done,
            onImeAction = ::submit,
            enabled = !working,
        )
        CheckboxRow("Show passwords", showPasswords, enabled = !working) { showPasswords = it }
        Text(
            footer,
            color = if (failed) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
            style = MaterialTheme.typography.bodySmall,
            modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
        )
        if (working) {
            Working("Encrypting")
        }
    }
}

/** A spinner with a word next to it, announced when it appears. */
@Composable
private fun Working(label: String) {
    Row(
        modifier = Modifier
            .padding(top = 8.dp)
            .semantics { liveRegion = LiveRegionMode.Assertive },
        verticalAlignment = Alignment.CenterVertically,
    ) {
        CircularProgressIndicator(modifier = Modifier.padding(end = 12.dp))
        Text(label)
    }
}

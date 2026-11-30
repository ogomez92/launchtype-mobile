package com.oriolgomez.launchtype.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import com.oriolgomez.launchtype.services.SoundFiles

/** A labelled group of radio buttons, each whole row selectable and read as
 * one control: "Stopwatch, radio button, 2 of 2". */
@Composable
fun <T> RadioGroup(label: String, options: List<Pair<T, String>>, selected: T, onSelect: (T) -> Unit) {
    Text(label, style = MaterialTheme.typography.labelLarge)
    Column(Modifier.selectableGroup()) {
        for ((value, text) in options) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .selectable(selected = value == selected, role = Role.RadioButton, onClick = { onSelect(value) })
                    .padding(vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                RadioButton(selected = value == selected, onClick = null)
                Text(text, modifier = Modifier.padding(start = 8.dp))
            }
        }
    }
}

/**
 * The sound a timer, stopwatch or alarm plays, from the desktop's folder for
 * that kind (`sounds/timers`, `sounds/stopwatch`, `sounds/alarms`). A button
 * that says what is chosen opens the list; picking one plays it, so the
 * choice can be heard before it is saved. A sound already stored that is not
 * in the folder stays on offer rather than being silently dropped.
 */
@Composable
fun SoundPicker(
    catalog: List<String>,
    selected: String?,
    defaultLabel: String,
    onSelect: (String?) -> Unit,
    onPreview: (String?) -> Unit,
) {
    var open by remember { mutableStateOf(false) }
    val options = buildList<String?> {
        add(null)
        if (selected != null && selected !in catalog) add(selected)
        addAll(catalog)
    }
    fun name(sound: String?) = if (sound == null) defaultLabel else SoundFiles.displayName(sound)
    Box {
        OutlinedButton(onClick = { open = true }, modifier = Modifier.fillMaxWidth()) {
            Text("Sound: ${name(selected)}")
        }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            for (option in options) {
                DropdownMenuItem(
                    text = { Text(if (option == selected) "${name(option)}, selected" else name(option)) },
                    onClick = {
                        onSelect(option)
                        onPreview(option)
                    },
                )
            }
        }
    }
}

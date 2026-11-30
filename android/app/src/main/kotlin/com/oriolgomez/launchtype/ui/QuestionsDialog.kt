package com.oriolgomez.launchtype.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization

/**
 * The questions a command's `{{query}}` or a snippet's unknown `{{name}}`
 * puts before it runs or is copied: one field each, labelled with the name
 * (or "Query parameter 2" for an anonymous `{{query}}`), the first one ready
 * for typing, and Done on the last one going straight ahead. An answer may
 * be left empty, as on the desktop.
 */
@Composable
fun QuestionsDialog(
    title: String,
    labels: List<String>,
    onAnswer: (List<String>) -> Unit,
    onDismiss: () -> Unit,
) {
    val answers = remember { mutableStateListOf(*Array(labels.size) { "" }) }
    val first = rememberInitialFocus()

    FormDialog(
        title = title,
        confirmLabel = "OK",
        confirmEnabled = true,
        onConfirm = { onAnswer(answers.toList()) },
        onDismiss = onDismiss,
    ) {
        labels.forEachIndexed { index, label ->
            val last = index == labels.lastIndex
            PlainField(
                answers[index], { answers[index] = it }, label,
                modifier = if (index == 0) Modifier.initialFocus(first) else Modifier,
                imeAction = if (last) ImeAction.Done else ImeAction.Next,
                onImeAction = { if (last) onAnswer(answers.toList()) },
                capitalization = KeyboardCapitalization.Sentences,
            )
        }
    }
}

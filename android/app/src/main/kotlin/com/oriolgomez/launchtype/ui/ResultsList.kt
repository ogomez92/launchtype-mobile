package com.oriolgomez.launchtype.ui

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.oriolgomez.launchtype.model.ResultItem

/**
 * The results list. Deliberately unlabeled, like the desktop list: a
 * container label would make the screen reader prefix every row with it.
 * Editable rows (everything except emoji and vault instructions) carry Edit
 * and Delete as screen reader custom actions, so they show up in TalkBack's
 * actions menu, and behind a long press for everyone else.
 */
@Composable
fun ResultsList(
    items: List<ResultItem>,
    onActivate: (ResultItem) -> Unit,
    onEdit: (ResultItem) -> Unit,
    onDelete: (ResultItem) -> Unit,
    modifier: Modifier = Modifier,
) {
    LazyColumn(modifier = modifier) {
        items(items, key = { it.id }) { item ->
            ResultRow(
                item = item,
                onActivate = { onActivate(item) },
                onEdit = { onEdit(item) },
                onDelete = { onDelete(item) },
            )
            HorizontalDivider()
        }
    }
}

/** One result row: a button whose label is exactly what the screen reader
 * should say. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun ResultRow(
    item: ResultItem,
    onActivate: () -> Unit,
    onEdit: () -> Unit,
    onDelete: () -> Unit,
) {
    var menuOpen by remember { mutableStateOf(false) }
    val editable = item.isEditable
    Box {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .combinedClickable(
                    role = Role.Button,
                    onClick = onActivate,
                    onLongClick = if (editable) ({ menuOpen = true }) else null,
                )
                .semantics {
                    if (editable) {
                        customActions = listOfNotNull(
                            CustomAccessibilityAction("Edit") {
                                onEdit()
                                true
                            },
                            if (item.isDeletable) {
                                CustomAccessibilityAction("Delete") {
                                    onDelete()
                                    true
                                }
                            } else {
                                null
                            },
                        )
                    }
                }
                .heightIn(min = 48.dp)
                .padding(horizontal = 16.dp, vertical = 12.dp),
            contentAlignment = Alignment.CenterStart,
        ) {
            Text(
                text = item.label,
                style = MaterialTheme.typography.bodyLarge,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        if (editable) {
            DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                DropdownMenuItem(
                    text = { Text("Edit") },
                    onClick = {
                        menuOpen = false
                        onEdit()
                    },
                )
                if (item.isDeletable) {
                    DropdownMenuItem(
                        text = { Text("Delete") },
                        onClick = {
                            menuOpen = false
                            onDelete()
                        },
                    )
                }
            }
        }
    }
}

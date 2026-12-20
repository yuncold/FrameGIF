// Copyright © 2026 yuncold
// SPDX-License-Identifier: GPL-3.0-only

package com.yuncold.framegif.editor

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp

@Composable
internal fun Panel(
    title: String,
    detail: String? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    Surface(
        shape = RoundedCornerShape(24.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(Modifier.padding(horizontal = 16.dp, vertical = 14.dp)) {
            Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
            if (detail != null) Hint(detail)
            Spacer(Modifier.height(8.dp))
            content()
        }
    }
}

@Composable
internal fun Hint(text: String) {
    Text(
        text, style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
}

/** Chips wrap instead of horizontally clipping long labels on a narrow display. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun <T> Choices(
    choices: List<Pair<String, T>>,
    selected: T?,
    onCustom: (() -> Unit)? = null,
    onPick: (T) -> Unit,
) {
    FlowRow(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(7.dp),
    ) {
        choices.forEach { (label, value) ->
            FilterChip(
                selected = selected == value, onClick = { onPick(value) },
                label = { Text(label) }, shape = RoundedCornerShape(16.dp),
            )
        }
        if (onCustom != null) {
            FilterChip(
                selected = choices.none { it.second == selected },
                onClick = onCustom,
                label = { Text("自定义") },
                shape = RoundedCornerShape(16.dp),
            )
        }
    }
}

@Composable
internal fun TimeButton(label: String, value: Long, onClick: () -> Unit, modifier: Modifier) {
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(18.dp),
        color = MaterialTheme.colorScheme.secondaryContainer,
        contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
        modifier = modifier,
    ) {
        Column(Modifier.padding(horizontal = 12.dp, vertical = 10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(label, modifier = Modifier.weight(1f), style = MaterialTheme.typography.labelMedium)
                Icon(Icons.Default.Edit, contentDescription = "手动输入$label", modifier = Modifier.height(16.dp))
            }
            Text(clock(value), style = MaterialTheme.typography.titleSmall)
        }
    }
}

/** Keep an unfinished numeric entry local to the dialog. The preview and export always
 * see a complete value. An invalid edit cannot silently overwrite a valid draft. */
@Composable
internal fun NumberDialog(
    title: String,
    label: String,
    initial: String,
    hint: String,
    onClose: () -> Unit,
    decimals: Boolean = false,
    secondLabel: String? = null,
    secondInitial: String = "",
    valid: (String, String) -> Boolean,
    onAccept: (String, String) -> Unit,
) {
    var first by rememberSaveable { mutableStateOf(initial) }
    var second by rememberSaveable { mutableStateOf(secondInitial) }
    val validEntry = valid(first, second)
    val focus = LocalFocusManager.current
    fun accept() {
        if (!validEntry) return
        focus.clearFocus()
        onAccept(first, second)
        onClose()
    }
    fun filtered(value: String, previous: String): String {
        val input = value.replace(',', '.').replace('，', '.').trim()
        if (input.length > 16 || input.count { it == '.' } > 1) return previous
        if (input.any { it !in '0'..'9' && !(it == '.' && decimals) }) return previous
        return input
    }
    AlertDialog(
        onDismissRequest = onClose,
        title = { Text(title) },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                OutlinedTextField(
                    value = first, onValueChange = { first = filtered(it, first) },
                    singleLine = true, label = { Text(label) },
                    keyboardOptions = KeyboardOptions(
                        keyboardType = if (decimals) KeyboardType.Decimal else KeyboardType.Number,
                        imeAction = if (secondLabel != null) ImeAction.Next else ImeAction.Done,
                    ),
                    keyboardActions = KeyboardActions(onDone = { accept() }),
                    modifier = Modifier.fillMaxWidth(),
                )
                if (secondLabel != null) {
                    OutlinedTextField(
                        value = second, onValueChange = { second = filtered(it, second) },
                        singleLine = true, label = { Text(secondLabel) },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number, imeAction = ImeAction.Done),
                        keyboardActions = KeyboardActions(onDone = { accept() }),
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
                Text(
                    hint, style = MaterialTheme.typography.bodySmall,
                    color = if (validEntry) MaterialTheme.colorScheme.onSurfaceVariant
                    else MaterialTheme.colorScheme.error,
                )
            }
        },
        confirmButton = { Button(onClick = ::accept, enabled = validEntry) { Text("应用") } },
        dismissButton = { TextButton(onClick = onClose) { Text("取消") } },
    )
}

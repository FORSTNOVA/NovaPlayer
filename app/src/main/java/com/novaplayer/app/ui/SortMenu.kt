package com.novaplayer.app.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowDownward
import androidx.compose.material.icons.filled.ArrowUpward
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.automirrored.filled.Sort
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.novaplayer.app.model.SortField
import com.novaplayer.app.model.SortOrder

internal val mediaFields = listOf(SortField.NAME, SortField.MODIFIED, SortField.SIZE, SortField.DURATION)
internal val playlistFields = listOf(SortField.CREATED, SortField.NAME)

@Composable
internal fun SortMenu(
    fields: List<SortField>,
    order: SortOrder,
    compact: Boolean = false,
    onChange: (SortOrder) -> Unit,
) {
    var expanded by remember { mutableStateOf(false) }
    Box {
        TextButton(onClick = { expanded = true }) {
            Icon(Icons.AutoMirrored.Filled.Sort, contentDescription = if (compact) "按${order.field.label}排序" else "排序",
                modifier = Modifier.size(if (compact) 22.dp else 18.dp))
            Spacer(Modifier.width(4.dp))
            if (!compact) Text(order.field.label)
            Icon(if (order.descending) Icons.Filled.ArrowDownward else Icons.Filled.ArrowUpward,
                contentDescription = if (order.descending) "降序" else "升序", modifier = Modifier.size(16.dp))
        }
        DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
            fields.forEach { field ->
                DropdownMenuItem(
                    text = { Text(field.label) },
                    trailingIcon = { if (order.field == field) Icon(Icons.Filled.Check, null) },
                    onClick = {
                        onChange(order.copy(field = field))
                        expanded = false
                    },
                )
            }
            HorizontalDivider()
            listOf(false, true).forEach { descending ->
                DropdownMenuItem(
                    text = { Text(if (descending) "降序" else "升序") },
                    trailingIcon = { if (order.descending == descending) Icon(Icons.Filled.Check, null) },
                    onClick = {
                        onChange(order.copy(descending = descending))
                        expanded = false
                    },
                )
            }
        }
    }
}

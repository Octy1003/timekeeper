package io.github.octy1003.timekeeper

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.max

/**
 * Reorder zones by dragging the handle, remove them by swiping sideways, add new ones with + Add zone.
 * Everything happens on a copy of the list: it only reaches the screen when Done is pressed, and going
 * back or tapping outside drops the changes.
 */
@Composable
fun ZoneEditorDialog(onDismiss: () -> Unit) {
    val dim = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.6f)
    val now = remember { TimeSource.now() }
    val draft = remember { mutableStateListOf<ZoneDef>().apply { addAll(ZoneStore.zones) } }
    var picking by remember { mutableStateOf(false) }

    fun move(def: ZoneDef, delta: Int): Boolean {
        val from = draft.indexOf(def)
        val to = from + delta
        if (from < 0 || to !in draft.indices) return false
        draft.removeAt(from)
        draft.add(to, def)
        return true
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
        titleContentColor = MaterialTheme.colorScheme.onSurface,
        textContentColor = MaterialTheme.colorScheme.onSurface,
        title = { Text("Edit timezones") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    "Drag a handle to reorder. Swipe a row sideways to remove it. Changes apply when you press Done.",
                    fontSize = 13.sp,
                    color = dim,
                )
                if (draft.isEmpty()) {
                    Text("No zones yet. Tap + Add zone.", color = dim, modifier = Modifier.padding(vertical = 12.dp))
                } else {
                    EditList(
                        items = draft.toList(),
                        key = { it.zoneId.id },
                        onMove = { def, delta -> move(def, delta) },
                        onRemove = { draft.remove(it) },
                        modifier = Modifier.heightIn(max = 380.dp),
                    ) { def ->
                        Column(Modifier.weight(1f)) {
                            Text(
                                codeLabel(def),
                                fontFamily = FontFamily.Monospace,
                                fontWeight = FontWeight.Bold,
                                fontSize = 17.sp,
                                maxLines = 1,
                            )
                            Text(offsetLabel(def, now), fontFamily = FontFamily.Monospace, fontSize = 12.sp, color = dim, maxLines = 1)
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(
                onClick = {
                    ZoneStore.replaceAll(draft.toList())
                    onDismiss()
                },
                colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.onSurface),
            ) { Text("Done") }
        },
        dismissButton = {
            TextButton(
                onClick = { picking = true },
                colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.onSurface),
            ) { Text("+ Add zone") }
        },
    )

    if (picking) {
        ZonePicker(
            onPick = { if (draft.none { z -> z.zoneId == it.zoneId }) draft.add(it) },
            onDismiss = { picking = false },
            exclude = draft.map { it.zoneId }.toSet(),
        )
    }
}

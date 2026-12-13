package io.github.octy1003.timekeeper

import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyItemScope
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.DragHandle
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SwipeToDismissBox
import androidx.compose.material3.SwipeToDismissBoxValue
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberSwipeToDismissBoxState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import java.time.Instant

private val RowHeight = 60.dp
private val RowGap = 8.dp

/**
 * Reorder zones by dragging the handle, remove them by swiping sideways, add new ones with + Add zone.
 * Everything happens on a copy of the list: it only reaches the screen when Done is pressed, and going
 * back or tapping outside drops the changes.
 */
@Composable
fun ZoneEditorDialog(onDismiss: () -> Unit) {
    val dim = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.6f)
    val pitchPx = with(LocalDensity.current) { (RowHeight + RowGap).toPx() }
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
                    LazyColumn(
                        Modifier.heightIn(max = 380.dp),
                        verticalArrangement = Arrangement.spacedBy(RowGap),
                    ) {
                        items(draft, key = { it.zoneId.id }) { def ->
                            EditRow(
                                def = def,
                                now = now,
                                pitchPx = pitchPx,
                                onMove = { delta -> move(def, delta) },
                                onRemove = { draft.remove(def) },
                            )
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

@Composable
private fun LazyItemScope.EditRow(
    def: ZoneDef,
    now: Instant,
    pitchPx: Float,
    onMove: (Int) -> Boolean,
    onRemove: () -> Unit,
) {
    var dragOffset by remember { mutableFloatStateOf(0f) }
    var dragging by remember { mutableStateOf(false) }
    val dim = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.6f)

    // The row is removed once the finger has let go and it has settled at the side, not while it is still dragged.
    val swipe = rememberSwipeToDismissBoxState()
    LaunchedEffect(swipe.currentValue) {
        if (swipe.currentValue != SwipeToDismissBoxValue.Settled) onRemove()
    }

    SwipeToDismissBox(
        state = swipe,
        gesturesEnabled = !dragging,
        modifier = Modifier
            // the row under the finger follows it; the others glide into their new places
            .then(if (dragging) Modifier else Modifier.animateItem())
            .zIndex(if (dragging) 1f else 0f)
            .graphicsLayer { translationY = dragOffset },
        backgroundContent = {
            Box(
                Modifier
                    .fillMaxSize()
                    .clip(RoundedCornerShape(16.dp))
                    .background(MaterialTheme.colorScheme.error)
                    .padding(horizontal = 20.dp),
                contentAlignment = if (swipe.dismissDirection == SwipeToDismissBoxValue.StartToEnd) {
                    Alignment.CenterStart
                } else {
                    Alignment.CenterEnd
                },
            ) {
                Icon(Icons.Filled.Delete, contentDescription = "Remove", tint = MaterialTheme.colorScheme.onError)
            }
        },
    ) {
        Row(
            Modifier
                .fillMaxWidth()
                .height(RowHeight)
                .clip(RoundedCornerShape(16.dp))
                .background(MaterialTheme.colorScheme.surface)
                .padding(start = 16.dp, end = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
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
            Spacer(Modifier.width(8.dp))
            Box(
                Modifier
                    .size(RowHeight)
                    .pointerInput(Unit) {
                        detectDragGestures(
                            onDragStart = { dragging = true },
                            onDragEnd = {
                                dragging = false
                                dragOffset = 0f
                            },
                            onDragCancel = {
                                dragging = false
                                dragOffset = 0f
                            },
                            onDrag = { change, amount ->
                                change.consume()
                                dragOffset += amount.y
                                // past half a row: swap places with the neighbour and keep following the finger
                                while (dragOffset > pitchPx / 2) {
                                    if (onMove(1)) dragOffset -= pitchPx else {
                                        dragOffset = pitchPx / 2
                                        break
                                    }
                                }
                                while (dragOffset < -pitchPx / 2) {
                                    if (onMove(-1)) dragOffset += pitchPx else {
                                        dragOffset = -pitchPx / 2
                                        break
                                    }
                                }
                            },
                        )
                    },
                contentAlignment = Alignment.Center,
            ) {
                Icon(Icons.Filled.DragHandle, contentDescription = "Drag to reorder", tint = dim)
            }
        }
    }
}

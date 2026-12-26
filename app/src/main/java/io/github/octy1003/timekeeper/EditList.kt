package io.github.octy1003.timekeeper

import androidx.compose.animation.core.animate
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyItemScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.DragHandle
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.math.sign

private val RowGap = 8.dp

/**
 * The list of rows used by the zone and the server editor: drag the handle to reorder, swipe a row sideways to
 * remove it. A swiped row is only removed once the finger has let go of it past 40% of its width (or flung it).
 * [content] draws the left part of a row, the handle is added at the right.
 *
 * With [reorderable] off (while a search filters the list, say) there are no handles.
 */
@Composable
internal fun <T : Any> EditList(
    items: List<T>,
    key: (T) -> Any,
    onMove: (T, Int) -> Boolean,
    onRemove: (T) -> Unit,
    modifier: Modifier = Modifier,
    rowHeight: Dp = 60.dp,
    reorderable: Boolean = true,
    state: LazyListState = rememberLazyListState(),
    content: @Composable RowScope.(T) -> Unit,
) {
    val pitchPx = with(LocalDensity.current) { (rowHeight + RowGap).toPx() }
    LazyColumn(modifier, state = state, verticalArrangement = Arrangement.spacedBy(RowGap)) {
        items(items, key = key) { item ->
            EditRow(item, rowHeight, pitchPx, reorderable, { onMove(item, it) }, { onRemove(item) }, content)
        }
    }
}

@Composable
private fun <T : Any> LazyItemScope.EditRow(
    item: T,
    rowHeight: Dp,
    pitchPx: Float,
    reorderable: Boolean,
    onMove: (Int) -> Boolean,
    onRemove: () -> Unit,
    content: @Composable RowScope.(T) -> Unit,
) {
    var dragOffset by remember { mutableFloatStateOf(0f) }
    var dragging by remember { mutableStateOf(false) }
    var swipeX by remember { mutableFloatStateOf(0f) }
    var widthPx by remember { mutableFloatStateOf(1f) }
    val dim = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.6f)

    Box(
        Modifier
            // the row under the finger follows it; the others glide into their new places
            .then(if (dragging) Modifier else Modifier.animateItem())
            .zIndex(if (dragging) 1f else 0f)
            .graphicsLayer { translationY = dragOffset }
            .onSizeChanged { widthPx = it.width.toFloat().coerceAtLeast(1f) },
    ) {
        // what is under the row: red with a bin, only visible while the row is pulled aside
        Box(
            Modifier
                .matchParentSize()
                .clip(RoundedCornerShape(16.dp))
                .graphicsLayer { alpha = (abs(swipeX) / (widthPx * 0.25f)).coerceIn(0f, 1f) }
                .background(MaterialTheme.colorScheme.error)
                .padding(horizontal = 20.dp),
            contentAlignment = if (swipeX > 0f) Alignment.CenterStart else Alignment.CenterEnd,
        ) {
            // decoration only (the row has a "Remove" action for screen readers), so no label of its own
            Icon(Icons.Filled.Delete, contentDescription = null, tint = MaterialTheme.colorScheme.onError)
        }
        Row(
            Modifier
                // for screen readers: dragging and swiping need a finger, so the same things are offered as actions
                .semantics(mergeDescendants = true) {
                    customActions = buildList {
                        add(CustomAccessibilityAction("Remove") { onRemove(); true })
                        if (reorderable) {
                            add(CustomAccessibilityAction("Move up") { onMove(-1) })
                            add(CustomAccessibilityAction("Move down") { onMove(1) })
                        }
                    }
                }
                .offset { IntOffset(swipeX.roundToInt(), 0) }
                .fillMaxWidth()
                .height(rowHeight)
                .clip(RoundedCornerShape(16.dp))
                .background(MaterialTheme.colorScheme.surface)
                .draggable(
                    orientation = Orientation.Horizontal,
                    enabled = !dragging,
                    state = rememberDraggableState { delta -> swipeX += delta },
                    onDragStopped = { velocity ->
                        val from = swipeX
                        val flung = abs(velocity) > 1800f && from * velocity > 0f
                        if (abs(from) > widthPx * 0.4f || flung) {
                            // let go past the edge: slide out of sight, then remove
                            val to = (if (from == 0f) sign(velocity) else sign(from)) * widthPx
                            animate(from, to, animationSpec = tween(150)) { value, _ -> swipeX = value }
                            onRemove()
                        } else {
                            animate(from, 0f, animationSpec = tween(150)) { value, _ -> swipeX = value }
                        }
                    },
                )
                .padding(start = 16.dp, end = if (reorderable) 4.dp else 16.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            content(item)
            if (reorderable) {
                Box(
                    Modifier
                        .size(rowHeight)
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
                    // screen readers get "Move up" / "Move down" on the row instead of a handle they can't drag
                    Icon(Icons.Filled.DragHandle, contentDescription = null, tint = dim)
                }
            }
        }
    }
}

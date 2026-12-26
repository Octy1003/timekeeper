package io.github.octy1003.timekeeper

import android.content.Context
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathFillType
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.time.Instant

/**
 * Land outlines (Natural Earth 110m, via the world-daylight-map project) as a path in unit space:
 * x = 0..1 left to right (longitude -180..180), y = 0..1 top to bottom (latitude 90..-90).
 */
private fun loadLand(context: Context): Path {
    val path = Path().apply { fillType = PathFillType.EvenOdd }
    try {
        context.assets.open("land.txt").bufferedReader().useLines { lines ->
            for (line in lines) {
                val n = line.trim().split(' ')
                if (n.size < 6) continue
                var i = 0
                while (i + 1 < n.size) {
                    val x = ((n[i].toInt() / 10f) + 180f) / 360f
                    val y = (90f - n[i + 1].toInt() / 10f) / 180f
                    if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
                    i += 2
                }
                path.close()
            }
        }
    } catch (e: Exception) {
        // no land file: the map still shows day and night
    }
    return path
}

private fun nightPath(t: Terminator): Path {
    val p = Path()
    val poleY = if (t.nightPoleLat < 0) 1f else 0f
    p.moveTo(0f, poleY)
    for ((lon, lat) in t.points) p.lineTo(((lon + 180) / 360).toFloat(), ((90 - lat) / 180).toFloat())
    p.lineTo(1f, poleY)
    p.close()
    return p
}

/** World map with the night side shaded, following the (calibrated) time. */
@Composable
fun DayNightMap(
    now: Instant,
    modifier: Modifier = Modifier,
    places: List<Place> = LocationStore.places,
    /** Hidden, dots, or dots with their names. */
    placeDisplay: PlaceDisplay = ViewSettings.placeDisplay,
    corner: Dp = 24.dp,
    /** When set, tapping the map reports (latitude, longitude). */
    onTap: ((Double, Double) -> Unit)? = null,
    /**
     * When set, dragging a finger over the map reports how far it went as degrees (latitude, longitude). The map
     * only passes the movement on; the caller decides what it does with it (the add-place dialog moves its dot slowly).
     */
    onDrag: ((Double, Double) -> Unit)? = null,
) {
    // read when the finger moves, so a drag isn't restarted every time the caller recomposes
    val dragTarget by rememberUpdatedState(onDrag)
    val canDrag = onDrag != null
    val context = LocalContext.current
    val land = remember { loadLand(context) }
    // the shadow crawls (15 degrees an hour), so it is recomputed every 20 seconds
    val bucket = now.epochSecond / 20
    val sun = remember(bucket) { subSolarPoint(now) }
    val night = remember(bucket) { nightPath(terminator(sun)) }

    val cs = MaterialTheme.colorScheme
    // on a true black background the usual sea tint is too dark to read as sea, so it gets a stronger one
    val ocean = if (cs.background == Color.Black) lerp(cs.background, cs.primary, 0.22f) else cs.surfaceContainerHigh
    val landColor = cs.primary
    val textMeasurer = rememberTextMeasurer()
    val labelStyle = remember { TextStyle(fontSize = 11.sp, fontWeight = FontWeight.Bold, color = Color.White) }

    Canvas(
        modifier
            .fillMaxWidth()
            .aspectRatio(2f)
            .clip(RoundedCornerShape(corner))
            .then(
                if (onTap == null) Modifier else Modifier.pointerInput(onTap) {
                    detectTapGestures { p ->
                        onTap(
                            (90.0 - p.y / size.height * 180.0).coerceIn(-90.0, 90.0),
                            (p.x / size.width * 360.0 - 180.0).coerceIn(-180.0, 180.0),
                        )
                    }
                },
            )
            .then(
                if (!canDrag) Modifier else Modifier.pointerInput(Unit) {
                    detectDragGestures { change, amount ->
                        change.consume()
                        dragTarget?.invoke(
                            -amount.y.toDouble() / size.height * 180.0,
                            amount.x.toDouble() / size.width * 360.0,
                        )
                    }
                },
            ),
    ) {
        drawRect(ocean)
        withTransform({ scale(size.width, size.height, pivot = Offset.Zero) }) {
            // land rings are unwrapped across the date line, so draw them once shifted each way as well
            for (shift in floatArrayOf(-1f, 0f, 1f)) {
                withTransform({ translate(left = shift) }) { drawPath(land, landColor.copy(alpha = 0.85f)) }
            }
            drawPath(night, Color.Black.copy(alpha = 0.55f))
        }
        // the sun, straight overhead: two solid circles, the small one 2/3 the size of the big one.
        // Background color and text color, so one of them always stands out from the map behind.
        val cx = ((sun.longitude + 180) / 360).toFloat() * size.width
        val cy = ((90 - sun.latitude) / 180).toFloat() * size.height
        val bigRadius = 9.dp.toPx()
        drawCircle(cs.surface, radius = bigRadius, center = Offset(cx, cy))
        drawCircle(cs.onSurface, radius = bigRadius * 2f / 3f, center = Offset(cx, cy))

        // the user's places: a white circle with a thin dark outline, visible on land, sea and night
        if (placeDisplay != PlaceDisplay.Hidden) {
            val dotR = 5.5.dp.toPx()
            val spots = places.map { Offset(((it.lon + 180) / 360).toFloat() * size.width, ((90 - it.lat) / 180).toFloat() * size.height) }
            for (spot in spots) {
                drawCircle(Color.Black, radius = dotR, center = spot)
                drawCircle(Color.White, radius = 4.5.dp.toPx(), center = spot)
            }
            if (placeDisplay == PlaceDisplay.Names) {
                // A name goes to the right of its dot, or to the left if the right side is taken: by another name,
                // by any dot, or by the map's edge. The right-most place is placed first, so a place on the left
                // can't take the room that its right neighbour's name needs.
                val dotBoxes = spots.map { Rect(it.x - dotR, it.y - dotR, it.x + dotR, it.y + dotR) }
                val placedLabels = mutableListOf<Rect>()
                val gap = 8.dp.toPx()
                for (index in places.indices.sortedByDescending { spots[it].x }) {
                    val place = places[index]
                    if (place.name.isBlank()) continue
                    val spot = spots[index]
                    val layout = textMeasurer.measure(place.name, labelStyle, maxLines = 1)
                    val padX = 6.dp.toPx()
                    val padY = 2.dp.toPx()
                    val w = layout.size.width + 2 * padX
                    val h = layout.size.height + 2 * padY
                    val top = (spot.y - h / 2).coerceIn(0f, (size.height - h).coerceAtLeast(0f))
                    fun rectAt(leftEdge: Float): Rect {
                        val l = leftEdge.coerceIn(0f, (size.width - w).coerceAtLeast(0f))
                        return Rect(l, top, l + w, top + h)
                    }
                    fun clashes(r: Rect) = placedLabels.count { it.overlaps(r) } + dotBoxes.count { it.overlaps(r) }
                    val rightSide = rectAt(spot.x + gap)
                    val leftSide = rectAt(spot.x - gap - w)
                    val chosen = if (clashes(leftSide) < clashes(rightSide)) leftSide else rightSide
                    placedLabels.add(chosen)
                    drawRoundRect(
                        Color.Black.copy(alpha = 0.4f),
                        topLeft = Offset(chosen.left, chosen.top),
                        size = Size(w, h),
                        cornerRadius = CornerRadius(h / 2),
                    )
                    drawText(layout, topLeft = Offset(chosen.left + padX, chosen.top + padY))
                }
            }
        }
    }
}

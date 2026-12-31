package io.github.octy1003.timekeeper

import kotlinx.coroutines.delay
import android.os.SystemClock
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.RadioButtonDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.DialogWindowProvider
import java.time.Instant
import java.time.ZoneId
import java.util.Locale
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sign
import kotlin.math.sin
import kotlin.math.roundToInt

/** Eyeballed from the mockup. Real specs can replace these in one spot. */
internal object CalDims {
    val SidePadding = 24.dp

    /** The biggest text: the server's hh:mm:ss. */
    val Clock: TextUnit = 45.sp

    /** The second size is the golden ratio smaller: server .sss, offset, error and the UTC label. */
    val Second: TextUnit = (45f * 0.618f).sp

    /** Text inside the server pill, smaller than the rows next to it. */
    val Pill: TextUnit = 15.sp
    val Status: TextUnit = 13.sp
}

internal val CalMono = FontFamily.Monospace

@Composable
internal fun mutedColor(): Color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.4f)

/** One line of the second text size in a row of the shared height. [onClick] makes it a tap target. */
@Composable
internal fun SecondText(
    text: String,
    color: Color,
    rowHeight: Dp,
    align: Alignment,
    shrink: Boolean = false,
    onClick: (() -> Unit)? = null,
) {
    Box(
        Modifier
            .height(rowHeight)
            .clip(RoundedCornerShape(12.dp))
            .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier),
        contentAlignment = align,
    ) {
        Text(
            text,
            fontSize = if (shrink) CalDims.Second * 0.8f else CalDims.Second,
            fontFamily = CalMono,
            fontWeight = FontWeight.SemiBold,
            color = color,
            maxLines = 1,
            softWrap = false,
        )
    }
}

/**
 * Keeps a stopwatch hand moving smoothly. The hand is "time since the last event / lap length" (0 to 1), but the
 * event can come a little early or late. At each event the hand keeps its place, and the difference to the new
 * value fades out over about 120 ms, so it never jumps and never runs backwards. Not state: only used while drawing.
 */
internal class SmoothHand {
    private var key = Long.MIN_VALUE
    private var eventAt = 0L
    private var offset = 0f
    private var last = 0f

    /** [key] changes at every event, [fresh] is the plain 0..1 value, [now] is elapsedRealtime in ms. */
    fun fraction(key: Long, fresh: Float, now: Long): Float {
        if (key != this.key) {
            this.key = key
            // the nearest whole-turn shift that keeps the hand where it is
            val x = last - fresh
            offset = x - Math.round(x)
            // Only a small difference is smoothed away. A hand a little behind (an event a little early) glides on
            // to 12. A hand that is already ahead of the new lap (a tap soon after the last event) would stand still
            // until the new lap catches up, so it goes straight back to the start, like any big difference does
            // (a measurement started half-way round).
            if (offset > 0.02f || offset < -0.2f) offset = 0f
            last = fresh + offset
            eventAt = now
        }
        val candidate = fresh + offset * exp(-(now - eventAt) / 120f)
        last = max(candidate, last)
        return last
    }
}

/** The stopwatch itself: a ring and a hand. [lit] colors it with the accent, and it fades back when [lit] ends. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun StopwatchDial(
    modifier: Modifier,
    fraction: Float,
    lit: Boolean,
    description: String,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    /** a filled disc instead of the hand, for laps too fast for a hand to be read */
    solid: Boolean = false,
) {
    // lights up at once, and fades back slowly once the hand is home at 12 o'clock
    val color by animateColorAsState(
        if (lit) MaterialTheme.colorScheme.primary else mutedColor(),
        animationSpec = tween(if (lit) 120 else 900),
        label = "stopwatch",
    )
    Box(
        modifier
            .size(52.dp)
            .clip(CircleShape)
            .combinedClickable(onClick = onClick, onLongClick = onLongClick)
            .semantics { contentDescription = description },
        contentAlignment = Alignment.Center,
    ) {
        Canvas(Modifier.size(44.dp)) {
            val w = size.minDimension * 0.105f // about the proportions of the app icon
            val r = size.minDimension / 2f - w / 2f
            val c = center
            drawCircle(color, radius = r, center = c, style = Stroke(w))
            if (solid) {
                drawCircle(color, radius = r * 0.5f, center = c)
            } else {
                val angle = Math.toRadians((fraction * 360f - 90f).toDouble())
                // short enough that the hand never touches the ring
                val tip = Offset(c.x + (r * 0.58f * cos(angle)).toFloat(), c.y + (r * 0.58f * sin(angle)).toFloat())
                drawLine(color, c, tip, strokeWidth = w, cap = StrokeCap.Round)
            }
        }
    }
}

@Composable
internal fun InfoDialog(title: String, onDismiss: () -> Unit, content: @Composable () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
        titleContentColor = MaterialTheme.colorScheme.onSurface,
        textContentColor = MaterialTheme.colorScheme.onSurface,
        title = { Text(title) },
        text = { Column(Modifier.heightIn(max = 440.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) { content() } },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Close") } },
    )
}

/**
 * Full-screen seconds for filming: put a high-speed camera between this and a watch.
 * Measuring is paused while it's open, so the offset (and with it Δt) stays fixed. The clock keeps running.
 */
@Composable
internal fun FilmDialog(
    errorNs: Long?,
    syncedAtElapsedMs: Long?,
    /** the time in ms at a frame, given that frame's moment on the elapsedRealtimeNanos() clock */
    nowMs: (Long) -> Long,
    hold: (Boolean) -> Unit,
    onDismiss: () -> Unit,
) {
    val view = LocalView.current
    DisposableEffect(Unit) {
        view.keepScreenOn = true
        hold(true)
        onDispose {
            view.keepScreenOn = false
            hold(false)
        }
    }
    var ms by remember { mutableLongStateOf(nowMs(SystemClock.elapsedRealtimeNanos())) }
    var elapsed by remember { mutableLongStateOf(SystemClock.elapsedRealtime()) }
    // how many frames per second really get drawn (counted over the last second), and the best the display offers
    var hz by remember { mutableFloatStateOf(0f) }
    var bestHz by remember { mutableFloatStateOf(0f) }
    LaunchedEffect(Unit) {
        var windowStart = 0L
        var frames = 0
        // the time is worked out for the frame (its steady vsync time stamp), not for whenever this code happens to run
        while (true) withFrameNanos { frameNs ->
            ms = nowMs(frameElapsedNs(frameNs))
            elapsed = SystemClock.elapsedRealtime()
            if (windowStart == 0L) {
                windowStart = frameNs
            } else {
                frames++
                val span = frameNs - windowStart
                if (span >= 1_000_000_000L) {
                    hz = frames * 1e9f / span
                    windowStart = frameNs
                    frames = 0
                }
            }
        }
    }
    val zone = ClockZone.zone()
    val offsetSec = zone.rules.getOffset(Instant.ofEpochMilli(ms)).totalSeconds
    val secondOfDay = Math.floorMod(Math.floorDiv(ms, 1000L) + offsetSec, 86_400L).toInt()
    val milli = Math.floorMod(ms, 1000L).toInt()
    val hm = String.format(Locale.ROOT, "%02d:%02d", secondOfDay / 3600, secondOfDay % 3600 / 60)
    val sec = String.format(Locale.ROOT, "%02d.%03d", secondOfDay % 60, milli)
    val (errorWhole, errorFrac) = errorPartsNs(errorNs)
    val hzLabel = if (hz <= 0f) "… Hz" else "${hz.roundToInt()} Hz"
    val maxHzLabel = if (bestHz <= 0f) "max. … Hz" else "max. ${bestHz.roundToInt()} Hz"
    val errorLabel = "± ${errorWhole.removePrefix("±")}$errorFrac"

    val ageLabel = if (syncedAtElapsedMs == null) "not synced" else ageText(elapsed - syncedAtElapsedMs) + " ago"
    val topLine = "$hm  ${formatOffset(zone.rules.getOffset(Instant.ofEpochMilli(ms)))}  $ageLabel"

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false, dismissOnClickOutside = false),
    ) {
        // Ask for the display's fastest mode (same resolution, highest refresh rate) while this window is open.
        // It is a request: the system may still choose less, for example with battery saver. The number shown is measured.
        val dialogView = LocalView.current
        DisposableEffect(Unit) {
            try {
                val window = (dialogView as? DialogWindowProvider)?.window ?: (dialogView.parent as? DialogWindowProvider)?.window
                val display = dialogView.display
                if (window != null && display != null) {
                    val current = display.mode
                    val best = display.supportedModes
                        .filter { it.physicalWidth == current.physicalWidth && it.physicalHeight == current.physicalHeight }
                        .maxByOrNull { it.refreshRate }
                    if (best != null) {
                        bestHz = best.refreshRate
                        val params = window.attributes
                        params.preferredDisplayModeId = best.modeId
                        params.preferredRefreshRate = best.refreshRate
                        window.attributes = params
                    }
                }
            } catch (e: Exception) {
                // no window or display to ask: the clock still works at whatever rate the system gives it
            }
            onDispose { }
        }
        val measurer = rememberTextMeasurer()
        val density = LocalDensity.current
        val probe = TextStyle(fontSize = 100.sp, fontFamily = CalMono, fontWeight = FontWeight.SemiBold, letterSpacing = 0.sp)
        val probeWidth = remember { measurer.measure("00.000", probe, maxLines = 1, softWrap = false).size.width }
        val topWidth = remember(topLine) { measurer.measure(topLine, probe, maxLines = 1, softWrap = false).size.width }
        BoxWithConstraints(
            Modifier
                .fillMaxSize()
                .background(MaterialTheme.colorScheme.surface)
                .padding(16.dp),
            contentAlignment = Alignment.Center,
        ) {
            // as big as fits: limited by the width upright, by the height sideways
            val byWidth = 100f * (constraints.maxWidth * 0.96f) / probeWidth
            val byHeight = with(density) { (constraints.maxHeight * 0.34f).toSp().value }
            val main = minOf(byWidth, byHeight)
            val small = (main * 0.382f).sp
            // The block is as wide as the seconds. The lines around them are 1/φ² of that size, shrink a little if
            // they would not fit, and the lines with two texts have one at each edge of the block.
            val blockPx = probeWidth * main / 100f
            val blockWidth = with(density) { blockPx.toDp() }
            val topSize = minOf(main * 0.382f, 100f * blockPx / topWidth).sp
            val noSpacing = LocalTextStyle.current.copy(letterSpacing = 0.sp)
            Column(Modifier.width(blockWidth)) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text(
                        "Film mode",
                        fontSize = (main * 0.236f).sp, fontFamily = CalMono, fontWeight = FontWeight.SemiBold, color = mutedColor(),
                        maxLines = 1, softWrap = false, style = noSpacing,
                    )
                    Text(
                        maxHzLabel,
                        fontSize = (main * 0.236f).sp, fontFamily = CalMono, fontWeight = FontWeight.SemiBold, color = mutedColor(),
                        maxLines = 1, softWrap = false, style = noSpacing,
                    )
                }
                Text(
                    topLine,
                    fontSize = topSize, fontFamily = CalMono, fontWeight = FontWeight.SemiBold, color = mutedColor(),
                    maxLines = 1, softWrap = false, style = noSpacing,
                )
                Text(
                    sec,
                    fontSize = main.sp, fontFamily = CalMono, fontWeight = FontWeight.SemiBold,
                    maxLines = 1, softWrap = false, style = noSpacing,
                )
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text(
                        hzLabel,
                        fontSize = small, fontFamily = CalMono, fontWeight = FontWeight.SemiBold, color = mutedColor(),
                        maxLines = 1, softWrap = false, style = noSpacing,
                    )
                    Text(
                        errorLabel,
                        fontSize = small, fontFamily = CalMono, fontWeight = FontWeight.SemiBold, color = mutedColor(),
                        maxLines = 1, softWrap = false, style = noSpacing,
                    )
                }
            }
        }
    }
}

/** Server time with milliseconds. Redraws every frame from local math only, so it costs no network. */
@Composable
internal fun BigClock(
    modifier: Modifier = Modifier,
    onMillisClick: () -> Unit = {},
    /** the time in ms at a frame, given that frame's moment on the elapsedRealtimeNanos() clock */
    nowMs: (Long) -> Long = { TimeSource.millisAtElapsed(it) },
) {
    var ms by remember { mutableLongStateOf(nowMs(SystemClock.elapsedRealtimeNanos())) }
    val millis = Performance.current.millis
    LaunchedEffect(millis) {
        while (true) {
            // without milliseconds one redraw per second is enough
            if (!millis) delay(1000L - Math.floorMod(ms, 1000L))
            withFrameNanos { frameNs -> ms = nowMs(frameElapsedNs(frameNs)) }
        }
    }
    val offsetSec = ClockZone.zone().rules.getOffset(Instant.ofEpochMilli(ms)).totalSeconds
    val secondOfDay = Math.floorMod(Math.floorDiv(ms, 1000L) + offsetSec, 86_400L).toInt()
    val milli = Math.floorMod(ms, 1000L).toInt()
    val hms = String.format(Locale.ROOT, "%02d:%02d:%02d", secondOfDay / 3600, secondOfDay % 3600 / 60, secondOfDay % 60)
    Row(modifier) {
        Text(
            hms,
            fontSize = CalDims.Clock,
            fontFamily = CalMono,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
            softWrap = false,
            modifier = Modifier.alignByBaseline(),
        )
        if (millis) Text(
            String.format(Locale.ROOT, ".%03d", milli),
            fontSize = CalDims.Second,
            fontFamily = CalMono,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
            softWrap = false,
            modifier = Modifier.alignByBaseline().clip(RoundedCornerShape(8.dp)).clickable(onClick = onMillisClick),
        )
    }
}

@Composable
internal fun ClockZoneDialog(onDismiss: () -> Unit) {
    val now = remember { TimeSource.now() }
    val zones = remember { ZoneCatalog.sortedBy { zoneInfo(it, now).std.totalSeconds } }
    val phone = java.time.ZoneId.systemDefault()
    val phoneOffset = formatOffset(phone.rules.getOffset(now))

    @Composable
    fun Choice(key: String, title: String, detail: String) {
        Row(
            Modifier
                .fillMaxWidth()
                .selectable(selected = ClockZone.choice == key, role = Role.RadioButton) {
                    ClockZone.select(key)
                    onDismiss()
                }
                .padding(vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            RadioButton(
                selected = ClockZone.choice == key,
                onClick = null,
                colors = RadioButtonDefaults.colors(unselectedColor = mutedColor()),
            )
            Spacer(Modifier.width(12.dp))
            Column {
                Text(title, fontFamily = CalMono, fontSize = 14.sp, fontWeight = FontWeight.Bold)
                Text(detail, fontSize = 12.sp, color = mutedColor())
            }
        }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
        titleContentColor = MaterialTheme.colorScheme.onSurface,
        textContentColor = MaterialTheme.colorScheme.onSurface,
        title = { Text("Show the clock in…") },
        text = {
            Column(Modifier.heightIn(max = 420.dp).verticalScroll(rememberScrollState())) {
                Choice(ClockZone.UTC, "UTC", "Coordinated Universal Time")
                Choice(ClockZone.SYSTEM, "This phone", "${phone.id} · $phoneOffset")
                zones.forEach { def ->
                    Choice(def.zoneId.id, codeLabel(def), "${offsetLabel(def, now)} · ${def.stdName}")
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Close") } },
    )
}

internal fun intervalShort(sec: Int): String = when {
    sec < 60 -> "$sec s"
    sec < 3600 -> "${sec / 60} min"
    else -> "${sec / 3600} h"
}

/** Whole units only: 2 min starts when two full minutes have passed. */
internal fun ageText(ms: Long): String {
    val s = ms.coerceAtLeast(0L) / 1000L
    return when {
        s < 60 -> "$s s"
        s < 3600 -> "${s / 60} min"
        s < 86_400 -> "${s / 3600} h"
        else -> if (s / 86_400 == 1L) "1 day" else "${s / 86_400} days"
    }
}

/**
 * Δt split in two for the big and small digits. Under 10 s: +S.mmm. From 10 s on, milliseconds would only be
 * noise, so it reads +12.3 s, and from 1000 s on whole seconds: +3661 s.
 */
internal fun deltaPartsNs(offsetNs: Long?): Pair<String, String> {
    if (offsetNs == null) return "+–" to ".–––"
    val ms = Math.floorDiv(-offsetNs + 500_000L, 1_000_000L)
    val sign = if (ms < 0) "-" else "+"
    val a = abs(ms)
    return when {
        a >= 1_000_000L -> "$sign${(a + 500L) / 1000L}" to " s"
        a >= 10_000L -> {
            val tenths = (a + 50L) / 100L
            "$sign${tenths / 10}" to ".${tenths % 10} s"
        }
        else -> "$sign${a / 1000}" to String.format(Locale.ROOT, ".%03d", a % 1000)
    }
}

/**
 * The offset of [s] as it is now. A sample's offset is relative to the phone's wall clock at the moment it was taken,
 * so when that clock is stepped afterwards (automatic time switching on, a manual change) the true difference changes
 * by the size of the step. The step is read from how far the wall clock has moved away from the elapsed-time clock
 * since the sample, which a step moves and nothing else does. Differences below 50 ms (plus 100 ppm of the sample's
 * age) are not steps: the wall clock only has whole milliseconds, and the number must not flicker.
 */
internal fun liveOffsetNs(s: NtpSample?): Long? {
    if (s == null) return null
    val elapsedNs = SystemClock.elapsedRealtimeNanos()
    val stepNs = (TimeSource.phoneWallNs() - elapsedNs) - (s.t1Ns - s.t1ElapsedNs)
    val tolerance = 50_000_000L + (elapsedNs - s.t1ElapsedNs).coerceAtLeast(0L) / 10_000L
    return if (abs(stepNs) > tolerance) s.offsetNs - stepNs else s.offsetNs
}

/** "(+1.234 ±0.567) ms": a Δt and its error in milliseconds, always with three decimals. Without an error: "+1.234 ms". */
internal fun resultMsText(deltaMs: Double?, errorMs: Double?): String {
    if (deltaMs == null) return "(–) ms"
    val d = String.format(Locale.ROOT, "%+.3f", deltaMs)
    return if (errorMs == null) "$d ms" else "($d ± ${String.format(Locale.ROOT, "%.3f", errorMs)}) ms"
}

internal fun errorPartsNs(errorNs: Long?): Pair<String, String> {
    if (errorNs == null) return "±–" to ".–––"
    val ms = (errorNs + 500_000L) / 1_000_000L
    return "±${ms / 1000}" to String.format(Locale.ROOT, ".%03d", ms % 1000)
}

/**
 * How long after a frame's time stamp its pixels are really on the screen, in ns. The big clocks show the time at
 * the frame's time stamp plus this. Not measured yet: 0 means "at the time stamp", which is probably one or two
 * display frames too early (about 11 to 22 ms at 90 Hz). To find the right value, film the phone next to a reference
 * and change this until the two agree.
 */
internal const val DISPLAY_DELAY_NS = 0L

/** The time stamp Compose gives a frame callback (on the nanoTime clock) as a moment on elapsedRealtimeNanos(). */
internal fun frameElapsedNs(frameNs: Long): Long =
    frameNs + (SystemClock.elapsedRealtimeNanos() - System.nanoTime()) + DISPLAY_DELAY_NS

/** Fades the left and right edges of a row, like in the mockup's city ticker. */
internal fun Modifier.fadeEdges(fade: Dp = 24.dp): Modifier = this
    .graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
    .drawWithContent {
        drawContent()
        val f = (fade.toPx() / size.width).coerceIn(0f, 0.5f)
        drawRect(
            brush = Brush.horizontalGradient(
                0f to Color.Transparent,
                f to Color.Black,
                1f - f to Color.Black,
                1f to Color.Transparent,
            ),
            blendMode = BlendMode.DstIn,
        )
    }

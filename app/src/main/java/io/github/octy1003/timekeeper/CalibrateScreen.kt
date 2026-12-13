package io.github.octy1003.timekeeper

import android.os.SystemClock
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.basicMarquee
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.RadioButtonDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameMillis
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import kotlinx.coroutines.delay
import java.time.Instant
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin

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

@Composable
fun CalibrateScreen(modifier: Modifier = Modifier) {
    var showServers by remember { mutableStateOf(false) }
    var showIntervals by remember { mutableStateOf(false) }
    var showZones by remember { mutableStateOf(false) }
    var showStratum by remember { mutableStateOf(false) }
    var showDetails by remember { mutableStateOf(false) }
    var showFilm by rememberSaveable { mutableStateOf(false) }
    val sample = Calibrator.sample
    val density = LocalDensity.current
    // under the zone: the interval, or while paused the word "Paused" (or, if chosen, the time since the last sync)
    val showAge = Calibrator.autoPaused && ViewSettings.pausedShowsAge && sample != null
    var tick by remember { mutableLongStateOf(SystemClock.elapsedRealtime()) }
    if (showAge) {
        LaunchedEffect(Unit) {
            while (true) {
                tick = SystemClock.elapsedRealtime()
                delay(1000)
            }
        }
    }
    val intervalText = when {
        showAge && sample != null -> ageText(tick - sample.measuredAtElapsedMs)
        Calibrator.autoPaused -> "Paused"
        else -> intervalShort(Calibrator.intervalSec)
    }
    val offsetNow = ClockZone.zone().rules.getOffset(TimeSource.now())
    // every line is as tall as a line of the second text size; the pill fills it
    val rowHeight = with(density) { (CalDims.Second * 1.3f).toDp() }

    // The clock's width, measured up front so the very first frame is already right.
    // (Text() adds the theme's letter spacing, so the measuring has to as well)
    val measurer = rememberTextMeasurer()
    val baseStyle = LocalTextStyle.current
    val clockWidth = remember(density, baseStyle) {
        val big = measurer.measure("00:00:00", baseStyle.merge(TextStyle(fontSize = CalDims.Clock, fontFamily = CalMono, fontWeight = FontWeight.SemiBold)), maxLines = 1, softWrap = false).size.width
        val small = measurer.measure(".000", baseStyle.merge(TextStyle(fontSize = CalDims.Second, fontFamily = CalMono, fontWeight = FontWeight.SemiBold)), maxLines = 1, softWrap = false).size.width
        with(density) { (big + small).toDp() }
    }

    // Sideways there is room to spare, so the whole block grows (at most by the golden ratio).
    // Scaling the density scales every dp and sp in it by the same factor.
    val landscape = isLandscape()
    BoxWithConstraints(modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        val naturalHeight = rowHeight * 3 + 12.dp + with(density) { (CalDims.Clock * 1.4f).toDp() } + 48.dp
        val scale = if (landscape) {
            minOf(1.618f, maxHeight / naturalHeight, maxWidth / (clockWidth + CalDims.SidePadding * 2)).coerceAtLeast(1f)
        } else 1f
        CompositionLocalProvider(LocalDensity provides Density(density.density * scale, density.fontScale)) {
            Column(
                modifier = Modifier.fillMaxSize().padding(horizontal = CalDims.SidePadding),
                verticalArrangement = Arrangement.Center,
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Column(Modifier.width(clockWidth)) {
                    // row 1: the server (scrolls when it's too long) and its stratum
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        ServerPill(Modifier.weight(1f, fill = false), rowHeight) { showServers = true }
                        Spacer(Modifier.width(12.dp))
                        Box(
                            Modifier.height(rowHeight).clip(RoundedCornerShape(12.dp)).clickable { showStratum = true },
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                "Stratum ${sample?.stratum?.toString() ?: "–"}",
                                fontSize = CalDims.Second,
                                fontFamily = CalMono,
                                fontWeight = FontWeight.SemiBold,
                                color = mutedColor(),
                                maxLines = 1,
                                softWrap = false,
                            )
                        }
                    }
                    Spacer(Modifier.height(6.dp))
                    BigClock(onMillisClick = { showFilm = true })
                    Spacer(Modifier.height(6.dp))
                    // rows 2 and 3: zone + interval on the left, the stopwatch in the middle, offset + error on the right
                    Box(Modifier.fillMaxWidth().height(rowHeight * 2)) {
                        Column(Modifier.align(Alignment.CenterStart)) {
                            val zoneText = formatOffset(offsetNow)
                            SecondText(zoneText, mutedColor(), rowHeight, Alignment.CenterStart, shrink = zoneText.length > 7) { showZones = true }
                            SecondText(intervalText, mutedColor(), rowHeight, Alignment.CenterStart) { showIntervals = true }
                        }
                        Stopwatch(Modifier.align(Alignment.Center))
                        Column(Modifier.align(Alignment.CenterEnd).clip(RoundedCornerShape(12.dp)).clickable { showDetails = true }, horizontalAlignment = Alignment.End) {
                            val (deltaWhole, deltaFrac) = deltaParts(sample)
                            val (errorWhole, errorFrac) = errorParts(sample)
                            SecondText(deltaWhole + deltaFrac, MaterialTheme.colorScheme.onSurface, rowHeight, Alignment.CenterEnd)
                            SecondText(errorWhole + errorFrac, mutedColor(), rowHeight, Alignment.CenterEnd)
                        }
                    }
                }
                ProblemLine()
            }
        }
    }

    if (showServers) ServerDialog(onDismiss = { showServers = false })
    if (showIntervals) IntervalDialog(onDismiss = { showIntervals = false })
    if (showZones) ClockZoneDialog(onDismiss = { showZones = false })
    if (showStratum) StratumDialog(sample, onDismiss = { showStratum = false })
    if (showDetails) DetailsDialog(sample, onDismiss = { showDetails = false })
    if (showFilm) {
        FilmDialog(
            errorNs = sample?.errorNs,
            syncedAtElapsedMs = sample?.measuredAtElapsedMs,
            nowMs = { TimeSource.nowMillis() },
            hold = { Calibrator.hold(it) },
            onDismiss = { showFilm = false },
        )
    }
}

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

/** The server's name in a pill. It only scrolls (with faded ends) when it doesn't fit. Tap to pick another server. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun ServerPill(modifier: Modifier, height: Dp, onClick: () -> Unit) {
    val host = Calibrator.server
    val style = TextStyle(fontSize = CalDims.Pill, fontFamily = CalMono, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onPrimary)
    val measurer = rememberTextMeasurer()
    val textWidth = remember(host) { measurer.measure(host, style, softWrap = false, maxLines = 1).size.width }
    val padding = 14.dp
    BoxWithConstraints(
        modifier
            .height(height)
            .clip(RoundedCornerShape(50))
            .background(MaterialTheme.colorScheme.primary)
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        val needed = textWidth + with(LocalDensity.current) { (padding * 2).roundToPx() }
        if (needed <= constraints.maxWidth) {
            Text(host, style = style, maxLines = 1, softWrap = false, modifier = Modifier.padding(horizontal = padding))
        } else {
            Text(
                host,
                style = style,
                maxLines = 1,
                softWrap = false,
                modifier = Modifier
                    .fillMaxWidth()
                    .fadeEdges(padding)
                    .basicMarquee(iterations = Int.MAX_VALUE, repeatDelayMillis = 0, initialDelayMillis = 0)
                    .padding(start = padding),
            )
        }
    }
}

/**
 * A small stopwatch. One lap is the time until the next measurement. While the next one is only waiting
 * for the 15 s rule (after a tap, or after switching servers) it lights up and one lap is 15 s.
 * While paused it shows the 15 s rule instead, so you can see when a manual measurement is possible again.
 * Tap it to measure now, press and hold to pause or resume.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun Stopwatch(modifier: Modifier) {
    val rate = ViewSettings.dialRefreshMs
    val haptics = LocalHapticFeedback.current
    var now by remember { mutableLongStateOf(SystemClock.elapsedRealtime()) }
    LaunchedEffect(rate) {
        if (rate <= 0) {
            while (true) withFrameMillis { now = SystemClock.elapsedRealtime() }
        } else {
            while (true) {
                now = SystemClock.elapsedRealtime()
                delay(rate.toLong())
            }
        }
    }
    val last = Calibrator.lastAt
    val next = Calibrator.nextPollAt
    val queued = Calibrator.queued
    val measuring = Calibrator.measuring
    val paused = Calibrator.autoPaused
    val periodMs = when {
        queued || paused -> Calibrator.MIN_GAP_MS
        next > 0L && last > 0L -> next - last
        else -> Calibrator.intervalSec * 1000L
    }.coerceAtLeast(1L)
    val fraction = when {
        measuring -> 1f
        last == 0L -> 0f
        else -> ((now - last).toFloat() / periodMs).coerceIn(0f, 1f)
    }
    val lit = queued || measuring
    val remainingS = if (next > 0L) ((next - now).coerceAtLeast(0L) + 999L) / 1000L else -1L
    val description = when {
        measuring -> "Measuring now"
        paused -> "Measuring is paused. Tap to measure once, press and hold to resume."
        remainingS >= 0 -> "Next measurement in $remainingS seconds. Tap to measure now, press and hold to pause."
        else -> "Tap to measure now, press and hold to pause."
    }

    StopwatchDial(
        modifier = modifier,
        fraction = fraction,
        lit = lit,
        description = description,
        onClick = { Calibrator.measureNow() },
        onLongClick = {
            haptics.performHapticFeedback(HapticFeedbackType.LongPress)
            Calibrator.selectAutoPaused(!Calibrator.autoPaused)
        },
    )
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
            val angle = Math.toRadians((fraction * 360f - 90f).toDouble())
            // short enough that the hand never touches the ring
            val tip = Offset(c.x + (r * 0.58f * cos(angle)).toFloat(), c.y + (r * 0.58f * sin(angle)).toFloat())
            drawLine(color, c, tip, strokeWidth = w, cap = StrokeCap.Round)
        }
    }
}

/** Only shown when something is wrong (offline, server says no...). A normal run shows nothing here. */
@Composable
private fun ProblemLine() {
    val problem = Calibrator.problem ?: return
    Spacer(Modifier.height(20.dp))
    Text(
        problem,
        fontSize = CalDims.Status,
        fontFamily = CalMono,
        color = MaterialTheme.colorScheme.onSurface,
        textAlign = TextAlign.Center,
        modifier = Modifier.fillMaxWidth().clickable { Calibrator.measureNow() }.padding(vertical = 4.dp),
    )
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

@Composable
private fun Body(text: String) = Text(text, fontSize = 13.sp)

@Composable
private fun Fact(label: String, value: String, note: String? = null) {
    Column {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(label, fontSize = 13.sp, color = mutedColor())
            Text(value, fontSize = 13.sp, fontFamily = CalMono, fontWeight = FontWeight.Bold)
        }
        if (note != null) Text(note, fontSize = 11.sp, color = mutedColor())
    }
}

/**
 * Full-screen seconds for filming: put a high-speed camera between this and a watch.
 * Measuring is paused while it's open, so the offset (and with it Δt) stays fixed. The clock keeps running.
 */
@Composable
internal fun FilmDialog(
    errorNs: Long?,
    syncedAtElapsedMs: Long?,
    nowMs: () -> Long,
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
    var ms by remember { mutableLongStateOf(nowMs()) }
    var elapsed by remember { mutableLongStateOf(SystemClock.elapsedRealtime()) }
    LaunchedEffect(Unit) {
        while (true) withFrameMillis {
            ms = nowMs()
            elapsed = SystemClock.elapsedRealtime()
        }
    }
    val zone = ClockZone.zone()
    val offsetSec = zone.rules.getOffset(Instant.ofEpochMilli(ms)).totalSeconds
    val secondOfDay = Math.floorMod(Math.floorDiv(ms, 1000L) + offsetSec, 86_400L).toInt()
    val milli = Math.floorMod(ms, 1000L).toInt()
    val hm = String.format(Locale.ROOT, "%02d:%02d", secondOfDay / 3600, secondOfDay % 3600 / 60)
    val sec = String.format(Locale.ROOT, "%02d.%03d", secondOfDay % 60, milli)
    val (errorWhole, errorFrac) = errorPartsNs(errorNs)
    val ageLabel = if (syncedAtElapsedMs == null) "not synced" else ageText(elapsed - syncedAtElapsedMs) + " ago"
    val topLine = "$hm  ${formatOffset(zone.rules.getOffset(Instant.ofEpochMilli(ms)))}  $ageLabel"

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false, dismissOnClickOutside = false),
    ) {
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
            // the top line is 1/φ² of the seconds, but shrinks a little if it would not fit upright
            val topSize = minOf(main * 0.382f, 100f * (constraints.maxWidth * 0.96f) / topWidth).sp
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text(
                    topLine,
                    fontSize = topSize, fontFamily = CalMono, fontWeight = FontWeight.SemiBold, color = mutedColor(),
                    maxLines = 1, softWrap = false, style = LocalTextStyle.current.copy(letterSpacing = 0.sp),
                )
                Text(
                    sec,
                    fontSize = main.sp, fontFamily = CalMono, fontWeight = FontWeight.SemiBold,
                    maxLines = 1, softWrap = false, style = LocalTextStyle.current.copy(letterSpacing = 0.sp),
                )
                Text(
                    "$errorWhole$errorFrac",
                    fontSize = small, fontFamily = CalMono, fontWeight = FontWeight.SemiBold, color = mutedColor(),
                    maxLines = 1, softWrap = false, style = LocalTextStyle.current.copy(letterSpacing = 0.sp),
                )
            }
        }
    }
}

@Composable
private fun StratumDialog(sample: NtpSample?, onDismiss: () -> Unit) {
    InfoDialog("Stratum", onDismiss) {
        Body("The stratum counts the steps between a time server and a real reference clock.")
        Body("0 is the clock itself (atomic, GPS, radio). 1 is a server wired straight to one. 2 gets its time from a stratum 1, 3 from a 2, and so on. 16 means \"not synchronized\".")
        Body("A lower number is closer to the source, but not automatically more accurate: the network between you and the server usually matters more.")
        Spacer(Modifier.height(4.dp))
        Text(Calibrator.server, fontFamily = CalMono, fontWeight = FontWeight.Bold, fontSize = 14.sp)
        if (sample == null) {
            Body("No answer from this server yet.")
        } else {
            Fact("Stratum", sample.stratum.toString())
            Fact(
                "Reference ID", sample.refId.ifEmpty { "–" },
                if (sample.stratum == 1) "The reference clock this server is wired to." else "The server it gets its time from (an address, or a hash for IPv6).",
            )
            Fact("Root delay", ms3(sample.rootDelayNs), "Round trip from this server to the reference clock.")
            Fact("Root dispersion", ms3(sample.rootDispersionNs), "How uncertain the server's own time is.")
            Fact("Precision", ms3(sample.precisionNs), "How finely the server's clock ticks.")
        }
    }
}

private val TimeOfDay: DateTimeFormatter = DateTimeFormatter.ofPattern("HH:mm:ss.SSS", Locale.ROOT).withZone(ZoneOffset.UTC)

private fun utcText(ns: Long): String = TimeOfDay.format(Instant.ofEpochMilli(Math.floorDiv(ns, 1_000_000L)))

private fun signedMs(ns: Long): String {
    val ms = Math.floorDiv(ns + 500L, 1000L) / 1000.0
    return String.format(Locale.ROOT, "%+.3f ms", ms)
}

private fun ms3(ns: Long): String = String.format(Locale.ROOT, "%.3f ms", ns / 1_000_000.0)

@Composable
internal fun DetailsDialog(sample: NtpSample?, onDismiss: () -> Unit) {
    InfoDialog("How this was measured", onDismiss) {
        if (sample == null) {
            Body("No measurement yet. Δt appears after the first answer from the server.")
            return@InfoDialog
        }
        val deltaMs = Math.floorDiv(-sample.offsetNs + 500_000L, 1_000_000L)
        Text(sample.host, fontFamily = CalMono, fontWeight = FontWeight.Bold, fontSize = 14.sp)
        Body("Δt = t_phone − t_NTP. Plus means your phone is ahead of the server. Your phone shows t_NTP + Δt.")
        Fact("Δt", String.format(Locale.ROOT, "%+d ms", deltaMs))
        Fact("Error", "± ${ms3(sample.errorNs)}", "Half the round trip, plus half the server's root delay and its root dispersion.")
        Spacer(Modifier.height(4.dp))
        Text("The four timestamps (UTC)", fontWeight = FontWeight.Bold, fontSize = 14.sp)
        Fact("T1  phone sends", utcText(sample.t1Ns))
        Fact("T2  server receives", utcText(sample.t2Ns))
        Fact("T3  server answers", utcText(sample.t3Ns))
        Fact("T4  phone receives", utcText(sample.t4Ns))
        Spacer(Modifier.height(4.dp))
        Fact("Delay δ", ms3(sample.delayNs), "(T4 − T1) − (T3 − T2): the time spent on the network.")
        Fact("Offset θ", signedMs(sample.offsetNs), "((T2 − T1) + (T3 − T4)) / 2. NTP counts server minus phone, so Δt = −θ.")
        Body("T1 and T4 come from your phone's clock, T2 and T3 from the server's.")
    }
}

/** Server time with milliseconds. Redraws every frame from local math only, so it costs no network. */
@Composable
internal fun BigClock(
    modifier: Modifier = Modifier,
    onMillisClick: () -> Unit = {},
    nowMs: () -> Long = { TimeSource.nowMillis() },
) {
    var ms by remember { mutableLongStateOf(nowMs()) }
    LaunchedEffect(Unit) {
        while (true) {
            withFrameMillis { ms = nowMs() }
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
        Text(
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
private fun ServerDialog(onDismiss: () -> Unit) {
    var custom by remember { mutableStateOf("") }
    var invalid by remember { mutableStateOf(false) }
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
        titleContentColor = MaterialTheme.colorScheme.onSurface,
        textContentColor = MaterialTheme.colorScheme.onSurface,
        title = { Text("Time server") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                Calibrator.ServerChoices.forEach { choice ->
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .clickable {
                                Calibrator.selectServer(choice.host)
                                onDismiss()
                            }
                            .padding(vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        RadioButton(
                            selected = choice.host == Calibrator.server,
                            onClick = null,
                            colors = RadioButtonDefaults.colors(unselectedColor = mutedColor()),
                        )
                        Spacer(Modifier.width(12.dp))
                        Column {
                            Text(choice.host, fontFamily = CalMono, fontSize = 14.sp)
                            Text(choice.note, fontSize = 12.sp, color = mutedColor())
                        }
                    }
                }
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(
                    value = custom,
                    onValueChange = {
                        custom = it
                        invalid = false
                    },
                    label = { Text("Custom server") },
                    singleLine = true,
                    isError = invalid,
                    supportingText = if (invalid) ({ Text("That doesn't look like a host name") }) else null,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        },
        confirmButton = {
            TextButton(
                enabled = custom.isNotBlank(),
                onClick = {
                    if (Calibrator.selectCustomServer(custom)) onDismiss() else invalid = true
                },
            ) { Text("Use custom") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Close") } },
    )
}

@Composable
private fun IntervalDialog(onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
        titleContentColor = MaterialTheme.colorScheme.onSurface,
        textContentColor = MaterialTheme.colorScheme.onSurface,
        title = { Text("Measure every…") },
        text = {
            Column {
                Calibrator.intervalChoicesSec.forEach { sec ->
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .clickable {
                                Calibrator.selectInterval(sec)
                                onDismiss()
                            }
                            .padding(vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        RadioButton(
                            selected = sec == Calibrator.intervalSec,
                            onClick = null,
                            colors = RadioButtonDefaults.colors(unselectedColor = mutedColor()),
                        )
                        Spacer(Modifier.width(12.dp))
                        Text(intervalLabel(sec), fontFamily = CalMono, fontSize = 14.sp)
                    }
                }
                Spacer(Modifier.height(4.dp))
                Row(
                    Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .clickable { Calibrator.selectAutoPaused(!Calibrator.autoPaused) }
                        .padding(vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Checkbox(
                        checked = Calibrator.autoPaused,
                        onCheckedChange = null,
                        colors = CheckboxDefaults.colors(uncheckedColor = mutedColor()),
                    )
                    Spacer(Modifier.width(12.dp))
                    Column {
                        Text("Paused", fontFamily = CalMono, fontSize = 14.sp)
                        Text("No automatic measuring. Tap the stopwatch to measure once, press and hold it to switch this.", fontSize = 12.sp, color = mutedColor())
                    }
                }
                Row(
                    Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .clickable { ViewSettings.selectPausedShowsAge(!ViewSettings.pausedShowsAge) }
                        .padding(vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Checkbox(
                        checked = ViewSettings.pausedShowsAge,
                        onCheckedChange = null,
                        colors = CheckboxDefaults.colors(uncheckedColor = mutedColor()),
                    )
                    Spacer(Modifier.width(12.dp))
                    Column {
                        Text("Show time since last sync", fontFamily = CalMono, fontSize = 14.sp)
                        Text("While paused, instead of the word \"Paused\".", fontSize = 12.sp, color = mutedColor())
                    }
                }
                Spacer(Modifier.height(8.dp))
                Text(
                    "Automatic measuring is never faster than this. Tapping the stopwatch can measure sooner, but never more than every 15 s per server. Only measures while the app is open.",
                    fontSize = 12.sp,
                    color = mutedColor(),
                )
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Close") } },
    )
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
                .clickable {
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

private fun intervalLabel(sec: Int): String = when (sec) {
    15 -> "15 s  (fastest)"
    3600 -> "1 h"
    64 -> "64 s  (default)"
    300 -> "5 min"
    900 -> "15 min"
    else -> "$sec s"
}

/** Positive means the phone is AHEAD of the server (the opposite sign of the NTP offset). Split at the point. */
private fun deltaParts(s: NtpSample?): Pair<String, String> = deltaPartsNs(s?.offsetNs)

internal fun deltaPartsNs(offsetNs: Long?): Pair<String, String> {
    if (offsetNs == null) return "+–" to ".–––"
    val ms = Math.floorDiv(-offsetNs + 500_000L, 1_000_000L)
    val sign = if (ms < 0) "-" else "+"
    val a = abs(ms)
    return "$sign${a / 1000}" to String.format(Locale.ROOT, ".%03d", a % 1000)
}

private fun errorParts(s: NtpSample?): Pair<String, String> = errorPartsNs(s?.errorNs)

internal fun errorPartsNs(errorNs: Long?): Pair<String, String> {
    if (errorNs == null) return "±–" to ".–––"
    val ms = (errorNs + 500_000L) / 1_000_000L
    return "±${ms / 1000}" to String.format(Locale.ROOT, ".%03d", ms % 1000)
}

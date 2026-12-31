package io.github.octy1003.timekeeper

import androidx.compose.runtime.DisposableEffect
import android.os.SystemClock
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.basicMarquee
import androidx.compose.foundation.clickable
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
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
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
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
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameMillis
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.DialogProperties
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sign
import kotlinx.coroutines.delay

@Composable
fun CalibrateScreen(modifier: Modifier = Modifier) {
    DisposableEffect(Unit) {
        Calibrator.setScreenOpen(true)
        onDispose { Calibrator.setScreenOpen(false) }
    }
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
                    if (!ViewSettings.scrolling) ServerPill(Modifier, rowHeight) { showServers = true }
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        if (ViewSettings.scrolling) {
                            ServerPill(Modifier.weight(1f, fill = false), rowHeight) { showServers = true }
                            Spacer(Modifier.width(12.dp))
                        }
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
                            OffsetRows(sample, rowHeight)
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
    if (showFilm && Performance.current.millis) {
        FilmDialog(
            errorNs = sample?.errorNs,
            syncedAtElapsedMs = sample?.measuredAtElapsedMs,
            nowMs = { TimeSource.millisAtElapsed(it) },
            hold = { Calibrator.hold(it) },
            onDismiss = { showFilm = false },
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
            // static: as tall as the name needs, wrapping if even the full row is too narrow
            .then(if (ViewSettings.scrolling) Modifier.height(height) else Modifier.heightIn(min = height))
            .clip(RoundedCornerShape(50))
            .background(MaterialTheme.colorScheme.primary)
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        val needed = textWidth + with(LocalDensity.current) { (padding * 2).roundToPx() }
        if (!ViewSettings.scrolling) {
            Text(host, style = style, modifier = Modifier.padding(horizontal = padding, vertical = 4.dp))
        } else if (needed <= constraints.maxWidth) {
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
    val fresh = when {
        // A new lap starts with the measurement. Not 1f: `last` (the hand's key) changes right here, and a hand
        // that starts the lap at 1 is held at 12 o'clock for the whole lap, because it never runs backwards.
        measuring -> 0f
        last == 0L -> 0f
        else -> ((now - last).toFloat() / periodMs).coerceIn(0f, 1f)
    }
    val hand = remember { SmoothHand() }
    val fraction = hand.fraction(last, fresh, now)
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
private fun ServerDialog(onDismiss: () -> Unit) {
    var custom by remember { mutableStateOf("") }
    var invalid by remember { mutableStateOf(false) }
    var query by remember { mutableStateOf("") }
    val landscape = isLandscape()
    // Favorites by default; a switch shows the servers of every list. The server in use is shown even if it is on none.
    var showAll by remember { mutableStateOf(false) }
    val current = Calibrator.server
    val favorites = ServerLists.favorites().hosts.toList()
    val hosts = if (showAll) favorites + Timemaster.servers.map { it.host }.filter { it !in favorites } else favorites
    val all = if (current in hosts) hosts else listOf(current) + hosts
    val q = query.trim()
    val shown = if (q.isEmpty()) all else all.filter {
        it.contains(q, ignoreCase = true) || (serverNote(it) ?: "").contains(q, ignoreCase = true)
    }
    val search: @Composable () -> Unit = {
        OutlinedTextField(
            value = query,
            onValueChange = { query = it },
            label = { Text("Search") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
        )
        Row(
            Modifier
                .fillMaxWidth()
                .toggleable(value = showAll, role = Role.Checkbox) { showAll = it }
                .padding(vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Checkbox(checked = showAll, onCheckedChange = null, colors = CheckboxDefaults.colors(uncheckedColor = mutedColor()))
            Spacer(Modifier.width(12.dp))
            Text("Servers of all lists, not only Favorites", fontSize = 13.sp)
        }
        if (showAll) {
            val extra = Timemaster.servers.count { it.host !in favorites }
            Text(
                if (extra == 0) "No servers on other lists yet. Make a list in Settings → Custom values → Time servers."
                else if (extra == 1) "1 more server from the other lists is listed below Favorites."
                else "$extra more servers from the other lists are listed below Favorites.",
                fontSize = 12.sp,
                color = mutedColor(),
            )
        }
    }
    val addField: @Composable () -> Unit = {
        OutlinedTextField(
            value = custom,
            onValueChange = {
                custom = it
                invalid = false
            },
            label = { Text("New server") },
            singleLine = true,
            isError = invalid,
            supportingText = {
                Text(if (invalid) "That doesn't look like a host name" else "It is added to Favorites, and so to Timemaster's pool.", fontSize = 11.sp)
            },
            modifier = Modifier.fillMaxWidth(),
        )
    }
    val list: @Composable (Modifier) -> Unit = { modifier ->
        if (shown.isEmpty()) {
            Text("No server matches.", color = mutedColor(), modifier = Modifier.padding(vertical = 12.dp))
        } else {
            LazyColumn(modifier) {
                items(shown, key = { it }) { host ->
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .selectable(selected = host == Calibrator.server, role = Role.RadioButton) {
                                Calibrator.selectServer(host)
                                onDismiss()
                            }
                            .padding(vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        RadioButton(
                            selected = host == Calibrator.server,
                            onClick = null,
                            colors = RadioButtonDefaults.colors(unselectedColor = mutedColor()),
                        )
                        Spacer(Modifier.width(12.dp))
                        Column {
                            Text(host, fontFamily = CalMono, fontSize = 14.sp)
                            val note = serverNote(host)
                            if (note != null) Text(note, fontSize = 12.sp, color = mutedColor())
                        }
                    }
                }
            }
        }
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = !landscape),
        modifier = if (landscape) Modifier.padding(horizontal = 24.dp).widthIn(max = 640.dp) else Modifier,
        containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
        titleContentColor = MaterialTheme.colorScheme.onSurface,
        textContentColor = MaterialTheme.colorScheme.onSurface,
        title = if (landscape) null else ({ Text("Time server") }),
        text = {
            if (landscape) {
                Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                    Column(Modifier.weight(1f).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("Time server", style = MaterialTheme.typography.titleMedium)
                        search()
                        addField()
                    }
                    Box(Modifier.weight(1f)) { list(Modifier.heightIn(max = 260.dp)) }
                }
            } else {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    search()
                    list(Modifier.heightIn(max = 300.dp))
                    addField()
                }
            }
        },
        confirmButton = {
            TextButton(
                enabled = custom.isNotBlank(),
                onClick = {
                    if (Calibrator.selectCustomServer(custom)) onDismiss() else invalid = true
                },
            ) { Text("Add and use") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Close") } },
    )
}

@Composable
private fun IntervalDialog(onDismiss: () -> Unit) {
    // Sideways there is little height: no title bar, and the options sit beside the check boxes.
    val landscape = isLandscape()
    AlertDialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = !landscape),
        modifier = if (landscape) Modifier.padding(horizontal = 24.dp).widthIn(max = 640.dp) else Modifier,
        containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
        titleContentColor = MaterialTheme.colorScheme.onSurface,
        textContentColor = MaterialTheme.colorScheme.onSurface,
        title = if (landscape) null else ({ Text("Measure every…") }),
        text = {
            if (landscape) {
                Row(Modifier.verticalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(20.dp)) {
                    Column(Modifier.weight(1f)) {
                        Text("Measure every…", style = MaterialTheme.typography.titleMedium)
                        Spacer(Modifier.height(4.dp))
                        IntervalOptions(onDismiss)
                    }
                    Column(Modifier.weight(1f)) {
                        IntervalSwitches()
                    }
                }
            } else {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    IntervalOptions(onDismiss)
                    Spacer(Modifier.height(4.dp))
                    IntervalSwitches()
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Close") } },
    )
}

@Composable
private fun IntervalOptions(onDismiss: () -> Unit) {
    Column {
        Calibrator.intervalChoicesSec.forEach { sec ->
            Row(
                Modifier
                    .fillMaxWidth()
                    .selectable(selected = sec == Calibrator.intervalSec, role = Role.RadioButton) {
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
    }
}

@Composable
private fun IntervalSwitches() {
    Column {
        Text("Ask while…", fontSize = 13.sp, color = mutedColor())
        listOf(false to "only this tab is open", true to "the app is open (any tab)").forEach { (wholeApp, label) ->
            Row(
                Modifier
                    .fillMaxWidth()
                    .selectable(selected = wholeApp == Calibrator.askWhileAppOpen, role = Role.RadioButton) { Calibrator.selectAskWhileAppOpen(wholeApp) }
                    .padding(vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                RadioButton(
                    selected = wholeApp == Calibrator.askWhileAppOpen,
                    onClick = null,
                    colors = RadioButtonDefaults.colors(unselectedColor = mutedColor()),
                )
                Spacer(Modifier.width(12.dp))
                Text(label, fontFamily = CalMono, fontSize = 14.sp)
            }
        }
        Row(
            Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(12.dp))
                .toggleable(value = Calibrator.autoPaused, role = Role.Checkbox) { Calibrator.selectAutoPaused(it) }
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
                .toggleable(value = ViewSettings.pausedShowsAge, role = Role.Checkbox) { ViewSettings.selectPausedShowsAge(it) }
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
}

private fun intervalLabel(sec: Int): String = when (sec) {
    15 -> "15 s  (fastest)"
    3600 -> "1 h"
    64 -> "64 s  (default)"
    300 -> "5 min"
    900 -> "15 min"
    else -> "$sec s"
}

/**
 * Δt (positive means the phone is AHEAD of the server) above the error. Δt is looked at again every second, so it
 * follows a step of the phone's clock (automatic time switched on or off, a manual change) at once instead of
 * keeping the old difference until the next measurement.
 */
@Composable
private fun OffsetRows(sample: NtpSample?, rowHeight: Dp) {
    val tick by rememberNow()
    val offsetNs = remember(tick, sample) { liveOffsetNs(sample) }
    val (deltaWhole, deltaFrac) = deltaPartsNs(offsetNs)
    val (errorWhole, errorFrac) = errorPartsNs(sample?.errorNs)
    SecondText(deltaWhole + deltaFrac, MaterialTheme.colorScheme.onSurface, rowHeight, Alignment.CenterEnd)
    SecondText(errorWhole + errorFrac, mutedColor(), rowHeight, Alignment.CenterEnd)
}

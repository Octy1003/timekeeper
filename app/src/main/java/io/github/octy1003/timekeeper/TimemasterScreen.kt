package io.github.octy1003.timekeeper

import android.os.SystemClock
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.filled.Edit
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
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameMillis
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.DialogProperties
import java.util.Locale
import kotlin.math.max
import kotlin.math.roundToInt
import kotlinx.coroutines.delay

/** The empty space above and below the formula line (below it counted up to the clock's digits). */
private val FormulaGap = 48.dp

/** Height of one server row, in dp. The dot slides in steps of this size. */
private const val ServerRowDp = 24

@Composable
fun TimemasterScreen(modifier: Modifier = Modifier) {
    // measuring happens only while this tab is open (and the app is on screen)
    DisposableEffect(Unit) {
        Timemaster.setScreenOpen(true)
        onDispose { Timemaster.setScreenOpen(false) }
    }
    var showEditor by remember { mutableStateOf(false) }
    var showRate by remember { mutableStateOf(false) }
    var showDisplay by remember { mutableStateOf(false) }
    var showZones by remember { mutableStateOf(false) }
    var showFilm by rememberSaveable { mutableStateOf(false) }
    var showScope by remember { mutableStateOf(false) }
    var showBins by remember { mutableStateOf(false) }
    var showStyle by remember { mutableStateOf(false) }
    // the answer shown in "How this was measured", frozen at the moment of the tap
    var details by remember { mutableStateOf<NtpSample?>(null) }
    // the combined number shown in "How it's calculated", frozen at the moment of the tap
    var calcOpen by remember { mutableStateOf(false) }
    var calcData by remember { mutableStateOf<Combined?>(null) }
    // which server's answers the histogram shows; null means all of them
    var scopeHost by rememberSaveable { mutableStateOf<String?>(null) }
    // a server that is no longer in the list can't be the scope
    val scope = scopeHost?.takeIf { host -> Timemaster.servers.any { it.host == host } }

    val shown = Timemaster.shown
    val clockNow: (Long) -> Long = { Timemaster.millisAtElapsed(it) }

    val main: @Composable () -> Unit = {
        MainBlock(
            clockNow = clockNow,
            onEdit = { showEditor = true },
            onRate = { showRate = true },
            onDisplay = { showDisplay = true },
            onZones = { showZones = true },
            onFilm = { showFilm = true },
            onDetails = { details = Timemaster.lastResult },
            onCalc = {
                calcData = Timemaster.shown
                calcOpen = true
            },
        )
    }
    val chart: @Composable (Modifier) -> Unit = { m ->
        ChartPanel(
            scope = scope,
            onScope = { showScope = true },
            onBins = { showBins = true },
            onStyle = { showStyle = true },
            modifier = m,
        )
    }

    if (isLandscape()) {
        // sideways: servers and clock on the left, the histogram on the right
        Row(modifier.fillMaxSize()) {
            Column(
                Modifier
                    .weight(1f)
                    .fillMaxHeight()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = CalDims.SidePadding, vertical = 20.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                main()
                Spacer(Modifier.height(16.dp))
                SessionFooter()
            }
            chart(
                Modifier
                    .weight(1f)
                    .fillMaxHeight()
                    .padding(end = CalDims.SidePadding, top = 20.dp, bottom = 20.dp),
            )
        }
    } else {
        Column(
            modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = CalDims.SidePadding, vertical = 20.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            main()
            Spacer(Modifier.height(40.dp))
            chart(Modifier.fillMaxWidth().height(380.dp))
            Spacer(Modifier.height(16.dp))
            SessionFooter()
            Spacer(Modifier.height(24.dp))
        }
    }

    details?.let { DetailsDialog(it, onDismiss = { details = null }) }
    if (calcOpen) CalculationDialog(calcData, onDismiss = { calcOpen = false })
    if (showEditor) ServerEditorDialog(onDismiss = { showEditor = false })
    if (showRate) RateDialog(onDismiss = { showRate = false })
    if (showDisplay) DisplayDialog(onDismiss = { showDisplay = false })
    if (showZones) ClockZoneDialog(onDismiss = { showZones = false })
    if (showScope) {
        ScopeDialog(
            scope = scope,
            onPick = {
                scopeHost = it
                showScope = false
            },
            onDismiss = { showScope = false },
        )
    }
    if (showBins) BinsDialog(onDismiss = { showBins = false })
    if (showStyle) StyleDialog(onDismiss = { showStyle = false })
    if (showFilm) {
        FilmDialog(
            errorNs = shown?.errorNs,
            syncedAtElapsedMs = Timemaster.lastResult?.measuredAtElapsedMs,
            nowMs = clockNow,
            hold = { Timemaster.hold(it) },
            onDismiss = { showFilm = false },
        )
    }
}

/** How old the answers behind the number are (oldest–newest), and how long the list has been collecting. */
@Composable
private fun SessionFooter() {
    var now by remember { mutableStateOf(SystemClock.elapsedRealtime()) }
    LaunchedEffect(Unit) {
        while (true) {
            now = SystemClock.elapsedRealtime()
            delay(1000)
        }
    }
    fun age(at: Long) = (now - maxOf(at, Timemaster.clearedAt)).coerceAtLeast(0L)
    fun seconds(at: Long) = "${age(at) / 1000} s"
    if (Timemaster.shown != null && Timemaster.shownOldestAt > 0L) {
        // "now" until two requests' worth of time (plus the display's own delay) has passed without an answer
        val fresh = now - Timemaster.shownAnswerAt <= 2 * Timemaster.stepMs + Timemaster.displayIntervalMs
        val newest = if (fresh) "now" else seconds(Timemaster.shownAnswerAt)
        Text("${seconds(Timemaster.shownOldestAt)}–$newest", fontSize = 13.sp, fontFamily = CalMono, color = mutedColor())
    }
    val start = Timemaster.sessionStartAt
    val s = if (start == 0L) 0L else (now - start).coerceAtLeast(0L) / 1000
    val length = when {
        s >= 3600 -> "${s / 3600} h ${s / 60 % 60} min"
        s >= 60 -> "${s / 60} min ${s % 60} s"
        else -> "$s s"
    }
    Text("Session length: $length", fontSize = 13.sp, fontFamily = CalMono, color = mutedColor())
}

/** The title, the server list, the formula line and the clock: everything above the histogram. */
@Composable
private fun MainBlock(
    clockNow: (Long) -> Long,
    onEdit: () -> Unit,
    onRate: () -> Unit,
    onDisplay: () -> Unit,
    onZones: () -> Unit,
    onFilm: () -> Unit,
    onDetails: () -> Unit,
    onCalc: () -> Unit,
) {
    val density = LocalDensity.current
    val rowHeight = with(density) { (CalDims.Second * 1.3f).toDp() }
    // The clock's width, measured up front (with the theme's letter spacing) so the first frame is already right.
    val measurer = rememberTextMeasurer()
    val baseStyle = LocalTextStyle.current
    val clockWidth = remember(density, baseStyle) {
        val big = measurer.measure("00:00:00", baseStyle.merge(TextStyle(fontSize = CalDims.Clock, fontFamily = CalMono, fontWeight = FontWeight.SemiBold)), maxLines = 1, softWrap = false).size.width
        val small = measurer.measure(".000", baseStyle.merge(TextStyle(fontSize = CalDims.Second, fontFamily = CalMono, fontWeight = FontWeight.SemiBold)), maxLines = 1, softWrap = false).size.width
        with(density) { (big + small).toDp() }
    }
    // How far the top of the clock's digits sits below the top of its text box. The space under the formula
    // line is made that much shorter, so the formula looks centered between the server block and the digits.
    val digitInset = remember(density, baseStyle) {
        val style = baseStyle.merge(TextStyle(fontSize = CalDims.Clock, fontFamily = CalMono, fontWeight = FontWeight.SemiBold))
        val baseline = measurer.measure("0", style, maxLines = 1, softWrap = false).firstBaseline
        val paint = android.graphics.Paint().apply {
            typeface = android.graphics.Typeface.MONOSPACE
            textSize = with(density) { CalDims.Clock.toPx() }
        }
        val bounds = android.graphics.Rect()
        paint.getTextBounds("0", 0, 1, bounds)
        with(density) { (baseline + bounds.top).toDp() }
    }
    val shown = Timemaster.shown
    val offsetNow = ClockZone.zone().rules.getOffset(TimeSource.now())

    Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
        Text("Timemaster", fontSize = 36.sp, fontFamily = CalMono, fontWeight = FontWeight.Bold, maxLines = 1)
        Spacer(Modifier.height(18.dp))
        ServerSection(onEdit = onEdit, onRate = onRate)
        // the formula line sits in the middle of the space between the server block and the clock's digits
        Spacer(Modifier.height(FormulaGap))
        FormulaLine(onClick = onDetails)
        Spacer(Modifier.height((FormulaGap - digitInset).coerceAtLeast(0.dp)))

        Column(Modifier.width(clockWidth)) {
            BigClock(onMillisClick = onFilm, nowMs = clockNow)
            Spacer(Modifier.height(6.dp))
            Box(Modifier.fillMaxWidth().height(rowHeight * 2)) {
                Column(Modifier.align(Alignment.CenterStart)) {
                    val zoneText = formatOffset(offsetNow)
                    SecondText(zoneText, mutedColor(), rowHeight, Alignment.CenterStart, shrink = zoneText.length > 7, onClick = onZones)
                    SecondText(displayLabel(Timemaster.displayIntervalMs), mutedColor(), rowHeight, Alignment.CenterStart, onClick = onDisplay)
                }
                TimemasterStopwatch(Modifier.align(Alignment.Center))
                Column(Modifier.align(Alignment.CenterEnd), horizontalAlignment = Alignment.End) {
                    val (deltaWhole, deltaFrac) = deltaPartsNs(shown?.offsetNs)
                    val (errorWhole, errorFrac) = errorPartsNs(shown?.errorNs)
                    SecondText(deltaWhole + deltaFrac, MaterialTheme.colorScheme.onSurface, rowHeight, Alignment.CenterEnd, onClick = onCalc)
                    SecondText(errorWhole + errorFrac, mutedColor(), rowHeight, Alignment.CenterEnd, onClick = onCalc)
                }
            }
        }
    }
}

/** "live" when it follows every request, otherwise the interval: 5 s, 0.5 s... */
private fun displayLabel(ms: Int): String = when {
    ms <= 0 -> "live"
    ms % 1000 == 0 -> "${ms / 1000} s"
    else -> String.format(Locale.ROOT, "%.1f s", ms / 1000.0)
}

// ---- the server list --------------------------------------------------------------------------------

@Composable
private fun ServerSection(onEdit: () -> Unit, onRate: () -> Unit) {
    val enabled = Timemaster.enabledServers
    val landscape = isLandscape()
    val screenHeightDp = LocalConfiguration.current.screenHeightDp
    // as many rows as fit; sideways there is less height
    val fitSize = if (landscape) 3 else ((screenHeightDp * 0.12f) / ServerRowDp).toInt().coerceIn(3, 6)
    val pageSize = if (Timemaster.serversPerPage > 0) Timemaster.serversPerPage else fitSize
    var showPageSize by remember { mutableStateOf(false) }
    var showCounts by remember { mutableStateOf(false) }
    var stratumOf by remember { mutableStateOf<TmServer?>(null) }
    val pages = ((enabled.size + pageSize - 1) / pageSize).coerceAtLeast(1)
    // The dot sits on the server being asked. Between two requests of a reopened tab (and while the tab is opening)
    // that is the one asked last, so the list opens on its page with the dot there, and the dot then slides on.
    val dotHost = Timemaster.activeHost ?: if (Timemaster.requestsPaused) null else Timemaster.lastRequestedHost
    val activeIdx = enabled.indexOfFirst { it.host == dotHost }

    val density = LocalDensity.current
    val rowPx = with(density) { ServerRowDp.dp.toPx() }
    val dotPx = with(density) { 8.dp.toPx() }
    val dotX = with(density) { 10.dp.roundToPx() }
    var shownPage by remember { mutableIntStateOf(if (activeIdx >= 0) activeIdx / pageSize else 0) }
    val page = shownPage.coerceIn(0, pages - 1)
    val dotY = remember { Animatable(if (activeIdx >= 0) (activeIdx % pageSize) * rowPx + (rowPx - dotPx) / 2f else 0f) }
    val dotAlpha = remember { Animatable(if (activeIdx >= 0) 1f else 0f) }
    var dotVisible by remember { mutableStateOf(activeIdx >= 0) }
    val hopMs = (Timemaster.stepMs * 0.6f).toInt().coerceIn(150, 700)
    // fades are shorter when the dot moves on quickly
    val fadeMs = (Timemaster.stepMs * 0.4f).toInt().coerceIn(80, 250)

    // The dot slides to the server being asked, easing in and out. When the next server is on the next page,
    // the dot fades out, the names switch, and a new dot fades in at the top.
    // Moving and fading are separate jobs: a new server being asked never interrupts a fade half-way,
    // which used to leave the dot dim when servers followed each other quickly.
    LaunchedEffect(activeIdx, pageSize) {
        if (activeIdx < 0) {
            dotVisible = false
            return@LaunchedEffect
        }
        val targetPage = activeIdx / pageSize
        val targetY = (activeIdx % pageSize) * rowPx + (rowPx - dotPx) / 2f
        if (targetPage != shownPage && pageSize == 1) {
            // one server per page: the dot stays where it is, only the name changes under it
            shownPage = targetPage
            dotY.snapTo(targetY)
            dotVisible = true
        } else if (targetPage != shownPage) {
            dotVisible = false
            delay(fadeMs.toLong())
            shownPage = targetPage
            dotY.snapTo(targetY)
            dotVisible = true
        } else if (!dotVisible) {
            dotY.snapTo(targetY)
            dotVisible = true
        } else {
            dotY.animateTo(targetY, tween(hopMs, easing = FastOutSlowInEasing))
        }
    }
    LaunchedEffect(dotVisible, fadeMs) {
        dotAlpha.animateTo(if (dotVisible) 1f else 0f, tween(fadeMs))
    }

    if (showPageSize) PageSizeDialog(fitSize) { showPageSize = false }
    if (showCounts) ServerCountDialog(enabled) { showCounts = false }
    stratumOf?.let { server ->
        StratumDialog(
            sample = server.sample,
            onDismiss = { stratumOf = null },
            host = server.host,
            note = when {
                server.blocked -> "This server refused our request (DENY or RSTR), so it is left alone until you edit the list or restart the app."
                server.ignoredStratum > 0 -> "It answered with stratum ${server.ignoredStratum}, which means it is not synchronized. Its answers are ignored."
                server.problem != null -> "No usable answer: ${server.problem}."
                else -> null
            },
        )
    }
    Column(Modifier.fillMaxWidth()) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            Box(
                Modifier
                    .clip(RoundedCornerShape(50))
                    .background(MaterialTheme.colorScheme.primary)
                    .clickable(onClick = onEdit)
                    .padding(horizontal = 14.dp, vertical = 6.dp),
            ) {
                Text("NTP servers", fontSize = 15.sp, fontFamily = CalMono, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onPrimary, maxLines = 1)
            }
            Box(Modifier.clip(RoundedCornerShape(12.dp)).clickable { showCounts = true }.padding(horizontal = 4.dp, vertical = 4.dp)) {
                Text(
                    if (enabled.size == 1) "1 server" else "${enabled.size} servers",
                    fontSize = 15.sp, fontFamily = CalMono, fontWeight = FontWeight.SemiBold, color = mutedColor(), maxLines = 1,
                )
            }
        }
        Spacer(Modifier.height(10.dp))
        Box(Modifier.fillMaxWidth().height(ServerRowDp.dp * pageSize)) {
            Column {
                enabled.drop(page * pageSize).take(pageSize).forEach { server ->
                    Row(Modifier.fillMaxWidth().height(ServerRowDp.dp), verticalAlignment = Alignment.CenterVertically) {
                        Spacer(Modifier.width(28.dp))
                        Text(
                            server.host,
                            modifier = Modifier.weight(1f),
                            fontSize = 15.sp, fontFamily = CalMono, fontWeight = FontWeight.Bold,
                            color = if (server.blocked) mutedColor() else MaterialTheme.colorScheme.onSurface,
                            maxLines = 1, overflow = TextOverflow.Ellipsis,
                        )
                        Spacer(Modifier.width(8.dp))
                        Box(
                            Modifier
                                .fillMaxHeight()
                                .clip(RoundedCornerShape(8.dp))
                                .clickable { stratumOf = server }
                                .padding(horizontal = 4.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                stratumText(server),
                                fontSize = 13.sp, fontFamily = CalMono, fontWeight = FontWeight.SemiBold, color = mutedColor(), maxLines = 1,
                            )
                        }
                    }
                }
            }
            Box(
                Modifier
                    .offset { IntOffset(dotX, dotY.value.roundToInt()) }
                    .graphicsLayer { alpha = dotAlpha.value }
                    .size(8.dp)
                    .clip(CircleShape)
                    .background(MaterialTheme.colorScheme.primary),
            )
        }
        Spacer(Modifier.height(8.dp))
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Box(
                Modifier
                    .clip(RoundedCornerShape(50))
                    .background(MaterialTheme.colorScheme.onSurface.copy(alpha = 0.12f))
                    .clickable { showPageSize = true }
                    .padding(horizontal = 10.dp, vertical = 3.dp),
            ) {
                Text("${page + 1}/$pages", fontSize = 12.sp, fontFamily = CalMono, fontWeight = FontWeight.Bold, color = mutedColor(), maxLines = 1)
            }
            Spacer(Modifier.width(28.dp))
            Box(Modifier.clip(RoundedCornerShape(12.dp)).clickable(onClick = onRate).padding(vertical = 4.dp, horizontal = 4.dp)) {
                Text(rateLabel(), fontSize = 15.sp, fontFamily = CalMono, fontWeight = FontWeight.SemiBold, color = mutedColor(), maxLines = 1)
            }
        }
    }
}

/** Which of the list's groups a server belongs to, in the order the groups are shown. */
private fun serverGroup(server: TmServer): String = when {
    server.blocked -> "refused"
    server.ignoredStratum > 0 -> "ignored"
    server.sample != null -> "s${server.sample!!.stratum}"
    server.problem != null -> "none"
    else -> "unasked"
}

private fun groupTitle(key: String): String = when {
    key == "refused" -> "Refused our request"
    key == "ignored" -> "Not synchronized, ignored"
    key == "none" -> "Didn't answer"
    key == "unasked" -> "Not asked yet"
    else -> "Stratum ${key.removePrefix("s")}"
}

/** How many servers sit in each stratum (and how many didn't answer or weren't asked), each line opening its servers. */
@Composable
private fun ServerCountDialog(servers: List<TmServer>, onDismiss: () -> Unit) {
    var open by remember { mutableStateOf<String?>(null) }
    val groups = servers.groupBy(::serverGroup)
    val strata = groups.keys.filter { it.startsWith("s") }.sortedBy { it.removePrefix("s").toIntOrNull() ?: 99 }
    val keys = strata + listOf("none", "unasked") + listOf("refused", "ignored").filter { groups.containsKey(it) }
    val current = open
    InfoDialog(if (current == null) "Servers by stratum" else groupTitle(current), onDismiss) {
        if (current == null) {
            Text(
                "Tap a line to see its servers. Stratum is the number of steps from a reference clock; lower is closer to it, not always better.",
                fontSize = 12.sp, color = mutedColor(),
            )
            keys.forEach { key ->
                val n = groups[key]?.size ?: 0
                Row(
                    Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .clickable(enabled = n > 0) { open = key }
                        .padding(vertical = 8.dp, horizontal = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(groupTitle(key), fontFamily = CalMono, fontSize = 14.sp, modifier = Modifier.weight(1f), color = if (n > 0) MaterialTheme.colorScheme.onSurface else mutedColor())
                    Text(n.toString(), fontFamily = CalMono, fontSize = 14.sp, fontWeight = FontWeight.Bold, color = if (n > 0) MaterialTheme.colorScheme.primary else mutedColor())
                }
            }
            Text("${servers.size} servers in the list.", fontSize = 12.sp, color = mutedColor())
        } else {
            TextButton(onClick = { open = null }) { Text("‹ All groups") }
            val list = groups[current].orEmpty()
            if (list.isEmpty()) Text("None.", fontSize = 13.sp, color = mutedColor())
            list.forEach { server ->
                Column(Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
                    Text(server.host, fontFamily = CalMono, fontWeight = FontWeight.Bold, fontSize = 14.sp)
                    val detail = server.sample?.let { resultMsText(-it.offsetNs / 1e6, it.errorNs / 1e6) } ?: server.problem
                    if (detail != null) Text(detail, fontFamily = CalMono, fontSize = 12.sp, color = mutedColor())
                }
            }
        }
    }
}

/** How many servers the list shows on a page. */
@Composable
private fun PageSizeDialog(fitSize: Int, onDismiss: () -> Unit) {
    val choices = listOf(0, 1, 2, 3, 4, 5, 6, 8, 10, 12)
    InfoDialog("Servers per page", onDismiss) {
        Text(
            "With one server per page the dot stays in place and only the name under it changes.",
            fontSize = 12.sp, color = mutedColor(),
        )
        choices.forEach { n ->
            Row(
                Modifier
                    .fillMaxWidth()
                    .selectable(selected = n == Timemaster.serversPerPage, role = Role.RadioButton) { Timemaster.selectServersPerPage(n) }
                    .padding(vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                RadioButton(
                    selected = n == Timemaster.serversPerPage,
                    onClick = null,
                    colors = RadioButtonDefaults.colors(unselectedColor = mutedColor()),
                )
                Spacer(Modifier.width(12.dp))
                Text(if (n == 0) "Fit the screen ($fitSize now)" else n.toString(), fontFamily = CalMono, fontSize = 14.sp)
            }
        }
    }
}

private fun stratumText(server: TmServer): String {
    val s = server.sample
    return when {
        server.blocked -> "refused"
        server.ignoredStratum > 0 -> "Stratum ${server.ignoredStratum}, ignored"
        s != null -> "Stratum ${s.stratum}"
        server.problem != null -> "no answer"
        else -> "Stratum –"
    }
}

/** "1.2 s/request": how often one request goes out, whichever server it's for. */
private fun rateLabel(): String {
    if (Timemaster.requestsPaused) return "stopped"
    val n = Timemaster.enabledServers.count { !it.blocked }
    if (n == 0) return "–"
    return String.format(Locale.ROOT, "%.1f s/request", Timemaster.stepMs / 1000.0)
}

// ---- the middle section -----------------------------------------------------------------------------

/** Δt_i = ( −0.339 ± 0.339 ) s: the newest single answer, from whichever server was asked last. */
@Composable
private fun FormulaLine(onClick: () -> Unit) {
    val s = Timemaster.lastResult
    val outer = 18.sp
    Row(verticalAlignment = Alignment.CenterVertically) {
        // The little i is its own text, pushed down without changing the line's height,
        // so "Δt_i =(" stays vertically centered on the pill like ") s".
        Text("Δt", fontSize = outer, fontFamily = CalMono, fontWeight = FontWeight.Bold, maxLines = 1, softWrap = false)
        Text(
            "i",
            fontSize = outer * 0.618f, fontFamily = CalMono, fontWeight = FontWeight.Bold, maxLines = 1, softWrap = false,
            modifier = Modifier.offset(y = 5.dp),
        )
        Text(" =(", fontSize = outer, fontFamily = CalMono, fontWeight = FontWeight.Bold, maxLines = 1, softWrap = false)
        Spacer(Modifier.width(4.dp))
        Box(
            Modifier
                .clip(RoundedCornerShape(50))
                .background(MaterialTheme.colorScheme.primary)
                .clickable(enabled = s != null, onClick = onClick)
                .padding(horizontal = 10.dp, vertical = 3.dp),
        ) {
            Text(
                if (s == null) "–.––– ± –.–––" else String.format(Locale.ROOT, "%+.3f ± %.3f", -s.offsetNs / 1e9, s.errorNs / 1e9),
                fontSize = 15.sp, fontFamily = CalMono, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onPrimary,
                maxLines = 1, softWrap = false,
            )
        }
        Spacer(Modifier.width(4.dp))
        Text(") s", fontSize = outer, fontFamily = CalMono, fontWeight = FontWeight.Bold, maxLines = 1, softWrap = false)
    }
}

/**
 * Its lap is how often the displayed Δt updates. Lit while servers are being asked. Tap: update now.
 * Press and hold: stop or resume asking. While asking is stopped it is dark, rests at 12 and doesn't move,
 * because nothing is going on that it could show, and a tap has nothing to do.
 */
@Composable
private fun TimemasterStopwatch(modifier: Modifier) {
    val haptics = LocalHapticFeedback.current
    val stopped = Timemaster.requestsPaused
    var now by remember { mutableLongStateOf(SystemClock.elapsedRealtime()) }
    val periodMs = (if (Timemaster.displayIntervalMs <= 0) Timemaster.stepMs else Timemaster.displayIntervalMs.toLong()).coerceAtLeast(1L)
    // a hand that turns in two seconds or less is redrawn every frame, whatever the refresh setting says
    val rate = if (periodMs <= 2000L) 0 else ViewSettings.dialRefreshMs
    LaunchedEffect(rate, stopped) {
        if (stopped) {
            // nothing moves, so nothing needs redrawing
            now = SystemClock.elapsedRealtime()
        } else if (rate <= 0) {
            while (true) withFrameMillis { now = SystemClock.elapsedRealtime() }
        } else {
            while (true) {
                now = SystemClock.elapsedRealtime()
                delay(rate.toLong())
            }
        }
    }
    val shownAt = Timemaster.shownAt
    val fresh = if (shownAt == 0L) 0f else ((now - shownAt).toFloat() / periodMs).coerceIn(0f, 1f)
    val hand = remember { SmoothHand() }
    val handFraction = hand.fraction(shownAt, fresh, now)
    val fraction = if (stopped) 0f else handFraction
    val description = if (stopped) {
        "Asking servers is stopped. Press and hold to resume."
    } else {
        "Time until the displayed offset updates. Tap to update now, press and hold to stop asking servers."
    }
    StopwatchDial(
        modifier = modifier,
        fraction = fraction,
        solid = !stopped && periodMs < 1000L,
        lit = !stopped,
        description = description,
        onClick = { if (!stopped) Timemaster.publishNow() },
        onLongClick = {
            haptics.performHapticFeedback(HapticFeedbackType.LongPress)
            Timemaster.selectRequestsPaused(!Timemaster.requestsPaused)
        },
    )
}

// ---- dialogs ----------------------------------------------------------------------------------------

/** One row of the editor while it is being edited: the server and whether it is ticked. */
private class DraftServer(val host: String, on: Boolean) {
    var on by mutableStateOf(on)
}

/**
 * Edit the server list on a copy: tick servers on and off, drag them into order, swipe them away, search the
 * list, paste new ones on top. Nothing happens to the real list until Done is pressed.
 */
@Composable
private fun ServerEditorDialog(onDismiss: () -> Unit) {
    val draft = remember { mutableStateListOf<DraftServer>().apply { addAll(Timemaster.servers.map { DraftServer(it.host, it.enabled) }) } }
    // the lists to ask, also on a copy until Done
    val draftLists = remember { mutableStateListOf<Long>().apply { addAll(ServerLists.activeIds) } }
    val viaLists = ServerLists.lists.filter { it.id in draftLists }.flatMap { it.hosts }.toSet()
    var input by remember { mutableStateOf("") }
    var message by remember { mutableStateOf<String?>(null) }
    var invalid by remember { mutableStateOf(false) }
    var query by remember { mutableStateOf("") }
    var addedCount by remember { mutableIntStateOf(0) }
    val listState = rememberLazyListState()
    val landscape = isLandscape()
    val q = query.trim()
    val visible = if (q.isEmpty()) draft.toList() else draft.filter {
        it.host.contains(q, ignoreCase = true) || (serverNote(it.host) ?: "").contains(q, ignoreCase = true)
    }
    LaunchedEffect(addedCount) {
        if (addedCount > 0) listState.animateScrollToItem(0)
    }

    fun move(server: DraftServer, delta: Int): Boolean {
        val from = draft.indexOf(server)
        val to = from + delta
        if (from < 0 || to !in draft.indices) return false
        draft.removeAt(from)
        draft.add(to, server)
        return true
    }

    fun add() {
        val (hosts, ignored) = Timemaster.parseHosts(input, draft.map { it.host }.toSet())
        if (hosts.isEmpty()) {
            invalid = true
            return
        }
        // on top, in the order they were pasted
        draft.addAll(0, hosts.map { DraftServer(it, true) })
        input = ""
        query = ""
        addedCount++
        message = if (ignored == 0) "Added ${hosts.size}" else "Added ${hosts.size}, ignored $ignored"
    }

    val intro: @Composable () -> Unit = {
        Text(
            "Switch on whole lists, and tick single servers. They are asked in the order below: drag a handle to reorder. " +
                "Swiping a row away removes the server from every list. New servers go to Favorites. Changes apply when you press Done.",
            fontSize = 12.sp,
            color = mutedColor(),
        )
    }
    val listsSection: @Composable () -> Unit = {
        // a few lists show at once; with many the block scrolls, so the server list keeps its room
        Column(Modifier.fillMaxWidth().heightIn(max = 132.dp).verticalScroll(rememberScrollState())) {
            Text("Lists to ask", fontSize = 13.sp, fontWeight = FontWeight.Bold)
            ServerLists.lists.forEach { l ->
                val on = l.id in draftLists
                Row(
                    Modifier
                        .fillMaxWidth()
                        .toggleable(value = on, role = Role.Checkbox) { checked ->
                            if (checked) draftLists.add(l.id) else draftLists.remove(l.id)
                        }
                        .padding(vertical = 2.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Checkbox(checked = on, onCheckedChange = null, colors = CheckboxDefaults.colors(uncheckedColor = mutedColor()))
                    Spacer(Modifier.width(12.dp))
                    Column {
                        Text(l.name, fontFamily = CalMono, fontWeight = FontWeight.Bold, fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(if (l.hosts.size == 1) "1 server" else "${l.hosts.size} servers", fontSize = 11.sp, color = mutedColor())
                    }
                }
            }
        }
    }
    val addField: @Composable () -> Unit = {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.Top) {
            OutlinedTextField(
                value = input,
                onValueChange = {
                    input = it
                    invalid = false
                    message = null
                },
                label = { Text("Add servers") },
                singleLine = false,
                maxLines = 3,
                isError = invalid,
                supportingText = {
                    Text(
                        message ?: if (invalid) "Nothing to add: not host names, or already in the list" else "One per line. Lines starting with # are ignored.",
                        fontSize = 11.sp,
                    )
                },
                modifier = Modifier.weight(1f),
            )
            TextButton(enabled = input.isNotBlank(), onClick = { add() }, modifier = Modifier.padding(top = 8.dp)) { Text("Add") }
        }
    }
    val searchField: @Composable () -> Unit = {
        OutlinedTextField(
            value = query,
            onValueChange = { query = it },
            label = { Text("Search") },
            singleLine = true,
            supportingText = if (q.isEmpty()) null else ({ Text("Clear the search to drag servers into a new order.", fontSize = 11.sp) }),
            modifier = Modifier.fillMaxWidth(),
        )
    }
    val list: @Composable (Modifier) -> Unit = { modifier ->
        if (visible.isEmpty()) {
            Text(if (q.isEmpty()) "No servers. Add some above." else "No server matches.", color = mutedColor(), modifier = Modifier.padding(vertical = 12.dp))
        } else {
            EditList(
                items = visible,
                key = { it.host },
                onMove = { server, delta -> move(server, delta) },
                onRemove = { draft.remove(it) },
                modifier = modifier,
                reorderable = q.isEmpty(),
                state = listState,
            ) { server ->
                val via = server.host in viaLists
                Checkbox(
                    checked = server.on || via,
                    onCheckedChange = { server.on = it },
                    enabled = !via,
                    colors = CheckboxDefaults.colors(uncheckedColor = mutedColor()),
                )
                Column(Modifier.weight(1f)) {
                    Text(server.host, fontFamily = CalMono, fontWeight = FontWeight.Bold, fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    val live = Timemaster.servers.firstOrNull { it.host == server.host }
                    val line = live?.problem ?: serverNote(server.host)
                    val inLists = ServerLists.listNames(server.host)
                    val full = listOfNotNull(line, if (inLists.isEmpty()) null else "on $inLists").joinToString(" · ")
                    if (full.isNotEmpty()) Text(full, fontSize = 11.sp, color = mutedColor(), maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = !landscape),
        modifier = if (landscape) Modifier.padding(horizontal = 24.dp).widthIn(max = 700.dp) else Modifier,
        containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
        titleContentColor = MaterialTheme.colorScheme.onSurface,
        textContentColor = MaterialTheme.colorScheme.onSurface,
        title = if (landscape) null else ({ Text("NTP servers") }),
        text = {
            if (landscape) {
                Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                    Column(Modifier.weight(1f).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("NTP servers", style = MaterialTheme.typography.titleMedium)
                        intro()
                        listsSection()
                        addField()
                        searchField()
                    }
                    Box(Modifier.weight(1f)) { list(Modifier.heightIn(max = 260.dp)) }
                }
            } else {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    intro()
                    listsSection()
                    addField()
                    searchField()
                    list(Modifier.heightIn(max = 300.dp))
                }
            }
        },
        confirmButton = {
            TextButton(onClick = {
                Timemaster.replaceServers(draft.map { it.host to it.on })
                ServerLists.setActiveIds(draftLists)
                onDismiss()
            }) { Text("Done") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

@Composable
private fun RateDialog(onDismiss: () -> Unit) {
    val allowFast = Calibrator.allowFast
    val choices = remember(allowFast) { (if (allowFast) listOf(15) else emptyList()) + listOf(30, 60, 300, 900) }
    val n = Timemaster.enabledServers.count { !it.blocked }
    InfoDialog("Ask each server every…", onDismiss) {
        choices.forEach { sec ->
            Row(
                Modifier
                    .fillMaxWidth()
                    .selectable(selected = sec == Timemaster.perServerSec, role = Role.RadioButton) { Timemaster.selectPerServerSec(sec) }
                    .padding(vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                RadioButton(
                    selected = sec == Timemaster.perServerSec,
                    onClick = null,
                    colors = RadioButtonDefaults.colors(unselectedColor = mutedColor()),
                )
                Spacer(Modifier.width(12.dp))
                Text(if (sec == 30) "${intervalShort(sec)}  (default)" else intervalShort(sec), fontFamily = CalMono, fontSize = 14.sp)
            }
        }
        Row(
            Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(12.dp))
                .toggleable(value = Timemaster.requestsPaused, role = Role.Checkbox) { Timemaster.selectRequestsPaused(it) }
                .padding(vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Checkbox(
                checked = Timemaster.requestsPaused,
                onCheckedChange = null,
                colors = CheckboxDefaults.colors(uncheckedColor = mutedColor()),
            )
            Spacer(Modifier.width(12.dp))
            Column {
                Text("Stopped", fontFamily = CalMono, fontSize = 14.sp)
                Text("Nothing is asked. Press and hold the stopwatch to switch this.", fontSize = 12.sp, color = mutedColor())
            }
        }
        Spacer(Modifier.height(8.dp))
        Text("Ask while…", fontSize = 13.sp, color = mutedColor())
        listOf(false to "only this tab is open", true to "the app is open (any tab)").forEach { (wholeApp, label) ->
            Row(
                Modifier
                    .fillMaxWidth()
                    .selectable(selected = wholeApp == Timemaster.askWhileAppOpen, role = Role.RadioButton) { Timemaster.selectAskWhileAppOpen(wholeApp) }
                    .padding(vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                RadioButton(
                    selected = wholeApp == Timemaster.askWhileAppOpen,
                    onClick = null,
                    colors = RadioButtonDefaults.colors(unselectedColor = mutedColor()),
                )
                Spacer(Modifier.width(12.dp))
                Text(label, fontFamily = CalMono, fontSize = 14.sp)
            }
        }
        val perRequest = if (n == 0) "–" else String.format(Locale.ROOT, "%.1f s", Timemaster.perServerSec / n.toDouble())
        Text(
            "Every server is asked at this rate, so with $n ${if (n == 1) "server" else "servers"} a request goes out every $perRequest. " +
                "Never faster than every 15 s per server. Nothing is asked while the app is closed or in the background.",
            fontSize = 12.sp,
            color = mutedColor(),
        )
    }
}

@Composable
private fun DisplayDialog(onDismiss: () -> Unit) {
    val presets = listOf(0 to "After every request", 1000 to "1 s", 5000 to "5 s", 10_000 to "10 s")
    val current = Timemaster.displayIntervalMs
    val isCustom = presets.none { it.first == current }
    var custom by remember { mutableStateOf(if (isCustom) String.format(Locale.ROOT, "%.1f", current / 1000.0) else "") }
    var invalid by remember { mutableStateOf(false) }
    InfoDialog("Update the display…", onDismiss) {
        presets.forEach { (ms, label) ->
            Row(
                Modifier
                    .fillMaxWidth()
                    .selectable(selected = ms == current, role = Role.RadioButton) {
                        Timemaster.selectDisplayIntervalMs(ms)
                        onDismiss()
                    }
                    .padding(vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                RadioButton(selected = ms == current, onClick = null, colors = RadioButtonDefaults.colors(unselectedColor = mutedColor()))
                Spacer(Modifier.width(12.dp))
                Text(label, fontFamily = CalMono, fontSize = 14.sp)
            }
        }
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            RadioButton(selected = isCustom, onClick = null, colors = RadioButtonDefaults.colors(unselectedColor = mutedColor()))
            Spacer(Modifier.width(4.dp))
            OutlinedTextField(
                value = custom,
                onValueChange = {
                    custom = it
                    invalid = false
                },
                label = { Text("Custom (seconds)") },
                singleLine = true,
                isError = invalid,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                modifier = Modifier.weight(1f),
            )
            TextButton(
                enabled = custom.isNotBlank(),
                onClick = {
                    val seconds = custom.replace(',', '.').toDoubleOrNull()
                    if (seconds != null && seconds >= 0.1 && seconds <= 3600.0) {
                        Timemaster.selectDisplayIntervalMs((seconds * 1000).roundToInt())
                        onDismiss()
                    } else {
                        invalid = true
                    }
                },
            ) { Text("Use") }
        }
        Text(
            "How often the big offset on this screen takes the newest combined result. " +
                "The requests to the servers go on at their own pace.",
            fontSize = 12.sp,
            color = mutedColor(),
        )
    }
}

package io.github.octy1003.timekeeper

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.basicMarquee
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.foundation.clickable
import androidx.compose.ui.draw.clip
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.BaselineShift
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.temporal.ChronoUnit

/** All eyeballed sizes live here, so real specs can replace them in one spot. */
private object Dims {
    val ScreenPadding = 16.dp
    val TopPadding = 24.dp
    val BlockSpacing = 28.dp
    val UtcCardRadius = 48.dp

    val Abbr: TextUnit = 24.sp
    val Clock: TextUnit = 28.sp
    val ClockDayMark: TextUnit = 16.sp
    val Name: TextUnit = 13.sp
    val NameLineHeight: TextUnit = 16.sp
    val Offset: TextUnit = 13.sp
    val Cities: TextUnit = 10.sp
    val SwitchDate: TextUnit = 10.sp
}

private val Mono = FontFamily.Monospace
private val ClockStyle = TextStyle(
    fontFamily = Mono,
    fontWeight = FontWeight.SemiBold,
    fontSize = Dims.Clock,
)

@Composable
private fun dimColor(): Color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.4f)

@Composable
fun TimezonesScreen(modifier: Modifier = Modifier) {
    val now by rememberNow()
    var editing by remember { mutableStateOf(false) }

    if (isLandscape()) {
        // sideways: UTC card with the map under it on the left, the timezone entries on the right
        val showLeft = ViewSettings.showUtcCard || ViewSettings.showMap
        Row(
            modifier.fillMaxSize().padding(horizontal = Dims.ScreenPadding),
            horizontalArrangement = Arrangement.spacedBy(Dims.ScreenPadding),
        ) {
            if (showLeft) {
                Column(
                    Modifier
                        .weight(1f)
                        .fillMaxHeight()
                        .verticalScroll(rememberScrollState())
                        .padding(top = Dims.TopPadding, bottom = 24.dp),
                    verticalArrangement = Arrangement.spacedBy(Dims.BlockSpacing),
                ) {
                    if (ViewSettings.showUtcCard) UtcCard(now)
                    if (ViewSettings.showMap) {
                        DayNightMap(now, onTap = { _, _ -> ViewSettings.cyclePlaceDisplay() })
                    }
                }
            }
            ZoneList(Modifier.weight(1f), now, inlineExtras = false, onEdit = { editing = true })
        }
    } else {
        ZoneList(
            modifier.padding(horizontal = Dims.ScreenPadding),
            now,
            inlineExtras = true,
            onEdit = { editing = true },
        )
    }

    if (editing) {
        ZoneEditorDialog(onDismiss = { editing = false })
    }
}

/** The timezone blocks and the edit button. Upright, the UTC card and the map are part of this list too. */
@Composable
private fun ZoneList(modifier: Modifier, now: Instant, inlineExtras: Boolean, onEdit: () -> Unit) {
    val zones = ZoneStore.zones
    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(top = Dims.TopPadding, bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(Dims.BlockSpacing),
    ) {
        if (inlineExtras && ViewSettings.showUtcCard) item { UtcCard(now) }
        itemsIndexed(zones, key = { _, def -> def.zoneId.id }) { _, def ->
            ZoneBlock(def, now)
        }
        item {
            Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                FilledIconButton(
                    onClick = onEdit,
                    modifier = Modifier.size(56.dp),
                    colors = IconButtonDefaults.filledIconButtonColors(
                        containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                        contentColor = MaterialTheme.colorScheme.primary,
                    ),
                ) { Icon(Icons.Filled.Edit, contentDescription = "Edit timezones") }
            }
        }
        if (inlineExtras && ViewSettings.showMap) {
            // tap the map to cycle the saved places: hidden, dots, dots with names
            item { DayNightMap(now, onTap = { _, _ -> ViewSettings.cyclePlaceDisplay() }) }
        }
    }
}

@Composable
private fun UtcCard(now: Instant) {
    Surface(
        color = MaterialTheme.colorScheme.primary,
        contentColor = MaterialTheme.colorScheme.onPrimary,
        shape = RoundedCornerShape(Dims.UtcCardRadius),
    ) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 28.dp, vertical = 18.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("UTC", fontSize = Dims.Abbr, fontWeight = FontWeight.Bold)
                Spacer(Modifier.weight(1f))
                Text(
                    clockText(now, ZoneOffset.UTC),
                    style = ClockStyle,
                    maxLines = 1,
                    softWrap = false,
                )
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    "Coordinated Universal Time",
                    fontSize = Dims.Name,
                    fontFamily = Mono,
                    modifier = Modifier.weight(1f),
                )
                Text("UTC+0", fontSize = Dims.Offset, fontFamily = Mono)
            }
        }
    }
}

@Composable
@OptIn(ExperimentalFoundationApi::class)
private fun ZoneBlock(def: ZoneDef, now: Instant) {
    val info = zoneInfo(def, now)
    var showSwitches by remember { mutableStateOf(false) }
    if (showSwitches) SwitchDialog(def, now) { showSwitches = false }
    Column(Modifier.fillMaxWidth()) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            AbbrChip(def.stdAbbr, active = !info.isDst)
            def.dstAbbr?.let { AbbrChip(it, active = info.isDst) }
            info.nextSwitch?.let { date ->
                SwitchDate(date, onClick = { showSwitches = true })
            }
            Spacer(Modifier.weight(1f))
            Text(clockText(now, def.zoneId), style = ClockStyle, maxLines = 1, softWrap = false)
        }
        Spacer(Modifier.size(4.dp))
        NameRow(def.stdName, formatOffset(info.std), active = !info.isDst)
        if (def.dstName != null && info.dst != null) {
            NameRow(def.dstName, formatOffset(info.dst), active = info.isDst)
        }
        CityTicker(def.cities)
    }
}

private val FadeWidth = 24.dp

/** How far in from the left edge a moving list starts, so the first city can be read before it fades out. */
private val StartInset = 56.dp

/**
 * The city list. If it fits it just sits there. If not, it scrolls constantly and fades at the edges,
 * starting a little in from the left so the first city can be read before it slides away.
 */
@Composable
@OptIn(ExperimentalFoundationApi::class)
private fun CityTicker(cities: List<String>) {
    val text = cities.joinToString("  •  ")
    val style = TextStyle(fontSize = Dims.Cities, fontFamily = Mono, fontWeight = FontWeight.Bold)
    val measurer = rememberTextMeasurer()
    val textWidth = remember(text) { measurer.measure(text, style, softWrap = false, maxLines = 1).size.width }

    // BoxWithConstraints knows the width right away, so the very first frame is already the right one
    BoxWithConstraints(Modifier.fillMaxWidth().padding(top = 12.dp)) {
        val moves = textWidth > constraints.maxWidth
        if (!ViewSettings.scrolling) {
            Text(text, style = style)
        } else if (moves) {
            Text(
                text,
                style = style,
                maxLines = 1,
                softWrap = false,
                modifier = Modifier
                    .fillMaxWidth()
                    .fadeEdges(FadeWidth)
                    // no waiting at the start or between rounds: the ticker just keeps moving
                    .basicMarquee(iterations = Int.MAX_VALUE, repeatDelayMillis = 0, initialDelayMillis = 0)
                    .padding(start = StartInset),
            )
        } else {
            Text(text, style = style, maxLines = 1, softWrap = false)
        }
    }
}

@Composable
private fun AbbrChip(text: String, active: Boolean) {
    val cs = MaterialTheme.colorScheme
    val base = if (active) Modifier.background(cs.primary, RoundedCornerShape(50)) else Modifier
    Text(
        text,
        fontSize = Dims.Abbr,
        fontWeight = FontWeight.Bold,
        color = if (active) cs.onPrimary else dimColor(),
        modifier = base.padding(horizontal = 8.dp, vertical = 2.dp),
    )
}

@Composable
private fun SwitchDate(date: LocalDate, onClick: () -> Unit) {
    Column(
        Modifier
            .padding(start = 4.dp)
            .clip(RoundedCornerShape(8.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 4.dp, vertical = 2.dp),
    ) {
        val style = TextStyle(fontFamily = Mono, fontSize = Dims.SwitchDate, fontWeight = FontWeight.Bold)
        Text("${date.year}.", style = style, color = dimColor())
        Text("%02d.%02d".format(date.monthValue, date.dayOfMonth), style = style, color = dimColor())
    }
}

@Composable
private fun NameRow(name: String, offset: String, active: Boolean) {
    val color = if (active) MaterialTheme.colorScheme.onSurface else dimColor()
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 2.dp)) {
        Box(Modifier.width(16.dp)) { if (active) Text("●", fontSize = 9.sp, color = color) }
        Text(
            name,
            fontSize = Dims.Name,
            lineHeight = Dims.NameLineHeight,
            fontFamily = Mono,
            fontWeight = FontWeight.Medium,
            color = color,
            modifier = Modifier.weight(1f),
        )
        Text(offset, fontSize = Dims.Offset, fontFamily = Mono, fontWeight = FontWeight.Medium, color = color)
    }
}

/** 17:18:03, with a small ⁺ / ⁻ in front when the zone's date differs from UTC's. */
private fun clockText(now: Instant, zone: ZoneId): AnnotatedString {
    val local = now.atZone(zone)
    val utcDate = now.atZone(ZoneOffset.UTC).toLocalDate()
    val dayShift = ChronoUnit.DAYS.between(utcDate, local.toLocalDate())
    val body = if (Performance.current.seconds) "%d:%02d:%02d".format(local.hour, local.minute, local.second)
        else "%d:%02d".format(local.hour, local.minute)
    return buildAnnotatedString {
        if (dayShift != 0L) {
            withStyle(SpanStyle(baselineShift = BaselineShift.Superscript, fontSize = Dims.ClockDayMark)) {
                append(if (dayShift > 0) "+" else "−")
            }
        }
        append(body)
    }
}

/** When and why the clocks change in this zone: the rule in words, then the switches 3 years back and ahead. */
@Composable
private fun SwitchDialog(def: ZoneDef, now: Instant, onDismiss: () -> Unit) {
    val events = remember(def.zoneId, now.epochSecond / 3600) { switchEvents(def, now) }
    val rules = remember(def.zoneId) { switchRuleSentences(def) }
    val next = events.firstOrNull { it.instant.isAfter(now) }
    InfoDialog("${def.stdAbbr} / ${def.dstAbbr ?: ""} switch", onDismiss) {
        Text(def.zoneId.id, fontSize = 12.sp, fontFamily = Mono, color = dimColor())
        Text("The rule", fontSize = 13.sp, fontWeight = FontWeight.Bold)
        if (rules.isEmpty()) {
            Text(
                "This zone has no repeating rule right now. Its switch dates come straight from the time zone database.",
                fontSize = 13.sp,
            )
        } else {
            rules.forEach { Text(it, fontSize = 13.sp) }
        }
        Text("The last 3 and the next 3 switches", fontSize = 13.sp, fontWeight = FontWeight.Bold)
        if (events.isEmpty()) {
            Text("This zone has no switches.", fontSize = 13.sp, color = dimColor())
        }
        events.forEach { e ->
            val past = e.instant.isBefore(now)
            val color = when {
                e == next -> MaterialTheme.colorScheme.primary
                past -> dimColor()
                else -> MaterialTheme.colorScheme.onSurface
            }
            Text(
                "%d.%02d.%02d. %s  %s → %s  %s → %s".format(
                    e.date.year, e.date.monthValue, e.date.dayOfMonth, e.weekday,
                    e.before, e.after, formatOffset(e.offsetBefore), formatOffset(e.offsetAfter),
                ),
                fontSize = 12.sp, fontFamily = Mono, color = color,
            )
        }
        Text(
            "Times are local time just before the switch and just after it. The highlighted line is the next one.",
            fontSize = 11.sp, color = dimColor(),
        )
    }
}

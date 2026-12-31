package io.github.octy1003.timekeeper

import java.time.LocalDate
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.basicMarquee
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.RadioButtonDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.time.Instant
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.exp
import kotlin.math.hypot
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.roundToInt
import kotlin.math.sqrt

// ---- the maths ---------------------------------------------------------------------------------------

/** Everything the chart needs to draw: columns, a smooth curve, and the axis ranges. Built by [HistMath.build]. */
class HistModel(
    val lo: Double,
    val hi: Double,
    /** width of one column, in seconds */
    val binWidth: Double,
    val counts: IntArray,
    /** the average error of the answers in each column, in seconds */
    val meanErr: DoubleArray,
    /** how many answers in each column the estimate left out (drawn hollow); [counts] holds the ones it used */
    val excluded: IntArray,
    /** the average error of those left-out answers, in seconds */
    val meanErrExcluded: DoubleArray,
    /** the answers the estimate used as a smooth curve, in "answers per column", sampled evenly from lo to hi */
    val curve: DoubleArray,
    /** the same for every answer, used or not (the dimmed line) */
    val curveAll: DoubleArray,
    val yTop: Double,
    val yStep: Double,
    val xStep: Double,
    val n: Int,
    /** how many of the [n] answers the estimate used */
    val nUsed: Int = 0,
    /** true when the x axis was fixed by the user: answers outside it are not drawn */
    val custom: Boolean = false,
) {
    /** The column an answer with this Δt falls in, or -1 when it is outside a fixed x range. */
    fun columnOf(v: Double): Int {
        val bins = counts.size
        if (custom && (v < lo || v > hi)) return -1
        return ((v - lo) / binWidth).toInt().coerceIn(0, bins - 1)
    }
}

object HistMath {
    // The list goes far beyond what a healthy phone needs. A clock that is a day or years off (or a server that
    // sends a garbage date) would otherwise need millions of columns and axis labels.
    private val NiceSeconds = doubleArrayOf(
        0.001, 0.002, 0.005, 0.01, 0.02, 0.05, 0.1, 0.2, 0.5, 1.0, 2.0, 5.0, 10.0, 20.0, 50.0, 100.0,
        200.0, 500.0, 1e3, 2e3, 5e3, 1e4, 2e4, 5e4, 1e5, 2e5, 5e5, 1e6, 2e6, 5e6, 1e7, 2e7, 5e7,
        1e8, 2e8, 5e8, 1e9, 2e9, 5e9, 1e10,
    )
    /** how many columns the error bars may add to each side of the axis */
    private const val MaxWiden = 40
    private val NiceCounts = doubleArrayOf(1.0, 2.0, 5.0, 10.0, 20.0, 50.0, 100.0, 200.0, 500.0, 1000.0)
    private const val CurvePoints = 160

    /**
     * [values] are Δt in seconds. [requestedBin] is the chosen column width in seconds, or 0 to let it
     * fit the data. A width that would need more than 80 columns is replaced by one that fits.
     * With [fitErrors] the x axis is widened (by whole columns) until every error bar of the answers the estimate
     * used fits. The dots of the left-out answers always fit, their error bars may reach past the edge.
     * [used] says for every answer whether the estimate used it.
     */
    fun build(
        values: DoubleArray,
        errors: DoubleArray,
        used: BooleanArray,
        requestedBin: Double,
        fitErrors: Boolean,
        rangeFrom: Double? = null,
        rangeTo: Double? = null,
    ): HistModel {
        if (values.isEmpty()) {
            return HistModel(-0.05, 0.05, 0.01, IntArray(10), DoubleArray(10), IntArray(10), DoubleArray(10), DoubleArray(0), DoubleArray(0), 5.0, 1.0, 0.05, 0, 0)
        }
        val custom = rangeFrom != null && rangeTo != null && rangeFrom < rangeTo
        val minV = values.min()
        val maxV = values.max()
        val range = max(maxV - minV, 0.001)
        var bw = requestedBin
        if (custom) {
            // a fixed range: the columns are fitted to it, and nothing outside it is drawn
            val span = rangeTo!! - rangeFrom!!
            if (bw <= 0.0 || span / bw > 80) {
                bw = NiceSeconds.firstOrNull { it >= span / 20 } ?: NiceSeconds.last()
                if (span / bw > 80) bw = NiceSeconds.firstOrNull { it >= span / 80 } ?: NiceSeconds.last()
            }
        } else if (bw <= 0.0 || range / bw > 80) {
            // A few wild answers must not decide the width of every column: fit the middle 90% of the answers,
            // and only if that would need more than 80 columns across the whole range, make the columns wider.
            val core = if (values.size >= 20) {
                val sorted = values.sortedArray()
                max(sorted[((sorted.size - 1) * 0.95).toInt()] - sorted[((sorted.size - 1) * 0.05).toInt()], 0.001)
            } else {
                range
            }
            bw = NiceSeconds.firstOrNull { it >= core / 20 } ?: NiceSeconds.last()
            if (range / bw > 80) bw = NiceSeconds.firstOrNull { it >= range / 80 } ?: NiceSeconds.last()
        }
        var lo = if (custom) floor(rangeFrom!! / bw) * bw else floor(minV / bw) * bw - bw
        var hi = if (custom) ceil(rangeTo!! / bw) * bw else ceil(maxV / bw) * bw + bw
        var bins = max(((hi - lo) / bw).roundToInt(), 1)
        while (!custom && bins < 6) {
            lo -= bw
            hi += bw
            bins += 2
        }
        var counts = IntArray(bins)
        var excluded = IntArray(bins)
        val errorSum = DoubleArray(bins)
        val errorSumEx = DoubleArray(bins)
        for (i in values.indices) {
            if (custom && (values[i] < lo || values[i] > hi)) continue
            val bin = ((values[i] - lo) / bw).toInt().coerceIn(0, bins - 1)
            if (used[i]) {
                counts[bin]++
                errorSum[bin] += errors[i]
            } else {
                excluded[bin]++
                errorSumEx[bin] += errors[i]
            }
        }
        var meanErr = DoubleArray(bins) { if (counts[it] > 0) errorSum[it] / counts[it] else 0.0 }
        var meanErrExcluded = DoubleArray(bins) { if (excluded[it] > 0) errorSumEx[it] / excluded[it] else 0.0 }
        if (fitErrors && !custom) {
            // every error bar is centered on its column and reaches meanErr to both sides
            var needLo = lo
            var needHi = hi
            for (i in 0 until bins) {
                if (counts[i] == 0) continue
                val center = lo + (i + 0.5) * bw
                needLo = minOf(needLo, center - meanErr[i])
                needHi = max(needHi, center + meanErr[i])
            }
            val before = ceil((lo - needLo) / bw - 1e-9).toInt().coerceIn(0, MaxWiden)
            val after = ceil((needHi - hi) / bw - 1e-9).toInt().coerceIn(0, MaxWiden)
            if (before > 0 || after > 0) {
                val oldCounts = counts
                val oldErr = meanErr
                val oldExcluded = excluded
                val oldErrEx = meanErrExcluded
                counts = IntArray(bins + before + after)
                meanErr = DoubleArray(bins + before + after)
                excluded = IntArray(bins + before + after)
                meanErrExcluded = DoubleArray(bins + before + after)
                for (i in 0 until bins) {
                    counts[i + before] = oldCounts[i]
                    meanErr[i + before] = oldErr[i]
                    excluded[i + before] = oldExcluded[i]
                    meanErrExcluded[i + before] = oldErrEx[i]
                }
                lo -= before * bw
                hi += after * bw
                bins += before + after
            }
        }
        // Each answer becomes a small bell (as wide as a column); their sum is the smooth curve.
        // The bright curve is made of the answers the estimate used, the dimmed one of all of them.
        val curve = DoubleArray(CurvePoints)
        val curveAll = DoubleArray(CurvePoints)
        val norm = 1.0 / sqrt(2.0 * Math.PI)
        for (j in 0 until CurvePoints) {
            val x = lo + (hi - lo) * j / (CurvePoints - 1)
            var sum = 0.0
            var sumUsed = 0.0
            for (i in values.indices) {
                val z = (x - values[i]) / bw
                if (abs(z) < 4.0) {
                    val bell = exp(-0.5 * z * z)
                    sum += bell
                    if (used[i]) sumUsed += bell
                }
            }
            curve[j] = sumUsed * norm
            curveAll[j] = sum * norm
        }
        val yMax = max(max(counts.max(), excluded.max()).toDouble(), curveAll.max()) * 1.15
        val yStep = NiceCounts.firstOrNull { yMax / it <= 5 } ?: NiceCounts.last()
        val yTop = max(ceil(yMax / yStep) * yStep, yStep)
        val xStep = NiceSeconds.firstOrNull { (hi - lo) / it <= 6 } ?: NiceSeconds.last()
        return HistModel(lo, hi, bw, counts, meanErr, excluded, meanErrExcluded, curve, curveAll, yTop, yStep, xStep, values.size, used.count { it }, custom)
    }
}

private fun tickLabel(v: Double, step: Double): String {
    if (abs(v) < step / 1000) return "0"
    val decimals = when {
        step >= 1 -> 0
        step >= 0.1 -> 1
        step >= 0.01 -> 2
        else -> 3
    }
    return String.format(Locale.ROOT, "%+." + decimals + "f", v)
}

// ---- the chart ---------------------------------------------------------------------------------------

/**
 * A histogram of Δt with axes. Tap the bottom strip (the x axis) to choose the column width, the left strip
 * (the y axis) to choose between a line and dots, and a dot in the plot to see the answers it is made of.
 * [onDot] gets the column and whether it is the hollow dot (answers left out of the estimate).
 */
@Composable
internal fun HistogramChart(model: HistModel, style: Int, onBins: () -> Unit, onStyle: () -> Unit, onDot: (Int, Boolean) -> Unit, modifier: Modifier) {
    val measurer = rememberTextMeasurer()
    val axis = mutedColor()
    val ink = MaterialTheme.colorScheme.primary
    val tickStyle = TextStyle(fontSize = 11.sp, fontFamily = CalMono, fontWeight = FontWeight.SemiBold, color = axis)
    val titleStyle = TextStyle(fontSize = 15.sp, fontFamily = CalMono, fontWeight = FontWeight.Bold, color = axis)
    val xStrip = 52.dp
    val noRipple = remember { MutableInteractionSource() }
    val noRipple2 = remember { MutableInteractionSource() }

    Box(modifier) {
        Canvas(Modifier.fillMaxSize()) {
            val left = 60.dp.toPx()
            val right = size.width - 30.dp.toPx()
            // room above the highest tick, so the arrow head stays clear of its label
            val top = 38.dp.toPx()
            val bottom = size.height - xStrip.toPx()
            val plotW = right - left
            val plotH = bottom - top
            val stroke = 2.dp.toPx()
            fun xOf(v: Double) = left + ((v - model.lo) / (model.hi - model.lo)).toFloat() * plotW
            fun yOf(c: Double) = bottom - (c / model.yTop).toFloat() * plotH

            // the two axes, with arrow heads
            val arrow = 8.dp.toPx()
            val xEnd = right + 18.dp.toPx()
            val yEnd = top - 28.dp.toPx()
            drawLine(axis, Offset(left, bottom), Offset(xEnd, bottom), stroke, StrokeCap.Round)
            drawLine(axis, Offset(xEnd, bottom), Offset(xEnd - arrow, bottom - arrow * 0.7f), stroke, StrokeCap.Round)
            drawLine(axis, Offset(xEnd, bottom), Offset(xEnd - arrow, bottom + arrow * 0.7f), stroke, StrokeCap.Round)
            drawLine(axis, Offset(left, bottom), Offset(left, yEnd), stroke, StrokeCap.Round)
            drawLine(axis, Offset(left, yEnd), Offset(left - arrow * 0.7f, yEnd + arrow), stroke, StrokeCap.Round)
            drawLine(axis, Offset(left, yEnd), Offset(left + arrow * 0.7f, yEnd + arrow), stroke, StrokeCap.Round)

            // ticks on y
            var v = model.yStep
            while (v <= model.yTop + model.yStep * 0.001) {
                val y = yOf(v)
                drawLine(axis, Offset(left - 6.dp.toPx(), y), Offset(left, y), stroke)
                val label = measurer.measure(String.format(Locale.ROOT, "%.0f", v), tickStyle)
                drawText(label, topLeft = Offset(left - 10.dp.toPx() - label.size.width, y - label.size.height / 2f))
                v += model.yStep
            }
            // ticks on x
            var k = ceil(model.lo / model.xStep).toLong()
            var labelBottom = bottom
            while (k * model.xStep <= model.hi + model.xStep * 0.001) {
                val value = k * model.xStep
                val x = xOf(value)
                drawLine(axis, Offset(x, bottom), Offset(x, bottom + 6.dp.toPx()), stroke)
                val label = measurer.measure(tickLabel(value, model.xStep), tickStyle)
                drawText(label, topLeft = Offset(x - label.size.width / 2f, bottom + 9.dp.toPx()))
                labelBottom = bottom + 9.dp.toPx() + label.size.height
                k++
            }
            // axis titles
            val xTitle = measurer.measure("Δt [s]", titleStyle)
            drawText(xTitle, topLeft = Offset(xEnd - xTitle.size.width, labelBottom + 4.dp.toPx()))
            val yTitle = measurer.measure("N [1]", titleStyle)
            val cx = 12.dp.toPx()
            val cy = top + yTitle.size.width / 2f
            rotate(-90f, pivot = Offset(cx, cy)) {
                drawText(yTitle, topLeft = Offset(cx - yTitle.size.width / 2f, cy - yTitle.size.height / 2f))
            }

            // the data
            if (model.n == 0) {
                val note = measurer.measure("waiting for answers…", tickStyle)
                drawText(note, topLeft = Offset(left + (plotW - note.size.width) / 2f, top + (plotH - note.size.height) / 2f))
            } else {
                if (style == 0 || style == 3) {
                    fun curvePath(values: DoubleArray): Path {
                        val path = Path()
                        for (j in values.indices) {
                            val x = left + plotW * j / (values.size - 1)
                            val y = yOf(values[j])
                            if (j == 0) path.moveTo(x, y) else path.lineTo(x, y)
                        }
                        return path
                    }
                    val lineStroke = Stroke(3.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)
                    // dimmed: every answer. Bright: only those the estimate used. Same line when nothing was left out.
                    if (model.nUsed < model.n) drawPath(curvePath(model.curveAll), ink.copy(alpha = 0.3f), style = lineStroke)
                    if (model.nUsed > 0) drawPath(curvePath(model.curve), ink, style = lineStroke)
                }
            }
            if (model.n > 0 && style != 0) {
                val dotRadius = 4.5.dp.toPx()
                // with error bars, each dot has a pill behind it, as long as the average error of the answers in its column (± both ways)
                if (style == 2) clipRect(left = left, top = 0f, right = right + 12.dp.toPx(), bottom = size.height) {
                    for (i in model.counts.indices) {
                        // answers the estimate used get the darker pill, left-out ones a fainter one (it may be cut off at the edge)
                        for (leftOut in 0..1) {
                            val n = if (leftOut == 0) model.counts[i] else model.excluded[i]
                            if (n == 0) continue
                            val err = if (leftOut == 0) model.meanErr[i] else model.meanErrExcluded[i]
                            val center = model.lo + (i + 0.5) * model.binWidth
                            val cx = xOf(center)
                            val half = max(xOf(center + err) - cx, dotRadius)
                            val y = yOf(n.toDouble())
                            drawRoundRect(
                                ink.copy(alpha = if (leftOut == 0) 0.1f else 0.05f),
                                topLeft = Offset(cx - half, y - dotRadius),
                                size = Size(half * 2, dotRadius * 2),
                                cornerRadius = CornerRadius(dotRadius, dotRadius),
                            )
                        }
                    }
                }
                for (i in model.counts.indices) {
                    val center = model.lo + (i + 0.5) * model.binWidth
                    // left out of the estimate: only an outline (a little bigger when a filled dot sits at the same spot)
                    if (model.excluded[i] > 0) {
                        val ringRadius = if (model.excluded[i] == model.counts[i]) dotRadius + 2.dp.toPx() else dotRadius - 1.dp.toPx()
                        drawCircle(ink, radius = ringRadius, center = Offset(xOf(center), yOf(model.excluded[i].toDouble())), style = Stroke(2.dp.toPx()))
                    }
                    if (model.counts[i] > 0) {
                        drawCircle(ink, radius = dotRadius, center = Offset(xOf(center), yOf(model.counts[i].toDouble())))
                    }
                }
            }
        }
        Column(Modifier.matchParentSize()) {
            // the two tap areas have no visible label, so screen readers get one
            Row(Modifier.weight(1f).fillMaxWidth()) {
                // the strip with the y axis and its numbers (the plot starts 60 dp from the left, see the Canvas above)
                Box(
                    Modifier
                        .width(60.dp)
                        .fillMaxHeight()
                        .semantics { contentDescription = "Vertical axis, number of answers" }
                        .clickable(
                            interactionSource = noRipple,
                            indication = null,
                            onClickLabel = "Switch between line and dots",
                            role = Role.Button,
                            onClick = onStyle,
                        ),
                )
                Box(
                    Modifier
                        .weight(1f)
                        .fillMaxHeight()
                        .semantics { contentDescription = "Histogram of the answers, ${model.n} in total. Tap a dot to see its answers." }
                        .pointerInput(model, style) {
                            detectTapGestures { pos ->
                                // same geometry as the Canvas: the plot ends 30 dp before the right edge, starts 38 dp below the top
                                val plotW = size.width - 30.dp.toPx()
                                val bottom = size.height.toFloat()
                                val plotH = bottom - 38.dp.toPx()
                                val reach = 32.dp.toPx()
                                val columnHalf = max((model.binWidth / (model.hi - model.lo)).toFloat() * plotW / 2f, reach / 2f)
                                var best: Pair<Int, Boolean>? = null
                                var bestDist = Float.MAX_VALUE
                                for (i in model.counts.indices) {
                                    val cx = ((i + 0.5) * model.binWidth / (model.hi - model.lo)).toFloat() * plotW
                                    for (leftOut in listOf(false, true)) {
                                        val n = if (leftOut) model.excluded[i] else model.counts[i]
                                        if (n == 0) continue
                                        val cy = bottom - (n / model.yTop).toFloat() * plotH
                                        val dx = abs(pos.x - cx)
                                        val dy = abs(pos.y - cy)
                                        // dots: the one within reach of the finger. Line: dots aren't drawn, so the column under the finger.
                                        val dist = if (style == 0) (if (dx <= columnHalf) dx * 1000f + dy else Float.MAX_VALUE) else {
                                            val d = hypot(dx, dy)
                                            if (d <= reach) d else Float.MAX_VALUE
                                        }
                                        if (dist < bestDist) {
                                            bestDist = dist
                                            best = i to leftOut
                                        }
                                    }
                                }
                                best?.let { onDot(it.first, it.second) }
                            }
                        },
                )
            }
            Box(
                Modifier
                    .height(xStrip)
                    .fillMaxWidth()
                    .semantics { contentDescription = "Column width" }
                    .clickable(
                        interactionSource = noRipple2,
                        indication = null,
                        onClickLabel = "Choose the column width",
                        role = Role.Button,
                        onClick = onBins,
                    ),
            )
        }
    }
}

// ---- the panel: scope pill, scrolling names and the chart --------------------------------------------

@Composable
internal fun ChartPanel(
    scope: String?,
    onScope: () -> Unit,
    onBins: () -> Unit,
    onStyle: () -> Unit,
    modifier: Modifier,
) {
    val version = Timemaster.shownHistoryVersion
    val data = remember(version, scope) { Timemaster.snapshot(scope) }
    val binMs = Timemaster.histBinMs
    val style = Timemaster.histStyle
    val rangeFrom = Timemaster.histRangeFromMs
    val rangeTo = Timemaster.histRangeToMs
    val model = remember(data, binMs, style, rangeFrom, rangeTo) {
        HistMath.build(data.deltas, data.errors, data.used, binMs / 1000.0, style == 2, rangeFrom?.div(1000.0), rangeTo?.div(1000.0))
    }
    // the dot that was tapped, with its answers as they were at that moment
    var tapped by remember { mutableStateOf<DotInfo?>(null) }
    var showFilter by remember { mutableStateOf(false) }
    var showLog by remember { mutableStateOf(false) }
    val names = if (scope == null) {
        Timemaster.enabledServers.joinToString("   •   ") { it.host } + "   •"
    } else {
        scope
    }
    Column(modifier) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Box(
                Modifier
                    .clip(RoundedCornerShape(50))
                    .background(MaterialTheme.colorScheme.primary)
                    .clickable(onClick = onScope)
                    .padding(horizontal = 14.dp, vertical = 6.dp),
            ) {
                Text(
                    if (scope == null) "All Servers" else providerOf(scope) ?: scope,
                    fontSize = 15.sp, fontFamily = CalMono, fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onPrimary, maxLines = 1, softWrap = false,
                )
            }
            Spacer(Modifier.width(10.dp))
            ScrollingLabel(names, Modifier.weight(1f))
        }
        Spacer(Modifier.height(12.dp))
        Box(Modifier.fillMaxWidth().weight(1f)) {
            HistogramChart(
                model, style, onBins, onStyle,
                onDot = { column, leftOut ->
                    val answers = data.points.filterIndexed { k, _ -> model.columnOf(data.deltas[k]) == column && data.used[k] == !leftOut }
                    val from = model.lo + column * model.binWidth
                    tapped = DotInfo(from, from + model.binWidth, leftOut, answers)
                },
                modifier = Modifier.fillMaxSize(),
            )
            // top right: how many answers are in the diagram (tap: the full log) and how many of them the estimate used (tap: the rules)
            Row(Modifier.align(Alignment.TopEnd), verticalAlignment = Alignment.CenterVertically) {
                Text(
                    "${model.n} ${if (model.n == 1) "measurement" else "measurements"}",
                    fontSize = 12.sp, fontFamily = CalMono, fontWeight = FontWeight.SemiBold,
                    color = mutedColor(),
                    modifier = Modifier
                        .clip(RoundedCornerShape(12.dp))
                        .clickable(onClickLabel = "Show all the measurements") { showLog = true }
                        .padding(horizontal = 8.dp, vertical = 8.dp),
                )
                Text("·", fontSize = 12.sp, fontFamily = CalMono, color = mutedColor())
                Text(
                    "${model.nUsed} used",
                    fontSize = 12.sp, fontFamily = CalMono, fontWeight = FontWeight.SemiBold,
                    color = if (Timemaster.filterActive) MaterialTheme.colorScheme.primary else mutedColor(),
                    modifier = Modifier
                        .clip(RoundedCornerShape(12.dp))
                        .clickable(onClickLabel = "Filter the answers") { showFilter = true }
                        .padding(horizontal = 8.dp, vertical = 8.dp),
                )
            }
        }
        // the combined result, in milliseconds
        val result = Timemaster.shown
        Text(
            resultMsText(result?.let { -it.offsetNs / 1e6 }, result?.let { it.errorNs / 1e6 }),
            fontSize = 14.sp, fontFamily = CalMono, fontWeight = FontWeight.Bold,
            textAlign = TextAlign.Center,
            modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
        )
    }
    tapped?.let { DotDialog(it, onDismiss = { tapped = null }) }
    if (showFilter) FilterDialog(onDismiss = { showFilter = false })
    if (showLog) LogDialog(scope, data.points, onDismiss = { showLog = false })
}

/** Text that scrolls past with faded ends when it is too long, and stays still (no fade) when it fits. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun ScrollingLabel(text: String, modifier: Modifier) {
    val style = TextStyle(fontSize = 13.sp, fontFamily = CalMono, fontWeight = FontWeight.SemiBold, color = mutedColor())
    val measurer = rememberTextMeasurer()
    val width = remember(text) { measurer.measure(text, style, maxLines = 1, softWrap = false).size.width }
    val fade = 14.dp
    BoxWithConstraints(modifier, contentAlignment = Alignment.CenterStart) {
        // with static text the list of servers is left out; the empty box keeps the layout
        if (!ViewSettings.scrolling) {
        } else if (width <= constraints.maxWidth) {
            Text(text, style = style, maxLines = 1, softWrap = false)
        } else {
            Text(
                text,
                style = style,
                maxLines = 1,
                softWrap = false,
                modifier = Modifier
                    .fillMaxWidth()
                    .fadeEdges(fade)
                    .basicMarquee(iterations = Int.MAX_VALUE, repeatDelayMillis = 0, initialDelayMillis = 0)
                    .padding(start = fade),
            )
        }
    }
}

// ---- dialogs -----------------------------------------------------------------------------------------

@Composable
internal fun ScopeDialog(scope: String?, onPick: (String?) -> Unit, onDismiss: () -> Unit) {
    InfoDialog("Show the answers of…", onDismiss) {
        ScopeRow("All servers", null, scope == null) { onPick(null) }
        Timemaster.enabledServers.forEach { server ->
            ScopeRow(server.host, providerOf(server.host), scope == server.host) { onPick(server.host) }
        }
        Text(
            "${Timemaster.historyCount} answers kept (the newest ${Timemaster.HISTORY_MAX}). They are lost when the app closes.",
            fontSize = 12.sp,
            color = mutedColor(),
        )
        TextButton(onClick = { Timemaster.clearHistory() }) { Text("Clear the collected answers") }
    }
}

@Composable
private fun ScopeRow(title: String, note: String?, selected: Boolean, onClick: () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .selectable(selected = selected, role = Role.RadioButton, onClick = onClick)
            .padding(vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        RadioButton(selected = selected, onClick = null, colors = RadioButtonDefaults.colors(unselectedColor = mutedColor()))
        Spacer(Modifier.width(12.dp))
        Column {
            Text(title, fontFamily = CalMono, fontSize = 14.sp)
            if (note != null) Text(note, fontSize = 12.sp, color = mutedColor())
        }
    }
}

private val LogTime: DateTimeFormatter = DateTimeFormatter.ofPattern("MM-dd HH:mm:ss", Locale.ROOT).withZone(ZoneOffset.UTC)

private fun csvText(points: List<TmPoint>): String {
    val sb = StringBuilder("time_utc,server,delta_ms,error_ms,used,reason\n")
    for (p in points) {
        val reason = (p.reason ?: "").replace("\"", "\"\"")
        sb.append(Instant.ofEpochMilli(p.atMs)).append(',')
            .append(p.host).append(',')
            .append(String.format(Locale.ROOT, "%.3f", p.deltaSec * 1000)).append(',')
            .append(String.format(Locale.ROOT, "%.3f", p.errorSec * 1000)).append(',')
            .append(p.used).append(",\"").append(reason).append("\"\n")
    }
    return sb.toString()
}

/** Every answer kept, newest first, with a button to save them all as a CSV file. */
@Composable
internal fun LogDialog(scope: String?, points: List<TmPoint>, onDismiss: () -> Unit) {
    val context = LocalContext.current
    val newestFirst = remember(points) { points.sortedByDescending { it.atMs } }
    val saver = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("text/csv")) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        val ok = try {
            context.contentResolver.openOutputStream(uri, "wt")?.bufferedWriter()?.use { it.write("# ${exportStamp(context)}\n" + csvText(newestFirst.asReversed())) } != null
        } catch (e: Exception) {
            false
        }
        Toast.makeText(context, if (ok) "Saved." else "Could not save the file.", Toast.LENGTH_LONG).show()
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
        titleContentColor = MaterialTheme.colorScheme.onSurface,
        textContentColor = MaterialTheme.colorScheme.onSurface,
        title = { Text("${points.size} measurements") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    (if (scope == null) "From all servers" else "From $scope") +
                        ", newest first. Hollow dots in the diagram are the ones marked as left out. " +
                        "The newest ${Timemaster.HISTORY_MAX} are kept, and they are lost when the app closes.",
                    fontSize = 12.sp, color = mutedColor(),
                )
                // deleting can't be undone, so the first tap only asks; it deletes the answers of every server
                var sure by remember { mutableStateOf(false) }
                val count = Timemaster.historyCount
                TextButton(
                    onClick = {
                        if (sure) {
                            Timemaster.clearHistory()
                            sure = false
                        } else {
                            sure = true
                        }
                    },
                    enabled = count > 0,
                ) {
                    Text(
                        if (sure) "Tap again to delete all $count measurements" else "Delete all measurements",
                        color = if (sure) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary,
                    )
                }
                if (newestFirst.isEmpty()) {
                    // as tall as the full list, so the buttons don't jump when answers arrive
                    Box(Modifier.fillMaxWidth().height(360.dp)) { Text("Nothing yet.", color = mutedColor()) }
                } else {
                    LazyColumn(Modifier.fillMaxWidth().height(360.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        items(newestFirst) { p ->
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Column(Modifier.weight(1f)) {
                                    Text(p.host, fontFamily = CalMono, fontSize = 13.sp, maxLines = 1)
                                    val why = if (!p.used) " · left out: ${p.reason ?: "it didn't agree with most of the others"}" else ""
                                    Text(
                                        "± ${String.format(Locale.ROOT, "%.1f ms", p.errorSec * 1000)} · ${LogTime.format(Instant.ofEpochMilli(p.atMs))} UTC$why",
                                        fontSize = 12.sp, color = mutedColor(),
                                    )
                                }
                                Spacer(Modifier.width(8.dp))
                                Text(
                                    String.format(Locale.ROOT, "%+.1f ms", p.deltaSec * 1000),
                                    fontFamily = CalMono, fontWeight = FontWeight.Bold, fontSize = 14.sp,
                                    color = if (p.used) MaterialTheme.colorScheme.onSurface else mutedColor(),
                                )
                            }
                        }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Close") } },
        dismissButton = {
            TextButton(
                onClick = { saver.launch("timemaster-log-${LocalDate.now()}.csv") },
                enabled = newestFirst.isNotEmpty(),
            ) { Text("Export CSV") }
        },
    )
}

private fun numberText(v: Double?): String =
    if (v == null) "" else if (v == floor(v) && abs(v) < 1e12) v.toLong().toString() else v.toString()

private fun parseNumber(text: String): Double? = text.trim().replace(',', '.').toDoubleOrNull()?.takeIf { it.isFinite() }

/**
 * The rules that decide which answers the estimate may use. They apply at once, and run before the formula
 * (and its majority vote). A rule with an empty box is off.
 */
@Composable
internal fun FilterDialog(onDismiss: () -> Unit) {
    var maxError by remember { mutableStateOf(numberText(Timemaster.filterMaxErrorMs)) }
    var maxDistance by remember { mutableStateOf(numberText(Timemaster.filterMaxDistanceMs)) }
    var around by remember { mutableStateOf(numberText(Timemaster.filterAroundMs)) }
    var median by remember { mutableStateOf(Timemaster.filterAroundMedian) }
    fun apply() = Timemaster.selectFilter(
        maxError.let(::parseNumber)?.takeIf { it >= 0 },
        maxDistance.let(::parseNumber)?.takeIf { it >= 0 },
        median,
        parseNumber(around) ?: 0.0,
    )
    InfoDialog("Filter the answers", onDismiss) {
        Text(
            "An answer that fails a rule is left out of the estimate and drawn hollow. All the dots follow the rules " +
                "you set here, old ones too. Leave a box empty to switch its rule off. If every answer fails, the Δt " +
                "shows – until one passes.",
            fontSize = 12.sp, color = mutedColor(),
        )
        Row(
            Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(12.dp))
                .toggleable(value = Timemaster.useMajority, role = Role.Switch) { Timemaster.selectMajority(it) }
                .padding(vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                Text("Majority vote", fontSize = 14.sp, fontFamily = CalMono)
                Text(
                    "Leave out the servers that disagree with most of the others. Needs 3 or more answers. Runs after the rules below.",
                    fontSize = 12.sp, color = mutedColor(),
                )
            }
            Spacer(Modifier.width(12.dp))
            Switch(checked = Timemaster.useMajority, onCheckedChange = null)
        }
        OutlinedTextField(
            value = maxError,
            onValueChange = { maxError = it; apply() },
            label = { Text("Leave out answers with an error above (ms)") },
            singleLine = true,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
            modifier = Modifier.fillMaxWidth(),
        )
        OutlinedTextField(
            value = maxDistance,
            onValueChange = { maxDistance = it; apply() },
            label = { Text("Leave out answers with Δt more than … ms away") },
            supportingText = { Text("Only works once 3 answers have passed the error rule.") },
            singleLine = true,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
            modifier = Modifier.fillMaxWidth(),
        )
        Text("…from", fontSize = 13.sp, color = mutedColor())
        ScopeRow("the median of the answers", "The middle one of all the servers' answers right now.", median) { median = true; apply() }
        ScopeRow("a Δt of my choice", null, !median) { median = false; apply() }
        if (!median) {
            OutlinedTextField(
                value = around,
                onValueChange = { around = it; apply() },
                label = { Text("Δt to measure from (ms)") },
                singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }
}

@Composable
internal fun BinsDialog(onDismiss: () -> Unit) {
    val choices = listOf(0 to "Auto", 1 to "1 ms", 5 to "5 ms", 10 to "10 ms", 50 to "50 ms", 100 to "100 ms", 500 to "500 ms", 1000 to "1 s")
    var from by remember { mutableStateOf(numberText(Timemaster.histRangeFromMs)) }
    var to by remember { mutableStateOf(numberText(Timemaster.histRangeToMs)) }
    fun applyRange() = Timemaster.selectHistRange(parseNumber(from), parseNumber(to))
    InfoDialog("Columns and range", onDismiss) {
        Text("Width of a column", fontWeight = FontWeight.Bold, fontSize = 14.sp)
        choices.forEach { (ms, label) ->
            ScopeRow(label, null, Timemaster.histBinMs == ms) {
                Timemaster.selectHistBinMs(ms)
                onDismiss()
            }
        }
        Text(
            "How much Δt one column of the histogram covers. Auto picks a width that fits the data, and so does any " +
                "choice that would need more than 80 columns.",
            fontSize = 12.sp,
            color = mutedColor(),
        )
        Spacer(Modifier.height(4.dp))
        Text("Range of the x axis", fontWeight = FontWeight.Bold, fontSize = 14.sp)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedTextField(
                value = from,
                onValueChange = { from = it; applyRange() },
                label = { Text("From (ms)") },
                singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                modifier = Modifier.weight(1f),
            )
            OutlinedTextField(
                value = to,
                onValueChange = { to = it; applyRange() },
                label = { Text("To (ms)") },
                singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                modifier = Modifier.weight(1f),
            )
        }
        Text(
            if (Timemaster.histRangeFromMs != null) "The x axis is fixed. Answers outside it are not drawn, but they still count for the Δt."
            else "Fill in both boxes, From smaller than To, to fix the x axis to that Δt range. Otherwise the range fits the data.",
            fontSize = 12.sp,
            color = mutedColor(),
        )
        if (from.isNotEmpty() || to.isNotEmpty()) {
            TextButton(onClick = { from = ""; to = ""; applyRange() }) { Text("Back to auto") }
        }
    }
}

@Composable
internal fun StyleDialog(onDismiss: () -> Unit) {
    InfoDialog("Draw the answers as…", onDismiss) {
        ScopeRow("A continuous line", "Every answer is a small bell, and the curve is their sum. A dimmed line adds the answers that were left out.", Timemaster.histStyle == 0) {
            Timemaster.selectHistStyle(0)
            onDismiss()
        }
        ScopeRow("A continuous line with dots", "The line, and the dot of every column on it. No error bars.", Timemaster.histStyle == 3) {
            Timemaster.selectHistStyle(3)
            onDismiss()
        }
        ScopeRow("Dots", "One dot per column, as high as the number of answers in it.", Timemaster.histStyle == 1) {
            Timemaster.selectHistStyle(1)
            onDismiss()
        }
        ScopeRow("Dots with error bars", "Each dot gets a faint bar as long as the average error of its answers. The x axis widens so all bars fit.", Timemaster.histStyle == 2) {
            Timemaster.selectHistStyle(2)
            onDismiss()
        }
    }
}

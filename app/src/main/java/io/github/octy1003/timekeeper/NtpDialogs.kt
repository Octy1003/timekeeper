package io.github.octy1003.timekeeper

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.time.Instant
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlinx.coroutines.delay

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

@Composable
internal fun StratumDialog(sample: NtpSample?, onDismiss: () -> Unit) {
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

/** A difference of clocks as text: in ms, and in seconds from 10 s on. [ns] is "phone minus server", like Δt. */
private fun deltaText(ns: Long): String {
    val ms = Math.floorDiv(ns + 500_000L, 1_000_000L)
    if (kotlin.math.abs(ms) < 10_000L) return String.format(Locale.ROOT, "%+d ms", ms)
    val (whole, frac) = deltaPartsNs(-ns)
    return whole + frac
}

private fun ms3(ns: Long): String = String.format(Locale.ROOT, "%.3f ms", ns / 1_000_000.0)

@Composable
internal fun DetailsDialog(sample: NtpSample?, onDismiss: () -> Unit) {
    InfoDialog("How this was measured", onDismiss) {
        if (sample == null) {
            Body("No measurement yet. Δt appears after the first answer from the server.")
            return@InfoDialog
        }
        // Δt as it is now: a step of the phone's clock since the measurement is taken into account, once a second
        val tick by rememberNow()
        val offsetNow = remember(tick, sample) { liveOffsetNs(sample) ?: sample.offsetNs }
        val deltaMs = Math.floorDiv(-sample.offsetNs + 500_000L, 1_000_000L)
        val stepNs = sample.offsetNs - offsetNow
        Text(sample.host, fontFamily = CalMono, fontWeight = FontWeight.Bold, fontSize = 14.sp)
        Body("Δt = t_phone − t_NTP. Plus means your phone is ahead of the server. Your phone shows t_NTP + Δt.")
        Fact("Δt", String.format(Locale.ROOT, "%+d ms", deltaMs))
        if (stepNs != 0L) {
            // Δt above is what was measured. The phone's clock was set afterwards, which moves the true Δt by the same amount.
            Fact(
                "Phone clock stepped by about", deltaText(stepNs),
                "The phone's clock was set after this measurement. The number on the main screen follows it: Δt now is ${deltaText(-offsetNow)}. It is fixed for good by the next measurement.",
            )
        }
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

/** How the final number of the Timemaster came out of the single answers. The recipe text lives with the formula, in [Estimator]. */
@Composable
internal fun CalculationDialog(combined: Combined?, onDismiss: () -> Unit) {
    InfoDialog("How it's calculated", onDismiss) {
        if (combined == null) {
            Body("Nothing to calculate yet. Δt appears after the first answers from the servers.")
            return@InfoDialog
        }
        val deltaMs = Math.floorDiv(-combined.offsetNs + 500_000L, 1_000_000L)
        Body("Δt = t_phone − t_NTP. Plus means your phone is ahead of the servers.")
        Fact("Δt", String.format(Locale.ROOT, "%+d ms", deltaMs))
        Fact("Error", "± ${ms3(combined.errorNs)}")
        Spacer(Modifier.height(4.dp))
        Text("The recipe", fontWeight = FontWeight.Bold, fontSize = 14.sp)
        Body(Estimator.DESCRIPTION)
        Spacer(Modifier.height(4.dp))
        Text("The servers", fontWeight = FontWeight.Bold, fontSize = 14.sp)
        combined.inputs.forEach { input ->
            val verdict = if (input.used) {
                "used, ${String.format(Locale.ROOT, "%.0f", input.share * 100)} % of the result"
            } else {
                "left out: ${input.reason ?: "it doesn't agree with most of the others"}"
            }
            Fact(input.host, signedMs(-input.offsetNs), "± ${ms3(input.errorNs)} · $verdict")
        }
        Body("Δt and error of each server are shown moved to the moment the number was made.")
        if (combined.steps.isNotEmpty()) {
            Spacer(Modifier.height(4.dp))
            Text("The numbers in between", fontWeight = FontWeight.Bold, fontSize = 14.sp)
            combined.steps.forEach { (label, value) -> Fact(label, value) }
        }
    }
}

/** What a tap on a dot of the histogram shows: the column it stands for and the answers in it. */
internal class DotInfo(val fromSec: Double, val toSec: Double, val leftOut: Boolean, val answers: List<TmPoint>)

private fun secToMs(sec: Double): String = String.format(Locale.ROOT, "%+.1f ms", sec * 1000)

@Composable
internal fun DotDialog(info: DotInfo, onDismiss: () -> Unit) {
    InfoDialog(if (info.leftOut) "A hollow dot" else "A dot", onDismiss) {
        val n = info.answers.size
        Body(
            if (info.leftOut) "This dot is $n answers that were left out of the estimate."
            else "This dot is $n answers that were used in the estimate.",
        )
        Fact("Δt from", secToMs(info.fromSec), "The column the dot stands for covers Δt from here…")
        Fact("Δt up to", secToMs(info.toSec), "…up to here.")
        if (n > 0) {
            Fact("Average Δt", secToMs(info.answers.map { it.deltaSec }.average()))
            Fact("Average error", "± " + String.format(Locale.ROOT, "%.1f ms", info.answers.map { it.errorSec }.average() * 1000))
        }
        Spacer(Modifier.height(4.dp))
        Text("The measurements", fontWeight = FontWeight.Bold, fontSize = 14.sp)
        val shown = info.answers.sortedByDescending { it.atMs }.take(40)
        shown.forEach { p ->
            val time = TimeOfDay.format(Instant.ofEpochMilli(p.atMs))
            val why = if (!p.used) " · left out: ${p.reason ?: "it didn't agree with most of the others"}" else ""
            Fact(p.host, secToMs(p.deltaSec), "± ${String.format(Locale.ROOT, "%.1f ms", p.errorSec * 1000)} · $time UTC$why")
        }
        if (n > shown.size) Body("…and ${n - shown.size} older ones.")
        Body("Newest first. Δt is what each server answered when it was asked.")
    }
}

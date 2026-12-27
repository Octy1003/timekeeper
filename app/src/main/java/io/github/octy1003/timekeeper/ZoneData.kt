package io.github.octy1003.timekeeper

import android.os.SystemClock
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import kotlinx.coroutines.delay
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.zone.ZoneOffsetTransitionRule
import java.time.DayOfWeek
import java.time.format.TextStyle as DateTextStyle
import java.util.Locale
import kotlin.math.abs

/**
 * The one place the app asks "what time is it?".
 * Calibrate sets [serverMinusBootNs] after each measurement, and every clock in the app gets the server's time.
 *
 * The time is worked out from the phone's elapsed-time clock, which only counts forward, and not from its wall
 * clock. So when Android steps the wall clock, the app's clocks don't jump. Until the first answer arrives the
 * phone's wall clock is used.
 */
object TimeSource {
    /** Server time (unix ns) minus elapsedRealtimeNanos(). A boxed Long, so it is replaced in one piece. */
    @Volatile private var serverMinusBootNs: Long? = null

    fun setServerMinusBootNs(value: Long) {
        serverMinusBootNs = value
    }

    /** The phone's wall clock in ns, taken as the middle of the millisecond it was read in (it only gives whole ms). */
    fun phoneWallNs(): Long = System.currentTimeMillis() * 1_000_000L + 500_000L

    /** Server time in ns at the moment [elapsedNs] on the elapsedRealtimeNanos() clock. */
    fun nanosAtElapsed(elapsedNs: Long): Long {
        val base = serverMinusBootNs ?: return System.currentTimeMillis() * 1_000_000L + (elapsedNs - SystemClock.elapsedRealtimeNanos())
        return base + elapsedNs
    }

    fun millisAtElapsed(elapsedNs: Long): Long = Math.floorDiv(nanosAtElapsed(elapsedNs), 1_000_000L)

    fun nowNanos(): Long = nanosAtElapsed(SystemClock.elapsedRealtimeNanos())
    fun nowMillis(): Long = Math.floorDiv(nowNanos(), 1_000_000L)
    fun now(): Instant = Instant.ofEpochMilli(nowMillis())
}

/** Ticks exactly on each second boundary of the (corrected) time. */
@Composable
fun rememberNow(): State<Instant> {
    val state = remember { mutableStateOf(TimeSource.now()) }
    LaunchedEffect(Unit) {
        while (true) {
            state.value = TimeSource.now()
            delay(1000 - TimeSource.nowMillis() % 1000 + 1)
        }
    }
    return state
}

/**
 * One timezone code as shown in the app. Zones without daylight time (JST, IST...)
 * leave [dstAbbr] and [dstName] empty and get a block with a single half.
 * [aliases] are extra search words, like "PT" for the Pacific zone.
 */
data class ZoneDef(
    val stdAbbr: String,
    val dstAbbr: String?,
    val stdName: String,
    val dstName: String?,
    val zoneId: ZoneId,
    val cities: List<String>,
    val aliases: List<String> = emptyList(),
)

data class ZoneInfo(
    val isDst: Boolean,
    val std: ZoneOffset,
    /** null for zones without daylight time */
    val dst: ZoneOffset?,
    val nextSwitch: LocalDate?,
)

/** Works out which half is active, both offsets, and the date of the next switch. */
fun zoneInfo(def: ZoneDef, now: Instant): ZoneInfo {
    val rules = def.zoneId.rules
    if (def.dstAbbr == null) {
        return ZoneInfo(false, rules.getStandardOffset(now), null, null)
    }
    val isDst = rules.isDaylightSavings(now)
    val current = rules.getOffset(now)
    val std = rules.getStandardOffset(now)
    val next = rules.nextTransition(now)
    val dst = when {
        isDst -> current
        next != null && next.offsetAfter != current -> next.offsetAfter
        else -> ZoneOffset.ofTotalSeconds(std.totalSeconds + 3600)
    }
    return ZoneInfo(isDst, std, dst, next?.dateTimeBefore?.toLocalDate())
}

/** UTC+1, UTC+9:30, UTC-8, UTC+0 */
fun formatOffset(offset: ZoneOffset): String {
    val total = offset.totalSeconds
    if (total == 0) return "UTC+0"
    val sign = if (total < 0) "-" else "+"
    val a = abs(total)
    val h = a / 3600
    val m = (a % 3600) / 60
    return "UTC$sign$h" + if (m != 0) ":%02d".format(m) else ""
}

/** One day the clocks of a zone change. */
data class SwitchEvent(val date: LocalDate, val weekday: String, val before: String, val after: String, val offsetBefore: ZoneOffset, val offsetAfter: ZoneOffset, val instant: Instant)

/** The switch dates from [years] years before to [years] years after the year of [now], oldest first. */
fun switchEvents(def: ZoneDef, now: Instant, years: Int = 3): List<SwitchEvent> {
    val rules = def.zoneId.rules
    val year = now.atZone(ZoneOffset.UTC).year
    val start = LocalDate.of(year - years, 1, 1).atStartOfDay(ZoneOffset.UTC).toInstant().minusSeconds(1)
    val end = LocalDate.of(year + years + 1, 1, 1).atStartOfDay(ZoneOffset.UTC).toInstant()
    val out = ArrayList<SwitchEvent>()
    var t = rules.nextTransition(start)
    while (t != null && t.instant.isBefore(end) && out.size < 40) {
        val d = t.dateTimeBefore
        out.add(
            SwitchEvent(
                d.toLocalDate(),
                d.dayOfWeek.getDisplayName(DateTextStyle.SHORT, Locale.ENGLISH),
                "%02d:%02d".format(d.hour, d.minute),
                "%02d:%02d".format(t.dateTimeAfter.hour, t.dateTimeAfter.minute),
                t.offsetBefore,
                t.offsetAfter,
                t.instant,
            ),
        )
        t = rules.nextTransition(t.instant)
    }
    return out
}

private fun ordinal(n: Int): String = when {
    n % 100 in 11..13 -> "${n}th"
    n % 10 == 1 -> "${n}st"
    n % 10 == 2 -> "${n}nd"
    n % 10 == 3 -> "${n}rd"
    else -> "${n}th"
}

private fun changeText(seconds: Int): String {
    val a = abs(seconds)
    val amount = when {
        a % 3600 == 0 -> if (a == 3600) "1 hour" else "${a / 3600} hours"
        a % 60 == 0 -> "${a / 60} minutes"
        else -> "$a seconds"
    }
    return (if (seconds > 0) "clocks go forward " else "clocks go back ") + amount
}

private fun ruleSentence(r: ZoneOffsetTransitionRule): String {
    val month = r.month.getDisplayName(DateTextStyle.FULL, Locale.ENGLISH)
    val indicator = r.dayOfMonthIndicator
    val dow: DayOfWeek? = r.dayOfWeek
    val day = if (dow == null) {
        if (indicator == -1) "On the last day of $month" else if (indicator > 0) "On $month ${ordinal(indicator)}" else "On the ${ordinal(-indicator)} last day of $month"
    } else {
        val name = dow.getDisplayName(DateTextStyle.FULL, Locale.ENGLISH)
        when {
            indicator == -1 -> "On the last $name of $month"
            indicator < 0 -> "On the $name on or before the ${ordinal(-indicator)} last day of $month"
            indicator == 1 -> "On the first $name of $month"
            indicator == 8 -> "On the second $name of $month"
            indicator == 15 -> "On the third $name of $month"
            indicator == 22 -> "On the fourth $name of $month"
            else -> "On the $name on or after $month ${ordinal(indicator)}"
        }
    }
    val time = r.localTime
    val clock = "%02d:%02d".format(time.hour, time.minute)
    val at = when (r.timeDefinition) {
        ZoneOffsetTransitionRule.TimeDefinition.UTC -> "$clock UTC"
        ZoneOffsetTransitionRule.TimeDefinition.STANDARD -> "$clock standard time"
        else -> "$clock local time"
    }
    return "$day, at $at, " + changeText(r.offsetAfter.totalSeconds - r.offsetBefore.totalSeconds) + "."
}

/** The rule that tells when the clocks change, in words (one sentence per switch in the year). */
fun switchRuleSentences(def: ZoneDef): List<String> =
    def.zoneId.rules.transitionRules.map(::ruleSentence)

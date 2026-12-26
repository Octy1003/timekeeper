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

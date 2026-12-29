package io.github.octy1003.timekeeper

import androidx.compose.runtime.mutableStateOf
import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.setValue
import java.io.File
import java.time.DateTimeException
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.sqrt
import org.json.JSONArray
import org.json.JSONObject

/** Where a Δt came from. For the phone, Calibrate and Timemaster fill the numbers in; for others it only labels them. */
enum class DriftSource(val key: String, val label: String) {
    Calibrate("calibrate", "Calibrate"),
    Timemaster("timemaster", "Timemaster"),
    Manual("manual", "Manual");

    companion object {
        fun fromKey(key: String?): DriftSource = values().firstOrNull { it.key == key } ?: Manual
    }
}

/** How a reading was taken, for the ones typed in by hand. [Custom] comes with a text of the user's own. */
enum class DriftMethod(val key: String, val label: String) {
    Eye("eye", "By eye"),
    Recording("recording", "By recording"),
    Display("display", "By displayed value"),
    Custom("custom", "Custom");

    companion object {
        fun fromKey(key: String?): DriftMethod? = values().firstOrNull { it.key == key }
    }
}

/**
 * What the graph of one timekeeper shows.
 * Time axis [mode]: 0 timeline, 1 custom scope ([fromMs]..[toMs]), 2 compare the stretches (each starts at 0).
 * Value axis [yMode]: 0 Δt with a range that fits, 1 Δt in a range of your own ([yLo]..[yHi] ms),
 * 2 drift: Δt − Δt₀, how far each reading is from the first reading of its stretch.
 */
data class DriftGraphView(
    val mode: Int = 0,
    val fromMs: Long? = null,
    val toMs: Long? = null,
    val yMode: Int = 0,
    val yLo: Double? = null,
    val yHi: Double? = null,
)

/**
 * Which readings of a timekeeper count for its rate and fitted lines. [mode] 0 all of them, 1 only the last [last],
 * 2 all except the ones in [off], 3 only the readings of the last [runs] runs. The ones that don't count are
 * hidden from the graph.
 */
data class DriftInclude(val mode: Int = 0, val last: Int = 5, val off: Set<Long> = emptySet(), val runs: Int = 1) {
    /**
     * The ids of the readings that count; [sorted] is oldest first. Ignored readings never count.
     * A run is the stretch since the clock was last set. An ignored reading that set the clock still ends the run before it.
     */
    fun picked(sorted: List<DriftEntry>): Set<Long> {
        val live = sorted.filter { !it.ignored }
        return when (mode) {
            1 -> live.takeLast(last.coerceAtLeast(1)).map { it.id }.toSet()
            2 -> live.filter { it.id !in off }.map { it.id }.toSet()
            3 -> liveRuns(sorted).takeLast(runs.coerceAtLeast(1)).flatten().map { it.id }.toSet()
            else -> live.map { it.id }.toSet()
        }
    }
}

/** The runs of [sorted] (oldest first) without the ignored readings; a run with nothing left is dropped. */
fun liveRuns(sorted: List<DriftEntry>): List<List<DriftEntry>> =
    DriftMath.segments(sorted).map { run -> run.filter { !it.ignored } }.filter { it.isNotEmpty() }

/** A clock being watched: the phone itself, a wall clock, a wristwatch… [icon] is a key of [DriftIcons]. */
data class DriftDevice(
    val id: Long,
    val name: String,
    val icon: String,
    val notes: String,
    val builtIn: Boolean = false,
)

/**
 * One reading of a clock. [deltaMs] is the clock minus the true time: positive means the clock is AHEAD.
 * [calibrated]: the clock was set right before this reading, so it starts a new stretch of drift.
 */
data class DriftEntry(
    val id: Long,
    val deviceId: Long,
    val atMs: Long,
    val deltaMs: Double,
    val errorMs: Double?,
    val source: DriftSource,
    val calibrated: Boolean,
    val notes: String,
    /** only for readings typed in by hand */
    val method: DriftMethod? = null,
    /** the user's own words when [method] is [DriftMethod.Custom] */
    val methodText: String = "",
    /** left out of the graph and of every calculation, but kept in the list */
    val ignored: Boolean = false,
) {
    /** "Manual · by eye", "Calibrate"… */
    fun sourceText(): String {
        if (source != DriftSource.Manual || method == null) return source.label
        val how = if (method == DriftMethod.Custom) methodText.ifBlank { "custom" } else method.label.lowercase(Locale.ROOT)
        return "${source.label} · $how"
    }
}

/** The devices and their readings, kept in a file of the app (drift.json) and rewritten at every change. */
object DriftStore {
    const val PhoneId = 1L

    val devices = mutableStateListOf<DriftDevice>()
    val entries = mutableStateListOf<DriftEntry>()

    private var file: File? = null
    private var nextId = 1L
    private var prefs: android.content.SharedPreferences? = null

    /** The timekeeper whose page is open on the Drift tab, or -1 for the list. Remembered across app starts. */
    var openId by mutableLongStateOf(-1L)
        private set

    private val graphViews = mutableStateMapOf<Long, DriftGraphView>()

    /** Read from the saved settings until it was changed once; reading never writes state, so it is safe while drawing. */
    fun graphView(deviceId: Long): DriftGraphView {
        val cached = graphViews[deviceId]
        if (cached != null) return cached
        val p = prefs ?: return DriftGraphView()
        return DriftGraphView(
            p.getInt("driftMode_$deviceId", 0).coerceIn(0, 2),
            if (p.contains("driftFrom_$deviceId")) p.getLong("driftFrom_$deviceId", 0L) else null,
            if (p.contains("driftTo_$deviceId")) p.getLong("driftTo_$deviceId", 0L) else null,
            p.getInt("driftYMode_$deviceId", 0).coerceIn(0, 2),
            p.getString("driftYLo_$deviceId", null)?.toDoubleOrNull(),
            p.getString("driftYHi_$deviceId", null)?.toDoubleOrNull(),
        )
    }

    private val includes = mutableStateMapOf<Long, DriftInclude>()

    /** Like [graphView]: reading never writes state. */
    fun include(deviceId: Long): DriftInclude {
        val cached = includes[deviceId]
        if (cached != null) return cached
        val p = prefs ?: return DriftInclude()
        val off = (p.getString("driftOff_$deviceId", "") ?: "").split(",").mapNotNull { it.toLongOrNull() }.toSet()
        return DriftInclude(
            p.getInt("driftInc_$deviceId", 0).coerceIn(0, 3),
            p.getInt("driftLast_$deviceId", 5).coerceAtLeast(1),
            off,
            p.getInt("driftRuns_$deviceId", 1).coerceAtLeast(1),
        )
    }

    fun setInclude(deviceId: Long, value: DriftInclude) {
        includes[deviceId] = value
        prefs?.edit()
            ?.putInt("driftInc_$deviceId", value.mode)
            ?.putInt("driftLast_$deviceId", value.last)
            ?.putInt("driftRuns_$deviceId", value.runs)
            ?.putString("driftOff_$deviceId", value.off.joinToString(","))
            ?.apply()
    }

    fun setGraphView(deviceId: Long, view: DriftGraphView) {
        graphViews[deviceId] = view
        val e = prefs?.edit() ?: return
        e.putInt("driftMode_$deviceId", view.mode)
        if (view.fromMs != null) e.putLong("driftFrom_$deviceId", view.fromMs) else e.remove("driftFrom_$deviceId")
        if (view.toMs != null) e.putLong("driftTo_$deviceId", view.toMs) else e.remove("driftTo_$deviceId")
        e.putInt("driftYMode_$deviceId", view.yMode)
        if (view.yLo != null) e.putString("driftYLo_$deviceId", view.yLo.toString()) else e.remove("driftYLo_$deviceId")
        if (view.yHi != null) e.putString("driftYHi_$deviceId", view.yHi.toString()) else e.remove("driftYHi_$deviceId")
        e.apply()
    }

    fun open(id: Long) {
        openId = id
        prefs?.edit()?.putLong("driftOpen", id)?.apply()
    }

    /** True right after a damaged file was set aside; the screen says so once. */
    var justSetAside by mutableStateOf(false)

    /** Damaged data files that were set aside, newest first. */
    fun damagedFiles(): List<File> =
        file?.parentFile?.listFiles { f -> f.name.startsWith("drift.broken") }?.sortedByDescending { it.lastModified() } ?: emptyList()

    fun init(context: Context) {
        if (file != null) return
        prefs = context.applicationContext.getSharedPreferences("timekeeper", Context.MODE_PRIVATE)
        val f = File(context.applicationContext.filesDir, "drift.json")
        file = f
        if (f.exists()) {
            try {
                load(f.readText())
            } catch (e: Exception) {
                // never throw the data away: keep the file as it was and start empty
                // its own name each time, so a second damaged file doesn't replace the first
                justSetAside = f.renameTo(File(f.parentFile, "drift.broken-${System.currentTimeMillis()}.json"))
                devices.clear()
                entries.clear()
            }
        }
        if (devices.none { it.id == PhoneId }) {
            devices.add(0, DriftDevice(PhoneId, "This device", "phone", "", builtIn = true))
            nextId = max(nextId, PhoneId + 1)
            save()
        }
        // the device itself used to be called "This phone"
        val self = devices.indexOfFirst { it.id == PhoneId }
        if (self >= 0 && devices[self].name == "This phone") {
            devices[self] = devices[self].copy(name = "This device")
            save()
        }
        // reopen the page that was open, if that timekeeper still exists
        val remembered = prefs?.getLong("driftOpen", -1L) ?: -1L
        openId = if (devices.any { it.id == remembered }) remembered else -1L
    }

    private fun load(text: String) {
        val root = JSONObject(text)
        devices.clear()
        entries.clear()
        val ds = root.optJSONArray("devices") ?: JSONArray()
        for (i in 0 until ds.length()) {
            val o = ds.getJSONObject(i)
            devices.add(
                DriftDevice(
                    o.getLong("id"), o.optString("name", "?"), o.optString("icon", "watch"),
                    o.optString("notes", ""), o.optBoolean("builtIn", false),
                ),
            )
        }
        val es = root.optJSONArray("entries") ?: JSONArray()
        for (i in 0 until es.length()) {
            val o = es.getJSONObject(i)
            entries.add(
                DriftEntry(
                    o.getLong("id"), o.getLong("device"), o.getLong("at"), o.getDouble("delta"),
                    if (o.isNull("err")) null else o.getDouble("err"),
                    DriftSource.fromKey(o.optString("src", "manual")),
                    o.optBoolean("cal", false), o.optString("notes", ""),
                    DriftMethod.fromKey(o.optString("method", "")), o.optString("mtext", ""),
                    o.optBoolean("ign", false),
                ),
            )
        }
        // the next id must be above every id in use
        var next = max(root.optLong("next", 1L), 1L)
        for (d in devices) next = max(next, d.id + 1)
        for (e in entries) next = max(next, e.id + 1)
        nextId = next
    }

    private fun toJson(devs: List<DriftDevice>, ents: List<DriftEntry>): JSONObject {
        val root = JSONObject()
        root.put("v", 1)
        root.put("next", nextId)
        val ds = JSONArray()
        for (d in devs) {
            ds.put(
                JSONObject()
                    .put("id", d.id).put("name", d.name).put("icon", d.icon)
                    .put("notes", d.notes).put("builtIn", d.builtIn),
            )
        }
        root.put("devices", ds)
        val es = JSONArray()
        for (e in ents) {
            es.put(
                JSONObject()
                    .put("id", e.id).put("device", e.deviceId).put("at", e.atMs).put("delta", e.deltaMs)
                    .put("err", e.errorMs ?: JSONObject.NULL)
                    .put("src", e.source.key).put("cal", e.calibrated).put("notes", e.notes)
                    .put("method", e.method?.key ?: "").put("mtext", e.methodText).put("ign", e.ignored),
            )
        }
        root.put("entries", es)
        return root
    }

    /** True when the last write to the file failed; the screen says so and sets it back. */
    var saveFailed by mutableStateOf(false)

    private fun save() {
        val f = file ?: return
        val root = toJson(devices.toList(), entries.toList())
        try {
            val tmp = File(f.parentFile, "drift.json.tmp")
            tmp.writeText(root.toString())
            if (!tmp.renameTo(f)) {
                f.delete()
                if (!tmp.renameTo(f)) saveFailed = true
            }
        } catch (e: Exception) {
            // the numbers stay on screen and the next change tries again, but you should know
            saveFailed = true
        }
    }

    fun addDevice(name: String, icon: String, notes: String): Long {
        val id = nextId++
        devices.add(DriftDevice(id, name, icon, notes))
        save()
        return id
    }

    fun updateDevice(device: DriftDevice) {
        val i = devices.indexOfFirst { it.id == device.id }
        if (i < 0) return
        devices[i] = device
        save()
    }

    /** Removes a device with all its readings. The phone itself stays. */
    fun removeDevice(id: Long) {
        if (id == PhoneId) return
        if (openId == id) open(-1L)
        graphViews.remove(id)
        includes.remove(id)
        prefs?.edit()
            ?.remove("driftMode_$id")?.remove("driftFrom_$id")?.remove("driftTo_$id")
            ?.remove("driftYMode_$id")?.remove("driftYLo_$id")?.remove("driftYHi_$id")
            ?.remove("driftInc_$id")?.remove("driftLast_$id")?.remove("driftOff_$id")?.remove("driftRuns_$id")
            ?.apply()
        devices.removeAll { it.id == id }
        entries.removeAll { it.deviceId == id }
        save()
    }

    /** Adds the reading, or replaces the one with the same id. An [DriftEntry.id] of 0 means a new one. */
    fun saveEntry(entry: DriftEntry) {
        if (entry.id == 0L) {
            entries.add(entry.copy(id = nextId++))
        } else {
            val i = entries.indexOfFirst { it.id == entry.id }
            if (i >= 0) entries[i] = entry else entries.add(entry)
        }
        save()
    }

    fun removeEntriesOf(deviceId: Long) {
        entries.removeAll { it.deviceId == deviceId }
        save()
    }

    fun removeEntry(id: Long) {
        entries.removeAll { it.id == id }
        save()
    }

    /** The timekeepers with [ids] (all of them when null) and their readings, as the text of a backup file. */
    fun exportText(ids: Set<Long>?): String {
        val devs = devices.filter { ids == null || it.id in ids }
        val keep = devs.map { it.id }.toSet()
        val root = toJson(devs, entries.filter { it.deviceId in keep })
        root.put("app", "timekeeper-drift")
        return root.toString(2)
    }

    class ImportResult(val devices: Int, val readings: Int)

    /**
     * Adds the timekeepers of a backup file as NEW timekeepers (nothing existing is touched, so importing the
     * same file twice gives every timekeeper twice). Throws if the text is not a Timekeeper backup.
     */
    fun importText(text: String): ImportResult {
        val root = JSONObject(text)
        if (root.optString("app") != "timekeeper-drift") throw IllegalArgumentException("not a Timekeeper drift file")
        val ds = root.optJSONArray("devices") ?: JSONArray()
        val es = root.optJSONArray("entries") ?: JSONArray()
        // read everything first, so a broken file adds nothing
        val newDevices = ArrayList<DriftDevice>()
        val oldToNew = HashMap<Long, Long>()
        var next = nextId
        for (i in 0 until ds.length()) {
            val o = ds.getJSONObject(i)
            val id = next++
            oldToNew[o.getLong("id")] = id
            newDevices.add(
                DriftDevice(id, o.optString("name", "?").ifBlank { "?" }, o.optString("icon", "watch"), o.optString("notes", "")),
            )
        }
        val newEntries = ArrayList<DriftEntry>()
        for (i in 0 until es.length()) {
            val o = es.getJSONObject(i)
            val device = oldToNew[o.getLong("device")] ?: continue
            val delta = o.getDouble("delta")
            if (delta.isNaN() || delta.isInfinite()) continue
            val err = if (o.isNull("err")) null else o.getDouble("err").takeIf { !it.isNaN() && !it.isInfinite() && it >= 0.0 }
            newEntries.add(
                DriftEntry(
                    next++, device, o.getLong("at"), delta, err,
                    DriftSource.fromKey(o.optString("src", "manual")), o.optBoolean("cal", false), o.optString("notes", ""),
                    DriftMethod.fromKey(o.optString("method", "")), o.optString("mtext", ""),
                    o.optBoolean("ign", false),
                ),
            )
        }
        nextId = next
        devices.addAll(newDevices)
        entries.addAll(newEntries)
        save()
        return ImportResult(newDevices.size, newEntries.size)
    }

    /** The readings of one device, oldest first. */
    fun entriesOf(deviceId: Long): List<DriftEntry> = entries.filter { it.deviceId == deviceId }.sortedBy { it.atMs }
}

/** A straight line through the readings between two calibrations. */
class DriftFit(
    val fromMs: Long,
    val toMs: Long,
    /** Δt of the line at [fromMs] */
    val offsetMs: Double,
    val slopeMsPerDay: Double,
    val slopeErrorMsPerDay: Double?,
    val count: Int,
) {
    fun deltaAt(ms: Long): Double = offsetMs + slopeMsPerDay * (ms - fromMs) / DriftMath.MS_PER_DAY
}

object DriftMath {
    const val MS_PER_DAY = 86_400_000.0

    /** [sorted] is oldest first. A new stretch starts at every reading that was taken right after setting the clock. */
    fun segments(sorted: List<DriftEntry>): List<List<DriftEntry>> {
        val out = ArrayList<MutableList<DriftEntry>>()
        for (e in sorted) {
            if (out.isEmpty() || e.calibrated) out.add(ArrayList())
            out[out.size - 1].add(e)
        }
        return out
    }

    /**
     * Least-squares line through one stretch. Each point counts with 1/error² when all of them have an error,
     * and equally otherwise. The slope's error comes from the errors, widened if the points scatter more than they say.
     */
    fun fit(seg: List<DriftEntry>): DriftFit? {
        if (seg.size < 2) return null
        val t0 = seg[0].atMs
        if (seg[seg.size - 1].atMs == t0) return null
        val weighted = seg.all { it.errorMs != null }
        fun weight(e: DriftEntry): Double {
            if (!weighted) return 1.0
            val sigma = max(e.errorMs ?: 1.0, 0.01)
            return 1.0 / (sigma * sigma)
        }
        var s = 0.0
        var sx = 0.0
        var sy = 0.0
        var sxx = 0.0
        var sxy = 0.0
        for (e in seg) {
            val x = (e.atMs - t0) / MS_PER_DAY
            val w = weight(e)
            s += w
            sx += w * x
            sy += w * e.deltaMs
            sxx += w * x * x
            sxy += w * x * e.deltaMs
        }
        val det = s * sxx - sx * sx
        if (!(det > 0.0)) return null
        val slope = (s * sxy - sx * sy) / det
        val offset = (sxx * sy - sx * sxy) / det
        var slopeSigma: Double? = null
        if (seg.size > 2) {
            var chi2 = 0.0
            for (e in seg) {
                val x = (e.atMs - t0) / MS_PER_DAY
                val r = e.deltaMs - (offset + slope * x)
                chi2 += weight(e) * r * r
            }
            val dof = seg.size - 2
            val scale = if (weighted) max(1.0, chi2 / dof) else chi2 / dof
            slopeSigma = sqrt(scale * s / det)
        } else if (weighted) {
            slopeSigma = sqrt(s / det)
        }
        return DriftFit(t0, seg[seg.size - 1].atMs, offset, slope, slopeSigma, seg.size)
    }

    /** The fit of the latest stretch that has one: that is the clock's drift as it is now. */
    fun latestFit(sorted: List<DriftEntry>, picked: Set<Long>? = null): DriftFit? =
        segments(sorted).mapNotNull { seg -> fit(if (picked == null) seg.filter { !it.ignored } else seg.filter { it.id in picked }) }.lastOrNull()
}

// ---- text ---------------------------------------------------------------------------------------------

/** "+0.141 ms", or in seconds from 10 s on. */
fun driftDeltaText(ms: Double): String =
    if (abs(ms) < 10_000.0) String.format(Locale.ROOT, "%+.3f ms", ms) else String.format(Locale.ROOT, "%+.1f s", ms / 1000.0)

/** "0.022 ms" (the caller puts the ± in front). */
fun driftErrorText(ms: Double): String =
    if (ms < 10_000.0) String.format(Locale.ROOT, "%.3f ms", ms) else String.format(Locale.ROOT, "%.1f s", ms / 1000.0)

/** "+0.9 s/day"; milliseconds a day when it is small; "–" when there is no line yet. */
fun driftRateText(fit: DriftFit?): String {
    if (fit == null) return "– s/day"
    val ms = fit.slopeMsPerDay
    val s = ms / 1000.0
    return when {
        abs(s) >= 10.0 -> String.format(Locale.ROOT, "%+.0f s/day", s)
        abs(s) >= 0.095 -> String.format(Locale.ROOT, "%+.1f s/day", s)
        abs(ms) >= 10.0 -> String.format(Locale.ROOT, "%+.0f ms/day", ms)
        else -> String.format(Locale.ROOT, "%+.1f ms/day", ms)
    }
}

/** "+0.9 ± 0.1 s/day" with the error of the slope, when it is known. */
fun driftRateDetailText(fit: DriftFit): String {
    val err = fit.slopeErrorMsPerDay ?: return driftRateText(fit)
    val ms = fit.slopeMsPerDay
    return if (abs(ms) >= 95.0 || err >= 95.0) {
        String.format(Locale.ROOT, "%+.2f ± %.2f s/day", ms / 1000.0, err / 1000.0)
    } else {
        String.format(Locale.ROOT, "%+.1f ± %.1f ms/day", ms, err)
    }
}

/** "(+900 ± 100) ms/day", always in milliseconds a day, with the error of the slope when it is known. */
fun driftRateMsText(fit: DriftFit): String {
    val ms = fit.slopeMsPerDay
    val err = fit.slopeErrorMsPerDay
    val m = max(abs(ms), err ?: 0.0)
    val decimals = when {
        m >= 100.0 -> 0
        m >= 10.0 -> 1
        else -> 2
    }
    return if (err == null) {
        String.format(Locale.ROOT, "%+.${decimals}f ms/day", ms)
    } else {
        String.format(Locale.ROOT, "(%+.${decimals}f ± %.${decimals}f) ms/day", ms, err)
    }
}

fun driftAgoText(atMs: Long): String {
    val s = (System.currentTimeMillis() - atMs).coerceAtLeast(0L) / 1000L
    fun plural(n: Long, unit: String) = "$n $unit${if (n == 1L) "" else "s"} ago"
    return when {
        s < 60L -> "just now"
        s < 3_600L -> plural(s / 60L, "minute")
        s < 86_400L -> plural(s / 3_600L, "hour")
        else -> plural(s / 86_400L, "day")
    }
}

private fun formatLocal(ms: Long, pattern: String): String =
    DateTimeFormatter.ofPattern(pattern, Locale.ROOT).withZone(ZoneId.systemDefault()).format(Instant.ofEpochMilli(ms))

/** "2026.12.26. 16:33", in the phone's time zone. */
fun driftDateText(ms: Long): String = formatLocal(ms, "yyyy.MM.dd. HH:mm")

/** The same with seconds, for the editor, so a reading is not rounded just by opening it. */
fun driftDateFullText(ms: Long): String = formatLocal(ms, "yyyy.MM.dd. HH:mm:ss")

private val DateRegex = Regex("""(\d{4})\.\s*(\d{1,2})\.\s*(\d{1,2})\.?\s+(\d{1,2}):(\d{2})(?::(\d{2}))?""")

/** Reads "2026.12.26. 16:33" or "2026.12.26. 16:33:07" (phone's time zone). null if it doesn't look like that. */
fun parseDriftDate(text: String): Long? {
    val m = DateRegex.matchEntire(text.trim()) ?: return null
    val g = m.groupValues
    return try {
        LocalDateTime.of(
            g[1].toInt(), g[2].toInt(), g[3].toInt(), g[4].toInt(), g[5].toInt(),
            if (g[6].isEmpty()) 0 else g[6].toInt(),
        ).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
    } catch (e: DateTimeException) {
        null
    }
}

/** "12.5", "12,5 ms" or "1.2 s" → milliseconds. Plain numbers are milliseconds. */
fun parseDriftMs(text: String): Double? {
    val t = text.trim().replace(',', '.').replace(" ", "")
    if (t.isEmpty()) return null
    val (number, factor) = when {
        t.endsWith("ms", ignoreCase = true) -> t.dropLast(2) to 1.0
        t.endsWith("s", ignoreCase = true) -> t.dropLast(1) to 1000.0
        else -> t to 1.0
    }
    val v = number.toDoubleOrNull() ?: return null
    val ms = v * factor
    return if (ms.isFinite()) ms else null
}

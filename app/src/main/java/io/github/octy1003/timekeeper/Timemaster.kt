package io.github.octy1003.timekeeper

import android.content.Context
import android.content.SharedPreferences
import android.os.SystemClock
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Offset
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import java.util.Locale
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.sqrt
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

/** One server in the Timemaster list, with everything we know about it. */
class TmServer(val host: String, enabled: Boolean) {
    /** ticked one by one in the editor */
    var enabled by mutableStateOf(enabled)
    /** asked: ticked one by one, or on a list that Timemaster has switched on */
    val active: Boolean get() = enabled || ServerLists.viaList(host)
    var sample by mutableStateOf<NtpSample?>(null)
    var problem by mutableStateOf<String?>(null)
    /** the server said DENY or RSTR: we leave it alone until the list is edited or the app restarts */
    var blocked by mutableStateOf(false)
    /** the stratum it answered with when that was too high to trust (more than 8), else 0 */
    var ignoredStratum by mutableIntStateOf(0)
    var failures = 0
    /** SystemClock.elapsedRealtime() of our last request, 0 if none yet */
    var lastRequestAt = 0L
    /** until this moment on elapsedRealtime() it is asked less often, because it said "slow down" */
    var slowUntil = 0L
}

/** One answer for the histogram: which server, Δt = phone − server in seconds, and its error in seconds. */
class TmPoint(val host: String, val deltaSec: Double, val errorSec: Double) {
    /** False when the formula left this answer out of the estimate made right after it arrived. Set once. */
    var used: Boolean = true
    /** why it was left out, when the formula said */
    var reason: String? = null
    /** when it arrived: the time, in ms since 1970 */
    val atMs: Long = TimeSource.nowMillis()
    /**
     * All the answers as the formula saw them when this one arrived (moved to that moment). With them, whether this
     * answer counts can be worked out again whenever the rules change, so the old dots follow the filters too.
     */
    var seen: List<NtpSample> = emptyList()
}

/** What the histogram draws: Δt and error of every kept answer (seconds), and whether the estimate used it. */
class HistSnapshot(val deltas: DoubleArray, val errors: DoubleArray, val used: BooleanArray, val points: List<TmPoint>)

/** What pasting a list of servers did: how many were added, and how many lines were ignored as invalid or already known. */
class AddResult(val added: Int, val ignored: Int)

/** What to write next to a well-known server in a list, null for the rest. */
fun serverNote(host: String): String? = when {
    host.endsWith(".ptb.de") -> "PTB, Germany"
    host.endsWith("nist.gov") -> "NIST, USA"
    host.endsWith("google.com") -> "Google (smears leap seconds)"
    else -> providerOf(host)
}

/** A short name for well-known servers, null for the rest. */
fun providerOf(host: String): String? = when {
    host.endsWith(".ptb.de") -> "PTB"
    host.endsWith("cloudflare.com") -> "Cloudflare"
    host.endsWith("nist.gov") -> "NIST"
    host.endsWith("google.com") -> "Google"
    host.endsWith("windows.com") -> "Microsoft"
    host.endsWith("apple.com") -> "Apple"
    host.endsWith("facebook.com") -> "Meta"
    host.endsWith("aws.com") -> "Amazon"
    host == "ntp.se" || host.endsWith(".ntp.se") -> "Netnod"
    else -> null
}

/** The combined answer of all servers. Offset is server minus phone, like [NtpSample.offsetNs]. */
data class Combined(
    val offsetNs: Long,
    val errorNs: Long,
    val used: Int,
    val total: Int,
    /** every answer the formula was given, as it saw it (all moved to the same moment), and what it did with it */
    val inputs: List<CombinedInput> = emptyList(),
    /** numbers from the middle of the formula, as (label, text) lines for the "How it's calculated" dialog */
    val steps: List<Pair<String, String>> = emptyList(),
)

/** One server's answer as the formula saw it. [share] is how much of the result came from it (0 when left out). */
class CombinedInput(val host: String, val offsetNs: Long, val errorNs: Long, val used: Boolean, val share: Double, val reason: String? = null)

/**
 * Asks many NTP servers one after the other and combines the answers.
 *
 * - Only runs while the app is on screen, and by default only while the Timemaster tab is open ([askWhileAppOpen]).
 * - [perServerSec] is how often each single server is asked (never below 15 s). With N servers a request
 *   goes out every perServerSec / N seconds, so every server still sees the same polite rate.
 * - Doesn't touch [TimeSource]: Calibrate keeps its own server, Timemaster is experimental for now.
 */
object Timemaster {
    const val MIN_GAP_MS = 15_000L
    private const val SLOW_MS = 15 * 60_000L
    /** how many answers the histogram keeps (the newest ones) */
    const val HISTORY_MAX = 1000
    /** The "too far away" rule needs at least this many answers that passed the error rule. */
    const val MIN_FOR_DISTANCE = 3
    private const val MAX_BACKOFF_MS = 15 * 60_000L
    /** after the tab opens, the first request waits this long, so the dot is seen moving on from where it was */
    private const val SETTLE_MS = 400L
    /** answers from servers with a higher stratum are ignored: 15 and 16 mean "not synchronized" */
    const val MAX_STRATUM = 8
    private val HostPattern = Regex("^[a-z0-9][a-z0-9.:-]{0,252}$")

    private val DefaultHosts = listOf(
        "ptbtime1.ptb.de", "ptbtime2.ptb.de", "ptbtime3.ptb.de",
        "time.cloudflare.com", "time.nist.gov", "time.google.com",
        "time.windows.com", "time.apple.com", "time.facebook.com", "time.aws.com", "ntp.se",
    )

    val servers = mutableStateListOf<TmServer>()
    var perServerSec by mutableIntStateOf(30)
        private set
    /** "stopped": nothing is asked, the screen keeps showing what it has */
    var requestsPaused by mutableStateOf(false)
        private set
    /** false: ask only while the Timemaster tab is open. true: ask while the app is on screen, whichever tab. */
    var askWhileAppOpen by mutableStateOf(false)
        private set
    /** How many servers the list shows on one page. 0 = as many as fit the screen. */
    var serversPerPage by mutableIntStateOf(0)
        private set
    // The filters (the menu at the top right of the histogram). An answer that fails one is left out of the estimate,
    // before the formula sees the rest. null = that rule is off.
    var filterMaxErrorMs by mutableStateOf<Double?>(null)
        private set
    var filterMaxDistanceMs by mutableStateOf<Double?>(null)
        private set
    /** true: the distance is measured from the median of the answers. false: from [filterAroundMs]. */
    var filterAroundMedian by mutableStateOf(false)
        private set
    var filterAroundMs by mutableStateOf(0.0)
        private set
    /** the majority vote of the formula: leave out the servers that disagree with most of the others */
    var useMajority by mutableStateOf(true)
        private set
    val filterActive: Boolean get() = filterMaxErrorMs != null || filterMaxDistanceMs != null || !useMajority
    /** the answers of the last [recompute], as the formula saw them */
    private var lastMoved: List<NtpSample> = emptyList()
    /** every answer was filtered out, so there is nothing to show (and the old number would be misleading) */
    private var rejectedAll = false
    /** how often the displayed Δt updates, in ms. 0 means after every request. */
    var displayIntervalMs by mutableIntStateOf(5000)
        private set

    /** the server the next (or just sent) request goes to; the dot in the list follows this */
    var activeHost by mutableStateOf<String?>(null)
        private set
    /** the last answer of any server */
    var lastResult by mutableStateOf<NtpSample?>(null)
        private set
    /** the newest combined estimate, and the one the screen currently shows */
    var combined by mutableStateOf<Combined?>(null)
        private set
    var shown by mutableStateOf<Combined?>(null)
        private set
    /** SystemClock.elapsedRealtime() when [shown] last changed, 0 if never */
    var shownAt by mutableLongStateOf(0L)
        private set
    /** elapsedRealtime() of the newest answer that went into [shown] */
    var shownAnswerAt by mutableLongStateOf(0L)
        private set

    /** How wide one column of the histogram is, in ms. 0 picks a width that fits the data. */
    var histBinMs by mutableIntStateOf(0)
        private set
    /** 0: a continuous line, 1: dots, 2: dots with error bars, 3: a continuous line with dots */
    var histStyle by mutableIntStateOf(0)
        private set
    /** A fixed range of the x axis, in ms (both set, from < to), or null for a range that fits the data. */
    var histRangeFromMs by mutableStateOf<Double?>(null)
        private set
    var histRangeToMs by mutableStateOf<Double?>(null)
        private set
    /** Counts up whenever an answer is added or the data is cleared, so screens know to redraw. */
    var historyVersion by mutableIntStateOf(0)
        private set
    /** [historyVersion] as the screen sees it: it follows "Update the display every…" */
    var shownHistoryVersion by mutableIntStateOf(0)
        private set
    /** elapsedRealtime() when the measurements were last deleted: the age line doesn't reach back past it */
    var clearedAt by mutableLongStateOf(0L)
        private set
    /** elapsedRealtime() of the oldest answer that went into [shown] */
    var shownOldestAt by mutableLongStateOf(0L)
        private set
    private val points = ArrayDeque<TmPoint>()

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private val wake = Channel<Unit>(Channel.CONFLATED)
    private val displayWake = Channel<Unit>(Channel.CONFLATED)
    private var job: Job? = null
    private var screenOpen = false
    private var appVisible = false
    private var held = false
    private var holdToken = 0
    /**
     * The server asked last: a reopened tab goes on with the next one, so the top of the list isn't asked more often.
     * The list shows its dot here when the tab opens, and the dot then slides on to the next server.
     */
    var lastRequestedHost by mutableStateOf<String?>(null)
        private set
    /** when the last request went out (elapsedRealtime), kept across tab changes so the rhythm carries on; 0 if none yet */
    private var lastTickAt = 0L
    private var prefs: SharedPreferences? = null

    val enabledServers: List<TmServer> get() = servers.filter { it.active }
    private val askable: List<TmServer> get() = servers.filter { it.active && !it.blocked }

    /** ms between two requests, as long as the list stays the same */
    val stepMs: Long get() = (perServerSec * 1000L / askable.size.coerceAtLeast(1)).coerceAtLeast(Performance.current.capMs.coerceAtLeast(1).toLong())

    /** Server time (unix ns) minus elapsedRealtimeNanos() for the answer being shown; null until something is shown. */
    @Volatile private var shownServerMinusBootNs: Long? = null
    private var combinedServerMinusBootNs: Long? = null

    /**
     * The Timemaster clock in ms: the combined server time, worked out from the phone's elapsed-time clock like
     * [TimeSource] does. Before the first answer it is the phone's own clock.
     */
    fun nowMillis(): Long = millisAtElapsed(SystemClock.elapsedRealtimeNanos())

    /** The Timemaster clock at a moment on the elapsedRealtimeNanos() clock, in ms. */
    fun millisAtElapsed(elapsedNs: Long): Long {
        val base = shownServerMinusBootNs
            ?: return System.currentTimeMillis() + (elapsedNs - SystemClock.elapsedRealtimeNanos()) / 1_000_000L
        return Math.floorDiv(base + elapsedNs, 1_000_000L)
    }

    fun init(context: Context) {
        if (prefs != null) return
        val p = context.applicationContext.getSharedPreferences("timekeeper", Context.MODE_PRIVATE)
        prefs = p
        NtpGate.init(context)
        NtpGate.onAnswer.add { wake.trySend(Unit) }
        perServerSec = p.getInt("tmPerServerSec", 30).coerceAtLeast(15)
        requestsPaused = p.getBoolean("tmPaused", false)
        askWhileAppOpen = p.getBoolean("tmAskWholeApp", false)
        serversPerPage = p.getInt("tmPerPage", 0).coerceIn(0, 12)
        filterMaxErrorMs = p.getString("tmFiltErr", null)?.toDoubleOrNull()
        filterMaxDistanceMs = p.getString("tmFiltDist", null)?.toDoubleOrNull()
        filterAroundMedian = p.getBoolean("tmFiltMedian", false)
        filterAroundMs = p.getString("tmFiltAround", null)?.toDoubleOrNull() ?: 0.0
        useMajority = p.getBoolean("tmMajority", true)
        displayIntervalMs = p.getInt("tmDisplayMs", 5000).coerceAtLeast(0)
        histBinMs = p.getInt("tmBinMs", 0).coerceAtLeast(0)
        histStyle = if (p.contains("tmHistStyle")) p.getInt("tmHistStyle", 0).coerceIn(0, 3)
        else if (p.getBoolean("tmHistLine", true)) 0 else 1
        val rangeFrom = p.getString("tmRangeFrom", null)?.toDoubleOrNull()
        val rangeTo = p.getString("tmRangeTo", null)?.toDoubleOrNull()
        if (rangeFrom != null && rangeTo != null && rangeFrom.isFinite() && rangeTo.isFinite() && rangeFrom < rangeTo) {
            histRangeFromMs = rangeFrom
            histRangeToMs = rangeTo
        }
        val saved = p.getString("tmServers", null)
        servers.clear()
        if (saved == null) {
            DefaultHosts.forEach { servers.add(TmServer(it, true)) }
        } else {
            saved.lines().filter { it.isNotBlank() }.forEach { line ->
                val parts = line.split('|')
                if (HostPattern.matches(parts[0])) servers.add(TmServer(parts[0], parts.getOrNull(1) != "0"))
            }
            // saved text but not one usable line: damaged, so start from the default list instead of an empty one
            if (servers.isEmpty() && saved.isNotBlank()) DefaultHosts.forEach { servers.add(TmServer(it, true)) }
        }
        // the named lists: on the first start they get the list as it is, as Favorites
        ServerLists.init(context, servers.map { it.host })
        addUnticked(ServerLists.lists.flatMap { it.hosts })
    }

    // ---- when to run ------------------------------------------------------------------------------

    fun setScreenOpen(value: Boolean) {
        screenOpen = value
        reconcile()
    }

    fun setAppVisible(value: Boolean) {
        appVisible = value
        reconcile()
    }

    private fun reconcile() {
        if (appVisible && (screenOpen || askWhileAppOpen)) {
            if (job?.isActive != true) {
                job = scope.launch {
                    coroutineScope {
                        launch { requestLoop() }
                        launch { displayLoop() }
                    }
                }
            }
        } else {
            job?.cancel()
            job = null
            activeHost = null
        }
    }

    /** Pauses requests while the film view is open, so the numbers stay put. Resumes after a short grace period. */
    fun hold(value: Boolean) {
        val token = ++holdToken
        if (value) {
            held = true
            wake.trySend(Unit)
        } else {
            scope.launch {
                delay(1500)
                if (token == holdToken) {
                    held = false
                    wake.trySend(Unit)
                }
            }
        }
    }

    // ---- settings ---------------------------------------------------------------------------------

    fun selectPerServerSec(sec: Int) {
        perServerSec = sec.coerceAtLeast(15)
        prefs?.edit()?.putInt("tmPerServerSec", perServerSec)?.apply()
        wake.trySend(Unit)
    }

    fun selectFilter(maxErrorMs: Double?, maxDistanceMs: Double?, aroundMedian: Boolean, aroundMs: Double) {
        filterMaxErrorMs = maxErrorMs
        filterMaxDistanceMs = maxDistanceMs
        filterAroundMedian = aroundMedian
        filterAroundMs = aroundMs
        prefs?.edit()
            ?.putString("tmFiltErr", maxErrorMs?.toString())
            ?.putString("tmFiltDist", maxDistanceMs?.toString())
            ?.putBoolean("tmFiltMedian", aroundMedian)
            ?.putString("tmFiltAround", aroundMs.toString())
            ?.apply()
        recompute()
        publish()
        reevaluateHistory()
    }

    fun selectMajority(value: Boolean) {
        useMajority = value
        prefs?.edit()?.putBoolean("tmMajority", value)?.apply()
        recompute()
        publish()
        reevaluateHistory()
    }

    /** Works out again for one answer whether the estimate that followed it would have used it, with today's rules. */
    private fun evaluate(point: TmPoint) {
        if (point.seen.isEmpty()) return
        val (passing, failing) = applyFilters(point.seen)
        val inputs = Estimator.combine(passing, useMajority)?.inputs.orEmpty() + failing
        val mine = inputs.firstOrNull { it.host == point.host }
        point.used = mine?.used ?: true
        point.reason = mine?.reason
    }

    /** The rules changed: every answer in the histogram is judged again, so the dots show what the rules do now. */
    private fun reevaluateHistory() {
        for (p in points) evaluate(p)
        historyVersion++
    }

    fun selectServersPerPage(value: Int) {
        serversPerPage = value.coerceIn(0, 12)
        prefs?.edit()?.putInt("tmPerPage", serversPerPage)?.apply()
    }

    fun selectAskWhileAppOpen(value: Boolean) {
        askWhileAppOpen = value
        prefs?.edit()?.putBoolean("tmAskWholeApp", value)?.apply()
        reconcile()
    }

    fun selectRequestsPaused(value: Boolean) {
        requestsPaused = value
        prefs?.edit()?.putBoolean("tmPaused", value)?.apply()
        wake.trySend(Unit)
    }

    fun selectDisplayIntervalMs(ms: Int) {
        displayIntervalMs = ms.coerceAtLeast(0)
        prefs?.edit()?.putInt("tmDisplayMs", displayIntervalMs)?.apply()
        displayWake.trySend(Unit)
        if (displayIntervalMs == 0) {
            publish()
            shownHistoryVersion = historyVersion
        }
    }

    fun selectHistBinMs(ms: Int) {
        histBinMs = ms.coerceAtLeast(0)
        prefs?.edit()?.putInt("tmBinMs", histBinMs)?.apply()
    }

    fun selectHistStyle(value: Int) {
        histStyle = value.coerceIn(0, 3)
        prefs?.edit()?.putInt("tmHistStyle", histStyle)?.apply()
    }

    /** Fixes the x axis of the histogram to [fromMs]..[toMs]. Anything that isn't a proper range switches it back to auto. */
    fun selectHistRange(fromMs: Double?, toMs: Double?) {
        val ok = fromMs != null && toMs != null && fromMs.isFinite() && toMs.isFinite() && fromMs < toMs
        histRangeFromMs = if (ok) fromMs else null
        histRangeToMs = if (ok) toMs else null
        prefs?.edit()
            ?.putString("tmRangeFrom", histRangeFromMs?.toString())
            ?.putString("tmRangeTo", histRangeToMs?.toString())
            ?.apply()
    }

    /** Δt and error (both in seconds) of the kept answers, from one server or (null) from all of them. */
    fun snapshot(host: String?): HistSnapshot {
        val chosen = points.filter { host == null || it.host == host }
        return HistSnapshot(
            chosen.map { it.deltaSec }.toDoubleArray(),
            chosen.map { it.errorSec }.toDoubleArray(),
            chosen.map { it.used }.toBooleanArray(),
            chosen,
        )
    }

    val historyCount: Int get() = if (shownHistoryVersion >= 0) points.size else 0

    fun clearHistory() {
        points.clear()
        clearedAt = SystemClock.elapsedRealtime()
        historyVersion++
        shownHistoryVersion = historyVersion
    }

    private fun record(host: String, sample: NtpSample): TmPoint {
        val point = TmPoint(host, -sample.offsetNs / 1e9, sample.errorNs / 1e9)
        points.addLast(point)
        while (points.size > HISTORY_MAX) points.removeFirst()
        historyVersion++
        return point
    }

    /** Shows the newest combined estimate right now. */
    fun publishNow() {
        recompute()
        publish()
    }

    // ---- the server list --------------------------------------------------------------------------

    fun defaultHosts(): List<String> = DefaultHosts

    /**
     * The new servers in pasted text, one per line, in the order they were written. Empty lines and lines
     * starting with # are skipped, text after a # on a line is a comment. Invalid lines and servers that are
     * in [known] (or twice in the text) count as ignored.
     */
    fun parseHosts(text: String, known: Set<String>): Pair<List<String>, Int> {
        val found = LinkedHashSet<String>()
        var ignored = 0
        for (line in text.lines()) {
            val host = line.substringBefore('#').trim().lowercase(Locale.ROOT)
            if (host.isEmpty()) continue
            if (!HostPattern.matches(host) || host in known || !found.add(host)) ignored++
        }
        return found.toList() to ignored
    }

    fun isValidHost(host: String): Boolean = HostPattern.matches(host)

    /** Adds pasted servers on top of the list, in the order they were pasted. */
    fun addServers(text: String): AddResult {
        val (hosts, ignored) = parseHosts(text, servers.map { it.host }.toSet())
        if (hosts.isNotEmpty()) {
            servers.addAll(0, hosts.map { TmServer(it, true) })
            hosts.asReversed().forEach { ServerLists.addToFavorites(it) }
            listChanged()
        }
        return AddResult(hosts.size, ignored)
    }

    /**
     * Makes sure a server is in the pool (Calibrate and Timemaster share it). New ones go on top. A server you add
     * by hand ([favorite]) also goes on top of Favorites; one that comes with a list file is not ticked, so it is
     * not asked until you choose it.
     */
    fun ensureServer(host: String, enabled: Boolean = true, favorite: Boolean = true) {
        if (servers.none { it.host == host }) {
            servers.add(0, TmServer(host, enabled))
            if (favorite) ServerLists.addToFavorites(host)
            listChanged()
        } else if (favorite) {
            ServerLists.addToFavorites(host)
            listsChanged()
        }
    }

    /** Puts the hosts the pool doesn't have yet on top, not ticked. Saves once, however many there are. */
    fun addUnticked(hosts: List<String>) {
        val have = servers.mapTo(HashSet()) { it.host }
        val new = hosts.filter { have.add(it) }
        if (new.isEmpty()) return
        servers.addAll(0, new.map { TmServer(it, false) })
        listChanged()
    }

    /** Takes servers out of the pool (they are on no list any more). */
    fun dropServers(hosts: Collection<String>) {
        val gone = hosts.toSet()
        if (servers.removeAll { it.host in gone }) listChanged()
    }

    /** The lists Timemaster uses, or what is on them, changed: ask a different set of servers. */
    fun listsChanged() {
        recompute()
        wake.trySend(Unit)
    }

    /** Applies an edited list: the order, which servers are on, and which are gone. Known servers keep what we learned. */
    fun replaceServers(edited: List<Pair<String, Boolean>>) {
        val old = servers.associateBy { it.host }
        // servers that are new go on top of Favorites; the ones that are gone leave every list
        edited.map { it.first }.filter { it !in old }.asReversed().forEach { ServerLists.addToFavorites(it) }
        ServerLists.forget(old.keys.filter { host -> edited.none { it.first == host } })
        val next = edited.map { (host, on) ->
            val server = old[host] ?: TmServer(host, on)
            if (server.enabled != on) {
                server.enabled = on
                server.blocked = false
                NtpGate.forgive(host)
            }
            server
        }
        servers.clear()
        servers.addAll(next)
        listChanged()
    }

    private fun listChanged() {
        prefs?.edit()?.putString("tmServers", servers.joinToString("\n") { "${it.host}|${if (it.enabled) 1 else 0}" })?.apply()
        recompute()
        wake.trySend(Unit)
    }

    // ---- the loops --------------------------------------------------------------------------------

    /** Earliest time we may ask this server again: the 15 s rule, and a back-off after failures. */
    private fun nextAllowed(s: TmServer): Long {
        // 15 s since anyone (Calibrate too) asked it
        val shared = NtpGate.lastAsked(s.host)?.plus(MIN_GAP_MS) ?: 0L
        if (s.lastRequestAt == 0L) return shared
        val base = perServerSec * 1000L
        val backoff = if (s.failures > 0) (base shl s.failures.coerceAtMost(4)).coerceAtMost(max(base, MAX_BACKOFF_MS)) else 0L
        // after "slow down" the server is asked a quarter as often for a while, even once it answers again
        val slow = if (SystemClock.elapsedRealtime() < s.slowUntil) base * 4 else 0L
        return max(shared, s.lastRequestAt + max(MIN_GAP_MS, max(backoff, slow)))
    }

    private suspend fun requestLoop() {
        // A reopened tab first shows the dot where it was and lets it slide on, instead of jumping there at once.
        val openedAt = SystemClock.elapsedRealtime()
        while (true) {
            servers.forEach {
                if (!it.blocked && NtpGate.isRefused(it.host)) {
                    it.blocked = true
                    it.problem = "refused us"
                }
            }
            // answers Calibrate got from our servers in the last 15 s count as ours
            if (!held && !requestsPaused) {
                askable.forEach { s ->
                    val lent = NtpGate.answer(s.host)
                    if (lent != null && lent.measuredAtElapsedMs > (s.sample?.measuredAtElapsedMs ?: 0L)) {
                        s.lastRequestAt = lent.measuredAtElapsedMs
                        accept(s, lent)
                    }
                }
            }
            val list = askable
            if (held || requestsPaused || list.isEmpty()) {
                activeHost = null
                wake.receive()
                continue
            }
            val now = SystemClock.elapsedRealtime()
            // keep the rhythm of one request every stepMs, whatever changed in the settings meanwhile
            val dueAt = if (lastTickAt == 0L) now else max(lastTickAt + stepMs, openedAt + SETTLE_MS)
            if (now < dueAt) {
                withTimeoutOrNull(dueAt - now) { wake.receive() }
                continue
            }
            // strictly the next server in the list; one that still has to rest (15 s rule, back-off) is skipped
            val all = servers.toList()
            val from = all.indexOfFirst { it.host == lastRequestedHost }
            var pick: TmServer? = null
            for (k in 1..all.size) {
                val candidate = all[(from + k).mod(all.size)]
                if (candidate.active && !candidate.blocked && now >= nextAllowed(candidate)) {
                    pick = candidate
                    break
                }
            }
            if (pick == null) {
                val soonest = list.minOf { nextAllowed(it) }
                withTimeoutOrNull((soonest - now).coerceAtLeast(50L)) { wake.receive() }
                continue
            }
            lastRequestedHost = pick.host
            lastTickAt = now
            activeHost = pick.host
            query(pick)
        }
    }

    /** Takes in an answer from [server], whether we asked for it or Calibrate did. */
    private fun accept(server: TmServer, result: NtpSample) {
        var recorded: TmPoint? = null
        if (result.stratum > MAX_STRATUM) {
            // 15 and 16 mean "not synchronized": its time is not to be trusted, so it counts for nothing
            server.failures++
            server.sample = null
            server.ignoredStratum = result.stratum
            server.problem = "stratum ${result.stratum}: not synchronized, ignored"
        } else {
            server.failures = 0
            server.ignoredStratum = 0
            server.sample = result
            server.problem = null
            lastResult = result
            recorded = record(server.host, result)
        }
        recompute()
        // was this answer part of the estimate made right after it arrived? (the histogram draws the others hollow)
        val point = recorded
        if (point != null) {
            point.seen = lastMoved
            evaluate(point)
            historyVersion++
        }
        if (displayIntervalMs <= 0) shownHistoryVersion = historyVersion
    }

    private fun query(server: TmServer) {
        NtpGate.note(server.host)
        server.lastRequestAt = SystemClock.elapsedRealtime()
        scope.launch {
            try {
                val result = withContext(Dispatchers.IO) {
                    NtpClient.query(server.host, nowElapsedMs = { SystemClock.elapsedRealtime() })
                }
                accept(server, result)
                if (server.sample === result) NtpGate.answered(server.host, result)
            } catch (e: CancellationException) {
                throw e
            } catch (e: NtpException) {
                when (e.kiss) {
                    "DENY", "RSTR" -> {
                        server.blocked = true
                        NtpGate.refuse(server.host)
                        server.problem = "refused us (${e.kiss})"
                    }
                    "RATE" -> {
                        server.failures += 2
                        server.slowUntil = SystemClock.elapsedRealtime() + SLOW_MS
                        server.problem = "says slow down (RATE)"
                    }
                    else -> {
                        server.failures++
                        server.problem = e.message
                    }
                }
                recompute()
            } catch (e: Exception) {
                server.failures++
                server.problem = when (e) {
                    is UnknownHostException -> "can't find it (offline?)"
                    is SocketTimeoutException -> "no answer"
                    else -> e.message ?: "failed"
                }
            }
        }
    }

    private suspend fun displayLoop() {
        while (true) {
            val every = displayIntervalMs
            if (every <= 0) {
                displayWake.receive()
                continue
            }
            val woke = withTimeoutOrNull(every.toLong()) { displayWake.receive() } != null
            if (!woke) {
                // moved to this moment first, so a step of the phone's clock shows up even between two requests
                recompute()
                publish()
                shownHistoryVersion = historyVersion
            }
        }
    }

    private fun recompute() {
        val now = SystemClock.elapsedRealtime()
        val nowElapsedNs = SystemClock.elapsedRealtimeNanos()
        val nowWallNs = TimeSource.phoneWallNs()
        // answers older than this don't count any more
        val maxAge = max(90_000L, perServerSec * 3000L)
        val fresh = servers
            .filter { it.active && !it.blocked }
            .mapNotNull { it.sample }
            .filter { now - it.measuredAtElapsedMs <= maxAge }
        // The answers were taken at different moments. Each one is moved to this moment through the phone's
        // elapsed-time clock (so a wall-clock step in between doesn't matter) and made less certain by what the
        // phone's clock may drift meanwhile (50 ppm = 1 ns per 20 000 ns). The formula then sees them as simultaneous.
        val moved = fresh.map { s ->
            val ageNs = (nowElapsedNs - s.t1ElapsedNs).coerceAtLeast(0L)
            s.copy(
                offsetNs = s.serverMinusBootNs + nowElapsedNs - nowWallNs,
                errorNs = s.errorNs + ageNs / 20_000L,
            )
        }
        // the filters come first; the formula only sees what passes them
        lastMoved = moved
        val (passing, failing) = applyFilters(moved)
        rejectedAll = moved.isNotEmpty() && passing.isEmpty()
        val c = Estimator.combine(passing, useMajority)?.let { r ->
            r.copy(
                total = moved.size,
                inputs = r.inputs + failing,
                steps = r.steps.map { if (it.first == "Servers used") it.first to "${r.used} of ${moved.size}" else it } +
                    (if (failing.isEmpty()) emptyList() else listOf("Left out by the filters" to failing.size.toString())),
            )
        }
        combined = c
        // the offset above is "server minus phone clock now", so this is server time minus the elapsed clock
        combinedServerMinusBootNs = c?.let { it.offsetNs + nowWallNs - nowElapsedNs }
        if (displayIntervalMs <= 0 || shown == null) publish()
    }

    /**
     * Splits the answers into those that pass the filters and those that don't (with the reason, for the dialogs).
     * The distance rule only works once at least [MIN_FOR_DISTANCE] answers got through the error rule: with fewer,
     * "away from the median" means nothing (with one answer it is always 0).
     */
    private fun applyFilters(moved: List<NtpSample>): Pair<List<NtpSample>, List<CombinedInput>> {
        val maxError = filterMaxErrorMs
        val maxDistance = filterMaxDistanceMs
        if (maxError == null && maxDistance == null) return moved to emptyList()
        val errorOk = moved.filter { maxError == null || it.errorNs / 1e6 <= maxError }
        val distanceOn = maxDistance != null && errorOk.size >= MIN_FOR_DISTANCE
        val centreMs = if (filterAroundMedian) {
            val sorted = errorOk.map { -it.offsetNs / 1e6 }.sorted()
            if (sorted.isEmpty()) 0.0 else if (sorted.size % 2 == 1) sorted[sorted.size / 2] else (sorted[sorted.size / 2 - 1] + sorted[sorted.size / 2]) / 2
        } else {
            filterAroundMs
        }
        val centreName = if (filterAroundMedian) "the median of the answers" else String.format(java.util.Locale.ROOT, "%.1f ms", filterAroundMs)
        val pass = ArrayList<NtpSample>()
        val fail = ArrayList<CombinedInput>()
        for (s in moved) {
            val errorMs = s.errorNs / 1e6
            val deltaMs = -s.offsetNs / 1e6
            val reason = when {
                maxError != null && errorMs > maxError ->
                    String.format(java.util.Locale.ROOT, "its error of ± %.1f ms is above the limit of %.1f ms", errorMs, maxError)
                distanceOn && maxDistance != null && abs(deltaMs - centreMs) > maxDistance ->
                    String.format(java.util.Locale.ROOT, "its Δt is %.1f ms away from %s, the limit is %.1f ms", abs(deltaMs - centreMs), centreName, maxDistance)
                else -> null
            }
            if (reason == null) {
                pass.add(s)
            } else {
                fail.add(CombinedInput(s.host, s.offsetNs, s.errorNs, false, 0.0, reason))
            }
        }
        return pass to fail
    }

    /** One set of answers judged exactly as on the tab: moved to now, then the tab's filters, then the formula. */
    fun estimate(samples: List<NtpSample>): Combined? {
        val nowElapsedNs = SystemClock.elapsedRealtimeNanos()
        val nowWallNs = TimeSource.phoneWallNs()
        val moved = samples.map { s ->
            val ageNs = (nowElapsedNs - s.t1ElapsedNs).coerceAtLeast(0L)
            s.copy(offsetNs = s.serverMinusBootNs + nowElapsedNs - nowWallNs, errorNs = s.errorNs + ageNs / 20_000L)
        }
        return Estimator.combine(applyFilters(moved).first, useMajority)
    }

    private fun publish() {
        if (held) return // the film view is open: the numbers and the clock stay put until it closes
        val c = combined
        if (c == null) {
            if (rejectedAll) {
                // the filters left nothing: show that, not the number from before
                shown = null
                shownServerMinusBootNs = null
                shownAt = SystemClock.elapsedRealtime()
            }
            return
        }
        shown = c
        if (lastMoved.isNotEmpty()) {
            shownOldestAt = lastMoved.minOf { it.measuredAtElapsedMs }
            shownAnswerAt = lastMoved.maxOf { it.measuredAtElapsedMs }
        }
        shownServerMinusBootNs = combinedServerMinusBootNs
        shownAt = SystemClock.elapsedRealtime()
    }
}

/**
 * How the answers of many servers become one number.
 *
 * This is a first draft so the screen has something to show. The real formula is to be written and then
 * replaces [combine], nothing else depends on how it works.
 *
 * The draft: (1) keep the servers whose error intervals agree with the majority (Marzullo's algorithm,
 * the same idea NTP uses to throw out "falsetickers"), (2) average the rest, weighted by 1/error²,
 * (3) report an error that is at least as big as how much the kept servers disagree with each other,
 * because their errors aren't independent.
 */
object Estimator {
    /**
     * The "How it's calculated" dialog prints this, so when the formula changes, change the text with it.
     * The numbers in the dialog come from [Combined.inputs] and [Combined.steps], which [combine] fills in.
     */
    const val DESCRIPTION =
        "1. Every answer is moved to this moment, because the servers were asked at different times, and made a " +
            "little less certain for the time that has passed.\n" +
            "2. Servers whose error range doesn't contain the middle of the place where most ranges overlap are left out. " +
            "This needs 3 or more servers.\n" +
            "3. The rest are averaged. A server with a smaller error counts for more (weight = 1 / error²).\n" +
            "4. The error shown is the larger of two numbers: how sure the average is on paper, and how much the " +
            "servers that were kept disagree with each other (half the gap between the highest and the lowest). " +
            "At least 1 ms."

    fun combine(samples: List<NtpSample>, useMajority: Boolean = true): Combined? {
        if (samples.isEmpty()) return null
        val total = samples.size
        val kept = if (total >= 3 && useMajority) majority(samples) else samples

        var sumW = 0.0
        var sumWO = 0.0
        for (s in kept) {
            val e = max(s.errorNs, 500_000L) / 1e9 // seconds, never below 0.5 ms
            val w = 1.0 / (e * e)
            sumW += w
            sumWO += w * s.offsetNs / 1e9
        }
        val offset = sumWO / sumW
        val formal = sqrt(1.0 / sumW)
        val spread = (kept.maxOf { it.offsetNs } - kept.minOf { it.offsetNs }) / 2e9
        val error = max(max(formal, spread), 0.001)
        val inputs = samples.map { s ->
            val isKept = kept.any { it === s }
            val e = max(s.errorNs, 500_000L) / 1e9
            CombinedInput(s.host, s.offsetNs, s.errorNs, isKept, if (isKept) (1.0 / (e * e)) / sumW else 0.0)
        }
        val steps = listOf(
            "Servers used" to "${kept.size} of $total",
            "Sure on paper" to String.format(java.util.Locale.ROOT, "%.3f ms", formal * 1000),
            "Servers disagree by" to String.format(java.util.Locale.ROOT, "%.3f ms", spread * 1000),
        )
        return Combined((offset * 1e9).toLong(), (error * 1e9).toLong(), kept.size, total, inputs, steps)
    }

    /** The servers whose error interval contains the middle of the place where most intervals overlap. */
    private fun majority(samples: List<NtpSample>): List<NtpSample> {
        val events = ArrayList<Pair<Long, Int>>()
        for (s in samples) {
            val e = max(s.errorNs, 500_000L)
            events.add((s.offsetNs - e) to 1)
            events.add((s.offsetNs + e) to -1)
        }
        events.sortWith(compareBy({ it.first }, { -it.second })) // starts before ends at the same value
        var count = 0
        var best = 0
        var lo = 0L
        var hi = 0L
        for (k in 0 until events.size - 1) {
            count += events[k].second
            if (count > best) {
                best = count
                lo = events[k].first
                hi = events[k + 1].first
            }
        }
        if (best * 2 <= samples.size) return samples // no real agreement: keep everyone
        val mid = (lo + hi) / 2
        return samples.filter { kotlin.math.abs(it.offsetNs - mid) <= max(it.errorNs, 500_000L) }
    }
}

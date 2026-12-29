package io.github.octy1003.timekeeper

import android.content.Context
import android.content.SharedPreferences
import android.os.SystemClock
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import java.util.Locale
import kotlin.math.max
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Measures the phone's clock against an NTP server now and then, and keeps the latest result.
 *
 * Good manners are built in:
 * - never asks the same server more often than every [MIN_GAP_MS] (15 s), no matter what the UI asks for
 * - only runs while the app is on screen (MainActivity calls start/stop)
 * - backs off after failures, and stops completely when a server says DENY / RSTR
 */
object Calibrator {
    const val MIN_GAP_MS = 15_000L
    private const val MAX_BACKOFF_MS = 15 * 60_000L
    private const val NEVER = Long.MAX_VALUE
    private const val DEFAULT_SERVER = "ptbtime1.ptb.de"
    private const val DEFAULT_INTERVAL_SEC = 64
    /** how many of the latest answers of the current server are kept to pick the best one from */
    private const val KEEP_ANSWERS = 8

    private val BaseIntervalChoicesSec = listOf(30, 64, 300, 900, 3600)
    /** The 15 s option only shows up when it has been switched on in the settings. */
    val intervalChoicesSec: List<Int> get() = if (allowFast) listOf(15) + BaseIntervalChoicesSec else BaseIntervalChoicesSec

    // Everything below is Compose state, so screens update by themselves.
    var server by mutableStateOf(DEFAULT_SERVER)
        private set
    var intervalSec by mutableStateOf(DEFAULT_INTERVAL_SEC)
        private set
    var sample by mutableStateOf<NtpSample?>(null)
        private set
    var measuring by mutableStateOf(false)
        private set
    var problem by mutableStateOf<String?>(null)
        private set
    /** SystemClock.elapsedRealtime() of the next planned measurement, or 0 when nothing is planned. */
    var nextPollAt by mutableLongStateOf(0L)
        private set
    /** SystemClock.elapsedRealtime() of our last request to the current server, or 0 if there was none. */
    var lastAt by mutableLongStateOf(0L)
        private set
    /** True while the next measurement has been pulled forward and only waits for the 15 s rule. */
    var queued by mutableStateOf(false)
        private set
    /** "Paused": no automatic measuring at all. The interval stays as chosen; "measure now" still works once. */
    var autoPaused by mutableStateOf(false)
        private set
    var allowFast by mutableStateOf(false)
        private set
    /** false: only measures while the Calibrate tab is open */
    var askWhileAppOpen by mutableStateOf(true)
        private set
    private var appVisible = false
    private var screenOpen = false

    fun selectAskWhileAppOpen(value: Boolean) {
        askWhileAppOpen = value
        prefs?.edit()?.putBoolean("calAskWholeApp", value)?.apply()
        reconcile()
    }

    fun setAppVisible(value: Boolean) {
        appVisible = value
        reconcile()
    }

    fun setScreenOpen(value: Boolean) {
        screenOpen = value
        reconcile()
    }

    private fun reconcile() {
        if (appVisible && (screenOpen || askWhileAppOpen)) start() else stop()
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private val wake = Channel<Unit>(Channel.CONFLATED)
    private val lastRequestAt = HashMap<String, Long>() // host -> elapsedRealtime of our last request
    private val recent = ArrayList<NtpSample>() // the latest answers of the current server, newest last
    private var job: Job? = null
    private var failures = 0
    private var paused = false
    private var pollRequested = false
    private var held = false
    private var holdToken = 0
    private var prefs: SharedPreferences? = null

    fun init(context: Context) {
        if (prefs != null) return
        val p = context.applicationContext.getSharedPreferences("timekeeper", Context.MODE_PRIVATE)
        prefs = p
        NtpGate.init(context)
        NtpGate.onAnswer.add { wake.trySend(Unit) }
        askWhileAppOpen = p.getBoolean("calAskWholeApp", true)
        server = p.getString("server", DEFAULT_SERVER) ?: DEFAULT_SERVER
        intervalSec = p.getInt("intervalSec", DEFAULT_INTERVAL_SEC).coerceAtLeast(MIN_GAP_MS.toInt() / 1000)
        autoPaused = p.getBoolean("autoPaused", false)
        allowFast = p.getBoolean("allowFast", false)
        if (!allowFast && intervalSec < 30) intervalSec = 30
    }

    private fun start() {
        if (job?.isActive == true) return
        // opening the app measures right away, unless we asked this server less than 15 s ago
        if (!paused && !autoPaused && !NtpGate.isRefused(server) && NtpGate.lastAsked(server) == null) {
            // coming back to the tab doesn't measure again while the last answer is younger than the interval
            val age = recent.lastOrNull()?.let { SystemClock.elapsedRealtime() - it.measuredAtElapsedMs }
            if (age == null || age >= intervalSec * 1000L) pollRequested = true
        }
        job = scope.launch { pollLoop() }
    }

    private fun stop() {
        job?.cancel()
        job = null
    }

    /** Pauses all measuring (the film view uses this so Δt stays put). Releasing resumes the normal schedule. */
    fun hold(value: Boolean) {
        val token = ++holdToken
        if (value) {
            held = true
            wake.trySend(Unit)
        } else {
            // a short grace period, so turning the phone (which rebuilds the screen) can't let a measurement slip in
            scope.launch {
                delay(1500)
                if (token == holdToken) {
                    held = false
                    applyBest() // an answer that came in while the film view was open
                    wake.trySend(Unit)
                }
            }
        }
    }

    fun selectAllowFast(value: Boolean) {
        allowFast = value
        prefs?.edit()?.putBoolean("allowFast", value)?.apply()
        if (!value && intervalSec < 30) selectInterval(30)
    }

    fun selectAutoPaused(value: Boolean) {
        autoPaused = value
        prefs?.edit()?.putBoolean("autoPaused", value)?.apply()
        wake.trySend(Unit)
    }

    /** "Measure now". Still waits if this server was asked less than 15 s ago. */
    fun measureNow() {
        if (measuring) return
        paused = false
        NtpGate.forgive(server) // a tap after a refusal means: try again
        pollRequested = true
        wake.trySend(Unit)
    }

    fun selectServer(host: String) {
        if (host == server) return
        server = host
        sample = null
        recent.clear()
        problem = null
        paused = false
        failures = 0
        prefs?.edit()?.putString("server", host)?.apply()
        wake.trySend(Unit)
    }

    /** Returns false when the text doesn't look like a host name or address. */
    fun selectCustomServer(input: String): Boolean {
        val host = input.trim().lowercase(Locale.ROOT)
        if (!HostPattern.matches(host)) return false
        // the list of servers is shared with Timemaster, so a new one shows up there too
        Timemaster.ensureServer(host)
        selectServer(host)
        return true
    }

    fun selectInterval(sec: Int) {
        intervalSec = sec.coerceAtLeast((MIN_GAP_MS / 1000).toInt())
        prefs?.edit()?.putInt("intervalSec", intervalSec)?.apply()
        wake.trySend(Unit)
    }

    private val HostPattern = Regex("^[a-z0-9][a-z0-9.:-]{0,252}$")

    /** Time between automatic measurements: the chosen interval, doubled after each failure (max 4 doublings). */
    private fun spacingMs(): Long {
        // with no answer yet (opened offline, say) the first retries are quick, not twice a long interval
        val base = if (sample == null) MIN_GAP_MS else intervalSec * 1000L
        return (base shl failures.coerceAtMost(4)).coerceIn(MIN_GAP_MS, maxOf(base, MAX_BACKOFF_MS))
    }

    private suspend fun pollLoop() {
        try {
            while (true) {
                val host = server
                val now = SystemClock.elapsedRealtime()
                val last = lastRequestAt[host]
                val earliest = if (last == null) 0L else last + MIN_GAP_MS
                // a server we have no answer from yet is measured as soon as the 15 s rule allows
                val pulledForward = pollRequested || (!autoPaused && sample == null && failures == 0)
                // Timemaster has just asked this server: take its answer instead of asking again
                val lent = NtpGate.answer(host)
                if (lent != null && !held && !paused && !autoPaused &&
                    lent.measuredAtElapsedMs > (recent.lastOrNull()?.measuredAtElapsedMs ?: 0L)
                ) {
                    lastRequestAt[host] = lent.measuredAtElapsedMs
                    pollRequested = false
                    accept(lent)
                    continue
                }
                // refused while Timemaster was asking: stop here too
                if (!pollRequested && NtpGate.isRefused(host)) {
                    paused = true
                    problem = "$host refused us. Pick another server, or tap to try again"
                }
                val own = when {
                    held -> NEVER
                    (paused || autoPaused) && !pollRequested -> NEVER
                    pollRequested -> earliest
                    last == null -> 0L
                    pulledForward -> earliest
                    else -> last + spacingMs()
                }
                // whoever asked this server last (Calibrate or Timemaster), 15 s have to pass
                val shared = NtpGate.lastAsked(host)
                val due = if (own == NEVER || shared == null) own else maxOf(own, shared + MIN_GAP_MS)
                nextPollAt = if (due == NEVER) 0L else due
                lastAt = maxOf(last ?: 0L, shared ?: 0L)
                queued = due != NEVER && (pulledForward || due > own) && (last != null || shared != null) && due > now

                if (due == NEVER) {
                    wake.receive()
                    continue
                }
                val waitMs = due - now
                if (waitMs > 0) {
                    // sleep until it's time, but wake up early if the server, interval or "measure now" changes
                    val wokeEarly = withTimeoutOrNull(waitMs) { wake.receive() } != null
                    if (wokeEarly) continue
                    // Timemaster may have asked this server while we slept: work the time out again
                    val since = NtpGate.lastAsked(host)
                    if (since != null && since != shared) continue
                }
                pollRequested = false
                measure(host)
            }
        } finally {
            measuring = false
            nextPollAt = 0L
        }
    }

    /**
     * Sets the clocks from the most trustworthy of the latest answers, not simply the newest: one answer that came
     * over a bad connection (a long delay, so a big error) must not move every clock. An older answer is held
     * against its age: its error plus what the phone's clock may drift since (50 ppm = 1 ns per 20 000 ns).
     */
    private fun applyBest() {
        val nowNs = SystemClock.elapsedRealtimeNanos()
        val best = recent.minByOrNull { it.errorNs + (nowNs - it.t1ElapsedNs).coerceAtLeast(0L) / 20_000L } ?: return
        sample = best
        // every clock in the app now shows server time
        TimeSource.setServerMinusBootNs(best.serverMinusBootNs)
    }

    private fun accept(result: NtpSample) {
        failures = 0
        recent.add(result)
        while (recent.size > KEEP_ANSWERS) recent.removeAt(0)
        problem = null
        // While the film view is open the clocks stay as they are: the answer waits in the list.
        if (!held) applyBest()
    }

    private suspend fun measure(host: String) {
        measuring = true
        queued = false
        NtpGate.note(host)
        lastRequestAt[host] = SystemClock.elapsedRealtime()
        lastAt = lastRequestAt[host] ?: 0L
        try {
            val result = withContext(Dispatchers.IO) {
                NtpClient.query(host, nowElapsedMs = { SystemClock.elapsedRealtime() })
            }
            if (host == server) accept(result) else failures = 0
            NtpGate.answered(host, result)
        } catch (e: CancellationException) {
            throw e
        } catch (e: NtpException) {
            if (e.kiss == "DENY" || e.kiss == "RSTR") NtpGate.refuse(host)
            // the server was switched while we waited: the old one's failure says nothing about the new one
            if (host != server) return
            when (e.kiss) {
                "DENY", "RSTR" -> {
                    paused = true
                    problem = "$host refused us (${e.kiss}). Pick another server, or tap to try again"
                }
                "RATE" -> {
                    failures += 2
                    problem = "$host says slow down (RATE). Backing off"
                }
                else -> {
                    failures++
                    problem = "$host: ${e.message}"
                }
            }
        } catch (e: Exception) {
            if (host != server) return
            failures++
            problem = when (e) {
                is UnknownHostException -> "can't find $host (offline?)"
                is SocketTimeoutException -> "no answer from $host"
                else -> "${e.javaClass.simpleName}: ${e.message ?: "failed"}"
            }
        } finally {
            measuring = false
        }
    }
}

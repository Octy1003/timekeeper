package io.github.octy1003.timekeeper

import android.content.Context
import android.content.SharedPreferences
import android.os.SystemClock

/**
 * The one place that remembers which time server was asked when, for Calibrate and Timemaster together, so that
 * no server is asked twice within 15 s. It also remembers servers that refused us. Used on the main thread only.
 */
object NtpGate {
    const val MIN_GAP_MS = 15_000L

    private val asked = HashMap<String, Long>() // host -> SystemClock.elapsedRealtime() of the last request
    private val refused = HashSet<String>() // said DENY or RSTR; forgotten when the app restarts
    private var prefs: SharedPreferences? = null

    private val answers = HashMap<String, NtpSample>()

    /** Called when an answer comes in, so the other tab can take it. */
    val onAnswer = ArrayList<() -> Unit>()

    /** The answer to the last request to [host], while that request is younger than 15 s. */
    fun answer(host: String): NtpSample? = if (lastAsked(host) == null) null else answers[host]

    fun answered(host: String, sample: NtpSample) {
        // only for a server that is on the list already: it gets there before the request goes out
        if (host !in asked) return
        answers[host] = sample
        onAnswer.forEach { it() }
    }

    fun init(context: Context) {
        if (prefs != null) return
        val p = context.applicationContext.getSharedPreferences("timekeeper", Context.MODE_PRIVATE)
        prefs = p
        val now = SystemClock.elapsedRealtime()
        (p.getString("ntpAsked", "") ?: "").lines().forEach { line ->
            val parts = line.split('|')
            val at = parts.getOrNull(1)?.toLongOrNull()
            // a time in the future is from before the phone restarted (the clock starts again at 0)
            if (at != null && at <= now && now - at < MIN_GAP_MS) asked[parts[0]] = at
        }
    }

    /** When [host] was last asked, or null if not within the last 15 s. */
    fun lastAsked(host: String): Long? {
        val at = asked[host] ?: return null
        return if (SystemClock.elapsedRealtime() - at < MIN_GAP_MS) at else null
    }

    /** Call right before a request goes out. Entries older than 15 s are thrown away. */
    fun note(host: String) {
        val now = SystemClock.elapsedRealtime()
        asked.values.removeAll { now - it >= MIN_GAP_MS }
        answers.remove(host) // the old answer belongs to the old request
        answers.keys.retainAll(asked.keys)
        asked[host] = now
        // saved, so closing and reopening the app doesn't forget it
        prefs?.edit()?.putString("ntpAsked", asked.entries.joinToString("\n") { "${it.key}|${it.value}" })?.apply()
    }

    fun refuse(host: String) {
        refused.add(host)
    }

    fun forgive(host: String) {
        refused.remove(host)
    }

    fun isRefused(host: String): Boolean = host in refused
}

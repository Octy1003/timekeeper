package io.github.octy1003.timekeeper

import android.content.Context
import android.os.SystemClock
import android.provider.Settings

/** One start of the phone the app has seen. [count] is Android's number for it, -1 if the phone has none. */
data class Boot(val count: Int, val atMs: Long)

/**
 * Remembers when the phone was started. The app can only date the start it is running in, so restarts it never
 * saw are only known from the gaps in Android's count.
 */
object RebootLog {
    private const val SAME_BOOT_MS = 5 * 60_000L

    /** Newest first. */
    var boots: List<Boot> = emptyList()
        private set

    /** When the phone was last started, by the clock it shows now. */
    fun bootTimeMs(): Long = System.currentTimeMillis() - SystemClock.elapsedRealtime()

    fun init(context: Context) {
        val app = context.applicationContext
        val prefs = app.getSharedPreferences("timekeeper", Context.MODE_PRIVATE)
        val old = (prefs.getString("boots", "") ?: "").lines().mapNotNull { line ->
            val count = line.substringBefore('|').toIntOrNull()
            val at = line.substringAfter('|', "").toLongOrNull()
            if (count == null || at == null) null else Boot(count, at)
        }
        val count = Settings.Global.getInt(app.contentResolver, Settings.Global.BOOT_COUNT, -1)
        val now = bootTimeMs()
        val known = old.any { if (count >= 0) it.count == count else kotlin.math.abs(it.atMs - now) < SAME_BOOT_MS }
        boots = if (known) old else (listOf(Boot(count, now)) + old).take(200)
        if (!known) prefs.edit().putString("boots", boots.joinToString("\n") { "${it.count}|${it.atMs}" }).apply()
    }
}

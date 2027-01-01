package io.github.octy1003.timekeeper

import android.provider.Settings
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Speed
import androidx.compose.material.icons.filled.Dns
import android.app.AlarmManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.PowerManager
import android.os.SystemClock
import java.time.Instant
import java.util.Locale
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

const val ACTION_MEASURE = "io.github.octy1003.timekeeper.MEASURE"
const val ACTION_PAUSE = "io.github.octy1003.timekeeper.PAUSE"
const val EXTRA_KIND = "kind"

/** The two notifications that ask time servers on a schedule, also while the app is closed. */
enum class MeasureKind(val key: String, val title: String, val notificationId: Int) {
    Calibrate("cal", "Calibrate", 3),
    Timemaster("tm", "Timemaster", 4),
    Drift("drift", "Drift", 5),
}

object Measure {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private val running = HashMap<MeasureKind, Job>()

    private fun prefs(c: Context) = c.applicationContext.getSharedPreferences("timekeeper", Context.MODE_PRIVATE)
    private fun manager(c: Context) = c.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager

    /** Minutes between two measurements; 0 is off. */
    fun every(c: Context, k: MeasureKind): Int = prefs(c).getInt("notify_${k.key}_every", 0)

    /** Minutes after which the result goes away; 0 is never. */
    fun dismiss(c: Context, k: MeasureKind): Int = prefs(c).getInt("notify_${k.key}_dismiss", 0)

    fun setDismiss(c: Context, k: MeasureKind, minutes: Int) {
        prefs(c).edit().putInt("notify_${k.key}_dismiss", minutes).apply()
    }

    /** When a Timemaster run ends: a positive number of answers, or a negative number of seconds. */
    fun stopAfter(c: Context): Int = prefs(c).getInt("notify_tm_stop", 10)

    fun setStopAfter(c: Context, value: Int) {
        prefs(c).edit().putInt("notify_tm_stop", value).apply()
    }

    private fun paused(c: Context, k: MeasureKind) = prefs(c).getBoolean("notify_${k.key}_paused", false)

    /** What a scheduled reading of this phone is measured with. */
    fun driftSource(c: Context): DriftSource = DriftSource.fromKey(prefs(c).getString("notify_drift_source", "calibrate"))

    fun setDriftSource(c: Context, source: DriftSource) {
        prefs(c).edit().putString("notify_drift_source", source.key).apply()
    }

    fun anyOn(c: Context): Boolean = MeasureKind.entries.any { every(c, it) > 0 }

    fun setEvery(c: Context, k: MeasureKind, minutes: Int) {
        prefs(c).edit().putInt("notify_${k.key}_every", minutes).putBoolean("notify_${k.key}_paused", false)
            .putLong("notify_${k.key}_next", 0L).apply()
        if (minutes <= 0) {
            running.remove(k)?.cancel()
            alarms(c).cancel(alarm(c, k))
            manager(c).cancel(k.notificationId)
        }
        KeepRunning.apply(c)
    }

    private fun alarms(c: Context) = c.getSystemService(Context.ALARM_SERVICE) as AlarmManager

    private fun alarm(c: Context, k: MeasureKind): PendingIntent = PendingIntent.getBroadcast(
        c, k.notificationId,
        Intent(c, ReminderReceiver::class.java).setAction(ACTION_MEASURE).putExtra(EXTRA_KIND, k.key),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
    )

    /** Sets the alarms for what is on; called whenever the service starts. */
    fun scheduleAll(c: Context) {
        MeasureKind.entries.filter { every(c, it) > 0 && !paused(c, it) && running[it] == null }.forEach { k ->
            val next = maxOf(prefs(c).getLong("notify_${k.key}_next", 0L), System.currentTimeMillis() + 3_000L)
            alarms(c).setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, next, alarm(c, k))
        }
    }

    fun togglePause(c: Context, k: MeasureKind) {
        val now = !paused(c, k)
        prefs(c).edit().putBoolean("notify_${k.key}_paused", now).apply()
        if (now) {
            running.remove(k)?.cancel()
            alarms(c).cancel(alarm(c, k))
            show(c, k, "Paused", "Tap Resume to measure again")
        } else {
            run(c, k)
        }
    }

    /** One measurement, keeping the processor awake until it is done. */
    fun run(c: Context, k: MeasureKind) {
        val app = c.applicationContext
        if (every(app, k) <= 0 || running[k] != null) return
        ClockZone.init(app)
        Calibrator.init(app)
        Timemaster.init(app)
        DriftStore.init(app)
        val power = app.getSystemService(Context.POWER_SERVICE) as PowerManager
        val lock = power.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "timekeeper:${k.key}")
        lock.acquire(5 * 60_000L)
        running[k] = scope.launch {
            try {
                when (k) {
                    MeasureKind.Calibrate -> calibrate(app)
                    MeasureKind.Timemaster -> timemaster(app)
                    MeasureKind.Drift -> drift(app)
                }
            } finally {
                if (lock.isHeld) lock.release()
                running.remove(k)
                if (every(app, k) > 0 && !paused(app, k)) {
                    prefs(app).edit().putLong("notify_${k.key}_next", System.currentTimeMillis() + every(app, k) * 60_000L).apply()
                    scheduleAll(app)
                }
            }
        }
    }

    /** Asks one server, respecting the 15 s rule. Null if it didn't give a usable answer. */
    private suspend fun ask(host: String): NtpSample? {
        if (NtpGate.isRefused(host)) return null
        NtpGate.answer(host)?.let { return it }
        NtpGate.lastAsked(host)?.let { delay((it + NtpGate.MIN_GAP_MS - SystemClock.elapsedRealtime()).coerceAtLeast(0L)) }
        NtpGate.note(host)
        return try {
            val result = withContext(Dispatchers.IO) { NtpClient.query(host, nowElapsedMs = { SystemClock.elapsedRealtime() }) }
            if (result.stratum > Timemaster.MAX_STRATUM) {
                null
            } else {
                NtpGate.answered(host, result)
                result
            }
        } catch (e: NtpException) {
            if (e.kiss == "DENY" || e.kiss == "RSTR") NtpGate.refuse(host)
            null
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            null
        }
    }

    private suspend fun calibrate(c: Context, notify: Boolean = true): NtpSample? {
        val host = Calibrator.server
        val r = ask(host)
        if (!notify) return r
        if (r == null) {
            show(c, MeasureKind.Calibrate, "No answer", host)
        } else {
            show(c, MeasureKind.Calibrate, headline(r.offsetNs, r.errorNs), "$host (Str. ${r.stratum}) • ${delta(r.offsetNs)}")
        }
        return r
    }

    private suspend fun timemaster(c: Context, notify: Boolean = true): Combined? {
        val hosts = Timemaster.enabledServers.map { it.host }.filter { !NtpGate.isRefused(it) }
        val stop = stopAfter(c)
        val wanted = if (stop > 0) minOf(stop, hosts.size) else Int.MAX_VALUE
        val deadline = SystemClock.elapsedRealtime() + if (stop < 0) -stop * 1000L else 180_000L
        val answers = HashMap<String, NtpSample>()
        val asked = HashSet<String>()
        val gap = maxOf(250, Performance.current.capMs).toLong()
        kotlinx.coroutines.coroutineScope {
            val jobs = ArrayList<Job>()
            while (hosts.isNotEmpty() && answers.size < wanted && SystemClock.elapsedRealtime() < deadline) {
                // in list order; a timed run starts over once every server may be asked again
                val next = hosts.firstOrNull { it !in asked }
                    ?: if (stop < 0) hosts.firstOrNull { NtpGate.lastAsked(it) == null } else null
                if (next == null) {
                    if (stop > 0 && jobs.all { it.isCompleted }) break
                } else {
                    asked.add(next)
                    jobs.add(launch { ask(next)?.let { answers[next] = it } })
                }
                delay(gap)
            }
            jobs.forEach { it.join() }
        }
        val result = Estimator.combine(answers.values.toList())
        val second = "${hosts.size} servers (${answers.size} responses)"
        if (!notify) return result
        if (result == null) {
            show(c, MeasureKind.Timemaster, "No answer", second)
        } else {
            show(c, MeasureKind.Timemaster, headline(result.offsetNs, result.errorNs), "$second • ${delta(result.offsetNs)}")
        }
        return result
    }

    /** Measures this phone, saves the reading in its drift log and says so. */
    private suspend fun drift(c: Context) {
        val source = driftSource(c)
        val offset: Long
        val error: Long
        // the source's own notification is updated too, if that one is switched on
        if (source == DriftSource.Timemaster) {
            val r = timemaster(c, every(c, MeasureKind.Timemaster) > 0)
            if (r == null) return show(c, MeasureKind.Drift, "No answer", "Nothing was saved")
            offset = r.offsetNs
            error = r.errorNs
        } else {
            val r = calibrate(c, every(c, MeasureKind.Calibrate) > 0)
            if (r == null) return show(c, MeasureKind.Drift, "No answer", "Nothing was saved")
            offset = r.offsetNs
            error = r.errorNs
        }
        val phone = DriftStore.devices.firstOrNull { it.builtIn } ?: return
        val auto = Settings.Global.getInt(c.contentResolver, Settings.Global.AUTO_TIME, 0) == 1
        DriftStore.saveEntry(
            DriftEntry(
                id = 0L,
                deviceId = phone.id,
                atMs = System.currentTimeMillis() + offset / 1_000_000L,
                deltaMs = -offset / 1e6,
                errorMs = error / 1e6,
                source = source,
                calibrated = false,
                notes = "Saved automatically" + if (auto) " (automatic time was on)" else "",
            ),
        )
        val sorted = DriftStore.entries.filter { it.deviceId == phone.id && !it.ignored }.sortedBy { it.atMs }
        val rate = DriftMath.latestFit(sorted)?.let { String.format(Locale.ROOT, " • %+.0f ms/day", it.slopeMsPerDay) } ?: ""
        show(
            c, MeasureKind.Drift,
            String.format(Locale.ROOT, "(%+.3f ± %.3f) ms", -offset / 1e6, error / 1e6),
            "${source.label} (${label(every(c, MeasureKind.Drift))})$rate • ${sorted.size} points",
        )
    }

    /** The corrected time of the measurement and its error: 14:35:05 ± 12 ms */
    private fun headline(offsetNs: Long, errorNs: Long): String {
        val at = Instant.ofEpochMilli(System.currentTimeMillis() + offsetNs / 1_000_000L).atZone(ClockZone.zone())
        return String.format(Locale.ROOT, "%02d:%02d:%02d ± %.0f ms", at.hour, at.minute, at.second, errorNs / 1e6)
    }

    /** Phone minus server, like everywhere in the app. */
    private fun delta(offsetNs: Long): String = String.format(Locale.ROOT, "%+.0f ms", -offsetNs / 1e6)

    private fun button(c: Context, k: MeasureKind, action: String, label: String): Notification.Action {
        val intent = PendingIntent.getService(
            c, k.notificationId * 10 + if (action == ACTION_PAUSE) 1 else 0,
            Intent(c, KeepRunningService::class.java).setAction(action).putExtra(EXTRA_KIND, k.key),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        return Notification.Action.Builder(null, label, intent).build()
    }

    private fun show(c: Context, k: MeasureKind, first: String, second: String) {
        DriftStore.init(c.applicationContext)
        val isPaused = paused(c, k)
        manager(c).createNotificationChannel(NotificationChannel("measurements", "Measurements", NotificationManager.IMPORTANCE_LOW))
        val open = PendingIntent.getActivity(
            c, k.notificationId,
            Intent(c, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP),
            PendingIntent.FLAG_IMMUTABLE,
        )
        val builder = Notification.Builder(c, "measurements")
            .setSmallIcon(
                notificationIcon(
                    when (k) {
                        MeasureKind.Calibrate -> Icons.Filled.Speed
                        MeasureKind.Timemaster -> Icons.Filled.Dns
                        MeasureKind.Drift -> iconFor(DriftStore.devices.firstOrNull { it.builtIn }?.icon ?: "")
                    },
                ),
            )
            .setContentTitle(
                (if (k == MeasureKind.Drift) "Drift (${DriftStore.devices.firstOrNull { it.builtIn }?.name ?: "This device"}, " else "${k.title} (") +
                    "${if (isPaused) "paused" else label(every(c, k))})",
            )
            .setContentText(first)
            .setStyle(Notification.BigTextStyle().bigText("$first\n$second"))
            .setContentIntent(open)
            .setOnlyAlertOnce(true)
        if (!isPaused) builder.addAction(button(c, k, ACTION_MEASURE, if (k == MeasureKind.Timemaster) "New run" else "New measurement"))
        builder.addAction(button(c, k, ACTION_PAUSE, if (isPaused) "Resume" else "Pause"))
        // a paused one stays, or there would be nothing left to resume it with
        if (!isPaused && dismiss(c, k) > 0) builder.setTimeoutAfter(dismiss(c, k) * 60_000L)
        manager(c).notify(k.notificationId, builder.build())
    }

    fun label(minutes: Int): String = if (minutes < 60) "$minutes min" else "${minutes / 60} h"
}

package io.github.octy1003.timekeeper

import android.widget.RemoteViews
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Public
import android.app.AlarmManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.setValue
import java.time.Instant

private const val REMIND = "io.github.octy1003.timekeeper.REMIND"
private const val SNOOZE = "io.github.octy1003.timekeeper.SNOOZE"
private const val EXTRA_DEVICE = "driftDevice"
private const val TIMEZONES_ID = 2
private const val REMINDER_BASE = 1000
private const val SUMMARY_ID = 6

/** The settings of the notifications, and putting them on screen. */
object Notify {
    /** One group for everything but the background notice, so that each keeps its own icon on the left. */
    const val GROUP = "timekeeper"

    /** The header the group needs. Experiment: a phone may still draw a group of one like a lone notification. */
    fun group(c: Context) {
        channel(c, "group", "Group header", NotificationManager.IMPORTANCE_LOW)
        val summary = Notification.Builder(c, "group")
            .setSmallIcon(R.drawable.ic_launcher_monochrome)
            .setGroup(GROUP)
            .setGroupSummary(true)
            // only the notifications themselves may make a sound
            .setGroupAlertBehavior(Notification.GROUP_ALERT_CHILDREN)
            .setOnlyAlertOnce(true)
            .build()
        manager(c).notify(SUMMARY_ID, summary)
    }

    /** Takes the header down once nothing is left under it. */
    fun tidy(c: Context) {
        val ids = manager(c).activeNotifications.map { it.id }
        if (SUMMARY_ID in ids && ids.none { it in 2..5 || it >= REMINDER_BASE }) manager(c).cancel(SUMMARY_ID)
    }

    /** A timekeeper a reminder was tapped for; the screen opens it and sets this back to -1. */
    var openDevice by mutableLongStateOf(-1L)

    private fun prefs(c: Context) = c.applicationContext.getSharedPreferences("timekeeper", Context.MODE_PRIVATE)
    private fun manager(c: Context) = c.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager

    fun timezonesOn(c: Context): Boolean = prefs(c).getBoolean("notifyZones", false)

    fun setTimezonesOn(c: Context, on: Boolean) {
        prefs(c).edit().putBoolean("notifyZones", on).apply()
        KeepRunning.apply(c)
    }

    /** Zones the user left out of the notification; new ones show up by themselves. */
    fun hiddenZones(c: Context): Set<String> = prefs(c).getStringSet("notifyZonesHidden", null)?.toSet() ?: emptySet()

    fun setZoneShown(c: Context, id: String, shown: Boolean) {
        val hidden = if (shown) hiddenZones(c) - id else hiddenZones(c) + id
        prefs(c).edit().putStringSet("notifyZonesHidden", hidden).apply()
        KeepRunning.apply(c)
    }

    fun reminderHours(c: Context, id: Long): Int = prefs(c).getInt("remindEvery_$id", 0)

    fun setReminderHours(c: Context, id: Long, hours: Int) {
        // the count starts now; a reading older than the interval is reminded about right away
        prefs(c).edit().putInt("remindEvery_$id", hours).putLong("remindSnooze_$id", 0L).apply()
        if (prefs(c).getLong("remindPosted_$id", 0L) == 0L && DriftStore.entries.none { it.deviceId == id }) {
            prefs(c).edit().putLong("remindPosted_$id", System.currentTimeMillis()).apply()
        }
        schedule(c, id)
    }

    fun snoozeMinutes(c: Context): Int = prefs(c).getInt("remindSnoozeMin", 60)

    fun setSnoozeMinutes(c: Context, minutes: Int) {
        prefs(c).edit().putInt("remindSnoozeMin", minutes).apply()
    }

    private fun channel(c: Context, id: String, name: String, importance: Int) {
        manager(c).createNotificationChannel(NotificationChannel(id, name, importance))
    }

    private fun openApp(c: Context, device: Long): PendingIntent = PendingIntent.getActivity(
        c, (REMINDER_BASE + device).toInt(),
        Intent(c, MainActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP)
            .putExtra(EXTRA_DEVICE, device),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
    )

    fun takeIntent(intent: Intent?) {
        val device = intent?.getLongExtra(EXTRA_DEVICE, -1L) ?: -1L
        if (device >= 0L) openDevice = device
    }

    /** One line per zone: CET • UTC+1 • 14:35. [back] brings the notification back if it is swiped away. */
    fun showTimezones(c: Context, back: PendingIntent) {
        if (!timezonesOn(c)) {
            manager(c).cancel(TIMEZONES_ID)
            return
        }
        ZoneStore.init(c.applicationContext)
        val hidden = hiddenZones(c)
        val now: Instant = TimeSource.now()
        val rows = ZoneStore.zones.filter { it.zoneId.id !in hidden }.map { def ->
            val rules = def.zoneId.rules
            val summer = def.dstAbbr != null && rules.isDaylightSavings(now)
            val offset = if (def.dstAbbr == null) rules.getStandardOffset(now) else rules.getOffset(now)
            val local = now.atOffset(offset)
            val abbr = if (summer) def.dstAbbr else def.stdAbbr
            Triple(abbr.toString(), formatOffset(offset), "%02d:%02d".format(local.hour, local.minute))
        }
        // padded and in a monospace font, so the columns line up
        val abbrWidth = rows.maxOfOrNull { it.first.length } ?: 0
        val offsetWidth = rows.maxOfOrNull { it.second.length } ?: 0
        val lines = rows.map { "${it.first.padEnd(abbrWidth)} • ${it.second.padEnd(offsetWidth)} • ${it.third}" }
        fun view(text: String) = RemoteViews(c.packageName, R.layout.notification_zones).apply { setTextViewText(R.id.zones, text) }
        channel(c, "timezones", "Timezones", NotificationManager.IMPORTANCE_LOW)
        val notification = Notification.Builder(c, "timezones")
            .setSmallIcon(notificationIcon(Icons.Filled.Public))
            .setContentTitle("Timezones")
            .setContentText(lines.firstOrNull() ?: "No zones chosen")
            // closed it shows the first zone, opened all of them
            .setCustomContentView(view(lines.firstOrNull() ?: "No zones chosen"))
            .setCustomBigContentView(view(lines.joinToString("\n").ifEmpty { "No zones chosen" }))
            .setStyle(Notification.DecoratedCustomViewStyle())
            .setLargeIcon(largeNotificationIcon(Icons.Filled.Public))
            .setContentIntent(openApp(c, -1L))
            .setDeleteIntent(back)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setShowWhen(false)
            .setGroup(GROUP)
            .build()
        group(c)
        manager(c).notify(TIMEZONES_ID, notification)
    }

    private fun alarm(c: Context, action: String, id: Long): PendingIntent = PendingIntent.getBroadcast(
        c, (REMINDER_BASE + id).toInt(),
        Intent(c, ReminderReceiver::class.java).setAction(action).putExtra(EXTRA_DEVICE, id),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
    )

    /** Sets (or removes) the alarm for one timekeeper. */
    fun schedule(c: Context, id: Long) {
        val alarms = c.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        val intent = alarm(c, REMIND, id)
        val hours = reminderHours(c, id)
        val notificationId = (REMINDER_BASE + id).toInt()
        if (hours <= 0 || DriftStore.devices.none { it.id == id }) {
            alarms.cancel(intent)
            manager(c).cancel(notificationId)
            return
        }
        val measured = DriftStore.entries.filter { it.deviceId == id }.maxOfOrNull { it.atMs } ?: 0L
        val posted = prefs(c).getLong("remindPosted_$id", 0L)
        val snooze = prefs(c).getLong("remindSnooze_$id", 0L)
        if (measured > posted) manager(c).cancel(notificationId)
        val since = maxOf(measured, posted)
        val due = if (snooze > since) snooze else since + hours * 3_600_000L
        // inexact on purpose: exact alarms need a special permission, and a reminder can be a few minutes late
        alarms.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, maxOf(due, System.currentTimeMillis() + 3_000L), intent)
    }

    fun scheduleAll(c: Context) {
        DriftStore.devices.filter { !it.builtIn }.forEach { schedule(c, it.id) }
    }

    fun remind(c: Context, id: Long) {
        val device = DriftStore.devices.firstOrNull { it.id == id } ?: return
        val hours = reminderHours(c, id)
        if (hours <= 0) return
        val sorted = DriftStore.entries.filter { it.deviceId == id }.sortedBy { it.atMs }
        val fit = DriftMath.latestFit(sorted)
        val first = "Record new data!" + if (fit == null) "" else " • " + String.format(java.util.Locale.ROOT, "%+.0f ms/day", fit.slopeMsPerDay)
        val last = sorted.lastOrNull()
        val second = if (last == null) "Not measured yet" else "Last measured ${ageText(System.currentTimeMillis() - last.atMs)} ago"
        val every = if (hours < 24) "$hours h" else if (hours == 24) "1 day" else "${hours / 24} days"
        channel(c, "reminders", "Drift reminders", NotificationManager.IMPORTANCE_DEFAULT)
        val notification = Notification.Builder(c, "reminders")
            .setSmallIcon(notificationIcon(iconFor(device.icon)))
            .setLargeIcon(largeNotificationIcon(iconFor(device.icon)))
            .setContentTitle("Drift (${device.name}, $every)")
            .setContentText(first)
            .setStyle(Notification.BigTextStyle().bigText("$first\n$second"))
            .setContentIntent(openApp(c, id))
            .setAutoCancel(true)
            .setGroup(GROUP)
            .addAction(Notification.Action.Builder(null, "Record new data", openApp(c, id)).build())
            .addAction(Notification.Action.Builder(null, "Remind me later", alarm(c, SNOOZE, id)).build())
            .build()
        group(c)
        manager(c).notify((REMINDER_BASE + id).toInt(), notification)
        prefs(c).edit().putLong("remindPosted_$id", System.currentTimeMillis()).putLong("remindSnooze_$id", 0L).apply()
        schedule(c, id)
    }

    fun snooze(c: Context, id: Long) {
        prefs(c).edit().putLong("remindSnooze_$id", System.currentTimeMillis() + snoozeMinutes(c) * 60_000L).apply()
        manager(c).cancel((REMINDER_BASE + id).toInt())
        schedule(c, id)
    }
}

/** Reminder alarms, the "Remind me later" button, and setting everything up again after a restart or update. */
class ReminderReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action == ACTION_MEASURE) {
            // the service does the work, so it isn't cut off after a few seconds
            try {
                context.startForegroundService(
                    Intent(context, KeepRunningService::class.java).setAction(ACTION_MEASURE)
                        .putExtra(EXTRA_KIND, intent.getStringExtra(EXTRA_KIND)),
                )
            } catch (e: Exception) {
                // Android refused: opening the app sets the schedule going again
            }
            return
        }
        DriftStore.init(context.applicationContext)
        val id = intent.getLongExtra(EXTRA_DEVICE, -1L)
        when (intent.action) {
            REMIND -> Notify.remind(context, id)
            SNOOZE -> Notify.snooze(context, id)
            Intent.ACTION_BOOT_COMPLETED, Intent.ACTION_MY_PACKAGE_REPLACED -> {
                Notify.scheduleAll(context)
                KeepRunning.apply(context)
            }
        }
    }
}

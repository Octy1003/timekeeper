package io.github.octy1003.timekeeper

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.BroadcastReceiver
import android.content.IntentFilter
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder

/**
 * Keeps the app's process alive and says so in a notification. It does no work of its own yet: nothing is
 * measured in the background.
 */
class KeepRunningService : Service() {
    private companion object {
        const val CHANNEL = "background"
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val manager = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        manager.createNotificationChannel(NotificationChannel(CHANNEL, "Running in the background", NotificationManager.IMPORTANCE_LOW))
        val open = PendingIntent.getActivity(
            this, 0,
            Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_IMMUTABLE,
        )
        val notification = Notification.Builder(this, CHANNEL)
            .setSmallIcon(R.drawable.ic_launcher_monochrome)
            .setContentTitle("Timekeeper")
            .setContentText("Running in the background")
            .setContentIntent(open)
            .setDeleteIntent(back())
            .setOngoing(true)
            .build()
        if (Build.VERSION.SDK_INT >= 34) {
            startForeground(1, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
        } else {
            startForeground(1, notification)
        }
        Notify.showTimezones(this, back())
        if (!listening) {
            // a tick each minute while the screen is on, and once when it wakes: nobody sees it in between
            val filter = IntentFilter(Intent.ACTION_TIME_TICK)
            filter.addAction(Intent.ACTION_SCREEN_ON)
            filter.addAction(Intent.ACTION_TIME_CHANGED)
            filter.addAction(Intent.ACTION_TIMEZONE_CHANGED)
            registerReceiver(ticks, filter)
            listening = true
        }
        val kind = MeasureKind.entries.firstOrNull { it.key == intent?.getStringExtra(EXTRA_KIND) }
        if (kind != null && intent?.action == ACTION_MEASURE) Measure.run(this, kind, intent.getBooleanExtra("manual", false))
        if (kind != null && intent?.action == ACTION_PAUSE) Measure.togglePause(this, kind)
        Measure.scheduleAll(this)
        return START_STICKY
    }

    /** Starts the service again, which puts a swiped away notification back. */
    private fun back(): PendingIntent =
        PendingIntent.getService(this, 1, Intent(this, KeepRunningService::class.java), PendingIntent.FLAG_IMMUTABLE)

    private var listening = false
    private val ticks = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            Notify.showTimezones(this@KeepRunningService, back())
            Notify.tidy(this@KeepRunningService)
        }
    }

    override fun onDestroy() {
        if (listening) unregisterReceiver(ticks)
        (getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager).cancel(2)
        super.onDestroy()
    }
}

/** The switch for the notification, saved on the phone. */
object KeepRunning {
    private fun prefs(context: Context) = context.getSharedPreferences("timekeeper", Context.MODE_PRIVATE)

    fun isOn(context: Context): Boolean = prefs(context).getBoolean("keepRunning", false)

    fun set(context: Context, on: Boolean) {
        prefs(context).edit().putBoolean("keepRunning", on).apply()
        apply(context)
    }

    /** Starts or stops the service to match the switch. Call only while the app is on screen. */
    fun apply(context: Context) {
        val app = context.applicationContext
        val service = Intent(app, KeepRunningService::class.java)
        try {
            if (isOn(app) || Notify.timezonesOn(app) || Measure.anyOn(app)) app.startForegroundService(service) else app.stopService(service)
        } catch (e: Exception) {
            // the system said no; the next time the app is opened tries again
        }
    }
}

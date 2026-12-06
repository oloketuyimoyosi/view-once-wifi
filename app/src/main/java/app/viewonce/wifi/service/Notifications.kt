package app.viewonce.wifi.service

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.provider.Settings
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import app.viewonce.wifi.R
import app.viewonce.wifi.session.HostState
import app.viewonce.wifi.ui.MainActivity
import app.viewonce.wifi.ui.formatBytes
import app.viewonce.wifi.ui.formatClock

object Notifications {
    const val CHANNEL_SESSION = "session"
    const val CHANNEL_ALERTS = "alerts"
    const val ID_SESSION = 1
    const val ID_ALERT = 2
    const val ID_RESTORE = 3
    const val ID_SHIZUKU = 5
    const val EXTRA_OPEN_SETUP = "open_setup"

    fun createChannels(context: Context) {
        val nm = context.getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(
            NotificationChannel(CHANNEL_SESSION, "Active sharing session", NotificationManager.IMPORTANCE_LOW).apply {
                description = "Time left and quick controls while a temporary hotspot is live"
                setShowBadge(false)
            }
        )
        nm.createNotificationChannel(
            NotificationChannel(CHANNEL_ALERTS, "Alerts", NotificationManager.IMPORTANCE_HIGH).apply {
                description = "Data spikes and hotspot restore problems"
            }
        )
    }

    private fun openApp(context: Context): PendingIntent = PendingIntent.getActivity(
        context, 0,
        Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
    )

    private fun serviceAction(context: Context, action: String, code: Int): PendingIntent = PendingIntent.getService(
        context, code,
        Intent(context, SessionService::class.java).setAction(action),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
    )

    fun session(context: Context, state: HostState, now: Long = System.currentTimeMillis()): android.app.Notification {
        val b = NotificationCompat.Builder(context, CHANNEL_SESSION)
            .setSmallIcon(R.drawable.ic_notification)
            .setColor(0xFF0E7C66.toInt())
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setSilent(true)
            .setCategory(NotificationCompat.CATEGORY_SERVICE)
            .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
            .setContentIntent(openApp(context))

        when (state) {
            is HostState.Live -> {
                val s = state.session
                val left = s.timeLeftMs(now)
                val people = s.connectedCount
                val title = when {
                    state.isManual && !state.manualConfirmed -> "Set up your temporary hotspot"
                    s.waitingForGuests -> "Waiting for guests · ${s.temp.ssid}"
                    else -> "Sharing with $people ${if (people == 1) "person" else "people"}" +
                        (left?.let { " · ${formatClock(it)} left" } ?: "")
                }
                val data = if (s.dataBytesAvailable) "${formatBytes(s.usedBytes)} of ${formatBytes(s.poolBytes)} used*" else "Data use unavailable"
                b.setContentTitle(title)
                    .setContentText("$data · Network ${s.temp.ssid}")
                    .addAction(0, "End for everyone", serviceAction(context, SessionService.ACTION_END, 1))
                    .addAction(0, "+2 min", serviceAction(context, SessionService.ACTION_EXTEND, 2))
                if (left != null) {
                    val total = s.totalMs().coerceAtLeast(1)
                    b.setProgress(1000, ((left * 1000) / total).toInt().coerceIn(0, 1000), false)
                }
            }
            is HostState.Starting -> b.setContentTitle("${state.step}…")
                .setProgress(0, 0, true)
                .addAction(0, "Cancel", serviceAction(context, SessionService.ACTION_END, 1))
            is HostState.Restoring -> b.setContentTitle("Restoring your hotspot…").setProgress(0, 0, true)
            else -> b.setContentTitle("View-Once Wi-Fi")
        }
        return b.build()
    }

    /** Full control (built-in helper or Shizuku) stopped. [autoRestart]: we'll restart it ourselves as soon as any Wi-Fi is around. */
    @android.annotation.SuppressLint("MissingPermission")
    fun shizukuStopped(context: Context, autoRestart: Boolean) {
        // On some phones (e.g. Tecno/HiOS) switching USB debugging off stops adbd and, with it,
        // every process it started, our helper included. No app can prevent that without root,
        // so say what happened instead of a generic message.
        val usbDebuggingOff = runCatching {
            Settings.Global.getInt(context.contentResolver, Settings.Global.ADB_ENABLED, 1) == 0
        }.getOrDefault(false)
        val title = if (usbDebuggingOff) "USB debugging was turned off" else "Full control switched off"
        val text = when {
            usbDebuggingOff && autoRestart ->
                "This phone stops full control when USB debugging is off. Switch it back on before sharing; " +
                    "full control comes back by itself within a few seconds. Until then, sharing waits so your hotspot isn't touched."
            usbDebuggingOff ->
                "This phone stops full control when USB debugging is off. Switch it back on, then tap “Set up” in " +
                    "View-Once Wi-Fi. Until then, sharing waits so your hotspot isn't touched."
            autoRestart ->
                "No action needed: it restarts by itself the next time your phone joins any Wi-Fi " +
                    "(even a friend's hotspot for a few seconds). Until then, sharing waits so your hotspot isn't touched."
            else ->
                "Join any Wi-Fi for a moment (a friend's hotspot works) and tap here to restart it, " +
                    "or start it from a PC over USB. Until then, sharing waits so your hotspot isn't touched."
        }
        // USB debugging off: open Developer options (where its switch is); otherwise open setup.
        val target = if (usbDebuggingOff) {
            Intent(Settings.ACTION_APPLICATION_DEVELOPMENT_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        } else {
            Intent(context, MainActivity::class.java)
                .putExtra(EXTRA_OPEN_SETUP, true)
                .addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        }
        val open = PendingIntent.getActivity(
            context, 40, target,
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val n = NotificationCompat.Builder(context, CHANNEL_ALERTS)
            .setSmallIcon(R.drawable.ic_notification)
            .setColor(0xFFD88A00.toInt())
            .setContentTitle(title)
            .setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            .setOnlyAlertOnce(true)
            .setAutoCancel(true)
            .setContentIntent(open)
            .build()
        runCatching { NotificationManagerCompat.from(context).notify(ID_SHIZUKU, n) }
    }

    fun cancel(context: Context, id: Int) = runCatching { NotificationManagerCompat.from(context).cancel(id) }

    @android.annotation.SuppressLint("MissingPermission")
    fun alert(context: Context, id: Int, title: String, text: String) {
        val n = NotificationCompat.Builder(context, CHANNEL_ALERTS)
            .setSmallIcon(R.drawable.ic_notification)
            .setColor(0xFFC8372D.toInt())
            .setContentTitle(title)
            .setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setAutoCancel(true)
            .setContentIntent(openApp(context))
            .build()
        runCatching { NotificationManagerCompat.from(context).notify(id, n) }
    }
}

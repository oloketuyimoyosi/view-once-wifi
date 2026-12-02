package app.viewonce.wifi.service

import android.annotation.SuppressLint
import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Build
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import android.widget.RemoteViews
import app.viewonce.wifi.R
import app.viewonce.wifi.graph
import app.viewonce.wifi.session.RestoreResult
import app.viewonce.wifi.ui.MainActivity
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/** After a reboot mid-session: restore the config (don't switch the hotspot on). */
class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Intent.ACTION_BOOT_COMPLETED && intent.action != Intent.ACTION_LOCKED_BOOT_COMPLETED) return
        // Restart Shizuku in the background as soon as Wi-Fi is up (no pairing code needed after setup).
        val g0 = context.graph
        val pref = g0.settings.current.backendPreference
        if (g0.settings.current.onboardingDone && pref != "manual" && pref != "demo") {
            val auto = g0.settings.current.autoStartShizuku && g0.shizukuSetup.canAutoRestart
            if (auto) app.viewonce.wifi.setup.ShizukuStartJob.schedule(context)
            Notifications.shizukuStopped(context, autoRestart = auto)
        }
        val pending = goAsync()
        CoroutineScope(SupervisorJob() + Dispatchers.Default).launch {
            try {
                val g = context.graph
                if (!g.restoreManager.hasPendingRestore()) return@launch
                val r = withTimeoutOrNull(8_000) { g.restoreManager.restoreIfNeeded(restartHotspot = false) }
                if (r !is RestoreResult.Restored && r !is RestoreResult.AlreadyClean && r !is RestoreResult.RestoredNeedsToggle) {
                    Notifications.alert(
                        context, Notifications.ID_RESTORE,
                        "Finish restoring your hotspot",
                        "Your phone restarted during a sharing session. Open View-Once Wi-Fi to put your own hotspot name and password back before turning the hotspot on.",
                    )
                }
            } finally {
                pending.finish()
            }
        }
    }
}

const val EXTRA_QUICK_SHARE = "quick_share"

fun quickShareIntent(context: Context): Intent = Intent(context, MainActivity::class.java)
    .putExtra(EXTRA_QUICK_SHARE, true)
    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)

/** Quick Settings tile: one tap opens the app and starts sharing with the last preset. */
class ShareTileService : TileService() {
    override fun onStartListening() {
        qsTile?.apply {
            val busy = applicationContext.graph.controller.state.value.isBusy
            state = if (busy) Tile.STATE_ACTIVE else Tile.STATE_INACTIVE
            label = if (busy) "Sharing…" else "View-Once Wi-Fi"
            updateTile()
        }
    }

    @SuppressLint("StartActivityAndCollapseDeprecated")
    @Suppress("DEPRECATION")
    override fun onClick() {
        val intent = quickShareIntent(this)
        if (Build.VERSION.SDK_INT >= 34) {
            startActivityAndCollapse(
                PendingIntent.getActivity(this, 10, intent, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
            )
        } else {
            startActivityAndCollapse(intent)
        }
    }
}

/** Home-screen widget: a single big "Share Wi-Fi" button. */
class ShareWidgetProvider : AppWidgetProvider() {
    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) {
        val pi = PendingIntent.getActivity(
            context, 11, quickShareIntent(context),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val views = RemoteViews(context.packageName, R.layout.widget_share).apply {
            setOnClickPendingIntent(R.id.widget_root, pi)
        }
        ids.forEach { manager.updateAppWidget(it, views) }
    }
}

package app.viewonce.wifi.service

import android.app.NotificationManager
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import androidx.core.app.ServiceCompat
import app.viewonce.wifi.graph
import app.viewonce.wifi.hotspot.HotspotConfig
import app.viewonce.wifi.hotspot.Security
import app.viewonce.wifi.session.HostEvent
import app.viewonce.wifi.session.HostState
import app.viewonce.wifi.session.SessionPlan
import app.viewonce.wifi.ui.formatBytes
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

/**
 * Keeps the process alive while a temporary hotspot is live, owns the persistent notification and
 * routes its actions. The session engine itself lives in [app.viewonce.wifi.AppGraph].
 */
class SessionService : Service() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var observing = false

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val controller = graph.controller
        goForeground(controller.state.value)
        when (intent?.action) {
            ACTION_START -> planFrom(intent)?.let { controller.start(it, customTempFrom(intent)) }
            ACTION_END -> controller.endForEveryone()
            ACTION_EXTEND -> controller.extend()
            null -> controller.recover() // restarted by the system after being killed
        }
        observe()
        return START_STICKY
    }

    private fun goForeground(state: HostState) {
        val type = if (Build.VERSION.SDK_INT >= 34) ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE else 0
        ServiceCompat.startForeground(this, Notifications.ID_SESSION, Notifications.session(this, state), type)
    }

    private fun observe() {
        if (observing) return
        observing = true
        val controller = graph.controller
        scope.launch {
            var seenBusy = false
            controller.state.collect { state ->
                if (state.isBusy) {
                    seenBusy = true
                    getSystemService(NotificationManager::class.java)
                        .notify(Notifications.ID_SESSION, Notifications.session(this@SessionService, state))
                } else if (!seenBusy && state is HostState.Idle) {
                    // Started with nothing to do (e.g. a recover() with no pending session).
                    launch {
                        kotlinx.coroutines.delay(3_000)
                        if (!controller.state.value.isBusy) {
                            ServiceCompat.stopForeground(this@SessionService, ServiceCompat.STOP_FOREGROUND_REMOVE)
                            stopSelf()
                        }
                    }
                } else {
                    when (state) {
                        is HostState.Done -> if (state.manualRestore != null) Notifications.alert(
                            this@SessionService, Notifications.ID_RESTORE,
                            "Switch your hotspot back",
                            "Sharing ended. Put your hotspot back to \"${state.manualRestore.ssid}\" — tap for the details.",
                        )
                        is HostState.RestoreFailed -> Notifications.alert(
                            this@SessionService, Notifications.ID_RESTORE,
                            "Couldn't restore your hotspot",
                            "Tap to try again or follow the manual steps. (${state.error})",
                        )
                        else -> Unit
                    }
                    ServiceCompat.stopForeground(this@SessionService, ServiceCompat.STOP_FOREGROUND_REMOVE)
                    stopSelf()
                }
            }
        }
        scope.launch {
            controller.events.collect { e ->
                if (e is HostEvent.Spike) Notifications.alert(
                    this@SessionService, Notifications.ID_ALERT,
                    "Heavy data use",
                    "Guests used ${formatBytes(e.bytesInWindow)} in the last 10 seconds. Open the app to end the session.",
                )
            }
        }
    }

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }

    companion object {
        const val ACTION_START = "app.viewonce.wifi.START"
        const val ACTION_END = "app.viewonce.wifi.END"
        const val ACTION_EXTEND = "app.viewonce.wifi.EXTEND"

        fun startIntent(context: Context, plan: SessionPlan, tempSsid: String? = null, tempPass: String? = null) =
            Intent(context, SessionService::class.java)
            .setAction(ACTION_START)
            .putExtra("tempSsid", tempSsid)
            .putExtra("tempPass", tempPass)
            .putExtra("preset", plan.presetId)
            .putExtra("minutes", plan.minutesPerGuest)
            .putExtra("mb", plan.mbPerGuest)
            .putExtra("guests", plan.guestLimit)

        private fun customTempFrom(i: Intent): HotspotConfig? {
            val ssid = i.getStringExtra("tempSsid")?.takeIf { it.isNotBlank() } ?: return null
            val pass = i.getStringExtra("tempPass")?.takeIf { it.length in 8..63 } ?: return null
            return HotspotConfig(ssid.trim(), pass, Security.WPA2)
        }

        private fun planFrom(i: Intent): SessionPlan? = runCatching {
            SessionPlan(
                presetId = i.getStringExtra("preset") ?: "data",
                minutesPerGuest = i.getIntExtra("minutes", 5),
                mbPerGuest = i.getIntExtra("mb", 30),
                guestLimit = i.getIntExtra("guests", 1),
            )
        }.getOrNull()
    }
}

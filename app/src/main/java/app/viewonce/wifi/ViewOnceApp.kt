package app.viewonce.wifi

import app.viewonce.wifi.sound.SoundPlayer
import app.viewonce.wifi.sound.SoundDirector
import app.viewonce.wifi.analytics.MavulyAnalytics
import app.viewonce.wifi.setup.ShizukuStartJob
import app.viewonce.wifi.hotspot.ManualBackend
import app.viewonce.wifi.hotspot.FakeBackend
import kotlinx.coroutines.launch
import android.app.Application
import android.os.SystemClock
import app.viewonce.wifi.hotspot.BackendRegistry
import app.viewonce.wifi.hotspot.shizuku.ShizukuBackend
import app.viewonce.wifi.service.Notifications
import app.viewonce.wifi.setup.ShizukuAutoSetup
import app.viewonce.wifi.session.RestoreManager
import app.viewonce.wifi.session.SessionController
import app.viewonce.wifi.storage.SecureSessionStore
import app.viewonce.wifi.storage.SettingsRepository
import app.viewonce.wifi.storage.NicknameStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import rikka.shizuku.Shizuku
import app.viewonce.wifi.engine.Engine

/** Manual DI: one graph for the whole process. */
class AppGraph(app: Application) {
    val appScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    val settings = SettingsRepository(app)
    val store = SecureSessionStore(app)
    val nicknames = NicknameStore(app)
    val registry = BackendRegistry(ShizukuBackend(app))
    val restoreManager = RestoreManager(store, registry::byId)
    val shizukuSetup = ShizukuAutoSetup(app, appScope)
    val sounds = SoundPlayer(app) { settings.current.sounds }
    val controller = SessionController(
        scope = appScope,
        store = store,
        restoreManager = restoreManager,
        selectBackend = { registry.select(settings.current.backendPreference) },
        rules = { settings.current.rules() },
        ssidPrefix = { settings.current.ssidPrefix },
        turnOffHotspotOnEnd = { settings.current.turnOffHotspotOnEnd },
        guestBand24 = { settings.current.guestBand24 },
    )
}

class ViewOnceApp : Application() {
    lateinit var graph: AppGraph
        private set

    override fun onCreate() {
        super.onCreate()
        // Conscrypt provides the TLS 1.3 keying-material export that Wireless-debugging pairing needs.
        runCatching { java.security.Security.insertProviderAt(org.conscrypt.Conscrypt.newProvider(), 1) }
        DiagLog.init(this)
        graph = AppGraph(this)
        Notifications.createChannels(this)
        SoundDirector(graph.appScope, graph.controller, graph.sounds).start()
        // Mavuly Hackathon app tracking: session-start on open + heartbeat while open.
        MavulyAnalytics(this, graph.appScope).install()

        // Crash-safe restore: any unfinished session is put back as soon as we can.
        val freshBoot = SystemClock.elapsedRealtime() < 5 * 60_000L
        graph.controller.recover(restartHotspot = !freshBoot)
        // Shizuku may come up later (it needs restarting after every reboot).
        runCatching {
            Shizuku.addBinderReceivedListenerSticky {
                graph.controller.recover(restartHotspot = SystemClock.elapsedRealtime() >= 5 * 60_000L)
                onShizukuBack()
            }
            Shizuku.addBinderDeadListener { if (!Engine.isReady()) onShizukuStopped() }
        }
        // The built-in engine hands us its binder within ~2 s of our process starting.
        Engine.addReadyListener {
            graph.controller.recover(restartHotspot = SystemClock.elapsedRealtime() >= 5 * 60_000L)
            onShizukuBack()
        }
        Engine.addDeadListener { if (!graph.shizukuSetup.fullControlReady()) onShizukuStopped() }
        // Started with neither (e.g. after a reboot)? Arrange the Wi-Fi auto-restart.
        graph.appScope.launch {
            kotlinx.coroutines.delay(6_000)
            if (!graph.shizukuSetup.fullControlReady()) onShizukuStopped(alert = false)
        }
    }

    private fun wantsShizuku(): Boolean {
        val pref = graph.settings.current.backendPreference
        return graph.settings.current.onboardingDone && pref != ManualBackend.ID && pref != FakeBackend.ID
    }

    /** Shizuku died (reboot pending, killed, or debugging turned off). */
    private fun onShizukuStopped(alert: Boolean = true) {
        if (!wantsShizuku()) return
        val setup = graph.shizukuSetup
        val auto = graph.settings.current.autoStartShizuku && setup.canAutoRestart
        if (auto) ShizukuStartJob.schedule(this)
        if (alert) Notifications.shizukuStopped(this, autoRestart = auto)
    }

    private fun onShizukuBack() {
        Notifications.cancel(this, Notifications.ID_SHIZUKU)
        ShizukuStartJob.cancel(this)
        // Make sure future restarts can switch Wireless debugging on by themselves.
        if (!graph.shizukuSetup.canWriteSecureSettings()) {
            graph.appScope.launch {
                runCatching { graph.registry.shizuku.grantSelf(android.Manifest.permission.WRITE_SECURE_SETTINGS) }
            }
        }
    }
}

val android.content.Context.graph: AppGraph get() = (applicationContext as ViewOnceApp).graph

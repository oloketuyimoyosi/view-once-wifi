package app.viewonce.wifi.setup

import android.Manifest
import android.annotation.SuppressLint
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.Build
import android.provider.Settings
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.app.RemoteInput
import app.viewonce.wifi.R
import app.viewonce.wifi.graph
import app.viewonce.wifi.service.Notifications
import app.viewonce.wifi.ui.SystemIntents
import io.github.muntashirakon.adb.AdbPairingRequiredException
import io.github.muntashirakon.adb.android.AdbMdns
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import rikka.shizuku.Shizuku
import app.viewonce.wifi.DiagLog
import app.viewonce.wifi.engine.Engine
import app.viewonce.wifi.engine.EngineStarter

sealed interface SetupState {
    data object Idle : SetupState
    data class Working(val step: String) : SetupState
    data object NeedsDeveloperOptions : SetupState
    data object NeedsShizukuApp : SetupState
    data object NeedsWifi : SetupState
    /** Already paired, but Wireless debugging isn't answering (it switches off whenever Wi-Fi drops). No new code needed. */
    data object NeedsWirelessDebugging : SetupState
    /** One-time pairing. [portFound]: the "Pair with code" dialog is open and was found. */
    data class WaitingForPairingCode(val portFound: Boolean, val error: String? = null) : SetupState
    /** Shizuku is running but hasn't let us in yet (HyperOS often hides its "Allow" pop-up). */
    data class NeedsShizukuPermission(val xiaomi: Boolean) : SetupState
    data class Done(val message: String) : SetupState
    data class Failed(val message: String) : SetupState
}

/**
 * One-tap setup of full control. Pairs this app with the phone's own Wireless debugging (once),
 * connects, grants itself WRITE_SECURE_SETTINGS so later it can switch Wireless debugging on by
 * itself, and starts the built-in engine (no Shizuku needed). After that, restarting it (e.g. after
 * a reboot) needs no code. If the engine can't start and Shizuku is installed, Shizuku is used.
 */
class ShizukuAutoSetup(private val context: Context, private val scope: CoroutineScope) {
    private val _state = MutableStateFlow<SetupState>(SetupState.Idle)
    val state: StateFlow<SetupState> = _state.asStateFlow()

    private var job: Job? = null
    private var mdns: AdbMdns? = null
    @Volatile private var pairingPort = -1
    @Volatile private var pairAgainRequested = false
    private val codes = Channel<String>(Channel.CONFLATED)

    val isRunning get() = job?.isActive == true

    fun start() {
        if (isRunning) return
        job = scope.launch(Dispatchers.IO) {
            try {
                run()
            } catch (c: CancellationException) {
                throw c
            } catch (t: Throwable) {
                Log.w(TAG, "setup failed", t)
                _state.value = SetupState.Failed(friendly(t))
            } finally {
                stopMdns()
                PairingNotification.cancel(context)
            }
        }
    }

    fun cancel() {
        job?.cancel()
        _state.value = SetupState.Idle
    }

    fun reset() { if (!isRunning) _state.value = SetupState.Idle }

    /** The user wants to pair again with a new code (e.g. they removed us from "Paired devices"). */
    fun pairAgain() { pairAgainRequested = true }

    fun submitCode(raw: String) {
        val code = raw.filter { it.isDigit() }
        if (code.length == 6) codes.trySend(code)
        else _state.value = SetupState.WaitingForPairingCode(pairingPort > 0, "The pairing code has 6 digits.")
    }

    /** Silent restart used after reboot / Wi-Fi back (no UI): only works once paired and on Wi-Fi. */
    suspend fun quietRestart(): Boolean = runCatching {
        if (fullControlReady()) return true
        if (!isPaired) return false
        if (!devOptionsOn() || !wifiConnected()) return false
        enableWirelessDebuggingIfAllowed()
        val m = AdbManager.get(context)
        if (!tryConnect(m, 20_000)) {
            // The switch may read "on" while its service is stopped: restart it once and retry.
            restartWirelessDebugging()
            if (!tryConnect(m, 20_000)) return false
        }
        startEngineOver(m)
        if (Engine.awaitReady(ENGINE_WAIT_MS)) return true
        // Fall back to Shizuku only for people who use it and had already allowed us.
        if (shizukuInstalled()) {
            startShizukuOver(m)
            waitForShizuku() && Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED
        } else false
    }.onFailure { Log.w(TAG, "quiet restart failed", it) }.getOrDefault(false)

    /** The built-in engine is up, or Shizuku is running and has let us in. */
    fun fullControlReady(): Boolean = Engine.isReady() ||
        (shizukuReady() && runCatching { Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED }.getOrDefault(false))

    private suspend fun run() {
        _state.value = SetupState.Working("Checking your phone")
        if (fullControlReady()) {
            grantSelfSecureSettingsViaShizuku()
            if (!Engine.isReady()) moveFromShizukuToEngine()
            _state.value = SetupState.Done("Full control is already on. You're ready to share.")
            return
        }
        if (!devOptionsOn()) { _state.value = SetupState.NeedsDeveloperOptions; return }
        if (!wifiConnected()) { _state.value = SetupState.NeedsWifi; return }

        enableWirelessDebuggingIfAllowed()
        val m = AdbManager.get(context)
        _state.value = SetupState.Working("Connecting to Wireless debugging")
        // Already paired? Then a failed connection means Wireless debugging is off (or still
        // starting), not that pairing is gone: wait for it rather than asking for a new code.
        val connected = tryConnect(m, 8_000) || (isPaired && waitForWirelessDebugging(m))
        if (!connected) {
            pairOnce(m)
            _state.value = SetupState.Working("Connecting to Wireless debugging")
            if (!tryConnect(m, 20_000)) {
                error("Paired! But Wireless debugging didn't accept the connection. Make sure it's still on, then tap Try again.")
            }
        }
        _state.value = SetupState.Working("Starting the View-Once helper")
        val restricted = prepareOverAdb(m)
        if (!m.isConnected && !tryConnect(m, 15_000)) {
            error("Wireless debugging stopped answering. Switch it off and on again, then tap Try again.")
        }
        startEngineOver(m)
        _state.value = SetupState.Working("Waiting for the helper")
        if (Engine.awaitReady(ENGINE_WAIT_MS)) {
            DiagLog.log("Setup", "built-in engine started (uid ${Engine.remoteUid})")
            _state.value = SetupState.Done(
                if (restricted && isXiaomi()) XIAOMI_RESTRICTED_DONE
                else "All set! View-Once Wi-Fi now has full control of your hotspot. No other app needed.",
            )
            return
        }
        DiagLog.log("Setup", "built-in engine didn't report back")
        if (!shizukuInstalled()) {
            error("The helper didn't start. Make sure Wireless debugging is still on, then tap Try again.")
        }
        // Last resort for people who have Shizuku: the old route.
        if (!shizukuReady()) {
            _state.value = SetupState.Working("Starting Shizuku")
            allowShizukuPopups(m)
            startShizukuOver(m)
            _state.value = SetupState.Working("Waiting for Shizuku")
            if (!waitForShizuku()) error("The helper didn't start. Make sure Wireless debugging is still on, then tap Try again.")
        }
        if (Shizuku.checkSelfPermission() != PackageManager.PERMISSION_GRANTED) {
            // Shizuku was already running: if we're paired, still lift the pop-up block over ADB.
            if (isPaired && devOptionsOn()) runCatching {
                enableWirelessDebuggingIfAllowed()
                val m = AdbManager.get(context)
                if (tryConnect(m, 6_000)) allowShizukuPopups(m)
            }
            _state.value = SetupState.Working("Asking Shizuku for access. Tap Allow")
            askShizuku()
            var granted = withTimeoutOrNull(12_000) {
                while (Shizuku.checkSelfPermission() != PackageManager.PERMISSION_GRANTED) delay(400)
                true
            } ?: false
            if (!granted) {
                // No pop-up appeared (HyperOS/MIUI blocks it). Show the two-tap way and keep
                // watching, so setup carries on by itself the moment access is given.
                _state.value = SetupState.NeedsShizukuPermission(isXiaomi())
                granted = withTimeoutOrNull(15 * 60_000L) {
                    while (Shizuku.checkSelfPermission() != PackageManager.PERMISSION_GRANTED) delay(700)
                    true
                } ?: false
                if (!granted) error("Shizuku is running, but View-Once Wi-Fi wasn't allowed yet. Open Shizuku → Authorized applications and switch View-Once Wi-Fi on.")
                _state.value = SetupState.Working("Access allowed")
            }
        }
        grantSelfSecureSettingsViaShizuku()
        _state.value = SetupState.Done("All set! View-Once Wi-Fi has full control (through Shizuku).")
    }

    /**
     * Shizuku is running with access, but our own engine isn't: start the engine through Shizuku
     * (it runs as shell too), so we stop depending on Shizuku, which dies when Wi-Fi goes off on
     * some phones. Best effort: if it fails, Shizuku keeps working as before.
     */
    private suspend fun moveFromShizukuToEngine() {
        if (!shizukuReady()) return
        _state.value = SetupState.Working("Starting the View-Once helper")
        val out = app.viewonce.wifi.hotspot.shizuku.ShizukuChannel.exec(EngineStarter.command(context))
        val ok = Engine.awaitReady(10_000)
        DiagLog.log("Setup", if (ok) "engine started through Shizuku" else "engine via Shizuku didn't report back: ${out.take(120)}")
        if (ok) EngineStarter.writePcScript(context)
    }

    /**
     * Grants what later restarts and data metering need. Returns true if the phone refused to let
     * the shell grant permissions: on Xiaomi that means "USB debugging (Security settings)" is off.
     */
    private fun prepareOverAdb(m: AdbManager): Boolean {
        val pkg = context.packageName
        val grant = runCatching { m.shell("pm grant $pkg ${Manifest.permission.WRITE_SECURE_SETTINGS} 2>&1") }.getOrDefault("")
        val refused = grant.contains("Exception") || grant.contains("not allowed", ignoreCase = true)
        if (refused) DiagLog.log("Setup", "shell can't grant permissions (adb restricted): ${grant.lineSequence().firstOrNull()?.take(120)}")
        listOf(
            "appops set $pkg WRITE_SETTINGS allow",
            "cmd deviceidle whitelist +$pkg",
        ).forEach { cmd -> runCatching { m.shell(cmd) } }
        return refused && !canWriteSecureSettings()
    }

    /** Starts the built-in engine over the ADB connection (detached, survives this connection). */
    private fun startEngineOver(m: AdbManager) {
        // The command backgrounds the engine and returns at once; a missing answer isn't fatal
        // (we wait for the engine's binder next), so don't drop the connection over it.
        val out = runCatching { m.shell(EngineStarter.command(context), timeoutMs = 10_000, dropOnTimeout = false) }
            .onFailure { Log.w(TAG, "engine start command failed", it) }.getOrDefault("")
        if (out.isNotBlank()) DiagLog.log("Setup", "engine start: ${out.take(160)}")
        EngineStarter.writePcScript(context)
    }

    /**
     * We're paired, but Wireless debugging didn't answer. Waits (up to 15 min) for the user to
     * switch it on, retrying every few seconds. Returns true once connected, false if a new
     * pairing is needed (the user asked for it, or the phone no longer trusts our key).
     */
    private suspend fun waitForWirelessDebugging(m: AdbManager): Boolean {
        pairAgainRequested = false
        DiagLog.log("Setup", "paired, but Wireless debugging didn't answer; waiting for it (no new code)")
        _state.value = SetupState.NeedsWirelessDebugging
        // The switch can read "on" while its service is stopped (e.g. after USB debugging was
        // turned off): switching it off and on again starts it.
        restartWirelessDebugging()
        val deadline = System.currentTimeMillis() + 15 * 60_000L
        while (System.currentTimeMillis() < deadline) {
            if (pairAgainRequested || !isPaired) {
                DiagLog.log("Setup", if (pairAgainRequested) "user chose to pair again" else "phone no longer trusts our key; pairing again")
                return false
            }
            enableWirelessDebuggingIfAllowed()
            if (wifiConnected() && tryConnect(m, 5_000)) return true
            delay(2_000)
        }
        error("Wireless debugging is still off. Switch it on in Developer options, then tap Try again.")
    }

    private suspend fun pairOnce(m: AdbManager) {
        startMdns()
        _state.value = SetupState.WaitingForPairingCode(pairingPort > 0)
        PairingNotification.show(context, "In Wireless debugging, tap “Pair device with pairing code”, then type the 6 digits here.")
        while (true) {
            val code = codes.receive()
            _state.value = SetupState.Working("Pairing")
            val port = withTimeoutOrNull(15_000) {
                while (pairingPort <= 0) delay(300)
                pairingPort
            }
            if (port == null) {
                _state.value = SetupState.WaitingForPairingCode(false, "Couldn't find the pairing window. Keep the “Pair device with pairing code” dialog open and enter the code again.")
                PairingNotification.show(context, "Keep the pairing dialog open, then enter the code again.")
                continue
            }
            val ok = runCatching { m.pair(port, code) }
                .onFailure { Log.w(TAG, "pair failed", it) }
                .getOrDefault(false)
            if (ok) {
                prefs.edit().putBoolean("paired", true).apply()
                PairingNotification.cancel(context)
                return
            }
            _state.value = SetupState.WaitingForPairingCode(true, "That code didn't work. Check the 6 digits (a new code appears each time the dialog opens).")
            PairingNotification.show(context, "That code didn't work. Try again.")
        }
    }

    private val prefs = context.getSharedPreferences("shizuku_setup", Context.MODE_PRIVATE)

    /** True once this app has paired with Wireless debugging (so restarts need no code). */
    val isPaired: Boolean get() = prefs.getBoolean("paired", false)

    /** Can we bring Shizuku back with no user input once Wi-Fi is around? */
    val canAutoRestart: Boolean get() = isPaired && canWriteSecureSettings()

    private fun tryConnect(m: AdbManager, timeoutMs: Long): Boolean {
        // A connection can look open but be dead (it then swallows commands forever): check it.
        try {
            if (m.isConnected && !m.isAlive()) {
                DiagLog.log("Setup", "ADB connection was stale; reconnecting")
                runCatching { m.disconnect() }
            }
            if (m.isConnected) return markPaired()
        } catch (t: Throwable) {
            Log.i(TAG, "connection check failed: ${t.message}")
        }
        val viaMdns = try {
            m.connectTls(context, timeoutMs)
        } catch (e: AdbPairingRequiredException) {
            // Wireless debugging answered but refused our key (we were removed from "Paired devices").
            runCatching { m.disconnect() }
            prefs.edit().putBoolean("paired", false).apply()
            return false
        } catch (t: Throwable) {
            Log.i(TAG, "connect failed: ${t.message}")
            false
        }
        if (viaMdns) return markPaired()
        // Some phones (e.g. HyperOS 2) never announce Wireless debugging's port over mDNS.
        // Once paired, find the port ourselves by scanning our own phone's local ports.
        if (!isPaired) return false
        return connectByPortScan(m) && markPaired()
    }

    private fun markPaired(): Boolean {
        if (!isPaired) prefs.edit().putBoolean("paired", true).apply()
        return true
    }

    /**
     * Finds Wireless debugging's TLS port on 127.0.0.1 and connects to it. Phones can have dozens
     * of open local ports, so each is first asked a quick ADB "hello" and only ports that answer
     * like adbd are tried (a full connection attempt on a wrong port can hang for seconds).
     */
    private fun connectByPortScan(m: AdbManager): Boolean {
        val last = prefs.getInt(KEY_ADB_PORT, -1)
        val lastAnswers = last > 0 && AdbProbe.looksLikeAdbd(LOCALHOST, last)
        if (lastAnswers && connectToPort(m, last)) return true
        if (!isPaired) return false // the last port refused our key: pairing needed
        val open = openLocalPorts().filter { it != last || !lastAnswers }
        val adb = AdbProbe.filterAdbd(LOCALHOST, open)
        DiagLog.log("Setup", "mDNS gave no port; local scan found ${open.size} open, ${adb.size} answer like Wireless debugging: ${adb.take(6)}")
        for (port in adb.take(MAX_PORTS_TO_TRY)) {
            if (connectToPort(m, port)) return true
            if (!isPaired) return false
        }
        return false
    }

    /** Connects to adbd on [port]. On "pairing required" marks us unpaired and returns false. */
    private fun connectToPort(m: AdbManager, port: Int): Boolean {
        try {
            if (m.connect(LOCALHOST, port)) {
                prefs.edit().putInt(KEY_ADB_PORT, port).apply()
                DiagLog.log("Setup", "connected to Wireless debugging on port $port (scan)")
                return true
            }
        } catch (e: AdbPairingRequiredException) {
            // That's adbd, but it doesn't trust our key (pairing was reset): pair again.
            DiagLog.log("Setup", "Wireless debugging on port $port refused our key")
            runCatching { m.disconnect() }
            prefs.edit().putBoolean("paired", false).apply()
            return false
        } catch (t: Throwable) {
            Log.i(TAG, "port $port isn't Wireless debugging: ${t.message}")
            runCatching { m.disconnect() }
        }
        return false
    }

    /** Open TCP ports on 127.0.0.1 in the kernel's ephemeral range (where adbd's random port lands). */
    private fun openLocalPorts(): List<Int> {
        val found = java.util.concurrent.ConcurrentSkipListSet<Int>()
        val pool = java.util.concurrent.Executors.newFixedThreadPool(SCAN_THREADS)
        try {
            (SCAN_FROM..SCAN_TO).chunked(500).map { chunk ->
                pool.submit {
                    for (p in chunk) {
                        try {
                            java.net.Socket().use { it.connect(java.net.InetSocketAddress(LOCALHOST, p), 150) }
                            found += p
                        } catch (_: Throwable) {
                        }
                    }
                }
            }.forEach { runCatching { it.get(30, java.util.concurrent.TimeUnit.SECONDS) } }
        } finally {
            pool.shutdownNow()
        }
        return found.toList()
    }

    private fun startShizukuOver(m: AdbManager) {
        val path = m.shell("pm path $SHIZUKU_PKG").lineSequence()
            .firstOrNull { it.startsWith("package:") }?.removePrefix("package:")?.trim()?.removeSuffix("base.apk")
            ?: error("Shizuku isn't installed.")
        val abi = when {
            Build.SUPPORTED_ABIS.any { it.startsWith("arm64") } -> "arm64"
            Build.SUPPORTED_ABIS.any { it.startsWith("x86_64") } -> "x86_64"
            Build.SUPPORTED_ABIS.any { it.startsWith("x86") } -> "x86"
            else -> "arm"
        }
        // Let us switch Wireless debugging on ourselves next time (survives reboots).
        runCatching { m.shell("pm grant ${context.packageName} ${Manifest.permission.WRITE_SECURE_SETTINGS}") }
        val out = m.shell("${path}lib/$abi/libshizuku.so")
        Log.i(TAG, "shizuku starter: ${out.takeLast(300)}")
    }

    /** Asks Shizuku for access again (the "Ask again" button). */
    fun askShizuku() {
        android.os.Handler(android.os.Looper.getMainLooper()).post {
            runCatching { if (Shizuku.pingBinder()) Shizuku.requestPermission(REQ_PERMISSION) }
        }
    }

    /**
     * MIUI/HyperOS stop apps opening windows from the background unless "Display pop-up windows
     * while running in the background" (app-op 10021) is on, so Shizuku's "Allow" dialog never
     * shows. Over ADB we can switch it on for Shizuku. Harmless no-ops on other phones.
     */
    private fun allowShizukuPopups(m: AdbManager) {
        listOf(
            "appops set $SHIZUKU_PKG 10021 allow",
            "appops set $SHIZUKU_PKG SYSTEM_ALERT_WINDOW allow",
            "cmd deviceidle whitelist +$SHIZUKU_PKG",
            "cmd deviceidle whitelist +${context.packageName}",
        ).forEach { cmd -> runCatching { m.shell(cmd) }.onFailure { Log.i(TAG, "$cmd: ${it.message}") } }
    }

    private suspend fun waitForShizuku(): Boolean =
        withTimeoutOrNull(20_000) { while (!shizukuReady()) delay(500); true } ?: false

    /** If Shizuku is up already, use it to grant WRITE_SECURE_SETTINGS for future one-tap restarts. */
    private suspend fun grantSelfSecureSettingsViaShizuku() {
        if (canWriteSecureSettings()) return
        runCatching {
            context.graph.registry.shizuku.grantSelf(Manifest.permission.WRITE_SECURE_SETTINGS)
        }.onFailure { Log.i(TAG, "couldn't pre-grant secure settings: ${it.message}") }
    }

    @SuppressLint("NewApi")
    private fun enableWirelessDebuggingIfAllowed() {
        if (!canWriteSecureSettings()) return
        runCatching { Settings.Global.putInt(context.contentResolver, "adb_wifi_enabled", 1) }
            .onFailure { Log.w(TAG, "couldn't enable wireless debugging", it) }
    }

    /**
     * Switches Wireless debugging off and on (only if we may, and only on Wi-Fi). Needed when the
     * switch still reads "on" but its service was stopped, e.g. after USB debugging was turned off
     * on phones that stop debugging altogether when USB debugging changes.
     */
    private suspend fun restartWirelessDebugging() {
        if (!canWriteSecureSettings() || !wifiConnected()) return
        runCatching {
            val cr = context.contentResolver
            if (Settings.Global.getInt(cr, "adb_wifi_enabled", 0) == 1) {
                Settings.Global.putInt(cr, "adb_wifi_enabled", 0)
                delay(1_500)
            }
            Settings.Global.putInt(cr, "adb_wifi_enabled", 1)
            delay(1_500)
        }.onFailure { Log.w(TAG, "couldn't restart wireless debugging", it) }
    }

    fun isXiaomi(): Boolean = listOf(Build.MANUFACTURER, Build.BRAND).any {
        it.equals("xiaomi", true) || it.equals("redmi", true) || it.equals("poco", true)
    }

    fun canWriteSecureSettings() =
        context.checkSelfPermission(Manifest.permission.WRITE_SECURE_SETTINGS) == PackageManager.PERMISSION_GRANTED

    private fun startMdns() {
        if (mdns?.isRunning == true) return
        pairingPort = -1
        mdns = AdbMdns(context, AdbMdns.SERVICE_TYPE_TLS_PAIRING) { _, port ->
            Log.i(TAG, "pairing service on port $port")
            pairingPort = port
            val s = _state.value
            if (s is SetupState.WaitingForPairingCode && !s.portFound) _state.value = s.copy(portFound = port > 0)
        }.also { it.start() }
    }

    private fun stopMdns() { runCatching { mdns?.stop() }; mdns = null }

    private fun shizukuReady() = runCatching { Shizuku.pingBinder() }.getOrDefault(false)

    private fun shizukuInstalled() =
        runCatching { context.packageManager.getPackageInfo(SHIZUKU_PKG, 0); true }.getOrDefault(false)

    private fun devOptionsOn() =
        Settings.Global.getInt(context.contentResolver, Settings.Global.DEVELOPMENT_SETTINGS_ENABLED, 0) == 1

    private fun wifiConnected(): Boolean {
        val cm = context.getSystemService(ConnectivityManager::class.java) ?: return false
        return cm.allNetworks.any { n ->
            cm.getNetworkCapabilities(n)?.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) == true
        }
    }

    private fun friendly(t: Throwable): String = when {
        t is IllegalStateException && t.message != null -> t.message!!
        else -> "Something went wrong: ${t.message ?: t.javaClass.simpleName}. Tap Try again."
    }

    companion object {
        private const val TAG = "ViewOnce/Setup"
        private const val ENGINE_WAIT_MS = 20_000L
        private const val LOCALHOST = "127.0.0.1"
        private const val KEY_ADB_PORT = "adb_port"
        private const val SCAN_FROM = 30_000 // Linux ephemeral range starts at 32768; a little margin
        private const val SCAN_TO = 65_535
        private const val SCAN_THREADS = 48
        private const val MAX_PORTS_TO_TRY = 6
        const val XIAOMI_RESTRICTED_DONE = "All set! One more thing for Xiaomi/Redmi: in Developer options, turn on " +
            "“USB debugging (Security settings)” and run setup once more. Then full control can come back by itself after a restart."
        const val SHIZUKU_PKG = SystemIntents.SHIZUKU_PACKAGE
        const val REQ_PERMISSION = 4022
    }
}

/** Notification with a reply box so the code can be typed while the pairing dialog stays open. */
object PairingNotification {
    const val KEY_CODE = "pairing_code"
    private const val ID = 4

    @SuppressLint("MissingPermission")
    fun show(context: Context, text: String) {
        val input = RemoteInput.Builder(KEY_CODE).setLabel("6-digit pairing code").build()
        val pi = PendingIntent.getBroadcast(
            context, 30, Intent(context, PairingCodeReceiver::class.java),
            PendingIntent.FLAG_MUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val action = NotificationCompat.Action.Builder(0, "Enter pairing code", pi)
            .addRemoteInput(input)
            .setAllowGeneratedReplies(false)
            .build()
        val n = NotificationCompat.Builder(context, Notifications.CHANNEL_ALERTS)
            .setSmallIcon(R.drawable.ic_notification)
            .setColor(0xFF0E7C66.toInt())
            .setContentTitle("Enter the Wireless debugging code")
            .setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setCategory(NotificationCompat.CATEGORY_RECOMMENDATION)
            .setOnlyAlertOnce(true)
            .setOngoing(true)
            .addAction(action)
            .build()
        runCatching { NotificationManagerCompat.from(context).notify(ID, n) }
    }

    fun cancel(context: Context) = NotificationManagerCompat.from(context).cancel(ID)
}

class PairingCodeReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val code = RemoteInput.getResultsFromIntent(intent)?.getCharSequence(PairingNotification.KEY_CODE)?.toString() ?: return
        context.graph.shizukuSetup.submitCode(code)
        PairingNotification.show(context, "Pairing… you can close this.")
    }
}

package app.viewonce.wifi.hotspot.shizuku

import app.viewonce.wifi.DiagLog
import android.content.ComponentName
import android.content.ServiceConnection
import android.content.pm.PackageManager
import android.os.IBinder
import android.util.Log
import app.viewonce.wifi.BuildConfig
import app.viewonce.wifi.hotspot.BackendException
import app.viewonce.wifi.hotspot.Capability
import app.viewonce.wifi.hotspot.Client
import app.viewonce.wifi.hotspot.HotspotBackend
import app.viewonce.wifi.hotspot.HotspotConfig
import app.viewonce.wifi.hotspot.HotspotToggleRequired
import app.viewonce.wifi.hotspot.Security
import app.viewonce.wifi.hotspot.normalizeMac
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.launch
import android.os.Build
import org.lsposed.hiddenapibypass.HiddenApiBypass
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import org.json.JSONArray
import org.json.JSONObject
import rikka.shizuku.Shizuku
import app.viewonce.wifi.engine.Engine
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

enum class ShizukuStatus { NOT_INSTALLED_OR_STOPPED, NEEDS_PERMISSION, TOO_OLD, READY }

/**
 * Backend A, "full control". Privileged calls go through the built-in engine (started once over
 * Wireless debugging, no extra app) or, if the user already has it, Shizuku. The id stays
 * "shizuku" so saved settings and unfinished-session records from older versions keep working.
 */
class ShizukuBackend(private val context: android.content.Context) : HotspotBackend {
    private val packageName: String = context.packageName
    override val id = ID
    override val displayName = "your hotspot"

    private val bindMutex = Mutex()
    @Volatile private var service: IPrivilegedService? = null
    @Volatile private var lastApplied: HotspotConfig? = null
    @Volatile private var iface: String? = null
    @Volatile var lastWarning: String? = null
        private set

    private val args by lazy {
        Shizuku.UserServiceArgs(ComponentName(packageName, PrivilegedService::class.java.name))
            .daemon(false)
            .processNameSuffix("priv")
            .debuggable(false)
            .version(BuildConfig.VERSION_CODE)
    }

    /** Waiters for the helper binder; resumed by the single [connection]. */
    private val waiters = mutableListOf<kotlinx.coroutines.CancellableContinuation<IPrivilegedService>>()
    @Volatile private var bindRequested = false

    private val connection = object : ServiceConnection {
        override fun onServiceConnected(name: ComponentName?, binder: IBinder?) {
            Log.i(TAG, "helper connected: binder=${binder != null}")
            val s = binder?.takeIf { it.pingBinder() }?.let { IPrivilegedService.Stub.asInterface(it) }
            service = s
            val pending = synchronized(waiters) { waiters.toList().also { waiters.clear() } }
            pending.forEach { c ->
                if (!c.isActive) return@forEach
                if (s != null) c.resume(s) else c.resumeWithException(BackendException("Shizuku returned an empty helper binder"))
            }
        }
        override fun onServiceDisconnected(name: ComponentName?) {
            Log.w(TAG, "helper disconnected")
            service = null
            bindRequested = false
        }
    }

    /** READY when the built-in engine or Shizuku (with access) can carry our calls. */
    fun status(): ShizukuStatus = if (Engine.isReady()) ShizukuStatus.READY else try {
        when {
            !Shizuku.pingBinder() -> ShizukuStatus.NOT_INSTALLED_OR_STOPPED
            Shizuku.isPreV11() -> ShizukuStatus.TOO_OLD
            Shizuku.checkSelfPermission() != PackageManager.PERMISSION_GRANTED -> ShizukuStatus.NEEDS_PERMISSION
            else -> ShizukuStatus.READY
        }
    } catch (t: Throwable) {
        ShizukuStatus.NOT_INSTALLED_OR_STOPPED
    }

    fun requestPermission(requestCode: Int) {
        runCatching { Shizuku.requestPermission(requestCode) }
    }

    override suspend fun isAvailable() = status() == ShizukuStatus.READY

    override suspend fun capabilities(): Set<Capability> {
        if (!isAvailable()) return emptySet()
        // Static: probing here would cost a full helper round-trip on every call.
        return setOf(
            Capability.SET_CONFIG, Capability.READ_CONFIG, Capability.MAX_CLIENTS,
            Capability.BLOCK_CLIENT, Capability.LIST_CLIENTS, Capability.START_STOP,
        )
    }

    private suspend fun svc(): IPrivilegedService = bindMutex.withLock {
        service?.takeIf { it.asBinder().pingBinder() }?.let { return it }
        when (status()) {
            ShizukuStatus.NOT_INSTALLED_OR_STOPPED -> throw BackendException("Shizuku isn't running. Open Shizuku and tap Start.")
            ShizukuStatus.NEEDS_PERMISSION -> throw BackendException("View-Once Wi-Fi doesn't have Shizuku access yet.")
            ShizukuStatus.TOO_OLD -> throw BackendException("Shizuku is too old. Please update it.")
            ShizukuStatus.READY -> Unit
        }
        try {
            withTimeout(BIND_TIMEOUT_MS) {
                suspendCancellableCoroutine { cont ->
                    synchronized(waiters) { waiters += cont }
                    cont.invokeOnCancellation { synchronized(waiters) { waiters.remove(cont) } }
                    if (!bindRequested) {
                        bindRequested = true
                        Log.i(TAG, "binding helper (uid service ${args.hashCode()})")
                        try {
                            Shizuku.bindUserService(args, connection)
                        } catch (t: Throwable) {
                            bindRequested = false
                            Log.e(TAG, "bindUserService threw", t)
                            synchronized(waiters) { waiters.remove(cont) }
                            if (cont.isActive) cont.resumeWithException(BackendException("Shizuku refused to start the helper: ${t.message}", t))
                        }
                    }
                }
            }
        } catch (t: kotlinx.coroutines.TimeoutCancellationException) {
            // Not a real cancellation: surface it as a normal, user-visible error.
            bindRequested = false
            runCatching { Shizuku.unbindUserService(args, connection, true) }
            Log.e(TAG, "helper didn't connect within ${BIND_TIMEOUT_MS}ms")
            throw BackendException("Shizuku didn't start its helper in time. Open Shizuku, check it says “running”, then try again.")
        }
    }

    @Volatile private var direct: DirectOps? = null
    @Volatile private var directChannel: PrivChannel? = null
    /** Set true to force the Shizuku UserService helper route (only applies when Shizuku is used). */
    @Volatile var useHelper = false

    private fun shizukuGranted(): Boolean = runCatching {
        Shizuku.pingBinder() && !Shizuku.isPreV11() && Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED
    }.getOrDefault(false)

    /** The built-in engine first; Shizuku only if the engine isn't running and Shizuku is allowed. */
    private fun channel(): PrivChannel? = when {
        Engine.isReady() -> EngineChannel
        shizukuGranted() -> ShizukuChannel
        else -> null
    }

    /** Privileged operations through whichever channel is up. */
    private suspend fun ops(): PrivOps {
        val ch = channel() ?: throw BackendException(NOT_RUNNING)
        if (useHelper && ch === ShizukuChannel) return HelperOps(svc())
        val d = direct
        if (d != null && directChannel === ch) return d
        return DirectOps(ch).also { direct = it; directChannel = ch; Log.i(TAG, "using ${it.route}") }
    }

    private suspend fun exec(cmd: String): Pair<String, Int> = withContext(Dispatchers.IO) {
        ShellParsers.splitExit(ops().exec(cmd))
    }

    override suspend fun readConfig(): HotspotConfig? = withContext(Dispatchers.IO) {
        val raw = ops().readSoftApConfig()
        if (raw.startsWith("error:")) {
            Log.w(TAG, "readConfig: $raw"); return@withContext null
        }
        val j = JSONObject(raw)
        val blocked = j.optJSONArray("blocked") ?: JSONArray()
        HotspotConfig(
            ssid = j.getString("ssid"),
            passphrase = if (j.isNull("passphrase")) null else j.getString("passphrase"),
            security = Security.fromAndroid(j.optInt("security", 1)),
            maxClients = j.optInt("maxClients", 0),
            blockedMacs = (0 until blocked.length()).map { normalizeMac(blocked.getString(it)) }.toSet(),
            band = if (j.isNull("band") || !j.has("band")) null else j.getInt("band"),
            autoShutdown = if (!j.has("autoShutdown") || j.isNull("autoShutdown")) null else j.getBoolean("autoShutdown"),
        ).takeIf { it.ssid.isNotEmpty() }
    }

    override suspend fun applyConfig(config: HotspotConfig) = withContext(Dispatchers.IO) {
        val json = JSONObject()
            .put("ssid", config.ssid)
            .put("passphrase", config.passphrase ?: JSONObject.NULL)
            .put("security", config.security.androidValue)
            .put("maxClients", config.maxClients)
            .put("blocked", JSONArray(config.blockedMacs.toList()))
        config.band?.let { json.put("band", it) }
        config.autoShutdown?.let { json.put("autoShutdown", it) }
        val err = ops().applySoftApConfig(json.toString())
        if (err.isNotEmpty()) throw BackendException("Couldn't change hotspot settings: $err")
        lastApplied = config
    }

    override suspend fun startHotspot() = withContext(Dispatchers.IO) {
        val before = interfaces()
        // Restart so the new SSID/password take effect and every old client is dropped.
        runCatching { ops().stopTethering() }
        waitForApState(setOf(AP_DISABLED, AP_FAILED), 6_000) // starting while it's still stopping = error 5
        var err = startAnyRoute()
        if (err.isEmpty() && waitForApState(setOf(AP_ENABLED, AP_FAILED), 10_000) == AP_FAILED) {
            // Cheaper radios can't enforce a guest limit or block list and refuse to start with one.
            // Start without them; the session still ends on time/data for everyone.
            val cfg = lastApplied
            if (cfg != null && (cfg.maxClients > 0 || cfg.blockedMacs.isNotEmpty())) {
                DiagLog.log("Hotspot", "radio failed with client limits; retrying without them")
                clientControlSupported = false
                runCatching { applyConfig(cfg.copy(maxClients = 0, blockedMacs = emptySet())) }
                runCatching { ops().stopTethering() }
                waitForApState(setOf(AP_DISABLED, AP_FAILED), 4_000)
                err = startAnyRoute()
            } else err = "hotspot radio failed to start"
        }
        if (err.isNotEmpty()) {
            DiagLog.log("Hotspot", "all tethering routes refused: $err; trying cmd wifi")
            val cfg = lastApplied ?: throw HotspotToggleRequired(true, friendly(err))
            val sec = when (cfg.security) {
                Security.OPEN -> "open"; Security.WPA3 -> "wpa3"; else -> "wpa2"
            }
            val pass = cfg.passphrase?.let { " " + ShellParsers.shellQuote(it) } ?: ""
            val (out, code) = exec("cmd wifi start-softap ${ShellParsers.shellQuote(cfg.ssid)} $sec$pass")
            if (code != 0) {
                DiagLog.log("Hotspot", "cmd wifi refused too (${out.lineSequence().firstOrNull()?.take(120)})")
                throw HotspotToggleRequired(true, friendly(err))
            }
            lastWarning = "Started via `cmd wifi` fallback: guests may not get internet on this device."
        }
        iface = detectInterface(before)
        bytesSourceLogged = false
        bytesSource = null
        readings = 0
        DiagLog.log("Data", "hotspot started, interface=$iface")
        verifyBroadcastName()
    }

    private fun sameName(a: String?, b: String?): Boolean =
        a != null && b != null && a.trim().removeSurrounding("\"") == b.trim().removeSurrounding("\"")

    /**
     * Some Samsung phones (One UI) start the owner's own saved hotspot instead of the guest network.
     * Check what the phone actually uses; re-apply and restart once; if it still isn't the guest
     * network, stop rather than silently share the owner's network.
     */
    private suspend fun verifyBroadcastName() {
        val want = lastApplied ?: return
        val live = runCatching { readConfig()?.ssid }.getOrNull()
        if (live == null || sameName(live, want.ssid)) {
            DiagLog.log("Hotspot", "guest network name confirmed (${if (live == null) "unreadable" else "matches"})")
            return
        }
        DiagLog.log("Hotspot", "phone switched to a different network name after starting; re-applying the guest network")
        logApState()
        runCatching { applyConfig(want) }.onFailure { DiagLog.log("Hotspot", "re-apply failed: ${it.message}") }
        runCatching { ops().stopTethering() }
        waitForApState(setOf(AP_DISABLED, AP_FAILED), 6_000)
        val err = startAnyRoute()
        waitForApState(setOf(AP_ENABLED, AP_FAILED), 10_000)
        val again = runCatching { readConfig()?.ssid }.getOrNull()
        if (err.isEmpty() && (again == null || sameName(again, want.ssid))) {
            DiagLog.log("Hotspot", "guest network name fixed after restart")
            return
        }
        DiagLog.log("Hotspot", "phone still uses its own network name (start error: ${err.ifEmpty { "none" }})")
        runCatching { ops().stopTethering() }
        throw BackendException(
            "Your phone started your own hotspot instead of the guest network, so we stopped it. " +
                "Please send a screenshot of Settings → Diagnostics to the developer.",
        )
    }

    /** A few lines of the Wi-Fi service state for the diagnostics log (stays on the phone). */
    private suspend fun logApState() {
        runCatching {
            val (out, _) = exec("dumpsys wifi | grep -iE 'softap|apconfig' | head -6")
            out.lineSequence().filter { it.isNotBlank() && !it.startsWith("__exit=") }.take(6)
                .forEach { DiagLog.log("Hotspot", "wifi state: ${it.trim().take(160)}") }
        }
    }

    /** False once this phone's radio has refused a guest limit / block list. */
    @Volatile var clientControlSupported = true
        private set

    /**
     * Route 1: Shizuku (shell identity). Route 2: the app itself, allowed through the WRITE_SETTINGS
     * app-op that Shizuku grants us: Samsung refuses some shell requests that it accepts this way.
     */
    private suspend fun startAnyRoute(): String {
        val viaShell = ops().startTethering()
        if (viaShell.isEmpty()) return ""
        DiagLog.log("Hotspot", "shell tethering refused: $viaShell; trying as the app")
        val viaApp = runCatching { ensureWriteSettings(); appTether.start() }.getOrElse { describeError(it) }
        if (viaApp.isEmpty()) return ""
        DiagLog.log("Hotspot", "app tethering refused: $viaApp")
        return "$viaShell / $viaApp"
    }

    private val appTether by lazy {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) runCatching { HiddenApiBypass.addHiddenApiExemptions("") }
        TetheringBridge(::systemBinder, { android.os.Process.myUid() }, packageName)
    }

    private suspend fun ensureWriteSettings() {
        if (android.provider.Settings.System.canWrite(context)) return
        exec("appops set $packageName WRITE_SETTINGS allow")
    }

    private suspend fun apState(): Int = runCatching {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) runCatching { HiddenApiBypass.addHiddenApiExemptions("") }
        val wm = context.applicationContext.getSystemService(android.net.wifi.WifiManager::class.java)
        wm.javaClass.getMethod("getWifiApState").invoke(wm) as Int
    }.getOrDefault(-1)

    /** Polls until the hotspot reaches one of [targets]; returns the last state seen. */
    private suspend fun waitForApState(targets: Set<Int>, timeoutMs: Long): Int {
        val end = System.currentTimeMillis() + timeoutMs
        var st = apState()
        while (st !in targets && st != -1 && System.currentTimeMillis() < end) {
            delay(250); st = apState()
        }
        return st
    }

    private fun friendly(raw: String): String = when {
        raw.contains("code 14") -> "this phone blocked the hotspot request"
        raw.contains("code 5") -> "the Wi-Fi radio was busy"
        raw.contains("code 3") -> "this phone doesn't allow hotspot sharing right now"
        else -> raw.take(120)
    }

    override suspend fun stopHotspot() = withContext(Dispatchers.IO) {
        var err = ops().stopTethering()
        if (err.isNotEmpty()) {
            err = runCatching { ensureWriteSettings(); appTether.stop() }.getOrElse { describeError(it) }
        }
        if (err.isNotEmpty()) exec("cmd wifi stop-softap")
        if (waitForApState(setOf(AP_DISABLED, AP_FAILED), 6_000) in setOf(AP_ENABLED, AP_ENABLING)) {
            DiagLog.log("Hotspot", "couldn't switch the hotspot off: $err")
            throw HotspotToggleRequired(false, friendly(err))
        }
        Unit
    }

    /** WifiManager.getWifiApState() (system API, needs only ACCESS_WIFI_STATE): 13 = enabled. */
    override suspend fun isHotspotOn(): Boolean? = runCatching {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) runCatching { HiddenApiBypass.addHiddenApiExemptions("") }
        val wm = context.applicationContext.getSystemService(android.net.wifi.WifiManager::class.java)
        val state = wm.javaClass.getMethod("getWifiApState").invoke(wm) as Int
        state == 13 || state == 12 // ENABLED or ENABLING
    }.getOrNull()

    private suspend fun interfaces(): Set<String> =
        runCatching { exec("ls /sys/class/net").first.lines().map { it.trim() }.filter { it.isNotEmpty() }.toSet() }
            .getOrDefault(emptySet())

    private suspend fun detectInterface(before: Set<String>): String? {
        repeat(10) {
            val addrs = ShellParsers.parseIpv4Addrs(exec("ip -4 -o addr show").first)
            ShellParsers.pickHotspotInterface(addrs, before)?.let { found ->
                Log.i(TAG, "hotspot interface = $found"); return found
            }
            delay(700)
        }
        return null
    }

    private suspend fun currentIface(): String? {
        iface?.let { return it }
        val viaShell = runCatching { ShellParsers.parseIpv4Addrs(exec("ip -4 -o addr show").first) }
            .onFailure { Log.w(TAG, "ip addr via Shizuku failed", it) }
            .getOrDefault(emptyList())
        // Fallback that needs no shell: the app process can enumerate interfaces itself.
        val addrs = viaShell.ifEmpty { javaIpv4Addrs() }
        return ShellParsers.pickHotspotInterface(addrs).also {
            iface = it
            Log.i(TAG, "hotspot interface = $it (from ${if (viaShell.isEmpty()) "java" else "shell"}: ${addrs.map { a -> a.iface + "=" + a.ip }})")
        }
    }

    private fun javaIpv4Addrs(): List<ShellParsers.Ipv4Addr> = runCatching {
        java.net.NetworkInterface.getNetworkInterfaces().toList().flatMap { ni ->
            ni.interfaceAddresses.mapNotNull { ia ->
                (ia.address as? java.net.Inet4Address)?.let {
                    ShellParsers.Ipv4Addr(ni.name, it.hostAddress ?: "", ia.networkPrefixLength.toInt())
                }
            }
        }
    }.onFailure { Log.w(TAG, "NetworkInterface enumeration failed", it) }.getOrDefault(emptyList())

    /**
     * Primary: the Wi-Fi framework's own client list (SoftApCallback, same as the Settings hotspot
     * screen). Fallback: polling the kernel neighbour table, which is unreliable on some OEMs.
     */
    override fun connectedClients(): Flow<List<Client>> = kotlinx.coroutines.flow.callbackFlow {
        // Device names come from a second source (tethering/DHCP); merge them into every emission.
        var names: Map<String, String> = emptyMap()
        var ips: Map<String, String> = emptyMap()
        val mdns = java.util.concurrent.ConcurrentHashMap<String, String>()
        val mdnsTries = java.util.concurrent.ConcurrentHashMap<String, Int>()
        var lastMacs: List<String>? = null
        fun nameOf(mac: String) = prettyHostname(names[mac]) ?: prettyHostname(mdns[mac])
        fun emit(macs: List<String>) {
            lastMacs = macs
            val blocked = lastApplied?.blockedMacs ?: emptySet()
            trySend(macs.filter { it !in blocked }.map { Client(mac = it, name = nameOf(it)) })
        }
        // Guests that sent no DHCP name (iPhones with a private address): ask them over mDNS.
        val namer = launch(Dispatchers.IO) {
            while (true) {
                val missing = lastMacs.orEmpty().filter { nameOf(it) == null && (mdnsTries[it] ?: 0) < 6 }
                var found = false
                // Some phones don't report guest IPs to the tethering callback: use the ARP table.
                var neigh: Map<String, String>? = null
                for (mac in missing) {
                    val ip = ips[mac] ?: run {
                        if (neigh == null) neigh = runCatching {
                            ShellParsers.parseIpNeigh(exec("ip neigh show").first).associate { it.mac to it.ip }
                        }.getOrDefault(emptyMap())
                        neigh!![mac]
                    } ?: continue
                    mdnsTries[mac] = (mdnsTries[mac] ?: 0) + 1
                    MdnsNames.lookup(ip)?.let { n ->
                        DiagLog.log("Names", "mDNS name for a guest: ${n.substringBefore('.')}")
                        mdns[mac] = n; found = true
                    }
                }
                if (found) lastMacs?.let { emit(it) }
                delay(if (missing.isEmpty()) 5_000 else 10_000)
            }
        }

        val ch = channel()
        val wrap: (IBinder) -> IBinder = { b -> (ch ?: throw BackendException(NOT_RUNNING)).wrap(b) }
        val unregisterNames = runCatching {
            TetheredClientWatcher(context, wrap).register(
                onNames = { n ->
                    names = n
                    lastMacs?.let { emit(it) }
                },
                onIps = { m -> ips = m },
                // The system's own answer beats any guessing from interface names/addresses.
                onWifiIface = { name ->
                    if (iface != name) {
                        Log.i(TAG, "hotspot interface from tethering service: $name (was $iface)")
                        iface = name
                        bytesSourceLogged = false
                    }
                },
            )
        }.onFailure { Log.w(TAG, "device names unavailable (tethering callback)", it) }.getOrNull()

        val unregister = runCatching {
            SoftApClientWatcher(context, wrap).register { macs -> emit(macs) }
        }.onFailure { Log.w(TAG, "SoftApCallback unavailable, falling back to ip neigh", it) }.getOrNull()

        val poller = if (unregister == null) launch(Dispatchers.IO) {
            while (true) {
                runCatching { pollClients() }.onSuccess { list -> emit(list.map { it.mac }) }
                    .onFailure { Log.w(TAG, "pollClients failed", it) }
                delay(2_000)
            }
        } else null
        awaitClose { unregister?.invoke(); unregisterNames?.invoke(); poller?.cancel(); namer.cancel() }
    }

    private suspend fun pollClients(): List<Client> {
        val dev = currentIface() ?: return emptyList()
        val neigh = ShellParsers.parseIpNeigh(exec("ip neigh show dev $dev").first)
        val stale = neigh.filter { !ShellParsers.isPresent(it.state) && it.state == "STALE" }
        val alive = mutableSetOf<String>()
        if (stale.isNotEmpty()) {
            // A STALE entry may be a sleeping phone or one that left: ping to confirm.
            val script = stale.joinToString("; ") { n ->
                "ping -c 1 -W 1 ${n.ip} >/dev/null 2>&1 && echo ${n.ip}"
            }
            alive += exec(script).first.lines().map { it.trim() }
        }
        val blocked = lastApplied?.blockedMacs ?: emptySet()
        return neigh.filter { ShellParsers.isPresent(it.state) || it.ip in alive }
            .filter { it.mac !in blocked }
            .distinctBy { it.mac }
            .map { Client(mac = it.mac, name = null, ip = it.ip) }
    }

    override suspend fun blockClient(mac: String) {
        val cfg = lastApplied ?: throw BackendException("No active temporary config")
        if (!clientControlSupported) throw BackendException("This phone's Wi-Fi chip can't remove one guest")
        applyConfig(cfg.copy(blockedMacs = cfg.blockedMacs + normalizeMac(mac)))
        // Belt and braces: drop the neighbour entry so the kicked device can't keep a stale route.
        runCatching { currentIface()?.let { exec("ip neigh flush dev $it lladdr $mac") } }
    }

    @Volatile private var bytesSourceLogged = false

    /**
     * rx+tx on the hotspot interface. Tries sysfs through Shizuku first, then Android's own
     * per-interface counters (TrafficStats.getRxBytes(iface), a hidden but app-callable API backed
     * by the network stack), so data still shows if the shell route is refused.
     */
    override suspend fun interfaceBytes(): Long? = withContext(Dispatchers.IO) {
        val dev = currentIface()
        // Once a source has worked this session, stick to it: switching sources mid-session would
        // jump the total (each counts from a different starting point).
        val chosen = bytesSource
        var used: String? = null
        var result: Long? = null
        if (chosen == "mobile total" && dev != null) {
            // The hotspot interface showed up later: move to an exact counter. Its value is far
            // below the phone-wide total, so this tick counts 0 (never a spike), then it's exact.
            for (name in SOURCE_ORDER.dropLast(1)) {
                val v = runCatching { readSource(name, dev) }.getOrNull()
                if (v != null) { result = v; used = name; bytesSource = name; break }
            }
        }
        if (used != null) {
            // switched above
        } else if (chosen != null) {
            result = runCatching { readSource(chosen, dev) }.getOrNull()
            used = chosen
        } else {
            for (name in SOURCE_ORDER) {
                val v = runCatching { readSource(name, dev) }.getOrNull()
                if (v != null) { result = v; used = name; bytesSource = name; break }
            }
        }
        readings++
        if (!bytesSourceLogged || readings % 30 == 0) {
            DiagLog.log("Data", "iface=$dev source=${used ?: "none"} bytes=$result")
            bytesSourceLogged = true
        }
        result
    }

    @Volatile private var bytesSource: String? = null

    /**
     * Byte counters in order of preference. The last resort, all mobile data, is for kernels that
     * hide per-interface counters (seen on itel/Tecno): it includes this phone's own use, so it can
     * only over-count, never let guests go past their limit.
     */
    private suspend fun readSource(name: String, dev: String?): Long? = when (name) {
        "sysfs" -> dev?.let { sysfsBytes(it) }
        "TrafficStats" -> dev?.let { trafficStatsBytes(it) }
        "/proc/net/dev" -> dev?.let { procNetDevBytes(it) }
        "mobile total" -> mobileBytes()
        else -> null
    }

    private suspend fun sysfsBytes(dev: String): Long? = runCatching {
        val (out, code) = exec("cat /sys/class/net/$dev/statistics/rx_bytes /sys/class/net/$dev/statistics/tx_bytes")
        if (code != 0) error("exit $code: ${out.take(160)}")
        ShellParsers.sumCounters(out) ?: error("unparseable: ${out.take(160)}")
    }.onFailure { if (!bytesSourceLogged) DiagLog.log("Data", "sysfs counters failed: ${it.message}") }.getOrNull()

    private suspend fun procNetDevBytes(dev: String): Long? = runCatching {
        val (out, _) = exec("cat /proc/net/dev")
        ShellParsers.parseProcNetDev(out, dev) ?: error("no line for $dev")
    }.onFailure { if (!bytesSourceLogged) DiagLog.log("Data", "/proc/net/dev failed: ${it.message}") }.getOrNull()

    private fun mobileBytes(): Long? {
        val rx = android.net.TrafficStats.getMobileRxBytes()
        val tx = android.net.TrafficStats.getMobileTxBytes()
        return if (rx < 0 || tx < 0) null else rx + tx
    }

    @Volatile private var readings = 0

    private fun trafficStatsBytes(dev: String): Long? = runCatching {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) runCatching { HiddenApiBypass.addHiddenApiExemptions("") }
        val cls = android.net.TrafficStats::class.java
        val rx = cls.getMethod("getRxBytes", String::class.java).invoke(null, dev) as Long
        val tx = cls.getMethod("getTxBytes", String::class.java).invoke(null, dev) as Long
        if (rx < 0 || tx < 0) null else rx + tx
    }.onFailure { Log.w(TAG, "TrafficStats fallback failed", it) }.getOrNull()

    override suspend fun perClientBytes(): Map<String, Long>? = null

    override suspend fun unblockClient(mac: String) {
        val cfg = lastApplied ?: throw BackendException("No active temporary config")
        applyConfig(cfg.copy(blockedMacs = cfg.blockedMacs - normalizeMac(mac)))
    }

    private val meterPrefs by lazy { context.getSharedPreferences("metering", android.content.Context.MODE_PRIVATE) }

    /**
     * Tethering hardware offload (common on Qualcomm/MediaTek) forwards guest traffic modem<->Wi-Fi
     * in hardware, bypassing the kernel counters we read, so usage was badly under-counted.
     * During a session we switch it off (Settings.Global "tether_offload_disabled" = 1) and put the
     * user's original value back afterwards. The original is saved first, so a crash or reboot
     * mid-session still restores it.
     */
    override suspend fun setMeteringMode(session: Boolean) = withContext(Dispatchers.IO) {
        val cr = context.contentResolver
        val canWrite = context.checkSelfPermission(android.Manifest.permission.WRITE_SECURE_SETTINGS) ==
            android.content.pm.PackageManager.PERMISSION_GRANTED
        // Reading global settings needs no permission.
        fun read(): String = android.provider.Settings.Global.getString(cr, OFFLOAD_KEY) ?: "null"
        suspend fun write(value: String?) {
            if (canWrite) {
                val ok = if (value == null) {
                    // Global.putString(null) resets the value; "deleting" restores the system default.
                    runCatching { android.provider.Settings.Global.putString(cr, OFFLOAD_KEY, null) }.getOrDefault(false)
                } else android.provider.Settings.Global.putString(cr, OFFLOAD_KEY, value)
                if (ok) return
            }
            val cmd = if (value == null) "settings delete global $OFFLOAD_KEY"
            else "settings put global $OFFLOAD_KEY ${ShellParsers.shellQuote(value)}"
            val (out, code) = exec(cmd)
            if (code != 0) throw BackendException("settings write failed ($code): ${out.take(120)}")
        }
        try {
            if (session) {
                if (!meterPrefs.contains(KEY_OFFLOAD_PREV)) {
                    meterPrefs.edit().putString(KEY_OFFLOAD_PREV, read()).commit()
                }
                write("1")
                DiagLog.log("Data", "hardware offload OFF for metering (was ${meterPrefs.getString(KEY_OFFLOAD_PREV, "?")}, now ${read()}, via ${if (canWrite) "Settings API" else "shell"})")
            } else {
                val prev = meterPrefs.getString(KEY_OFFLOAD_PREV, null) ?: return@withContext
                write(if (prev == "null") null else prev)
                meterPrefs.edit().remove(KEY_OFFLOAD_PREV).commit()
                DiagLog.log("Data", "hardware offload setting restored to $prev (now ${read()})")
            }
        } catch (t: Throwable) {
            DiagLog.log("Data", "metering mode ${if (session) "ON" else "OFF"} FAILED: ${t.javaClass.simpleName}: ${t.message}")
            throw t
        }
        Unit
    }

    /** Grants this app a runtime/development permission using Shizuku's shell identity. */
    suspend fun grantSelf(permission: String) {
        val (out, code) = exec("pm grant $packageName $permission")
        if (code != 0) throw BackendException("pm grant failed: ${out.take(200)}")
    }

    suspend fun diagnostics(): String = withContext(Dispatchers.IO) {
        buildString {
            appendLine("route=" + runCatching { ops().route }.getOrElse { it.message })
            appendLine("uid=" + runCatching { ops().uid() }.getOrElse { "n/a (${it.message})" })
            appendLine("exec test=" + runCatching { exec("echo ok").let { "${it.second}: ${it.first.trim()}" } }.getOrElse { "FAILED ${it.message}" })
            val dev = runCatching { currentIface() }.getOrNull()
            appendLine("iface=$dev")
            if (dev != null) {
                appendLine("sysfs=" + runCatching { exec("cat /sys/class/net/$dev/statistics/rx_bytes /sys/class/net/$dev/statistics/tx_bytes").first.replace("\n", " ") }.getOrElse { "FAILED ${it.message}" })
                appendLine("trafficStats=" + trafficStatsBytes(dev))
            }
            appendLine("offload setting=" + runCatching { android.provider.Settings.Global.getString(context.contentResolver, OFFLOAD_KEY) }.getOrElse { "n/a" })
            appendLine("WRITE_SECURE_SETTINGS=" + (context.checkSelfPermission(android.Manifest.permission.WRITE_SECURE_SETTINGS) == android.content.pm.PackageManager.PERMISSION_GRANTED))
            appendLine("readSoftApConfig=" + runCatching { ops().readSoftApConfig().take(120) }.getOrElse { it.message })
            appendLine("--- recent diag log ---")
            appendLine(DiagLog.read().lines().takeLast(40).joinToString("\n"))
        }
    }

    companion object {
        private const val AP_DISABLED = 11
        private const val AP_ENABLING = 12
        private const val AP_ENABLED = 13
        private const val AP_FAILED = 14
        private val SOURCE_ORDER = listOf("sysfs", "TrafficStats", "/proc/net/dev", "mobile total")
        const val ID = "shizuku"
        const val NOT_RUNNING = "Full control isn't on right now. Tap “Set up” on the home screen to switch it back on."
        private const val TAG = "ViewOnce/Shizuku"
        private const val BIND_TIMEOUT_MS = 25_000L
        private const val KEY_OFFLOAD_PREV = "offload_prev"
        private const val OFFLOAD_KEY = "tether_offload_disabled"
    }
}

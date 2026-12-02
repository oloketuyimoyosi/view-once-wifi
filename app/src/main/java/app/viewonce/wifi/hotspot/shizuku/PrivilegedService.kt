package app.viewonce.wifi.hotspot.shizuku

import android.net.MacAddress
import android.net.wifi.SoftApConfiguration
import android.os.Binder
import android.os.Build
import android.os.IBinder
import android.os.Parcel
import android.util.Log
import org.json.JSONArray
import org.json.JSONObject
import org.lsposed.hiddenapibypass.HiddenApiBypass
import java.lang.reflect.InvocationTargetException
import java.lang.reflect.Proxy
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.system.exitProcess

/**
 * Shizuku UserService. Runs in a separate process with the shell UID (or root with Sui), so it can
 * talk to the wifi and tethering system services directly. Everything here is a HYPOTHESIS to be
 * verified per device in docs/DEVICE_MATRIX.md: hidden APIs differ across Android versions/OEMs.
 */
class PrivilegedService : IPrivilegedService.Stub() {

    init {
        Log.i(TAG, "helper process started, uid=${android.os.Process.myUid()}")
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            runCatching { HiddenApiBypass.addHiddenApiExemptions("") }
        }
    }

    override fun destroy() {
        exitProcess(0)
    }

    override fun uid(): Int = android.os.Process.myUid()

    override fun exec(command: String): String = try {
        val p = ProcessBuilder("sh", "-c", command).redirectErrorStream(true).start()
        val out = StringBuilder()
        val reader = Thread { runCatching { out.append(p.inputStream.bufferedReader().readText()) } }
        reader.start()
        val finished = p.waitFor(15, TimeUnit.SECONDS)
        if (!finished) p.destroyForcibly()
        reader.join(1_000)
        out.toString() + "\n__exit=" + (if (finished) p.exitValue() else 124)
    } catch (t: Throwable) {
        "${t.javaClass.simpleName}: ${t.message}\n__exit=127"
    }

    override fun readSoftApConfig(): String = try {
        softAp.toJson(softAp.current()).toString()
    } catch (t: Throwable) {
        "error:" + describe(t)
    }

    override fun applySoftApConfig(json: String): String = try {
        softAp.apply(JSONObject(json))
        ""
    } catch (t: Throwable) {
        describe(t)
    }

    override fun startTethering(): String = try {
        tether.start()
    } catch (t: Throwable) {
        describe(t)
    }

    override fun stopTethering(): String = try {
        tether.stop()
    } catch (t: Throwable) {
        describe(t)
    }

    private val softAp = SoftApBridge()
    private val tether = TetheringBridge()

    private fun describe(t: Throwable) = describeError(t)

    companion object { private const val TAG = "ViewOnce/Priv" }
}

/** Looks a system service up directly (works in a process that already runs as shell/root). */
internal fun systemBinder(name: String): IBinder =
    Class.forName("android.os.ServiceManager")
        .getMethod("getService", String::class.java)
        .invoke(null, name) as IBinder? ?: error("system service '$name' not found")

internal fun describeError(t: Throwable): String {
    val root = if (t is InvocationTargetException) t.targetException ?: t else t
    Log.w("ViewOnce/Priv", "privileged call failed", root)
    return "${root.javaClass.simpleName}: ${root.message}"
}

/** Reflection over IWifiManager + SoftApConfiguration.Builder (system APIs). */
internal class SoftApBridge(private val binderFor: (String) -> IBinder = ::systemBinder) {
    private val SHELL_PKG = "com.android.shell"

    private fun wifiManager(): Any =
        Class.forName("android.net.wifi.IWifiManager\$Stub")
            .getMethod("asInterface", IBinder::class.java)
            .invoke(null, binderFor("wifi"))!!

    fun current(): SoftApConfiguration {
        val wm = wifiManager()
        return wm.javaClass.getMethod("getSoftApConfiguration").invoke(wm) as SoftApConfiguration
    }

    @Suppress("DEPRECATION")
    fun toJson(cfg: SoftApConfiguration): JSONObject {
        val ssid = if (Build.VERSION.SDK_INT >= 33) {
            cfg.wifiSsid?.bytes?.let { String(it, Charsets.UTF_8) }
        } else cfg.ssid
        val max = runCatching { cfg.javaClass.getMethod("getMaxNumberOfClients").invoke(cfg) as Int }.getOrDefault(0)
        val blocked = runCatching {
            @Suppress("UNCHECKED_CAST")
            (cfg.javaClass.getMethod("getBlockedClientList").invoke(cfg) as List<MacAddress>).map { it.toString() }
        }.getOrDefault(emptyList())
        val band = runCatching { cfg.javaClass.getMethod("getBand").invoke(cfg) as Int }.getOrNull()
        val autoOff = runCatching { cfg.javaClass.getMethod("isAutoShutdownEnabled").invoke(cfg) as Boolean }.getOrNull()
        return JSONObject()
            .put("autoShutdown", autoOff ?: JSONObject.NULL)
            .put("band", band ?: JSONObject.NULL)
            .put("ssid", ssid ?: "")
            .put("passphrase", cfg.passphrase ?: JSONObject.NULL)
            .put("security", cfg.securityType)
            .put("maxClients", max)
            .put("blocked", JSONArray(blocked))
    }

    fun apply(json: JSONObject) {
        val current = current()
        val builderCls = Class.forName("android.net.wifi.SoftApConfiguration\$Builder")
        val b = builderCls.getConstructor(SoftApConfiguration::class.java).newInstance(current)

        val ssid = json.getString("ssid")
        if (Build.VERSION.SDK_INT >= 33) {
            val wifiSsid = android.net.wifi.WifiSsid.fromBytes(ssid.toByteArray(Charsets.UTF_8))
            builderCls.getMethod("setWifiSsid", android.net.wifi.WifiSsid::class.java).invoke(b, wifiSsid)
        } else {
            builderCls.getMethod("setSsid", String::class.java).invoke(b, ssid)
        }

        val pass = if (json.isNull("passphrase")) null else json.getString("passphrase")
        val security = json.optInt("security", 1)
        builderCls.getMethod("setPassphrase", String::class.java, Int::class.javaPrimitiveType)
            .invoke(b, if (security == 0) null else pass, security)

        runCatching {
            builderCls.getMethod("setMaxNumberOfClients", Int::class.javaPrimitiveType)
                .invoke(b, json.optInt("maxClients", 0))
        }.onFailure { Log.w("ViewOnce/Priv", "setMaxNumberOfClients unsupported", it) }

        val blockedJson = json.optJSONArray("blocked") ?: JSONArray()
        val blocked = (0 until blockedJson.length()).map { MacAddress.fromString(blockedJson.getString(it)) }
        runCatching {
            builderCls.getMethod("setBlockedClientList", List::class.java).invoke(b, blocked)
        }.onFailure { Log.w("ViewOnce/Priv", "setBlockedClientList unsupported", it) }

        // Band (e.g. force 2.4 GHz so every guest phone can see the network).
        if (json.has("band") && !json.isNull("band")) {
            runCatching {
                builderCls.getMethod("setBand", Int::class.javaPrimitiveType).invoke(b, json.getInt("band"))
            }.onFailure { Log.w("ViewOnce/Priv", "setBand unsupported", it) }
        }

        // Idle auto-off: a guest phone that sleeps for a few minutes otherwise makes the hotspot
        // switch itself off mid-session (seen after ~6 min with the host phone in a pocket).
        if (json.has("autoShutdown") && !json.isNull("autoShutdown")) {
            runCatching {
                builderCls.getMethod("setAutoShutdownEnabled", Boolean::class.javaPrimitiveType)
                    .invoke(b, json.getBoolean("autoShutdown"))
            }.onFailure { Log.w("ViewOnce/Priv", "setAutoShutdownEnabled unsupported", it) }
        }

        val cfg = builderCls.getMethod("build").invoke(b) as SoftApConfiguration
        val wm = wifiManager()
        val setter = wm.javaClass.methods.firstOrNull { it.name == "setSoftApConfiguration" }
            ?: error("setSoftApConfiguration not found")
        val args: Array<Any?> = when (setter.parameterTypes.size) {
            1 -> arrayOf(cfg)
            else -> arrayOf(cfg, SHELL_PKG)
        }
        val ok = setter.invoke(wm, *args)
        if (ok == false) error("setSoftApConfiguration returned false (permission or invalid config)")
    }
}

/**
 * Starts/stops tethering through ITetheringConnector (the "tethering" binder service), which gives
 * guests real internet via the system's NAT/DHCP, unlike `cmd wifi start-softap`.
 */
internal class TetheringBridge(
    private val binderFor: (String) -> IBinder = ::systemBinder,
    /** The uid the tethering service will see (shell 2000, or root 0 under Sui/root). */
    private val callerUid: () -> Int = { android.os.Process.myUid() },
    /** Set when calling as the app itself (needs WRITE_SETTINGS app-op instead of shell rights). */
    private val callerPkg: String? = null,
) {
    private val SHELL_PKG get() = callerPkg ?: if (callerUid() == 0) "root" else "com.android.shell"
    private val TETHERING_WIFI = 0
    private val LISTENER_DESCRIPTOR = "android.net.IIntResultListener"

    private fun connector(): Any {
        val binder = binderFor("tethering")
        return Class.forName("android.net.ITetheringConnector\$Stub")
            .getMethod("asInterface", IBinder::class.java)
            .invoke(null, binder)!!
    }

    /** Builds an IIntResultListener whose binder records the result code. */
    private fun listener(latch: CountDownLatch, result: IntArray): Any {
        val iface = Class.forName(LISTENER_DESCRIPTOR)
        val binder = object : Binder() {
            override fun onTransact(code: Int, data: Parcel, reply: Parcel?, flags: Int): Boolean {
                if (code == FIRST_CALL_TRANSACTION) {
                    runCatching { data.enforceInterface(LISTENER_DESCRIPTOR) }
                    result[0] = data.readInt()
                    latch.countDown()
                    return true
                }
                return super.onTransact(code, data, reply, flags)
            }
        }
        return Proxy.newProxyInstance(iface.classLoader, arrayOf(iface)) { _, method, args ->
            when (method.name) {
                "asBinder" -> binder
                "onResult" -> { result[0] = args?.get(0) as Int; latch.countDown(); null }
                "hashCode" -> System.identityHashCode(binder)
                "equals" -> false
                "toString" -> "ViewOnceIntResultListener"
                else -> null
            }
        }
    }

    private fun call(methodName: String, firstArg: Any): String {
        val c = connector()
        val m = c.javaClass.methods.firstOrNull { it.name == methodName } ?: error("$methodName not found")
        val latch = CountDownLatch(1)
        val result = intArrayOf(-1)
        val l = listener(latch, result)
        var stringsSeen = 0
        val args = m.parameterTypes.mapIndexed { i, type ->
            when {
                i == 0 -> firstArg
                type == String::class.java -> if (stringsSeen++ == 0) SHELL_PKG else null
                type.name == LISTENER_DESCRIPTOR -> l
                else -> null
            }
        }.toTypedArray()
        m.invoke(c, *args)
        if (!latch.await(8, TimeUnit.SECONDS)) return "tethering: no result within 8s"
        return if (result[0] == 0) "" else "tethering error code ${result[0]}"
    }

    /**
     * Tries the request shapes different OEM builds accept. "Skip the carrier check" needs network-
     * stack rights, which Samsung (One UI 7+) doesn't give the shell, so it answers 14; the plain
     * request then goes through. Error 5 means the radio was still busy switching: wait and retry.
     */
    fun start(): String {
        val errors = mutableListOf<String>()
        for (exempt in if (callerPkg != null) listOf(false) else listOf(true, false)) {
            for (attempt in 0 until 3) {
                val err = startOnce(exempt)
                if (err.isEmpty()) return ""
                errors += err
                val busy = err.endsWith("code 5") || err.contains("no result")
                if (!busy) break
                Thread.sleep(1_500L * (attempt + 1))
            }
        }
        return errors.distinct().joinToString(" / ")
    }

    private fun startOnce(exempt: Boolean): String {
        val reqCls = Class.forName("android.net.TetheringRequestParcel")
        val req = reqCls.getDeclaredConstructor().newInstance()
        fun set(name: String, value: Any?) = runCatching {
            reqCls.getDeclaredField(name).apply { isAccessible = true }.set(req, value)
        }
        set("tetheringType", TETHERING_WIFI)
        set("exemptFromEntitlementCheck", exempt)
        set("showProvisioningUi", false)
        set("connectivityScope", 1) // CONNECTIVITY_SCOPE_GLOBAL (Android 12+)
        // Android 15+ (e.g. One UI 7): the request carries the caller.
        set("uid", callerUid())
        set("packageName", SHELL_PKG)
        return call("startTethering", req)
    }

    fun stop(): String = call("stopTethering", TETHERING_WIFI)
}

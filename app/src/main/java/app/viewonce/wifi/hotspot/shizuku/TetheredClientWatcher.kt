package app.viewonce.wifi.hotspot.shizuku

import android.content.Context
import android.os.Build
import android.os.IBinder
import android.util.Log
import org.lsposed.hiddenapibypass.HiddenApiBypass
import rikka.shizuku.SystemServiceHelper
import java.lang.reflect.Proxy
import java.util.concurrent.Executor
import java.util.function.Supplier

/**
 * Reads guests' device names (the DHCP hostname a phone sends when it joins, e.g. "Redmi-10C" or
 * "Amaras-iPhone") from the tethering service. Uses a TetheringManager whose connector binder is
 * wrapped by Shizuku, so the client list (only given to NETWORK_SETTINGS holders) is delivered.
 * TetheringEventCallback is a system-API *interface*, so a java.lang.reflect.Proxy implements it.
 */
internal class TetheredClientWatcher(
    private val context: Context,
    /** Wraps a system binder so calls carry the engine/Shizuku identity. */
    private val wrap: (IBinder) -> IBinder,
) {

    /**
     * [onNames] receives lowercase MAC -> hostname; [onWifiIface] the Wi-Fi tethering interface
     * the system is actually using (e.g. "wlan1"). Returns an unregister function.
     */
    fun register(
        onNames: (Map<String, String>) -> Unit,
        onWifiIface: (String) -> Unit = {},
        onIps: (Map<String, String>) -> Unit = {},
    ): () -> Unit {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) runCatching { HiddenApiBypass.addHiddenApiExemptions("") }

        val tmClass = Class.forName("android.net.TetheringManager")
        val supplier = Supplier<IBinder> {
            wrap(SystemServiceHelper.getSystemService("tethering") ?: error("tethering service not found"))
        }
        val ctor = tmClass.getDeclaredConstructor(Context::class.java, Supplier::class.java).apply { isAccessible = true }
        val tm = ctor.newInstance(context, supplier)

        val cbClass = Class.forName("android.net.TetheringManager\$TetheringEventCallback")
        val callback = Proxy.newProxyInstance(cbClass.classLoader, arrayOf(cbClass)) { proxy, method, args ->
            when (method.name) {
                "onClientsChanged" -> {
                    runCatching { onNames(namesOf(args?.getOrNull(0))) }
                        .onFailure { Log.w(TAG, "couldn't read tethered clients", it) }
                    runCatching { onIps(ipsOf(args?.getOrNull(0))) }
                    null
                }
                "onTetheredInterfacesChanged" -> {
                    runCatching { wifiIfaceOf(args?.getOrNull(0))?.let(onWifiIface) }
                        .onFailure { Log.w(TAG, "couldn't read tethered interfaces", it) }
                    null
                }
                "hashCode" -> System.identityHashCode(proxy)
                "equals" -> proxy === args?.getOrNull(0)
                "toString" -> "ViewOnceTetheringCallback"
                else -> null
            }
        }
        tmClass.getMethod("registerTetheringEventCallback", Executor::class.java, cbClass)
            .invoke(tm, Executor { it.run() }, callback)
        Log.i(TAG, "tethering client callback registered")
        return {
            runCatching { tmClass.getMethod("unregisterTetheringEventCallback", cbClass).invoke(tm, callback) }
        }
    }

    /**
     * Android 11-13 pass List<String>; 14+ also call with Set<TetheringInterface>
     * (getType() == TETHERING_WIFI (0), getInterface()). Pick the Wi-Fi hotspot one.
     */
    private fun wifiIfaceOf(arg: Any?): String? {
        val items = (arg as? Collection<*>).orEmpty().filterNotNull()
        val typed = items.mapNotNull { item ->
            if (item is String) null
            else runCatching {
                val type = item.javaClass.getMethod("getType").invoke(item) as Int
                val name = item.javaClass.getMethod("getInterface").invoke(item) as String
                if (type == 0) name else null
            }.getOrNull()
        }
        typed.firstOrNull()?.let { Log.i(TAG, "tethering Wi-Fi interface: $it"); return it }
        val name = items.filterIsInstance<String>().firstOrNull { n ->
            !n.startsWith("rndis") && !n.startsWith("usb") && !n.startsWith("bt-pan") && !n.startsWith("ncm") &&
                (n.startsWith("wlan") || n.startsWith("ap") || n.startsWith("swlan") || n.startsWith("softap") || n.contains("wifi"))
        }
        name?.let { Log.i(TAG, "tethering Wi-Fi interface: $it") }
        return name
    }

    /** MAC -> guest IPv4 (AddressInfo.getAddress() is a LinkAddress). */
    private fun ipsOf(clients: Any?): Map<String, String> {
        val out = mutableMapOf<String, String>()
        (clients as? Collection<*>).orEmpty().forEach { c ->
            c ?: return@forEach
            val mac = runCatching { c.javaClass.getMethod("getMacAddress").invoke(c).toString().lowercase() }.getOrNull()
                ?: return@forEach
            val addresses = runCatching { c.javaClass.getMethod("getAddresses").invoke(c) as List<*> }.getOrDefault(emptyList<Any?>())
            addresses.firstNotNullOfOrNull { a ->
                runCatching {
                    val la = a!!.javaClass.getMethod("getAddress").invoke(a) as android.net.LinkAddress
                    (la.address as? java.net.Inet4Address)?.hostAddress
                }.getOrNull()
            }?.let { out[mac] = it }
        }
        return out
    }

    private fun namesOf(clients: Any?): Map<String, String> {
        val out = mutableMapOf<String, String>()
        (clients as? Collection<*>).orEmpty().forEach { c ->
            c ?: return@forEach
            val mac = runCatching { c.javaClass.getMethod("getMacAddress").invoke(c).toString().lowercase() }.getOrNull()
                ?: return@forEach
            val addresses = runCatching { c.javaClass.getMethod("getAddresses").invoke(c) as List<*> }.getOrDefault(emptyList<Any?>())
            val host = addresses.firstNotNullOfOrNull { a ->
                runCatching { a!!.javaClass.getMethod("getHostname").invoke(a) as String? }.getOrNull()?.takeIf { it.isNotBlank() }
            }
            if (host != null) out[mac] = host
        }
        return out
    }

    companion object { private const val TAG = "ViewOnce/Names" }
}

/** "Redmi-Note-12.lan" -> "Redmi Note 12"; "android-3f2a9c1b..." (anonymous default) -> null. */
fun prettyHostname(raw: String?): String? {
    val h = raw?.trim()?.substringBefore('.')?.takeIf { it.isNotBlank() } ?: return null
    if (Regex("^android-[0-9a-f]{8,}$", RegexOption.IGNORE_CASE).matches(h)) return null
    return h.replace('-', ' ').replace('_', ' ').replace(Regex("\\s+"), " ").trim().ifBlank { null }
}

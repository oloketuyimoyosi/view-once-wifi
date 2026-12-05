package app.viewonce.wifi.hotspot.shizuku

import android.content.Context
import android.net.wifi.WifiManager
import android.os.Build
import android.os.IBinder
import android.os.Looper
import android.util.Log
import org.lsposed.hiddenapibypass.HiddenApiBypass
import rikka.shizuku.SystemServiceHelper
import java.lang.reflect.Proxy
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executor

/**
 * Subscribes to the Wi-Fi framework's own list of hotspot clients (the one the Settings hotspot
 * screen shows), via a WifiManager whose IWifiManager binder is wrapped by Shizuku. This is far more
 * reliable than the kernel neighbour table, which on many phones (e.g. MIUI) marks connected
 * clients FAILED until they send traffic.
 *
 * WifiManager.SoftApCallback is a system-API *interface*, so a java.lang.reflect.Proxy can implement it.
 */
internal class SoftApClientWatcher(
    private val context: Context,
    /** Wraps a system binder so calls carry the engine/Shizuku identity. */
    private val wrap: (IBinder) -> IBinder,
) {

    /** Registers; [onClients] receives lowercase MACs. Returns an unregister function. */
    fun register(onClients: (List<String>) -> Unit): () -> Unit {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) runCatching { HiddenApiBypass.addHiddenApiExemptions("") }

        val raw: IBinder = SystemServiceHelper.getSystemService("wifi") ?: error("wifi service not found")
        val iwmClass = Class.forName("android.net.wifi.IWifiManager")
        val iwm = Class.forName("android.net.wifi.IWifiManager\$Stub")
            .getMethod("asInterface", IBinder::class.java)
            .invoke(null, wrap(raw))

        val ctor = WifiManager::class.java.declaredConstructors
            .filter { c -> c.parameterTypes.any { it == iwmClass } }
            .maxByOrNull { it.parameterTypes.size } ?: error("WifiManager constructor not found")
        ctor.isAccessible = true
        val ctorArgs = ctor.parameterTypes.map { t ->
            when {
                Context::class.java.isAssignableFrom(t) -> context
                t == iwmClass -> iwm
                t == Looper::class.java -> Looper.getMainLooper()
                else -> null
            }
        }.toTypedArray()
        val wm = ctor.newInstance(*ctorArgs) as WifiManager

        val callbackClass = Class.forName("android.net.wifi.WifiManager\$SoftApCallback")
        val perInstance = ConcurrentHashMap<String, List<String>>()
        val callback = Proxy.newProxyInstance(callbackClass.classLoader, arrayOf(callbackClass)) { proxy, method, args ->
            when (method.name) {
                "onConnectedClientsChanged" -> {
                    try {
                        if (args != null && args.size == 1) {
                            // Full list across all AP instances.
                            onClients(macsOf(args[0]))
                        } else if (args != null && args.size == 2) {
                            perInstance[args[0]?.toString() ?: "ap"] = macsOf(args[1])
                            onClients(perInstance.values.flatten().distinct())
                        }
                    } catch (t: Throwable) {
                        Log.w(TAG, "client callback failed", t)
                    }
                    null
                }
                "onStateChanged" -> {
                    Log.i(TAG, "soft AP state ${args?.getOrNull(0)}"); null
                }
                "hashCode" -> System.identityHashCode(proxy)
                "equals" -> proxy === args?.getOrNull(0)
                "toString" -> "ViewOnceSoftApCallback"
                else -> null
            }
        }
        WifiManager::class.java.getMethod("registerSoftApCallback", Executor::class.java, callbackClass)
            .invoke(wm, Executor { it.run() }, callback)
        Log.i(TAG, "soft AP client callback registered")
        return {
            runCatching {
                WifiManager::class.java.getMethod("unregisterSoftApCallback", callbackClass).invoke(wm, callback)
            }
        }
    }

    private fun macsOf(list: Any?): List<String> = (list as? List<*>).orEmpty().mapNotNull { client ->
        runCatching {
            client!!.javaClass.getMethod("getMacAddress").invoke(client).toString().lowercase()
        }.getOrNull()
    }

    companion object { private const val TAG = "ViewOnce/Clients" }
}

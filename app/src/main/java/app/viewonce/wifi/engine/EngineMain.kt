package app.viewonce.wifi.engine

import android.os.Binder
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.Parcel
import android.system.Os
import android.util.Log
import org.lsposed.hiddenapibypass.HiddenApiBypass
import java.io.File
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread
import kotlin.system.exitProcess

/**
 * Entry point of the engine process, started with:
 *   CLASSPATH=<this apk> app_process /system/bin --nice-name=viewonce_engine \
 *       app.viewonce.wifi.engine.EngineMain <appUid> <packageName> <versionCode>
 * It runs as the shell user (uid 2000), or root. No Android Context is needed: it only forwards
 * binder calls and runs shell commands, and only for the app uid it was started for.
 */
object EngineMain {
    private const val TAG = "ViewOnceEngine"

    @JvmStatic
    fun main(args: Array<String>) {
        val appUid = args.getOrNull(0)?.toIntOrNull()
        val pkg = args.getOrNull(1)
        val version = args.getOrNull(2)?.toIntOrNull() ?: 0
        if (appUid == null || pkg.isNullOrBlank()) {
            System.err.println("usage: EngineMain <appUid> <packageName> <versionCode>")
            exitProcess(1)
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            runCatching { HiddenApiBypass.addHiddenApiExemptions("") }
        }
        // Survive the shell that started us going away.
        runCatching {
            val sig = Class.forName("sun.misc.Signal")
            val handler = Class.forName("sun.misc.SignalHandler")
            sig.getMethod("handle", sig, handler)
                .invoke(null, sig.getConstructor(String::class.java).newInstance("HUP"), handler.getField("SIG_IGN").get(null))
        }

        Looper.prepareMainLooper()
        val binder = EngineBinder(appUid, version)
        Log.i(TAG, "engine up: uid=${Os.getuid()} pid=${Os.getpid()} for $pkg ($appUid) v$version")

        // Hand our binder to the app whenever its process (re)starts.
        thread(isDaemon = true, name = "engine-deliver") {
            var deliveredPid = -1
            var lastPid = -1
            var missing = 0
            while (true) {
                try {
                    val pid = findAppPid(pkg, lastPid)
                    lastPid = pid
                    if (pid > 0) {
                        missing = 0
                        if (pid != deliveredPid && sendBinder(binder, pkg)) deliveredPid = pid
                    } else {
                        // Quit if the app was uninstalled (its APK, our own code, is gone).
                        if (++missing % 30 == 0 && !apkStillThere()) {
                            Log.i(TAG, "app uninstalled; exiting"); exitProcess(0)
                        }
                    }
                } catch (t: Throwable) {
                    Log.w(TAG, "deliver loop", t)
                }
                Thread.sleep(2_000)
            }
        }
        Looper.loop()
    }

    private fun apkStillThere(): Boolean {
        val cp = System.getProperty("java.class.path") ?: return true
        return cp.split(':').any { File(it).exists() }
    }

    /** The app's main process pid, or -1. Checks the last known pid first (cheap). */
    private fun findAppPid(pkg: String, lastPid: Int): Int {
        if (lastPid > 0 && cmdlineOf(lastPid) == pkg) return lastPid
        val dirs = File("/proc").list() ?: return -1
        for (d in dirs) {
            val pid = d.toIntOrNull() ?: continue
            if (cmdlineOf(pid) == pkg) return pid
        }
        return -1
    }

    private fun cmdlineOf(pid: Int): String? = try {
        val raw = File("/proc/$pid/cmdline").readBytes()
        val end = raw.indexOf(0).let { if (it < 0) raw.size else it }
        String(raw, 0, end)
    } catch (_: Throwable) {
        null
    }

    private fun activityManager(): Any {
        val sm = Class.forName("android.os.ServiceManager")
        val raw = sm.getMethod("getService", String::class.java).invoke(null, "activity") as IBinder
        return Class.forName("android.app.IActivityManager\$Stub")
            .getMethod("asInterface", IBinder::class.java).invoke(null, raw)!!
    }

    /**
     * Calls our app's [EngineProvider] ("<pkg>.engine") with the binder in a Bundle, the same
     * hand-off Shizuku's server uses. Method signatures differ across Android versions, so the
     * arguments are matched by type.
     */
    private fun sendBinder(binder: IBinder, pkg: String): Boolean {
        val authority = pkg + EngineProtocol.PROVIDER_SUFFIX
        val am = activityManager()
        val get = am.javaClass.methods.firstOrNull { it.name == "getContentProviderExternal" }
            ?: error("getContentProviderExternal not found")
        var strings = 0
        val getArgs = get.parameterTypes.map { t ->
            when (t) {
                String::class.java -> if (strings++ == 0) authority else TAG
                Int::class.javaPrimitiveType -> 0 // user 0
                else -> null // IBinder token
            }
        }.toTypedArray()
        val holder = get.invoke(am, *getArgs) ?: run {
            Log.w(TAG, "provider $authority not found"); return false
        }
        try {
            val provider = holder.javaClass.getField("provider").get(holder) ?: error("provider is null")
            // Pick the fullest overload: older compat overloads (e.g. call(pkg, method, arg, extras)
            // on Android 12+) pass "unknown" as the authority, which the provider rejects.
            val call = provider.javaClass.methods
                .filter { it.name == "call" && it.parameterTypes.lastOrNull() == Bundle::class.java }
                .maxByOrNull { it.parameterTypes.size }
                ?: error("IContentProvider.call not found")
            val extras = Bundle().apply { putBinder(EngineProtocol.KEY_BINDER, binder) }
            val types = call.parameterTypes
            val stringCount = types.count { it == String::class.java }
            val hasAttribution = types.any { it.name == "android.content.AttributionSource" }
            val shellPkg = if (Os.getuid() == 0) null else "com.android.shell"
            val stringValues: List<String?> = when {
                hasAttribution -> listOf(authority, EngineProtocol.METHOD_SEND_BINDER, null)
                stringCount >= 5 -> listOf(shellPkg, null, authority, EngineProtocol.METHOD_SEND_BINDER, null)
                stringCount == 4 -> listOf(shellPkg, authority, EngineProtocol.METHOD_SEND_BINDER, null)
                else -> listOf(shellPkg, EngineProtocol.METHOD_SEND_BINDER, null)
            }
            var si = 0
            val callArgs = types.map { t ->
                when {
                    t == String::class.java -> stringValues.getOrNull(si++)
                    t == Bundle::class.java -> extras
                    t.name == "android.content.AttributionSource" -> attributionSource(shellPkg)
                    else -> null
                }
            }.toTypedArray()
            call.invoke(provider, *callArgs)
            Log.i(TAG, "binder delivered to $pkg")
            return true
        } finally {
            runCatching {
                val rmUser = am.javaClass.methods.firstOrNull { it.name == "removeContentProviderExternalAsUser" }
                if (rmUser != null) rmUser.invoke(am, authority, null, 0)
                else am.javaClass.methods.first { it.name == "removeContentProviderExternal" }.invoke(am, authority, null)
            }
        }
    }

    private fun attributionSource(shellPkg: String?): Any {
        val builderCls = Class.forName("android.content.AttributionSource\$Builder")
        val b = builderCls.getConstructor(Int::class.javaPrimitiveType).newInstance(Os.getuid())
        builderCls.getMethod("setPackageName", String::class.java).invoke(b, shellPkg)
        return builderCls.getMethod("build").invoke(b)!!
    }
}

/** The engine's binder. Only the app uid it was started for (and its own uid) may use it. */
internal class EngineBinder(private val appUid: Int, private val version: Int) : Binder() {

    override fun onTransact(code: Int, data: Parcel, reply: Parcel?, flags: Int): Boolean {
        if (code == IBinder.INTERFACE_TRANSACTION) {
            reply?.writeString(EngineProtocol.DESCRIPTOR); return true
        }
        val caller = Binder.getCallingUid()
        if (caller != appUid && caller != Os.getuid()) {
            Log.w("ViewOnceEngine", "refused uid $caller")
            return false
        }
        return when (code) {
            EngineProtocol.TRANSACT_REMOTE -> {
                data.enforceInterface(EngineProtocol.DESCRIPTOR)
                val target = data.readStrongBinder()
                val targetCode = data.readInt()
                val targetFlags = data.readInt()
                val forwarded = Parcel.obtain()
                try {
                    forwarded.appendFrom(data, data.dataPosition(), data.dataAvail())
                    val id = Binder.clearCallingIdentity()
                    try {
                        target.transact(targetCode, forwarded, reply, targetFlags)
                    } finally {
                        Binder.restoreCallingIdentity(id)
                    }
                } finally {
                    forwarded.recycle()
                }
                true
            }
            EngineProtocol.EXEC -> {
                data.enforceInterface(EngineProtocol.DESCRIPTOR)
                val cmd = data.readString() ?: ""
                reply?.writeString(exec(cmd))
                true
            }
            EngineProtocol.INFO -> {
                data.enforceInterface(EngineProtocol.DESCRIPTOR)
                reply?.writeInt(version)
                reply?.writeInt(Os.getuid())
                reply?.writeInt(Os.getpid())
                true
            }
            EngineProtocol.EXIT -> {
                data.enforceInterface(EngineProtocol.DESCRIPTOR)
                reply?.writeInt(0)
                Handler(Looper.getMainLooper()).postDelayed({ exitProcess(0) }, 300)
                true
            }
            else -> super.onTransact(code, data, reply, flags)
        }
    }

    private fun exec(command: String): String = try {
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
}

package app.viewonce.wifi.hotspot.shizuku

import android.os.Build
import android.os.IBinder
import android.util.Log
import org.json.JSONObject
import org.lsposed.hiddenapibypass.HiddenApiBypass
import rikka.shizuku.Shizuku
import rikka.shizuku.ShizukuBinderWrapper
import rikka.shizuku.SystemServiceHelper
import java.util.concurrent.TimeUnit

/**
 * The privileged operations the Shizuku backend needs, behind one interface so they can run either
 * directly in the app process (primary) or inside a Shizuku UserService helper (fallback).
 * String results follow the AIDL contract in IPrivilegedService.aidl.
 */
internal interface PrivOps {
    val route: String
    fun uid(): Int
    fun exec(command: String): String
    fun readSoftApConfig(): String
    fun applySoftApConfig(json: String): String
    fun startTethering(): String
    fun stopTethering(): String
}

/**
 * Who carries our privileged calls: the built-in engine (default) or Shizuku (if the user has it).
 * Both forward system-service binder transactions with their shell/root identity and run shell
 * commands; everything above this works the same either way.
 */
internal interface PrivChannel {
    val route: String
    fun uid(): Int
    fun wrap(binder: IBinder): IBinder
    /** `sh -c` output followed by a final "__exit=<code>" line. */
    fun exec(command: String): String
}

internal object EngineChannel : PrivChannel {
    override val route = "built-in engine"
    override fun uid(): Int = app.viewonce.wifi.engine.Engine.remoteUid
    override fun wrap(binder: IBinder): IBinder = app.viewonce.wifi.engine.Engine.wrap(binder)
    override fun exec(command: String): String = try {
        app.viewonce.wifi.engine.Engine.exec(command)
    } catch (t: Throwable) {
        "${t.javaClass.simpleName}: ${t.message}\n__exit=127"
    }
}

internal object ShizukuChannel : PrivChannel {
    override val route = "Shizuku"
    override fun uid(): Int = Shizuku.getUid()
    override fun wrap(binder: IBinder): IBinder = ShizukuBinderWrapper(binder)

    override fun exec(command: String): String = try {
        val p = newProcess(arrayOf("sh", "-c", command))
        val out = StringBuilder()
        val err = StringBuilder()
        val t1 = Thread { runCatching { out.append(p.inputStream.bufferedReader().readText()) } }
        val t2 = Thread { runCatching { err.append(p.errorStream.bufferedReader().readText()) } }
        t1.start(); t2.start()
        // ShizukuRemoteProcess only implements the blocking waitFor(); its timed variant polls
        // exitValue(), which throws IllegalArgumentException ("process hasn't exited"). So wait on
        // a helper thread and apply our own 15 s timeout.
        val waiter = Thread { runCatching { p.waitFor() } }
        waiter.start()
        waiter.join(15_000)
        val finished = !waiter.isAlive
        if (!finished) runCatching { p.destroy() }
        t1.join(1_000); t2.join(1_000)
        val code = if (finished) runCatching { p.exitValue() }.getOrDefault(-1) else 124
        out.toString() + err.toString() + "\n__exit=" + code
    } catch (t: Throwable) {
        "${t.javaClass.simpleName}: ${t.message}\n__exit=127"
    }

    /** Shizuku.newProcess is private in API 13 but still the supported remote-process entry. */
    private fun newProcess(cmd: Array<String>): Process {
        val m = Shizuku::class.java.getDeclaredMethod(
            "newProcess", Array<String>::class.java, Array<String>::class.java, String::class.java,
        )
        m.isAccessible = true
        return m.invoke(null, cmd, null, null) as Process
    }
}

/** Looks up a system service binder from the app process (hidden API, allowed via the bypass). */
internal fun appSystemBinder(name: String): IBinder =
    SystemServiceHelper.getSystemService(name) ?: error("system service '$name' not found")

/**
 * Direct route: system binders are wrapped by the [channel], so every transaction is executed with
 * its (shell/root) identity. No helper process of our own is needed.
 */
internal class DirectOps(private val channel: PrivChannel) : PrivOps {
    override val route = "direct (${channel.route})"

    init {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            runCatching { HiddenApiBypass.addHiddenApiExemptions("") }
                .onFailure { Log.w(TAG, "hidden API exemption failed", it) }
        }
    }

    private val binderFor: (String) -> IBinder = { name -> channel.wrap(appSystemBinder(name)) }
    private val softAp = SoftApBridge(binderFor)
    private val tether = TetheringBridge(binderFor, callerUid = { channel.uid().takeIf { it >= 0 } ?: 2000 })

    override fun uid(): Int = channel.uid()

    override fun exec(command: String): String = channel.exec(command)

    override fun readSoftApConfig(): String = try {
        softAp.toJson(softAp.current()).toString()
    } catch (t: Throwable) {
        "error:" + describeError(t)
    }

    override fun applySoftApConfig(json: String): String = try {
        softAp.apply(JSONObject(json)); ""
    } catch (t: Throwable) {
        describeError(t)
    }

    override fun startTethering(): String = try { tether.start() } catch (t: Throwable) { describeError(t) }
    override fun stopTethering(): String = try { tether.stop() } catch (t: Throwable) { describeError(t) }

    companion object {
        private const val TAG = "ViewOnce/Direct"
    }
}

/** Fallback route: the same calls inside the Shizuku UserService helper process. */
internal class HelperOps(private val s: IPrivilegedService) : PrivOps {
    override val route = "helper (Shizuku UserService)"
    override fun uid() = s.uid()
    override fun exec(command: String): String = s.exec(command)
    override fun readSoftApConfig(): String = s.readSoftApConfig()
    override fun applySoftApConfig(json: String): String = s.applySoftApConfig(json)
    override fun startTethering(): String = s.startTethering()
    override fun stopTethering(): String = s.stopTethering()
}

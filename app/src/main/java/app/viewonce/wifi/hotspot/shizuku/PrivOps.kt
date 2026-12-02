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
 * Direct route: system binders are wrapped with [ShizukuBinderWrapper], so every transaction is
 * forwarded by the Shizuku server and executed with its (shell/root) identity. Shell commands use
 * Shizuku's remote process. No helper process, so it doesn't depend on the Shizuku *app* being
 * awake, which MIUI/HyperOS and other aggressive OEM battery managers often prevent.
 */
internal class DirectOps : PrivOps {
    override val route = "direct (ShizukuBinderWrapper)"

    init {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            runCatching { HiddenApiBypass.addHiddenApiExemptions("") }
                .onFailure { Log.w(TAG, "hidden API exemption failed", it) }
        }
    }

    private val binderFor: (String) -> IBinder = { name ->
        val raw = SystemServiceHelper.getSystemService(name) ?: error("system service '$name' not found")
        ShizukuBinderWrapper(raw)
    }
    private val softAp = SoftApBridge(binderFor)
    private val tether = TetheringBridge(binderFor, callerUid = { runCatching { Shizuku.getUid() }.getOrDefault(2000) })

    override fun uid(): Int = Shizuku.getUid()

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

        /** Shizuku.newProcess is private in API 13 but still the supported remote-process entry. */
        private fun newProcess(cmd: Array<String>): Process {
            val m = Shizuku::class.java.getDeclaredMethod(
                "newProcess", Array<String>::class.java, Array<String>::class.java, String::class.java,
            )
            m.isAccessible = true
            return m.invoke(null, cmd, null, null) as Process
        }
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

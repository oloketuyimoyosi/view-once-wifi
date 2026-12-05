package app.viewonce.wifi.engine

import android.content.ContentProvider
import android.content.ContentValues
import android.content.Context
import android.database.Cursor
import android.net.Uri
import android.os.Binder
import android.os.Bundle
import android.os.IBinder
import android.os.IInterface
import android.os.Parcel
import android.util.Log
import app.viewonce.wifi.BuildConfig
import app.viewonce.wifi.hotspot.shizuku.ShellParsers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withTimeoutOrNull
import java.io.File
import java.io.FileDescriptor
import java.util.concurrent.CopyOnWriteArrayList

/** App-side handle on the built-in engine. Thread-safe. */
object Engine {
    private const val TAG = "ViewOnce/Engine"

    @Volatile private var binder: IBinder? = null
    @Volatile var remoteUid: Int = -1
        private set
    @Volatile var remoteVersion: Int = -1
        private set

    private val onReady = CopyOnWriteArrayList<() -> Unit>()
    private val onDead = CopyOnWriteArrayList<() -> Unit>()

    fun isReady(): Boolean = binder?.let { it.isBinderAlive && it.pingBinder() } == true

    fun addReadyListener(l: () -> Unit) { onReady += l }
    fun addDeadListener(l: () -> Unit) { onDead += l }
    fun removeReadyListener(l: () -> Unit) { onReady -= l }
    fun removeDeadListener(l: () -> Unit) { onDead -= l }

    /** Called by [EngineProvider] when the engine hands us its binder. */
    internal fun onBinderReceived(b: IBinder) {
        if (b === binder && isReady()) return
        val info = runCatching { info(b) }.onFailure { Log.w(TAG, "engine info failed", it) }.getOrNull() ?: return
        binder = b
        remoteVersion = info[0]
        remoteUid = info[1]
        Log.i(TAG, "engine connected: version=${info[0]} uid=${info[1]} pid=${info[2]}")
        runCatching {
            b.linkToDeath({
                if (binder === b) {
                    binder = null
                    Log.w(TAG, "engine died")
                    onDead.forEach { runCatching { it() } }
                }
            }, 0)
        }
        onReady.forEach { runCatching { it() } }
    }

    suspend fun awaitReady(timeoutMs: Long): Boolean =
        withTimeoutOrNull(timeoutMs) { while (!isReady()) delay(250); true } ?: false

    private fun require(): IBinder = binder?.takeIf { it.isBinderAlive }
        ?: throw IllegalStateException("The View-Once helper isn't running")

    private fun info(b: IBinder): IntArray {
        val data = Parcel.obtain(); val reply = Parcel.obtain()
        try {
            data.writeInterfaceToken(EngineProtocol.DESCRIPTOR)
            if (!b.transact(EngineProtocol.INFO, data, reply, 0)) error("engine refused INFO")
            return intArrayOf(reply.readInt(), reply.readInt(), reply.readInt())
        } finally {
            data.recycle(); reply.recycle()
        }
    }

    /** Runs `sh -c` in the engine. Output ends with "\n__exit=<code>", like the Shizuku route. */
    fun exec(command: String): String {
        val data = Parcel.obtain(); val reply = Parcel.obtain()
        try {
            data.writeInterfaceToken(EngineProtocol.DESCRIPTOR)
            data.writeString(command)
            if (!require().transact(EngineProtocol.EXEC, data, reply, 0)) error("engine refused EXEC")
            return reply.readString() ?: "\n__exit=127"
        } finally {
            data.recycle(); reply.recycle()
        }
    }

    /** Stops the engine (used before starting a newer one). */
    fun stop() {
        val b = binder ?: return
        val data = Parcel.obtain(); val reply = Parcel.obtain()
        runCatching {
            data.writeInterfaceToken(EngineProtocol.DESCRIPTOR)
            b.transact(EngineProtocol.EXIT, data, reply, 0)
        }
        data.recycle(); reply.recycle()
    }

    /** A system-service binder whose calls run with the engine's identity. */
    fun wrap(original: IBinder): IBinder = EngineBinderWrapper(original)

    internal fun transactRemote(original: IBinder, code: Int, data: Parcel, reply: Parcel?, flags: Int): Boolean {
        val forwarded = Parcel.obtain()
        try {
            forwarded.writeInterfaceToken(EngineProtocol.DESCRIPTOR)
            forwarded.writeStrongBinder(original)
            forwarded.writeInt(code)
            forwarded.writeInt(flags)
            forwarded.appendFrom(data, 0, data.dataSize())
            return require().transact(EngineProtocol.TRANSACT_REMOTE, forwarded, reply, 0)
        } finally {
            forwarded.recycle()
        }
    }
}

/** Same idea as Shizuku's ShizukuBinderWrapper: every transaction is forwarded via the engine. */
internal class EngineBinderWrapper(private val original: IBinder) : IBinder {
    override fun getInterfaceDescriptor(): String? = original.interfaceDescriptor
    override fun pingBinder(): Boolean = original.pingBinder()
    override fun isBinderAlive(): Boolean = original.isBinderAlive
    override fun queryLocalInterface(descriptor: String): IInterface? = null
    override fun dump(fd: FileDescriptor, args: Array<out String>?) = original.dump(fd, args)
    override fun dumpAsync(fd: FileDescriptor, args: Array<out String>?) = original.dumpAsync(fd, args)
    override fun transact(code: Int, data: Parcel, reply: Parcel?, flags: Int): Boolean =
        Engine.transactRemote(original, code, data, reply, flags)
    override fun linkToDeath(recipient: IBinder.DeathRecipient, flags: Int) = original.linkToDeath(recipient, flags)
    override fun unlinkToDeath(recipient: IBinder.DeathRecipient, flags: Int): Boolean = original.unlinkToDeath(recipient, flags)
}

/**
 * Receives the engine's binder. Exported but guarded by a signature-level permission that only the
 * system and the shell hold, and the caller uid is checked again here (shell 2000 or root 0).
 */
class EngineProvider : ContentProvider() {
    override fun onCreate(): Boolean = true

    override fun call(method: String, arg: String?, extras: Bundle?): Bundle? {
        if (method != EngineProtocol.METHOD_SEND_BINDER) return null
        val uid = Binder.getCallingUid()
        if (uid != 0 && uid != 2000) {
            Log.w("ViewOnce/Engine", "binder hand-off refused from uid $uid")
            return null
        }
        val b = extras?.getBinder(EngineProtocol.KEY_BINDER) ?: return null
        Engine.onBinderReceived(b)
        return Bundle()
    }

    override fun query(uri: Uri, projection: Array<out String>?, selection: String?, selectionArgs: Array<out String>?, sortOrder: String?): Cursor? = null
    override fun getType(uri: Uri): String? = null
    override fun insert(uri: Uri, values: ContentValues?): Uri? = null
    override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?): Int = 0
    override fun update(uri: Uri, values: ContentValues?, selection: String?, selectionArgs: Array<out String>?): Int = 0
}

/** Builds the shell command that starts the engine (run over Wireless debugging or from a PC). */
object EngineStarter {
    /**
     * One shell line: stops any older engine, then starts ours detached from the shell.
     * - No `nohup`: some phones (HyperOS 2) only have a shell alias by that name, which fails in
     *   scripts. `setsid` already detaches us, and the engine ignores SIGHUP itself.
     * - `sleep 2` at the end: some adbd versions kill everything the shell started as soon as the
     *   shell exits, before `setsid` has moved the engine into its own session.
     */
    fun command(context: Context): String {
        val apk = context.applicationInfo.sourceDir
        val uid = context.applicationInfo.uid
        val pkg = context.packageName
        val proc = EngineProtocol.PROCESS_NAME
        return "for p in \$(pidof $proc 2>/dev/null); do kill \$p; done; " +
            "S=\$(command -v setsid); " +
            "CLASSPATH=${ShellParsers.shellQuote(apk)} \$S app_process /system/bin --nice-name=$proc " +
            "${EngineMain::class.java.name} $uid $pkg ${BuildConfig.VERSION_CODE} </dev/null >/dev/null 2>&1 & sleep 2"
    }

    /**
     * Writes start.sh to the app's external files folder, so a PC can start the engine with
     * `adb shell sh /sdcard/Android/data/<pkg>/files/start.sh`. Returns that adb command.
     */
    fun writePcScript(context: Context): String? = runCatching {
        val dir = context.getExternalFilesDir(null) ?: return null
        File(dir, "start.sh").writeText("#!/system/bin/sh\n" + command(context) + "\necho \"View-Once helper started\"\n")
        "adb shell sh /sdcard/Android/data/${context.packageName}/files/start.sh"
    }.getOrNull()
}

package app.viewonce.wifi.engine

import android.os.IBinder

/**
 * The built-in privileged engine ("View-Once helper"): a tiny process started once over Wireless
 * debugging (or USB) that runs as the shell user, like Shizuku's server, but bundled in this app.
 * It hands its binder to our [EngineProvider]; the app then routes system-service calls through it.
 */
internal object EngineProtocol {
    const val DESCRIPTOR = "app.viewonce.wifi.IEngine"
    const val PROCESS_NAME = "viewonce_engine" // 15 chars: fits the kernel's process-name limit

    /** Forward a binder transaction to a system service with the engine's (shell) identity. */
    const val TRANSACT_REMOTE = IBinder.FIRST_CALL_TRANSACTION + 0
    /** Run `sh -c <string>`; reply: output + "\n__exit=<code>". */
    const val EXEC = IBinder.FIRST_CALL_TRANSACTION + 1
    /** Reply: int version, int uid, int pid. */
    const val INFO = IBinder.FIRST_CALL_TRANSACTION + 2
    /** Ask the engine to quit. */
    const val EXIT = IBinder.FIRST_CALL_TRANSACTION + 3

    const val PROVIDER_SUFFIX = ".engine"
    const val METHOD_SEND_BINDER = "sendEngineBinder"
    const val KEY_BINDER = "binder"
}

package app.viewonce.wifi

import android.content.Context
import android.util.Log
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Small persistent diagnostics log (files/diag.log, last ~300 lines). MIUI and other phones churn
 * through logcat in minutes, so the data/hotspot path also writes here; it can be read later with
 * `adb shell run-as app.viewonce.wifi cat files/diag.log` or from Settings → Diagnostics.
 * Contains no passwords or personal data, only technical events.
 */
object DiagLog {
    private var file: File? = null
    private val fmt = SimpleDateFormat("MM-dd HH:mm:ss", Locale.US)

    fun init(context: Context) {
        file = File(context.filesDir, "diag.log")
    }

    @Synchronized
    fun log(tag: String, message: String) {
        Log.i("ViewOnce/$tag", message)
        val f = file ?: return // not initialised (e.g. JVM unit tests)
        runCatching {
            f.appendText("${fmt.format(Date())} [$tag] $message\n")
            if (f.length() > 64_000) {
                val keep = f.readLines().takeLast(300)
                f.writeText(keep.joinToString("\n", postfix = "\n"))
            }
        }
    }

    @Synchronized
    fun read(): String = runCatching { file?.readText() }.getOrNull().orEmpty()
}

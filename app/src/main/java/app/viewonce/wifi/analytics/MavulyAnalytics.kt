package app.viewonce.wifi.analytics

import android.content.Context
import android.util.Log
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.ProcessLifecycleOwner
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.util.UUID

/**
 * Mavuly Hackathon app-tracking SDK (session + heartbeat), implemented from the organisers' spec:
 *
 *   1. When the app opens:      POST {BASE}/session-start  { appKey, deviceId } -> { sessionId, status }
 *   2. Every 30–60 s while open: POST {BASE}/heartbeat     { sessionId }        -> { sessionId, status }
 *
 * "Open" = the app is in the foreground (ProcessLifecycleOwner ON_START .. ON_STOP). The device id
 * is a random UUID created once and kept in app storage, so it is stable between launches without
 * using any hardware identifier. Network failures never affect the app: we back off and retry.
 * Their limit is 60 requests/minute per IP; we send ~1.3/minute.
 */
class MavulyAnalytics(private val context: Context, private val scope: CoroutineScope) : DefaultLifecycleObserver {

    private val prefs = context.getSharedPreferences("analytics", Context.MODE_PRIVATE)
    private var job: Job? = null

    /** Stable per-install id (UUID). */
    val deviceId: String
        get() = prefs.getString(KEY_DEVICE_ID, null)
            ?: UUID.randomUUID().toString().also { prefs.edit().putString(KEY_DEVICE_ID, it).apply() }

    /** Call once from Application.onCreate (main thread). */
    fun install() {
        ProcessLifecycleOwner.get().lifecycle.addObserver(this)
    }

    override fun onStart(owner: LifecycleOwner) {
        job?.cancel()
        job = scope.launch(Dispatchers.IO) { runWhileOpen() }
    }

    override fun onStop(owner: LifecycleOwner) {
        job?.cancel()
        job = null
    }

    private suspend fun runWhileOpen() {
        var sessionId: String? = null
        var retryMs = RETRY_START_MS
        while (kotlinx.coroutines.currentCoroutineContext().isActive) {
            if (sessionId == null) {
                sessionId = startSession()
                if (sessionId == null) {
                    delay(retryMs)
                    retryMs = (retryMs * 2).coerceAtMost(RETRY_MAX_MS)
                    continue
                }
                retryMs = RETRY_START_MS
            }
            delay(HEARTBEAT_MS)
            when (heartbeat(sessionId)) {
                Result.OK -> Unit
                Result.REJECTED -> sessionId = null // session unknown/expired: open a new one
                Result.NETWORK -> Unit              // keep the session, try again next beat
            }
        }
    }

    private fun startSession(): String? {
        val body = JSONObject().put("appKey", APP_KEY).put("deviceId", deviceId)
        val r = post("$BASE/session-start", body) ?: return null
        val id = r.second?.optString("sessionId").orEmpty()
        val ok = r.first in 200..299 && r.second?.optString("status") == "ok" && id.isNotEmpty()
        Log.i(TAG, if (ok) "session started" else "session-start refused: HTTP ${r.first}")
        return if (ok) id else null
    }

    private fun heartbeat(sessionId: String): Result {
        val r = post("$BASE/heartbeat", JSONObject().put("sessionId", sessionId)) ?: return Result.NETWORK
        val ok = r.first in 200..299 && r.second?.optString("status") == "ok"
        if (!ok) Log.i(TAG, "heartbeat refused: HTTP ${r.first}")
        return when {
            ok -> Result.OK
            r.first == 429 || r.first >= 500 -> Result.NETWORK // rate limit / server hiccup: just retry
            else -> Result.REJECTED
        }
    }

    /** POSTs JSON; returns (HTTP code, parsed body or null), or null on network failure. */
    private fun post(url: String, json: JSONObject): Pair<Int, JSONObject?>? = try {
        val c = (URL(url).openConnection() as HttpURLConnection).apply {
            requestMethod = "POST"
            connectTimeout = 10_000
            readTimeout = 10_000
            doOutput = true
            setRequestProperty("Content-Type", "application/json")
            setRequestProperty("Accept", "application/json")
        }
        try {
            c.outputStream.use { it.write(json.toString().toByteArray(Charsets.UTF_8)) }
            val code = c.responseCode
            val stream = if (code in 200..299) c.inputStream else c.errorStream
            val text = stream?.bufferedReader()?.use { it.readText() }.orEmpty()
            code to runCatching { JSONObject(text) }.getOrNull()
        } finally {
            c.disconnect()
        }
    } catch (t: Throwable) {
        Log.i(TAG, "network: ${t.javaClass.simpleName}")
        null
    }

    private enum class Result { OK, REJECTED, NETWORK }

    companion object {
        private const val TAG = "ViewOnce/Analytics"
        const val BASE = "https://api.mavuly.com/api/v1/hackathon/sdk"
        /** Publishable key; the organisers state it is safe to ship in app code. */
        const val APP_KEY = "pk_live_bcd1bedcabcb0fbc72a58a8c01cf0872"
        private const val KEY_DEVICE_ID = "device_id"
        const val HEARTBEAT_MS = 45_000L          // spec: every 30–60 s
        private const val RETRY_START_MS = 30_000L
        private const val RETRY_MAX_MS = 5 * 60_000L
    }
}

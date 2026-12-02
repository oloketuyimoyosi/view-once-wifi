package app.viewonce.wifi.session

import app.viewonce.wifi.hotspot.BackendException
import app.viewonce.wifi.hotspot.Capability
import app.viewonce.wifi.hotspot.HotspotBackend
import app.viewonce.wifi.hotspot.HotspotConfig
import app.viewonce.wifi.hotspot.ManualBackend
import app.viewonce.wifi.storage.SessionStore
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

sealed interface RestoreResult {
    data object Restored : RestoreResult
    data object AlreadyClean : RestoreResult
    /** Details restored, but this phone won't let us flip the hotspot switch: the user must. */
    data class RestoredNeedsToggle(val turnOn: Boolean) : RestoreResult
    /** Manual-mode session: the user has to switch the hotspot back themselves. */
    data class NeedsManual(val original: HotspotConfig) : RestoreResult
    data class Failed(val message: String, val original: HotspotConfig) : RestoreResult
}

/**
 * The #1 correctness requirement: never lose the user's real hotspot. Idempotent (no record means
 * nothing to do), serialised by a mutex, retried with exponential backoff.
 */
class RestoreManager(
    private val store: SessionStore,
    private val backendById: (String) -> HotspotBackend?,
    private val sleep: suspend (Long) -> Unit = { delay(it) },
    private val maxAttempts: Int = 5,
    private val firstBackoffMs: Long = 1_000,
    private val attemptTimeoutMs: Long = 40_000,
) {
    private val mutex = Mutex()

    suspend fun hasPendingRestore(): Boolean = store.loadRecord() != null

    /**
     * [turnOff]: after restoring the user's own name/password, switch the hotspot off instead of
     * restarting it (Settings → "Turn hotspot off when I end").
     */
    suspend fun restoreIfNeeded(restartHotspot: Boolean = true, turnOff: Boolean = false): RestoreResult = mutex.withLock {
        val record = store.loadRecord() ?: return@withLock RestoreResult.AlreadyClean
        val backend = backendById(record.backendId)
        if (backend == null || backend.id == ManualBackend.ID) {
            return@withLock RestoreResult.NeedsManual(record.original)
        }
        var lastError: Throwable? = null
        var toggleNeeded: Boolean? = null
        for (attempt in 0 until maxAttempts) {
            try {
                if (!backend.isAvailable()) throw BackendException("${backend.displayName} isn't running")
                // Each attempt is bounded so a hung backend can't freeze the restore forever.
                kotlinx.coroutines.withTimeoutOrNull(attemptTimeoutMs) {
                    backend.applyConfig(record.original)
                    // Best effort: never let this block getting the user's hotspot back.
                    runCatching { backend.setMeteringMode(false) }
                    var toggle: Boolean? = null
                    if (Capability.START_STOP in backend.capabilities()) {
                        try {
                            if (turnOff) backend.stopHotspot()          // guests dropped, hotspot off
                            else if (restartHotspot) backend.startHotspot() // restart: broadcasts the original SSID
                        } catch (e: app.viewonce.wifi.hotspot.HotspotToggleRequired) {
                            toggle = e.turnOn
                        }
                    }
                    toggleNeeded = toggle
                    true
                } ?: throw BackendException("${backend.displayName} didn't respond in time")
                store.clearRecord()
                toggleNeeded?.let { return@withLock RestoreResult.RestoredNeedsToggle(it) }
                return@withLock RestoreResult.Restored
            } catch (c: CancellationException) {
                throw c
            } catch (e: Exception) {
                lastError = e
                if (attempt < maxAttempts - 1) sleep(firstBackoffMs shl attempt)
            }
        }
        RestoreResult.Failed(lastError?.message ?: "Unknown error", record.original)
    }

    /** A start was abandoned before anything was sent to the hotspot: nothing to put back. */
    suspend fun discardUntouchedRecord() = mutex.withLock { store.clearRecord() }

    /** Manual mode: the user confirms they switched back. */
    suspend fun confirmManualRestore() = mutex.withLock { store.clearRecord() }
}

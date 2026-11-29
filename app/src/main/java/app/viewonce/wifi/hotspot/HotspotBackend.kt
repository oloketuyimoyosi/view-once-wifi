package app.viewonce.wifi.hotspot

import kotlinx.coroutines.flow.Flow

/**
 * One way of controlling the phone's tethered hotspot. Implementations: Shizuku (privileged),
 * Manual (the user applies settings themselves), Fake (demo, UI work).
 */
interface HotspotBackend {
    val id: String
    val displayName: String

    suspend fun isAvailable(): Boolean
    suspend fun capabilities(): Set<Capability>

    /** Null if unsupported by this backend. */
    suspend fun readConfig(): HotspotConfig?

    /** Applies SSID, passphrase, security, maxClients and blockedMacs. Throws on failure. */
    suspend fun applyConfig(config: HotspotConfig)

    /** Starts (or restarts, if already on) the tethered hotspot with the last applied config. */
    suspend fun startHotspot()
    suspend fun stopHotspot()

    /** Emits the current list of connected clients each time it is polled. */
    fun connectedClients(): Flow<List<Client>>

    suspend fun blockClient(mac: String)

    /** rx+tx bytes on the hotspot interface, or null if unreadable. */
    suspend fun interfaceBytes(): Long?

    /** Exact per-client bytes keyed by MAC, or null if unsupported. */
    suspend fun perClientBytes(): Map<String, Long>?
}

class BackendException(message: String, cause: Throwable? = null) : Exception(message, cause)

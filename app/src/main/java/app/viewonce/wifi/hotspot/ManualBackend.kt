package app.viewonce.wifi.hotspot

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.withContext
import java.io.File

/**
 * Backend E: always available. The app generates credentials and the QR; the user pastes them into
 * the system hotspot screen. No client list, no blocking; data use is best effort.
 */
class ManualBackend : HotspotBackend {
    override val id = ID
    override val displayName = "Manual mode"

    override suspend fun isAvailable() = true
    override suspend fun capabilities(): Set<Capability> = emptySet()
    override suspend fun readConfig(): HotspotConfig? = null

    /** Nothing to do: the UI walks the user through applying it. */
    override suspend fun applyConfig(config: HotspotConfig) = Unit
    override suspend fun startHotspot() = Unit
    override suspend fun stopHotspot() = Unit
    override fun connectedClients(): Flow<List<Client>> = emptyFlow()
    override suspend fun blockClient(mac: String) = Unit

    /** Most devices block sysfs net stats for normal apps (SELinux); we try anyway. */
    override suspend fun interfaceBytes(): Long? = withContext(Dispatchers.IO) {
        for (iface in COMMON_AP_INTERFACES) {
            val dir = File("/sys/class/net/$iface/statistics")
            val rx = runCatching { File(dir, "rx_bytes").readText().trim().toLong() }.getOrNull() ?: continue
            val tx = runCatching { File(dir, "tx_bytes").readText().trim().toLong() }.getOrNull() ?: continue
            return@withContext rx + tx
        }
        null
    }

    override suspend fun perClientBytes(): Map<String, Long>? = null

    companion object {
        const val ID = "manual"
        val COMMON_AP_INTERFACES = listOf("ap0", "swlan0", "softap0", "wlan1", "wlan2", "ap_br_wlan2")
    }
}

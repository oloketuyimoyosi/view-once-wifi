package app.viewonce.wifi.session

import app.viewonce.wifi.hotspot.BackendException
import app.viewonce.wifi.hotspot.Capability
import app.viewonce.wifi.hotspot.Client
import app.viewonce.wifi.hotspot.HotspotBackend
import app.viewonce.wifi.hotspot.HotspotConfig
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flow

/** Scriptable backend for engine tests. Simulates the system's soft AP config. */
class TestBackend(
    override val id: String = "test",
    var systemConfig: HotspotConfig = HotspotConfig("Home", "home-password"),
) : HotspotBackend {
    override val displayName = "Test"
    var available = true
    var failApplies = 0
    var applyCalls = 0
    var startCalls = 0
    var stopCalls = 0
    val blocked = mutableListOf<String>()
    val unblocked = mutableListOf<String>()
    /** History of setMeteringMode calls (true = session, false = restored). */
    val metering = mutableListOf<Boolean>()
    val clients = MutableStateFlow<List<Client>>(emptyList())
    var bytes: Long? = 0

    /** Simulates a helper that never answers (like Shizuku failing to start its UserService). */
    var hangCapabilities = false
    var hangNextApply = false

    override suspend fun isAvailable() = available
    override suspend fun capabilities(): Set<Capability> {
        if (hangCapabilities) kotlinx.coroutines.awaitCancellation()
        return setOf(
            Capability.SET_CONFIG, Capability.READ_CONFIG, Capability.MAX_CLIENTS,
            Capability.BLOCK_CLIENT, Capability.LIST_CLIENTS, Capability.START_STOP,
        )
    }
    override suspend fun readConfig() = systemConfig
    override suspend fun applyConfig(config: HotspotConfig) {
        applyCalls++
        if (hangNextApply) { hangNextApply = false; kotlinx.coroutines.awaitCancellation() }
        if (!available) throw BackendException("backend died")
        if (failApplies > 0) { failApplies--; throw BackendException("transient failure") }
        systemConfig = config
    }
    override suspend fun startHotspot() { startCalls++ }
    override suspend fun stopHotspot() { stopCalls++ }
    override fun connectedClients(): Flow<List<Client>> = flow {
        while (true) { emit(clients.value); delay(500) }
    }
    override suspend fun blockClient(mac: String) { blocked += mac }
    override suspend fun unblockClient(mac: String) { unblocked += mac }
    override suspend fun setMeteringMode(session: Boolean) { metering += session }
    override suspend fun interfaceBytes() = bytes
    override suspend fun perClientBytes(): Map<String, Long>? = null
}

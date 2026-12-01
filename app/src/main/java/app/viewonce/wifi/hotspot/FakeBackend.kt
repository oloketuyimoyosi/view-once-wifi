package app.viewonce.wifi.hotspot

import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow

/**
 * Demo backend: simulates guests joining and using data. Used for UI work, demos without a
 * privileged backend, and pitching. Never touches the real hotspot.
 */
class FakeBackend(private val clock: () -> Long = System::currentTimeMillis) : HotspotBackend {
    override val id = ID
    override val displayName = "Demo (simulated)"

    private val original = HotspotConfig("My Hotspot", "my-secret-pass", Security.WPA2)
    @Volatile private var applied: HotspotConfig = original
    @Volatile private var startedAt: Long? = null
    @Volatile private var running = true
    private val blockedAt = mutableMapOf<String, Long>()

    private val script = listOf(
        SimGuest("3e:91:5a:20:7c:11", "Tecno Spark 20", joinAfterMs = 4_000, bytesPerSec = 55_000),
        SimGuest("a2:44:0b:9e:31:c8", "iPhone", joinAfterMs = 11_000, bytesPerSec = 85_000),
        SimGuest("72:1d:e0:5f:b6:02", "Infinix Hot 40", joinAfterMs = 26_000, bytesPerSec = 40_000),
    )

    override suspend fun isAvailable() = true
    override suspend fun capabilities() = setOf(
        Capability.SET_CONFIG, Capability.READ_CONFIG, Capability.MAX_CLIENTS,
        Capability.BLOCK_CLIENT, Capability.LIST_CLIENTS, Capability.START_STOP,
    )

    override suspend fun readConfig() = original

    override suspend fun applyConfig(config: HotspotConfig) {
        delay(250)
        val isTemp = config.ssid != original.ssid
        if (isTemp && applied.ssid != config.ssid) {
            startedAt = clock(); blockedAt.clear()
        }
        if (!isTemp) startedAt = null
        config.blockedMacs.map(::normalizeMac).forEach { blockedAt.putIfAbsent(it, clock()) }
        applied = config
    }

    override suspend fun startHotspot() { delay(400); running = true }
    override suspend fun stopHotspot() { running = false }

    private fun currentClients(): List<Client> {
        val start = startedAt ?: return emptyList()
        if (!running) return emptyList()
        val elapsed = clock() - start
        val limit = if (applied.maxClients <= 0) Int.MAX_VALUE else applied.maxClients
        return script.filter { elapsed >= it.joinAfterMs && normalizeMac(it.mac) !in blockedAt }
            .take(limit)
            .map { Client(it.mac, it.name, null) }
    }

    override fun connectedClients(): Flow<List<Client>> = flow {
        while (true) { emit(currentClients()); delay(1_000) }
    }

    override suspend fun blockClient(mac: String) {
        blockedAt.putIfAbsent(normalizeMac(mac), clock())
        applied = applied.copy(blockedMacs = applied.blockedMacs + normalizeMac(mac))
    }

    override suspend fun unblockClient(mac: String) {
        blockedAt.remove(normalizeMac(mac))
        applied = applied.copy(blockedMacs = applied.blockedMacs - normalizeMac(mac))
    }

    override suspend fun interfaceBytes(): Long {
        val start = startedAt ?: return 0L
        val now = clock()
        val limit = if (applied.maxClients <= 0) Int.MAX_VALUE else applied.maxClients
        var total = 0L
        for (g in script.take(limit)) {
            val joinAt = start + g.joinAfterMs
            if (now <= joinAt) continue
            val until = blockedAt[normalizeMac(g.mac)]?.coerceAtLeast(joinAt) ?: now
            total += (until - joinAt) * g.bytesPerSec / 1000
        }
        return total
    }

    override suspend fun perClientBytes(): Map<String, Long>? = null

    private data class SimGuest(val mac: String, val name: String, val joinAfterMs: Long, val bytesPerSec: Long)

    companion object { const val ID = "demo" }
}

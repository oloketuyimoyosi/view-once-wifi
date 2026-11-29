package app.viewonce.wifi.storage

import app.viewonce.wifi.hotspot.HotspotConfig

/** Written BEFORE any change to the hotspot, cleared only after a successful restore. */
data class SessionRecord(
    val original: HotspotConfig,
    val temp: HotspotConfig,
    val startedAtMs: Long,
    val backendId: String,
)

data class HistoryEntry(
    val endedAtMs: Long,
    val guests: Int,
    val bytes: Long,
    val durationMs: Long,
)

/** Persistence for the safety-critical bits. Implementations must write synchronously. */
interface SessionStore {
    suspend fun loadOriginal(): HotspotConfig?
    suspend fun saveOriginal(config: HotspotConfig)

    suspend fun loadRecord(): SessionRecord?
    suspend fun saveRecord(record: SessionRecord)
    suspend fun clearRecord()

    suspend fun history(): List<HistoryEntry>
    suspend fun addHistory(entry: HistoryEntry)

    /** Guest networks used before, newest first (max [MAX_SAVED_NETWORKS]), so they can be reused. */
    suspend fun savedNetworks(): List<HotspotConfig>
    suspend fun saveNetwork(config: HotspotConfig)
    suspend fun forgetNetwork(ssid: String)
}

const val MAX_SAVED_NETWORKS = 5

/** Newest first, unique by SSID, only the fields that matter for reuse. */
fun mergeSavedNetworks(existing: List<HotspotConfig>, add: HotspotConfig): List<HotspotConfig> =
    (listOf(add.copy(maxClients = 0, blockedMacs = emptySet())) + existing.filter { it.ssid != add.ssid })
        .take(MAX_SAVED_NETWORKS)

class InMemorySessionStore(
    var original: HotspotConfig? = null,
    var record: SessionRecord? = null,
) : SessionStore {
    val historyList = mutableListOf<HistoryEntry>()
    override suspend fun loadOriginal() = original
    override suspend fun saveOriginal(config: HotspotConfig) { original = config }
    override suspend fun loadRecord() = record
    override suspend fun saveRecord(record: SessionRecord) { this.record = record }
    override suspend fun clearRecord() { record = null }
    override suspend fun history(): List<HistoryEntry> = historyList.toList()
    override suspend fun addHistory(entry: HistoryEntry) { historyList += entry }
    var saved = listOf<HotspotConfig>()
    override suspend fun savedNetworks() = saved
    override suspend fun saveNetwork(config: HotspotConfig) { saved = mergeSavedNetworks(saved, config) }
    override suspend fun forgetNetwork(ssid: String) { saved = saved.filter { it.ssid != ssid } }
}

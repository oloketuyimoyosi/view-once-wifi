package app.viewonce.wifi.hotspot

import app.viewonce.wifi.hotspot.shizuku.ShizukuBackend

/** Probes backends in priority order. Preference "auto" picks the best available one. */
class BackendRegistry(
    val shizuku: ShizukuBackend,
    val manual: ManualBackend = ManualBackend(),
    val demo: FakeBackend = FakeBackend(),
) {
    val all: List<HotspotBackend> get() = listOf(shizuku, manual, demo)

    fun byId(id: String?): HotspotBackend? = all.firstOrNull { it.id == id }

    suspend fun select(preference: String): HotspotBackend = when (preference) {
        ManualBackend.ID -> manual
        FakeBackend.ID -> demo
        ShizukuBackend.ID -> if (shizuku.isAvailable()) shizuku else manual
        else -> if (shizuku.isAvailable()) shizuku else manual
    }

    companion object { const val AUTO = "auto" }
}

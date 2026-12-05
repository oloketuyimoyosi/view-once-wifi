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

    /**
     * Manual mode only when the user chose it. If full control is off, we say so instead of quietly
     * switching to manual mode, which left people's own hotspot renamed.
     */
    suspend fun select(preference: String): HotspotBackend = when (preference) {
        ManualBackend.ID -> manual
        FakeBackend.ID -> demo
        else -> if (shizuku.isAvailable()) shizuku else throw BackendException(ShizukuBackend.NOT_RUNNING)
    }

    companion object { const val AUTO = "auto" }
}

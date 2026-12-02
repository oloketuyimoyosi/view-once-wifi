package app.viewonce.wifi.hotspot

/** Security types mirror android.net.wifi.SoftApConfiguration.SECURITY_TYPE_* values. */
enum class Security(val androidValue: Int, val qrType: String, val label: String) {
    OPEN(0, "nopass", "Open"),
    WPA2(1, "WPA", "WPA2"),
    WPA3_TRANSITION(2, "WPA", "WPA2/WPA3"),
    WPA3(3, "WPA", "WPA3");

    companion object {
        fun fromAndroid(value: Int): Security = entries.firstOrNull { it.androidValue == value } ?: WPA2
        fun fromName(name: String?): Security = entries.firstOrNull { it.name == name } ?: WPA2
    }
}

data class HotspotConfig(
    val ssid: String,
    val passphrase: String?,
    val security: Security = Security.WPA2,
    /** 0 = no limit (system default). */
    val maxClients: Int = 0,
    val blockedMacs: Set<String> = emptySet(),
    /** SoftApConfiguration band bitmask (1 = 2.4 GHz, 2 = 5 GHz, 3 = either). null = don't change. */
    val band: Int? = null,
    /** "Turn off hotspot automatically when no one is connected". null = don't change. */
    val autoShutdown: Boolean? = null,
) {
    override fun toString(): String =
        "HotspotConfig(ssid=$ssid, passphrase=${if (passphrase == null) "none" else "***"}, " +
            "security=$security, maxClients=$maxClients, blocked=${blockedMacs.size})"
}

data class Client(
    val mac: String,
    val name: String? = null,
    val ip: String? = null,
)

enum class Capability {
    SET_CONFIG,
    READ_CONFIG,
    MAX_CLIENTS,
    BLOCK_CLIENT,
    LIST_CLIENTS,
    PER_CLIENT_BYTES,
    START_STOP,
}

fun normalizeMac(mac: String): String = mac.trim().lowercase()

/** SoftApConfiguration.BAND_2GHZ: every phone can see a 2.4 GHz network. */
const val BAND_2GHZ = 1

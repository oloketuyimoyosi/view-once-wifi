package app.viewonce.wifi.session

import app.viewonce.wifi.hotspot.HotspotConfig
import app.viewonce.wifi.hotspot.Security
import java.security.SecureRandom

/** How hard the temporary password is to type. The network only lives for minutes, so Easy is fine for most people. */
enum class PasswordStyle(val label: String, val example: String) {
    EASY("Easy", "mango4827"),
    NUMBERS("Numbers", "48273956"),
    STRONG("Strong", "kHt7mPq2xZ9a"),
}

/** Random temporary credentials. Unambiguous alphabet: no 0/O/o, 1/l/I. */
class CredentialGenerator(private val random: SecureRandom = SecureRandom()) {

    fun ssid(prefix: String = DEFAULT_PREFIX): String {
        val clean = prefix.trim().ifEmpty { DEFAULT_PREFIX }.take(24)
        return clean + "_" + (1000 + random.nextInt(9000))
    }

    fun password(style: PasswordStyle): String = when (style) {
        // A short everyday word plus 4 digits (no 0/1): easy to say out loud and type.
        PasswordStyle.EASY -> EASY_WORDS[random.nextInt(EASY_WORDS.size)] +
            buildString { repeat(4) { append("23456789"[random.nextInt(8)]) } }
        PasswordStyle.NUMBERS -> buildString { repeat(8) { append('0' + random.nextInt(10)) } }
        PasswordStyle.STRONG -> password(12)
    }

    fun password(length: Int = 12): String {
        require(length in 8..63)
        return buildString(length) { repeat(length) { append(ALPHABET[random.nextInt(ALPHABET.length)]) } }
    }

    /** A friendly, easy-to-type hotspot name such as "SwiftFalcon42". */
    fun friendlyName(): String {
        val a = ADJECTIVES[random.nextInt(ADJECTIVES.size)]
        val n = NOUNS[random.nextInt(NOUNS.size)]
        return "$a$n${10 + random.nextInt(90)}"
    }

    fun temporaryConfig(prefix: String, maxClients: Int) = HotspotConfig(
        ssid = ssid(prefix),
        passphrase = password(),
        security = Security.WPA2,
        maxClients = maxClients,
    )

    companion object {
        const val DEFAULT_PREFIX = "ViewOnce"
        const val ALPHABET = "ABCDEFGHJKLMNPQRSTUVWXYZabcdefghijkmnpqrstuvwxyz23456789"
        private val EASY_WORDS = listOf(
            "mango", "tiger", "river", "sunny", "panda", "zebra", "rocket", "pepper", "garden", "summer",
            "market", "basket", "candy", "honey", "puppy", "forest", "jungle", "pebble", "rabbit", "violet",
            "banana", "carrot", "dragon", "falcon", "guitar", "harbor", "magnet", "number", "orange", "parrot",
        )
        private val ADJECTIVES = listOf(
            "Swift", "Bright", "Calm", "Bold", "Lucky", "Sunny", "Quiet", "Brave", "Clever", "Happy",
            "Golden", "Silver", "Rapid", "Cool", "Mighty", "Gentle", "Royal", "Noble", "Smart", "Steady",
        )
        private val NOUNS = listOf(
            "Falcon", "Lion", "Baobab", "River", "Eagle", "Tiger", "Comet", "Panda", "Zebra", "Rocket",
            "Mango", "Cheetah", "Harbor", "Summit", "Breeze", "Orbit", "Kite", "Delta", "Pixel", "Wave",
        )
    }
}

object WifiQr {
    /** Escapes \ ; , : " per the Wi-Fi QR (ZXing / Wi-Fi Alliance) format. */
    fun escape(value: String): String = buildString {
        for (c in value) {
            if (c == '\\' || c == ';' || c == ',' || c == ':' || c == '"') append('\\')
            append(c)
        }
    }

    fun payload(config: HotspotConfig): String = if (config.security == Security.OPEN || config.passphrase == null) {
        "WIFI:T:nopass;S:${escape(config.ssid)};;"
    } else {
        "WIFI:T:${config.security.qrType};S:${escape(config.ssid)};P:${escape(config.passphrase)};;"
    }
}

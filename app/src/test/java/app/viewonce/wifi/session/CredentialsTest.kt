package app.viewonce.wifi.session

import app.viewonce.wifi.hotspot.HotspotConfig
import app.viewonce.wifi.hotspot.Security
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CredentialsTest {
    private val gen = CredentialGenerator()

    @Test fun ssidHasPrefixAndFourDigits() {
        repeat(50) { assertTrue(Regex("^ViewOnce_\\d{4}$").matches(gen.ssid())) }
        assertTrue(gen.ssid("Bus Park").startsWith("Bus Park_"))
    }

    @Test fun passwordIsUnambiguous() {
        repeat(200) {
            val p = gen.password()
            assertEquals(12, p.length)
            assertFalse(p.any { it in "0Oo1lI" })
        }
    }

    @Test fun qrEscapesSpecialCharacters() {
        val cfg = HotspotConfig("My;Net,\"x\":y\\", "p;a:s,s", Security.WPA2)
        assertEquals("WIFI:T:WPA;S:My\\;Net\\,\\\"x\\\"\\:y\\\\;P:p\\;a\\:s\\,s;;", WifiQr.payload(cfg))
    }

    @Test fun openNetworkQr() {
        assertEquals("WIFI:T:nopass;S:Cafe;;", WifiQr.payload(HotspotConfig("Cafe", null, Security.OPEN)))
    }

    @Test fun passwordStylesHaveExpectedShape() {
        repeat(100) {
            assertTrue(Regex("^[a-z]{5,6}[2-9]{4}$").matches(gen.password(PasswordStyle.EASY)))
            assertTrue(Regex("^[0-9]{8}$").matches(gen.password(PasswordStyle.NUMBERS)))
            assertEquals(12, gen.password(PasswordStyle.STRONG).length)
        }
        // Every style must be a valid WPA2 passphrase (8–63 chars).
        PasswordStyle.entries.forEach { assertTrue(gen.password(it).length in 8..63) }
    }

    @Test fun friendlyNameIsShortAndTypable() {
        repeat(100) { assertTrue(Regex("^[A-Z][a-z]+[A-Z][a-z]+[0-9]{2}$").matches(gen.friendlyName())) }
    }
}

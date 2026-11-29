package app.viewonce.wifi.hotspot

import app.viewonce.wifi.hotspot.shizuku.prettyHostname
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class HostnameTest {
    @Test fun cleansUpDeviceNames() {
        assertEquals("Redmi 10C", prettyHostname("Redmi-10C"))
        assertEquals("Amaras iPhone", prettyHostname("Amaras-iPhone.lan"))
        assertEquals("Galaxy A14", prettyHostname("  Galaxy_A14 "))
    }

    @Test fun hidesAnonymousOrEmptyNames() {
        assertNull(prettyHostname("android-3f2a9c1b7d4e5a6f"))
        assertNull(prettyHostname(""))
        assertNull(prettyHostname(null))
    }
}

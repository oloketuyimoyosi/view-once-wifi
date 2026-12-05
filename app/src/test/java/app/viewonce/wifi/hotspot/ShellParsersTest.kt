package app.viewonce.wifi.hotspot

import app.viewonce.wifi.hotspot.shizuku.ShellParsers
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ShellParsersTest {
    @Test fun parsesIpNeigh() {
        val out = """
            192.168.43.120 lladdr 3E:91:5A:20:7C:11 STALE
            192.168.43.77 dev ap0 lladdr a2:44:0b:9e:31:c8 REACHABLE
            192.168.43.9 dev ap0 FAILED
            fe80::1 lladdr 11:22:33:44:55:66 REACHABLE
            __exit=0
        """.trimIndent()
        val n = ShellParsers.parseIpNeigh(out)
        assertEquals(2, n.size)
        assertEquals("3e:91:5a:20:7c:11", n[0].mac)
        assertEquals("STALE", n[0].state)
        assertEquals("REACHABLE", n[1].state)
    }

    @Test fun picksHotspotInterface() {
        val out = """
            1: lo    inet 127.0.0.1/8 scope host lo
            3: rmnet_data0    inet 10.120.4.7/30 scope global rmnet_data0
            30: wlan0    inet 192.168.1.23/24 brd 192.168.1.255 scope global wlan0
            41: swlan0    inet 192.168.43.1/24 brd 192.168.43.255 scope global swlan0
        """.trimIndent()
        val addrs = ShellParsers.parseIpv4Addrs(out)
        assertEquals(4, addrs.size)
        assertEquals("swlan0", ShellParsers.pickHotspotInterface(addrs))
        assertEquals("swlan0", ShellParsers.pickHotspotInterface(addrs, before = setOf("lo", "rmnet_data0", "wlan0")))
    }

    @Test fun unknownApNameFallsBackToGatewayAddress() {
        val addrs = ShellParsers.parseIpv4Addrs("9: ap_x    inet 192.168.232.1/24 scope global ap_x")
        assertEquals("ap_x", ShellParsers.pickHotspotInterface(addrs))
        assertNull(ShellParsers.pickHotspotInterface(ShellParsers.parseIpv4Addrs("1: lo    inet 127.0.0.1/8 scope host lo")))
    }

    @Test fun splitsExitAndSumsCounters() {
        assertEquals(1500L, ShellParsers.sumCounters("1000\n500\n__exit=0"))
        assertEquals("hello" to 3, ShellParsers.splitExit("hello\n__exit=3"))
    }

    @Test fun shellQuoteEscapesSingleQuotes() {
        assertEquals("'it'\\''s'", ShellParsers.shellQuote("it's"))
    }
    @Test fun parsesProcNetDev() {
        val out = """
            Inter-|   Receive                                                |  Transmit
             face |bytes    packets errs drop fifo frame compressed multicast|bytes    packets errs drop fifo colls carrier compressed
                lo:    5000      50    0    0    0     0          0         0     5000      50    0    0    0     0       0          0
             wlan10: 999 1 0 0 0 0 0 0 999 1 0 0 0 0 0 0
              wlan1:1200000    900    0    0    0     0          0         0   300000     700    0    0    0     0       0          0
            __exit=0
        """.trimIndent()
        assertEquals(1_500_000L, ShellParsers.parseProcNetDev(out, "wlan1"))
        assertEquals(1_998L, ShellParsers.parseProcNetDev(out, "wlan10"))
        assertNull(ShellParsers.parseProcNetDev(out, "ap0"))
        assertNull(ShellParsers.parseProcNetDev("wlan1: 12 3", "wlan1"))
    }
}

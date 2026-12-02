package app.viewonce.wifi.hotspot

import app.viewonce.wifi.hotspot.shizuku.MdnsNames
import app.viewonce.wifi.hotspot.shizuku.prettyHostname
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class MdnsNamesTest {
    @Test fun reverseNameIsBackwards() {
        assertEquals("23.43.168.192.in-addr.arpa", MdnsNames.reverseName("192.168.43.23"))
    }

    /** A real-shaped answer: the question echoed, then a PTR whose name points back at it. */
    @Test fun readsTheIphoneNameFromAReply() {
        val q = MdnsNames.buildPtrQuery(MdnsNames.reverseName("192.168.43.23"))
        val reply = q.copyOf().also { it[2] = 0x84.toByte(); it[7] = 1 }.toMutableList() // response, 1 answer
        reply += listOf(0xC0, 0x0C).map { it.toByte() }                    // name -> question
        reply += listOf(0, 12, 0, 1, 0, 0, 0, 120).map { it.toByte() }       // PTR IN ttl
        val target = listOf("Amaras-iPhone", "local")
        val rdata = target.flatMap { listOf(it.length.toByte()) + it.toByteArray().toList() } + 0.toByte()
        reply += listOf(0.toByte(), rdata.size.toByte())
        reply += rdata
        val name = MdnsNames.parsePtrAnswer(reply.toByteArray())
        assertEquals("Amaras-iPhone.local", name)
        assertEquals("Amaras iPhone", prettyHostname(name))
    }

    @Test fun ignoresQueriesAndJunk() {
        assertNull(MdnsNames.parsePtrAnswer(MdnsNames.buildPtrQuery("1.0.0.10.in-addr.arpa")))
        assertNull(MdnsNames.parsePtrAnswer(ByteArray(5)))
    }
}

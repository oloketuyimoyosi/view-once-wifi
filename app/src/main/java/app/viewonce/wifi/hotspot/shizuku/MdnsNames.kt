package app.viewonce.wifi.hotspot.shizuku

import java.io.ByteArrayOutputStream
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.net.SocketTimeoutException

/**
 * Asks a guest phone for its own name over mDNS (Bonjour). iPhones with "Private Wi-Fi Address"
 * (and many others) send no DHCP hostname, but still answer a reverse lookup of their IP with
 * e.g. "Amaras-iPhone.local". One unicast query straight to the guest's port 5353; responders
 * answer "legacy unicast" queries (source port != 5353) directly to the asking socket.
 */
object MdnsNames {
    /** Returns the raw mDNS host name (e.g. "Amaras-iPhone.local") or null. Blocking, ~[timeoutMs]. */
    fun lookup(ipv4: String, timeoutMs: Int = 1_500): String? = runCatching {
        DatagramSocket().use { s ->
            s.soTimeout = timeoutMs
            val q = buildPtrQuery(reverseName(ipv4))
            val target = InetAddress.getByName(ipv4)
            val buf = ByteArray(1500)
            repeat(2) {
                s.send(DatagramPacket(q, q.size, target, 5353))
                try {
                    val p = DatagramPacket(buf, buf.size)
                    s.receive(p)
                    parsePtrAnswer(buf.copyOf(p.length))?.let { return@use it }
                } catch (_: SocketTimeoutException) {
                }
            }
            null
        }
    }.getOrNull()

    fun reverseName(ipv4: String): String = ipv4.split('.').reversed().joinToString(".") + ".in-addr.arpa"

    fun buildPtrQuery(name: String): ByteArray {
        val out = ByteArrayOutputStream()
        // Header: id 0, flags 0 (standard query), 1 question.
        out.write(byteArrayOf(0, 0, 0, 0, 0, 1, 0, 0, 0, 0, 0, 0))
        name.split('.').filter { it.isNotEmpty() }.forEach { label ->
            val b = label.toByteArray(Charsets.UTF_8)
            out.write(b.size); out.write(b)
        }
        out.write(0)
        out.write(byteArrayOf(0, 12)) // type PTR
        out.write(byteArrayOf(0x80.toByte(), 1)) // class IN, "unicast response" bit
        return out.toByteArray()
    }

    /** First PTR answer's target name, or null. Handles DNS name compression. */
    fun parsePtrAnswer(msg: ByteArray): String? {
        if (msg.size < 12) return null
        fun u16(i: Int) = ((msg[i].toInt() and 0xff) shl 8) or (msg[i + 1].toInt() and 0xff)
        if (msg[2].toInt() and 0x80 == 0) return null // not a response
        val qd = u16(4); val an = u16(6)
        var pos = 12
        repeat(qd) { pos = skipName(msg, pos) + 4 }
        repeat(an) {
            pos = skipName(msg, pos)
            if (pos + 10 > msg.size) return null
            val type = u16(pos)
            val rdLen = u16(pos + 8)
            val rd = pos + 10
            if (type == 12) return readName(msg, rd)?.takeIf { it.isNotBlank() }
            pos = rd + rdLen
        }
        return null
    }

    private fun skipName(msg: ByteArray, start: Int): Int {
        var p = start
        while (p < msg.size) {
            val len = msg[p].toInt() and 0xff
            if (len == 0) return p + 1
            if (len and 0xC0 == 0xC0) return p + 2
            p += len + 1
        }
        return p
    }

    private fun readName(msg: ByteArray, start: Int): String? {
        val labels = mutableListOf<String>()
        var p = start
        var jumps = 0
        while (p < msg.size && jumps < 20) {
            val len = msg[p].toInt() and 0xff
            when {
                len == 0 -> return labels.joinToString(".")
                len and 0xC0 == 0xC0 -> {
                    if (p + 1 >= msg.size) return null
                    p = ((len and 0x3F) shl 8) or (msg[p + 1].toInt() and 0xff); jumps++
                }
                else -> {
                    if (p + 1 + len > msg.size) return null
                    labels += String(msg, p + 1, len, Charsets.UTF_8); p += len + 1
                }
            }
        }
        return null
    }
}

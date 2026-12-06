package app.viewonce.wifi.setup

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.DataInputStream
import java.net.ServerSocket
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.concurrent.thread

class AdbProbeTest {
    private fun header(cmd: Int, magic: Int = cmd.inv()): ByteArray =
        ByteBuffer.allocate(24).order(ByteOrder.LITTLE_ENDIAN)
            .putInt(cmd).putInt(0x01000000).putInt(0).putInt(0).putInt(0).putInt(magic).array()

    /** A local server that reads one CNXN and answers with [reply] (or nothing / closes). */
    private fun server(reply: ByteArray?, close: Boolean = false): ServerSocket {
        val ss = ServerSocket(0)
        thread(isDaemon = true) {
            runCatching {
                ss.accept().use { s ->
                    val got = ByteArray(AdbProbe.connectPacket().size)
                    DataInputStream(s.getInputStream()).readFully(got)
                    assertArrayEquals(AdbProbe.connectPacket(), got)
                    when {
                        reply != null -> { s.getOutputStream().write(reply); s.getOutputStream().flush(); Thread.sleep(200) }
                        close -> Unit
                        else -> Thread.sleep(3_000)
                    }
                }
            }
        }
        return ss
    }

    @Test fun connectPacketIsWellFormed() {
        val p = ByteBuffer.wrap(AdbProbe.connectPacket()).order(ByteOrder.LITTLE_ENDIAN)
        assertEquals(AdbProbe.A_CNXN, p.getInt(0))
        assertEquals(7, p.getInt(12)) // "host::\0"
        assertEquals(AdbProbe.A_CNXN.inv(), p.getInt(20))
    }

    @Test fun recognisesAdbReplies() {
        assertTrue(AdbProbe.isAdbReply(header(AdbProbe.A_STLS)))
        assertTrue(AdbProbe.isAdbReply(header(AdbProbe.A_AUTH)))
        assertFalse(AdbProbe.isAdbReply(header(AdbProbe.A_STLS, magic = 0)))
        assertFalse(AdbProbe.isAdbReply("HTTP/1.1 400 Bad Request\r\n\r\n".toByteArray()))
        assertFalse(AdbProbe.isAdbReply(ByteArray(10)))
    }

    @Test fun findsOnlyThePortThatAnswersLikeAdbd() {
        val adbd = server(header(AdbProbe.A_STLS))
        val http = server("HTTP/1.1 400 Bad Request\r\nContent-Length: 0\r\n\r\n".toByteArray())
        val silent = server(null)
        val closes = server(null, close = true)
        val ports = listOf(http, silent, adbd, closes).map { it.localPort }
        try {
            assertEquals(listOf(adbd.localPort), AdbProbe.filterAdbd("127.0.0.1", ports))
        } finally {
            listOf(adbd, http, silent, closes).forEach { it.close() }
        }
    }
}

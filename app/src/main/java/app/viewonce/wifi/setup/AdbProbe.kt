package app.viewonce.wifi.setup

import java.io.DataInputStream
import java.net.InetSocketAddress
import java.net.Socket
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.Callable
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

/**
 * Tells Wireless debugging's port apart from the other open local ports: sends ADB's opening
 * "CNXN" message and checks that the reply is an ADB message (adbd answers "STLS" at once).
 * Nothing is authorised by this; the socket is closed straight after.
 */
internal object AdbProbe {
    const val A_CNXN = 0x4e584e43
    const val A_AUTH = 0x48545541
    const val A_STLS = 0x534c5453
    private const val VERSION = 0x01000001
    private const val MAX_DATA = 1024 * 1024
    private const val HEADER = 24

    /** ADB's CNXN message: 24-byte little-endian header + "host::\0". */
    fun connectPacket(): ByteArray {
        val payload = "host::\u0000".toByteArray(Charsets.US_ASCII)
        return ByteBuffer.allocate(HEADER + payload.size).order(ByteOrder.LITTLE_ENDIAN)
            .putInt(A_CNXN).putInt(VERSION).putInt(MAX_DATA).putInt(payload.size)
            .putInt(payload.sumOf { it.toInt() and 0xFF }).putInt(A_CNXN.inv())
            .put(payload)
            .array()
    }

    /** True if [header] is a well-formed ADB reply to CNXN (STLS, AUTH or CNXN). */
    fun isAdbReply(header: ByteArray): Boolean {
        if (header.size < HEADER) return false
        val b = ByteBuffer.wrap(header).order(ByteOrder.LITTLE_ENDIAN)
        val cmd = b.getInt(0)
        return b.getInt(20) == cmd.inv() && (cmd == A_STLS || cmd == A_AUTH || cmd == A_CNXN)
    }

    fun looksLikeAdbd(host: String, port: Int, timeoutMs: Int = 800): Boolean = try {
        Socket().use { s ->
            s.connect(InetSocketAddress(host, port), timeoutMs)
            s.soTimeout = timeoutMs
            s.getOutputStream().apply { write(connectPacket()); flush() }
            val header = ByteArray(HEADER)
            DataInputStream(s.getInputStream()).readFully(header)
            isAdbReply(header)
        }
    } catch (_: Throwable) {
        false
    }

    /** The ports in [ports] that answer like adbd, in the same order. Probes in parallel. */
    fun filterAdbd(host: String, ports: List<Int>): List<Int> {
        if (ports.isEmpty()) return emptyList()
        val pool = Executors.newFixedThreadPool(minOf(16, ports.size))
        return try {
            ports.map { p -> p to pool.submit(Callable { looksLikeAdbd(host, p) }) }
                .filter { (_, answer) -> runCatching { answer.get(5, TimeUnit.SECONDS) }.getOrDefault(false) }
                .map { it.first }
        } finally {
            pool.shutdownNow()
        }
    }
}

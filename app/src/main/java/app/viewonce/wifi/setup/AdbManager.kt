package app.viewonce.wifi.setup

import android.content.Context
import android.os.Build
import io.github.muntashirakon.adb.AbsAdbConnectionManager
import io.github.muntashirakon.adb.AdbStream
import java.io.IOException
import android.sun.security.x509.AlgorithmId
import android.sun.security.x509.CertificateAlgorithmId
import android.sun.security.x509.CertificateExtensions
import android.sun.security.x509.CertificateIssuerName
import android.sun.security.x509.CertificateSerialNumber
import android.sun.security.x509.CertificateSubjectName
import android.sun.security.x509.CertificateValidity
import android.sun.security.x509.CertificateVersion
import android.sun.security.x509.CertificateX509Key
import android.sun.security.x509.KeyIdentifier
import android.sun.security.x509.PrivateKeyUsageExtension
import android.sun.security.x509.SubjectKeyIdentifierExtension
import android.sun.security.x509.X500Name
import android.sun.security.x509.X509CertImpl
import android.sun.security.x509.X509CertInfo
import java.io.ByteArrayInputStream
import java.io.File
import java.security.KeyFactory
import java.security.KeyPairGenerator
import java.security.PrivateKey
import java.security.SecureRandom
import java.security.cert.Certificate
import java.security.cert.CertificateFactory
import java.security.spec.PKCS8EncodedKeySpec
import java.util.Date
import java.util.Random

/**
 * ADB client identity for this app (like a PC's ~/.android/adbkey). Generated once and kept in the
 * app's private storage. Once paired, Wireless debugging trusts it, so later starts need no code.
 */
class AdbManager private constructor(context: Context) : AbsAdbConnectionManager() {
    private val pk: PrivateKey
    private val crt: Certificate

    init {
        setApi(Build.VERSION.SDK_INT)
        // Bound connect() so trying a port that isn't Wireless debugging can't hang setup.
        setTimeout(10, java.util.concurrent.TimeUnit.SECONDS)
        val keyFile = File(context.filesDir, "adb_key")
        val certFile = File(context.filesDir, "adb_cert")
        val loaded = runCatching {
            val key = KeyFactory.getInstance("RSA").generatePrivate(PKCS8EncodedKeySpec(keyFile.readBytes()))
            val cert = CertificateFactory.getInstance("X.509").generateCertificate(ByteArrayInputStream(certFile.readBytes()))
            key to cert
        }.getOrNull()
        if (loaded != null) {
            pk = loaded.first; crt = loaded.second
        } else {
            val kpg = KeyPairGenerator.getInstance("RSA").apply { initialize(2048, SecureRandom()) }
            val kp = kpg.generateKeyPair()
            val algorithm = "SHA512withRSA"
            val notBefore = Date()
            val notAfter = Date(System.currentTimeMillis() + 30L * 365 * 24 * 3600 * 1000)
            val name = X500Name("CN=View-Once Wi-Fi")
            val extensions = CertificateExtensions().apply {
                set("SubjectKeyIdentifier", SubjectKeyIdentifierExtension(KeyIdentifier(kp.public).identifier))
                set("PrivateKeyUsage", PrivateKeyUsageExtension(notBefore, notAfter))
            }
            val info = X509CertInfo().apply {
                set("version", CertificateVersion(2))
                set("serialNumber", CertificateSerialNumber(Random().nextInt() and Int.MAX_VALUE))
                set("algorithmID", CertificateAlgorithmId(AlgorithmId.get(algorithm)))
                set("subject", CertificateSubjectName(name))
                set("key", CertificateX509Key(kp.public))
                set("validity", CertificateValidity(notBefore, notAfter))
                set("issuer", CertificateIssuerName(name))
                set("extensions", extensions)
            }
            val cert = X509CertImpl(info).apply { sign(kp.private, algorithm) }
            keyFile.writeBytes(kp.private.encoded)
            certFile.writeBytes(cert.encoded)
            pk = kp.private; crt = cert
        }
    }

    override fun getPrivateKey(): PrivateKey = pk
    override fun getCertificate(): Certificate = crt
    override fun getDeviceName(): String = "View-Once Wi-Fi"

    /**
     * Runs a shell command over the ADB connection and returns its output.
     *
     * Never waits forever: a connection that went stale (Wi-Fi changed, Wireless debugging restarted,
     * a PC plugged in) can accept a command and then never answer. After [timeoutMs] the stream is
     * closed and, if [dropOnTimeout], the connection too, so the next connect starts fresh.
     */
    fun shell(command: String, timeoutMs: Long = SHELL_TIMEOUT_MS, dropOnTimeout: Boolean = true): String {
        val out = StringBuilder()
        var stream: AdbStream? = null
        var failure: Throwable? = null
        val worker = Thread({
            try {
                val s = openStream("shell:$command")
                stream = s
                val reader = s.openInputStream().bufferedReader()
                val buf = CharArray(4096)
                while (true) {
                    val n = reader.read(buf)
                    if (n < 0) break
                    synchronized(out) { out.append(buf, 0, n) }
                }
            } catch (t: Throwable) {
                failure = t
            }
        }, "adb-shell").apply { isDaemon = true; start() }
        worker.join(timeoutMs)
        if (worker.isAlive) {
            runCatching { stream?.close() }
            if (dropOnTimeout) runCatching { disconnect() }
            throw IOException("ADB command didn't answer within ${timeoutMs / 1000} s")
        }
        // The phone closing the stream after the command finished can surface as
        // IOException("Stream closed") instead of end-of-input: that's a normal finish.
        val endedNormally = failure is IOException && stream?.isClosed == true
        runCatching { stream?.close() }
        if (!endedNormally) failure?.let { throw it }
        return synchronized(out) { out.toString() }
    }

    /** True if the connection answers a trivial command quickly. Drops it if not. */
    fun isAlive(): Boolean = isConnected && runCatching { shell("echo ok", 6_000).contains("ok") }.getOrDefault(false)

    companion object {
        const val SHELL_TIMEOUT_MS = 20_000L
        @Volatile private var instance: AdbManager? = null
        fun get(context: Context): AdbManager =
            instance ?: synchronized(this) { instance ?: AdbManager(context.applicationContext).also { instance = it } }
    }
}

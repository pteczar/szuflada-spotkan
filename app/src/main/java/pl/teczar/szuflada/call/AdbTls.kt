package pl.teczar.szuflada.call

import android.net.ssl.SSLSockets
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.OutputStream
import java.math.BigInteger
import java.net.Socket
import java.security.KeyFactory
import java.security.PrivateKey
import java.security.SecureRandom
import java.security.Signature
import java.security.cert.CertificateFactory
import java.security.cert.X509Certificate
import java.security.interfaces.RSAPrivateCrtKey
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import javax.net.ssl.SSLContext
import javax.net.ssl.SSLSocket
import javax.net.ssl.TrustManager
import javax.net.ssl.X509TrustManager

/**
 * Warstwa TLS dla połączenia z własnym `adbd` po porcie bezprzewodowym.
 *
 * Tożsamość to klucz adb aplikacji: `adbd` porównuje przedstawiony certyfikat z wpisem w
 * `/data/misc/adb/adb_keys`, więc certyfikat MUSI być self-signed z tego samego klucza RSA
 * (potwierdzone na urządzeniu, 12 grudnia 2026).
 */
object AdbTls {

    fun upgrade(socket: Socket, key: PrivateKey, cert: X509Certificate): SSLSocket {
        val ctx = SSLContext.getInstance("TLS")
        val manager = SingleKeyManager(key, cert)
        ctx.init(arrayOf(manager), trustAll(), SecureRandom())
        val tls = ctx.socketFactory.createSocket(socket, "127.0.0.1", socket.port, true) as SSLSocket
        tls.useClientMode = true
        tls.enabledProtocols = arrayOf("TLSv1.3")
        tls.startHandshake()
        return tls
    }

    fun trustAll(): Array<TrustManager> = arrayOf(object : X509TrustManager {
        override fun checkClientTrusted(chain: Array<out X509Certificate>?, authType: String?) = Unit
        override fun checkServerTrusted(chain: Array<out X509Certificate>?, authType: String?) = Unit
        override fun getAcceptedIssuers(): Array<X509Certificate> = emptyArray()
    })

    /** Jeden alias, zawsze zwracany — bez KeyStore i jego haseł. */
    class SingleKeyManager(
        private val key: PrivateKey,
        private val cert: X509Certificate
    ) : javax.net.ssl.X509ExtendedKeyManager() {
        private val alias = "adb"
        private val chain: Array<X509Certificate> = arrayOf(cert)

        override fun getClientAliases(keyType: String?, issuers: Array<out java.security.Principal>?): Array<String> =
            arrayOf(alias)

        override fun chooseClientAlias(
            keyType: Array<out String>?,
            issuers: Array<out java.security.Principal>?,
            socket: Socket?
        ): String = alias

        override fun chooseEngineClientAlias(
            keyType: Array<out String>?,
            issuers: Array<out java.security.Principal>?,
            engine: javax.net.ssl.SSLEngine?
        ): String = alias

        override fun getServerAliases(keyType: String?, issuers: Array<out java.security.Principal>?): Array<String>? = null
        override fun chooseServerAlias(keyType: String?, issuers: Array<out java.security.Principal>?, socket: Socket?): String? = null
        override fun getCertificateChain(alias: String?): Array<X509Certificate> = chain
        override fun getPrivateKey(alias: String?): PrivateKey = key
    }

    fun sha256(bytes: ByteArray): String =
        java.security.MessageDigest.getInstance("SHA-256").digest(bytes)
            .joinToString("") { "%02X".format(it) }.take(32)

    // ---------- minimalny builder DER: self-signed X.509 v3, sha256WithRSA ----------

    fun selfSignedCertificate(key: RSAPrivateCrtKey): X509Certificate {
        val tbs = tbsCertificate(key)
        val sig = Signature.getInstance("SHA256withRSA").run {
            initSign(key)
            update(tbs)
            sign()
        }
        val der = der(0x30, tbs + algorithmIdentifier() + der(0x03, byteArrayOf(0) + sig))
        return CertificateFactory.getInstance("X.509")
            .generateCertificate(ByteArrayInputStream(der)) as X509Certificate
    }

    fun tbsCertificate(key: RSAPrivateCrtKey): ByteArray {
        val name = der(0x30, der(0x31, der(0x30, oid(2, 5, 4, 3) + der(0x0c, "szuflada".toByteArray()))))
        val serial = BigInteger(64, SecureRandom()).abs().add(BigInteger.ONE)
        val publicKey = KeyFactory.getInstance("RSA")
            .generatePublic(java.security.spec.RSAPublicKeySpec(key.modulus, key.publicExponent))
        val spki = publicKey.encoded
        val validity = der(0x30, utcTime(nowTime()) + utcTime(futureTime()))
        return der(
            0x30,
            der(0xa0, der(0x02, byteArrayOf(2))) +
                der(0x02, serial.toByteArray()) +
                algorithmIdentifier() +
                name + validity + name +
                spki
        )
    }

    fun algorithmIdentifier(): ByteArray =
        der(0x30, oid(1, 2, 840, 113549, 1, 1, 11) + der(0x05, ByteArray(0)))

    fun utcTime(value: String): ByteArray = der(0x17, value.toByteArray())

    fun nowTime(): String {
        val format = SimpleDateFormat("yyMMddHHmmss'Z'", Locale.US)
        format.timeZone = TimeZone.getTimeZone("UTC")
        return format.format(Date(System.currentTimeMillis() - 24L * 3600 * 1000))
    }

    fun futureTime(): String {
        val format = SimpleDateFormat("yyMMddHHmmss'Z'", Locale.US)
        format.timeZone = TimeZone.getTimeZone("UTC")
        return format.format(Date(System.currentTimeMillis() + 3650L * 24 * 3600 * 1000))
    }

    fun oid(vararg parts: Int): ByteArray {
        val buffer = ByteArrayOutputStream()
        buffer.write(parts[0] * 40 + parts[1])
        for (index in 2 until parts.size) {
            var value = parts[index]
            val stack = ArrayDeque<Int>()
            do {
                stack.addFirst(value and 0x7f)
                value = value shr 7
            } while (value > 0)
            while (stack.isNotEmpty()) {
                val next = stack.removeFirst()
                buffer.write(if (stack.isEmpty()) next else next or 0x80)
            }
        }
        return der(0x06, buffer.toByteArray())
    }

    fun der(tag: Int, content: ByteArray): ByteArray {
        val out = ByteArrayOutputStream()
        out.write(tag)
        val length = content.size
        when {
            length < 0x80 -> out.write(length)
            length <= 0xff -> {
                out.write(0x81)
                out.write(length)
            }
            length <= 0xffff -> {
                out.write(0x82)
                out.write(length shr 8)
                out.write(length and 0xff)
            }
            else -> {
                out.write(0x83)
                out.write(length shr 16)
                out.write((length shr 8) and 0xff)
                out.write(length and 0xff)
            }
        }
        out.write(content)
        return out.toByteArray()
    }

    // ---------- ramki ADB ----------
}

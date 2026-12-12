package pl.teczar.szuflada.call

import android.content.Context
import android.util.Log
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.File
import java.io.OutputStream
import java.math.BigInteger
import java.net.InetSocketAddress
import java.net.Socket
import java.security.KeyFactory
import java.security.KeyStore
import java.security.PrivateKey
import java.security.SecureRandom
import java.security.Signature
import java.security.cert.CertificateFactory
import java.security.cert.X509Certificate
import java.security.interfaces.RSAPrivateCrtKey
import java.security.spec.PKCS8EncodedKeySpec
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import javax.net.ssl.KeyManagerFactory
import javax.net.ssl.SSLContext
import javax.net.ssl.SSLSocket
import javax.net.ssl.TrustManager
import javax.net.ssl.X509TrustManager
import kotlin.concurrent.thread

/**
 * Jednorazowy sondaż etapu 0: czy aplikacja może połączyć się z własnym adbd przez
 * bezprzewodowy port TLS (`_adb-tls-connect`) bez komputera i bez parowania kodem.
 *
 * Hipoteza, którą to sprawdza: `szuflada@phone` widać na liście „Paired devices” w ustawieniach
 * debugowania bezprzewodowego, więc klucz aplikacji jest już w `adb_keys` — wtedy potrzebny jest
 * tylko certyfikat X.509 z tego klucza i port, bez SPAKE2.
 *
 * Uruchamiane znacznikiem `tls_probe` w katalogu zewnętrznym; port w `tls_probe_port`.
 * Wynik: log `Szuflada: TLSPROBE …` oraz plik `tls_probe_result.txt`. Do usunięcia po pomiarze.
 */
object TlsProbe {

    private const val TAG = "Szuflada: TLSPROBE"

    private const val A_CNXN = 0x4e584e43
    private const val A_AUTH = 0x48545541
    private const val A_STLS = 0x534c5453
    private const val A_OPEN = 0x4e45504f
    private const val A_OKAY = 0x59414b4f
    private const val A_WRTE = 0x45545257
    private const val A_CLSE = 0x45534c43
    private const val VERSION = 0x01000001.toInt()
    private const val MAX_DATA = 256 * 1024

    fun run(context: Context) {
        val dir = context.getExternalFilesDir(null) ?: context.filesDir
        val portFile = File(dir, "tls_probe_port")
        val result = File(dir, "tls_probe_result.txt")
        val port = portFile.readText().trim().toIntOrNull()
        val out = StringBuilder()
        fun note(line: String) {
            Log.i(TAG, line)
            out.appendLine(line)
            runCatching { result.writeText(out.toString()) }
        }

        thread(name = "tls-probe") {
            try {
                if (port == null || port !in 1..65535) {
                    note("BŁĄD: brak portu w tls_probe_port")
                    return@thread
                }
                note("start port=$port uid=${android.os.Process.myUid()} api=${android.os.Build.VERSION.SDK_INT}")

                val keyDir = File(context.filesDir, "adb")
                val keyFile = File(keyDir, "id_rsa.pk8")
                if (!keyFile.isFile) {
                    note("BŁĄD: brak klucza ${keyFile.absolutePath}")
                    return@thread
                }
                val key = KeyFactory.getInstance("RSA")
                    .generatePrivate(PKCS8EncodedKeySpec(keyFile.readBytes())) as RSAPrivateCrtKey
                note("klucz wczytany, moduł ${key.modulus.bitLength()} bitów")
                val pubText = AdbPubkey.toText(key)
                File(keyDir, "id_rsa.pub").writeText(pubText + "\n")
                val blob = AdbPubkey.encode(key)
                note("pubkey ${blob.size} B, sha256=${sha256(blob)}")
                note("pubkey text: ${pubText.take(40)}…")

                val cert = selfSignedCertificate(key)
                note("certyfikat zbudowany: ${cert.subjectX500Principal.name}")

                val socket = Socket()
                socket.connect(InetSocketAddress("127.0.0.1", port), 5_000)
                socket.soTimeout = 15_000
                note("TCP połączone z 127.0.0.1:$port")

                val rawOut = socket.getOutputStream()
                val rawIn = DataInputStream(socket.getInputStream())

                write(rawOut, A_CNXN, VERSION, MAX_DATA, "host::features=shell_v2,cmd,stat_v2\u0000".toByteArray())
                note("wysłano CNXN")

                var tls: SSLSocket? = null
                var stlsSent = false
                while (true) {
                    val packet = read(rawIn)
                        ?: run { note("BŁĄD: połączenie zamknięte przed STLS"); return@thread }
                    note("odebrano ${name(packet.command)} arg0=${packet.arg0} len=${packet.payload.size}")
                    when (packet.command) {
                        A_CNXN -> {
                            if (!stlsSent) {
                                write(rawOut, A_STLS, VERSION, 0, ByteArray(0))
                                stlsSent = true
                                note("wysłano STLS")
                            }
                        }
                        A_STLS -> {
                            // adbd wysyła STLS jako pierwszy pakiet na porcie bezprzewodowym;
                            // musimy odpowiedzieć własnym STLS, zanim zaczniemy TLS.
                            if (!stlsSent) {
                                write(rawOut, A_STLS, VERSION, 0, ByteArray(0))
                                stlsSent = true
                                note("wysłano STLS (w odpowiedzi)")
                            }
                            tls = upgrade(socket, key, cert)
                            note("TLS handshake OK: ${tls.session.protocol}, szyfr=${tls.session.cipherSuite}")
                            break
                        }
                        A_AUTH -> {
                            note("BŁĄD: adbd zażądał AUTH — to nie jest port TLS")
                            return@thread
                        }
                        else -> Unit
                    }
                }

                val secure = tls ?: run { note("BŁĄD: brak gniazda TLS"); return@thread }
                val outSecure = secure.outputStream
                val inSecure = DataInputStream(secure.inputStream)

                // shell:id — najkrótsza komenda, która dowodzi, że sesja ma uid=2000.
                write(outSecure, A_OPEN, 1, 0, "shell:id\u0000".toByteArray())

                val output = StringBuilder()
                var done = false
                while (!done) {
                    val packet = read(inSecure) ?: break
                    when (packet.command) {
                        A_OKAY -> write(outSecure, A_OKAY, 1, packet.arg0, ByteArray(0))
                        A_WRTE -> {
                            output.append(String(packet.payload, Charsets.UTF_8))
                            write(outSecure, A_OKAY, 1, packet.arg0, ByteArray(0))
                        }
                        A_CLSE -> {
                            write(outSecure, A_CLSE, 1, packet.arg0, ByteArray(0))
                            done = true
                        }
                        A_AUTH -> {
                            note("BŁĄD: AUTH także w TLS — certyfikat odrzucony")
                            done = true
                        }
                        else -> Unit
                    }
                }
                val text = output.toString().trim()
                note("wynik shell: ${text.ifEmpty { "<pusto>" }}")
                note(if (text.contains("uid=2000")) "SUKCES: sesja TLS ma uid=2000, bez komputera i bez kodu" else "PORAŻKA: brak uid=2000")
                runCatching { secure.close() }
            } catch (t: Throwable) {
                note("WYJĄTEK: ${t.javaClass.simpleName}: ${t.message}")
            }
        }
    }

    private fun upgrade(socket: Socket, key: PrivateKey, cert: X509Certificate): SSLSocket {
        val ctx = SSLContext.getInstance("TLS")
        val manager = SingleKeyManager(key, cert)
        ctx.init(arrayOf(manager), trustAll(), SecureRandom())
        val tls = ctx.socketFactory.createSocket(socket, "127.0.0.1", socket.port, true) as SSLSocket
        tls.useClientMode = true
        tls.enabledProtocols = arrayOf("TLSv1.3")
        tls.startHandshake()
        return tls
    }

    private fun trustAll(): Array<TrustManager> = arrayOf(object : X509TrustManager {
        override fun checkClientTrusted(chain: Array<out X509Certificate>?, authType: String?) = Unit
        override fun checkServerTrusted(chain: Array<out X509Certificate>?, authType: String?) = Unit
        override fun getAcceptedIssuers(): Array<X509Certificate> = emptyArray()
    })

    /** Jeden alias, zawsze zwracany — bez KeyStore i jego haseł. */
    private class SingleKeyManager(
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

    private fun sha256(bytes: ByteArray): String =
        java.security.MessageDigest.getInstance("SHA-256").digest(bytes)
            .joinToString("") { "%02X".format(it) }.take(32)

    // ---------- minimalny builder DER: self-signed X.509 v3, sha256WithRSA ----------

    private fun selfSignedCertificate(key: RSAPrivateCrtKey): X509Certificate {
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

    private fun tbsCertificate(key: RSAPrivateCrtKey): ByteArray {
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

    private fun algorithmIdentifier(): ByteArray =
        der(0x30, oid(1, 2, 840, 113549, 1, 1, 11) + der(0x05, ByteArray(0)))

    private fun utcTime(value: String): ByteArray = der(0x17, value.toByteArray())

    private fun nowTime(): String {
        val format = SimpleDateFormat("yyMMddHHmmss'Z'", Locale.US)
        format.timeZone = TimeZone.getTimeZone("UTC")
        return format.format(Date(System.currentTimeMillis() - 24L * 3600 * 1000))
    }

    private fun futureTime(): String {
        val format = SimpleDateFormat("yyMMddHHmmss'Z'", Locale.US)
        format.timeZone = TimeZone.getTimeZone("UTC")
        return format.format(Date(System.currentTimeMillis() + 3650L * 24 * 3600 * 1000))
    }

    private fun oid(vararg parts: Int): ByteArray {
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

    private fun der(tag: Int, content: ByteArray): ByteArray {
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

    private class Packet(val command: Int, val arg0: Int, val arg1: Int, val payload: ByteArray)

    private fun write(stream: OutputStream, command: Int, arg0: Int, arg1: Int, payload: ByteArray) {
        val frame = ByteArrayOutputStream()
        val header = ByteArrayOutputStream()
        fun int(value: Int) {
            header.write(value and 0xff)
            header.write((value shr 8) and 0xff)
            header.write((value shr 16) and 0xff)
            header.write((value shr 24) and 0xff)
        }
        int(command)
        int(arg0)
        int(arg1)
        int(payload.size)
        int(payload.sumOf { it.toInt() and 0xff }.toInt())
        int(command xor 0xffffffff.toInt())
        frame.write(header.toByteArray())
        frame.write(payload)
        stream.write(frame.toByteArray())
        stream.flush()
    }

    private fun read(input: DataInputStream): Packet? {
        return try {
            val header = ByteArray(24)
            input.readFully(header)
            fun int(offset: Int): Int =
                (header[offset].toInt() and 0xff) or
                    ((header[offset + 1].toInt() and 0xff) shl 8) or
                    ((header[offset + 2].toInt() and 0xff) shl 16) or
                    ((header[offset + 3].toInt() and 0xff) shl 24)
            val command = int(0)
            val arg0 = int(4)
            val arg1 = int(8)
            val length = int(12)
            val payload = ByteArray(length)
            if (length > 0) input.readFully(payload)
            Packet(command, arg0, arg1, payload)
        } catch (t: Throwable) {
            Log.i(TAG, "read zakończony: ${t.javaClass.simpleName}")
            null
        }
    }

    private fun name(command: Int): String = when (command) {
        A_CNXN -> "CNXN"
        A_AUTH -> "AUTH"
        A_STLS -> "STLS"
        A_OPEN -> "OPEN"
        A_OKAY -> "OKAY"
        A_WRTE -> "WRTE"
        A_CLSE -> "CLSE"
        else -> "0x${Integer.toHexString(command)}"
    }
}

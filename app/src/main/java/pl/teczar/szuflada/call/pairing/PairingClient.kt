package pl.teczar.szuflada.call.pairing

import android.net.ssl.SSLSockets
import android.os.Build
import android.util.Log
import io.github.dinbtechit.spake2.Spake2Context
import io.github.dinbtechit.spake2.Spake2Role
import pl.teczar.szuflada.call.AdbPubkey
import pl.teczar.szuflada.call.AdbTls
import java.io.BufferedInputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.EOFException
import java.io.IOException
import java.net.InetSocketAddress
import java.net.Socket
import java.security.SecureRandom
import java.security.interfaces.RSAPrivateCrtKey
import javax.crypto.AEADBadTagException
import javax.net.ssl.SSLContext
import javax.net.ssl.SSLSocket

/**
 * Parowanie kodem z własnym `adbd` (AOSP `pairing_connection.cpp`, rola klienta).
 *
 * Dlaczego to istnieje: telefon nie pokazuje okna zgody na nowy klucz, więc aplikacja nie ma
 * jak dostać powłoki `shell` bez komputera. Parowanie kodem to jedyna droga bez roota: klient
 * wysyła swój klucz publiczny zaszyfrowany kluczem wyprowadzonym z sześciocyfrowego kodu,
 * a `adbd` dopisuje go do zaufanych.
 *
 * Kolejność jest istotna i taka jak w AOSP: TLS (z własnym certyfikatem, nie weryfikujemy
 * certyfikatu telefonu) → materiał klucza eksportowany z sesji TLS → SPAKE2 jako ALICE →
 * PeerInfo zaszyfrowane AES-128-GCM. Klient wysyła pierwszy.
 */
internal object PairingClient {

    private const val TAG = "Szuflada"

    /** Etykieta z AOSP `tls_connection.cpp`: 9 znaków i bajt zerowy, razem 10. */
    private const val EXPORTER_LABEL = "adb-label\u0000"
    private const val EXPORTED_BYTES = 64

    /** Nazwy stron z `pairing_auth.cpp` — z bajtem zerowym, po 16 bajtów każda. */
    private const val CLIENT_NAME = "adb pair client\u0000"
    private const val SERVER_NAME = "adb pair server\u0000"

    data class Outcome(val ok: Boolean, val message: String)

    fun pair(
        host: String,
        port: Int,
        code: String,
        key: RSAPrivateCrtKey,
        timeoutMs: Int = 20_000
    ): Outcome {
        val trimmed = code.trim()
        if (trimmed.length != 6 || trimmed.any { !it.isDigit() }) {
            return Outcome(false, "Kod musi mieć dokładnie 6 cyfr.")
        }
        val hostClean = host.trim().ifBlank { "127.0.0.1" }
        // SSLSockets.exportKeyingMaterial istnieje dopiero od API 31 (klasa sama jest od 29).
        // Bez tej bramki na Androidzie 11 leci NoSuchMethodError, którego `catch (Exception)`
        // nie łapie — proces ginie, a użytkownik nie dowiaduje się dlaczego.
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) {
            return Outcome(
                false,
                "Parowanie wymaga Androida 12 lub nowszego (ten telefon ma Android ${Build.VERSION.RELEASE})."
            )
        }
        var socket: Socket? = null
        var tls: SSLSocket? = null
        return try {
            socket = Socket().apply {
                tcpNoDelay = true
                connect(InetSocketAddress(hostClean, port), timeoutMs)
                soTimeout = timeoutMs
            }
            Log.i(TAG, "PAIR_CONN host=$hostClean port=$port")

            val certificate = AdbTls.selfSignedCertificate(key)
            val context = SSLContext.getInstance("TLS")
            context.init(arrayOf(AdbTls.SingleKeyManager(key, certificate)), AdbTls.trustAll(), SecureRandom())
            tls = (context.socketFactory.createSocket(socket, hostClean, port, true) as SSLSocket).apply {
                useClientMode = true
                enabledProtocols = arrayOf("TLSv1.3")
            }
            tls.startHandshake()
            val protocol = tls.session.protocol
            Log.i(TAG, "PAIR_CONN tls=$protocol suite=${tls.session.cipherSuite}")

            if (!SSLSockets.isSupportedSocket(tls)) {
                return Outcome(false, "Ten telefon nie udostępnia materiału klucza z sesji TLS.")
            }
            val exporter = SSLSockets.exportKeyingMaterial(tls, EXPORTER_LABEL, null, EXPORTED_BYTES)
                ?: return Outcome(false, "Nie udało się wyprowadzić materiału klucza z TLS.")
            Log.i(TAG, "PAIR_CONN exporterLen=${exporter.size}")

            val password = trimmed.toByteArray(Charsets.US_ASCII) + exporter
            val spake = Spake2Context(Spake2Role.ALICE, CLIENT_NAME.toByteArray(), SERVER_NAME.toByteArray())
            val ourMessage = spake.generateMessage(password)

            val input = DataInputStream(BufferedInputStream(tls.inputStream))
            val output = DataOutputStream(tls.outputStream)

            write(output, PairingFrames.TYPE_SPAKE2_MSG, ourMessage)
            Log.i(TAG, "PAIR_SPAKE tx=v1 type=0 len=${ourMessage.size}")

            val header = readHeader(input)
                ?: return Outcome(false, "Telefon nie odpowiedział na pierwszą wiadomość parowania.")
            if (header.type != PairingFrames.TYPE_SPAKE2_MSG || header.payloadLength != 32) {
                return Outcome(false, "Nieoczekiwana odpowiedź telefonu (typ ${header.type}, ${header.payloadLength} B).")
            }
            val theirMessage = readFully(input, header.payloadLength)
            val sharedKey = spake.processMessage(theirMessage)
            Log.i(TAG, "PAIR_SPAKE rx=v${header.version} len=${theirMessage.size} keyLen=${sharedKey.size}")

            val auth = PairingAuth(sharedKey)
            val ourText = AdbPubkey.toText(key)
            val ourInfo = PairingFrames.peerInfoPayload(
                PairingFrames.PEER_INFO_TYPE_RSA_PUB_KEY,
                ourText
            )
            val sealed = auth.encrypt(ourInfo)
            write(output, PairingFrames.TYPE_PEER_INFO, sealed)
            Log.i(TAG, "PAIR_PEER_TX len=${sealed.size}")

            val replyHeader = try {
                readHeader(input)
            } catch (e: EOFException) {
                Log.w(TAG, "PAIR_PEER_RX eof — najprawdopodobniej zły kod")
                return Outcome(false, "Telefon odrzucił kod — sprawdź, czy przepisałeś go bez pomyłki.")
            } ?: return Outcome(false, "Telefon zamknął połączenie przed wysłaniem swojej informacji.")
            if (replyHeader.type != PairingFrames.TYPE_PEER_INFO) {
                return Outcome(false, "Nieoczekiwana odpowiedź telefonu (typ ${replyHeader.type}).")
            }
            val replyPayload = readFully(input, replyHeader.payloadLength)
            val theirInfo = try {
                auth.decrypt(replyPayload)
            } catch (e: AEADBadTagException) {
                Log.w(TAG, "PAIR_PEER_RX bad tag — zły kod")
                return Outcome(false, "Telefon odrzucił kod — sprawdź, czy przepisałeś go bez pomyłki.")
            }
            val theirType = theirInfo.firstOrNull()?.toInt()?.and(0xff) ?: -1
            val theirText = theirInfo.copyOfRange(1, theirInfo.size)
                .takeWhile { it != 0.toByte() }
                .toByteArray()
                .toString(Charsets.US_ASCII)
            Log.i(TAG, "PAIR_PEER_RX type=$theirType textLen=${theirText.length}")

            // Telefon musi odesłać własną informację typu „klucz". Bez tego testu odbicie
            // naszego własnego szyfrogramu (ten sam klucz AES, liczniki od zera w obie strony)
            // odszyfrowałoby się poprawnie i wyszłoby „sparowano", choć klucz nie został przyjęty.
            if (theirType != PairingFrames.PEER_INFO_TYPE_RSA_PUB_KEY) {
                return Outcome(false, "Telefon przysłał nieoczekiwaną informację parowania (typ $theirType).")
            }
            // Odbicie naszego własnego szyfrogramu (ten sam klucz AES, liczniki od zera w obie
            // strony) odszyfrowałoby się poprawnie i wyszłoby „sparowano" bez przyjęcia klucza.
            if (theirText == ourText) {
                Log.w(TAG, "PAIR_PEER_RX odbicie własnej informacji")
                return Outcome(false, "Telefon nie potwierdził przyjęcia klucza — spróbuj ponownie ze świeżym kodem.")
            }

            Outcome(true, "Sparowano. Telefon powinien pokazać to urządzenie na liście sparowanych.")
        } catch (e: IOException) {
            Log.w(TAG, "PAIR_FAIL ${e.javaClass.simpleName}: ${e.message}")
            Outcome(false, "Nie udało się połączyć: ${e.message ?: e.javaClass.simpleName}")
        } catch (e: Exception) {
            Log.w(TAG, "PAIR_FAIL ${e.javaClass.simpleName}: ${e.message}")
            Outcome(false, "Błąd parowania: ${e.message ?: e.javaClass.simpleName}")
        } finally {
            runCatching { tls?.close() }
            runCatching { socket?.close() }
        }
    }

    private fun write(output: DataOutputStream, type: Int, payload: ByteArray) {
        output.write(PairingFrames.header(type, payload.size))
        output.write(payload)
        output.flush()
    }

    private fun readHeader(input: DataInputStream): PairingFrames.Header? {
        val bytes = ByteArray(PairingFrames.HEADER_BYTES)
        var read = 0
        while (read < bytes.size) {
            val step = input.read(bytes, read, bytes.size - read)
            if (step < 0) return null
            read += step
        }
        val header = PairingFrames.parseHeader(bytes) ?: return null
        // Długość pochodzi z sieci, więc nie może sterować alokacją: adbd odrzuca 0 i wszystko
        // powyżej 2 * rozmiar PeerInfo, i my robimy to samo (inaczej 0x7FFFFFFF to OOM).
        if (header.payloadLength <= 0 || header.payloadLength > PairingFrames.MAX_PAYLOAD) {
            Log.w(TAG, "PAIR_BAD_LEN type=${header.type} len=${header.payloadLength}")
            return null
        }
        return header
    }

    private fun readFully(input: DataInputStream, length: Int): ByteArray {
        val bytes = ByteArray(length)
        var read = 0
        while (read < length) {
            val step = input.read(bytes, read, length - read)
            if (step < 0) throw EOFException("koniec połączenia po $read z $length bajtów")
            read += step
        }
        return bytes
    }
}

package pl.teczar.szuflada.call

import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.EOFException
import java.io.File
import java.io.IOException
import java.net.InetSocketAddress
import java.net.Socket
import java.security.KeyFactory
import java.security.KeyPairGenerator
import java.security.PrivateKey
import java.security.Signature
import java.security.interfaces.RSAPrivateCrtKey
import java.security.spec.PKCS8EncodedKeySpec
import java.util.Base64

/**
 * Rozmowa z własnym adbd telefonu przez `127.0.0.1:5555`, napisana na gołym protokole ADB.
 *
 * Dlaczego nie biblioteka: `dadb` wysyła pakiet, po którym adbd na tej Motoroli dostaje SIGSEGV
 * (tombstone: `handle_packet` → `strlen` na NULL). Nasz klient wysyła dokładnie to, co wysyła
 * oficjalny adb, i adbd tego nie wywraca — sprawdzone na żywym telefonie.
 *
 * Co robi klient: CNXN → oczekiwanie na AUTH → podpis tokenu kluczem → jeśli telefon klucza nie zna,
 * wysyła klucz publiczny i czeka, aż właściciel kliknie „Zezwól". Ten jeden tap jest nieusuwalny:
 * ten build Motoroli nie zapisuje zgody „Always allow" dla połączeń TCP, więc po restarcie telefonu
 * trzeba go powtórzyć.
 */
class LocalAdb(
    private val host: String = "127.0.0.1",
    private val port: Int = DEFAULT_PORT,
    private val keyDir: File,
    private val onApprovalNeeded: () -> Unit = {}
) {

    class Failure(message: String, cause: Throwable? = null) : IOException(message, cause)

    private var socket: Socket? = null
    private var input: DataInputStream? = null
    private var output: java.io.OutputStream? = null
    private var nextLocalId = 1

    /** Klucz jest tworzony raz i leży w prywatnym katalogu aplikacji. */
    private fun loadOrCreateKey(): PrivateKey {
        keyDir.mkdirs()
        val pkcs8 = File(keyDir, KEY_FILE)
        val factory = KeyFactory.getInstance("RSA")
        if (pkcs8.isFile && pkcs8.length() > 0) {
            return runCatching { factory.generatePrivate(PKCS8EncodedKeySpec(pkcs8.readBytes())) }
                .getOrElse {
                    // Uszkodzony plik nie może zablokować funkcji na zawsze.
                    pkcs8.delete()
                    return newKey(pkcs8)
                }
        }
        return newKey(pkcs8)
    }

    private fun newKey(pkcs8: File): PrivateKey {
        val generator = KeyPairGenerator.getInstance("RSA")
        generator.initialize(2048)
        val pair = generator.generateKeyPair()
        pkcs8.writeBytes(pair.private.encoded)
        val crt = pair.private as RSAPrivateCrtKey
        File(keyDir, PUB_FILE).writeText(
            Base64.getEncoder().encodeToString(publicBlob(crt)) + " szuflada@phone\n"
        )
        return pair.private
    }

    /** Publiczny klucz w formacie Androida: długość modułu, moduł, wykładnik. */
    private fun publicBlob(key: RSAPrivateCrtKey): ByteArray {
        val modulus = trim(key.modulus.toByteArray())
        val exponent = trim(key.publicExponent.toByteArray())
        val blob = ByteArrayOutputStream()
        writeInt(blob, modulus.size)
        blob.write(modulus)
        writeInt(blob, exponent.size)
        blob.write(exponent)
        return blob.toByteArray()
    }

    private fun trim(value: ByteArray): ByteArray {
        var start = 0
        while (start < value.size - 1 && value[start] == 0.toByte()) start++
        return value.copyOfRange(start, value.size)
    }

    /** Łączy się i loguje. Rzuca [Failure] z tekstem, który da się pokazać użytkownikowi. */
    fun connect(approvalNote: String = "") {
        val privateKey = loadOrCreateKey()
        val publicBlob = publicBlob(privateKey as RSAPrivateCrtKey)
        val target = Socket()
        try {
            target.connect(InetSocketAddress(host, port), CONNECT_TIMEOUT_MS)
            target.soTimeout = AUTH_TIMEOUT_MS
        } catch (e: IOException) {
            throw Failure(
                "Telefon nie przyjmuje połączeń na 127.0.0.1:$port. Debugowanie po restarcie" +
                    " trzeba włączyć ponownie (kabel na chwilę albo „Debugowanie bezprzewodowe”).",
                e
            )
        }
        socket = target
        input = DataInputStream(target.getInputStream())
        output = target.getOutputStream()
        try {
            handshake(privateKey, publicBlob, approvalNote)
        } catch (e: Throwable) {
            close()
            throw if (e is Failure) e else Failure("Połączenie z adbd przerwane: ${e.message}", e)
        }
    }

    private fun handshake(privateKey: PrivateKey, publicBlob: ByteArray, approvalNote: String) {
        write(CNXN, VERSION, MAX_DATA, "host::features=shell_v2,cmd,stat_v2\u0000".toByteArray())
        var signatureSent = false
        var publicKeySent = false
        while (true) {
            val packet = read()
            when (packet.command) {
                CNXN -> if (packet.payload.isNotEmpty()) return
                AUTH -> {
                    if (packet.arg0 == AUTH_TOKEN) {
                        if (!signatureSent) {
                            signatureSent = true
                            write(AUTH, AUTH_SIGNATURE, 0, sign(privateKey, packet.payload))
                        } else if (!publicKeySent) {
                            publicKeySent = true
                            onApprovalNeeded()
                            val identity = Base64.getEncoder().encodeToString(publicBlob)
                            write(AUTH, AUTH_RSAPUBLICKEY, 0, "$identity szuflada@phone\u0000".toByteArray())
                        }
                        // Kolejny AUTH po wysłaniu klucza to zwykłe „jeszcze nie kliknął” —
                        // odpowiedź na niego pokazywałaby drugie okno zgody.
                    } else {
                        throw Failure("adbd odpowiedział nieoczekiwanym AUTH ${packet.arg0}")
                    }
                }
                else -> throw Failure("adbd odpowiedział nieoczekiwanym pakietem ${name(packet.command)}")
            }
        }
    }

    /** Wykonuje komendę powłoki i zwraca jej wyjście. */
    fun shell(command: String): String {
        val input = input ?: throw Failure("Brak połączenia z adbd")
        val output = output ?: throw Failure("Brak połączenia z adbd")
        val localId = nextLocalId++
        write(A_OPEN, localId, 0, "shell:$command\u0000".toByteArray())
        val collected = ByteArrayOutputStream()
        while (true) {
            val packet = read()
            when (packet.command) {
                A_OKAY -> write(A_OKAY, localId, packet.arg0, ByteArray(0))
                A_WRTE -> {
                    collected.write(packet.payload)
                    write(A_OKAY, localId, packet.arg0, ByteArray(0))
                }
                A_CLSE -> {
                    write(A_CLSE, localId, packet.arg0, ByteArray(0))
                    return collected.toString(Charsets.UTF_8.name())
                }
            }
        }
    }

    fun close() {
        runCatching { socket?.close() }
        socket = null
        input = null
        output = null
    }

    private fun write(command: Int, arg0: Int, arg1: Int, payload: ByteArray) {
        val out = output ?: throw Failure("Brak połączenia z adbd")
        val header = ByteArrayOutputStream(24)
        writeInt(header, command)
        writeInt(header, arg0)
        writeInt(header, arg1)
        writeInt(header, payload.size)
        writeInt(header, 0) // adbd nie sprawdza już sumy kontrolnej
        writeInt(header, command.inv())
        synchronized(out) {
            out.write(header.toByteArray())
            out.write(payload)
            out.flush()
        }
    }

    private fun read(): Packet {
        val input = input ?: throw Failure("Brak połączenia z adbd")
        val header = ByteArray(24)
        try {
            input.readFully(header)
        } catch (e: EOFException) {
            throw Failure("Telefon zamknął połączenie — najpewniej zgoda nie została kliknięta.", e)
        }
        val command = readInt(header, 0)
        val arg0 = readInt(header, 4)
        val arg1 = readInt(header, 8)
        val length = readInt(header, 12)
        val magic = readInt(header, 20)
        if (magic != command.inv()) throw Failure("Uszkodzony pakiet adbd")
        if (length < 0 || length > MAX_PACKET) throw Failure("Pakiet adbd ma zły rozmiar: $length")
        val payload = ByteArray(length)
        if (length > 0) input.readFully(payload)
        return Packet(command, arg0, arg1, payload)
    }

    private fun sign(key: PrivateKey, token: ByteArray): ByteArray {
        val signature = Signature.getInstance("SHA1withRSA")
        signature.initSign(key)
        signature.update(token)
        return signature.sign()
    }

    private fun writeInt(stream: ByteArrayOutputStream, value: Int) {
        stream.write(value and 0xFF)
        stream.write((value ushr 8) and 0xFF)
        stream.write((value ushr 16) and 0xFF)
        stream.write((value ushr 24) and 0xFF)
    }

    private fun readInt(buffer: ByteArray, offset: Int): Int =
        (buffer[offset].toInt() and 0xFF) or
            ((buffer[offset + 1].toInt() and 0xFF) shl 8) or
            ((buffer[offset + 2].toInt() and 0xFF) shl 16) or
            ((buffer[offset + 3].toInt() and 0xFF) shl 24)

    private fun name(command: Int): String = when (command) {
        CNXN -> "CNXN"
        AUTH -> "AUTH"
        A_OPEN -> "OPEN"
        A_OKAY -> "OKAY"
        A_WRTE -> "WRTE"
        A_CLSE -> "CLSE"
        else -> "0x%08x".format(command)
    }

    private class Packet(val command: Int, val arg0: Int, val arg1: Int, val payload: ByteArray)

    companion object {
        const val DEFAULT_PORT = 5555
        private const val KEY_FILE = "id_rsa.pk8"
        private const val PUB_FILE = "id_rsa.pub"
        private const val CONNECT_TIMEOUT_MS = 4_000
        // Właściciel musi mieć czas na przeczytanie okna zgody i kliknięcie.
        private const val AUTH_TIMEOUT_MS = 120_000
        private const val MAX_PACKET = 1024 * 1024
        private const val VERSION = 0x01000000
        private const val MAX_DATA = 256 * 1024

        private const val CNXN = 0x4e584e43
        private const val AUTH = 0x48545541
        private const val A_OPEN = 0x4e45504f
        private const val A_OKAY = 0x59414b4f
        private const val A_WRTE = 0x45545257
        private const val A_CLSE = 0x45534c43

        private const val AUTH_TOKEN = 1
        private const val AUTH_SIGNATURE = 2
        private const val AUTH_RSAPUBLICKEY = 3
    }
}

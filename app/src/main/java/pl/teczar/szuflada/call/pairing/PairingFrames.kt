package pl.teczar.szuflada.call.pairing

/**
 * Ramkowanie protokołu parowania adb (AOSP `pairing_connection.cpp`).
 *
 * Każda wiadomość to nagłówek `version(1) | type(1) | payloadLength(4, big-endian)` i ładunek.
 * Typy pochodzą z `adb::proto::PairingPacket`: 0 = wiadomość SPAKE2 (jawne 32 bajty),
 * 1 = PeerInfo (8192 bajty zaszyfrowane AES-GCM, czyli 8208 bajtów z tagiem).
 *
 * Uwaga na dwie różne przestrzenie typów, bo łatwo je pomylić: typ pakietu (0/1) to nie to samo,
 * co typ informacji o drugiej stronie (`PeerInfoType`: 0 = klucz RSA, 1 = GUID urządzenia).
 */
internal object PairingFrames {

    const val VERSION = 1

    /** Rozmiar struktury PeerInfo z AOSP: 1 bajt typu + 8191 bajtów danych. */
    const val PEER_INFO_SIZE = 8192

    /** Tag AES-GCM dopisany na końcu zaszyfrowanego ładunku. */
    const val GCM_TAG_BYTES = 16

    const val HEADER_BYTES = 6

    const val TYPE_SPAKE2_MSG = 0
    const val TYPE_PEER_INFO = 1

    /** Typ informacji o drugiej stronie: nasz klucz publiczny w formie tekstowej. */
    const val PEER_INFO_TYPE_RSA_PUB_KEY = 0

    /** Ładunek PeerInfo na drucie: zaszyfrowana struktura razem z tagiem GCM. */
    const val PEER_INFO_PAYLOAD = PEER_INFO_SIZE + GCM_TAG_BYTES

    /** Górna granica ładunku przyjmowanego z sieci — `kMaxPeerInfoSize * 2` z AOSP. */
    const val MAX_PAYLOAD = PEER_INFO_SIZE * 2

    fun header(type: Int, payloadLength: Int): ByteArray = byteArrayOf(
        VERSION.toByte(),
        type.toByte(),
        ((payloadLength ushr 24) and 0xff).toByte(),
        ((payloadLength ushr 16) and 0xff).toByte(),
        ((payloadLength ushr 8) and 0xff).toByte(),
        (payloadLength and 0xff).toByte()
    )

    /** Zwraca `null`, gdy nagłówek jest niepełny albo wersja jest inna niż 1. */
    fun parseHeader(bytes: ByteArray, offset: Int = 0): Header? {
        if (bytes.size - offset < HEADER_BYTES) return null
        val version = bytes[offset].toInt() and 0xff
        if (version != VERSION) return null
        val type = bytes[offset + 1].toInt() and 0xff
        val length = ((bytes[offset + 2].toInt() and 0xff) shl 24) or
            ((bytes[offset + 3].toInt() and 0xff) shl 16) or
            ((bytes[offset + 4].toInt() and 0xff) shl 8) or
            (bytes[offset + 5].toInt() and 0xff)
        // Długość przychodzi z sieci, więc nie może sterować alokacją: ogłaszamy ją nieprawidłową
        // zamiast tworzyć tablicę na gigabajty (adbd robi to samo).
        if (length <= 0 || length > MAX_PAYLOAD) return null
        return Header(version, type, length)
    }

    data class Header(val version: Int, val type: Int, val payloadLength: Int)

    /**
     * Ładunek PeerInfo: tekstowa linia klucza adb (`<base64> <użytkownik>@<host>`) zakończona
     * bajtem zerowym, reszta struktury wyzerowana. adbd czyta to jako napis C
     * (`std::string(reinterpret_cast<const char*>(peer_info->data))`), więc surowe bajty
     * struktury `android_pubkey` albo DER zostałyby ucięte na pierwszym zerze.
     */
    fun peerInfoPayload(type: Int, keyText: String): ByteArray {
        val text = keyText.toByteArray(Charsets.US_ASCII)
        require(text.size < PEER_INFO_SIZE) { "klucz nie mieści się w PeerInfo" }
        require(text.none { it == 0.toByte() }) { "klucz nie może zawierać bajtu zerowego" }
        val out = ByteArray(PEER_INFO_SIZE)
        out[0] = type.toByte()
        text.copyInto(out, destinationOffset = 1)
        return out
    }
}

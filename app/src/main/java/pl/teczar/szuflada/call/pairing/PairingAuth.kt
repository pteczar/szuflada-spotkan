package pl.teczar.szuflada.call.pairing

import javax.crypto.Cipher
import javax.crypto.Mac
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

/**
 * Szyfrowanie wymiany informacji o drugiej stronie w parowaniu adb (AOSP `aes_128_gcm.cpp`).
 *
 * Klucz AES-128 powstaje z klucza SPAKE2 przez HKDF-SHA256 (sól pusta, `info` bez bajtu
 * zerowego), a nonce to dwanaście bajtów, w których licznik zajmuje **bajty 0..7** (kolejność
 * little-endian), a bajty 8..11 są wyzerowane — osobny licznik dla wysyłania i odbioru, oba
 * startują od zera. Tag GCM ma 16 bajtów i jedzie na końcu szyfrogramu.
 */
internal class PairingAuth(keyMaterial: ByteArray) {

    private val key = hkdfSha256(keyMaterial, ByteArray(32), INFO.toByteArray(Charsets.US_ASCII), 16)
    private var encSequence = 0L
    private var decSequence = 0L

    fun encrypt(plain: ByteArray): ByteArray = cipher(Cipher.ENCRYPT_MODE, nextIv(encSequence++), plain)
    fun decrypt(sealed: ByteArray): ByteArray = cipher(Cipher.DECRYPT_MODE, nextIv(decSequence++), sealed)

    private fun cipher(mode: Int, iv: ByteArray, input: ByteArray): ByteArray {
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(mode, SecretKeySpec(key, "AES"), GCMParameterSpec(GCM_TAG_BITS, iv))
        return cipher.doFinal(input)
    }

    private fun nextIv(sequence: Long): ByteArray {
        val iv = ByteArray(12)
        var value = sequence
        for (i in 0 until 8) {
            iv[i] = (value and 0xff).toByte()
            value = value ushr 8
        }
        return iv
    }

    companion object {
        /** 32 bajty bez zera końcowego — dokładnie jak `sizeof(info) - 1` w AOSP. */
        internal const val INFO = "adb pairing_auth aes-128-gcm key"

        private const val GCM_TAG_BITS = 128

        /** HKDF-SHA256 z RFC 5869; pusta sól oznacza 32 bajty zer (tak jak `nullptr, 0` w AOSP). */
        internal fun hkdfSha256(ikm: ByteArray, salt: ByteArray, info: ByteArray, length: Int): ByteArray {
            require(length in 0..255 * 32) { "HKDF-SHA256 wyprowadza najwyżej 8160 bajtów" }
            val mac = Mac.getInstance("HmacSHA256")
            val effectiveSalt = if (salt.isEmpty()) ByteArray(32) else salt
            mac.init(SecretKeySpec(effectiveSalt, "HmacSHA256"))
            val prk = mac.doFinal(ikm)

            mac.init(SecretKeySpec(prk, "HmacSHA256"))
            val out = ByteArray(length)
            var previous = ByteArray(0)
            var written = 0
            var counter = 1
            while (written < length) {
                mac.update(previous)
                mac.update(info)
                mac.update(counter.toByte())
                previous = mac.doFinal()
                val take = minOf(previous.size, length - written)
                previous.copyInto(out, destinationOffset = written, startIndex = 0, endIndex = take)
                written += take
                counter++
            }
            return out
        }
    }
}

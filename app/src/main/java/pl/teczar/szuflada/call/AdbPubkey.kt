package pl.teczar.szuflada.call

import java.io.ByteArrayOutputStream
import java.math.BigInteger
import java.security.interfaces.RSAPrivateCrtKey

/**
 * Klucz publiczny w formacie Androida (`android_pubkey`, 524 bajty), base64 — dokładnie to,
 * co `adbd` czyta z `/data/misc/adb/adb_keys` i co pokazuje w okienku „Zezwól na debugowanie USB".
 *
 * Format (potwierdzony w `system/core/libcrypto_utils/android_pubkey.cpp`):
 * ```
 * uint32 modulus_size_words;   // 64 dla 2048 bitów, LE
 * uint32 n0inv;                // -1 / N[0] mod 2^32, LE
 * uint8  modulus[256];         // LE
 * uint8  rr[256];              // (2^2048)^2 mod N, LE
 * uint32 exponent;             // 65537, LE
 * ```
 *
 * Dlaczego to własny kod: poprzednia wersja `LocalAdb` zapisywała `długość|modulus|długość|wykładnik`,
 * czego `adbd` nie umie odczytać — stąd `Invalid base64 key` w logu i okienko „Zezwól" wracające
 * po każdym restarcie.
 */
object AdbPubkey {

    private const val MODULUS_SIZE = 256
    private const val MODULUS_SIZE_WORDS = MODULUS_SIZE / 4

    fun encode(key: RSAPrivateCrtKey): ByteArray {
        val modulus = key.modulus
        require(modulus.bitLength() <= MODULUS_SIZE * 8) { "klucz większy niż 2048 bitów" }
        val out = ByteArrayOutputStream(MODULUS_SIZE * 2 + 12)
        writeIntLe(out, MODULUS_SIZE_WORDS)
        writeIntLe(out, n0inv(modulus))
        out.write(fixedLe(modulus, MODULUS_SIZE))
        out.write(fixedLe(rr(modulus), MODULUS_SIZE))
        writeIntLe(out, key.publicExponent.toInt())
        return out.toByteArray()
    }

    fun toText(key: RSAPrivateCrtKey, comment: String = "szuflada@phone"): String =
        java.util.Base64.getEncoder().encodeToString(encode(key)) + " " + comment

    /** -1 / (N mod 2^32) mod 2^32 */
    private fun n0inv(n: BigInteger): Int {
        val low = n.and(BigInteger.valueOf(0xffffffffL)).toLong()
        var inverse = low
        repeat(5) { inverse = (inverse * (2 - low * inverse)) and 0xffffffffL }
        return ((0x100000000L - inverse) and 0xffffffffL).toInt()
    }

    /** (2^2048)^2 mod N */
    private fun rr(n: BigInteger): BigInteger =
        BigInteger.ONE.shiftLeft(MODULUS_SIZE * 8).modPow(BigInteger.TWO, n)

    private fun fixedLe(value: BigInteger, size: Int): ByteArray {
        val be = value.toByteArray()
        val magnitude = if (be.size > 1 && be[0] == 0.toByte()) be.copyOfRange(1, be.size) else be
        val out = ByteArray(size)
        val count = minOf(size, magnitude.size)
        for (index in 0 until count) {
            out[index] = magnitude[magnitude.size - 1 - index]
        }
        return out
    }

    private fun writeIntLe(out: ByteArrayOutputStream, value: Int) {
        out.write(value and 0xff)
        out.write((value shr 8) and 0xff)
        out.write((value shr 16) and 0xff)
        out.write((value shr 24) and 0xff)
    }
}

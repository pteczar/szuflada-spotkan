package pl.teczar.szuflada.call.pairing

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import javax.crypto.AEADBadTagException

/**
 * Warstwa szyfrująca parowania: HKDF i AES-128-GCM z licznikiem.
 *
 * Wartość HKDF nie jest przepisana z pamięci — policzyłem ją niezależną implementacją
 * (Python `hmac`/`hashlib`) dla wejścia 22 bajtów i informacji `"adb pairing_auth aes-128-gcm key"`.
 * Jeśli nasza implementacja się rozjedzie, parowanie przestanie działać dopiero na telefonie,
 * więc ten test jest tańszą bramką.
 */
class PairingAuthTest {

    private val info = "adb pairing_auth aes-128-gcm key".toByteArray()

    @Test
    fun `hkdf matches an independent implementation`() {
        val ikm = ByteArray(22) { it.toByte() }
        assertEquals(32, info.size)
        assertArrayEquals(
            hex("42dcdb575bf2e9082116586f51119142"),
            PairingAuth.hkdfSha256(ikm, ByteArray(0), info, 16)
        )
        assertArrayEquals(
            hex("42dcdb575bf2e9082116586f51119142e6d0d7a82a9f10e8e136b81587c71207"),
            PairingAuth.hkdfSha256(ikm, ByteArray(0), info, 32)
        )
    }

    @Test
    fun `encrypt and decrypt round trip`() {
        val auth = PairingAuth(ByteArray(64) { (it * 7).toByte() })
        val plain = "AAAAC3NzaC1lZDI1NTE5 szuflada@phone".toByteArray()
        val sealed = auth.encrypt(plain)
        assertEquals(plain.size + 16, sealed.size)
        assertArrayEquals(plain, auth.decrypt(sealed))
    }

    @Test
    fun `each message uses the next counter so ciphertexts differ`() {
        val auth = PairingAuth(ByteArray(64) { 1 })
        val plain = ByteArray(64) { 5 }
        val first = auth.encrypt(plain)
        val second = auth.encrypt(plain)
        assertNotEquals(first.toList(), second.toList())
    }

    @Test
    fun `decrypting with a different key fails`() {
        val sender = PairingAuth(ByteArray(64) { 1 })
        val receiver = PairingAuth(ByteArray(64) { 2 })
        val sealed = sender.encrypt(ByteArray(32) { 9 })
        var failed = false
        try {
            receiver.decrypt(sealed)
        } catch (e: AEADBadTagException) {
            failed = true
        }
        assertTrue("zły klucz musi odrzucić szyfrogram", failed)
    }

    private fun hex(s: String) = ByteArray(s.length / 2) { s.substring(it * 2, it * 2 + 2).toInt(16).toByte() }
}

package pl.teczar.szuflada.call.pairing

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import pl.teczar.szuflada.ui.pairing.parseTarget
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Ramkowanie parowania adb — sprawdzane na stałych z AOSP.
 *
 * Najważniejszy przypadek to PeerInfo: adbd czyta `data` jako napis C, więc nasz klucz musi
 * tam trafić jako tekst zakończony bajtem zerowym. Włożenie tam surowej struktury klucza
 * (`android_pubkey`) albo DER-a kończy się parowaniem, które „wygląda na udane", a klucz
 * i tak nie działa — ten test pilnuje, żeby tak się nie stało.
 */
class PairingFramesTest {

    @Test
    fun `header is version type and big endian length`() {
        val header = PairingFrames.header(PairingFrames.TYPE_PEER_INFO, PairingFrames.PEER_INFO_PAYLOAD)
        assertEquals(6, header.size)
        assertEquals(1, header[0].toInt())
        assertEquals(1, header[1].toInt())
        // 8208 = 0x00002010
        assertArrayEquals(byteArrayOf(0x00, 0x00, 0x20, 0x10), header.copyOfRange(2, 6))
    }

    @Test
    fun `header round trips and rejects other versions`() {
        val bytes = PairingFrames.header(PairingFrames.TYPE_SPAKE2_MSG, 32)
        val parsed = PairingFrames.parseHeader(bytes)!!
        assertEquals(1, parsed.version)
        assertEquals(PairingFrames.TYPE_SPAKE2_MSG, parsed.type)
        assertEquals(32, parsed.payloadLength)

        val broken = bytes.copyOf().also { it[0] = 2 }
        assertNull(PairingFrames.parseHeader(broken))
        assertNull(PairingFrames.parseHeader(byteArrayOf(1, 0, 0)))
    }

    @Test
    fun `peer info payload is a zero padded c string after the type byte`() {
        val key = "AAAAB3NzaC1yc2EAAAADAQABAAABAQ szuflada@phone"
        val payload = PairingFrames.peerInfoPayload(PairingFrames.PEER_INFO_TYPE_RSA_PUB_KEY, key)
        assertEquals(PairingFrames.PEER_INFO_SIZE, payload.size)
        assertEquals(0, payload[0].toInt())
        val text = payload.copyOfRange(1, 1 + key.length).toString(Charsets.US_ASCII)
        assertEquals(key, text)
        // Po tekście zero — adbd kończy czytanie na pierwszym bajcie zerowym.
        assertEquals(0, payload[1 + key.length].toInt())
        assertTrue(payload.drop(1 + key.length).all { it == 0.toByte() })
    }

    @Test
    fun `payload with a zero inside the key is refused`() {
        val broken = "AAA\u0000BBB szuflada@phone"
        var refused = false
        try {
            PairingFrames.peerInfoPayload(PairingFrames.PEER_INFO_TYPE_RSA_PUB_KEY, broken)
        } catch (e: IllegalArgumentException) {
            refused = true
        }
        assertTrue(refused)
    }

    @Test
    fun `target parses port alone or a whole address with either separator`() {
        assertEquals(Pair("192.168.100.138", 37577), parseTarget("192.168.100.138:37577", "10.0.0.1") ?: error("null"))
        assertEquals(Pair("192.168.100.138", 37577), parseTarget("192.168.100.138.37577", "10.0.0.1") ?: error("null"))
        assertEquals(Pair("192.168.100.138", 37123), parseTarget("37123", "192.168.100.138") ?: error("null"))
        assertEquals(Pair("10.0.0.5", 30001), parseTarget(" 10.0.0.5:30001 ", null) ?: error("null"))
        assertNull(parseTarget("", "10.0.0.1"))
        assertNull("kod to nie port", parseTarget("266133", "10.0.0.1"))
        assertNull("bez adresu nie ma dokąd dzwonić", parseTarget("37123", null))
        assertNull(parseTarget("192.168.100.138:", "10.0.0.1"))
    }

    @Test
    fun `payload length from the peer is bounded before any allocation`() {
        // 0x7FFFFFFF w nagłówku nie może dojść do ByteArray(length).
        val huge = byteArrayOf(1, 1, 0x7F, 0xFF.toByte(), 0xFF.toByte(), 0xFF.toByte())
        assertNull(PairingFrames.parseHeader(huge))
        val zero = byteArrayOf(1, 1, 0, 0, 0, 0)
        assertNull(PairingFrames.parseHeader(zero))
        val max = PairingFrames.header(PairingFrames.TYPE_PEER_INFO, PairingFrames.MAX_PAYLOAD)
        assertEquals(PairingFrames.MAX_PAYLOAD, PairingFrames.parseHeader(max)?.payloadLength)
    }

    @Test
    fun `target refuses a bare address and a host outside the local network`() {
        assertNull("sam adres to nie port", parseTarget("192.168.1.5", null))
        assertNull("host spoza sieci lokalnej", parseTarget("8.8.8.8:1234", null))
        assertEquals(Pair("10.0.0.7", 37577), parseTarget("10.0.0.7.37577", null) ?: error("null"))
        assertEquals(Pair("192.168.100.138", 37577), parseTarget("192.168.100.138.37577", null) ?: error("null"))
    }

    @Test
    fun `encrypted peer info is sixteen bytes longer than the struct`() {
        assertEquals(PairingFrames.PEER_INFO_SIZE + PairingFrames.GCM_TAG_BYTES, PairingFrames.PEER_INFO_PAYLOAD)
        assertEquals(8208, PairingFrames.PEER_INFO_PAYLOAD)
    }
}

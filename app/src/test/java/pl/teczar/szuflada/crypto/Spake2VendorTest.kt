package pl.teczar.szuflada.crypto

import io.github.dinbtechit.spake2.Curve25519
import io.github.dinbtechit.spake2.Spake2Context
import io.github.dinbtechit.spake2.Spake2Role
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.math.BigInteger

/**
 * Kontrola kandydata do parowania (SPAKE2) przed włączeniem go do aplikacji.
 *
 * Sprawdzamy to, co da się sprawdzić bez telefonu: punkty M i N muszą mieć współrzędne
 * udokumentowane w BoringSSL, punkt bazowy musi mieć rząd L, a obie strony wymiany muszą
 * dostać ten sam klucz tylko przy tym samym haśle. Zgodność bajtową z adbd potwierdzi
 * dopiero prawdziwe parowanie — ten test wyłapuje błędy arytmetyki zawczasu.
 */
class Spake2VendorTest {

    private val p = BigInteger.ONE.shiftLeft(255).subtract(BigInteger.valueOf(19))
    private val client = "adb pair client\u0000".toByteArray()
    private val server = "adb pair server\u0000".toByteArray()

    private fun alice() = Spake2Context(Spake2Role.ALICE, client, server)
    private fun bob() = Spake2Context(Spake2Role.BOB, server, client)

    private fun xy(hex: String): Pair<BigInteger, BigInteger> {
        val point = Curve25519.decode(hexBytes(hex)) ?: error("$hex nie jest punktem na krzywej")
        // Współrzędne rzutowane: x = X/Z, y = Y/Z
        val z = point.c[2]
        val zi = limbsToBig(z).modInverse(p)
        return limbsToBig(point.c[0]).multiply(zi).mod(p) to limbsToBig(point.c[1]).multiply(zi).mod(p)
    }

    /** Limby są znakowane (tak trzyma je arytmetyka pola), więc składamy je bez maskowania. */
    private fun limbsToBig(limbs: LongArray): BigInteger {
        var v = BigInteger.ZERO
        for (i in limbs.indices.reversed()) {
            v = v.shiftLeft(16).add(BigInteger.valueOf(limbs[i]))
        }
        return v.mod(p)
    }

    private fun hexBytes(s: String) = ByteArray(s.length / 2) { s.substring(it * 2, it * 2 + 2).toInt(16).toByte() }

    private fun hex(b: ByteArray) = b.joinToString("") { "%02x".format(it) }

    @Test
    fun `M and N match the coordinates documented in BoringSSL`() {
        assertEquals(
            BigInteger("31406539342727633121250288103050113562375374900226415211311216773867585644232") to
                BigInteger("21177308356423958466833845032658859666296341766942662650232962324899758529114"),
            xy("5ada7e4bf6ddd9adb6626d32131c6b5c51a1e347a3478f53cfcf441b88eed12e")
        )
        assertEquals(
            BigInteger("49918732221787544735331783592030787422991506689877079631459872391322455579424") to
                BigInteger("54629554431565467720832445949441049581317094546788069926228343916274969994000"),
            xy("10e3df0ae37d8e7a99b5fe74b44672103dbddcbd06af680d71329a11693bc778")
        )
    }

    @Test
    fun `base point encodes canonically and has order L`() {
        assertEquals("5866666666666666666666666666666666666666666666666666666666666666", hex(Curve25519.encode(Curve25519.BASE)))
        val atOrder = Curve25519.multiply(Curve25519.BASE, Curve25519.L)
        // L * B to punkt neutralny: kodowanie (0, 1) z niewidocznym znakiem x
        val enc = hex(Curve25519.encode(atOrder))
        assertTrue("L*B = $enc", enc == "01" + "00".repeat(31) || enc == "01" + "00".repeat(30) + "80")
    }

    @Test
    fun `both sides agree on the key only with the same password`() {
        val pw = "123456".toByteArray()
        val alice = Spake2Context(Spake2Role.ALICE, "adb pair client\u0000".toByteArray(), "adb pair server\u0000".toByteArray())
        val bob = Spake2Context(Spake2Role.BOB, "adb pair server\u0000".toByteArray(), "adb pair client\u0000".toByteArray())
        val aliceMsg = alice.generateMessage(pw)
        val bobMsg = bob.generateMessage(pw)
        assertEquals(32, aliceMsg.size)
        assertNotNull(Curve25519.decode(aliceMsg))
        assertNotNull(Curve25519.decode(bobMsg))
        assertArrayEquals(alice.processMessage(bobMsg), bob.processMessage(aliceMsg))

        // Zły kod: druga strona liczy klucz z innego hasła — klucze muszą się różnić.
        val goodMsg = bob().let { it.generateMessage(pw) }
        val badMsg = bob().let { it.generateMessage("654321".toByteArray()) }
        val fromGood = alice().let { it.generateMessage(pw); it.processMessage(goodMsg) }
        val fromBad = alice().let { it.generateMessage(pw); it.processMessage(badMsg) }
        assertTrue("zły kod nie może dać tego samego klucza", !fromGood.contentEquals(fromBad))
    }

    @Test
    fun `peer message that is not a curve point is rejected`() {
        var rejected = 0
        // Kontekst jest jednorazowy, więc każda próba dostaje świeży.
        for (seed in 1..8) {
            val junk = ByteArray(32) { ((seed * 31 + it * 17) and 0xff).toByte() }
            val a = alice()
            a.generateMessage("123456".toByteArray())
            try {
                a.processMessage(junk)
            } catch (e: IllegalArgumentException) {
                rejected++
            }
        }
        assertTrue("odrzucono $rejected z 8", rejected > 0)
    }
}

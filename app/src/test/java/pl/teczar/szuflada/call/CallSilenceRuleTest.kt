package pl.teczar.szuflada.call

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Auto-stop zamyka nagranie po ciszy — ale tylko wtedy, gdy wcześniej usłyszał rozmowę.
 * Bez tego warunku uzbrojenie na cały dzień kończyłoby się przed pierwszym dzwonkiem.
 */
class CallSilenceRuleTest {

    @Test
    fun `silence alone never ends the session`() {
        assertFalse(CallSilenceRule.isCallOver(false, 0))
        assertFalse(CallSilenceRule.isCallOver(false, 10 * 60 * 1000L))
    }

    @Test
    fun `short gap during a call does not end it`() {
        assertFalse(CallSilenceRule.isCallOver(true, 5_000))
        assertFalse(CallSilenceRule.isCallOver(true, CallSilenceRule.SILENCE_STOP_MS - 1))
    }

    @Test
    fun `long silence after audio ends the capture`() {
        assertTrue(CallSilenceRule.isCallOver(true, CallSilenceRule.SILENCE_STOP_MS))
        assertTrue(CallSilenceRule.isCallOver(true, 60_000))
    }

    @Test
    fun `threshold sits above line noise`() {
        assertTrue(CallSilenceRule.PEAK_THRESHOLD in 200..1000)
    }
}

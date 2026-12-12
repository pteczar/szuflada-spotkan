package pl.teczar.szuflada.call

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CallArmingTest {

    @Test
    fun `only armed can record`() {
        assertTrue(CallArming.canRecord(CallArmingState.ARMED))
        assertFalse(CallArming.canRecord(CallArmingState.NOT_PAIRED))
        assertFalse(CallArming.canRecord(CallArmingState.DAEMON_DOWN))
    }

    @Test
    fun `label says what to do next`() {
        assertEquals("Nagraj rozmowę", CallArming.label(CallArmingState.ARMED))
        assertEquals("Sparuj nagrywanie rozmów", CallArming.label(CallArmingState.NOT_PAIRED))
        assertEquals("Uruchom nagrywanie rozmów", CallArming.label(CallArmingState.DAEMON_DOWN))
    }

    @Test
    fun `explanation is empty only when armed`() {
        assertEquals("", CallArming.explanation(CallArmingState.ARMED))
        assertTrue(CallArming.explanation(CallArmingState.NOT_PAIRED).isNotBlank())
        assertTrue(CallArming.explanation(CallArmingState.DAEMON_DOWN).isNotBlank())
    }
}

package pl.teczar.szuflada.rec

import org.junit.Assert.assertEquals
import org.junit.Test

class CallAutoResumeRuleTest {

    @Test
    fun `rozmowa w toku czeka`() {
        assertEquals(
            CallAutoResumeRule.Action.WAIT,
            CallAutoResumeRule.decide(paused = true, inCall = true, waitedMs = 60_000, normalMs = 0, attempts = 0)
        )
    }

    @Test
    fun `tryb wrocil ale krotko - jeszcze czekamy`() {
        assertEquals(
            CallAutoResumeRule.Action.WAIT,
            CallAutoResumeRule.decide(paused = true, inCall = false, waitedMs = 60_000, normalMs = 1_000, attempts = 0)
        )
    }

    @Test
    fun `tryb NORMAL przez grace - wznow`() {
        assertEquals(
            CallAutoResumeRule.Action.RESUME,
            CallAutoResumeRule.decide(paused = true, inCall = false, waitedMs = 60_000, normalMs = 3_000, attempts = 0)
        )
    }

    @Test
    fun `po trzech probach daj spokoj`() {
        assertEquals(
            CallAutoResumeRule.Action.GIVE_UP,
            CallAutoResumeRule.decide(paused = true, inCall = false, waitedMs = 60_000, normalMs = 3_000, attempts = 3)
        )
    }

    @Test
    fun `pauza nie zwiaze z rozmowa - koniec obserwacji`() {
        assertEquals(
            CallAutoResumeRule.Action.STOP_WAITING,
            CallAutoResumeRule.decide(paused = false, inCall = false, waitedMs = 60_000, normalMs = 3_000, attempts = 0)
        )
    }

    @Test
    fun `rozmowa dluzej niz limit - oddaj z przerwaniem`() {
        assertEquals(
            CallAutoResumeRule.Action.GIVE_UP,
            CallAutoResumeRule.decide(
                paused = true,
                inCall = true,
                waitedMs = CallAutoResumeRule.MAX_WAIT_MS + 1,
                normalMs = 0,
                attempts = 0
            )
        )
    }

    @Test
    fun `limit czekania ma pierwszenstwo przed rozmowa w toku`() {
        assertEquals(
            CallAutoResumeRule.Action.GIVE_UP,
            CallAutoResumeRule.decide(paused = true, inCall = true, waitedMs = CallAutoResumeRule.MAX_WAIT_MS, normalMs = 0, attempts = 0)
        )
    }
}

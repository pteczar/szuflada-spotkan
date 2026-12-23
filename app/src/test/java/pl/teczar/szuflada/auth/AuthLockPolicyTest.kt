package pl.teczar.szuflada.auth

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AuthLockPolicyTest {

    @Test
    fun `wylaczona blokada nigdy nie zaslania aplikacji`() {
        assertFalse(AuthLockPolicy.coldStartLocked(false))
        assertFalse(AuthLockPolicy.relockOnReturn(enabled = false, timeoutMs = 0, awayMs = 999_999))
    }

    @Test
    fun `zimny start z wlaczona blokada od razu pokazuje bramke`() {
        assertTrue(AuthLockPolicy.coldStartLocked(true))
    }

    @Test
    fun `powrot z tla krotszy niz limit nie blokuje ponownie`() {
        assertFalse(AuthLockPolicy.relockOnReturn(true, 60_000, 59_999))
    }

    @Test
    fun `dokladnie po uplywie limitu blokuje ponownie`() {
        assertTrue(AuthLockPolicy.relockOnReturn(true, 60_000, 60_000))
    }

    @Test
    fun `natychmiast znaczy kazdy powrot z tla`() {
        assertTrue(AuthLockPolicy.relockOnReturn(true, 0, 0))
        assertTrue(AuthLockPolicy.relockOnReturn(true, 0, 1))
    }

    @Test
    fun `czas spoza listy wraca do domyslnego`() {
        assertEquals(AuthLockPolicy.DEFAULT_TIMEOUT_MS, AuthLockPolicy.normalizeTimeout(1_234))
        assertEquals(60_000L, AuthLockPolicy.DEFAULT_TIMEOUT_MS)
    }

    @Test
    fun `kazda opcja z listy przechodzi normalizacje bez zmian`() {
        AuthLockPolicy.TIMEOUTS.forEach { (ms, _) ->
            assertEquals(ms, AuthLockPolicy.normalizeTimeout(ms))
        }
    }

    @Test
    fun `przelacznika nie da sie wlaczyc bez blokady ekranu`() {
        assertFalse(AuthLockPolicy.canEnable(canAuthenticate = false))
        assertTrue(AuthLockPolicy.canEnable(canAuthenticate = true))
    }
}

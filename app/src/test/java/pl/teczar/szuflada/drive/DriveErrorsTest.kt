package pl.teczar.szuflada.drive

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * A05: błędy inne niż brak sieci muszą mówić człowiekowi, co zrobić — inaczej kolejka
 * ponawia w kółko to, czego ponowić nie da się naprawić bez decyzji użytkownika.
 */
class DriveErrorsTest {

    @Test
    fun `401 to wygasly dostep i wymaga ponownego polaczenia`() {
        val e = DriveErrors.fromHttp(401, null)
        assertTrue(e is DriveException.Auth)
        assertTrue((e as DriveException.Auth).message!!.contains("wygasł"))
        assertTrue(e.retryable)
    }

    @Test
    fun `403 z powodu miejsca mowi o miejscu na dysku`() {
        val body = """{"error":{"message":"The user's Drive storage quota has been exceeded.","errors":[{"reason":"storageQuotaExceeded"}]}}"""
        val e = DriveErrors.fromHttp(403, body)
        assertTrue(e is DriveException.Forbidden)
        assertTrue(e.message!!.contains("brakuje miejsca"))
        assertFalse(e.retryable)
        assertTrue(e.needsUserAction)
    }

    @Test
    fun `403 z powodu uprawnien mowi o uprawnieniach`() {
        val body = """{"error":{"message":"The user does not have sufficient permissions for this file.","errors":[{"reason":"insufficientFilePermissions"}]}}"""
        val e = DriveErrors.fromHttp(403, body)
        assertTrue(e.message!!.contains("Brak uprawnień"))
    }

    @Test
    fun `403 bez znanego powodu daje ogolny komunikat o dostepie`() {
        val e = DriveErrors.fromHttp(403, null)
        assertTrue(e.message!!.contains("Dysk odmówił dostępu"))
    }

    @Test
    fun `404 mowi ze plik mogl zostac usuniety`() {
        val e = DriveErrors.fromHttp(404, null)
        assertTrue(e is DriveException.NotFound)
        assertTrue(e.message!!.contains("Mógł zostać usunięty"))
    }

    @Test
    fun `409 mowi o duplikacie nazwy`() {
        val e = DriveErrors.fromHttp(409, null)
        assertTrue(e is DriveException.Conflict)
        assertTrue(e.message!!.contains("Zmień nazwę"))
    }

    @Test
    fun `429 jest ponawialne i respektuje Retry-After`() {
        val e = DriveErrors.fromHttp(429, null, retryAfterHeader = "120")
        assertTrue(e is DriveException.Transient)
        assertEquals(120_000L, (e as DriveException.Transient).retryAfterMs)
        assertTrue(e.retryable)
    }

    @Test
    fun `5xx jest ponawialne bez decyzji czlowieka`() {
        val e = DriveErrors.fromHttp(503, null)
        assertTrue(e.retryable)
        assertFalse(e.needsUserAction)
    }

    @Test
    fun `416 mowi o pozycji odsluchu poza plikiem`() {
        val e = DriveErrors.fromHttp(416, null)
        assertTrue(e.message!!.contains("pozycja odsłuchu"))
    }

    @Test
    fun `brak sieci nie gubi danych`() {
        val e = DriveErrors.network(java.io.IOException("timeout"))
        assertTrue(e.retryable)
        assertTrue(e.message!!.contains("Zmiany poczekają"))
        assertNull((e as DriveException.Transient).status)
    }

    @Test
    fun `Retry-After jako data HTTP w przyszlosci daje dodatni czas`() {
        val now = 1_700_000_000_000L
        val format = java.text.SimpleDateFormat("EEE, dd MMM yyyy HH:mm:ss zzz", java.util.Locale.US)
        format.timeZone = java.util.TimeZone.getTimeZone("GMT")
        val inMinute = format.format(java.util.Date(now + 60_000))
        val ms = DriveErrors.retryAfterMs(inMinute, now)
        assertTrue("oczekiwano dodatniego czasu, było $ms", (ms ?: -1) > 0)
    }

    @Test
    fun `Retry-After z data w przeszlosci to zero`() {
        val now = 1_700_000_000_000L
        val format = java.text.SimpleDateFormat("EEE, dd MMM yyyy HH:mm:ss zzz", java.util.Locale.US)
        format.timeZone = java.util.TimeZone.getTimeZone("GMT")
        val past = format.format(java.util.Date(now - 60_000))
        assertEquals(0L, DriveErrors.retryAfterMs(past, now))
    }

    @Test
    fun `wiadomosc z ciala odpowiedzi jest wyciagana`() {
        val body = """{"error":{"message":"Bad Request"}}"""
        assertEquals("Bad Request", DriveErrors.messageFromBody(body))
    }
}

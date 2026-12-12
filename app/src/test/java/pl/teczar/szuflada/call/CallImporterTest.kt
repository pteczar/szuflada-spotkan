package pl.teczar.szuflada.call

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDateTime
import java.time.ZoneId

/**
 * Identyfikator i czas startu sesji muszą być powtarzalne: import uruchamia się przy
 * każdym starcie aplikacji, a te same dane nie mogą dać dwóch wpisów ani dwóch dat.
 */
class CallImporterTest {

    @Test
    fun `meeting id is derived from the session name and stays stable`() {
        val first = CallImporter.meetingIdFor("20261212_210024")
        val second = CallImporter.meetingIdFor("20261212_210024")
        assertEquals(first, second)
        assertEquals("call-20261212_210024", first)
    }

    @Test
    fun `meeting id replaces characters that do not belong in a file name`() {
        val id = CallImporter.meetingIdFor(" 2026 12 12/21:00 ")
        assertEquals("call-2026-12-12-21-00", id)
        assertTrue(id.none { it == ' ' || it == '/' || it == ':' })
    }

    @Test
    fun `start time comes from the sidecar when it is present`() {
        val fromSidecar = 1_766_000_000_000L
        assertEquals(fromSidecar, CallImporter.startedAtOf("20261212_210024", fromSidecar))
    }

    @Test
    fun `start time falls back to the session name`() {
        val expected = LocalDateTime.of(2026, 12, 12, 21, 0, 24)
            .atZone(ZoneId.systemDefault())
            .toInstant()
            .toEpochMilli()
        assertEquals(expected, CallImporter.startedAtOf("20261212_210024", 0L))
    }

    @Test
    fun `a name without a timestamp yields no start time instead of a guess`() {
        assertEquals(0L, CallImporter.startedAtOf("sesja-bez-daty", 0L))
    }
}

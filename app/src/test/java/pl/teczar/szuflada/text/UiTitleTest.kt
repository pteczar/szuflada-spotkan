package pl.teczar.szuflada.text

import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.ZoneId

/**
 * W jednej liście leżą spotkania i rozmowy, więc wiersz bez tematu musi sam mówić, czym jest.
 * Nazwa pliku zostaje bez zmian — to tylko warstwa wyświetlania.
 */
class UiTitleTest {

    private val start = java.time.ZonedDateTime.of(2026, 12, 13, 1, 0, 0, 0, ZoneId.of("Europe/Warsaw"))
        .toInstant().toEpochMilli()

    @Test
    fun `topic wins over everything`() {
        assertEquals(
            "Rozmowa z Adą",
            NameBuilder.uiTitle("Rozmowa z Adą", null, isCall = true, startUtcMs = start, zoneId = "Europe/Warsaw")
        )
    }

    @Test
    fun `untitled call introduces itself with the hour`() {
        assertEquals(
            "Rozmowa · 01:00",
            NameBuilder.uiTitle(null, null, isCall = true, startUtcMs = start, zoneId = "Europe/Warsaw")
        )
    }

    @Test
    fun `untitled meeting says meeting`() {
        assertEquals(
            "Spotkanie · 01:00",
            NameBuilder.uiTitle(null, null, isCall = false, startUtcMs = start, zoneId = "Europe/Warsaw")
        )
    }

    @Test
    fun `topic from the file name is still better than a generic label`() {
        assertEquals(
            "Renome",
            NameBuilder.uiTitle(null, "2026-12-08_09-00_10-00 — Renome", isCall = false, startUtcMs = start, zoneId = "Europe/Warsaw")
        )
    }

    @Test
    fun `broken zone does not crash the list`() {
        val text = NameBuilder.uiTitle(null, null, isCall = true, startUtcMs = start, zoneId = "Nie/Ma")
        org.junit.Assert.assertTrue(text.startsWith("Rozmowa"))
    }
}

package pl.teczar.szuflada.text

import org.junit.Assert.assertEquals
import org.junit.Test

/** Tytuł widoczny dla użytkownika musi być ten sam na liście, karcie i w eksporcie. */
class DisplayTitleTest {

    @Test
    fun `ręczny temat wygrywa z nazwą pliku`() {
        assertEquals("Zarząd", NameBuilder.displayTitle("Zarząd", "2026-12-07_19-44_19-45 — Inny"))
    }

    @Test
    fun `brak tematu bierze się z nazwy pliku`() {
        assertEquals("Rename", NameBuilder.displayTitle(null, "2026-12-07_19-44_19-45 — Rename"))
    }

    @Test
    fun `pusty temat traktujemy jak brak`() {
        assertEquals("Rename", NameBuilder.displayTitle("   ", "2026-12-07_19-44_19-45 — Rename"))
    }

    @Test
    fun `bez tematu i bez sufiksu zostaje Bez tematu`() {
        assertEquals("Bez tematu", NameBuilder.displayTitle(null, "2026-12-07_19-44_19-45"))
    }
}

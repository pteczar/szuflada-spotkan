package pl.teczar.szuflada.text

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SearchNormalizerTest {

    @Test
    fun mapsPolishDiacritics() {
        assertEquals("zrodlo", TextNormalizer.searchForm("źródło"))
        assertEquals("zazolc gesla jazn", TextNormalizer.searchForm("Zażółć gęślą jaźń"))
        assertEquals("lodz", TextNormalizer.searchForm("Łódź"))
    }

    @Test
    fun lowercasesWholeText() {
        assertEquals("ala ma kota", TextNormalizer.searchForm("ALA MA KOTA"))
        assertEquals("zrodlo", TextNormalizer.searchForm("ŹRÓDŁO"))
    }

    @Test
    fun collapsesWhitespace() {
        assertEquals("ala ma kota", TextNormalizer.searchForm("  Ala   ma\tkota\n"))
        assertEquals("ala ma kota", TextNormalizer.searchForm("Ala\n\nma   kota"))
    }

    @Test
    fun treatsNonBreakingSpaceAsSpace() {
        assertEquals("ala ma kota", TextNormalizer.searchForm("Ala\u00A0ma kota"))
    }

    @Test
    fun keepsPunctuationAndDigits() {
        assertEquals("cena 12,50 zl", TextNormalizer.searchForm("Cena 12,50 zł"))
    }

    @Test
    fun stripsForeignAccents() {
        assertEquals("cafe", TextNormalizer.searchForm("café"))
    }

    @Test
    fun emptyInputGivesEmptyOutput() {
        assertEquals("", TextNormalizer.searchForm(""))
        assertEquals("", TextNormalizer.searchForm("   "))
    }

    @Test
    fun queryWithoutDiacriticsMatchesOriginal() {
        val original = TextNormalizer.searchForm("To jest źródło prawdy")

        assertTrue(original.contains(TextNormalizer.searchForm("zrodlo")))
        assertTrue(original.contains(TextNormalizer.searchForm("ŹRÓDŁO")))
    }

    @Test
    fun doesNotChangeLengthOfSimpleAsciiWords() {
        val ascii = "budzet wyjazdu"

        assertEquals(ascii, TextNormalizer.searchForm(ascii))
        assertFalse(TextNormalizer.searchForm(ascii).contains("  "))
    }
}

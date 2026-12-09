package pl.teczar.szuflada.text

import java.text.Normalizer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class AutoLinkTest {

    @Test
    fun identicalNameInSameFolderIsExact() {
        val name = "2026-12-04_10-00_10-45 — Plan wyjazdu"

        val result = AutoLink.matchReason(name, name, true)

        assertEquals(MatchKind.EXACT, result.kind)
        assertEquals(MatchCode.SAME_NAME, result.code)
        assertTrue(result.isExact)
    }

    @Test
    fun exactIgnoresCase() {
        val result = AutoLink.matchReason(
            "2026-12-04_10-00_10-45 — Plan wyjazdu",
            "2026-12-04_10-00_10-45 — PLAN WYJAZDU",
            true
        )

        assertEquals(MatchKind.EXACT, result.kind)
    }

    @Test
    fun exactIgnoresUnicodeNormalizationForm() {
        val nfc = "Zażółć gęślą jaźń"
        val nfd = Normalizer.normalize(nfc, Normalizer.Form.NFD)
        assertNotEquals(nfc, nfd)

        val result = AutoLink.matchReason(nfc, nfd, true)

        assertEquals(MatchKind.EXACT, result.kind)
    }

    @Test
    fun exactIgnoresFileExtension() {
        val base = "2026-12-04_10-00_10-45 — Plan wyjazdu"

        val result = AutoLink.matchReason("$base.m4a", "$base.txt", true)

        assertEquals(MatchKind.EXACT, result.kind)
    }

    @Test
    fun identicalNameInAnotherFolderOnlySuggests() {
        val name = "2026-12-04_10-00_10-45 — Plan wyjazdu"

        val result = AutoLink.matchReason(name, name, false)

        assertEquals(MatchKind.SUGGEST, result.kind)
        assertEquals(MatchCode.SAME_NAME_OTHER_FOLDER, result.code)
        assertFalse(result.isExact)
        assertTrue(result.reason.isNotEmpty())
    }

    @Test
    fun sameStartDateTimeSuggests() {
        val result = AutoLink.matchReason(
            "2026-12-04_10-00_10-45 — Plan wyjazdu",
            "2026-12-04_10-00_10-52 — Plan wyjazdu",
            true
        )

        assertEquals(MatchKind.SUGGEST, result.kind)
        assertEquals(MatchCode.SAME_START, result.code)
    }

    @Test
    fun sameDateSuggests() {
        val result = AutoLink.matchReason("2026-12-04_10-00_10-45", "2026-12-04_14-00_14-30", true)

        assertEquals(MatchKind.SUGGEST, result.kind)
        assertEquals(MatchCode.SAME_DATE, result.code)
    }

    @Test
    fun sameTimeOnAnotherDaySuggests() {
        val result = AutoLink.matchReason("2026-12-04_10-00_10-45", "2026-12-05_10-00_10-30", true)

        assertEquals(MatchKind.SUGGEST, result.kind)
        assertEquals(MatchCode.SAME_TIME, result.code)
    }

    @Test
    fun sharedWordsSuggestWithReason() {
        val result = AutoLink.matchReason("Notatka — budżet wyjazdu", "budżet wyjazdu szkic", true)

        assertEquals(MatchKind.SUGGEST, result.kind)
        assertEquals(MatchCode.SHARED_WORDS, result.code)
        assertEquals(listOf("budzet", "wyjazdu"), result.sharedWords)
        assertTrue(result.reason.startsWith("Wspólne słowa:"))
    }

    @Test
    fun singleSharedWordIsNotEnough() {
        val result = AutoLink.matchReason("Alfa beta", "Alfa gamma", true)

        assertEquals(MatchKind.NONE, result.kind)
        assertEquals(MatchCode.NONE, result.code)
        assertTrue(result.reason.isEmpty())
    }

    @Test
    fun unrelatedNamesReturnNone() {
        val result = AutoLink.matchReason("Zebra", "Kwiat", true)

        assertEquals(MatchKind.NONE, result.kind)
    }

    @Test
    fun blankNamesReturnNone() {
        assertEquals(MatchKind.NONE, AutoLink.matchReason("", "cokolwiek", true).kind)
        assertEquals(MatchKind.NONE, AutoLink.matchReason("cokolwiek", "   ", true).kind)
    }

    @Test
    fun comparesNamesWithoutTouchingFiles() {
        // Pliki o tych nazwach nie istnieją — reguła porównuje wyłącznie napisy.
        val result = AutoLink.matchReason("2026-12-04_10-00_10-45", "2026-12-04_10-00_10-45.txt", true)

        assertEquals(MatchKind.EXACT, result.kind)
    }
}

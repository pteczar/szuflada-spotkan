package pl.teczar.szuflada.text

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** A13: wybór trafień w transkrypcie — kilka trafień, brak trafień, powtórki w segmencie. */
class TranscriptHitsTest {

    @Test
    fun findsHitsAcrossSegmentsInReadingOrder() {
        val segments = listOf(
            SourceSegment(0, "Pierwszy klucz do sprawy."),
            SourceSegment(1, "Bez trafienia tutaj."),
            SourceSegment(5, "Drugi klucz i trzeci klucz.")
        )

        val hits = TranscriptHits.find(segments, "klucz")

        assertEquals(3, hits.size)
        assertEquals(listOf(0, 5, 5), hits.map { it.segmentOrdinal })
        assertEquals(listOf(0, 2, 2), hits.map { it.segmentIndex })
        assertEquals(listOf(0, 0, 1), hits.map { it.occurrence })
        hits.forEach { hit ->
            val segment = segments[hit.segmentIndex]
            assertEquals("klucz", segment.text.substring(hit.start, hit.end))
        }
    }

    @Test
    fun findsEveryOccurrenceInsideOneSegment() {
        val segments = listOf(SourceSegment(3, "klucz, klucz i klucz"))

        val hits = TranscriptHits.find(segments, "klucz")

        assertEquals(3, hits.size)
        assertEquals(listOf(0, 1, 2), hits.map { it.occurrence })
        assertEquals(listOf(0, 7, 15), hits.map { it.start })
        assertEquals(listOf(5, 12, 20), hits.map { it.end })
        hits.forEach { hit -> assertEquals(3, hit.segmentOrdinal) }
    }

    @Test
    fun noHitsWhenQueryIsAbsent() {
        val segments = listOf(
            SourceSegment(0, "Pierwszy segment."),
            SourceSegment(1, "Drugi segment.")
        )

        assertTrue(TranscriptHits.find(segments, "klucz").isEmpty())
    }

    @Test
    fun blankQueryGivesNoHits() {
        val segments = listOf(SourceSegment(0, "cokolwiek"))

        assertTrue(TranscriptHits.find(segments, "").isEmpty())
        assertTrue(TranscriptHits.find(segments, "   ").isEmpty())
    }

    @Test
    fun noTranscriptGivesNoHits() {
        assertTrue(TranscriptHits.find(emptyList(), "klucz").isEmpty())
    }

    @Test
    fun matchesWithoutDiacriticsAndHighlightsOriginalFragment() {
        val segments = listOf(SourceSegment(0, "To jest źródło prawdy"))

        val hits = TranscriptHits.find(segments, "zrodlo")

        assertEquals(1, hits.size)
        assertEquals("źródło", segments[0].text.substring(hits[0].start, hits[0].end))
        assertEquals(8, hits[0].start)
        assertEquals(14, hits[0].end)
    }

    @Test
    fun queryWithDiacriticsMatchesPlainText() {
        val segments = listOf(SourceSegment(0, "zrodlo bez ogonkow"))

        val hits = TranscriptHits.find(segments, "ŹRÓDŁO")

        assertEquals(1, hits.size)
        assertEquals("zrodlo", segments[0].text.substring(hits[0].start, hits[0].end))
    }

    @Test
    fun ignoresLetterCase() {
        val segments = listOf(SourceSegment(0, "Klucz leży na stole"))

        val hits = TranscriptHits.find(segments, "KLUCZ")

        assertEquals(1, hits.size)
        assertEquals("Klucz", segments[0].text.substring(hits[0].start, hits[0].end))
    }

    @Test
    fun collapsedWhitespaceStillCoversOriginalText() {
        val segments = listOf(SourceSegment(0, "klucz   do sprawy"))

        val hits = TranscriptHits.find(segments, "klucz do")

        assertEquals(1, hits.size)
        assertEquals("klucz   do", segments[0].text.substring(hits[0].start, hits[0].end))
    }

    @Test
    fun startIndexPrefersSegmentTappedInLibrary() {
        val segments = listOf(
            SourceSegment(1, "klucz na początku"),
            SourceSegment(4, "środek z kluczem"),
            SourceSegment(7, "klucz na końcu")
        )
        val hits = TranscriptHits.find(segments, "klucz")

        assertEquals(3, hits.size)
        assertEquals(0, TranscriptHits.startIndex(hits, null))
        assertEquals(1, TranscriptHits.startIndex(hits, 4))
        // Nieznany numer (np. po ponownym zindeksowaniu) nie może zgubić podświetlenia —
        // wtedy zaczynamy od pierwszego trafienia w spotkaniu.
        assertEquals(0, TranscriptHits.startIndex(hits, 99))
    }

    @Test
    fun startIndexPointsAtFirstOccurrenceInTappedSegment() {
        val segments = listOf(
            SourceSegment(0, "klucz tutaj"),
            SourceSegment(2, "klucz, klucz")
        )
        val hits = TranscriptHits.find(segments, "klucz")

        assertEquals(1, TranscriptHits.startIndex(hits, 2))
    }

    @Test
    fun startIndexWithoutHitsIsMinusOne() {
        assertEquals(-1, TranscriptHits.startIndex(emptyList(), null))
        assertEquals(-1, TranscriptHits.startIndex(emptyList(), 3))
    }

    @Test
    fun sourceMapCoversWholeText() {
        val text = "Zażółć gęślą jaźń — 100%"

        val mapped = TextNormalizer.searchFormWithMap(text)

        assertEquals(mapped.form.length, mapped.sourceIndex.size)
        assertTrue(mapped.sourceIndex.all { it in text.indices })
    }
}

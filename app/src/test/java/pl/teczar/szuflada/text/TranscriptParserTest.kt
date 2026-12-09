package pl.teczar.szuflada.text

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TranscriptParserTest {

    @Test
    fun parsesCanonicalMillisecondLine() {
        val segments = TranscriptParser.parse("[00:12:34.500] Ustalmy godzinę powrotu.", 3_600_000L)

        assertEquals(1, segments.size)
        val segment = segments[0]
        assertEquals("Ustalmy godzinę powrotu.", segment.rawText)
        assertEquals("ustalmy godzine powrotu.", segment.searchText)
        assertEquals(754_500L, segment.startMs)
        assertNull(segment.endMs)
    }

    @Test
    fun parsesRangeLine() {
        val segments = TranscriptParser.parse("[00:12:34.500 --> 00:12:37.200] tekst", 3_600_000L)

        assertEquals(1, segments.size)
        assertEquals(754_500L, segments[0].startMs)
        assertEquals(757_200L, segments[0].endMs)
        assertEquals("tekst", segments[0].rawText)
    }

    @Test
    fun parsesSecondPrecisionLine() {
        val segments = TranscriptParser.parse("[00:00:05] Start", 60_000L)

        assertEquals(1, segments.size)
        assertEquals(5_000L, segments[0].startMs)
    }

    @Test
    fun parsesMinuteSecondLine() {
        val segments = TranscriptParser.parse("[12:34] Krótki fragment", 3_600_000L)

        assertEquals(1, segments.size)
        assertEquals(754_000L, segments[0].startMs)
    }

    @Test
    fun acceptsCommaAsFractionSeparator() {
        val segments = TranscriptParser.parse("[00:00:01,250] Tekst", 60_000L)

        assertEquals(1_250L, segments[0].startMs)
    }

    @Test
    fun keepsPlainLinesWithoutTime() {
        val segments = TranscriptParser.parse("Zdanie pierwsze.\nZdanie drugie.", 60_000L)

        assertEquals(2, segments.size)
        assertEquals("Zdanie pierwsze.", segments[0].rawText)
        assertEquals("Zdanie drugie.", segments[1].rawText)
        assertNull(segments[0].startMs)
        assertNull(segments[1].startMs)
    }

    @Test
    fun joinsContinuationLinesIntoPreviousTimedSegment() {
        val text = "[00:00:01] Pierwsza linia\nciąg dalszy\n\nOsobny akapit"
        val segments = TranscriptParser.parse(text, 600_000L)

        assertEquals(2, segments.size)
        assertEquals("Pierwsza linia ciąg dalszy", segments[0].rawText)
        assertEquals(1_000L, segments[0].startMs)
        assertEquals("Osobny akapit", segments[1].rawText)
        assertNull(segments[1].startMs)
    }

    @Test
    fun skipsEmptyLines() {
        val segments = TranscriptParser.parse("\n\n[00:00:01] A\n\n\n[00:00:02] B\n\n", 60_000L)

        assertEquals(2, segments.size)
        assertEquals("A", segments[0].rawText)
        assertEquals("B", segments[1].rawText)
    }

    @Test
    fun stripsBomAndHandlesCrlf() {
        val segments = TranscriptParser.parse("\uFEFF[00:00:01] A\r\n[00:00:02] B\r\n", 60_000L)

        assertEquals(2, segments.size)
        assertEquals("A", segments[0].rawText)
        assertEquals("a", segments[0].searchText)
        assertEquals(1_000L, segments[0].startMs)
        assertEquals(2_000L, segments[1].startMs)
    }

    @Test
    fun emptyTextReturnsEmptyList() {
        assertTrue(TranscriptParser.parse("", 60_000L).isEmpty())
        assertTrue(TranscriptParser.parse("   \n\n\t\n", 60_000L).isEmpty())
    }

    @Test
    fun timeBeyondAudioKeepsTextWithoutTime() {
        val segments = TranscriptParser.parse("[00:00:20] Późno", 10_000L)

        assertEquals(1, segments.size)
        assertEquals("Późno", segments[0].rawText)
        assertNull(segments[0].startMs)
    }

    @Test
    fun timeAtDurationBoundaryIsValid() {
        val segments = TranscriptParser.parse("[00:01:00] Koniec", 60_000L)

        assertEquals(60_000L, segments[0].startMs)
    }

    @Test
    fun zeroDurationAcceptsAnyTimestamp() {
        val segments = TranscriptParser.parse("[00:12:34] Tekst", 0L)

        assertEquals(754_000L, segments[0].startMs)
    }

    @Test
    fun brokenMarkerKeepsTextWithoutTime() {
        val segments = TranscriptParser.parse("[00:99:00] Treść", 60_000L)

        assertEquals(1, segments.size)
        assertEquals("Treść", segments[0].rawText)
        assertNull(segments[0].startMs)
    }

    @Test
    fun nonTimestampBracketsStayInText() {
        val segments = TranscriptParser.parse("[śmiech] Tak", 60_000L)

        assertEquals(1, segments.size)
        assertEquals("[śmiech] Tak", segments[0].rawText)
        assertNull(segments[0].startMs)
    }

    @Test
    fun rangeWithEndBeforeStartKeepsOnlyStart() {
        val segments = TranscriptParser.parse("[00:00:10 --> 00:00:05] x", 60_000L)

        assertEquals(10_000L, segments[0].startMs)
        assertNull(segments[0].endMs)
    }

    @Test
    fun searchTextDropsPolishDiacritics() {
        val segments = TranscriptParser.parse("[00:00:01] Zażółć gęślą jaźń", 60_000L)

        assertEquals("zazolc gesla jazn", segments[0].searchText)
        assertEquals("Zażółć gęślą jaźń", segments[0].rawText)
    }

    @Test
    fun markerWithoutTextIsSkipped() {
        val segments = TranscriptParser.parse("[00:00:01]\nTekst", 60_000L)

        assertEquals(1, segments.size)
        assertEquals("Tekst", segments[0].rawText)
        assertNull(segments[0].startMs)
    }
}

package pl.teczar.szuflada.text

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Test na rzeczywistym wyniku lokalnego Whispera (faster-whisper, model small, pl).
 * Plik zachowuje kanoniczny format aplikacji: [HH:MM:SS.mmm] tekst.
 */
class RealTranscriptTest {

    private fun load(): String =
        javaClass.getResourceAsStream("/real-transcript.txt")!!.readBytes().toString(Charsets.UTF_8)

    @Test
    fun `kazdy wiersz ma poprawny czas i tekst`() {
        val segments = TranscriptParser.parse(load(), 28_000)
        assertEquals(8, segments.size)
        assertTrue(segments.all { it.startMs != null })
        assertTrue(segments.all { it.rawText.isNotBlank() })
        assertTrue(segments.zipWithNext().all { (a, b) -> a.startMs!! < b.startMs!! })
    }

    @Test
    fun `polskie znaki przechodza do formy wyszukiwawczej`() {
        val segments = TranscriptParser.parse(load(), 28_000)
        val joined = segments.joinToString(" ") { it.searchText }
        assertTrue(joined.contains("pociag"))
        assertTrue(joined.contains("dzien"))
        assertTrue(joined.contains("wyjazdu"))
    }

    @Test
    fun `cytaty sa doslowne i chronologiczne`() {
        val segments = TranscriptParser.parse(load(), 28_000)
        val quotes = QuoteSelector.select(segments, 5)
        // Krótkie źródło: specyfikacja pozwala na mniej niż 3 cytaty.
        assertTrue(quotes.size in 1..5)
        assertTrue(quotes.zipWithNext().all { (a, b) -> a.ordinal < b.ordinal })
        val originals = segments.map { it.rawText }.toSet()
        assertTrue(quotes.all { it.text in originals })
    }
}

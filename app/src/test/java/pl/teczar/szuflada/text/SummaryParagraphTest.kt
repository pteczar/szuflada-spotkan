package pl.teczar.szuflada.text

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SummaryParagraphTest {

    private fun seg(text: String, startMs: Long? = null): ParsedSegment =
        ParsedSegment(text, TextNormalizer.searchForm(text), startMs, null)

    private fun sentencesOf(text: String): List<String> =
        text.split(Regex("""(?<=[.!?…])\s+""")).filter { it.isNotBlank() }

    /** 32 wypowiedzi po jednym długim zdaniu — typowy materiał na dłuższy akapit. */
    private fun longSource(): List<ParsedSegment> = (0 until 32).map { index ->
        seg(
            "W punkcie numer $index ustalamy, że zespół przygotuje materiały na kolejne spotkanie, " +
                "sprawdzi terminy i potwierdzi zakres prac z każdym działem.",
            startMs = index * 60_000L
        )
    }

    @Test
    fun emptyTranscriptReturnsEmptyParagraph() {
        assertEquals("", SummaryParagraph.build(emptyList()))
        assertEquals("", SummaryParagraph.build(listOf(seg(""), seg("   "), seg("---"))))
        assertEquals("", SummaryParagraph.build(listOf(seg("Krótko."))))
    }

    @Test
    fun twoSegmentTranscriptUsesBothSegments() {
        val first = "Ustalamy termin spotkania na czwartek o dziesiątej rano."
        val second = "Każdy przynosi swoje materiały i potwierdza zakres prac."

        val summary = SummaryParagraph.build(
            listOf(seg(first, 0L), seg(second, 60_000L)),
            maxSentences = 3
        )

        assertTrue(summary.contains(first))
        assertTrue(summary.contains(second))
        assertTrue(summary.indexOf(first) < summary.indexOf(second))
        assertEquals(2, sentencesOf(summary).size)
    }

    @Test
    fun longTranscriptYieldsFiveSentences() {
        val summary = SummaryParagraph.build(longSource())

        assertEquals(5, sentencesOf(summary).size)
        assertFalse(summary.contains("\n"))
    }

    @Test
    fun longTranscriptKeepsChronologicalOrder() {
        val summary = SummaryParagraph.build(longSource())

        val numbers = Regex("numer (\\d+)").findAll(summary)
            .map { it.groupValues[1].toInt() }
            .toList()

        assertEquals(5, numbers.size)
        assertEquals(numbers.sorted(), numbers)
    }

    @Test
    fun repeatedSentenceAppearsAtMostOnce() {
        val repeated = "Ustalamy, że budżet na przyszły kwartał zostaje bez zmian."
        val source = (0 until 30).map { index ->
            val text = if (index % 3 == 0) {
                repeated
            } else {
                "Wątek numer $index dotyczy materiałów, terminów i zakresu prac na kolejny miesiąc."
            }
            seg(text, index * 60_000L)
        }

        val summary = SummaryParagraph.build(source)
        val occurrences = Regex(Regex.escape(repeated)).findAll(summary).count()
        val sentences = sentencesOf(summary)

        assertTrue(occurrences <= 1)
        assertEquals(sentences.size, sentences.distinct().size)
    }

    @Test
    fun respectsSentenceLimit() {
        assertEquals(3, sentencesOf(SummaryParagraph.build(longSource(), maxSentences = 3)).size)
        assertEquals(1, sentencesOf(SummaryParagraph.build(longSource(), maxSentences = 1)).size)
        assertEquals("", SummaryParagraph.build(longSource(), maxSentences = 0))
    }

    @Test
    fun neverExceedsFiveSentences() {
        assertEquals(5, sentencesOf(SummaryParagraph.build(longSource(), maxSentences = 99)).size)
    }

    @Test
    fun prefersLongestUtterances() {
        val short = "Krótka uwaga o terminie."
        val medium = "Ustalamy termin spotkania i potwierdzamy zakres prac dla całego zespołu."
        val long = "Przygotowujemy materiały na kolejne spotkanie, sprawdzamy terminy i potwierdzamy " +
            "zakres prac z każdym działem, żeby nic nie zostało pominięte."
        val longest = "Na początku ustalamy, że zespół przygotuje pełne materiały na kolejne spotkanie, " +
            "sprawdzi terminy z każdym działem i potwierdzi zakres prac, a potem wrócimy do budżetu, " +
            "żeby nikt nie musiał dopytywać o szczegóły przed piątkiem."

        val summary = SummaryParagraph.build(
            listOf(seg(short), seg(medium), seg(long), seg(longest))
        )

        assertTrue(summary.contains(longest))
        assertTrue(summary.contains(long))
        assertFalse(summary.contains(short))
    }

    @Test
    fun tidiesLowerCaseSentenceAndClosingQuote() {
        assertEquals(
            "Ustalamy, że budżet zostaje bez zmian.",
            SummaryParagraph.build(listOf(seg("ustalamy, że budżet zostaje bez zmian")))
        )
        assertEquals(
            "„Ustalamy termin na czwartek.”",
            SummaryParagraph.build(listOf(seg("„ustalamy termin na czwartek”")))
        )
    }

    @Test
    fun selectionIsDeterministic() {
        assertEquals(SummaryParagraph.build(longSource()), SummaryParagraph.build(longSource()))
    }

    @Test
    fun `dluga wypowiedz bez kropek jest cieta na czytelne kawalki`() {
        val runOn = "I teraz tak, " + (1..40).joinToString(", ") { "punkt numer $it jest wazny" } + " i tyle"
        val segments = listOf(
            seg(runOn, startMs = 0L),
            seg("Krotka uwaga na koniec spotkania tutaj.", startMs = 5_000L),
            seg("Druga krotka uwaga zamykajaca rozmowe.", startMs = 9_000L)
        )
        val paragraph = SummaryParagraph.build(segments)
        assertTrue("akapit nie moze byc jednym blokiem", paragraph.length <= 950)
        val longest = paragraph.split('.', ' ', '\n').maxOfOrNull { it.length } ?: 0
        assertTrue("najdluzszy kawalek za dlugi: $longest", longest <= 340)
    }

    @Test
    fun `akapit konczy sie kropka i nie urywa zdania`() {
        val segments = (0 until 12).map { i ->
            seg("To jest zdanie numer $i, ktore cos wnosi do rozmowy.", startMs = i * 1000L)
        }
        val paragraph = SummaryParagraph.build(segments)
        assertTrue(paragraph.isNotEmpty())
        assertTrue("akapit musi konczyc sie kropka", paragraph.trim().endsWith("."))
    }
}

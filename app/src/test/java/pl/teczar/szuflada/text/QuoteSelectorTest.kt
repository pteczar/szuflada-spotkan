package pl.teczar.szuflada.text

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class QuoteSelectorTest {

    private fun seg(text: String, startMs: Long? = null): ParsedSegment =
        ParsedSegment(text, TextNormalizer.searchForm(text), startMs, null)

    /** 12 segmentów po ok. 150 znaków — źródło długie, więc celujemy w 5 cytatów. */
    private fun longSource(): List<ParsedSegment> = (0 until 12).map { index ->
        seg(
            "Segment numer $index. Ustalamy, że w punkcie $index trzeba przygotować materiały, " +
                "sprawdzić terminy i potwierdzić zakres prac przed kolejnym spotkaniem.",
            startMs = index * 60_000L
        )
    }

    @Test
    fun returnsEmptyWhenThereIsNoText() {
        assertTrue(QuoteSelector.select(emptyList()).isEmpty())
        assertTrue(QuoteSelector.select(listOf(seg(""), seg("   "), seg("---"))).isEmpty())
    }

    @Test
    fun longSourceYieldsFiveQuotes() {
        val quotes = QuoteSelector.select(longSource())

        assertEquals(5, quotes.size)
        assertEquals(listOf(1, 2, 3, 4, 5), quotes.map { it.ordinal })
    }

    @Test
    fun shortSourceYieldsFewerQuotes() {
        val source = listOf(
            seg("Ustalamy termin spotkania w przyszłym tygodniu i sprawdzamy dostępność sali."),
            seg("Trzeba przygotować materiały dla całego zespołu oraz potwierdzić zakres."),
            seg("Potwierdzamy zakres prac przed kolejnym spotkaniem i wysyłamy notatkę.")
        )

        val quotes = QuoteSelector.select(source)

        assertEquals(2, quotes.size)
    }

    @Test
    fun singleShortSegmentYieldsOneQuote() {
        val text = "Ustalamy godzinę powrotu i sposób podziału obowiązków."

        val quotes = QuoteSelector.select(listOf(seg(text)))

        assertEquals(1, quotes.size)
        assertEquals(text, quotes[0].text)
    }

    @Test
    fun countZeroReturnsEmptyList() {
        assertTrue(QuoteSelector.select(longSource(), 0).isEmpty())
    }

    @Test
    fun respectsRequestedCount() {
        assertEquals(3, QuoteSelector.select(longSource(), 3).size)
    }

    @Test
    fun capsCountAtFive() {
        assertEquals(5, QuoteSelector.select(longSource(), 99).size)
    }

    @Test
    fun quotesAreChronological() {
        val quotes = QuoteSelector.select(longSource())
        val starts = quotes.mapNotNull { it.startMs }

        assertEquals(starts.sorted(), starts)
        assertEquals(5, starts.size)
    }

    @Test
    fun quotesDoNotRepeatTheSameText() {
        val repeated = "To samo zdanie o budżecie i terminach."
        val source = listOf(seg(repeated), seg(repeated), seg("Zupełnie inne zdanie o sprawie."))

        val quotes = QuoteSelector.select(source)

        assertEquals(quotes.size, quotes.map { it.text }.distinct().size)
    }

    @Test
    fun selectionIsDeterministic() {
        assertEquals(QuoteSelector.select(longSource()), QuoteSelector.select(longSource()))
    }

    @Test
    fun prefersRepeatedSignificantWords() {
        val a = "Omawiamy budżet oraz plany na przyszły tydzień."
        val b = "Budżet wymaga jeszcze jednej decyzji zarządu."
        val c = "Budżet jest najważniejszym punktem tego dnia."
        val d = "Pogoda za oknem jest wyjątkowo słoneczna dzisiaj."

        val quotes = QuoteSelector.select(listOf(seg(a), seg(b), seg(c), seg(d)))

        assertEquals(1, quotes.size)
        assertEquals(a, quotes[0].text)
    }

    @Test
    fun tieBreaksToEarlierSegment() {
        val first = "Alfa beta gamma delta epsilon zeta."
        val second = "Kappa lambda my ny xi omikron."
        val third = "Sigma tau rho pi."
        val fourth = "Omega psi chi phi."

        val quotes = QuoteSelector.select(listOf(seg(first), seg(second), seg(third), seg(fourth)))

        assertEquals(1, quotes.size)
        assertEquals(first, quotes[0].text)
    }

    @Test
    fun spreadsQuotesAcrossTerciles() {
        val source = longSource()

        val quotes = QuoteSelector.select(source)
        val indexes = quotes.map { quote -> source.indexOfFirst { it.rawText == quote.text } }

        assertTrue(indexes.any { it in 0..3 })
        assertTrue(indexes.any { it in 4..7 })
        assertTrue(indexes.any { it in 8..11 })
    }

    @Test
    fun keepsOriginalTextUntouched() {
        val text = "Zażółć gęślą jaźń — ustalamy termin na 4 grudnia."

        val quotes = QuoteSelector.select(listOf(seg(text)))

        assertEquals(text, quotes[0].text)
    }

    @Test
    fun keepsNullTimeForUntimedQuote() {
        val quotes = QuoteSelector.select(listOf(seg("Zdanie bez znacznika czasu w pliku.")))

        assertNull(quotes[0].startMs)
    }

    @Test
    fun keepsStartTimeOfTimedQuote() {
        val quotes = QuoteSelector.select(
            listOf(seg("Ustalamy godzinę powrotu do domu dzisiaj.", startMs = 754_500L))
        )

        assertEquals(754_500L, quotes[0].startMs)
    }
}

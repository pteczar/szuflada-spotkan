package pl.teczar.szuflada.text

/** Segment transkryptu w postaci potrzebnej do szukania trafień. */
data class SourceSegment(val ordinal: Int, val text: String)

/**
 * Jedno trafienie w transkrypcie.
 *
 * @param segmentOrdinal numer segmentu w bazie (ten sam, który pokazuje biblioteka)
 * @param segmentIndex pozycja segmentu na liście — do przewinięcia listy
 * @param occurrence numer wystąpienia w obrębie segmentu (od 0)
 * @param start początek dopasowania w [SourceSegment.text] (włącznie)
 * @param end koniec dopasowania (wyłącznie)
 */
data class TranscriptHit(
    val segmentOrdinal: Int,
    val segmentIndex: Int,
    val occurrence: Int,
    val start: Int,
    val end: Int
)

/**
 * Szukanie trafień w transkrypcie (A13).
 *
 * Porównujemy formę wyszukiwawczą (bez diakrytyków, bez różnicy wielkości liter),
 * a zwracamy zakresy w tekście oryginalnym — dzięki temu podświetla się dokładnie
 * ten fragment, który widzi użytkownik, także przy „zrodlo” → „źródło”.
 */
object TranscriptHits {

    /**
     * Wszystkie wystąpienia [query] w segmentach, w kolejności czytania.
     * Puste zapytanie i brak trafień dają pustą listę — karta nie pokazuje
     * wtedy żadnego podświetlenia.
     */
    fun find(
        segments: List<SourceSegment>,
        query: String
    ): List<TranscriptHit> {
        val needle = TextNormalizer.searchForm(query)
        if (needle.isEmpty()) return emptyList()

        val hits = ArrayList<TranscriptHit>()
        segments.forEachIndexed { index, segment ->
            val mapped = TextNormalizer.searchFormWithMap(segment.text)
            if (mapped.form.isEmpty()) return@forEachIndexed
            var from = 0
            var occurrence = 0
            while (true) {
                val at = mapped.form.indexOf(needle, from)
                if (at < 0) break
                hits.add(
                    TranscriptHit(
                        segmentOrdinal = segment.ordinal,
                        segmentIndex = index,
                        occurrence = occurrence,
                        start = mapped.sourceIndex[at],
                        end = mapped.sourceIndex[at + needle.length - 1] + 1
                    )
                )
                occurrence++
                from = at + needle.length
            }
        }
        return hits
    }

    /**
     * Od którego trafienia zaczynamy. Gdy użytkownik dotknął wyniku w bibliotece,
     * zaczynamy od pierwszego trafienia w tym segmencie; w pozostałych przypadkach
     * od pierwszego trafienia w spotkaniu. Brak trafień to -1.
     */
    fun startIndex(hits: List<TranscriptHit>, preferredOrdinal: Int?): Int {
        if (hits.isEmpty()) return -1
        if (preferredOrdinal != null) {
            val found = hits.indexOfFirst { it.segmentOrdinal == preferredOrdinal }
            if (found >= 0) return found
        }
        return 0
    }
}

package pl.teczar.szuflada.text

/**
 * Cytat pokazywany na karcie spotkania (F11).
 *
 * @param ordinal numer w kolejności chronologicznej, od 1
 * @param text dosłowny fragment transkryptu (bez skracania i parafrazy)
 * @param startMs czas początku, gdy źródło go podało; inaczej `null`
 *                i karta nie pokazuje akcji skoku
 */
data class Quote(
    val ordinal: Int,
    val text: String,
    val startMs: Long?
)

/**
 * Deterministyczny dobór 3–5 cytatów z transkryptu (F11).
 *
 * Zasady:
 * - wybieramy całe segmenty, nigdy nie skracamy ani nie zmieniamy tekstu;
 * - cel to 5 cytatów, przy krótkim źródle odpowiednio mniej, minimum 1;
 * - cytaty są chronologiczne i bez duplikatów;
 * - kolejne cytaty bierzemy z różnych tercji rozmowy (round-robin 0, 1, 2);
 * - punktujemy powtarzające się słowa istotne (bez polskich stopwords),
 *   preferujemy długość 40–220 znaków, karzemy powtórzenia tokenów w cytacie
 *   i pokrywanie się słów z już wybranymi;
 * - przy remisie wygrywa wcześniejszy segment.
 */
object QuoteSelector {

    private const val MIN_PREFERRED_LENGTH = 40
    private const val MAX_PREFERRED_LENGTH = 220
    private const val LONG_LENGTH_LIMIT = 320
    private const val SHORT_LENGTH_LIMIT = 25
    private const val MAX_QUOTES = 5

    private const val LENGTH_BONUS = 6.0
    private const val NEAR_LENGTH_BONUS = 3.0
    private const val REPEATED_TOKEN_PENALTY = 1.5
    private const val OVERLAP_PENALTY = 2.0
    private const val MAX_WORD_WEIGHT = 6

    private const val SHORT_SOURCE = 200
    private const val MEDIUM_SOURCE = 500
    private const val LONG_SOURCE = 1_000

    fun select(segments: List<ParsedSegment>, count: Int = 5): List<Quote> {
        if (count <= 0) return emptyList()

        val candidates = candidates(segments)
        if (candidates.isEmpty()) return emptyList()

        val totalChars = candidates.sumOf { it.rawText.length }
        val limit = minOf(count, MAX_QUOTES)
        val softTarget = when {
            totalChars < SHORT_SOURCE -> 1
            totalChars < MEDIUM_SOURCE -> 2
            totalChars < LONG_SOURCE -> 3
            else -> limit
        }
        val target = minOf(softTarget, limit, candidates.size)
        if (target <= 0) return emptyList()

        val frequency = HashMap<String, Int>()
        for (candidate in candidates) {
            for (token in candidate.tokens) {
                frequency[token] = (frequency[token] ?: 0) + 1
            }
        }

        val total = candidates.size
        fun tercileOf(index: Int): Int =
            if (total <= 2) index else (index * 3 / total).coerceIn(0, 2)

        val chosen = ArrayList<Candidate>(target)
        val chosenTokens = HashSet<String>()
        val remaining = candidates.toMutableList()
        var round = 0

        while (chosen.size < target && remaining.isNotEmpty()) {
            val tercile = round % 3
            var pool = remaining.filter { tercileOf(it.index) == tercile }
            if (pool.isEmpty()) pool = remaining

            val best = pool.maxWithOrNull(
                compareBy<Candidate> { score(it, frequency, chosenTokens) }
                    .thenBy { -it.index }
            ) ?: break

            chosen.add(best)
            chosenTokens.addAll(best.tokens)
            remaining.remove(best)
            round++
        }

        chosen.sortBy { it.index }
        return chosen.mapIndexed { position, candidate ->
            Quote(position + 1, candidate.rawText, candidate.startMs)
        }
    }

    private data class Candidate(
        val index: Int,
        val rawText: String,
        val startMs: Long?,
        val tokens: List<String>
    )

    /** Segmenty z tekstem, bez duplikatów (porównanie po formie wyszukiwawczej). */
    private fun candidates(segments: List<ParsedSegment>): List<Candidate> {
        val out = ArrayList<Candidate>(segments.size)
        val seen = HashSet<String>(segments.size * 2)

        segments.forEachIndexed { index, segment ->
            val text = segment.rawText.trim()
            if (text.isEmpty() || text.none { it.isLetterOrDigit() }) return@forEachIndexed
            val key = TextNormalizer.searchForm(text)
            if (key.isEmpty() || !seen.add(key)) return@forEachIndexed
            out.add(Candidate(index, text, segment.startMs, tokens(text)))
        }
        return out
    }

    private fun tokens(text: String): List<String> {
        val normalized = TextNormalizer.searchForm(text)
        val out = ArrayList<String>()
        val word = StringBuilder()

        for (ch in normalized) {
            if (ch.isLetterOrDigit()) {
                word.append(ch)
            } else if (word.isNotEmpty()) {
                out.add(word.toString())
                word.setLength(0)
            }
        }
        if (word.isNotEmpty()) out.add(word.toString())

        return out.filter { it.length >= 3 && it !in PolishStopwords.words }
    }

    private fun score(candidate: Candidate, frequency: Map<String, Int>, chosen: Set<String>): Double {
        val distinct = candidate.tokens.distinct()
        var score = 0.0

        for (token in distinct) {
            val occurrences = frequency[token] ?: 1
            if (occurrences >= 2) {
                score += (minOf(occurrences, MAX_WORD_WEIGHT) - 1).toDouble()
            }
        }

        val length = candidate.rawText.length
        score += when {
            length in MIN_PREFERRED_LENGTH..MAX_PREFERRED_LENGTH -> LENGTH_BONUS
            length in SHORT_LENGTH_LIMIT until MIN_PREFERRED_LENGTH -> NEAR_LENGTH_BONUS
            length in (MAX_PREFERRED_LENGTH + 1)..LONG_LENGTH_LIMIT -> NEAR_LENGTH_BONUS
            else -> 0.0
        }

        val repeated = candidate.tokens.size - distinct.size
        if (repeated > 0) score -= repeated * REPEATED_TOKEN_PENALTY

        if (chosen.isNotEmpty()) {
            val overlap = distinct.count { it in chosen }
            score -= overlap * OVERLAP_PENALTY
        }
        return score
    }
}

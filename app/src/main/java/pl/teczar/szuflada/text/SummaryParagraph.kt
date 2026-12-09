package pl.teczar.szuflada.text

/**
 * Akapit streszczenia spotkania (A12).
 *
 * Deterministyczny skrót bez modelu językowego i bez sieci: dzieli transkrypt
 * na zdania, wybiera najdłuższe i najbardziej powtarzalne, pomija duplikaty,
 * a potem układa wybrane zdania w kolejności wystąpienia. Zdania pozostają
 * dosłowne — poprawiamy tylko pierwszą literę i domykamy kropkę, żeby akapit
 * czytał się jak krótka notatka, a nie lista urwanych fragmentów.
 *
 * Akapit jest osobny od [QuoteSelector]: cytaty nadal są dosłownymi segmentami
 * z pieczątką czasu, a streszczenie łączy zdania w jedną całość.
 */
object SummaryParagraph {

    /** Domyślna długość akapitu; górna granica to [MAX_SENTENCES]. */
    const val DEFAULT_MAX_SENTENCES = 5

    /** Twardy limit zdań — dłuższy akapit przestaje być streszczeniem. */
    const val MAX_SENTENCES = 5

    private const val MIN_LENGTH = 20
    private const val MAX_LENGTH = 400

    /** Powyżej tej długości zdanie tniemy na przecinkach — Whisper rzadko stawia kropki,
     *  więc bez tego akapit zamienia się w jeden blok nie do czytania. */
    private const val SOFT_LENGTH = 320
    private const val MIN_PIECE = 80

    /** Górna granica długości całego akapitu; dłuższy przestaje być streszczeniem. */
    private const val MAX_PARAGRAPH_CHARS = 900

    private const val KEYWORD_BONUS_CAP = 12.0
    private const val REPEATED_WORD_WEIGHT = 1.5
    private const val MAX_WORD_WEIGHT = 4
    private const val REPEATED_TOKEN_PENALTY = 0.8
    private const val OVERLAP_PENALTY = 1.5

    private const val SHORT_SOURCE = 600
    private const val MEDIUM_SOURCE = 1_200

    private val DIALOGUE_MARKS = charArrayOf('—', '–', '-', '•', '*')

    private val ABBREVIATIONS = setOf(
        "np", "itd", "itp", "tzn", "tzw", "prof", "dr", "mgr", "inż", "hab",
        "godz", "ul", "nr", "pkt", "św", "woj", "pow", "ok", "tys", "mln",
        "mld", "proc", "str", "ryc", "tab", "wers", "al", "płk", "kpt", "ks",
        "zob", "por", "tj", "m.in", "min", "max"
    )

    /**
     * Buduje akapit z transkryptu.
     *
     * @param segments segmenty w kolejności chronologicznej
     * @param maxSentences ile zdań dopuszczamy (0–5); domyślnie 5
     * @return akapit zakończony kropką albo pusty tekst, gdy nie ma z czego go złożyć
     */
    fun build(segments: List<ParsedSegment>, maxSentences: Int = DEFAULT_MAX_SENTENCES): String {
        val limit = maxSentences.coerceIn(0, MAX_SENTENCES)
        if (limit == 0) return ""

        val candidates = candidates(segments)
        if (candidates.isEmpty()) return ""

        val totalChars = candidates.sumOf { it.text.length }
        val target = when {
            candidates.size <= 2 -> candidates.size
            totalChars < SHORT_SOURCE -> 3
            totalChars < MEDIUM_SOURCE -> 4
            else -> 5
        }.let { minOf(it, limit, candidates.size) }
        if (target <= 0) return ""

        val frequency = HashMap<String, Int>()
        for (candidate in candidates) {
            for (token in candidate.tokens) {
                frequency[token] = (frequency[token] ?: 0) + 1
            }
        }

        // Jedno zdanie na wypowiedź, gdy materiału jest dość — akapit ma pokazać
        // różne momenty rozmowy, a nie pięć zdań z jednego monologu.
        val distinctSegments = candidates.map { it.segmentIndex }.distinct().size
        val perSegmentCap = if (distinctSegments >= target) 1 else target

        val chosen = ArrayList<Candidate>(target)
        val chosenTokens = HashSet<String>()
        val usedSegments = HashMap<Int, Int>()

        while (chosen.size < target) {
            var best: Candidate? = null
            var bestScore = Double.NEGATIVE_INFINITY

            for (candidate in candidates) {
                if (chosen.contains(candidate)) continue
                if ((usedSegments[candidate.segmentIndex] ?: 0) >= perSegmentCap) continue
                if (isRepeated(candidate, chosen)) continue

                val score = score(candidate, frequency, chosenTokens)
                val currentBest = best
                if (currentBest == null || score > bestScore ||
                    (score == bestScore && candidate.order < currentBest.order)
                ) {
                    best = candidate
                    bestScore = score
                }
            }
            val next = best ?: break
            chosen.add(next)
            chosenTokens.addAll(next.tokens)
            usedSegments[next.segmentIndex] = (usedSegments[next.segmentIndex] ?: 0) + 1
        }

        if (chosen.isEmpty()) return ""

        chosen.sortWith(compareBy({ it.segmentIndex }, { it.sentenceIndex }))

        // Sklejamy w kolejności, pilnując limitu długości akapitu — ale zawsze zostawiamy
        // co najmniej trzy zdania, jeśli tylko były dostępne.
        val paragraph = StringBuilder()
        var used = 0
        for (candidate in chosen) {
            val sentence = tidy(candidate.text)
            if (paragraph.isNotEmpty() && used + sentence.length > MAX_PARAGRAPH_CHARS &&
                paragraph.count { it == '.' } >= 3
            ) break
            if (paragraph.isNotEmpty()) paragraph.append(' ')
            paragraph.append(sentence)
            used += sentence.length
        }
        return paragraph.toString()
    }

    private data class Candidate(
        val segmentIndex: Int,
        val sentenceIndex: Int,
        val text: String,
        val key: String,
        val tokens: List<String>
    ) {
        val order: Int get() = segmentIndex * 10_000 + sentenceIndex
    }

    /**
     * Dzieli segmenty na zdania i odrzuca to, co nie nadaje się do akapitu:
     * puste wiersze, znaczniki bez liter, zdania skrajnie krótkie lub długie
     * oraz dokładne powtórzenia.
     */
    private fun candidates(segments: List<ParsedSegment>): List<Candidate> {
        val out = ArrayList<Candidate>()
        val seen = HashSet<String>()

        segments.forEachIndexed { segmentIndex, segment ->
            val parts = splitSentences(segment.rawText)
            var pieceIndex = 0
            parts.forEach { part ->
                // Długie, „bezkońcówkowe” wypowiedzi tniemy na przecinkach, żeby akapit
                // składał się z czytelnych kawałków, a nie jednego bloku na 1200 znaków.
                for (piece in splitAtCommas(part)) {
                    val text = cleanSentence(piece)
                    pieceIndex++
                    if (text.length !in MIN_LENGTH..MAX_LENGTH) continue
                    if (text.none { it.isLetter() }) continue
                    val key = key(text)
                    if (key.isEmpty() || !seen.add(key)) continue
                    out.add(Candidate(segmentIndex, pieceIndex, text, key, tokens(text)))
                }
            }
        }
        return out
    }

    /**
     * Dzieli tekst na zdania po `.`, `!`, `?` i wielokropku. Nie rozcina
     * skrótów (`np.`, `prof.`, `godz.`), liczb (`3.14`) ani zdań bez spacji
     * po kropce.
     */
    private fun splitSentences(text: String): List<String> {
        val value = text.replace('\n', ' ').trim()
        if (value.isEmpty()) return emptyList()

        val out = ArrayList<String>()
        val current = StringBuilder(value.length)
        var index = 0

        while (index < value.length) {
            val ch = value[index]
            current.append(ch)
            if (!isTerminator(ch)) {
                index++
                continue
            }

            var end = index + 1
            while (end < value.length && isTerminator(value[end])) {
                current.append(value[end])
                end++
            }
            while (end < value.length && isClosingMark(value[end])) {
                current.append(value[end])
                end++
            }

            val atEnd = end >= value.length
            val followedBySpace = !atEnd && value[end].isWhitespace()
            if (atEnd || followedBySpace) {
                val piece = current.toString().trim()
                if (piece.isNotEmpty() && !endsWithAbbreviation(piece)) {
                    out.add(piece)
                    current.setLength(0)
                }
            }
            index = end
        }

        val rest = current.toString().trim()
        if (rest.isNotEmpty()) out.add(rest)
        return out
    }

    /**
     * Tnie zdanie dłuższe niż [SOFT_LENGTH] na kawałki po przecinku, średniku albo
     * dwukropku. Resztki krótsze niż [MIN_PIECE] doklejamy do poprzedniego kawałka,
     * żeby nie robić urwanych ogonków.
     */
    private fun splitAtCommas(text: String): List<String> {
        if (text.length <= SOFT_LENGTH) return listOf(text)

        val out = ArrayList<String>()
        val current = StringBuilder(text.length)
        var index = 0
        while (index < text.length) {
            val ch = text[index]
            current.append(ch)
            val breakable = ch == ',' || ch == ';' || ch == ':'
            if (breakable && current.length >= MIN_PIECE && text.length - index - 1 >= MIN_PIECE) {
                out.add(current.toString().trim())
                current.setLength(0)
            }
            index++
        }
        val rest = current.toString().trim()
        if (rest.isNotEmpty()) {
            if (out.isEmpty()) out.add(rest) else out[out.size - 1] = out.last() + " " + rest
        }
        return out.filter { it.isNotEmpty() }
    }

    private fun isTerminator(ch: Char): Boolean = ch == '.' || ch == '!' || ch == '?' || ch == '…'

    private fun isClosingMark(ch: Char): Boolean =
        ch == '”' || ch == '"' || ch == '’' || ch == '\'' || ch == ')' || ch == ']' || ch == '»'

    /** Czy ostatni wyraz przed kropką to znany skrót, po którym nie ma końca zdania. */
    private fun endsWithAbbreviation(piece: String): Boolean {
        val withoutClosers = piece.trimEnd { isClosingMark(it) }
        if (!withoutClosers.endsWith('.')) return false
        val word = withoutClosers.dropLast(1)
            .takeLastWhile { it.isLetterOrDigit() || it == '.' }
            .trimEnd('.')
        return word.lowercase(java.util.Locale.ROOT) in ABBREVIATIONS
    }

    /** Usuwa myślniki dialogowe i skleja białe znaki; treści nie zmienia. */
    private fun cleanSentence(text: String): String {
        var value = text.trim()
        while (value.isNotEmpty() && value.first() in DIALOGUE_MARKS) {
            value = value.substring(1).trimStart()
        }
        return value.replace(Regex("\\s+"), " ")
    }

    /** Klucz porównania bez interpunkcji — łapie te same zdania z kropką i bez. */
    private fun key(text: String): String {
        val normalized = TextNormalizer.searchForm(text)
        val out = StringBuilder(normalized.length)
        for (ch in normalized) {
            when {
                ch.isLetterOrDigit() -> out.append(ch)
                ch == ' ' -> out.append(' ')
            }
        }
        return out.toString().replace(Regex("\\s+"), " ").trim()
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

    /** Czy zdanie pokrywa się z już wybranym (dokładnie albo jako jego część). */
    private fun isRepeated(candidate: Candidate, chosen: List<Candidate>): Boolean {
        if (candidate.key.length < MIN_LENGTH) return false
        return chosen.any { other ->
            val a = " ${candidate.key} "
            val b = " ${other.key} "
            a.contains(b) || b.contains(a)
        }
    }

    private fun score(candidate: Candidate, frequency: Map<String, Int>, chosenTokens: Set<String>): Double {
        val distinct = candidate.tokens.distinct()

        // Długość jest głównym kryterium: akapit ma powstać z najdłuższych wypowiedzi.
        var score = candidate.text.length.toDouble()

        // Powtarzające się słowa istotne tylko rozstrzygają bliskie długości.
        var keywordBonus = 0.0
        for (token in distinct) {
            val occurrences = frequency[token] ?: 1
            if (occurrences >= 2) {
                keywordBonus += (minOf(occurrences, MAX_WORD_WEIGHT) - 1) * REPEATED_WORD_WEIGHT
            }
        }
        score += minOf(keywordBonus, KEYWORD_BONUS_CAP)

        val repeated = candidate.tokens.size - distinct.size
        if (repeated > 0) score -= minOf(repeated, 5) * REPEATED_TOKEN_PENALTY

        if (chosenTokens.isNotEmpty()) {
            val overlap = distinct.count { it in chosenTokens }
            score -= overlap * OVERLAP_PENALTY
        }
        return score
    }

    /** Pierwsza litera wielka i kropka na końcu — akapit czyta się jak notatka. */
    private fun tidy(text: String): String {
        var value = text.trim()
        if (value.isEmpty()) return value

        // Pierwsza litera może stać za cudzysłowem albo nawiasem.
        var first = 0
        while (first < value.length && (isOpeningMark(value[first]) || value[first].isWhitespace())) {
            first++
        }
        if (first < value.length && value[first].isLowerCase()) {
            value = value.substring(0, first) + value[first].uppercaseChar() + value.substring(first + 1)
        }

        // Kropkę wstawiamy przed cudzysłowem zamykającym, nie po nim.
        var end = value.length
        while (end > 0 && isClosingMark(value[end - 1])) end--
        if (end > 0 && value[end - 1] !in ".!?…") {
            value = value.substring(0, end) + "." + value.substring(end)
        }
        return value
    }

    private fun isOpeningMark(ch: Char): Boolean =
        ch == '„' || ch == '“' || ch == '"' || ch == '‘' || ch == '\'' ||
            ch == '(' || ch == '[' || ch == '«'
}

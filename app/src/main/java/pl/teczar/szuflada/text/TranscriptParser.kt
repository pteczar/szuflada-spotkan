package pl.teczar.szuflada.text

/**
 * Jeden segment transkryptu.
 *
 * @param rawText tekst oryginalny, pokazywany użytkownikowi bez zmian
 * @param searchText forma wyszukiwawcza z [TextNormalizer.searchForm]
 * @param startMs czas początku w ms albo `null`, gdy znacznik był błędny,
 *                brakowało go albo wypadał poza długością nagrania
 * @param endMs czas końca w ms, gdy źródło podało zakres
 */
data class ParsedSegment(
    val rawText: String,
    val searchText: String,
    val startMs: Long?,
    val endMs: Long?
)

/**
 * Parser TXT z Whispera i zwykłych notatek tekstowych (F07).
 *
 * Rozpoznaje wiersze:
 * - `[00:12:34.500] tekst`
 * - `[00:12:34.500 --> 00:12:37.200] tekst`
 * - `[00:12:34] tekst`, `[12:34] tekst`
 * - wiersz bez znacznika (tekst czytelny, bez czasu)
 *
 * Obsługiwane są BOM UTF-8 oraz końce linii CRLF i LF. Znacznik niepoprawny,
 * spoza zakresu `[0, durationMs]` albo bez tekstu nie psuje czytelności:
 * tekst zostaje, a czas jest `null`, więc karta nie pokaże skoku do audio.
 * Wiersze bez znacznika, które są kontynuacją wiersza z czasem, są do niego
 * doklejane; pusty wiersz zaczyna nowy akapit.
 */
object TranscriptParser {

    private const val BOM = "\uFEFF"

    /** `[HH:]MM:SS[.mmm]`, z przecinkiem lub kropką jako separatorem ułamka. */
    private val TIMESTAMP = Regex("""^(\d{1,3}):(\d{2})(?::(\d{2}))?(?:[.,](\d{1,3}))?$""")

    /** Treść nawiasu, która wygląda na próbę znacznika czasu (cyfry, dwukropek, strzałka). */
    private val MARKER_LIKE = Regex("""^[\d\s:.,>\-]+$""")

    /**
     * @param text zawartość pliku TXT
     * @param durationMs długość nagrania; `<= 0` oznacza nieznaną długość
     *                   i wtedy czas nie jest odrzucany
     */
    fun parse(text: String, durationMs: Long): List<ParsedSegment> {
        if (text.isEmpty()) return emptyList()

        val body = text.replace("\r\n", "\n").replace('\r', '\n')
        val result = ArrayList<ParsedSegment>()
        var lastTimed = false
        var paragraphBreak = true

        for (raw in body.split('\n')) {
            val line = raw.removePrefix(BOM).trim()
            if (line.isEmpty()) {
                paragraphBreak = true
                continue
            }

            val marker = splitMarker(line)
            val content = (marker?.text ?: line).trim()
            if (content.none { it.isLetterOrDigit() }) {
                paragraphBreak = true
                lastTimed = false
                continue
            }

            if (marker != null) {
                val start = marker.startMs?.takeIf { it.isValidTime(durationMs) }
                val end = marker.endMs?.takeIf {
                    it.isValidTime(durationMs) && (start == null || it >= start)
                }
                result.add(ParsedSegment(content, TextNormalizer.searchForm(content), start, end))
                lastTimed = start != null
                paragraphBreak = false
                continue
            }

            val previous = result.lastOrNull()
            if (previous != null && lastTimed && !paragraphBreak) {
                val joined = previous.rawText + " " + content
                result[result.size - 1] = ParsedSegment(
                    rawText = joined,
                    searchText = TextNormalizer.searchForm(joined),
                    startMs = previous.startMs,
                    endMs = previous.endMs
                )
            } else {
                result.add(ParsedSegment(content, TextNormalizer.searchForm(content), null, null))
                lastTimed = false
            }
            paragraphBreak = false
        }
        return result
    }

    private data class Marker(val startMs: Long?, val endMs: Long?, val text: String)

    /**
     * `null` oznacza, że wiersz nie zaczyna się od znacznika czasu w nawiasie
     * (np. `[śmiech]`), więc cały wiersz jest tekstem. Gdy nawias wygląda na
     * znacznik, ale jest błędny, zwracamy marker z czasami `null` — nawias
     * znika, a tekst zostaje.
     */
    private fun splitMarker(line: String): Marker? {
        if (!line.startsWith("[")) return null
        val close = line.indexOf(']')
        if (close <= 1) return null

        val inner = line.substring(1, close)
        val rest = line.substring(close + 1).trim()
        if (!MARKER_LIKE.matches(inner)) return null

        val parts = inner.split("-->")
        if (parts.size > 2) return Marker(null, null, rest)

        val start = parseTimestamp(parts[0])
        val end = if (parts.size == 2) parseTimestamp(parts[1]) else null
        return Marker(start, end, rest)
    }

    /** Sekundy albo `null`, gdy liczba minut/sekund jest niemożliwa. */
    private fun parseTimestamp(value: String): Long? {
        val match = TIMESTAMP.matchEntire(value.trim()) ?: return null
        val first = match.groupValues[1].toIntOrNull() ?: return null
        val second = match.groupValues[2].toIntOrNull() ?: return null
        val thirdGroup = match.groupValues[3]
        val fractionGroup = match.groupValues[4]
        val millis = if (fractionGroup.isEmpty()) 0L
        else fractionGroup.padEnd(3, '0').substring(0, 3).toLongOrNull() ?: return null

        return if (thirdGroup.isEmpty()) {
            if (first > 59 || second > 59) return null
            (first * 60L + second) * 1000L + millis
        } else {
            val third = thirdGroup.toIntOrNull() ?: return null
            if (second > 59 || third > 59) return null
            (first * 3600L + second * 60L + third) * 1000L + millis
        }
    }

    private fun Long.isValidTime(durationMs: Long): Boolean =
        this >= 0 && (durationMs <= 0 || this <= durationMs)
}

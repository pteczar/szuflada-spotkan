package pl.teczar.szuflada.text

/**
 * Treść pliku `<baza nagrania>.podsumowanie.md` (F11).
 *
 * Dokument jest czytelnym Markdownem: temat, data, godziny, opcjonalny czas
 * trwania i sekcja „Cytaty”. Cytaty są dosłowne — builder nie dopowiada
 * decyzji, terminów, nazwisk ani żadnej innej treści. Gdy cytat ma poprawny
 * czas, dopisujemy go w nawiasie kwadratowym, żeby dało się go pokazać
 * w tej samej postaci co w transkrypcie.
 */
object SummaryBuilder {

    fun build(
        topic: String?,
        dateLabel: String,
        hoursLabel: String,
        durationMs: Long,
        quotes: List<Quote>
    ): String {
        val title = singleLine(topic).ifEmpty { "Bez tematu" }
        val date = singleLine(dateLabel)
        val hours = singleLine(hoursLabel)

        val out = StringBuilder(512)
        out.append("# ").append(title).append('\n').append('\n')
        out.append("- **Data:** ").append(date).append('\n')
        out.append("- **Godziny:** ").append(hours).append('\n')
        if (durationMs > 0) {
            out.append("- **Czas trwania:** ").append(formatDuration(durationMs)).append('\n')
        }
        out.append('\n')
        out.append("## Cytaty").append('\n').append('\n')

        val ordered = quotes.sortedBy { it.ordinal }
        if (ordered.isEmpty()) {
            out.append("_Brak cytatów._").append('\n')
        } else {
            ordered.forEachIndexed { index, quote ->
                out.append(index + 1).append(". „").append(quote.text.trim()).append('”')
                val start = quote.startMs
                if (start != null && start >= 0) {
                    out.append(" [").append(formatTimecode(start)).append(']')
                }
                out.append('\n')
                if (index != ordered.lastIndex) out.append('\n')
            }
        }
        return out.toString()
    }

    /** Sprowadza etykietę do jednego wiersza — nagłówek i lista nie mogą się rozjechać. */
    private fun singleLine(value: String?): String {
        if (value == null) return ""
        val out = StringBuilder(value.length)
        var pendingSpace = false
        for (ch in value) {
            if (ch == ' ' || ch == '\t' || ch == '\n' || ch == '\r' || ch.isWhitespace()) {
                pendingSpace = true
            } else {
                if (pendingSpace && out.isNotEmpty()) out.append(' ')
                pendingSpace = false
                out.append(ch)
            }
        }
        return out.toString()
    }

    private fun formatTimecode(ms: Long): String {
        val totalSeconds = ms / 1000
        val hours = totalSeconds / 3600
        val minutes = (totalSeconds % 3600) / 60
        val seconds = totalSeconds % 60
        return hours.toString().padStart(2, '0') + ":" +
            minutes.toString().padStart(2, '0') + ":" +
            seconds.toString().padStart(2, '0')
    }

    private fun formatDuration(ms: Long): String {
        if (ms < 60_000) return "${(ms / 1000).coerceAtLeast(1)} s"
        val totalMinutes = (ms + 30_000) / 60_000
        val hours = totalMinutes / 60
        val minutes = totalMinutes % 60
        return if (hours > 0) {
            "$hours h ${minutes.toString().padStart(2, '0')} min"
        } else {
            "$minutes min"
        }
    }
}

package pl.teczar.szuflada.text

import java.text.Normalizer
import java.util.Locale

/** Wynik porównania nazw audio i TXT. */
enum class MatchKind { EXACT, SUGGEST, NONE }

/** Powód dopasowania — tekst dla UI buduje [MatchResult.reason]. */
enum class MatchCode {
    SAME_NAME,
    SAME_NAME_OTHER_FOLDER,
    SAME_START,
    SAME_DATE,
    SAME_TIME,
    SHARED_WORDS,
    NONE
}

/**
 * @param kind EXACT (pewna para), SUGGEST (kandydat do pokazania) lub NONE
 * @param code maszynowy powód, niezależny od języka
 * @param reason gotowy polski opis do pokazania przy sugestii (pusty dla NONE)
 * @param sharedWords wspólne słowa istotne, posortowane
 */
data class MatchResult(
    val kind: MatchKind,
    val code: MatchCode,
    val reason: String,
    val sharedWords: List<String> = emptyList()
) {
    val isExact: Boolean get() = kind == MatchKind.EXACT
}

/**
 * Reguły automatycznego łączenia audio z TXT (F08).
 *
 * - EXACT: identyczna nazwa bazowa po normalizacji Unicode (NFC/NFD),
 *   bez wielkości liter i bez rozszerzenia — ale tylko w tym samym folderze
 *   dnia. Ta sama nazwa w innym folderze to SUGGEST, nigdy ciche połączenie.
 * - SUGGEST: zgodna data i godzina startu, sama data, sama godzina albo
 *   co najmniej dwa wspólne słowa istotne z tematu/nazwy.
 * - NONE: brak sygnału.
 *
 * Funkcja nie wykonuje żadnych operacji na plikach i nie zakłada, że pliki
 * istnieją — porównuje wyłącznie nazwy.
 */
object AutoLink {

    /** Kanoniczna baza z [NameBuilder]: data_godzina[_data_godzina][ — temat]. */
    private val CANONICAL = Regex(
        """^(\d{4}-\d{2}-\d{2})_(\d{2}-\d{2})(?:_(\d{4}-\d{2}-\d{2})_(\d{2}-\d{2}))?(?:\s+—\s*(.*))?$"""
    )
    private val DATE_ANY = Regex("""\d{4}-\d{2}-\d{2}""")
    private val TIME_ANY = Regex("""\d{2}-\d{2}""")
    private val WHITESPACE = Regex("""\s+""")

    private val EXTENSIONS = listOf(".podsumowanie.md", ".m4a", ".txt", ".pdf", ".md")

    private const val MIN_SHARED_WORDS = 2

    fun matchReason(audioBase: String, txtBase: String, sameFolder: Boolean): MatchResult {
        val audio = audioBase.trim()
        val txt = txtBase.trim()
        if (audio.isEmpty() || txt.isEmpty()) return none()

        if (normalized(audio) == normalized(txt)) {
            return if (sameFolder) {
                MatchResult(MatchKind.EXACT, MatchCode.SAME_NAME, "Identyczna nazwa pliku")
            } else {
                MatchResult(
                    MatchKind.SUGGEST,
                    MatchCode.SAME_NAME_OTHER_FOLDER,
                    "Identyczna nazwa w innym folderze"
                )
            }
        }

        val audioKeys = keys(audio)
        val txtKeys = keys(txt)
        val shared = audioKeys.words.intersect(txtKeys.words).sorted()

        if (audioKeys.date != null && audioKeys.date == txtKeys.date) {
            val sameTime = audioKeys.time != null && audioKeys.time == txtKeys.time
            return if (sameTime) {
                MatchResult(
                    MatchKind.SUGGEST,
                    MatchCode.SAME_START,
                    "Zgodna data i godzina rozpoczęcia",
                    shared
                )
            } else {
                MatchResult(MatchKind.SUGGEST, MatchCode.SAME_DATE, "Zgodna data nagrania", shared)
            }
        }

        if (audioKeys.time != null && audioKeys.time == txtKeys.time) {
            return MatchResult(
                MatchKind.SUGGEST,
                MatchCode.SAME_TIME,
                "Zgodna godzina rozpoczęcia",
                shared
            )
        }

        if (shared.size >= MIN_SHARED_WORDS) {
            return MatchResult(
                MatchKind.SUGGEST,
                MatchCode.SHARED_WORDS,
                "Wspólne słowa: " + shared.joinToString(", "),
                shared
            )
        }

        return none()
    }

    private fun none() = MatchResult(MatchKind.NONE, MatchCode.NONE, "")

    private data class Keys(val date: String?, val time: String?, val words: Set<String>)

    private fun keys(raw: String): Keys {
        val base = stripExtension(raw)
        val canonical = CANONICAL.matchEntire(base)

        val date: String?
        val time: String?
        val topic: String

        if (canonical != null) {
            date = canonical.groupValues[1]
            time = canonical.groupValues[2]
            topic = canonical.groupValues[5]
        } else {
            date = DATE_ANY.find(base)?.value
            val withoutDates = base.replace(DATE_ANY, " ")
            time = TIME_ANY.find(withoutDates)?.value
            topic = withoutDates.replace(TIME_ANY, " ")
        }

        return Keys(date, time, words(topic.ifBlank { base }))
    }

    /** Słowa istotne w formie wyszukiwawczej: min. 3 znaki, z literą, bez stopwords. */
    private fun words(value: String): Set<String> {
        if (value.isBlank()) return emptySet()
        return TextNormalizer.searchForm(value)
            .split(' ')
            .map { it.trim('.', ',', '-', '_', '/', '(', ')', '"', '\'', ':', ';') }
            .filter { it.length >= 3 && it.any { ch -> ch.isLetter() } && it !in PolishStopwords.words }
            .toSet()
    }

    /** Porównanie nazw: NFD (NFC i NFD dają ten sam wynik), małe litery, sklejone spacje. */
    private fun normalized(value: String): String {
        val base = stripExtension(value)
        val decomposed = Normalizer.normalize(base, Normalizer.Form.NFD)
        return decomposed.lowercase(Locale.ROOT).replace(WHITESPACE, " ").trim()
    }

    private fun stripExtension(value: String): String {
        val trimmed = value.trim()
        for (ext in EXTENSIONS) {
            if (trimmed.length > ext.length && trimmed.endsWith(ext, ignoreCase = true)) {
                return trimmed.substring(0, trimmed.length - ext.length)
            }
        }
        return trimmed
    }
}

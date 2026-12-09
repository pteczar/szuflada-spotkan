package pl.teczar.szuflada.text

import java.time.LocalDate
import java.time.format.DateTimeFormatter

/**
 * Filtr daty dla wyszukiwania (F12).
 *
 * Daty są w ISO (`yyyy-MM-dd`), zakres jest włącznie z oboma końcami.
 * Pojedynczy dzień to `from == to`. Brak granicy (`null` albo pusty tekst)
 * oznacza brak ograniczenia. Błędna data spotkania zwraca `false`, bo takiego
 * dnia nie da się przypisać do zakresu; błędna granica jest pomijana, żeby
 * literówka w filtrze nie ukryła wszystkich wyników.
 */
object DateFilter {

    private val ISO_DATE: DateTimeFormatter = DateTimeFormatter.ISO_LOCAL_DATE

    fun inRange(localDate: String, from: String?, to: String?): Boolean {
        val date = parse(localDate) ?: return false
        val start = parse(from)
        val end = parse(to)
        if (start != null && date.isBefore(start)) return false
        if (end != null && date.isAfter(end)) return false
        return true
    }

    private fun parse(value: String?): LocalDate? {
        val trimmed = value?.trim()
        if (trimmed.isNullOrEmpty()) return null
        return runCatching { LocalDate.parse(trimmed, ISO_DATE) }.getOrNull()
    }
}

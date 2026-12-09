package pl.teczar.szuflada.text

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

/**
 * Jedno miejsce na teksty daty i czasu widoczne w kilku ekranach.
 *
 * Wcześniej każdy ekran miał własną kopię formatowania. Kopia w ekranie wyboru
 * spotkania musiała pokazywać dokładnie to samo, co biblioteka — inaczej ten sam
 * wiersz wygląda inaczej na dwóch ekranach i użytkownik nie poznaje spotkania.
 */
object DisplayFormats {

    private val dateFormat = DateTimeFormatter.ofPattern("d MMMM yyyy", Locale.forLanguageTag("pl"))
    private val hourFormat = DateTimeFormatter.ofPattern("HH:mm", Locale.ROOT)

    /** `01:05`, `1:02:03` — bez godzin, gdy nagranie jest krótsze niż godzina. */
    fun duration(ms: Long): String {
        val total = (ms / 1000).coerceAtLeast(0)
        val h = total / 3600
        val m = (total % 3600) / 60
        val s = total % 60
        return if (h > 0) "%d:%02d:%02d".format(h, m, s) else "%02d:%02d".format(m, s)
    }

    /** Godzina w strefie spotkania. Nieznana strefa spada do strefy urządzenia. */
    fun clock(utcMs: Long, zoneId: String): String {
        val zone = runCatching { ZoneId.of(zoneId) }.getOrDefault(ZoneId.systemDefault())
        return runCatching {
            Instant.ofEpochMilli(utcMs).atZone(zone).format(hourFormat)
        }.getOrDefault("")
    }

    /** `2026-12-08` → `8 grudnia 2026`; błędny zapis wraca bez zmian. */
    fun date(iso: String): String = runCatching {
        LocalDate.parse(iso).format(dateFormat)
    }.getOrDefault(iso)

    /** `10:00–11:00` w strefie spotkania; pusty tekst, gdy czas jest nieczytelny. */
    fun timeRange(startUtcMs: Long, endUtcMs: Long, zoneId: String): String {
        val start = clock(startUtcMs, zoneId)
        val end = clock(endUtcMs, zoneId)
        return if (start.isBlank() || end.isBlank()) "" else "$start–$end"
    }
}

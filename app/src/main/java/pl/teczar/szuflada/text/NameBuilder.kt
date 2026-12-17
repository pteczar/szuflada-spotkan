package pl.teczar.szuflada.text

import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

/**
 * Nazwy spotkania i jego plików (F04).
 *
 * Baza ma postać `<data startu>_<HH-mm>_<HH-mm>`, a gdy koniec wypada już
 * następnego dnia: `<data startu>_<HH-mm>_<data końca>_<HH-mm>`.
 * Temat dopisujemy po [TOPIC_SEPARATOR]; bez tematu nie ma ani separatora,
 * ani tematu. Kolizje rozstrzygamy sekundą startu (`_ss`), a dopiero potem
 * licznikiem `_2`, `_3`… — nigdy przez nadpisanie istniejącego pliku.
 *
 * Wszystkie funkcje są czyste: nie dotykają systemu plików ani Dysku.
 */
object NameBuilder {

    /** Separator tematu: spacja, myślnik (em dash), spacja. */
    const val TOPIC_SEPARATOR: String = " — "

    /** Maksymalna długość tematu w nazwie, liczona w znakach Unicode. */
    const val MAX_TOPIC_LENGTH: Int = 80

    const val ROLE_AUDIO: String = "AUDIO"
    const val ROLE_TXT: String = "TXT"
    const val ROLE_PDF: String = "PDF"
    const val ROLE_SUMMARY: String = "SUMMARY"

    private val DATE_FORMAT: DateTimeFormatter = DateTimeFormatter.ofPattern("yyyy-MM-dd", Locale.ROOT)
    private val TIME_FORMAT: DateTimeFormatter = DateTimeFormatter.ofPattern("HH-mm", Locale.ROOT)

    private val EXTENSIONS: Map<String, String> = mapOf(
        ROLE_AUDIO to ".m4a",
        ROLE_TXT to ".txt",
        ROLE_PDF to ".pdf",
        ROLE_SUMMARY to ".podsumowanie.md"
    )

    /** Rozszerzenia, które wolno pominąć, gdy ktoś poda pełną nazwę pliku. */
    private val KNOWN_EXTENSIONS: List<String> = listOf(".podsumowanie.md", ".m4a", ".txt", ".pdf", ".md")

    /** Znaki niedozwolone w nazwach na Windows i macOS. */
    private val FORBIDDEN: CharArray = charArrayOf('\\', '/', ':', '*', '?', '"', '<', '>', '|')

    /**
     * Nazwa bazowa spotkania.
     *
     * @param startUtcMs początek nagrania w UTC
     * @param endUtcMs koniec nagrania w UTC (wcześniejszy niż start jest traktowany jak start)
     * @param zoneId strefa z początku nagrania, np. `Europe/Warsaw`
     * @param topic temat podany przez użytkownika albo `null`
     */
    /**
     * Tytuł do pokazania użytkownikowi: ręcznie ustawiony temat, a gdy go brak —
     * temat wyciągnięty z nazwy pliku. Bez tego stare spotkania pokazywały
     * „Bez tematu" na karcie, mimo poprawnej nazwy „… — Rename.m4a".
     */
    fun displayTitle(topic: String?, baseName: String?): String =
        topic?.takeIf { it.isNotBlank() }
            ?: baseName?.let { topicFromBase(it) }?.takeIf { it.isNotBlank() }
            ?: "Bez tematu"

    /**
     * Tytuł widoczny w interfejsie. Gdy nikt nie nadał tematu, „Bez tematu” nic nie mówi —
     * w jednej liście leżą spotkania i rozmowy, więc wiersz sam się przedstawia: „Rozmowa · 01:00”.
     * Nazwa pliku na Dysku zostaje bez zmian (tam data i godzina już są).
     */
    fun uiTitle(
        topic: String?,
        baseName: String?,
        isCall: Boolean,
        startUtcMs: Long,
        zoneId: String?
    ): String {
        val base = displayTitle(topic, baseName)
        if (base != "Bez tematu") return base
        val what = if (isCall) "Rozmowa" else "Spotkanie"
        val clock = pl.teczar.szuflada.text.DisplayFormats.clock(
            startUtcMs,
            zoneId ?: java.util.TimeZone.getDefault().id
        )
        return if (clock.isBlank()) what else "$what · $clock"
    }

    fun baseName(startUtcMs: Long, endUtcMs: Long, zoneId: String, topic: String?): String {
        val zone = ZoneId.of(zoneId)
        val start = Instant.ofEpochMilli(startUtcMs).atZone(zone)
        val safeEndMs = if (endUtcMs < startUtcMs) startUtcMs else endUtcMs
        val end = Instant.ofEpochMilli(safeEndMs).atZone(zone)

        val out = StringBuilder(48)
        out.append(DATE_FORMAT.format(start.toLocalDate()))
        out.append('_').append(TIME_FORMAT.format(start.toLocalTime()))
        out.append('_')
        if (end.toLocalDate() != start.toLocalDate()) {
            out.append(DATE_FORMAT.format(end.toLocalDate())).append('_')
        }
        out.append(TIME_FORMAT.format(end.toLocalTime()))

        val cleanTopic = sanitizeTopic(topic)
        if (cleanTopic.isNotEmpty()) {
            out.append(TOPIC_SEPARATOR).append(cleanTopic)
        }
        return out.toString()
    }

    /**
     * Nazwa bazowa przy zmianie tematu: prefiks daty i godziny zostaje z [existingBase]
     * (z nazwy plików spotkania), a temat jest brany z argumentu. [baseName] liczy godziny
     * z pól spotkania (start + długość z muxera), a te potrafią różnić się o minutę od godziny
     * w nazwie nagrania — wtedy sam zapis tematu przemianowywałby wszystkie pliki o minutę.
     */
    fun baseNameKeepingTime(
        existingBase: String?,
        startUtcMs: Long,
        endUtcMs: Long,
        zoneId: String,
        topic: String?
    ): String {
        val prefix = timePrefix(existingBase) ?: return baseName(startUtcMs, endUtcMs, zoneId, topic)
        val clean = sanitizeTopic(topic)
        return if (clean.isEmpty()) prefix else prefix + TOPIC_SEPARATOR + clean
    }

    /**
     * Sam prefiks czasu z nazwy bazowej (`2026-12-15_13-36_14-06`, opcjonalnie z datą końca
     * i przyrostkiem `_ss`/`_2`), bez tematu. `null`, gdy [base] nie wygląda na nazwę spotkania.
     */
    fun timePrefix(base: String?): String? {
        val trimmed = base?.trim().orEmpty()
        if (trimmed.isEmpty()) return null
        val sep = trimmed.indexOf(TOPIC_SEPARATOR)
        val prefix = (if (sep >= 0) trimmed.substring(0, sep) else trimmed).trim()
        return prefix.takeIf { TIME_PREFIX.matches(it) }
    }

    private val TIME_PREFIX: Regex =
        Regex("""^\d{4}-\d{2}-\d{2}_\d{2}-\d{2}_(\d{4}-\d{2}-\d{2}_)?\d{2}-\d{2}(_\d+)?$""")

    /**
     * Temat gotowy do wpisania w nazwę pliku. Polskie litery zostają,
     * znaki niedozwolone w Windows/macOS zamieniamy na `-`, końcowe kropki
     * na `-`, sklejamy białe znaki i przycinamy do [MAX_TOPIC_LENGTH].
     * Temat bez ani jednej litery lub cyfry zwraca pusty tekst (czyli brak tematu).
     */
    fun sanitizeTopic(topic: String?): String {
        if (topic == null) return ""

        val out = StringBuilder(topic.length)
        var pendingSpace = false
        for (ch in topic) {
            val mapped = when {
                ch in FORBIDDEN -> '-'
                ch.isISOControl() -> ' '
                else -> ch
            }
            if (mapped == ' ' || mapped == '\u00A0') {
                if (!pendingSpace && out.isNotEmpty()) {
                    out.append(' ')
                    pendingSpace = true
                }
            } else {
                out.append(mapped)
                pendingSpace = false
            }
        }

        var result = out.toString().trim()
        if (result.isEmpty()) return ""
        if (result.codePointCount(0, result.length) > MAX_TOPIC_LENGTH) {
            result = result.substring(0, result.offsetByCodePoints(0, MAX_TOPIC_LENGTH)).trimEnd()
        }
        result = trimTrailingDots(result)
        if (result.isEmpty() || result.none { it.isLetterOrDigit() }) return ""
        return result
    }

    /**
     * Pełna nazwa pliku spotkania: `<baza><rozszerzenie>`.
     * Role są takie jak w `MeetingFileEntity.role`: AUDIO, TXT, PDF, SUMMARY.
     */
    fun fileName(base: String, role: String): String = base + extensionFor(role)

    /** Rozszerzenie przypisane roli pliku. */
    fun extensionFor(role: String): String {
        val key = role.trim().uppercase(Locale.ROOT)
        return EXTENSIONS[key] ?: throw IllegalArgumentException("Nieznana rola pliku: $role")
    }

    /**
     * Pierwsza wolna nazwa bazowa: `base`, a przy kolizji `base_2`, `base_3`…
     * [existing] może zawierać nazwy bazowe albo pełne nazwy plików
     * (rozszerzenia są pomijane, porównanie bez wielkości liter).
     */
    fun resolveCollision(base: String, existing: Set<String>): String {
        val taken = collisions(existing)
        if (!taken.contains(collisionKey(base))) return base
        return withCounter(base, taken)
    }

    /**
     * Jak [resolveCollision], ale najpierw próbuje sekundy startu (`base_ss`),
     * bo to najkrótszy wyróżnik rodziny plików jednego spotkania.
     */
    fun resolveCollision(base: String, existing: Set<String>, startUtcMs: Long, zoneId: String): String {
        val taken = collisions(existing)
        if (!taken.contains(collisionKey(base))) return base
        val second = Instant.ofEpochMilli(startUtcMs).atZone(ZoneId.of(zoneId)).second
        val withSeconds = base + "_" + second.toString().padStart(2, '0')
        if (!taken.contains(collisionKey(withSeconds))) return withSeconds
        return withCounter(base, taken)
    }

    private fun withCounter(base: String, taken: Set<String>): String {
        var counter = 2
        while (counter <= MAX_COUNTER) {
            val candidate = base + "_" + counter
            if (!taken.contains(collisionKey(candidate))) return candidate
            counter++
        }
        throw IllegalStateException("Brak wolnej nazwy dla: $base")
    }

    private const val MAX_COUNTER = 9999

    private fun collisions(existing: Set<String>): Set<String> {
        val keys = HashSet<String>(existing.size * 2)
        for (name in existing) keys.add(collisionKey(name))
        return keys
    }

    private fun collisionKey(name: String): String =
        stripKnownExtension(name).trim().lowercase(Locale.ROOT)

    private fun stripKnownExtension(name: String): String {
        val trimmed = name.trim()
        for (ext in KNOWN_EXTENSIONS) {
            if (trimmed.length > ext.length && trimmed.endsWith(ext, ignoreCase = true)) {
                return trimmed.substring(0, trimmed.length - ext.length)
            }
        }
        return trimmed
    }

    /** Końcowe kropki i spacje zastępuje jednym `-` (wymóg Windows i macOS). */
    private fun trimTrailingDots(value: String): String {
        var end = value.length
        while (end > 0 && (value[end - 1] == '.' || value[end - 1] == ' ')) {
            end--
        }
        if (end == value.length) return value
        if (end == 0) return ""
        return value.substring(0, end) + "-"
    }

    /**
     * Temat z nazwy bazowej pliku: `2026-12-07_19-44_19-45 — Remont garażu`.
     * Używane przy imporcie, żeby zmiana nazwy z innego urządzenia była widoczna jako temat.
     */
    fun topicFromBase(base: String): String? {
        val marker = " — "
        val idx = base.indexOf(marker)
        if (idx < 0) return null
        return base.substring(idx + marker.length).trim().takeIf { it.isNotBlank() }
    }
}

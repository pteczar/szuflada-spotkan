package pl.teczar.szuflada.data

import pl.teczar.szuflada.text.NameBuilder
import pl.teczar.szuflada.text.Quote
import pl.teczar.szuflada.text.QuoteSelector
import pl.teczar.szuflada.text.SummaryBuilder
import pl.teczar.szuflada.text.TranscriptParser
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

/**
 * Indeks transkryptu i podsumowanie bez modelu językowego (F11).
 *
 * Wejście: plik TXT przypisany do spotkania (lokalny albo pobrany z Dysku).
 * Wyjście: segmenty w bazie, cytaty w interfejsie i plik `<baza>.podsumowanie.md`.
 * Indeksowanie jest idempotentne — znacznik `fileId:wersja` zapobiega zbędnej pracy,
 * a zmiana treści pliku wymusza ponowne przeliczenie.
 */
class TranscriptIndexer(
    private val db: SzufladaDatabase,
    private val settings: Settings,
    private val readText: suspend (String) -> String?
) {
    private val dateFormatter = DateTimeFormatter.ofPattern("d MMMM yyyy", Locale.forLanguageTag("pl"))
    private val clockFormatter = DateTimeFormatter.ofPattern("HH:mm")

    /** Indeksuje TXT spotkania. Zwraca liczbę segmentów albo -1 przy braku tekstu do odczytu. */
    suspend fun index(meetingId: String, force: Boolean = false): Int {
        val meeting = db.meetingDao().byId(meetingId) ?: return -1
        val txt = db.fileDao().one(meetingId, FileRole.TXT.name)
        if (txt == null) {
            db.segmentDao().clear(meetingId)
            settings.setIndexedMarker(meetingId, null)
            return 0
        }
        if (txt.absent) {
            // Plik zniknął z folderu dnia, ale nie kasujemy indeksu: wiersz i segmenty zostają,
            // a karta i tak ich nie pokaże (`hasTxt` wymaga `!absent`). Po przywróceniu pliku
            // z kosza transkrypt wraca od razu, bez ponownego pobierania.
            return db.segmentDao().list(meetingId).size
        }
        val marker = "${txt.driveFileId ?: txt.localPath ?: "-"}:${txt.version ?: txt.sizeBytes}"
        if (!force && settings.indexedMarker(meetingId) == marker) {
            return db.segmentDao().list(meetingId).size
        }
        val content = readText(meetingId)
        if (content == null) {
            // Brak dostępu do treści nie kasuje istniejącego indeksu.
            return -1
        }
        val parsed = TranscriptParser.parse(content, meeting.durationMs)
        db.segmentDao().replace(
            meetingId,
            parsed.mapIndexed { index, segment ->
                SegmentEntity(
                    meetingId = meetingId,
                    ordinal = index,
                    rawText = segment.rawText,
                    searchText = segment.searchText,
                    startMs = segment.startMs,
                    endMs = segment.endMs
                )
            }
        )
        settings.setIndexedMarker(meetingId, marker)
        rebuildSummary(meetingId, meeting, parsed)
        return parsed.size
    }

    /** Po synchronizacji: indeksuje wszystkie spotkania, których TXT jest nowy lub zmieniony. */
    suspend fun refreshMissing(): Int {
        var indexed = 0
        for (meeting in db.meetingDao().all()) {
            val txt = db.fileDao().one(meeting.id, FileRole.TXT.name) ?: continue
            if (txt.absent) continue
            val marker = "${txt.driveFileId ?: txt.localPath ?: "-"}:${txt.version ?: txt.sizeBytes}"
            if (settings.indexedMarker(meeting.id) == marker) continue
            if (index(meeting.id) >= 0) indexed++
        }
        return indexed
    }

    /** Treść podsumowania i zlecenie zapisu (lokalnie + kolejka Dysku). */
    suspend fun rebuildSummary(meetingId: String, meeting: MeetingEntity? = null, parsed: List<pl.teczar.szuflada.text.ParsedSegment>? = null) {
        val m = meeting ?: db.meetingDao().byId(meetingId) ?: return
        val segments = parsed ?: db.segmentDao().list(meetingId).map {
            pl.teczar.szuflada.text.ParsedSegment(it.rawText, it.searchText, it.startMs, it.endMs)
        }
        if (segments.isEmpty()) return
        val quotes: List<Quote> = QuoteSelector.select(segments, 5)
        if (quotes.isEmpty()) return
        val zone = runCatching { ZoneId.of(m.zoneId) }.getOrDefault(ZoneId.systemDefault())
        val start = Instant.ofEpochMilli(m.startUtcMs).atZone(zone)
        val end = Instant.ofEpochMilli(m.endUtcMs).atZone(zone)
        val markdown = SummaryBuilder.build(
            topic = m.topic,
            dateLabel = start.toLocalDate().format(dateFormatter),
            hoursLabel = start.format(clockFormatter) + "–" + end.format(clockFormatter),
            durationMs = m.durationMs,
            quotes = quotes
        )
        ServiceLocator.drive.writeLocalSummary(meetingId, markdown)
        if (m.baseName == null) {
            val base = NameBuilder.baseName(m.startUtcMs, m.endUtcMs, m.zoneId, m.topic)
            db.meetingDao().setTopic(meetingId, m.topic, m.topicMode, base, System.currentTimeMillis())
        }
    }
}

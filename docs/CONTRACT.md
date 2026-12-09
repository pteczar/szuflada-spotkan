# Kontrakt implementacyjny — Szuflada spotkań

Dokument dla wszystkich modułów. Obowiązuje w repo `szuflada-e2e/repo`.
Wymagania: `../docs/BRIEF.md`, `../docs/PLAN-WDROZENIA.md`, `../docs/DESIGN-SYSTEM.md`, `../docs/ODBIOR-E2E.md`.

## Fakty o projekcie

- Kotlin 2.1.0, AGP 8.10.1, Gradle 8.14.3, JDK 17 target (JDK 21 uruchamia build).
- Compose (BOM 2025.01.00), Material3, Room 2.6.1 + KSP, WorkManager 2.10.0, Media3 1.5.1, OkHttp 4.12.0.
- `applicationId = pl.teczar.szuflada`, `minSdk 30`, `targetSdk 35`, `compileSdk 36`, `versionCode 1`, `versionName 1.0.0`.
- Pakiet bazowy: `pl.teczar.szuflada`. Podpakiety: `data`, `rec`, `drive`, `text`, `playback`, `ui`.
- Język UI i komentarzy: polski. Nazwy klas/API po angielsku.
- **Zakaz**: wywołań modeli AI/LLM, telemetrii, wysyłania treści spotkań gdziekolwiek poza Dysk użytkownika, sekretów w źródłach, modyfikacji `build.gradle.kts` bez zgody integratora, edycji plików poza własnym pakietem.

## Model danych (gotowy, `data/`)

`LibraryEntity(accountId, email, rootFolderId, rootFolderName, createdAt)`
`MeetingEntity(id, accountId, rootFolderId, startUtcMs, endUtcMs, zoneId, localStartDate, durationMs, topic, topicMode, interrupted, createdAt, updatedAt, baseName, dayFolderId, summaryFileId)`
`MeetingFileEntity(meetingId, role, driveFileId, parentId, version, sizeBytes, sha256, localPath, nameMode, displayName, linkedAt, verifiedAt, origin, absent)` — PK `(meetingId, role)`, role ∈ AUDIO/TXT/PDF/SUMMARY.
`SegmentEntity(meetingId, ordinal, rawText, searchText, startMs?, endMs?)`
`OperationEntity(operationId, meetingId, type, payloadJson, stage, attempts, nextAttemptAtMs, lastError, createdAt, updatedAt)`
`PlaybackEntity(meetingId, positionMs, updatedAtMs, deviceId, revision, syncedRevision, conflictJson, remotePositionMs, remoteUpdatedAtMs, remoteDeviceId)`
`PdfSuggestionEntity(meetingId, pdfFileId, proposedTopic, decision, decidedAt)`
`PendingImportEntity(id, meetingId, localPath, displayName, mimeType, createdAt, state, lastError)`

DAO: `libraryDao, meetingDao, fileDao, segmentDao, operationDao, playbackDao, pdfSuggestionDao, pendingImportDao` w `SzufladaDatabase`.
Dostęp: `ServiceLocator.db`, `ServiceLocator.settings`, `ServiceLocator.drive` (po `ServiceLocator.init(context)`).

## Nazwy plików (F04) — `text/NameBuilder.kt`

Baza: `<data startu>_<HH-mm>_<HH-mm>`; po północy `<data startu>_<HH-mm>_<data końca>_<HH-mm>`.
Z tematem: `" — "` + temat. Bez tematu: bez separatora i tematu.
Przykłady: `2026-12-04_10-00_10-45 — Plan wyjazdu`, `2026-12-04_23-50_2026-12-05_00-15`.
Strefa: `zoneId` z początku nagrania; powtórzona godzina przy zmianie czasu rozróżniona przez `zoneId` w danych, nie w nazwie.
Polskie znaki zachowane. Znaki niedozwolone w Windows/macOS (`\ / : * ? " < > |` oraz końcowe kropki/spacje) zastępowane `-`; temat przycinany do 80 znaków.
Kolizje: sekundy `_ss`, potem `_2`, `_3`… nigdy nadpisanie.

## Transkrypt (F07) — `text/TranscriptParser.kt`

Obsługiwane wiersze:
- `[00:12:34.500] tekst`
- `[00:12:34.500 --> 00:12:37.200] tekst`
- `[00:12:34] tekst`, `[12:34] tekst`
- wiersz bez znacznika → segment bez czasu (tekst czytelny, bez skoku)
BOM UTF-8, CRLF/LF. Znacznik niepoprawny lub czas > długości audio → segment bez czasu.
`searchText`: małe litery, bez diakrytyków (ą→a, ć→c, ę→e, ł→l, ń→n, ó→o, ś→s, ź/ż→z), białe znaki sklejone.

## Cytaty (F11) — `text/QuoteSelector.kt`

Deterministycznie 3–5 cytatów (krótki tekst: mniej), dosłownych, chronologicznie, bez powtórzeń, z różnych tercji rozmowy. Punktacja: powtarzalne słowa istotne (bez listy polskich stopwords), długość 40–220 znaków preferowana, kara za duplikaty tokenów z już wybranych, remis → wcześniejszy. Cytat bez poprawnego czasu nadal pokazywany (bez akcji skoku).

## Szukanie (F12) — `text/SearchIndex.kt`

Normalizacja jak `searchText`. Zapytanie znalezione także bez diakrytyków i niezależnie od wielkości liter. Zakres dat włącznie po `localStartDate`.

## Napisy na Dysku

Folder dnia: `<rootFolderId>/<yyyy-MM-dd>` (lokalna data początku). Nazwa folderu dokładnie ISO. Pliki:
`<baza>.m4a`, `<baza>.txt`, `<baza>.pdf`, `<baza>.podsumowanie.md`.
Jedno spotkanie = jedna baza; zmiana tematu zmienia nazwy audio, podsumowania i tych załączników, których `nameMode == INHERIT`.

## Kolejka i idempotencja (F05/F13)

Każda operacja zdalna ma `operationId` (UUID), `stage` ∈ `PENDING|UPLOADING|VERIFYING|DONE|FAILED`, `attempts`, `nextAttemptAtMs`.
Przed wysłaniem zapisz `driveFileId` z `files.generateIds` w `MeetingFileEntity` — ponowienie używa tego samego ID.
Weryfikacja: `files.get(id, fields=id,parents,trashed,size,version,md5Checksum)` + ponowny odczyt SHA-256 strumieniem, porównanie z lokalnym. Dopiero potem wolno usunąć roboczą kopię.
Błędy przejściowe (408/429/5xx, brak sieci) → retry z backoffem (honor `Retry-After`); 401 → odśwież token; 403/404/409 → stan `FAILED` z akcją użytkownika.

## API modułów

### rec (właściciel: agent audio)
`RecordingRepository`: `recoverInterruptedSessions(context)`, `start(context): StartResult`, `stop(context)`, `addTopic(meetingId)`, `state: StateFlow<RecordingUiState>`, `controller(context): RecordingController`.
Wymagania: `AudioRecord` + `MediaCodec` AAC-LC mono 48 kHz/64 kb/s (negocjowane), dziennik ramek ADTS na dysku, `MediaMuxer` przy Stop, atomowa zmiana nazwy, odzysk po zimnym starcie z oznaczeniem `interrupted`, powiadomienie z **Stop** i **Dodaj temat`, blokada drugiej sesji, `RECORD_AUDIO` + `POST_NOTIFICATIONS`.

### drive (właściciel: agent synchronizacji)
`DriveRepository`: `isConfigured`, `hasToken`, `authState: StateFlow<AuthState>`, `connect(activity)`, `disconnect()`, `pickFolder(activity)`, `refreshLibrary()`, `uploadPending()`, `pin(meetingId)`, `unpin(meetingId)`, `openStream(fileId, rangeStart): InputStream`, `scanDayFolder(date)`, `moveIntoMeeting(fileId, meetingId, nameMode)`, `applyTopic(meetingId)`.
OAuth: Authorization Code + PKCE, redirect `com.googleusercontent.apps.<id>:/oauth2redirect` przez Custom Tabs; brak GMS nie może blokować. Tokeny w `Settings`. Zakresy `drive` + `drive.appdata`.

### text (właściciel: agent treści)
`NameBuilder`, `TranscriptParser`, `QuoteSelector`, `SearchIndex`, `SummaryBuilder` (treść `.podsumowanie.md`), `AutoLink` (reguły F08).

### UI (właściciele: agent listy, agent karty)
Compose, motyw `SzufladaTheme`, kolory z `ui/theme/Theme.kt`. Wszystkie teksty po polsku. Cele dotykowe ≥48 dp, treść czytelna w skali 200%, brak animacji tła.

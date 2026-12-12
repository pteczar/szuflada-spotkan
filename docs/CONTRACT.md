# Implementation contract — Szuflada spotkań

Document for all modules. In force in the repo `szuflada-e2e/repo`.
Requirements: `../docs/BRIEF.md`, `../docs/ROLLOUT-PLAN.md`, `../docs/DESIGN-SYSTEM.md`, `../docs/ACCEPTANCE-E2E.md`.

## Project facts

- Kotlin 2.1.0, AGP 8.10.1, Gradle 8.14.3, JDK 17 target (JDK 21 runs the build).
- Compose (BOM 2025.01.00), Material3, Room 2.6.1 + KSP, WorkManager 2.10.0, Media3 1.5.1, OkHttp 4.12.0.
- `applicationId = pl.teczar.szuflada`, `minSdk 30`, `targetSdk 35`, `compileSdk 36`, `versionCode 1`, `versionName 1.0.0`.
- Base package: `pl.teczar.szuflada`. Subpackages: `data`, `rec`, `drive`, `text`, `playback`, `ui`.
- UI and comment language: Polish. Class/API names in English.
- **Forbidden**: calls to AI/LLM models, telemetry, sending meeting content anywhere other than the user's Drive, secrets in sources, modifying `build.gradle.kts` without the integrator's consent, editing files outside one's own package.

## Data model (ready, `data/`)

`LibraryEntity(accountId, email, rootFolderId, rootFolderName, createdAt)`
`MeetingEntity(id, accountId, rootFolderId, startUtcMs, endUtcMs, zoneId, localStartDate, durationMs, topic, topicMode, interrupted, createdAt, updatedAt, baseName, dayFolderId, summaryFileId)`
`MeetingFileEntity(meetingId, role, driveFileId, parentId, version, sizeBytes, sha256, localPath, nameMode, displayName, linkedAt, verifiedAt, origin, absent)` — PK `(meetingId, role)`, role ∈ AUDIO/TXT/PDF/SUMMARY.
`SegmentEntity(meetingId, ordinal, rawText, searchText, startMs?, endMs?)`
`OperationEntity(operationId, meetingId, type, payloadJson, stage, attempts, nextAttemptAtMs, lastError, createdAt, updatedAt)`
`PlaybackEntity(meetingId, positionMs, updatedAtMs, deviceId, revision, syncedRevision, conflictJson, remotePositionMs, remoteUpdatedAtMs, remoteDeviceId)`
`PdfSuggestionEntity(meetingId, pdfFileId, proposedTopic, decision, decidedAt)`
`PendingImportEntity(id, meetingId, localPath, displayName, mimeType, createdAt, state, lastError)`

DAOs: `libraryDao, meetingDao, fileDao, segmentDao, operationDao, playbackDao, pdfSuggestionDao, pendingImportDao` in `SzufladaDatabase`.
Access: `ServiceLocator.db`, `ServiceLocator.settings`, `ServiceLocator.drive` (after `ServiceLocator.init(context)`).

## File names (F04) — `text/NameBuilder.kt`

Base: `<data startu>_<HH-mm>_<HH-mm>`; after midnight `<data startu>_<HH-mm>_<data końca>_<HH-mm>`.
With a topic: `" — "` + topic. Without a topic: no separator and no topic.
Examples: `2026-12-04_10-00_10-45 — Plan wyjazdu`, `2026-12-04_23-50_2026-12-05_00-15`.
Zone: `zoneId` from the start of the recording; the hour repeated at a daylight-saving change distinguished by `zoneId` in the data, not in the name.
Polish characters preserved. Characters not allowed in Windows/macOS (`\ / : * ? " < > |` and trailing dots/spaces) replaced with `-`; the topic trimmed to 80 characters.
Collisions: seconds `_ss`, then `_2`, `_3`… never an overwrite.

## Transcript (F07) — `text/TranscriptParser.kt`

Supported lines:
- `[00:12:34.500] tekst`
- `[00:12:34.500 --> 00:12:37.200] tekst`
- `[00:12:34] tekst`, `[12:34] tekst`
- a line without a marker → a segment without time (text readable, no jump)
UTF-8 BOM, CRLF/LF. An invalid marker or a time > the audio length → a segment without time.
`searchText`: lowercase, without diacritics (ą→a, ć→c, ę→e, ł→l, ń→n, ó→o, ś→s, ź/ż→z), whitespace collapsed.

## Quotes (F11) — `text/QuoteSelector.kt`

Deterministically 3–5 quotes (short text: fewer), verbatim, chronologically, without repetitions, from different thirds of the conversation. Scoring: recurring words matter (without a Polish stopwords list), length 40–220 characters preferred, a penalty for duplicate tokens with already selected quotes, a tie → the earlier one. A quote without a valid time is still shown (without a jump action).

## Search (F12) — `text/SearchIndex.kt`

Normalization as in `searchText`. A query is found also without diacritics and regardless of letter case. Date ranges inclusive by `localStartDate`.

## Names on Drive

Day folder: `<rootFolderId>/<yyyy-MM-dd>` (local start date). The folder name exactly ISO. Files:
`<baza>.m4a`, `<baza>.txt`, `<baza>.pdf`, `<baza>.podsumowanie.md`.
One meeting = one base; changing the topic changes the names of the audio, the summary and those attachments whose `nameMode == INHERIT`.

## Queue and idempotency (F05/F13)

Every remote operation has `operationId` (UUID), `stage` ∈ `PENDING|UPLOADING|VERIFYING|DONE|FAILED`, `attempts`, `nextAttemptAtMs`.
Before uploading, save the `driveFileId` from `files.generateIds` in `MeetingFileEntity` — a retry uses the same ID.
Verification: `files.get(id, fields=id,parents,trashed,size,version,md5Checksum)` + a re-read of SHA-256 as a stream, comparison with the local one. Only then is it allowed to delete the working copy.
Transient errors (408/429/5xx, no network) → retry with backoff (honor `Retry-After`); 401 → refresh the token; 403/404/409 → state `FAILED` with a user action.

## Module APIs

### rec (owner: audio agent)
`RecordingRepository`: `recoverInterruptedSessions(context)`, `start(context): StartResult`, `stop(context)`, `addTopic(meetingId)`, `state: StateFlow<RecordingUiState>`, `controller(context): RecordingController`.
Requirements: `AudioRecord` + `MediaCodec` AAC-LC mono 48 kHz/64 kb/s (negotiated), an ADTS frame log on disk, `MediaMuxer` on Stop, an atomic rename, recovery after a cold start with the `interrupted` flag, a notification with **Stop** and **Dodaj temat**, blocking of a second session, `RECORD_AUDIO` + `POST_NOTIFICATIONS`.

### drive (owner: synchronization agent)
`DriveRepository`: `isConfigured`, `hasToken`, `authState: StateFlow<AuthState>`, `connect(activity)`, `disconnect()`, `pickFolder(activity)`, `refreshLibrary()`, `uploadPending()`, `pin(meetingId)`, `unpin(meetingId)`, `openStream(fileId, rangeStart): InputStream`, `scanDayFolder(date)`, `moveIntoMeeting(fileId, meetingId, nameMode)`, `applyTopic(meetingId)`.
OAuth: Authorization Code + PKCE, redirect `com.googleusercontent.apps.<id>:/oauth2redirect` via Custom Tabs; the absence of GMS must not block. Tokens in `Settings`. Scopes `drive` + `drive.appdata`.

### text (owner: content agent)
`NameBuilder`, `TranscriptParser`, `QuoteSelector`, `SearchIndex`, `SummaryBuilder` (content of `.podsumowanie.md`), `AutoLink` (F08 rules).

### UI (owners: list agent, card agent)
Compose, theme `SzufladaTheme`, colors from `ui/theme/Theme.kt`. All texts in Polish. Touch targets ≥48 dp, content readable at 200% scale, no background animations.

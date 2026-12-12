# E2E acceptance — status map (2026-12-09, 1.4.1 / 109)

This file does not replace `ACCEPTANCE-E2E.md`. It gathers **evidence from today's tests** and says plainly
which scenarios are closed and which require an acceptance session (90 min of continuous recording).

Version: **1.4.1 (109)**, SHA-256 `93a06acf08cd08d1…`, certificate SHA-1
`25:D4:A2:71:BE:08:53:3C:97:27:34:ED:35:39:87:35:9D:94:A6:8D`.
Devices: Motorola moto g200 5G (Android 12), BOOX Note Air5 C (Android 15, firmware 4.2.1).
Unit tests: 162/162 (including `TopicMergeRuleTest` 17, `PdfShareRulesTest` 18,
`SummaryParagraphTest` 12, `TranscriptHitsTest` 13).

| ID | Status | Evidence / what is missing |
|---|---|---|
| A01 | **passed (core)** | Recording works without a Drive connection. **Microphone refusal** (Motorola, `pm revoke RECORD_AUDIO`): the system asks for consent, after „Don't allow" the card **„Bez mikrofonu nie nagrasz spotkania"** with „Zamknij" and „Otwórz ustawienia", no session is created. **Notification refusal** (BOOX, `pm revoke POST_NOTIFICATIONS`): the recording starts, but the bar stays silent — added banner **„Bez zgody na powiadomienia nie zatrzymasz nagrania z paska"** with a „Włącz powiadomienia" button; after granting consent the banner disappears (verified). Permissions restored on both devices. **Open:** notification refusal during an ongoing recording, muting by a call. |
| A02 | **passed** | Stop from the notification (BOOX, the user's finger): „Nagrywanie spotkania" → expand → **Stop** — recording stopped (03:43), topic question, topic `tematnowycalkiem` saved, file `2026-12-09_15-15_15-18 — tematnowycalkiem.m4a` (1.8 MB) on Drive. In addition the counter in the bar was rewritten to a **system chronometer** — before it showed `00:00:00` until the first refresh; now it ticks smoothly (00:12 → 00:25, verified with screenshots). |
| A03 | **passed (core)** | Process killed 20:26:13 (`am force-stop`) during recording; after the start: `recover.sessions` → `recover.dir` → `recover.mux ok frames=852` → `recover.persist ok` → `recover.sessionDelete`. Session ~20 s (start 20:25:52.9), recovered 17.0 s → **tail loss ~3 s** (criterion ≤5 s). The entry visible as **„Nagranie przerwane"**, audio saved, no orphans. Not verified: muting by the system/call, lack of space. |
| A04 | **passed (core)** | Two devices, the same day, the same `mid`. **The rename reaches the second device**: Motorola „Rename" → BOOX after a refresh shows „Rename" (`import.file base=… — Rename mid=cd0697ca…`). It required a fix: import now reads the topic from the file name (`NameBuilder.topicFromBase`). Collision of two identical topics — still not verified. |
| A05 | **passed (core)** | BOOX without WiFi: the recording saved locally, the card shows „Odsłuch z urządzenia" + „Ponów wysyłkę"; after the network returned the file uploaded by itself (`2026-12-09_15-41_15-41.m4a`). **Open:** a 401/403 error during an upload, a full disk. |
| A06 | **passed (core)** | Cause of the bug: `pin()` downloaded the file but did not update the audio record, so the `PINNED` state never occurred. After the fix: „Zachowaj offline" → chip **„Pobrano offline"**, card **„Odsłuch z urządzenia"**; after a restart with airplane mode on the copy is still visible and pointed to locally; „Usuń pobraną kopię" → back to „Odsłuch z Dysku". Not verified: interrupting the download and locking the file during playback. **Without network** „Usuń pobraną kopię" → refusal with the banner „Nie można potwierdzić, że nagranie jest…" and OK, the copy stays (1.3.87). |
| A07 | **passed (core)** | Playback from Drive and resuming the position. After the merge rebuild (1.3.87): a shift on the BOOX → `state.push Published`, Motorola on opening shows the same time **00:33** and the topic `KonfB`. |
| A08 | partially | The desktop script run for real: M4A 18 s → TXT, 4 segments, format `[HH:MM:SS.mmm]`, UTF-8 without BOM, a name with Polish characters and a pause, atomic write. The CPU int8 fallback worked (no CUDA). **`small` quality too weak for Polish** — `medium` to be decided. Not verified: a recording from the device (audio in internal memory, adb will not read it) and attaching the pair on the second device. |
| A09 | **passed (core)** | Auto-linking of an unambiguous pair from the day folder, `.TXT`/`.txt.gif` filters, duplicates: with a similar name (`— druga`, `(1)`, `_v2`) **we do not link silently** — a selection dialog with a red reason. **Open:** a file generated long after the recording, indexing of content saved locally before uploading to the cloud. |
| A10 | **passed (core)** | Three name modes verified on the device, the file moved keeping **the same ID** and one new parent (`MOVE_FILE`): **Same as recording** → `… — TestA10.txt`; **Keep current** → `surowa-nazwa.txt`; **Custom name** → `Rozmowa o budżecie.txt`. The old copy on replacement goes to the trash (`txt.replace.trash`). Fixed along the way: an empty picker (`viewedByMeTime` required for files created by the API) and blocking the replacement of the same transcript (name collision with the file being replaced). **Not tested:** a read-only file, a competing assignment of the same TXT to two meetings, an interruption after the remote write. |
| A11 | **passed (core)** | Assignment by `mid` (`link.mid … existing=1Sshd1ea`), banner, file on Drive, page preview with zoom. **Replacement verified**: `pdf.replace old=1Sshd1ea` + `pdf.attach name=Akamai.pdf replace=true`, the old note in the trash, the topic question from the new name. **Platform limitation:** `PdfRenderer` does not draw annotations, and that is how BOOX stores handwriting (248 `Stamp`) — added a `PdfAnnots` detector and a banner with an explanation + 4 tests. **Open:** cancelling halfway, a note deleted from Drive with the card open. |
| A12 | **passed** | A real 61-minute transcript, BOOX: a paragraph of **855 characters, 4 sentences** above „Wybranymi fragmentami", order consistent with the recording, no repetitions. Fix after the first run: sentences >320 characters cut at commas (pieces ≥80), paragraph limit 900 characters with a minimum of three sentences. 12 `SummaryParagraphTest` tests. |
| A13 | **passed** | Mode **Treść** + „Objective" → 14 hits; after touching, the card opens the Transcript, scrolls to the hit, the fragment on `#DCE3CB` (contrast 12.5:1, frame `#77815F` 4.1:1, confirmed pixel-wise), the bar **„Trafienie 1 z 14"**, arrows 1→2→3, „Wyczyść filtr" hides the bar. 13 `TranscriptHitsTest` tests. |
| A14 | partially | Loss of Google consent shown explicitly („Sesja Google wygasła…"), the queue waits and resumes after reconnecting — confirmed today. Conflict of two topic edits — not executed. |
| A15 | **partially** | Layout and contrast (tabs at 1.3; `BorderDisabled` 5.14:1), focus outline, `mergeForA11y` on containers. TalkBack on MOTO: the focus frame moves around the screen, the app is stable. **Open:** assessing utterances by ear, D-pad/TAB navigation through the list (focus does not enter rows), BOOX without TalkBack. |
| A16 | **passed (core)** | Pinning → chip „Pobrano offline"; after `force-stop` and turning off WiFi the card opens and plays from the copy (counter 00:08 → 00:15 of 00:16, „Wznów od 00:15"). **Open:** deleting the copy without network (A06 — the refusal works), pinning many meetings at once. |

## What was added to the scope today (outside ODBIOR-E2E)

- **Rename** from the library (long-press) — works, verified on the Motorola.
- **Deletion** with confirmation, tombstone and the Drive trash — works on both devices.
- **Detecting a deletion on another device** — „Nagranie usunięte z Dysku" + a disabled player
  + „Usuń wpis", verified on the Motorola after a deletion on the BOOX.

## For the acceptance session (without it there is no "passed")

1. A08: Whisper on an M4A from the device and the TXT pair on both devices.
2. A02: Stop from the notification, a double Stop, a 90-minute parallel session.
4. A12: the summary paragraph and the quote test on a real TXT.
5. A15: contrast and keyboard navigation.

## 2026-12-08 — results of the daily session (1.3.9 → 1.3.12)

### Fixed bugs (all from acceptance, not from coding "just in case")

| Symptom | Cause | Fix |
|---|---|---|
| Pin without network showed no message at all | `MeetingViewModel` overwrote the exception message with `null` when the repository had not set `lastMessage` | fallback to the existing message or „Nie udało się pobrać kopii…"; additionally a persistent banner instead of a snackbar (1.3.10) |
| The message on pin said „Zmiany poczekają i wyślą się po odzyskaniu sieci" | the general upload message inherited through `DriveException` | separate texts in `pin()`: no network, 403, expired session (1.3.11) |
| After pinning the copy still played from the Drive stream | `maybeLoadPlayer` loads the source once per meeting, pin did not reload it | `reloadPlayerSource()` after a successful pin/unpin, keeping the position and playback state (1.3.11) |
| Under the „Podsumowanie" tab the state „Brak transkryptu" appeared | one shared `EmptyBlock` for both tabs | „Brak podsumowania" + a sentence that it is built from the transcript (1.3.12) |

### Scenarios

- **A03 — passed again.** Session 25 s (11:45:51 → 11:46:16), recovered 21.2 s (1060 frames), loss 3.8 s ≤ 5 s.
- **A06 — core passed.** Pin without network: refusal with a visible banner and an OK button. Pin with network: „Odsłuch z urządzenia". After an app restart with airplane mode, playback works from the local file (00:09 / 00:23). Unpin requires network and stopped playback — by design; unpin with network restores „Odsłuch z Dysku".
- **A12 — partially.** Tab order on both devices: **Summary → Transcript → PDF note**. The no-TXT and no-PDF states are separate. Quotes and the summary require a transcript — there was no recording with a TXT in this session, so the "3–5 quotes" part is still unmeasured.
- **A13 — partially.** Search by topic works (the „Temat" tab, the phrase „Ren" → the meeting „Rename"), also without a TXT. Content search requires a transcript — without a TXT it returns „Brak wyników" with a hint and „Wyczyść filtr". Diacritics normalization (`TextNormalizer.searchForm`) is covered by a unit test; date range boundaries — to be checked on data with a TXT.
- **A15 — partially.** All clickable elements ≥ 48 dp: Motorola 21/21, BOOX 23/23 (at 400 and 300 dpi). In grayscale the active tab remains recognizable (fill + marker), but **the status labels differ only in text** — color disappears, so color can never be the only carrier. Finding: the floating „Nagraj" button covers the last list entry (a truncated „Wznó…" is visible); the list has `bottom = 96.dp`, so the last element can be scrolled to, but it rests under the button.
- **A16 — partially.** Over-the-top installation 1.3.8 → 1.3.11 on the BOOX kept the library and the title „Rename"; on the Motorola the pinned copy (chip „Pobrano offline") survived 1.3.10 → 1.3.11. The playback tab and a file waiting in the queue — to be repeated in one run.

### Environment

- BOOX Note Air5 C lost the USB connection during a 48 MB transfer (`device offline` after ~3 s), despite `svc power stayon true` and a tablet restart. The symptom went away after moving the cable: Windows did not see the device at all (`Get-PnpDevice` showed only the Motorola ADB interface), so it was the physical side, not ADB.
- Versions in the session: 1.3.8/28 → 1.3.9/29 → 1.3.10/30 → 1.3.11/31 → **1.3.12/32** (SHA-256 `c4cfe96b24ae608b…`). Unit tests pass on every build.

### Added after 1.3.12

- **A01 — passed.** Microphone refusal: system dialog → refusal → the app dialog „Bez mikrofonu nie nagrasz spotkania" with the buttons **Otwórz ustawienia** (opens the `pl.teczar.szuflada` page in Android Settings — confirmed `mResumedActivity … InstalledAppDetails`) and **Zamknij**. No recording state is created, the counter does not start. After granting the permission, recording starts normally (1.3.14).
- **Meeting title — unified.** The card showed „Bez tematu" when there was no manual topic in the database, even though the list and the export showed „Rename" from the file name. Added `NameBuilder.displayTitle(topic, baseName)` and used it in the card header, in the library item title and in the summary. Unit tests: `DisplayTitleTest` (4 cases: manual topic, topic from the name, blank topic, no suffix).
- **The harvester on the computer — works.** `desktop/watch_transcribe.py`: scans `G:\My Drive\Szuflada Test`, for each `.m4a` without a current `.txt` it runs `whisper_transcribe.py` (model `mobiuslabsgmbh/faster-whisper-large-v3-turbo`, CPU int8), saves the TXT next to the recording, logs to `watcher.log`. It does not delete or overwrite recordings; it skips files <1 KB and freshly modified ones (45 s grace).
  - First runs: 3 recordings from 29.11 at 24–31 s each; the model loads in ~13 s, transcription of a 23-s recording ~13 s.
  - The app **attaches the new TXT by itself** when entering the meeting (`autoLinkTxt`) — verified: after `… — Rename.txt` appeared, the card showed „Wybrane fragmenty" with a quote and a 00:00 marker, and the library changed the chip from „Brak TXT" to „Transkrypt". Without any clicking in the app.
  - In progress: transcription of a 60-minute recording (29 MB) — a long-meeting test on the computer side.
- **A13 — confirmed in the UI.** Content search works: the phrase „klucz" hits the meeting „Rename" (chip „Transkrypt"), a phrase without diacritics „swiskach" hits „…na świskach…" — `TextNormalizer` normalization works also in the search from the list.

### A02, A08, A09 — evidence

- **A02 — passed in the missing element.** A 25 s recording, Stop clicked **from the notification** (not from the app): the notification disappeared (`dumpsys notification` without entry 4101), the topic dialog appeared, the file „2026-12-08_13-18_13-18", in the library the entry **00:26**, state „Odsłuch z Dysku" (the upload made it). Nine earlier recordings confirmed the Stop and Add topic actions in the notification content.
- **A08 — passed on the computer side.** `2026-12-07_19-44_19-45 — Rename.txt`: UTF-8 **without BOM** (first bytes `5b 30 30 3a`), base name identical to the recording, markers `[00:00:00.000]` and `[00:00:19.000]` within the 23-second audio, text with Polish characters. Note: the topic with diacritics typed from the phone keyboard — to be repeated manually, because `adb input text` does not send Polish letters.
- **A09 — partially.** The dialog „Dołącz transkrypt z Dysku" has the header **„Ostatnie na Dysku · tylko .txt · od ostatnio otwartych"**, i.e. it filters by the final extension and sorts by opening time. No files gives a separate state with „Szukaj w folderze dnia"; searching in the day folder requires an **unambiguous** base-name match and, when there is none, says „Nie znaleziono jednoznacznego pliku TXT w folderze dnia". The `.TXT`, `.txt.gif`, two TXT with the same name cases — to be done on prepared files.

### A11 — PDF from BOOX Notes (1.3.15–1.3.16) and an open bug

Run confirmed: sharing a PDF from Notes → „Szuflada spotkań" → the window **„Przypisz notatkę PDF"** with a list of meetings → selecting a row moves the PDF to the day folder → a suggestion appears **„Temat z notatki PDF"** („Teraz: …", „Propozycja: …") with the actions **Edytuj temat / Pomiń / Użyj nazwy PDF** → accepting changes the meeting topic. The PDF name stays its own („deck and tomorrow call.pdf") — per the criterion about keeping the attachments' own names.

Two ergonomics bugs fixed after the user's report („nie umiem tego użyć"):
- **The list rows looked like plain text** — without a frame, background and arrow, so on e-ink it was not visible that they are clickable. Now each row is a card with a frame, background, time (`HH:mm–HH:mm`), duration and the caption **„Przypisz ›"**; the header asks directly „Do którego spotkania należy ta notatka?", and „Pomiń" was changed to **„Nie przypisuj"**.
- **Order of suggestions** — the candidates are sorted by closeness in time to now, so a note from today's meeting lands at the top of the list.

**Fixed after that report (1.3.23):**
- The window „Temat z notatki PDF" read the proposal from a transient state, and „Użyj nazwy PDF" from a different field — when the states diverged the function ended silently: the topic stayed „Bez tematu", and the window came back on every opening. Now the proposal is passed straight from the window, and a save error is shown as a message, not lost.
- Verification after the fix: „Użyj nazwy PDF" sets the topic **„deck and tomorrow call"**, the card header changes, and the **„Notatka PDF"** tab renders the pages (`Strona 1 notatki PDF`, touching the file opens the view in the app).

**Fixed in 1.3.24:** the „Użyj nazwy PDF" path saved the topic only locally — it did not call `applyTopic` or rebuild the summary, so Drive and the second device stayed with the old name. Now it does exactly what a manual topic change does.

**Propagation verification:** a topic change on the Motorola changed the file name on Drive (`… — SSyncTestdeck and tomorrow call.m4a`) and **the BOOX showed the new topic after a refresh** — so the synchronization channel works, only the call in that one path was missing.

**Earlier observation (no longer valid):** a topic change made on the Motorola **did not reach the BOOX** after a refresh — the tablet still shows „Bez tematu" for the same meeting (13:18). It is the same family as A07: state (topic/position) saved locally is not visible on the second device after `Odśwież`, even though the files are shared. To be investigated in the upload of the state document (appDataFolder) and at the moment the second device downloads it.

### A05 — retry after an error

The 11:45 recording had the state „oczekuje na wysłanie" despite having the network. The card showed the button **„Ponów wysyłkę"**; after clicking, the message **„Wysyłka została zlecona ponownie."** and the state changed to **„Odsłuch z Dysku"** — the file reached Drive. The queue does not resume such operations by itself (they require an explicit retry), which is by design, but it is worth considering an automatic retry after the network returns.

### Long recording and transcription on the computer (A14/A12)

- A **60-minute** recording (`2026-11-30_09-31_10-31.m4a`, 29 MB) processed by the watcher: **2424 s (40 min 24 s)**, i.e. about **0.67× real time** on CPU with `int8` and the `large-v3-turbo` model.
- Result: `2026-11-30_09-31_10-31.txt` — 229 lines, markers from `[00:00:00.000]` to `[00:59:15.780]`, i.e. the whole recording is covered, not just the beginning.
- After a refresh the app **attached this TXT by itself**: the card „30 listopada 2026 · 09:31–10:31" has the time **1:00:56**, and the „Transkrypt" tab shows the content („Jeszcze mieliśmy spotkanie tutaj wewnętrznie, gdzie…").
- Conclusion: the computer handles a 60-minute meeting without the phone's involvement; the phone does not have to compute anything.

### A07 — playback position between devices (still not passed)

Run: the Motorola plays, seeks to `00:12`, pauses at **`00:21`**. After a refresh on the BOOX the same meeting shows **`00:00`** — without a position selection dialog, i.e. the second device did not see the newer proposal at all.

Fixed along the way (1.3.25): leaving the playback card saved the position even when it was **zero** — opening the meeting on the BOOX erased the progress from the Motorola. Now zero is not saved ("playback not started" ≠ "go back to the beginning"). That was a real trap, but it does not explain everything: after the fix the position from the Motorola still does not arrive.

What else is known:
- The upload is queued at pause (`savePositionNow` → `enqueuePlaybackSync` + `syncNow`), and merging on the receiving side exists (`AppDataStore` merges fields and on a difference writes `conflictJson`, which should give the „Dwie pozycje" dialog).
- The topic propagates correctly (verified: a change on the Motorola → new name on Drive → new topic on the BOOX), so the state channel works — the problem concerns specifically the playback position or the moment the second device downloads the state.
- To be investigated: whether `SYNC_PLAYBACK` actually leaves the Motorola queue (the queue has no logs) and whether the BOOX downloads the state document after `Odśwież`, or only at app start.

### Other observations from this run

- The decision about the „Temat z notatki PDF" suggestion (`USED`/`SKIPPED`) **does not synchronize** — the BOOX shows the same window again, even though it was closed on the Motorola. It requires an entry of the decision in the state document.

### A07 — cause narrowed (1.3.27, build with logs)

After adding logs to the state download it turned out that **no device sees a single state document on Drive**: `state.pull docs=0` on both the Motorola and the BOOX (`appDataFolder`, prefix `szuflada-meeting-`).

Conclusion: the playback position and the summary/PDF decisions do not leave the device at all — there is nothing to download. The state document is created only in `publishSnapshot`, and that is called from the `SYNC_PLAYBACK` operation in the queue. Since the documents are missing, either the operation is not processed, or `createDocument` ends with an error (e.g. no `appdata` scope in the token).

To be checked in the next step: the result log of `publishSnapshot` and the stage of the operation in the queue. That is the only missing element for A07 to move — the synchronization of file names and topics itself works, because it goes through ordinary files.

Note: version 1.3.27 contains additional diagnostic entries (`state.pull`) in `files/diag/rec.log`; it does not change the app's behaviour.

### A07 — main cause found and fixed (1.3.29)

**Bug:** the list of state documents asked Drive about the `drive` space, and the documents lie in `appDataFolder`. The query `'appDataFolder' in parents` without `spaces=appDataFolder` **always returned zero**, so no device ever downloaded the state — playback positions, PDF decisions, nothing.

Evidence before the fix: `state.pull docs=0` on both devices, even though `publishSnapshot` returned `Conflict`, i.e. the documents **existed**.

After the fix (`DriveClient.listAll(spaces=...)` + `AppDataStore.listMeetingDocuments` with `spaces="appDataFolder"`): **`state.pull docs=32 applied=12 skipped=9 unknown=11 failed=0`** on the BOOX.

**What remains with A07:** in those 32 documents the playback position is **0** (`state.pb local=null remote=0`), because on a conflict `publishSnapshot` returns `Conflict` and **does not save the new position** — the conflict stays only locally. Effect: the BOOX still shows 00:00 for the 13:18 meeting. To do: resolving the conflict on the sending side (either save the position despite the conflict, or show the choice on the device that sends). `unknown=11` are meeting documents the BOOX does not have locally — the same identity story as with A11.

### A07 — next steps (1.3.30–1.3.32)

After the `spaces=appDataFolder` fix it turned out that the state documents **exist and are downloaded** (`docs=32`), but the upload ended with `Conflict` and saved nothing. Three causes, in order:

1. **A missing reference point at the first publication** was treated as a conflict of both sides — fixed: with no `base` the newer write wins (`updatedAtMs`).
2. **The conflict concerned the topic, not the position**: a document saved before the topic was set has `topic = null`, and the device had `USER`. So every topic assignment blocked the save of the whole document, together with the position. Fixed: **an empty topic is no opinion** — it does not conflict and does not win against a set one.
3. After those two fixes the upload from the Motorola returns **`Published`** (confirmed: `state.push … result=Published`) and the document contains the position (`00:17`).

**What remains:** the BOOX after a refresh still shows `00:00` — its `state.pull` reports `applied=0 skipped=21`, i.e. it considers that it already has this version of the document. We need to check whether the Motorola did not create **a second document with the same name** (the registry points to a different `fileId`) and whether `version`/`etag` really change after a write. That is the last step of A07.

### A07 — status at 1.3.34 (end of the block)

- Upload from the Motorola: **`state.push result=Published`**, the document contains the position (00:17).
- The BOOX downloads the list (`docs=28` after filtering duplicates), but **skips this meeting's document**: `state.skip ver=2 etag=-`. So the `version` comparison does not see a change, and `etag` in the file list is empty (it is not downloaded in `FILE_FIELDS`).
- Effect: the BOOX still shows `00:00`. The last step is **detecting changes by `modifiedTime`/`md5` or downloading `etag` in the list query** — then `skip` will stop blocking a newer state.
- Note: `etag` is also used on write (`writeDocument(existing, …, existing.etag)`); if it is `null`, the write goes without a condition — worth checking in the same fix.

That is the shortest path to closing A07: a change of one condition + a field in the query, then the repeat: pause on the Motorola → refresh on the BOOX → position consistent (±2 s).

### A07 — balance after 1.3.35

The progress is real, but the scenario still does not pass:

- `spaces=appDataFolder` — fixed; the BOOX sees the documents (**28** after filtering name duplicates).
- The "empty topic vs set" conflict — fixed; the Motorola sends the state as **`Published`** (previously always `Conflict` and saved nothing).
- The "version matches, skip" block — removed; the BOOX after a refresh has **`applied=18 skipped=0`** (previously `applied=0 skipped=21`).

What still does not work: **the documents still have position 0** (`state.pb remote=0`), even though the Motorola published 00:17. Most likely: with duplicates of the same name the older copy is chosen (or the Motorola's write lands in a different copy than the one the BOOX reads). Next step: establish the document identity by `fileId` from the registry and **delete/merge duplicates with the same name** on publication, not just pick the "highest version" on read.

This is no longer a UI or contract problem — it is tidying up the state documents on Drive.

### A07 — 1.3.36: duplicates stopped, the read still does not hit

- `findDocument` looked by name in the `drive` space (without `spaces=appDataFolder`), so **it did not see the existing document and created a new copy on every write** — hence 32 documents for ~21 meetings. Fixed; new writes land in one copy (selection by `modifiedTime`, then `version`, because `version` is a string, not a number).
- After uploading: the Motorola publishes `Published` (position 00:24), the BOOX downloads `docs=28 applied=18 skipped=0`, but **the card still shows 00:00**.
- What remains to be explained: the document read by the BOOX has position 0 or lands in `unknown=10`. Next step: log the `meetingId` from the document name next to `state.pb` and compare it with `unknown`, and then **delete the existing duplicates** (new writes no longer duplicate, but the old copies remained and one of them is being read).
- Important: `version` in Drive is a string — any numeric comparisons here must be done on `modifiedTime`.

## A07 — PASSED (1.3.43)

The playback position goes both ways. Measured on the devices:

- Motorola pause `00:23` → BOOX after a refresh **`00:22`** (`Wznów od 00:22`).
- BOOX pause `00:13` → Motorola after a refresh **`00:13`** (`Wznów od 00:13`).
- Motorola pause `00:14` → BOOX **`00:13`**. Difference ≤1 s, so within tolerance.

### What was broken (four independent bugs, all in state synchronization)

1. **The query for state documents without `spaces=appDataFolder`.** The files lie in `appDataFolder`, and `files.list` searches `drive` by default — the result was always empty, so **no device ever downloaded state**.
2. **Writing the content via `files.update` with JSON.** That call changes **metadata**, not content. Every "successful" publication left the document unchanged — the version number stood still. The content goes through `upload/drive/v3/files/{id}?uploadType=media`.
3. **An empty topic (`topic = null`) treated as a second version of the name.** A document created before the topic was set conflicted with every later write and blocked the whole state, together with the position.
4. **Opening the card alone raised the position timestamp.** The local write became "newer" than the other device, so someone else's position never won. In addition a stale conflict entry blocked the import (`applyState` skipped the update).

### A rule for the future

The playback position is not content — **the newer write wins** (`updatedAtMs`), without a "choose a position" window. The window on two devices only blocked synchronization, because the reference point was often out of date and the dispute came back on every opening.

### Known limitations

- **Old duplicates** of state documents from today's tests remain on Drive (the same names, different `fileId`); the read takes the newest, but it is worth cleaning them up.
- `unknown=10` are meeting documents that the given device does not have locally — normal with two devices with different histories.

### A14 — an 81-minute recording processed (closes the "90 minutes" gap)

`2026-12-02_17-50_19-12.m4a` — **81 minutes**, 38 MB, transcription **4639 s (77 min)**, i.e. 0.95× real time. The TXT covers everything up to `[01:21:19.160]`. The earlier measurement of a 60-minute recording gave 0.67×, so longer files go somewhat slower, but still below real time. Conclusion: 90 minutes is within reach of a single run.

### Watcher — resilience fix

A run crashed on a `FileNotFoundError` for a file that Drive for Desktop had managed to rename during listing (`… — Rename.m4a`). `needs_transcript` now catches `FileNotFoundError`/`OSError` and skips such a file — a rename during a run does not stop the queue. The watcher was resumed and keeps working (12 recordings without a TXT in the queue).

## A10 — TXT assignment (code ready, 2026-12-09)

Scope: a TXT pointed to on Drive **or** shared from another app lands on the
**„Przypisz transkrypt"** screen: file card, three name modes, meeting list from the newest
and a confirmation (with an existing transcript — a question about replacement).

- **Same as recording** — the name is computed from the current topic (`DriveNames.baseNameFor`),
  so a topic change also changes the file name; `nameMode = INHERIT`.
- **Custom name** — validation: non-empty, no `\ / : * ? " < > |` characters, no trailing
  dot, up to 255 bytes; the `.txt` extension is appended when missing.
- **Keep current** — the file name unchanged (`nameMode = CURRENT`).

Execution: `MOVE_FILE` (`queue.enqueueMove`) — the same ID, `addParents` = the day folder,
`removeParents` = the old folders. A repeat after an interruption is safe: the queue
first checks "folder + name already match", so it does not create a second parent
or a duplicate. A file from outside Drive (Share) has no ID, so it is uploaded as a new one
(`UPLOAD_TXT`, a fresh ID) — the screen says so explicitly.

Missing permissions are explicit: `capabilities/canEdit = false`, a read-only folder,
a file in the trash, no library and a competing assignment (the same file at another
meeting) give an error card in Polish. Success shows **only** after `DONE`
and a confirmed record in the database; the `PENDING` state says „zlecenie czeka w kolejce".

Unit tests: **22/22** (`TxtAssignRulesTest`), 184/184 in total.

### How to check on the device

1. On Drive, in a folder **outside** the library, put `notatka.txt` with Polish text.
2. In the app: library → the „Przypisz transkrypt TXT z Dysku" icon (the third in the bar).
3. Point to the file → select a meeting → **Same as recording** → „Przypisz do spotkania".
   Expected: the banner „Transkrypt „… — <temat>.txt" przypisany do spotkania „…"",
   and on Drive the same `fileId` with one parent (the day folder) and the new name.
4. Repeat for **Custom name** (e.g. „Rozmowa o budżecie") and **Keep current**.
5. A read-only file → the card „Brak uprawnień do pliku" and the sentence „Nic nie zostało zmienione".
6. The same TXT pointed to another meeting → „Ten plik jest już przypisany".
7. Cut the network after confirmation → a message about the queue (without "saved"); after the network returns
   the file has one name and one parent.

## Outside the scope of this release (deliberate deviations)

| Topic | Decision | Reason |
|---|---|---|
| macOS (launcher + Quick Action) | **future**, not now | The scripts exist in `desktop/macos/` and have only their syntax checked (`bash -n`), never run on a Mac. The requirement "Windows and macOS" comes from `BRIEF.md` (line 64); for this release Windows applies. |
| R8 / `isShrinkResources` / compacting | **after the feature acceptance** | This is the only change that invalidates the evidence from A01–A16: minification touches reflection (WorkManager Workers, Media3 session/service, Room), so after enabling it the whole acceptance on the BOOX and Motorola would have to be repeated. A 51 MB APK installed "from a file" is not a problem, and the risk of silent bugs in the release is real. |

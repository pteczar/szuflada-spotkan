# Test cases — Szuflada spotkań

Working document of the final campaign. Each case has an ID, a link to the requirement
(F01–F13) and the acceptance scenario (A01–A16 from `ACCEPTANCE-E2E.md`), a step, an expected result
and a place for evidence. We enter the result only in the final campaign — before that we
do not run tests or installations (AGENTS.md, ACCEPTANCE-E2E.md).

## 1. Automated tests (JVM, `./gradlew testReleaseUnitTest`)

| ID | Scope | Expectation |
|---|---|---|
| U01 | Parser: `[HH:MM:SS.mmm]` | Time in ms, text without the marker, order preserved |
| U02 | Parser: `[start --> koniec]` | startMs and endMs from the range |
| U03 | Parser: `[MM:SS]`, `[HH:MM:SS]` | Correct ms, no exceptions |
| U04 | Parser: BOM + CRLF | No artefacts in the text |
| U05 | Parser: invalid marker / outside the audio | `startMs = null`, text preserved |
| U06 | Names: topic with Polish characters and a space | Base unchanged, separator „ — " |
| U07 | Names: midnight | End date in the name |
| U08 | Names: characters `\\ / : * ? \" < > |` | Replaced with `-`, no trailing dot |
| U09 | Names: collision | `_ss`, then `_2`, without overwriting |
| U10 | Quotes: 3–5, chronologically, without duplicates | Met for a long TXT |
| U11 | Quotes: short TXT | Fewer quotes, minimum 1 |
| U12 | Quotes: marker outside the audio | Quote without a jump action |
| U13 | Search: „zrodlo" ↔ „źródło" | Hit |
| U14 | Date range inclusive | Range edges match |
| U15 | Auto-linking: identical base, different extension | Unambiguous pair |
| U16 | Auto-linking: two pairs/duplicate | No automatic selection |
| U17 | Summary: name and content | `<baza>.podsumowanie.md`, topic, dates, quotes |
| U18 | Room migration 1 → 1 (database with data) | No data loss |

## 2. Device tests (final campaign, both units)

| ID | F | Step | Expected result |
|---|---|---|---|
| D01 | F01 | Refuse the microphone, then grant it | A clear reason, return to settings, recording works after consent |
| D02 | F01 | Record without an account and network | Local file, queue „oczekuje na wysłanie" |
| D03 | F02 | Record 5 min, go to Notes, turn off the screen, come back | The same session, counter, Stop in the app and in the notification |
| D04 | F02 | Tap Record twice | One recording, no second session |
| D05 | F02 | Take the microphone with another app | Error state, no silent recording |
| D06 | F03 | Stop, close the topic question | The question returns on return, saving and upload continue |
| D07 | F03 | Stop from the notification + Add topic | The question visible after returning |
| D08 | F04 | Two recordings the same day, similar topics | Two items, unique names, one date folder |
| D09 | F04 | Topic with `\\ / : * ? \" < > |` | Names safe for Windows/macOS |
| D10 | F05 | Stop without network, restart, connection | One send, one ID, SHA-256 verification |
| D11 | F05 | Interrupt the upload halfway | Resume from the offset, no duplicate |
| D12 | F06 | Playback from Drive, seek, rewind | Position consistent, saved after pause |
| D13 | F06 | Resume on the second device after synchronization | Difference ≤ 2 s |
| D14 | F07 | Transcription of the M4A with local Whisper | TXT UTF-8, `[HH:MM:SS.mmm]`, the same base |
| D15 | F07 | Interrupt the export halfway | No partial TXT, the previous result preserved |
| D16 | F08 | Add a TXT from the computer with an identical name | Auto-linking without a dialog |
| D17 | F08 | Add a TXT with a different name | Suggestion with a reason, Link/Skip |
| D18 | F09 | Point to a TXT from another folder, Move and link | The same ID, a new parent, one copy |
| D19 | F10 | Share a PDF from BOOX Notes | PDF in the card, pages legible |
| D20 | F10 | PDF with a name next to the audio | Topic proposal, remembered Skip |
| D21 | F11 | Open a card without TXT / with an empty TXT | Separate messages, Add transcript/PDF actions |
| D22 | F11 | Card with TXT | 3–5 quotes, clicking the time plays the fragment |
| D23 | F11 | Topic change | One update of `.podsumowanie.md`, consistent names |
| D24 | F12 | Search „zrodlo", then by date | The hit opens the segment, the date filter works |
| D25 | F13 | Rename the file on Drive from the computer | A refresh shows the change, no duplicate |
| D26 | F13 | Topic conflict on two devices | User choice, both proposals preserved |
| D27 | F13 | Delete the file on Drive | „brak na Dysku" state, recovery from a copy |
| D28 | F05 | Keep offline during an upload | Copy pinned, offline playback after a restart |
| D29 | F05 | Delete the downloaded copy on the phone | The file stays on Drive and on the tablet |
| D30 | F02 | 90 min in parallel on both devices | All control utterances audible, length difference ≤ 2 s |

## 3. Computer tests (Windows performed; macOS prepared)

| ID | System | Step | Expected result |
|---|---|---|---|
| W01 | Windows | „Transkrybuj nagranie" from Explorer on an M4A from Drive | TXT next to the M4A, correct times |
| W02 | Windows | Path with `—`, Polish characters and spaces | Works without modifying the path |
| W03 | Windows | A file that is a Drive placeholder | Clear message, no TXT |
| M01 | macOS | „Transkrybuj nagranie" from Finder (Quick Action) | TXT next to the M4A |
| M02 | macOS | No model | Clear message, no TXT |

## 4. Evidence

For each case we record: the APK version (`versionCode`/`versionName`), the device model
and system, the timestamp, the result (passed/failed/blocked/not executed), the observation
and the evidence (screenshot, log, checksum, description of the listening). Without content of
private meetings, tokens and account identifiers.

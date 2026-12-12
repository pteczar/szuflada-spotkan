# Further E2E plan — Szuflada spotkań

Base status: **1.3.69 / 89** (SHA `8ddf672cc729555e`) on the Motorola `ZY22FD4CSR` and the BOOX `e5775c75`.
Plan date: 2026-12-08, written down after the session in which T2 was closed and the queue was fixed (`LIMIT 20`).

## What is already confirmed on the devices

| Scenario | Evidence |
|---|---|
| T1 — recording, transcript, pause and resume on the second device | "Wznów od 00:35" on the BOOX |
| T2 — name conflict with a human choice | banner "Ta nazwa jest inna na drugim urządzeniu / Tam: …", `state.push result=Conflict`, after the choice `Published` |
| T3 — topic given after stop reaches the file name | `… — NazwaTest.m4a`, `… — SqlPrio.m4a` |
| T5 — search in the transcript content | the filter narrows the library, the card shows `00:00 — Dziękuję.` |
| A07 — listening position between devices | 00:23 → 00:22, 00:13 → 00:13, 00:14 → 00:13 |
| Rename reaches Drive | `topic.exec plan=2` + new file names on Drive |

## Block A — Data hygiene (without it every test lies)

Why first: a single recording has **two sets of files** on Drive under different base names
(`2026-12-08_16-42_16-42 — Baza.*` and `…16-42_16-43 — SqlPrio.*`). The import reads the topic from the file name, so
the card flickers, and every sync scenario gives a different result in two consecutive runs.

1. **Count the copies per `mid`** — in `diag/rec.log` the `refresh.mid` lines; print `mid → number of files` for
   the whole folder. Criterion: for every `mid` it is known how many audio files there are (`UPLOAD_AUDIO` in the queue).
2. **`applyTopic` also renames orphans** — files with the same `appProperties.mid`, but not present
   in the database. Note: the first attempt (folder listing inside `applyTopic`) was withdrawn, because the names
   stopped arriving; return to this **after** the queue fix and with a test: `topic.exec` → names on Drive.
   If `appProperties.mid` is empty on old files — match by the prefix
   `<date>_<time>_<time>` within the day folder, not by the whole name.
3. **One audio per meeting** — before `reserveFileId` check whether the meeting already has an AUDIO file
   with that `mid`; if so, do not create a second one.
4. **Cleaning** — the older copy to the trash (`trashFile`), never permanently. Criterion: after refreshing both
   devices the library shows **one** name per meeting and `refresh.mid` gives one AUDIO file each.

Estimate: 1 session (code + 1 run on two devices).

## Block B — Upload queue

1. **Get down from 20 pending `UPLOAD_SUMMARY`** — look at `queue.run due=N types=…`; if the summaries
   come back in a loop, it is not a backlog but a loop: check the operation's `lastError` and `stage`.
2. **Limit of summary copies** — one summary per meeting per version; merge the excess.
3. Criterion: `queue.run` shows `due=0` once stabilised, and a rename goes in the same batch
   (`topic.exec` without waiting).

Estimate: half a session.

## Block C — T2 repeat on clean data (closing)

Rule from the previous session: **convergence first, then the test**. Both lists must show the same name,
otherwise the test has not started.

1. Convergence: refresh both devices, compare the lists, in case of a difference resolve it with the banner.
2. The **"Zostaw moją"** variant — so far only "Użyj tamtej" was checked. Criterion: the name stays local,
   `Published`, the other side gets a banner or accepts the newer name.
3. The **older change does not win** variant — the BOOX changes the name, waits, the Motorola changes later and publishes;
   the BOOX after returning is to accept the newer one (no banner, with the message "Było: …"). This tests the 2 s rule.
4. The **draw** variant — changes in the same second (or the clock set back on the BOOX): a choice must appear,
   not a silent choice of one side.
5. Final criterion: both lists the same name, no banners, files on Drive under the same base name.

Estimate: 1 session.

## Block D — T6: long recording on the device

1. A **10 minute** recording on the Motorola (without network), stop, topic.
2. Check: file in `spots/`, no `finalize` without `persist`, size/8 = duration ±2 s.
3. Turn on the network → upload → transcription by the watcher → attaching the TXT.
4. BOOX: position and "Wznów od …" consistent with the phone.
5. The 81-minute recording has already been measured on the desktop (0.95× realtime), so do not repeat it — what matters
   is the path device → Drive → watcher.

Estimate: 1 session (the recording runs in the background).

## Block E — Backlog from acceptance

| Item | What to check | Criterion |
|---|---|---|
| A10 | screen without transcript and without summary | two different messages, not one shared one |
| A12/A13 | highlighting of a hit in a long transcript | the hit visible after jumping from search |
| A11 | PDF from BOOX Notes attached by `mid`, not by name | file visible on both devices |
| A15 | contrast `PrimaryAction` disabled (1.89:1) | ≥3:1 after the fix |
| unpin offline | the message names the download, not a general upload | "…kopię offline pobierzesz dopiero przy sieci" |

Estimate: 1 session for the whole thing.

## Block F — Regressions after the recent changes

One cycle on both devices, after Blocks A–C:

1. 60 s recording → stop → topic → file on Drive with the new name.
2. Rename → `topic.exec` + name on Drive + the other side after a refresh.
3. Delete → the card disappears, the file is in the trash, it does not come back after a refresh.
4. Kill during recording (`am force-stop`) → recovery, `stop.recover`.
5. Stop from the notification (the owner's hand).
6. `pin`/`unpin` → `pin.ok` / `unpin.ok`, `AudioState` changes on the card.

## Owner decisions (2026-12-08)

1. **Duplicates — always ask.** No automatic trash at all. Block A changes from "cleaning" to
   **a question in the application**: when there are two audio files for one `mid`, the card shows "To nagranie jest na
   Dysku dwa razy" with a list of copies (name, date, size) and the buttons "Zostaw tę / Przenieś tamtą do kosza".
   Nothing is touched until a human decides — even if the copy is an obvious duplicate.
2. **Pending summaries** — the owner did not know what that meant (explanation in the chat). To be settled
   after showing what is sitting in the queue; for now **do not delete**.
3. **Order irrelevant** — it stays A → B → C, because that gives the fewest contradictory results.
4. **OAuth publication — at the end**, as a configuration change; during the blocks we stay on "Testing"
   and watch for `invalid_grant` in `diag/oauth.log`.

## Order of execution

```
Block A (hygiene)  →  Block B (queue)  →  Block C (T2 closing)  →  Block F (regressions)
                                                  ↘  Block D (T6)  →  Block E (acceptance backlog)
```

A and B must come before C — otherwise T2 will again give contradictory results on duplicated files.

## Before we start

- Turn on the transcription watcher (`desktop/watch_transcribe.py --interval 60`) — it is not running now.
- Connect both devices by cable; check `adb devices` and the version of each (`dumpsys package … versionName`).
- Check `diag/oauth.log` on both: no `invalid_grant`.

## Block B — DONE (1.3.70 / 90, SHA `4529a603262dfbd9`)

The cause of the request multiplication: deduplication in `enqueue()` skipped `FAILED` entries, so failed requests
were not "seen" and every refresh added a new row next to the old one.

Fixes:
1. deduplication counts every entry except `DONE` (including `FAILED`),
2. `pruneDuplicateSummaries()` on every batch: one summary request per meeting, the rest are closed
   as `DONE` — it sends nothing and deletes nothing from Drive.

Evidence from the devices: Motorola `queue.prune removed=17`, then `removed=5`, `queue.run due` 20 → 9;
BOOX `removed=7`, `removed=3`, `due` 4 → 3. The queue does not grow, rename goes in immediately.

Remainder, not blocking: every refresh still creates one new summary request per meeting
and it is merged immediately. The target is to send only when the summary content has actually changed.

## Block A — built (1.3.71 / 91, SHA `e9e4683e42d0c2a4`)

In line with the "always ask" decision there is no automatic trash at all:

- `data/AudioCopies.kt` — the list of copies of one recording (file, size, date) in separate preferences,
  without a database schema change; `dismiss()` hides the question only for the same set of copies,
- `LibraryScanner.refreshMeeting` — on every card refresh it records audio copies with the same `mid`,
- `DriveRepository.trashAudioCopy` — trash **only** from a click on "Do kosza",
- meeting card: banner "To nagranie jest na Dysku dwa razy", a row per copy (name, MB, date),
  "Do kosza" buttons next to each and "Zostaw obie" at the end.

**Not tested on the device:** after a successful rename (`…16-42_16-43 — SqlPrio.m4a`) for
`mid=fe35fcfd` there is **one** audio on Drive, so the banner has nothing to show. `refresh.mid` confirms
one AUDIO file with that `mid`; the other entry is the orphan `…16-42_16-42 — Baza.txt` without a `mid` (not audio,
so outside this block). It will be checked on the first real duplicate — or by re-uploading the same
recording from the second device.

Conclusion to remember: the "two copies" seen earlier on the Motorola were probably the same file under
the old and the new name (Drive cache), not two files — after the rename there was one.

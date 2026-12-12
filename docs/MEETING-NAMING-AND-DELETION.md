# Meetings: renaming and deletion (must, 30.11)

Not implemented. Findings and questions, so that we can go straight into the code tomorrow.

## What is already in the code
- `DriveClient.rename(id, name)` and `DriveClient.trashFile(id)` — ready Drive operations.
- `meetingDao.delete(id)` — just deleting the row, without a cascade and without files.
- `NameBuilder` — the file name is `<data>_<HH-mm>_<HH-mm> — <temat>.m4a`; `.txt`, `.pdf` and `.podsumowanie.md`
  share the same `baseName`. So **the file name = the meeting identity** in the day folder and in the import from Drive.
- No UI at all for renaming or deleting a meeting.

## Part 1: renaming

### Two possible scopes (decision)
- **A. Display title** — only the heading in the library and on the card changes; the files stay.
  Cheap and safe, but the old name still sits on Drive, so the tidiness is illusory.
- **B. Everywhere** (recommendation) — a new `baseName`, renaming of local files (`.m4a`, `.txt`, `.pdf`),
  `files.rename` on Drive for each of them, an update of `meeting_file`, the FTS index and `baseName` in the database.
  More expensive, but it is the only variant that satisfies the "must".

### What must be consistent after the change
1. The new name passes `NameBuilder` validation (topic ≤ 80 characters, no separator in the topic, no `/\\:*?\"<>|` characters).
2. Collision: if such a `baseName` already exists in this day folder, we append `_2`/`_3` — never overwriting.
3. Files already on Drive are changed via `files.update` (rename), not by re-uploading.
4. If the meeting is waiting in the upload queue, the upload operation must get the new name (or be cancelled
   and replaced) — otherwise it will send the file under the old name.
5. Second device: after a refresh it sees the new name, because the identity is `driveFileId`, not the name —
   but the `.txt`/`.pdf` pairing by `baseName` must be updated, otherwise the transcript "detaches".
6. Rename history: one operation in the queue + a log entry, so that it can be reverted.

### Questions
1. Do we change only the title, or the file names too? (recommendation: the files too)
2. Should renaming be possible offline (the queue writes the change later), or does it require the network?
3. Can renaming cover a meeting whose file has disappeared from Drive?

## Part 2: deletion

### Four states that must be distinguished
1. **Delete from this device** — clears local files and the pin, the entry stays, the meeting is still on Drive.
2. **Delete everywhere (including Drive)** — the file on Drive goes to the trash (reversible for 30 days), the entry and local files disappear.
3. **Delete the entry without touching the files** — database cleanup; the file stays on Drive and may come back on import.
4. **The file disappeared from Drive** — show „brak nagrania na Dysku" and propose a decision, do not delete silently.

### Trap: resurrecting
An offline deletion with the file left on Drive → `importFromDrive` on the next refresh
will create the meeting again. A **tombstone** is needed: `deleted_meeting(driveFileId, baseName, deletedAt, reason)`;
import skips these identifiers, and the user has an explicit "restore from Drive". We clear the tombstone when the file
also disappears from Drive, otherwise it grows indefinitely.

### What must be in one operation
- the `meeting` row + `meeting_file` + `segment` + `playback` + `operation` (cancelling uploads) + FTS,
- local files: audio, `.txt`, `.pdf`, `.podsumowanie.md`, the offline pin (`pins/`),
- the remote file: `trashFile` (never permanent deletion), and for the day folder — optional cleanup when empty.

### Questions
1. Default deletion: local or with Drive? (recommendation: local by default, „także z Dysku" separately, with confirmation)
2. An in-app trash (7 days) or hard deletion right away with confirmation?
3. The file disappeared from Drive, and we have a local copy: keep it for listening or clear it together with the entry?
4. Offline pins: delete them together with the meeting or keep them as the last copy?
5. Should a deletion on one device be visible on the other immediately, or as "the file disappeared from Drive"?
6. Should an empty day folder be cleaned automatically (we have `trashIfEmpty` for the library folder)?

## Part 3: identity and synchronization between devices (decision: rename everywhere)

Problem: today the meeting identity is **the file name**. With renaming and two devices
on a shared Drive, this will drift apart. The "log on Drive" alone will not fix it, because Drive has no transactions
or atomic appends — two devices writing the same JSON file will overwrite each other.

### Solution: identity in the file metadata, not in the name
Every app file on Drive gets `appProperties` (private to the app, 30 fields, 124 B per field):
```
appProperties: { "mid": "<uuid spotkania>", "role": "AUDIO|TXT|PDF|NOTES|SUMMARY", "rev": "7" }
```
- `mid` is assigned at recording and **never changes** — it survives renaming, moves,
  a library folder change and app reinstallation.
- The file name becomes a **cosmetic layer**: import binds files by `mid`, not by name.
- Rename = `files.update` (name + `rev+1`) on every meeting file — without a global file to merge.
- Delete everywhere = `trashFile` on the meeting files; other devices see the missing files on refresh.
- Files without `mid` (older ones) get it on the first refresh — a one-time migration, written to the file.

### Local storage (fast, offline)
- `meeting(id = mid, driveFileId, baseName, nameRev, deletedAt?)` — `id` stops being a local UUID
  and becomes `mid`.
- `tombstone(mid, driveFileId, scope: LOCAL|REMOTE, deletedAt)` — a `LOCAL` entry protects against resurrection
  on import; `REMOTE` is only a trace, because the file will not come back from Drive.
- `operation(opId, mid, type, payload, createdAt, attempts)` — a durable queue; order per meeting,
  `opId` gives idempotence after a restart.

### Storage on Drive (shared, but not as the source of truth)
1. **`appProperties` on files** — the source of truth about identity. Resistant to parallel writes, because each
   file is separate; a conflict concerns one meeting, not the whole library.
2. **`appDataFolder/_szuflada/registry.json`** — a hidden app folder (invisible in the Drive UI,
   synchronized between devices of the same account): `schemaVersion`, `libraryRootId`, the device list,
   `lastSync`. A small file, written with `modifiedTime` control and retry; on a conflict the newer one wins,
   and the old one goes to `registry.bak.json`.
3. **`appDataFolder/_szuflada/journal.json`** — a ring of the last ~500 operations
   (`opId, ts, device, action, mid, from, to, result`). This is **not** a synchronization mechanism,
   only a trace for diagnosis: "why did this name change", "who deleted the meeting".
   We merge by `opId` (union), not by overwriting.

### Rules that must be in the code
1. Import: `mid` first, then `driveFileId`, and `baseName` last (only for files without metadata).
2. Rename: one operation covers all meeting files; if any returns 404 → the meeting was deleted
   elsewhere, the operation aborts and marks a conflict, instead of creating a half-changed name.
3. Upload waits for earlier operations of the same `mid` (queue per meeting), otherwise it will send the file
   under the old name after a rename.
4. Offline deletion: a `LOCAL` tombstone + a queue entry; when the network returns — if the file is still on Drive
   and "local only" was chosen, we send nothing; if "everywhere", we send `trashFile`.
5. Name conflict on two devices: the later write wins, both devices read the name from Drive
   on refresh — without an automatic `_2` on the second device (the suffix is given only by the one who renames).
6. `mid` collision during the migration of old files: the first write wins, the second device reads and accepts.

### Cost
This is not "an addition to rename": it changes identity in import, upload and the database. Realistically **+2–3 days**
on top of rename/delete alone. Without it, every "by name" solution will drift apart with two devices.

### Open questions
1. Should `journal.json` be visible to the user (an export for diagnosis), or only internal?
2. On "delete everywhere", should we also delete the TXT/PDF/notes files, or only the audio and keep the transcript?
3. Should the migration of old files (assigning `mid`) run automatically on refresh, or after user consent?

## Deployment order (proposal)
1. Identity: `mid` in `appProperties` + migration of old files + import by `mid`.
2. Data model: tombstone + cascading DAOs + the `RenameMeeting`/`DeleteMeeting` operation in the queue.
2. Local deletion + confirmation + file cleanup (the smallest slice, testable right away).
3. Deletion with Drive (trash) + blocking resurrection on import.
4. Renaming: title, local files, files on Drive, TXT/PDF pairing, queue handling.
5. Tests: offline delete → refresh does not resurrect; rename with a pending upload; rename on one device → the other sees it;
   delete during an upload; empty day folder.

# Renaming and deleting meetings — deployment status (2026-12-07, 1.3.2)

## Renaming — deployed
- **Long-press on a card** in the library → menu: „Zmień nazwę" / „Usuń".
- „Zmień nazwę" → field with the current topic → saving replaces the topic, rebuilds `baseName`,
  recalculates the summary and queues the file rename on Drive (`applyTopic`).
- A name collision on Drive is detected on the operation side (a message instead of overwriting).
- Identity: import binds files by `mid` from `appProperties`; with a known `mid` it refreshes `baseName`
  (log `import.renamed`), so a rename on one device reaches the other on refresh.

Verified on Motorola: the change „Bez tematu" → „Test nazwy" visible in the list.
**Not verified:** renaming files on Drive — requires a connected account (token expired, ISSUES-011).

## Deletion — first version deployed
- Confirmation with the **„Usuń także pliki z Dysku (do kosza)"** option (unchecked by default).
- Deletes: the meeting entry, `meeting_file` files, transcript segments, the playback position,
  queued operations (so they do not send files after deletion), audio from `spots/` and pins from `pins/`.
- **Tombstone** (`tombstone`, database migration 1 → 2): `LOCAL` when the file stays on Drive, `REMOTE` when
  it went to the trash. Import skips `mid`/`baseName` from the tombstone — without that, an offline deletion
  would be resurrected on the next refresh.
- Banner after deletion: „Usunięto spotkanie z tego urządzenia. Pliki na Dysku zostały."

Verified: deletion on Motorola and on BOOX (log `delete.done … alsoDrive=false`), the database migration
passed without data loss, the app starts on both.
**Not verified:** the „także z Dysku" variant (requires network and consent) and that import really does not
resurrect a deleted meeting — the code is there, but there is no evidence from a device.

## Known gaps
- The tombstone grows without a limit — cleanup (e.g. when the file disappears from Drive) to be done.
- No trash in the app: deletion is immediate, the Drive trash (30 days) is the rescue.
- „Usuń także z Dysku" is not greyed out when the meeting has no files on Drive.
- Rename does not check for a local collision before saving — only the Drive operation does.

## Results of the tests on devices (2026-12-07, 1.3.3)

### Works — confirmed
1. **`mid` identity in both directions.** BOOX imported recordings from Motorola with the same
   identifiers (`import.file … mid=8024e99f…`, `mid=c6eba2c6…`), and Motorola updated the names
   on refresh (`import.renamed`). Identity is in `appProperties`, not in the file name.
2. **Upload after reconnecting the account** — the card shows „Odsłuch z Dysku".
3. **Tombstone blocks resurrecting.** A meeting deleted on the BOOX (18:52) did not come back after
   a refresh, even though the file was still on Drive.
4. **„Usuń także z Dysku"** — `delete.done … alsoDrive=true trashed=1`, the file moved to the trash.
5. **Deletion and the database migration** work on both devices, without data loss.

### Bug found and fixed in 1.3.3
The first version of the tombstone saved `baseName` from the record, which for a fresh recording is `null`,
and old files have no `mid` — so the deleted meeting came back on refresh. Now the tombstone
saves the `driveFileId` of the audio file and import blocks by it, and it takes `baseName` from the file name on Drive.

### Deletion on another device — detection (1.3.5)
A file in the Drive trash is no longer seen on refresh, so the scanner marks the entry as absent
(`MeetingFileEntity.absent`), and the list shows **„Nagranie usunięte z Dysku"**; the card does not allow
playback (button disabled, the label says so explicitly) and does not try to download the file. The entry **stays**
— the "mark" decision was chosen instead of automatic deletion, so as not to lose notes and history
on a temporary network outage or permission error.
Verified: a meeting deleted on the BOOX with the „także z Dysku" option got the chip „Nagranie usunięte z Dysku" on Motorola after a refresh, the remaining five entries still „Na Dysku" (no false alarms).

To do next: an „Usuń wpis" button on the card with the missing recording; distinguishing "file
in the trash" from "no permission/network" (now both give the same state when the scan fails).

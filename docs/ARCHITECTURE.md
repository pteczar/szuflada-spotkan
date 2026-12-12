# Architecture

Kotlin 2.1, Jetpack Compose, Room (schema version 3), Media3 ExoPlayer, a custom Google Drive
REST client. Minimum Android 11 (`minSdk 30`), target `targetSdk 35`, compile `compileSdk 36`.
No Hilt, no Dagger: `ServiceLocator` is enough with this number of dependencies.

## Layers

| Package | Role |
|---|---|
| `data/` | Room entities, DAOs, meeting repository, settings, naming and duplicate rules |
| `drive/` | Drive client, upload and verification, library scan, file import, tombstones |
| `playback/` | one shared player (ExoPlayer), Drive ↔ device fallback, position saving |
| `ui/` | screens: library, meeting, settings, entry trash, folder browser, components |
| `desktop/` | outside the app: transcription script and Drive file watcher |

## Data model

`meeting` — meeting: identifier (`mid`, the same on both devices), times, topic, base name on
Drive, `dayFolderId`, `hiddenAt` (entry temporarily hidden when there is no copy at all).

`meeting_file` — meeting files, key `(meetingId, role)`, roles `AUDIO`, `TXT`, `PDF`, `SUMMARY`.
Holds `driveFileId`, `localPath` and `absent` (the file disappeared from Drive).

`tombstone` — deletion trace: `scope = LOCAL` means "deleted only here, files still on Drive",
`scope = REMOTE` means "deleted everywhere". The first type has a screen and restoration, the
second never returns to the list.

Playback state and bookmarks travel to Drive in the `MeetingAppState` file, so the second device
can propose „wznów od 12:34” instead of pretending it knows nothing.

## Recording flow

`RecorderService` writes `files/spots/<mid>.m4a`. After stopping, the entry goes into the
database, and the upload goes through `DriveUploader`: size check, upload with `mid` and `role`
metadata, SHA-256 verification, and only then release of the local file. If the verification
does not match, the file stays on the device and the entry gets an error status — we never
delete the only copy.

## Import from Drive

`LibraryScanner` lists day folders (`YYYY-MM-DD`) and pairs files by base name. It takes
identity from the `mid` metadata in `appProperties`, so the same file on two devices is one
meeting, not two. Files without metadata (older ones) get a local identifier.

After walking the folders, `DriveRepository.importFromDrive()` does a review: a meeting whose
recording is no longer on Drive and which has no local copy gets `hiddenAt`. We do not delete
the entry, because the file can come back from the Drive trash (30 days) together with the title
and the playback position.

## Playback

One `PlaybackController` for the whole app. The card that is currently on screen we mark via
`onScreenVisible()` / `onScreenHidden()`; only it has the right to load the track. Without this
gate, hidden cards took turns reloading the player and the audio cut off after two seconds.

`play` always starts from zero. The „Wznów od 12:34” chip is a separate action that jumps to the
saved position. When the local copy has been released, the card plays from Drive right away and
says so outright, instead of showing an error about the missing file.

## Deletion

Deleting "only here" leaves the files on Drive and a `tombstone` entry with `scope = LOCAL`;
such a meeting can be restored from the „Usunięte z urządzenia” screen. Deleting "everywhere"
sends the files to the Drive trash and records `scope = REMOTE`.

## Places where it is easy to trip up

- `LibraryScanner.pair` assumes the name `data_godzina_godzina — temat`; changing the name format
  breaks transcript matching.
- The card visibility gate (`MeetingViewModel.maybeLoadPlayer`) is mandatory. Without it the
  "audio stops after 2 s" bug comes back.
- The hiding rule works only for days listed without an error. An exception during the scan must
  not look like "the file is not on Drive".
- `dayFolderId` changes when someone points at the library again. Compare the day by name
  (`localStartDate`), not by folder identifier.

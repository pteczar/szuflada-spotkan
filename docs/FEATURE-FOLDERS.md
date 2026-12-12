# Folder browser and working folder (1.2.0)

## What was added
- `ui/settings/FolderBrowserScreen.kt` — full-screen browser: breadcrumb, subfolder list,
  „Wczytaj więcej" on pagination, folder creation, library folder selection, detach and deletion of an empty folder.
- `drive/FolderBrowser.kt` — logic: `FolderNames.check` (name validation), `page()` (paging + Polish sorting),
  `create()` (name collision without an automatic "(1)", Mutex lock, after creation the oldest folder is selected),
  `verdict()` (blocking „Mojego Dysku", day folders, trash), `trashIfEmpty()` (empty + name typed in + no references in the database).
- `DriveRepository`: `browseFolders`, `createFolderInDrive`, `libraryVerdict`, `applyLibraryRoot` (refuses while an upload is in progress),
  `detachLibraryRoot` (zero operations on Drive), `trashLibraryFolder`.
- Settings: a „Przeglądaj foldery" button instead of a flat list; the library name refreshes after returning.

## Decisions and deviations from the MoA plan
- I did not create `DriveOp`/`FolderBrowserRepository`/`LibraryRootRepository` — one `FolderBrowser` layer + methods in `DriveRepository`
  is enough, and a result type instead of exceptions would be a third error-handling style in the project. Errors: `null` + `lastMessage`, as in the rest of the code.
- `libraryEpoch` skipped — nothing consumes it yet (dead code).
- The condition "only folders created by the app" rejected as unfeasible: Drive does not store such information.
  Replaced by: empty folder + name typed in + no references in `MeetingEntity`.
- Deletion narrowed: only for a freshly detached working folder (without deleting any folder from the tree).
- `rootFolderId` still per device. Source of truth in `_szuflada.json` in the library root — deferred, requires a separate decision.

## Verified on Motorola (1.2.0)
- Entering subfolders and the breadcrumb (My Drive › Szuflada Test › …).
- Creating the folder „Test": it appeared on Drive, the browser entered it.
- Name collision: a second folder with the same name is not created („Folder już istnieje" dialog).
- Detaching the folder: setting cleared, files on Drive untouched.
- Deletion: wrong name → refusal; correct name → folder in the Drive trash (verified: „Test" and „Tst" in the trash).
- Re-selecting „Szuflada Test" as the library.
- Also fixed along the way: the settings screen showed the old folder name after a change.

## To do tomorrow
- Smoke test of the browser on BOOX (E-ink): legibility, touch target sizes.
- „Zachowaj offline" — no download, to be diagnosed.
- Sharing a PDF to Szuflada — no visible effect.
- Summary text (today only „Wybrane fragmenty").

## 1.2.1 — closing the gaps pointed out in the plans (29.11, night)

The plans of three agents arrived after the 1.2.0 deployment. Four of their findings were real and have been fixed:

1. **Meetings without `rootFolderId` would silently move to the new library.** `UploadQueue` takes
   `meeting.rootFolderId ?: settings.rootFolderId`, so changing the setting would redirect old entries.
   Now `applyLibraryRoot` and `detachLibraryRoot` first pin such meetings to the previous folder.
2. **No write-permission check when selecting a folder.** `verdict()` now reads `capabilities/canAddChildren`
   and `canEdit`; a read-only folder is rejected right away, not only at upload time.
3. **`ensureDayFolder` accepted a day folder from another library.** A `rootFolderId in parents` condition was added,
   so after changing the folder, files will not land in the old root's day folder.
4. **`detachLibraryRoot` was synchronous and did not protect uploads** — it is now suspending,
   it pins meetings before detaching and reports how many of them kept the old folder.

Verified after the change (Motorola, 1.2.1): library refresh, transcript attached, playback from Drive (00:09/00:27).

### Deliberately deferred (from the agent plans)
- `Outcome.WaitingForLibrary` + `WAITING_LIBRARY` state in the queue — today detaching with an empty setting ends with
  an explicit operation error, local data stays. Full support for "waiting for folder selection" is a separate stage.
- Migration of existing meetings between libraries (`migrateExisting`) — phase 2, requires day-folder move operations.
- `_szuflada.json` in the library root as the source of truth for both devices — `rootFolderId` still local.
- Contrast of the button in the `disabled` state (`PrimaryAction`, 1.89:1) — a real problem on E-ink, to fix in the shared component.
- `notesExportName` shows an identifier instead of the name of the notes folder.
- Acceptance tests B01–B39 from the QA plan are not yet in `ACCEPTANCE-E2E.md`.

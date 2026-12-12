1) FOLDER BROWSER
- A separate full-screen `ui/settings/FolderPickerScreen.kt` + `FolderPickerViewModel.kt`. Not a bottom sheet, not a dialog — on a 10" e-ink screen a dialog eats half the screen and loses context.
- Stack in the ViewModel: `List<Crumb(id, name)>`, root = "Mój Dysk". `BackHandler` pops a level, closes only at the root.
- Breadcrumb: `LazyRow` with "›" separators, click = truncate the stack to that level; scrolling without animation (`scrollToItem`).
- List: `DriveQuery(inParents=current, folderOnly, notTrashed)`, `pageSize=50`, `fields="nextPageToken,files(id,name,mimeType,trashed)"`. Pagination with an explicit "Wczytaj więcej" button (infinite scroll + e-ink = lost taps). Sorting `Collator.getInstance(Locale("pl","PL"))` locally.
- State: `sealed interface FolderPickerUiState { Loading; Content(crumbs, folders, nextPageToken, isLoadingMore); Empty; Error(kind, retry) }`, `kind ∈ {NeedsReconnect, Offline, Forbidden, NotFound, Api}`.
- States: no animated spinner (the text "Wczytywanie…"), error = message + "Ponów", 401 = CTA "Połącz ponownie z Google", empty = "Brak podfolderów" + "Nowy folder", offline = banner, the list from the current page's cache stays visible.
- Creation: `AlertDialog` with a `TextField`; the button inactive on error; the reason below the field. Validation: trim, non-empty, ≤255 B UTF-8, ban on `/ \ :` control characters, `"."`, `".."`, a trailing dot.
- Collision: `listFiles(inParents=current + nameEquals(trim) + folderOnly + notTrashed)` + local comparison (Drive can be case-sensitive). Collision = `NameConflict(existing)` with a choice of "Użyj istniejącego" / "Anuluj". Never an automatic "(1)".
- Creation under a Mutex; after `createFolder` re-check for a duplicate and delete one's own empty one (pattern from `ensureDayFolder`). After success, enter the new folder.
- Selection: bottom bar "Wybierz ten folder", `validateAsLibraryRoot` before acceptance.
- E-ink: `LocalIndication provides null` (no ripple), `HorizontalDivider` 1.dp instead of elevation, rows min. 56.dp, no transparency or shadows, large touch target 48.dp+.

2) CHANGING THE WORKING FOLDER
- Order: (1) validate the target `getFile(id,"id,name,mimeType,trashed")` — it exists, is not trashed, `mimeType=application/vnd.google-apps.folder`, does not match `^\d{4}-\d{2}-\d{2}$` (that is a day folder), is not an ancestor/descendant of the current root; (2) guard `activeUploads==0`, no ongoing `scanDay`/`mergeDayDuplicates`, `authState==connected`; (3) write `rootFolderId`+`rootFolderName` in Settings under a Mutex; (4) increment `libraryEpoch` (invalidates the data→dayFolderId cache); (5) `refreshLibrary()` in the background — its error does NOT revert the setting, only a snackbar.
- `MeetingEntity.rootFolderId/dayFolderId` = a historical record, not a plan. Do not zero it, do not move files, do not rewire sent ones. The UI shows the location from the record.
- Sends: the job takes a snapshot of the root at start. A meeting with a non-empty `dayFolderId` finishes where it began; without `dayFolderId` it takes the new root. An active send blocks the change (button inactive + reason + "Anuluj wysyłkę"), with no silent queueing.
- Blocks: `activeUploads>0`, an ongoing scan/merge, no network, `needsReconnect`. A no-op for the same folder is allowed.

3) UNLINKING AND DELETING ON DRIVE
- Three separate actions: "Zmień folder" (write only), "Odłącz folder" (clears `rootFolderId/name`, zero operations on Drive, local recordings and history untouched, banner "Brak folderu biblioteki — wysyłka wstrzymana"), "Usuń folder z Dysku" (destructive, separate).
- `trashFile` allowed only when: it is exactly the unlinked root, `listFolder(id)` is empty (re-checked right before), the user types the folder name, no `MeetingEntity.rootFolderId` points at it, it is not the Drive root and not a day folder.
- Order: `trashFile` → verification `trashed=true` → only then clearing the settings. Never recursively, never with content, never folders not created by the application.

4) DATA LAYER
- `data/drive/DriveOp.kt`: `data class DriveFolder(id, name)`; `FolderPage(folders, nextPageToken)`; `sealed interface DriveOp<out T> { Ok(value); NeedsReconnect; Offline(cause); Api(code, message) }` — no exception escapes to the UI; mapping of 401/403/404/IO at the repository boundary.
- `FolderBrowserRepository`: `suspend fun browse(parentId: String, pageToken: String?): DriveOp<FolderPage>`; `suspend fun createFolder(parentId: String, rawName: String): DriveOp<CreateResult>` (`CreateResult.Created(folder) | CreateResult.Conflict(existing)`); `fun normalizeFolderName(raw: String): NameResult` (`Valid(String) | Empty | TooLong | IllegalChars`); `suspend fun validateAsLibraryRoot(id: String): DriveOp<RootCheck>`.
- `LibraryRootRepository`: `suspend fun setRoot(folder: DriveFolder): DriveOp<Unit>`; `suspend fun unlinkRoot(): DriveOp<UnlinkResult>`; `suspend fun trashUnlinkedRoot(folderId: String, typedName: String): DriveOp<TrashResult>` (`Trashed` | `NotAllowedNotEmpty` | `NameMismatch` | `StillReferenced`).
- State: `SettingsRepository.rootFolderId/rootFolderName: StateFlow<String?>`, `activeUploads: StateFlow<Int>`, `libraryEpoch: StateFlow<Int>`. Breadcrumb and pages only in the ViewModel — zero tree cache.
- `dayFolderId` cache keyed by `(rootFolderId, date)`, not by the date alone.

5) TESTS
- JVM with a fake `DriveClient` (in-memory graph): pagination over 2+ pages without losing or duplicating items; empty; mapping of 401/403/404/IO; breadcrumb and Back at the root; name validation (empty, `/`, `..`, 300 B, diacritics); collision without calling `createFolder`; two parallel `createFolder` = one creation; `setRoot` refuses with `activeUploads>0`; a failed validation leaves the old root; `setRoot` does not modify meeting history; `unlinkRoot` = zero traffic on Drive; `trashUnlinkedRoot` refuses for a non-empty folder, for one referenced by a meeting, for a wrong typed name; no clearing of Settings on an API error.
- Duplicate regression: root change + parallel `ensureDayFolder` for the same date + `mergeDayDuplicates` → one canonical folder.
- Acceptance: 5 levels of nesting and the way back on both devices; creating a folder on the moto → selecting the same one on the BOOX → recordings from both on one day = one `yyyy-MM-dd` folder; an attempt to select "Mój Dysk"; a name collision attempt; aeroplane mode while browsing; a revoked token; a folder change during a send (blocked); unlinking a non-empty folder with deletion ticked (refused); BOOX sleep/wake during the operation.

6) RISKS AND BAD "SAFE" DEFAULTS
- An automatic "(1)" on collision is recreating your bug one level up. Plainly wrong.
- Blocking the choice of "Mój Dysk" as root is safe, but in practice bad — a user with a single folder gets stuck. Compromise: the block + a one-click "Utwórz folder biblioteki" with a proposed name.
- "Don't touch meeting history" is right, but combined with automatic retry it produces duplicate files. Enforce idempotence: before upload, look for a file with the target name in the day folder.
- A tree cache "for e-ink speed" — bad: stale after creation, memory, misleading.
- Automatic `mergeDayDuplicates` on every root change — too aggressive; only on request and after a duplicate is detected.
- No transactionality between Settings↔Drive: always the setting first, deleting on Drive last.
- Real risk: `rootFolderId` is local per device (`deviceId`). A change on the BOOX will not change the moto — this must be said plainly in the UI, or the configuration must be kept in a `_szuflada.json` file at the library root as the source of truth for both (outside the scope of this stage, but the only clean solution).
- No distinction between "root selected" and "root exists" after the folder is deleted from Drive by hand: validate at start and show the banner "folder biblioteki niedostępny".

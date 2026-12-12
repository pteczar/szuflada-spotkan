You are an Android application architect. Do not use tools, do not modify files — answer with a plan.

# Application
"Szuflada spotkań" (Kotlin, Jetpack Compose Material3, Room, Media3, minSdk 30, targetSdk 35, package pl.teczar.szuflada). UI and comments in Polish. Records meetings, sends them to the user's private Google Drive in the structure:
<library folder>/<yyyy-MM-dd>/<yyyy-MM-dd_HH-mm_HH-mm — topic>.m4a (+ .txt from the desktop Whisper transcript, + .pdf from the BOOX Notes note).
Tested on two devices: E-ink reader BOOX Note Air5 C (Android 15) and Motorola moto g200 5G (Android 12), the same Google account.

# What already exists in the code
- DriveClient: listFiles(query, pageSize, fields, pageToken), listAll(query, pageSize, maxPages), getFile(id, fields), createFolder(name, parentId), updateFile(id, body, addParents, removeParents), moveFile(id, fromParents, toParent), trashFile(id), rename(id, name), resumable upload.
- DriveQuery: inParents, nameEquals, folderOnly, notTrashed, build().
- LibraryScanner: findDayFolder(rootFolderId, date) — with duplicates it picks the oldest; ensureDayFolder(rootFolderId, date, existingFolderId) — with a Mutex, after creation it checks whether it is a duplicate and deletes its own empty folder; scanDay(date, rootFolderId, existingFolderId, createIfMissing) — rejects a folder from the trash and searches by date; mergeDayDuplicates(rootFolderId): Map<duplicateId, canonicalId> — moves files and sends empty duplicates to the trash; pair(); listFolder(id).
- DriveRepository: authState (connected/needsReconnect/email), refreshLibrary(), importFromDrive(), pickFolder().
- Settings: global rootFolderId, deviceId. MeetingEntity: own rootFolderId and dayFolderId (may be null).
- UI: ui/settings/SettingsScreen.kt + SettingsViewModel.kt (account and library folder section, "Wybierz folder" button showing a FLAT list of folders from the Drive root), ui/library/LibraryScreen.kt.

# Reported problem
Because of the flat list the user does not see subfolders, cannot create a folder, cannot change or detach the working folder. In practice he was dropping files in the wrong place, and parallel uploads created two day folders with the same name (already fixed: Mutex + duplicate merging). The user requires: a folder browser with the ability to create a folder and to change/remove the working folder. "To jest must."

# Prohibitions
No AI model calls in the application, no telemetry, no secrets in the sources, no changes to build.gradle.kts.

# What I expect (concisely, concretely, in Polish)
1. Folder browser: screen, breadcrumb, pagination, states (loading/error/empty/no connection), folder creation (name validation, name collision), folder selection, behaviour on E-ink.
2. Changing the working folder: order of operations, what happens to meetings with their own rootFolderId, what about uploads in progress, when to block the change.
3. Detaching the folder and possible deletion on Drive: what may be cleaned, what must not be touched, conditions for trashFile (empty folder, explicit confirmation).
4. Data layer: file names and function signatures (Kotlin), what they return on error, where to keep state.
5. Tests: what to add to the JVM unit tests and to the acceptance scenarios (including negative cases and duplicate regression).
6. Risks and places where a safe default choice is in your opinion wrong — say it outright.

Answer: maximum 900 words, bullet list, no introductions.

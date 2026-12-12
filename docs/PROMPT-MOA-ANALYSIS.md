# Prompt for multi-agent analysis (MOA) — Szuflada spotkań

## Role
You are a team of three analysts: (A) Android/OAuth and Compose, (B) Google Drive API and synchronization, (C) E2E QA on E-ink devices. Answer in Polish, concretely, without generalities. Justify every recommendation with a mechanism, not an opinion.

## Product context
The **Szuflada spotkań** application (`pl.teczar.szuflada`), Android, minSdk 30, targetSdk 35, Kotlin 2.1, Compose, Room, WorkManager, Media3. Records meetings, sends audio to the user's Google Drive, receives TXT transcripts from the desktop Whisper, builds deterministic quotes and a summary (no LLM, no telemetry), generates a PDF note.
Requirements: F01–F13, acceptance scenarios A01–A16. Deadline for use: 4 December 2026.
Constraints: no LLM calls in the application, no sending content anywhere other than the user's Drive, no secrets in the sources, comments and UI in Polish.

## Environment and status (29.11.2026, evening)
- Release 1.0.8 (versionCode 9), APK signed with the release key.
- Devices: BOOX NoteAir5C (Android 15, E-ink, `e5775c75`, running 1.0.8) and Motorola moto g200 5G (Android 12, `ZY22FD4CSR`, running 1.0.7, device temporarily detached).
- BOOX: ONYX EAC with `fullPMAccess=true`, `fullPMAccessTimeout=-1`, `supportAutoFreeze=false`; appops `RUN_ANY_IN_BACKGROUND`, `WAKE_LOCK`, `START_FOREGROUND` = allow; `deviceidle whitelist`; `stay_on_while_plugged_in=7`. After every installation ONYX can disable the package — it requires `pm enable`.
- OAuth: Android-type client (`425060575936-316l...`) in the Google Cloud project, "Custom URI scheme" enabled; project in "Testing" mode (refresh token expires after 7 days — a deliberate decision).
- Recording: AAC-LC 48 kHz mono 64 kb/s, frame log with fsync every 2 s, mux to `.m4a` after Stop with `ftyp` verification.

## What is confirmed on hardware
1. A 3:44 recording on BOOX with the screen off: the process survived, the notification remained, the file was saved, no `WakeLock ... is forbidden`.
2. A second recording in a row opens the correct card and shows the correct file name (previously it opened the previous meeting).
3. Three meetings preserved across three APK updates (`install -r`).
4. Google login on BOOX: `wymiana kodu: ok, refresh=true, ttl=3599s`, the screen shows `p.teczar@gmail.com · Połączono`.

## Bugs fixed today (for context, not to be reported again)
- The intent filter required the path `/oauth2redirect`; browsers normalize the address to `scheme://oauth2redirect` → filter narrowed to the scheme.
- `onActivityResult` with `RESULT_CANCELED` erased `state`/`verifier` 7 ms before the redirect → 60 s grace period with `state` checking.
- `SettingsViewModel.refreshLater()` refreshed the state once after 1.5 s → the view collects `drive.authState` live.

## What remains
1. BOOX: library folder selection (own folder selection via the Drive API, not Google Picker).
2. Motorola: update to 1.0.8, login to the same account, same folder.
3. E2E: recording → upload → visibility on the second device; transcription with Whisper; quotes; PDF.
4. Walking through A01–A16, completing the acceptance report and the defect register.

## Questions for the analysis (answer in bullet points)
1. **Durability of the OAuth solution.** Is the 60 s grace period sufficient and safe? What happens if the redirect arrives after 61 s or the user returns without consent? Is it better to abandon `startActivityForResult` entirely in favour of Custom Tabs + `onNewIntent` only? Point to the specific code change and the regression risk.
2. **Two devices, one folder.** What collisions will arise with two recordings in the same minute, with re-sending the same file and with a TXT name conflict? How to detect library divergence without a full Drive scan on every open? Give the identification rule and the verification order.
3. **Shortest path to acceptance in 3 days (30.11–2.12, buffer to 4.12).** Lay out a day plan with a split: what to automate via `adb` (taps by coordinates, `uiautomator`), and what requires user clicks. Take into account that the devices may be connected only part of the time.
4. **An A01–A16 order that minimizes the number of device switches** and the number of Google consents. Point out the scenarios that can be performed in parallel.
5. **ONYX/E-ink risks we have not checked yet.** What can break with a 30- and 90-minute recording, with PDF playback and scrolling, with importing a large TXT? What memory thresholds to adopt and how to verify them on this hardware?
6. **Evidence for the acceptance report.** What minimal list of artifacts (logs, screenshots, checksums, Drive listing) is credible for each of the scenarios? Point out what cannot be faked.
7. **The 7-day token risk.** With a use date of 4.12.2026, is it better to enable "Publish app" before the tests, or accept a repeated login? Give the side effects of publishing for a private project with the `drive` scope.

## Response format
1) Critical risks (max 5, each with mechanism and verification method).
2) Concrete code fixes (file, function, what to change, what not to touch).
3) 3-day plan in a table: day, device, step, evidence.
4) Evidence checklist for A01–A16.

# Defect log

| ID | Scenario | Version | Device | Steps to reproduce | Expected | Actual | Impact | Fix | Retest |
|---|---|---|---|---|---|---|---|---|---|
| ISSUES-001 | A16 / app start | 1.0.0 (pre-release) | release build | `./gradlew assembleRelease` | Clean release lint | `lintVitalRelease`: `RemoveWorkManagerInitializer` — double WorkManager initialisation | Risk of an initialisation race; the warning blocked the release | Removed `androidx.work.WorkManagerInitializer` from `InitializationProvider`, initialisation only through `SzufladaApp` | `assembleRelease` — BUILD SUCCESSFUL, lint clean |
| ISSUES-002 | A08 / F07 transcription | 1.0.0 | Windows 11, faster-whisper 1.2.1 | `py -3 desktop/whisper_transcribe.py "…Plan wyjazdu.m4a"` | TXT with timestamps | `RuntimeError: Library cublas64_12.dll is not found` — faster-whisper detected the GPU but the machine has no CUDA libraries; no TXT produced | Transcription did not work on a machine without CUDA; no data lost | Detect the GPU error (`cublas/cudnn/cuda`) and retry on CPU `int8` automatically, also during transcription | Re-run: 8 segments, UTF-8 TXT with `[HH:MM:SS.mmm]`, 8.3 s |
| ISSUES-003 | A07 / F06 resume | 1.0.0 | — (code review) | Open a meeting card with a saved position | The player starts from the saved position | `PlaybackController.load()` was called from the UI with position 0 — the stored position was not loaded before the first render | Resume after restart and on the second device would not work | Player initialisation moved to `MeetingViewModel` (after loading the record), periodic save without network calls, sync on pause/exit | Build and 98/98 tests; device attempt in the campaign |
| ISSUES-005 | F01 installation on BOOX | 1.0.0 | BOOX NoteAir5C, Android 15 | After `adb install` the app does not start: `Activity class does not exist`, logcat shows `isEnable:false` | The app starts after installation | ONYX silently disables sideloaded apps: `dumpsys package` → `enabled=3`, `pm list packages -d` lists the package | Without this step delivery to BOOX looks successful but the app cannot be launched | After install run `pm enable pl.teczar.szuflada` and verify `enabled=0` and `pidof` | Fixed and confirmed on the device |
| ISSUES-006 | F03/F10 topic question | 1.0.0 | BOOX NoteAir5C, Android 15 | After a second recording in a row the topic dialog showed the first meeting's file name and opened its card | The question always concerns the freshly finished recording | `pollLatestMeetingAfterStop()` took the first non-empty `meetingDao().latest()`; with an existing record it returned the old meeting before the new one reached the database | Topic and summary would land in the wrong meeting, files unaffected | Wait for `RecordingRepository.lastCompletedMeetingId` different from the value before Stop, 12 s limit | Fixed, built as 1.0.1, confirmed on BOOX: dialog `11-02_11-02`, card `11:02 · 00:15` |
| ISSUES-007 | F06 Google sign-in | 1.0.2-1.0.6 | BOOX NoteAir5C, Brave and Chromium | After consent the app did not receive the code; when it arrived, the saved request disappeared | Consent ends with the account connected | The intent filter required the /oauth2redirect path while browsers normalise the address; additionally onActivityResult with RESULT_CANCELED cleared state/verifier 7 ms before the redirect | Sign-in impossible on both devices | Filter narrowed to the scheme; 60 s grace period before clearing the record | Fixed, confirmed: code exchange ok, refresh=true |
| ISSUES-008 | F11 settings screen | 1.0.0-1.0.7 | BOOX NoteAir5C | After a successful sign-in the screen still showed "connect account" | The account shown as connected | refreshLater() refreshed the state once, 1.5 s after the tap, while the user was still in the browser | The user might not know the account was connected | The view collects drive.authState continuously | Fixed in 1.0.8, confirmed on BOOX: p.teczar@gmail.com, Połączono |
| ISSUES-009 | F07/F13 day folders | 1.0.x-1.1.1 | BOOX + Motorola | Two folders with the same date appeared in the library folder and files went to different ones | One day folder per date | Two parallel uploads (audio and TXT) checked the day folder at the same time, both missed it and each created its own; Drive allows two folders with an identical name | The user did not know where to upload the TXT; some files were invisible to the second device | Serialised creation (Mutex) + after creation pick the oldest and trash the empty duplicate; merge existing duplicates; repoint dayFolderId; fallback when the stored folder is in the trash | Fixed in 1.1.3, checked on the user's Drive (one folder left) |

## ISSUES-010 — a recording can disappear after Stop (1.2.2)

**Symptom:** after stopping a recording the meeting is sometimes missing from the library.

**Cause (two tracks):**
1. `handleStop()` with `RecordingRuntime.phase == IDLE` only stopped the service, while the session
   journal stayed on disk. Finalisation happened only in `Application.onCreate`, i.e. on a cold
   start — until then the recording "did not exist".
2. `RecordingRepository.stop()` called `startService` inside `runCatching` and swallowed the
   exception, so Stop could fail to reach the service with no signal to the user.

**Fix:** journal finalisation also in the IDLE phase; orphan sweep after microphone start; fallback
`startForegroundService` + a UI message; journal `files/diag/rec.log`; audit `recover.orphanAudio`
(an M4A file with no database entry).

**Status:** fix built in 1.2.2, **to be confirmed on devices** — scenarios in
`docs/TEST-RECORDING-STOP.md`.

## ISSUES-011 — an expired Google token looks like "Ponów wysyłkę" (1.2.3)

**Symptom:** after a few days the upload stops working, the meeting card shows "Ponów wysyłkę",
with no hint that the Google consent expired.

**Evidence:** `diag/oauth.log` on BOOX: `token: http=400 error=invalid_grant opis=Token has been expired or revoked.`
Cause: the consent screen in **Testing** mode — the refresh token lives 7 days.

**Effect:** the file stays local, nothing is lost, but the user does not know what to do.

**To do:** on `invalid_grant` show "Sesja Google wygasła. Połącz Dysk ponownie", disable "Ponów
wysyłkę" until the account is reconnected. Long term: publish the app (Google Auth Platform →
Audience → Publish app), then the token stops expiring weekly.

**Status:** 1.3.2 — the card shows "Sesja Google wygasła. Połącz Dysk ponownie w Ustawieniach."
instead of "Ponów wysyłkę" (confirmed on the Motorola). Still needs an account reconnection to check
the whole upload path.

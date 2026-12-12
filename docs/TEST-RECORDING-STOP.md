# Test: recording disappears after Stop (30.11)

## What I suspected in the code
1. **Stop at `phase == IDLE`** — `handleStop()` shut the service down and nothing more, while the session log
   (`files/rec/<id>/frame.log`) stayed on disk. The closing happened only on a cold start of the
   application, so the recording "did not exist" until a restart. This is the best candidate for "it disappeared on me once".
2. **Stop abandoned by the system** — `RecordingRepository.stop()` called `startService` and swallowed the exception
   (`runCatching` + only `Log.w`), so Stop might not reach the service without any signal in the UI.
3. **Finalization error** — the mux or the database write ended with `publishFailure`, the file stayed in `spots/`,
   but there was no entry in the library. It looks like a deleted recording.

## What was changed in 1.2.2
- **Closing orphans on Stop**: if the runtime is IDLE and the log exists, the service finalizes the session
  instead of only shutting down (`handleStop` → `stop.recover`).
- **Sweep at recording start**: after opening the microphone the service closes all remaining logs;
  previously only `Application.onCreate` did this, that is once per process.
- **Stop does not vanish silently**: missing `startService` → fallback `startForegroundService` → message in the UI.
- **RecLog**: `files/diag/rec.log` (external directory, `adb pull` without root) — events:
  `service.action`, `start.request`, `stop.request`, `stop.recover`, `finalize.mux`,
  `finalize.persist`, `finalize.sessionDelete`, `failure`, `recover.*`, `recover.orphanAudio`.
- **Audit at start**: `recover.orphanAudio` logs an M4A in `spots/` without a database entry — that is exactly
  the state "the file is there, the meeting is not".

## Test to perform on devices (10 cycles)
For each cycle: `Nagraj` → 20–30 s → `Stop` → check the card in the library → `adb pull` of the log.

Variants that must pass:
1. Stop from the open application, 5×.
2. Stop from the notification (screen off), 2×.
3. Stop 2 s after start (before the first frames).
4. Stop after 10 minutes (longer mux).
5. Stop right after killing the process: `am force-stop` during recording → application restart → does it recover.
6. Stop offline (airplane mode) — the library entry must remain, the upload waits.

Pass criteria: an entry in the library, a file in `files/spots/`, no `failure` in the log, no
`recover.orphanAudio` after restart, correct duration (size/8 at 64 kb/s).

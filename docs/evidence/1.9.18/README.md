# 1.9.18 (213) — pause and resume a meeting without splitting it (#28)

Moto g200 5G, 2026-12-21, app 1.9.18 (213).

One `frame.log` per meeting: pause stops the engine and releases the microphone, resume opens the
same journal in append mode (`FrameJournal.seed` + `JournalReader.truncateIncompleteTail`), stop
muxes once. `durationMs` is audio time only; the name keeps the audio range (owner decision).

## Test 1 — pause in the middle, resume, stop

```
19:39:28.338 start.request id=496aac18-… phase=STARTING
19:39:37.763 pause.send phase=RECORDING
19:39:37.880 pause.done id=496aac18-… elapsed=8960
19:40:41.235 resume.send phase=PAUSED
19:40:41.256 resume.request id=496aac18-… phase=PAUSED
19:41:16.678 stop.request id=496aac18-… phase=RECORDING
19:41:16.851 finalize.mux id=496aac18-… ok=true frames=2078 size=367343 dur=44330 err=-
19:41:16.854 finalize.persist id=496aac18-… ok=true
19:41:16.854 finalize.sessionDelete id=496aac18-… files=2
19:41:16.855 service.complete id=496aac18-… interrupted=false
```

Wall clock 19:39:28 → 19:41:16 = 108 s, pause 19:39:37 → 19:40:41 = 64 s → 44 s audio = `dur=44330`.
While paused the timer stayed at `00:08`; after resume it continued (`00:15`), and the notification
read `Nagranie wstrzymane` / `Pauza · 00:00:08` with `Wznów` and `Stop`.

`ffprobe` on the Drive file `2026-12-21_19-39_19-40.m4a`: `aac`, 48000 Hz, mono, `duration=44.330667`;
`ffmpeg -i … -f null -` decodes without errors. Library shows **one** entry:
`21 grudnia 2026 · 19:39–19:40 · 00:45` (`Na Dysku`, `Brak TXT`).

## Test 2 — stop while paused

```
19:42:49.866 start.request id=f364c6b7-… phase=STARTING
19:43:01.849 pause.done id=f364c6b7-… elapsed=11520
19:43:10.808 stop.request id=f364c6b7-… phase=PAUSED
19:43:10.845 finalize.mux id=f364c6b7-… ok=true frames=546 size=96739 dur=11648 err=-
19:43:10.851 finalize.persist id=f364c6b7-… ok=true
19:43:10.855 service.complete id=f364c6b7-… interrupted=false
```

Drive: `2026-12-21_19-42_19-43.m4a`, `duration=11.648000`, decodes clean. `finalize` runs from the
journal and `meta.json` when the engine is already stopped (`recorder == null`, `paused == true`).

## Code

- `RecordingPhase.PAUSED`, `RecordingUiState.paused`; `markPaused` / `beginResume` / `markStopping`
  (PAUSED included); `RecordingRepository.start()` refuses to start a new meeting while paused.
- `RecordingIntents.ACTION_PAUSE/RESUME`; `RecordingStopReceiver` dispatches all three actions;
  `RecordingRepository.pause/resume`.
- `RecordingService.handlePause()` — stops the engine without finalizing, releases wake lock, audio
  focus and the recording callback, posts the frozen notification; `handleResume()` — `beginResume`,
  foreground notification, ticker, `doStart()` with `appendOnStart = true`.
- `RecordingEngine(append = true)` appends to the existing `frame.log`; `FrameJournal.seed()` seeds
  frame/byte counters, `totalSamples` seeded so elapsed continues; failed resume keeps the journal.
- `RecordingNotifier.paused()` + `Wstrzymaj` in the ongoing notification; `RecordingScreen` shows
  `Wstrzymaj` / `Wznów nagrywanie` (`PauseAction` / `ResumeAction`).
- Bump 1.9.18 (213); unit suite 309 / 0 (unchanged — the state machine lives in the Android service,
  verified on device above).

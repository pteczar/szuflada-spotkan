# 1.9.19 (214) — auto-resume after a phone call (#29)

Moto g200 5G (Android 12), 2026-12-21, app 1.9.19 (214).

A call no longer ends the meeting. `audioManager.mode` IN_CALL (or focus loss followed by that
mode) switches the session to `PAUSED` with reason CALL; the same journal waits; when the mode is
back to `MODE_NORMAL` for 2.5 s the same session resumes (`call.resume.auto`).

## Live test — recording + a real telephony call (`tel:000000000`, unresolved number)

Recording started 19:52:00 (`id=f53f33d8-4688-434a-bee0-c3a3d3dee0d0`), a call was placed at
19:59:31 from the Google dialer (mCallState=2, `Actual mode = MODE_IN_CALL`), ended 19:59:47
(`input keyevent ENDCALL`):

```
19:59:33.674 call.pause id=f53f33d8-… attempts=0
19:59:33.675 pause.request id=f53f33d8-… phase=RECORDING
19:59:33.765 pause.done id=f53f33d8-… elapsed=453120
19:59:49.809 call.resume.auto id=f53f33d8-… attempt=1
19:59:49.811 resume.request id=f53f33d8-… phase=PAUSED
20:00:22.248 stop.send phase=RECORDING
20:00:22.325 finalize.request reason=- interrupted=false
20:00:23.583 finalize.mux id=f53f33d8-… ok=true frames=22761 size=3979964 dur=485568 err=-
20:00:23.590 finalize.persist id=f53f33d8-… ok=true
20:00:23.595 service.complete id=f53f33d8-… interrupted=false
```

- Timer jumped from `07:33` to `07:41` after the resume and kept counting; no tap was needed.
- Wall clock 19:52:00 → 20:00:22 = 502 s; pause 19:59:33.7 → 19:59:49.8 = 16.1 s → 485.9 s audio =
  `dur=485568`.
- **One** meeting: `21 grudnia 2026 · 19:52–20:00 · 08:05`, one file on Drive
  (`2026-12-21_19-52_20-00.m4a`, `ffprobe duration=485.568000`, `ffmpeg -i … -f null -` clean).
- `call-resume.png`: the meeting card after the call.

During the call-pause the notification reads `Rozmowa telefoniczna — nagranie wstrzymane` /
`Wznawiamy automatycznie po zakończeniu rozmowy · 00:07:33` with `Nie wznawiaj` and `Zakończ`.

## Non-call focus loss is unchanged („Nagranie przerwane”)

Music playback started from Files (`file:///sdcard/Music/beep.mp3`) 5 s into a recording:

```
20:03:00.236 start.request id=744aa7ba-… phase=STARTING
20:03:17.353 finalize.request reason=Inna aplikacja przejęła dźwięk. Zapisano dotychczasową część nagrania. interrupted=true
20:03:17.460 finalize.mux id=744aa7ba-… ok=true frames=792 size=142779 dur=16896 err=-
20:03:17.463 service.complete id=744aa7ba-… interrupted=true
```

The focus-loss handler now waits 1.5 s and checks `audioManager.mode` once (a phone call can take
focus just before it switches the mode); without call mode it finalizes as before.

## Settings

`Ustawienia → Nagrywanie rozmów → Połączenie telefoniczne`: `Wznawiaj po rozmowie` /
`Nie wznawiaj po rozmowie` (default ON, stored in `Settings.autoResumeAfterCall`). The whole
auto-pause is gated on `FEATURE_TELEPHONY` — on BOOX (no telephony) the code path is the previous
one.

## Code

- `rec/CallAutoResumeRule.kt` — pure state machine (`WAIT` / `RESUME` / `GIVE_UP` / `STOP_WAITING`,
  grace 2.5 s, poll 0.7 s, wait limit 15 min, max 3 attempts) + 7 tests in
  `CallAutoResumeRuleTest` (suite 316 / 0).
- `RecordingService`: `callPause` flag, `callWatcher` (polls mode, grace, wait limit), `beginCallPause`,
  `autoResumeAfterCall`, `giveUpCallWait` (finalizes as interrupted after the limit),
  `handleCancelAutoResume` („Nie wznawiaj”), `handleFocusLoss` + `focusProbe` (1.5 s),
  `checkAudioMode` → `beginCallPause` instead of finalize.
- `RecordingIntents.ACTION_CANCEL_AUTO`, `RecordingNotifier.pausedCall`, `RecordingRepository.cancelAutoResume`.
- `Settings.autoResumeAfterCall`, switch in `SettingsScreen`.
- Bump 1.9.19 (214).

## Not verified today

- BOOX was not connected (`adb devices` showed only the Moto) — the telephony-gated path on BOOX was
  not re-run; it is the same branch as before (`hasSystemFeature(FEATURE_TELEPHONY)` false).
- `Nie wznawiaj` (cancel pending auto-resume) was not tapped on the device — code only.

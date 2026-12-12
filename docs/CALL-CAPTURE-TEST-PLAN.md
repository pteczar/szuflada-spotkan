# Call capture — test plan and rollout

Companion to `docs/FEATURE-CALL-RECORDING.md`. Four models reviewed this plan (neon, hydrogen,
flash-lite, deepseek-pro); the consolidated version below keeps the points they agreed on and the
corrections where one of them was wrong.

Two facts that shape everything:

- `dadb` 1.2.6 has **no pairing support** (checked in its source tree). The ADB protocol part is
  solved; the SPAKE2/TLS pairing handshake is ours to write, using JemRec (Apache-2.0) as the
  reference.
- The capture cannot live in the app process. The daemon must be started over ADB and write the file
  itself; the app only collects the result.

## Stage 0 — spike before any product code

Split into two independent spikes, because they carry different risks: 0A proves the daemon can capture
at all (kills the feature if it fails), 0B proves we can pair (kills the schedule if it fails). 0A runs
first, from the PC, with no app code.

**0A — daemon pushed from the PC.** `adb push daemon.jar /data/local/tmp`, then
`adb shell "CLASSPATH=/data/local/tmp/daemon.jar app_process /system/bin <Main>"`, then a real 60 s
call. This tests the audio path, the container and the freeze behaviour without writing a line of
pairing code.

| # | Check | Pass | Stop if |
|---|---|---|---|
| 0A.1 | `AudioRecord` with `VOICE_CALL` from the shell uid during a call | non-zero samples, readable transcript | silence, or our side only |
| 0A.2 | 10 s clip, then `kill -9` mid-write | `ffmpeg -v error -i f -f null -` exits 0, at most 2 s of audio lost | more than 2 s lost, or a container that needs its footer (`.m4a` without `moov`) |
| 0A.3 | Daemon life: dialer in front, screen off, cable unplugged, `dumpsys deviceidle force-idle` | heartbeat gap ≤40 s, process alive | killed in any of those states |
| 0A.4 | File duration vs call duration | within 3 s | ends of calls missing |

**0B — pairing inside the app.** Only after 0A passes.

| # | Check | Pass | Stop if |
|---|---|---|---|
| 0B.1 | App pairs with the phone's own Wireless debugging over `127.0.0.1`; the pairing port comes from mDNS `_adb-tls-pairing._tcp`, and after pairing the transport port comes from `_adb-tls-connect._tcp` (that service exists only while debugging is running, and its port changes on every toggle) | a session opens with the six-digit code | a correct code is rejected twice, or the handshake eats more than two days |
| 0B.2 | `id` over that session | `uid=2000(shell) gid=2000` | any `u0_aNN` uid |
| 0B.3 | Reboot with autostart allowed and Wi-Fi on | daemon back within 60 s; on Android 12 the system may still show one "Zezwól" dialog on the network, which counts as acceptable (one tap, not a pairing code) | a fresh pairing code is demanded, or the daemon never returns |
| 0B.4 | The app closes its ADB session (and is then force-stopped) while the daemon runs | daemon still alive in `ps -A` as uid 2000, still writing a 10 s clip | the daemon dies with the session — that would break the whole architecture |

If 0A fails, the feature is **cancelled on this device** — not "falls back to root": this phone is
unrooted, unlocking wipes it, and that cost is outside what the owner accepted. Root is only an explicit
owner decision, taken with the wipe in front of him. If 0A passes and 0B fails, that is a bug in our
pairing code and gets fixed — it is not evidence about the platform, and it does not justify waiting for
new hardware.

## Stage 0A on this phone — the exact procedure

The daemon lives in the app APK as `pl.teczar.szuflada.call.CallDaemon` (plain Java, no Kotlin behind
it, because `app_process` launches it straight from the APK). It records `VOICE_CALL` at 48 kHz mono
into raw PCM and wraps it into a WAV on a clean stop. A kill loses the header, never the audio:
`ffmpeg -f s16le -ar 48000 -ac 1 -i call.pcm call.wav` recovers it.

Two things had to be solved before the daemon produced any audio at all, both on 2026-12-12:

1. **Attribution.** Built from a bare `app_process`, `AudioRecord` reports `RECORDSTATE_RECORDING` and
   returns 0 bytes forever. It needs a `Context` whose `mAttributionSource` says
   `uid=2000, package=com.android.shell` — the system context says `android`/1000, and the audio server
   answers that with silence. The daemon now obtains the system context by reflection
   (`ActivityThread.currentActivityThread().getSystemContext()` after `Looper.prepareMainLooper()`) and
   rewrites the attribution.
2. **Privacy flag.** `setPrivacySensitive(false)` on a private preset throws
   `UnsupportedOperationException: Cannot request private capture with source: 4`. It must be set only
   for `MIC`, `CAMCORDER`, `VOICE_RECOGNITION`, `VOICE_COMMUNICATION`, `UNPROCESSED`.

Measured after both fixes: `SOURCE 4`, `rec=3`, 48 000-byte reads, a 3 s WAV that decodes
(`pcm_s16le 48000 Hz mono`) — with `peak=0`, because no call was in progress. The MIC path was verified
the same way (mean −35 dB, max −14.9 dB).

Start it from the PC, over USB:

```bat
adb -s ZY22FD4CSR shell mkdir -p /sdcard/Documents/SzufladaProbe
adb -s ZY22FD4CSR shell "CLASSPATH=$(adb -s ZY22FD4CSR shell pm path pl.teczar.szuflada | sed 's/package://') \
  app_process /system/bin pl.teczar.szuflada.call.CallDaemon /sdcard/Documents/SzufladaProbe/call_test"
```

The daemon prints `SOURCE`, `READY`, a `TICK` every five seconds and `DONE` with the byte count. Stop it
gently with `adb shell touch /sdcard/Documents/SzufladaProbe/call_test.stop`; then pull `.wav` and
`.json`.

`tools/record-call-probe.bat` wraps the whole thing: start, wait for Enter, stop, pull to
`Desktop\callprobe`.

What this proves tonight: the shell uid can read the call stream on this phone with our own code, our
container survives, and the audio transcribes. What it does not prove: the pairing screen and the
all-in-app start — those are stage 0B.

## Test matrix (cheapest first)

| # | Test | Pass criterion | What we measure |
|---|---|---|---|
| T1 | Pairing + `id`, no call | `uid=2000(shell)` | our pairing layer; `adb logcat -s Szuflada:REC` |
| T2 | 10-second clip without a call, then `kill -9` mid-write | both files decode fully: `ffmpeg -v error -i f -f null -` | container choice (ADTS, not `.m4a` via `MediaMuxer`) |
| T3 | Wireless debugging off and no network, daemon alive | still records; state stays ARMED | separation of "armed" from "can be re-armed" |
| T4 | Dead daemon with debugging off | banner DAEMON_DOWN, no silent gap | what the UI shows when capture cannot happen |
| T5 | Reboot without autostart | DAEMON_DOWN plus banner | the honest failure path |
| T6 | Reboot with autostart and Wi-Fi | daemon returns by itself, target ≤60 s | real delay, `REC boot` line |
| T7 | Doze: `dumpsys deviceidle force-idle`, then a call | detection still fires; app on the battery whitelist | `dumpsys deviceidle whitelist \| grep pl.teczar.szuflada` |
| T8 | Outgoing call at the ear, screen off (the decisive one) | both sides in the transcript; no truncation when the screen goes dark | transcript, not dB, because this HAL is mono |
| T9 | Incoming call | same as T8 | call state transitions |
| T10 | Bluetooth headset | same as T8 | routing differences |
| T11 | 60 s of silence on the line | file marked OFF/DEGRADED, never FULL | RMS watchdog |
| T12 | One-sided audio (mute one direction) | entry marked DEGRADED, never FULL | label in the entry and the file name |
| T13 | `kill -9` mid-call, then collect | file up to the kill, entry DEGRADED | no lost beginning, no fake full |
| T14 | Full pipeline: upload with SHA-256, transcript, summary, PDF, hiding, `kind=CALL` visible on the second device | all of it, with the meeting path untouched | the existing acceptance scenarios |

T2 and T13 belong to phase 2, not phase 4: the container decision has to be right before the first
real call, because a `.m4a` without its `moov` atom is unreadable and only a real call would reveal it.

## Regression guard

- `kind` never enters identity (`mid`, base name). If it does, rename, delete and tombstones drift.
- `kind` defaults to `MEETING`; import and sync must not require it; old files keep working.
- Unit tests to add: Room migration 3 → 4 (`MigrationTestHelper`, fresh database equals migrated one),
  default `kind`, name builder for `CALL`, FULL/DEGRADED/OFF labels, `CallArming` transitions,
  the socket rejecting a bad token, and a test proving the audio-focus abort and the `MODE_IN_CALL`
  check are disabled **only** on the CALL branch.
- **Arbiter, decided before code:** a meeting in progress and an incoming call must not both hold an
  `AudioRecord`. The rule is "meeting wins": while a meeting records, the call is not captured and the
  entry says so; the reverse (call in progress, meeting button tapped) disables the meeting button with
  a reason. Two simultaneous recorders ruin both files, and the test for this belongs in the state
  machine, not in a manual checklist.
- Manual regression on the meeting path: A02, A03, A08, A09, A10, A16 on both devices — call files in the
  day folder must not be picked up as "similar" by the transcript auto-link (`LibraryScanner` /
  `TxtDuplicates` compare files by minute; a CALL file in the same minute would block a meeting's TXT
  pairing, so the scanner filters on `kind` before comparing).
- The meeting engine aborts on audio-focus loss and on `MODE_IN_CALL` (that is what A03 checks). Those two
  guards must be disabled **only** on the CALL branch: leave them on for meetings, or a call in progress
  will silently kill the meeting recorder.
- `MigrationTestHelper` needs `room.schemaLocation` added to the KSP arguments, otherwise the 3 → 4
  migration cannot be tested at all.
- The new service exports nothing; no new component may be reachable from other apps.

## Rollout

1. Merge `feat/call-capture` into `main` only after **T1–T8 and T13–T14** pass on the live phone (that is:
   arming, container, capture at the ear, pipeline and the end-to-end import). Incoming calls and Bluetooth
   (T9–T10) gate 1.11, not this merge, because they need their own call partners. One merge, one
   build, one APK installed on both devices (the repository convention).
2. Version `1.10.0 / 203`, Room migration 3 → 4 in the same release.
3. Variants stay as planned: `Szuflada · Telefon` and `Szuflada · Tablet`, same `applicationId` and
   key. On the tablet the feature is off: no pairing screen, no CALL filters, no telephony
   permission. Control it with the `FEATURE_TELEPHONY` flag, not with `Build.MODEL` checks.
4. First run on the phone: one screen with a six-digit field and honest text — "on Android 12 you
   will confirm one dialog after each restart".
5. Unarmed state: banner in the library, button disabled with the reason, and a
   `call.arm state=…` line in `rec.log`. No silent failures, ever.
6. In 1.10: pairing, daemon, outgoing calls, `kind=CALL` pipeline, the three arming states.
   Later (1.11): incoming/Bluetooth hardening, watchdog, autostart polish.

## Week-one monitoring

- `adb logcat -d | grep 'Szuflada: REC'` for `call.*` events: arm, start, stop, `dur_ms`, `call_ms`,
  `bytes`, `rms_db`, `quality`. The daemon logs both durations, so a short file is visible without a PC.
- Daily, from the PC: compare `content query --uri content://call_log/calls --projection date:duration:type`
  against the CALL files of the day. A difference over 2 s, or a call with no file, is the alarm.
- Alert when a CALL file is under 50% of the call duration; the daemon knows both numbers.
- Weekly checks: battery whitelist still present, daemon alive after each reboot, wireless debugging
  state, pairing key still valid. After any system update, re-run T2, T5 and T12 — an update can change
  `adbd` behaviour.
- The wireless-debugging port is random each time it is enabled: never store it. First pairing reads
  `_adb-tls-pairing._tcp`; every later connection (including after a reboot) reads `_adb-tls-connect._tcp`.
  The app cannot read the system dialog, so mDNS is the only source.
- The arming state must live in the UI, not only in a log: a user who cannot see it will assume it
  works.

## Rules fixed by the audit (2026-12-12)

These replace the looser wording elsewhere in this file; where the two disagree, this section wins.

1. **Arbiter across processes.** The daemon may not open `AudioRecord` on its own. Before opening it asks
   the app over the loopback socket for permission and aborts on "busy" (meeting recording) or timeout. Test:
   meeting in progress + incoming call → exactly one open `AudioRecord` (`dumpsys media.audio_flinger`), no
   CALL file, one notification, the meeting file intact.
2. **DAEMON_DOWN needs a heartbeat, not a guess.** The daemon appends a beat every 5 s; the app declares
   DAEMON_DOWN when the newest beat is older than 90 s. T4/T5 measure the delay from kill to banner.
3. **One duration rule.** Reference is the daemon's own `call_ms`. Pass = file within 3 s of `call_ms`
   (start latency plus the 1.5–2 s stop debounce), alarm only above 5 s or below 50%. No other tolerances.
4. **Silence is not OFF.** A file that exists but carries silence or one side is DEGRADED with a reason
   ("cisza na linii", "tylko mój głos"); OFF means no file at all — `assert(off ⇒ path == null)`.
5. **One-sided detection is limited by the HAL.** On this mono mixdown loudness cannot separate the sides,
   so the RMS watchdog only catches silence. One-sidedness is a manual check in T12 with a stated criterion
   (no segment attributable to the caller in the transcript), and it is what the kill switch counts.
6. **T13 gets numbers and an owner.** Pass = the file decodes cleanly, the last sample is within 2 s of the
   kill, and the app rebuilds the entry as DEGRADED on next start. It runs in phase 3, where start/stop
   exists — not in phase 2.
7. **Artifacts are named.** Staged container is ADTS-AAC (or Ogg/Opus); the final `.m4a` is written to
   `.part`, fsynced, then renamed. A kill during the transcode must make the pipeline restart the transcode,
   never the call. T2 asserts both artifacts, not "both files".
8. **The stop-path exception is tested in 1.10.** The probe already saw `IllegalStateException` on
   `stop()`; 0A.4 and T8 force it and require a finalised file that decodes plus an entry (DEGRADED at
   worst). Hardening of the encoder is not deferred.
9. **The daemon is launched detached when testing 0A.3.** `nohup setsid … >/dev/null 2>&1 &`, verified with
   `ps -A` after `adb kill-server`; otherwise a cable pull kills the shell session, not the daemon, and the
   test proves nothing.

## Kill switch

Disable the feature when any of these happens in the first week:

- two of five calls produce no file or a file under 50% of the call,
- two of five calls are one-sided (only our voice) although the state says ARMED,
- the daemon does not return after a reboot despite autostart and Wi-Fi,
- pairing needs more than one tap after a reboot.

How: a settings flag in 1.10.1 that hides the button and the pairing screen but keeps the `kind`
column, the import and the existing CALL entries playable. Meeting recording is a separate engine and
must not be touched by the rollback.

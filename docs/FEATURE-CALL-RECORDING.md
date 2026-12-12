# Phone call recording

Status: probe passed on the moto g200 (12 December 2026). Decision: the capture lives inside Szuflada
(route A), not in a second app. No product code written yet.

Goal: one button (or none) during a call, both sides recorded, the recording ends by itself when the
call ends, and the file enters the normal pipeline (day folder, SHA-256 upload, transcript, PDF).
Phone only; the tablet variant never sees this feature.

## The part that decides everything: arming

Android exposes the call audio stream (`VOICE_CALL`, `VOICE_DOWNLINK`/`VOICE_UPLINK`) only to
processes holding `CAPTURE_AUDIO_OUTPUT`. The `shell` account (uid 2000, reached over ADB) has it;
a normal app does not. So a recorder either runs as `shell` (Shizuku, JemRec) or the device is
rooted and the app runs its capture as `root`.

That privilege does not survive a reboot on an unrooted phone, and this is where the options split:

| Platform | What happens after reboot |
|---|---|
| Android 11–12 | The system forgets the wireless-debugging network authorization at every boot (AOSP `AdbKeyStore` bug, fixed in Android 13). At least one "Allow" tap is required. |
| Android 13+ | Trusted Wi-Fi networks are remembered; Shizuku's start-on-boot and `adb_wifi_enabled` restore work without touching the phone. |
| Rooted (any version) | Capture runs as root, no ADB channel, nothing to re-arm. |

The moto g200 5G is on Android 12 (API 31), so it falls into the first row. Four models (neon,
hydrogen, flash-lite, deepseek-pro) reviewed this independently and reached the same conclusion:
on this phone there is **no zero-touch path without root**.

Things that look like a way out and are not:

- `settings put global adb_wifi_enabled 1` — `WRITE_SECURE_SETTINGS` can be granted once over ADB and
  survives reboots, so an app can flip the switch at boot, but Android 12 still shows the network
  "Allow" dialog. One tap remains.
- `setprop service.adb.tcp.port 5555` — the property dies at reboot, `persist.adb.tcp.port` needs root
  and SELinux blocks the shell from writing it.
- Device owner (Dhizuku, `dpm set-device-owner`) — a device owner cannot grant `CAPTURE_AUDIO_OUTPUT`
  (privileged-only) and cannot start `adbd`.
- Keeping `adbd` alive — it dies with the reboot by design.
- Accessibility automation clicking the dialog — technically possible, brittle, and not something to
  ship as the main path.

## What each route costs

| Route | How it records | Setup cost | Daily friction | Quality |
|---|---|---|---|---|
| A. In-app capture, own ADB client | our code pairs with the phone's own Wireless debugging and runs a daemon as `shell` | one pairing screen, no extra app | none by design; auto-start after reboot needs the OEM autostart permission | both sides, mono on this HAL |
| B. Import from an external recorder | JemRec or ShizuCallRecorder records, we import | install the app + Shizuku | one tap after each reboot on Android 12; button lives in the other app | both sides, proven on Android 11+ |
| C. Root (Magisk + BCR or our own capture) | `root` opens `VOICE_CALL` directly | unlock bootloader (full wipe), flash Magisk | none, ever | both sides, no announcement, works in Direct Boot |
| D. OEM dialer recorder | built-in, if present | none | none | usually announces "this call is being recorded"; not available on EU moto g200 |
| E. Acoustic (current Cube ACR habit) | microphone + speakerphone | none | must use speakerphone | only works with speaker; rejected by the owner |

Notes that matter for route C: the moto g200 is a 2021 model whose software support ended with
Android 12, so warranty and OTA arguments are weak. Play Integrity on Android 12 is easier to keep
than on 13+, but banking apps and mObywatel do their own checks; that risk is real and permanent.

## Decision (12 December 2026): capture inside Szuflada, no second app at all

The owner does not accept any second app on the phone — not a recorder and not the Shizuku manager
either. The probe proved the hardware delivers both sides to a shell-privileged process, so the job is
to give Szuflada that privilege by itself.

The design that does this is the one JemRec (Apache-2.0) documents and ships: **the phone is both the
ADB host and the ADB device.**

1. Szuflada embeds a small ADB client and pairs with the phone's own Wireless debugging over
   `127.0.0.1`, using the six-digit code the system shows. Nothing leaves the phone.
2. It uses that session once to launch a recorder daemon carried inside its own APK, then closes the
   session. The daemon, started from an ADB shell, outlives the connection.
3. The daemon watches call state and writes the audio file itself. This is not a detail: JemRec
   measured a 76.7 s call arriving as 14–44 s when the app process carried the audio, because the
   system freezes a background app while the dialer is in front. The shell process is not frozen.
4. The app collects the finished file over an authenticated loopback socket and feeds it into the
   existing pipeline.

Consequences, stated plainly:

- No Shizuku, no JemRec, no third app. One APK, one icon.
- The cost is code: an ADB pairing client, a daemon, and the socket handshake. This is the largest
  single feature in the project, larger than everything in 1.9.x combined.
- After a reboot the daemon dies. It comes back by itself only if Szuflada is allowed to auto-start
  and Wireless debugging is on; JemRec measured ten seconds after Wi-Fi returned, with the app never
  opened. On this phone that behaviour still has to be verified.
- ShizuCallRecorder remains installed as a probe only until our own engine records its first call,
  then it is uninstalled.

## Probe result (moto g200 5G, serial ZY22FD4CSR)

Run on 12 December 2026, outgoing call to 690 610 610, held at the ear, no speakerphone.

| Measurement | Value |
|---|---|
| File | `20261212_185521.034+0100_out_610.ogg`, Ogg/Opus, 48 kHz **mono** |
| Size / duration | 215 614 B / 66.5 s |
| Mean / peak volume | −14.5 dB / 0.0 dB |
| Decode check | full decode with `ffmpeg -v error`, no errors |
| Transcript | 7 segments, both speakers present |

The transcript contains the IVR voice and the owner's replies in one stream, which is the proof that
the call audio is captured rather than the room microphone:

```
[00:00:00.980] Dzień dobry, jestem twoim wirtualnym asystentem… Powiedz, w jakiej sprawie dzwonisz?
[00:00:11.380] Chciałbym dostać billing z drugiego numeru…
[00:00:24.720] Nie, innego numeru.
```

Two limitations found: this HAL mixes both sides into **mono** (no per-side split, which is fine for
Whisper), and the recorder's encoder threw `IllegalStateException` while stopping — the file was still
complete, but that failure mode has to be handled in our own engine.

Still untested: an incoming call and a Bluetooth headset. Both stay on the list before release.

## How the feature fits the app

- `kind` column (`MEETING`/`CALL`, default `MEETING`), migration 3 → 4, mirrored as
  `appProperties.kind` on Drive; a missing value means meeting, so old files keep working.
- Default topic "Rozmowa"; the entry carries a "Rozmowa" chip; everything else (base name, day
  folder, upload, local release, import, hiding) stays untouched.
- Auto-stop: `TelephonyCallback` on `CALL_STATE_IDLE` with a 1.5–2 s debounce; for VoIP, the return of
  `AudioManager.mode` to `MODE_NORMAL`.
- Honest states: FULL (both sides), DEGRADED (our side only, clearly labelled in the entry and the
  file name), OFF (nothing recorded, loud notification). A degraded file is never presented as full.
- Release variants: `Szuflada · Telefon` / `Szuflada · Tablet`, `szuflada-phone-<version>.apk` /
  `szuflada-tablet-<version>.apk`, same `applicationId` and signing key.

## Licensing

ShizuCallRecorder is GPL-3.0: reading it for ideas is fine, copying code into this repository is not.
JemRec and scrcpy's `AudioDirectCapture` are Apache-2.0: adaptation is allowed with attribution and a
note of changes. BCR is GPL-3.0 as well, which rules it out as a code donor for route A or C.

## Implementation phases (route A)

1. **Pairing.** In-app ADB client that pairs with the phone's own Wireless debugging over loopback and
   proves the shell uid (`id` returns `uid=2000(shell)`). This phase ends when a debug screen can show
   the uid and the daemon can be started and killed from the app.
2. **Daemon and capture.** A recorder jar inside the APK, launched from the ADB session, watching call
   state and writing AAC/ADTS to a staged file; a heartbeat and an authenticated loopback socket for
   handing the file back. A 10-second manual capture proves the audio path without a call.
3. **Call lifecycle.** Start on `OFFHOOK`, stop on `CALL_STATE_IDLE` plus a 1.5–2 s debounce, one
   `kind = CALL` entry with the default topic "Rozmowa", file named by the existing rules, then the
   normal upload path.
4. **Hardening.** Crash-safe container finalised on next start, byte/RMS watchdog, loud failure when
   the daemon is down, auto-start after reboot (OEM autostart + Wireless debugging), incoming-call and
   Bluetooth tests, unit tests for the state machine, and the phone/tablet variants.

## Open decisions

1. One tap after each reboot, or root — unchanged by the probe; decided by how often the phone reboots.
2. Whether the phone variant ships with the feature hidden until the channel is armed, or visible with
   a banner. Leaning towards visible with a banner, so the button never lies.
3. Whether to keep the raw Opus/ADTS file alongside the transcoded `.m4a` or delete it after import.

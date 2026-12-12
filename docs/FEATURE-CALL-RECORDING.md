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
| A. In-app capture via Shizuku | our code runs as `shell`, `AudioRecord` on the call stream | install Shizuku, arm once | one tap after each reboot; loud banner when not armed | both sides, stereo split on some HALs |
| B. Import from an external recorder | JemRec or ShizuCallRecorder records, we import | install the app + Shizuku | same one tap; button lives in the other app | both sides, proven on Android 11+ |
| C. Root (Magisk + BCR or our own capture) | `root` opens `VOICE_CALL` directly | unlock bootloader (full wipe), flash Magisk | none, ever | both sides, no announcement, works in Direct Boot |
| D. OEM dialer recorder | built-in, if present | none | none | usually announces "this call is being recorded"; not available on EU moto g200 |
| E. Acoustic (current Cube ACR habit) | microphone + speakerphone | none | must use speakerphone | only works with speaker; rejected by the owner |

Notes that matter for route C: the moto g200 is a 2021 model whose software support ended with
Android 12, so warranty and OTA arguments are weak. Play Integrity on Android 12 is easier to keep
than on 13+, but banking apps and mObywatel do their own checks; that risk is real and permanent.

## Decision (12 December 2026): route A, no second app

The owner does not accept a second recorder app, and Szuflada already owns the recording pipeline.
The probe proved the hardware delivers both sides to a shell-privileged process at the ear, so the
capture moves into Szuflada itself.

What that means concretely:

- Szuflada adds the Shizuku client (the bridge is still a separate app, it is not a recorder and is
  never opened during a call). The capture code, the settings, the button, the file handling and the
  UI all live in Szuflada.
- The capture itself cannot run inside the normal app process: `AudioRecord` on the call stream needs
  the `shell` uid. Szuflada spawns a small helper in a shell process (`app_process` with the APK on
  `CLASSPATH`), the helper writes the audio file, and the app picks it up when the process exits.
  From the owner's point of view it is one app.
- ShizuCallRecorder and JemRec were only probes. They get uninstalled once the in-app engine records
  its first real call.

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

1. **Privilege bridge.** Shizuku client inside Szuflada (`ShizukuProvider`, permission request), a
   status model (armed / not armed / Shizuku missing), and a banner with one action that explains what
   to do. No capture yet — this phase ends when the app can say truthfully whether the channel is up.
2. **Shell helper.** A `CallCaptureMain` class launched with `app_process` in the shell uid, reading
   `VOICE_CALL` (mono on this HAL) and writing an AAC/ADTS stream to a staging file the app hands over
   as a `ParcelFileDescriptor`. Encoding runs inside the helper with `MediaCodec`, because the call
   stream never enters the app process. A 10-second manual test proves the pipeline without a call.
3. **Call lifecycle.** `TelephonyCallback` on `OFFHOOK` to start, `CALL_STATE_IDLE` plus a 1.5–2 s
   debounce to stop, one `kind = CALL` entry with the default topic "Rozmowa", the file named by the
   existing rules, then the normal upload path.
4. **Hardening.** Crash-safe container (ADTS, finalised on next start), a byte/RMS watchdog, a loud
   failure when the channel is down, an incoming-call and Bluetooth test, unit tests for the state
   machine, and the phone/tablet variants.

## Open decisions

1. One tap after each reboot, or root — unchanged by the probe; decided by how often the phone reboots.
2. Whether the phone variant ships with the feature hidden until the channel is armed, or visible with
   a banner. Leaning towards visible with a banner, so the button never lies.
3. Whether to keep the raw Opus/ADTS file alongside the transcoded `.m4a` or delete it after import.

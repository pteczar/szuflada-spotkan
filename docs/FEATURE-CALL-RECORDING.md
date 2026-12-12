# Phone call recording

Status: research and panel review done, device probe running. No product code written yet.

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

## Decision rule

- If "zero taps, ever" is a hard requirement → root (C). Nothing else satisfies it on this phone.
- If one tap after a reboot is acceptable → route B now (fastest, least risk), route A later only if
  the second app becomes annoying.
- If the probe shows the HAL does not deliver the other side even to `shell` → stop; nothing above
  works, and the honest answer is "this phone cannot do it".

## Current probe (moto g200 5G, serial ZY22FD4CSR)

Done on 12 December 2026:

- Shizuku 13.6.0 installed and its server started over USB ADB (`shizuku_server` running as uid shell).
- ShizuCallRecorder 2.0.0 installed, onboarding pending.

Still to do: accept the in-app disclaimer, grant Shizuku access, record four calls (~45 s each, at the
ear, Bluetooth, screen locked, mono) and measure channel levels with
`ffmpeg -i file -af volumedetect -f null -`.

Go criteria: caller above −35 dBFS at the ear and over Bluetooth, no truncation when the screen turns
off, readable Whisper transcript. No-go: silence, our side only, or the recording process killed when
the screen locks.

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

## Open decisions

1. Root or one-tap ritual — the owner's call after the probe.
2. If root: BCR as the recorder (import route, near-zero code) or our own root capture (full UX, more
   code but no second app).
3. Whether the phone variant should ship the feature disabled until the channel is armed, or hide it
   entirely on devices without telephony.

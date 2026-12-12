# Acceptance result — Szuflada spotkań

Status: **acceptance not completed** — no installation on physical devices.

## Artifact

| Item | Value |
|---|---|
| File | `release/Szuflada-spotkan.apk` |
| SHA-256 | `93a7eaa164b78b207e268f0d494e03ff9d8a06177bcca1d7d0b64c495d0db531` |
| versionCode / versionName | 2 / 1.0.1 |
| applicationId | `pl.teczar.szuflada` |
| minSdk / targetSdk / compileSdk | 30 / 35 / 36 |
| Certificate (SHA-256) | `DA:56:B0:E2:CC:80:4B:7C:D8:E5:8B:D6:9A:CB:6B:97:DD:0F:67:6E:F0:0D:34:DD:18:F1:3E:F9:CE:62:75:A8` |
| Certificate (SHA-1) | `25:D4:A2:71:BE:08:53:3C:97:27:34:ED:35:39:87:35:9D:94:A6:8D` |
| Signature verification | `apksigner verify --print-certs` — OK, one signer |
| OAuth client in the APK | `425060575936-…apps.googleusercontent.com`, scheme `com.googleusercontent.apps.425060575936-…` (confirmed in the APK manifest) |

## Checks performed

| Area | Result | Evidence |
|---|---|---|
| Debug and release build | passed | `BUILD SUCCESSFUL` |
| Release lint | passed after ISSUES-001 | `lintVitalRelease` clean |
| JVM unit tests | **98/98**, 0 failures | `app/build/test-results/testReleaseUnitTest/*.xml` |
| Test on a real Whisper TXT | passed (3 cases) | `RealTranscriptTest`, file `app/src/test/resources/real-transcript.txt` |
| Signature and certificate fingerprint | passed | `apksigner verify --print-certs` |
| SHA-1 matches the OAuth client | passed | fingerprint `25:D4:…:A6:8D` |
| Desktop: Windows action installed | passed | "Wyślij do" shortcut, HKCU entry, `%LOCALAPPDATA%\Szuflada` |
| Desktop: real Whisper on M4A | passed | 27.3 s audio → 8 segments, UTF-8 TXT 501 B, `[HH:MM:SS.mmm]` |
| PDF memory guard (8 Mpx per page limit) | passed in code | review + build |
| App start on an emulator (API 35) | passed | `MainActivity` in `ResumedActivity` state, no `FATAL` in logcat, UI renders |
| Record → Stop → topic → card (emulator) | passed | 00:33 recording, AAC-LC 48 kHz mono 64 kb/s, topic question, "Bez tematu" card, empty tabs and states |
| Palette without Material3 purple | passed | before/after screenshot; neutral segment selected |
| Installation on BOOX | **not done** | no device in `adb devices` |
| Installation on moto g200 | **not done** | no device in `adb devices` |
| Real Google Drive (APK) | **not done** | requires consent on the device |
| Record → playback on the second device | **not done** | requires both devices |

## Blocked steps

1. `adb devices -l` returns no device — neither the BOOX Note Air5 C nor the Motorola moto g200 5G
   was connected.
2. Google consent and choosing a test library require the owner at the device.
3. The reference recording for the full E2E is created on the device.

Once the hardware is connected, the closing campaign covers: installing the same APK with `-r` on
both devices, Google consent on both, a control recording, local Whisper transcription, refresh on
the second device, quote playback, search, PDF, offline and failure attempts from
`docs/ACCEPTANCE-E2E.md`.

## Update 29.11.2026 (evening)

- Release: **1.0.8** (`versionCode 9`), SHA-256 `bcf9013d1d97cc73f69858e0f0b2f2661ffe9cd41b85520c3ea180861a6b2124`.
- BOOX: 3:44 recording with the screen off — passed; a second consecutive recording opens the right
  card — passed; Google account connected (p.teczar@gmail.com) — passed.
- Motorola: on 1.0.7; updating to 1.0.8 and Google sign-in — to do after return.
- Choosing the library folder on both devices — to do.
- Overall status: **acceptance not completed** (no E2E on the real Drive and no full A01–A16 set).

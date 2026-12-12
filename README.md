# Szuflada spotkań

An Android app for recording and organising internal meetings. You record on a phone or an e-ink
tablet, the audio lands in your own Google Drive, and transcription runs on a desktop machine.
The app never calls a language model and never sends meeting content anywhere except the owner's
Drive: summaries and quotes are computed deterministically from the transcript.

This is not a team product or a cloud service. One person, two devices (phone and e-ink tablet),
one Drive.

## Status as of 12 December 2026

Version 1.9.7 (202). Unit tests 224/224. Acceptance scenarios A01–A16 passed on a Motorola
moto g200 5G and a BOOX Note Air5 C. The signed APK lives in `release/` (git-ignored, built locally).

Shipped: recording and resume, upload to Drive with SHA-256 verification, local copy released after
upload, playback from device and from Drive, transcripts pulled from Drive, PDF note attachment,
folders, dark mode, custom icons, the "Removed from device" screen, and hiding entries that
disappeared from both places.

Known gaps: OAuth stays in Testing mode (other accounts get `403`), R8 minification is off, there is
no macOS build, and four Material icons are still used in code.

## How it works

1. You record a meeting. The `.m4a` file is written locally and uploaded immediately to the day
   folder on Drive.
2. After a verified upload the app releases the local copy so two copies never pile up.
3. On the desktop, `desktop/watch_transcribe.py` notices the new file and transcribes it locally
   with Whisper. The result is a `.txt` next to the recording.
4. On refresh the app pulls the transcript from Drive, matches it by base name, and lets you build
   a summary and a PDF note.

## Quick start

```bash
export JAVA_HOME="/c/Program Files/Android/Android Studio/jbr"
./gradlew :app:testReleaseUnitTest :app:assembleRelease
adb -s <serial> install -r app/build/outputs/apk/release/app-release.apk
```

Environment, signing and tablet installation details: `docs/DEVELOPMENT.md`.

## Repository layout

| Directory | Contents |
|---|---|
| `app/src/main/java/pl/teczar/szuflada/` | application code: `data/`, `drive/`, `playback/`, `ui/` |
| `app/src/test/` | unit tests for rules (naming, duplicates, sync, seek) |
| `desktop/` | desktop transcription: Whisper script and folder watcher |
| `docs/` | requirements, decisions, UX audits, release notes |
| `release/` | built APK and release card (APK is git-ignored) |

## Documentation

| File | What it covers |
|---|---|
| `docs/ARCHITECTURE.md` | layers, data model, flows: record, upload, import, playback |
| `docs/SYNCHRONIZATION.md` | what is local, what is on Drive, when an entry leaves the list |
| `docs/TRANSCRIPTION.md` | desktop pipeline, models, measured timings, GPU pitfalls |
| `docs/DEVELOPMENT.md` | environment, build, signing, ADB, e-ink notes |
| `docs/FEATURE-CALL-RECORDING.md` | phone call recording: options, platform limits, go/no-go |
| `docs/CALL-CAPTURE-TEST-PLAN.md` | call capture: stage-0 spike, test matrix, rollout and kill switch |
| `docs/PLAN.md` | what comes next and why |
| `docs/BRIEF.md` | product requirements (source of truth) |
| `docs/ACCEPTANCE-E2E.md` | acceptance scenarios A01–A16 |
| `CONTRIBUTING.md` | how we work: issues, branches, pull requests, conventions |

## Releases: two variants, one package

From 1.10 the app ships as two variants so there is no guessing about what is installed:

| Variant | Launcher name | APK | Scope |
|---|---|---|---|
| phone | Szuflada · Telefon | `szuflada-phone-<version>.apk` | meetings and phone calls |
| tablet | Szuflada · Tablet | `szuflada-tablet-<version>.apk` | meetings, no telephony |

Both share the same `applicationId` (`pl.teczar.szuflada`) and the same signing key, because the
OAuth client is bound to them. They differ in launcher name, the `READ_PHONE_STATE` permission
(phone only) and the `FEATURE_TELEPHONY` flag. Call recording is described in
`docs/FEATURE-CALL-RECORDING.md`.

## Ground rules

Secrets never enter the repository: the keystore and `keystore.properties` live outside the tree and
`.gitignore` catches them. The app must not call AI models or send telemetry. Code, comments,
documentation, issues and commit messages are written in English; user-facing UI strings stay
Polish. `build.gradle.kts` is not touched beyond version bumps without the integrator's consent.

The repository is private. Google Drive only works with a build signed by the certificate whose
SHA-1 is `25:D4:A2:71:BE:08:53:3C:97:27:34:ED:35:39:87:35:9D:94:A6:8D`.

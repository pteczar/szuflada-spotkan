# Szuflada spotkań — user guide

Version 1.0.0 · BOOX Note Air5 C (Android 15) and Motorola moto g200 5G (Android 11/12)

## What the app does

It records a meeting with the microphone, saves it to your Google Drive in a date folder, and after
the desktop transcription shows verbatim quotes, the full transcript and a PDF note. It uses no
language models and no cloud for summaries: quotes are selected deterministically from the text.

## First run

1. Install the APK (see "Installation").
2. Tap **Nagraj** (Record) — the system asks for the microphone. Consent is needed only for
   recording; you can record without a Google account and without internet.
3. Open **Ustawienia → Połącz Dysk Google** (Settings → Connect Google Drive), choose an account and
   a **writable folder** (for example "Moje spotkania"). The same account + folder pair on the second
   device gives the same drawer.
4. Allow notifications (Android 13+). They keep **Stop** available after you leave the app.

The Drive permission is broad because the app must show recently opened files (including ones outside
the library), move a chosen file into the meeting folder, and store in its private space the data
needed to rebuild the library. Nothing is sent outside your Google account.

## Recording

1. **Nagraj** (on the list or in a card). A counter, the start time and **Stop** appear.
2. You can switch to BOOX Notes, write with the stylus, turn the screen off, close the case.
   Recording continues; when you come back you see the same session.
3. **Stop** in the app or in the notification. The file is in the drawer immediately.
4. The question **"Jaki był temat spotkania?"** — type the topic and **Zapisz temat**, or **Pomiń**.
   Closing the question breaks nothing; you can return to it later with **Zmień temat**.
   An empty field means the title **Bez tematu**.

One tap on **Nagraj** equals one recording. A second tap during a session does not create a copy.

## What happens to the files

The date folder uses the **start** date of the recording, e.g. `2026-12-04/`:

```
2026-12-04_10-00_10-45 — Plan wyjazdu.m4a
2026-12-04_10-00_10-45 — Plan wyjazdu.txt
2026-12-04_10-00_10-45 — Plan wyjazdu.pdf
2026-12-04_10-00_10-45 — Plan wyjazdu.podsumowanie.md
```

After midnight the name also carries the end date: `2026-12-04_23-50_2026-12-05_00-15`.
Polish characters are preserved; characters not allowed in Windows/macOS are replaced with `-`.
Renaming a topic renames the audio, the summary and those attachments set to "Taka jak nagranie";
files with their own name stay as they are.

## Upload and the offline copy

- After **Stop** the file waits in the queue ("oczekuje na wysłanie") and can be played immediately.
- After upload the app verifies the file on Drive (size, version, SHA-256). Only then does it delete
  the working copy. If anything cannot be confirmed, the recording stays on the device.
- **Zachowaj offline** pins the full file on this device. **Usuń pobraną kopię** frees space here
  only — the Drive file and the copy on the other device stay.

## Desktop transcription (Windows or macOS)

1. Install the local Whisper and the launcher — details in `desktop/README.md`.
2. Make sure the M4A file is downloaded to the computer (Google Drive for desktop: "Available
   offline").
3. Right-click the file → **Transkrybuj nagranie** (Windows: "Wyślij do", macOS: Quick Action /
   Open with).
4. `<same name>.txt` appears in the same folder. After sync the phone shows quotes.

The app does not transcribe and does not need internet on the phone for it.
A failed or interrupted run never overwrites the previous good TXT.

## Playback and resume

There is one player per card: play, pause, slider, ±15 s, **Wznów od…**.
The source is always labelled ("Odsłuch z urządzenia" / "Odsłuch z Dysku").
The position is saved on pause, seek and leaving the app; after sync the second device resumes at the
same place (2 s tolerance). If both devices played offline independently, the app shows two positions
to choose from.

## Meeting card

Tabs in a fixed order: **Podsumowanie**, **Transkrypt**, **Notatka PDF**.

- **Podsumowanie** — 3–5 verbatim quotes in conversation order. Tapping a time jumps to that place in
  the recording. No TXT → **Dodaj transkrypt**.
- **Transkrypt** — the full text; lines with a valid time have a play button. Text without a time
  (or with a time outside the recording) is still visible and searchable.
- **Notatka PDF** — scrollable, zoomable pages; **Dodaj PDF** points at a file on Drive or accepts a
  PDF shared from BOOX Notes.

The `<name>.podsumowanie.md` file is created automatically once text appears and updated when the
topic or transcript changes. Both devices see one file.

## Search

- **Treść** — searches transcripts, shows the fragment, topic and day; tapping opens the right place
  in the Transkrypt tab.
- **Temat** — works without a transcript too.
- **Data** — a single day or an inclusive range; can be combined with content and topic.
- Search does not require Polish characters: "zrodlo" finds "źródło". It works offline on the
  downloaded index.

## BOOX — settings to confirm on your unit

The points below describe the configuration intended for this model. They will be confirmed on your
unit during acceptance and then marked here as verified.

- The app does not block sleep; while recording it holds the process and the microphone.
- In BOOX Settings → **Power** turn off "Auto power off" for the duration of a meeting; sleep mode is
  safe (recording continues), but a hard power-off cuts the last seconds and the file is marked
  **Nagranie przerwane**.
- To return to a session: the app icon in the taskbar or the "Nagrywanie" notification.
- Brightness and refresh: the app uses a light, high-contrast theme; on E Ink turn off system
  animations if they are enabled.

## Update

```
adb -s <SERIAL> install -r Szuflada-spotkan.apk
```

An update keeps recordings, offline copies, the queue, account settings and the playback position.
Do not uninstall the app — that removes the data.

## When something does not work

| Symptom | What to do |
|---|---|
| "Brak dostępu do folderu" | Settings → **Połącz ponownie** or **Wybierz folder** |
| No network, local recording | Playback works; the upload resumes by itself |
| "Nie udało się potwierdzić kopii na Dysku" | **Ponów**; the file stays on the device |
| No quotes | Add the TXT (desktop transcription) |
| The PDF does not open | The file is damaged or password-protected — pick another |
| Transcription does not start | Check `desktop/README.md`: Python, ffmpeg, model, offline file |
| "Brak bibliotek CUDA" | The script switches to CPU (int8) by itself. If the error returns, run with `--device cpu --compute-type int8` |

## Privacy

Recordings and texts stay on your Drive and on your devices. The app has no content telemetry, sends
no meetings to developer tools and does not generate summaries with a language model.

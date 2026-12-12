# Szuflada spotkań · executive brief

**Build, install and accept a private application for two Android devices.** The user writes handwritten notes during a meeting on a BOOX Note Air5 C. They want to return, on the tablet or on a Motorola moto g200 5G phone, to a specific statement, with the recording, the transcript, the PDF note and a few quotes together. Before the meeting they have to press one button. After the meeting they can give it a topic. The application takes care of file organisation, saving and synchronisation.

**The release has one final acceptance. The calendar target is 4 December 2026.** The whole description below is part of that release. The builder may work in several stages and with several agents. One person or one lead agent is responsible for integration, the real installation on both devices and the fixes after acceptance. The first installation and the start of the trials follow the integration of the full product. The time budget does not change the acceptance criteria.

## Materials for delivery

| File in the folder | What it is for |
|---|---|
| [AGENTS.md](AGENTS.md) | Project rules, boundaries of data operations and the responsibility of the lead agent. |
| [ROLLOUT-PLAN.md](ROLLOUT-PLAN.md) | How to prepare the environment, build and connect the application, Drive, the process on the computer and the signed release. |
| [DESIGN-SYSTEM.md](DESIGN-SYSTEM.md) | Appearance, component behaviour, accessibility and the differences between E Ink and a phone. |
| [MOCKUPS.html](MOCKUPS.html) | A standalone mockup in the browser. It contains, among other things, the meeting details and navigation on the phone. |
| [ACCEPTANCE-E2E.md](ACCEPTANCE-E2E.md) | The order of the final installation, trials, expected results, evidence, fixes and re-acceptance. |
| [PROMPT-START.md](PROMPT-START.md) | A ready message that starts the work in Codex, Copilot or Hermes. |

## What the whole journey of one meeting looks like

On the BOOX the user chooses **Nagraj**, goes back to writing in BOOX Notes and may turn the screen off. After **Stop** they see the entry in the drawer. They give it a topic or choose **Pomiń**. The application sends the M4A to the previously indicated date folder, verifies the file and frees the working copy. On Windows or a Mac the user selects that audio and runs **Transkrybuj nagranie**. The local Whisper leaves a TXT with real times next to the M4A. After synchronisation, quotes appear on the phone. The user can play one of them, open the full transcript or the PDF note. After pausing on the phone they can return to the same place on the tablet. The reverse direction works too, including recording with the Motorola's microphone.

## Features and their behaviour

### F01 · First use, account and library

**Nagraj** is available after microphone consent, also before connecting an account and without a network. In **Ustawieniach → Połącz Dysk Google** the user chooses a Google account and a writable folder. When connecting, show what the permissions are needed for, especially searching for files outside the library. Remember the account and the folder identifier. On both devices, choosing the same account and folder gives the same drawer. Withdrawing consent allows reconnecting. When changing accounts, separate the libraries and show the recordings waiting to be sent to the previous account. Gmail does not take part in recording or synchronisation.

### F02 · Microphone recording until Stop

The start happens only after a deliberate touch of **Nagraj**. Record the microphone, with a readable state, start time, counter and **Stop** in the application and in the system notification wherever the user allowed it to be displayed. The user can switch applications, write with the stylus, lock the screen and come back to the same session. Another touch of start does not create a parallel recording. Deliver mono AAC-LC in M4A at a quality sufficient for Whisper. Handle the microphone being busy, no space, an interrupted process and recovery of the saved part with the interruption marked. Make sure a long meeting stays audible also while the BOOX is asleep.

### F03 · Stopping and the topic

After **Stop**, save the file and show it in the drawer even when the user puts the device down. The question **"Jaki był temat spotkania?"** has the actions **Zapisz temat** and **Pomiń**. Closing the question is equivalent to postponing the edit. After Stop, offer **Dodaj temat** from the notification and show the question on the next return to the application. Repeating Stop has the same result. The topic can be changed later. An empty field means the displayed title **Bez tematu**. The hours and the date stay in the file name.

### F04 · Folders, names and durable links

In the chosen library, create or find a subfolder for the local **start** date of the recording. A sample content of one day, after choosing a topic and names consistent with the audio, looks like this:

```text
2026-12-04/
  2026-12-04_10-00_10-45 — Plan wyjazdu.m4a
  2026-12-04_10-00_10-45 — Plan wyjazdu.txt
  2026-12-04_10-00_10-45 — Plan wyjazdu.pdf
  2026-12-04_10-00_10-45 — Plan wyjazdu.podsumowanie.md
```

Before a topic is entered, skip the separator and the topic. After midnight use the date at the end too, e.g. `2026-12-04_23-50_2026-12-05_00-15`. Remember the time zone and distinguish a repeated hour at the time change. Polish letters are to be preserved, the names are to work in Windows and macOS systems. Resolve collisions with seconds and, as the last resort, a short discriminator, never by overwriting. Links, offline copies and playback progress belong to the permanent meeting ID. A topic change is to update the audio, the summary and only those attachments for which the user chose an inherited name.

### F05 · Durable sending, verification and offline download

From Stop until the content on Drive is confirmed, keep the full local file and allow playback. Show the local entry, the queue, sending, verification, **Na Dysku**, **Zachowane offline** and the error state with an available action. Retry after the network or access returns, also after a restart. Before deleting the working copy, confirm the ID, the right account and folder, the not-in-trash state, the byte count and the SHA-256 match. When the server does not return a checksum, compute it by re-reading the content. No confirmation keeps the file. After verification, delete the working audio automatically.

**Zachowaj offline** pins the full, verified file on the chosen device. Pinning during sending also protects the copy. **Usuń pobraną kopię** frees space only on this device after making sure the recording is on Drive. Protect an active read and the user's decision during a parallel download or cleanup. When the file is deleted on Drive, show its absence and allow recovery from the existing copy. The user retains access to the meeting, the saved position and the previously downloaded text.

### F06 · Playback and resumption

One player works across the whole tab. It has play/pause, a slider, current and total time, a jump 15 seconds back and forward, resumption and offline access. It first uses the verified local copy, otherwise it streams from the private Drive with the ability to seek. When there is neither a network nor an audio file, it shows the reason. The summary and the indexed text can still be read.

Also remember a manual audio rewind. The local save on pause, seek and leaving the application survives a restart. After synchronisation on the second device, resumption is to agree to within 2 s. When both positions were changed independently offline, show both places to choose from. Changing the tab preserves playback.

### F07 · Transcription on Windows and Mac

Deliver one user action **Transkrybuj nagranie**, available through two included launch methods, separately for Windows and macOS. The agent determines how to use the local Whisper that is actually available. The computer building the APK may be different from the computer with Whisper. OBS is not required. The user indicates an M4A recorded by the application. The result is a UTF-8 TXT with the same base name in the same Drive folder. On error, do not publish a partial TXT, do not delete an earlier correct result and show what needs fixing. The APK does not perform transcription.

The canonical line has the form `[00:12:34.500] Ustalmy godzinę powrotu.` Take the time from the Whisper segment for exactly this audio. Also handle text without times and a line with a range `[00:12:34.500 --> 00:12:37.200]`. A wrong marker, a time beyond the recording or a plain TXT keep readability and search. The jump is to work only when it is justified by a time in the source.

### F08 · Automatic linking and suggestions

In the date folder, link an unambiguous audio–TXT pair with the same full base name. Ignore the extension's case and Unicode encoding differences. If the name is different, show the reason for the suggestion, e.g. matching dates and times, the same date folder or common words. For several candidates show each one's time and topic as well as **Połącz**, **Pomiń**, **Ostatnie nagrania** and the ability to choose an older one. With an identical name for two files or an already assigned TXT, do not guess. A change of content in the chosen version starts re-indexing and refreshes the quotes.

**Ostatnie nagrania** are meetings by start. **Ostatnie na Dysku** are the files most recently opened by this user, also outside the library. Show the opening times. Filter by the final extension, regardless of case. When adding a transcript show TXT only, when adding a note show PDF only. Skip `.txt.gif`, MP4, GIF, shortcuts, trash and native Google documents. Fetch further pages of results when the earlier ones contain non-matching files. A file without an opening history is still available through folder browsing.

### F09 · Manual attachment, moving and name

From the meeting card the user can indicate the right file from the date folder or another available Drive folder. Before confirming, show the source, the target and the final name. Offer **Taka jak nagranie**, **Własna nazwa** and **Zachowaj obecną**. **Przenieś i połącz** works on an existing file while keeping its ID. In the same folder **Połącz** is enough. Without permissions or on a collision, show the cause before announcing success. After losing the network, confirm the state by ID so that a retry does not create a second copy. Merely browsing or skipping a suggestion causes no move.

### F10 · Handwritten note and topic from a PDF

Handle selecting a PDF from Drive, accepting a PDF through the system **Udostępnij** from BOOX Notes and its readable preview in the card on both devices. The original notebook stays editable in BOOX Notes. Also detect a PDF saved next to the recording and a TXT directly on Drive. After determining the meeting, show the question **"Użyć nazwy notatki PDF jako tematu spotkania?"**, also for an existing working title. Show the current and proposed name after removing the extension and the time prefix. The available actions are **Użyj nazwy PDF**, **Edytuj temat** and **Pomiń**. Before saving, show the names of the files being changed. Skip an empty or identical suggestion. Remember the answer for the meeting, the note ID and the proposed topic on both devices.

If several meetings match, the recording is chosen first. If the user has a separate Notes export folder on Drive, they can indicate it as an additional source of suggestions among PDFs. Recognising the export concerns a file shared by the user. The first version does not depend on access to the private BOOX Notes database or on reading the last opened page.

### F11 · Meeting card and summary without AI

The tab order is fixed — **Podsumowanie**, **Transkrypt**, **Notatka PDF**. A normal opening of a meeting immediately shows a few quotes. After a TXT is assigned, the device deterministically selects 3–5 short verbatim fragments, and correspondingly fewer for a short source. The selection may score repeated important words, skip popular words and repetitions and prefer different parts of the conversation. On a tie, choose the earlier fragment. Show the quotes chronologically in the original wording. Clicking a valid time moves to the place in the audio. Without a marker the text is still visible. Do not add decisions, dates or names that are not there.

No TXT gives a short message and the action **Dodaj transkrypt**. An empty file shows **Transkrypt nie zawiera tekstu**. Without a PDF the user sees **Dodaj PDF**. Each material works independently of the others. One file `<nazwa bazowa nagrania>.podsumowanie.md` contains the topic, date, hours and quotes with the available times. Create it once the text is obtained, also locally without a network. When the network returns, synchronise it to the day folder. After a change of topic or assigned TXT, update the same document. On both devices there is to be one common file per meeting, linked by ID. Language models and summary-generating services are outside the scope of this release.

### F12 · Searching by content, topic and date

**Treść** searches the transcripts, shows the original fragment, the topic and the day. Touching a hit leads directly to the right segment in the Transkrypt tab. **Temat** works also without a TXT. **Data** allows giving a single day or an inclusive range, using the date alone or narrowing the topic and content with it. The filter can be cleared with one move. Handle empty results and searching without Polish characters, e.g. "zrodlo" finds "źródło". Searching on the possessed index works offline.

### F13 · One drawer on both devices

Refresh when opening, on request and periodically when a network is available. Include the addition, change, move and deletion of an external file. Both devices ultimately see the same title, source links, summary file, answer regarding the PDF name and synchronised playback state. Pinning audio remains a local decision of each device. On a conflict of two different edits, keep both proposals and allow a choice. A retry of an operation after an error or a restart is to converge to one copy, and the user is to see what is waiting for action.

## Devices and environment

| Target | Conditions relevant to the implementation |
|---|---|
| BOOX Note Air5 C | Android 15, colour E Ink 10.3″, 2480 × 1860 in black and white, 6 GB RAM, 64 GB storage, microphone and speakers, stylus. The main scenario is using Notes simultaneously, a screen turned off and a case. Establish the firmware version of the specific unit at acceptance. |
| Motorola moto g200 5G | EMEA variant, Android 11 from the factory and a documented update to 12, LCD 6.8″ 1080 × 2460, 8 GB RAM, microphones and a speaker. Establish the actual Android version at acceptance. |
| Build computer and Whisper computer | Any combination of Windows and macOS, including a single device. Prepare launching for both systems. Carry out the full E2E on the actually available computer and give its system. Describe the scope confirmed on each available system. |

## What the owner is to receive

One signed APK installed on both devices, the full sources with repeatable build and update instructions, the Whisper tool with actions for Windows and macOS, a short Polish user manual and a report from the final acceptance together with the defect register and the results of the repeats. The user provides the physical hardware and confirms operations related to their identity, permissions or access. Diagnosing defects and bringing the release to a working state belongs to the builder.

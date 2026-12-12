# Evening tests 29.11.2026 (version 1.1.3, both devices)

## Passing
- Searching within transcript content: typing "wyjazd" narrows the list to the meeting with a TXT; the "Wyczysc filtr" chip works.
- Scrolling ±15 s on a file streamed from Drive: 00:00 -> 00:15 -> 00:00, the player does not crash.
- Transcript from Drive: attached automatically, segments with times, "Wybrane fragmenty" with two quotes.

## To confirm / suspected bugs
1. "Zachowaj offline" — after tapping, the label does not change, and there is no audio file in the application directory.
   Possible causes: no click handling in the chip, download to a different directory, silent error.
   Tomorrow: check the offline action code + logcat; if it works, check playback in airplane mode.
2. Sharing a PDF to Szuflada (BOOX Notes note path) — the application is on the share list and accepts the intent,
   but it does not show a meeting selection dialog or an add confirmation. It was not confirmed whether the file was attached.
   Tomorrow: check the ViewModel handling ACTION_SEND with PDF and the "Notatka PDF" tab.

## Tomorrow (order)
1. Live test: recording during a meeting (screen off on BOOX), after Stop the new meeting card, upload, visibility on the second device.
2. PDF: BOOX Notes -> share to Szuflada -> meeting selection -> file visible on both devices.
3. Offline: download, airplane mode, playback, application restart.
4. After deployment: folder browser, folder creation, changing and detaching the working folder.

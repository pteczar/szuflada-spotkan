# Evidence — release 1.10

Screenshots taken on the moto g200 5G (`ZY22FD4CSR`, Android 15) with the release APK built
from `main`. They exist so the board and the issues can point at what was actually seen on the
device, not at a description of it.

| File | What it shows |
|---|---|
| `pairing-status.png` | The pairing screen after the app verified its own key against `adbd`: "Telefon zna klucz aplikacji" plus the timestamp of the last successful shell round-trip. |
| `settings-pairing-section.png` | Settings → "Nagrywanie rozmów": the pairing state line and the entry point to the pairing screen. |
| `pairing-notification.png` | The notification with the six-digit code field, posted so the developer-options pairing dialog can stay open underneath. |
| `library.png` | The library as it looks now, for comparison with the call entries produced during the call tests. |

All screenshots are in Polish because the app UI is Polish; commit messages, code, docs and
issue comments are English per `docs/CONTRACT.md`.

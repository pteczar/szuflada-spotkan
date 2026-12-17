# Evidence — 1.9.13 (208) / 1.9.14 (209)

Screenshot from the moto g200 5G (`ZY22FD4CSR`, Android 15), release APK built from `main`.

| File | What it shows |
|---|---|
| `history-list.png` | The „Pliki” tab on `Allegro.com pierwszy dzień part2` right after a TXT replacement: active roles with the current TXT and **Brak** for the absent PDF, and the „Wcześniejsze pliki” section with the replaced TXT, its date (`Transkrypt · 17.12 18:00`) and the actions „Użyj tego pliku”, „Otwórz na Dysku”, „Usuń”. The test entries were removed through „Usuń” afterwards (the tab ends on „Brak wcześniejszych plików.”). |

Log lines (logcat, tag `Szuflada`, 1.9.12–1.9.13):

- `link.candidate id=f25053d9 role=TXT fid=1wA8X9V2 name=…part2.txt` — a new TXT with the meeting's base while the old (renamed) one is still in the folder → banner „Podmień / Zostaw”
- `history.add id=f25053d9 role=TXT fid=1kZU1Cph` + `link.replace id=f25053d9 role=TXT old=1kZU1Cph new=1wA8X9V2 why=user` — „Podmień” appends the old file to history
- `history.add … fid=1wA8X9V2` + `link.replace … old=1wA8X9V2 new=1kZU1Cph why=user` — „Użyj tego pliku” re-points the role to the history entry (no content copy)
- `state.pub id=9d50cdb5 … localSummary=1N1AnZJm remoteSummary=1lYg3nnr` — the state snapshot publishes the current summary id (1.9.14, `localSummary=`/`remoteSummary=` fields)

The app UI is Polish; commits, docs and issue comments are English per `docs/CONTRACT.md`.

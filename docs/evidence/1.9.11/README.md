# Evidence — 1.9.11 (206)

Screenshots taken on the moto g200 5G (`ZY22FD4CSR`, Android 15) with the release APK built from `main`.

| File | What it shows |
|---|---|
| `library-txt-linked.png` | The library right after the baseName fix: `zadbano-catchup` and `Allegro.com dzień drugi + 121 z Łukaszem` show the **Transkrypt** chip (before the fix both read `Brak TXT` although the TXT sat in the day folder). |

Log evidence (logcat, tag `Szuflada`):

- 16:55:56 `import.renamed mid=7d225a01 … base=2026-12-15_13-36_14-06 — zadbano-catchup` (and `484cf3bc … base=2026-12-15_09-45_13-14 — …`)
- 16:56:29 `refresh.mid id=7d225a01 base=2026-12-15_13-36_14-06 — zadbano-catchup` — the base stayed after the state apply (before: it fell back to `2026-12-15_13-36_14-06`)
- 16:56:30 `refresh.mid id=484cf3bc base=2026-12-15_09-45_13-14 — Allegro.com dzień drugi + 121 z Łukaszem` (before: `base=null`)
- 16:55 `2026-12-14_09-36_13-06 — Allegro.xom pierwszy dzień part1.podsumowanie.md` re-appears in the day folder after `Odśwież podsumowanie` (summary upload no longer targets the trashed id — `summary.trash` → new id → upload).

The app UI is Polish; commits, docs and issue comments are English per `docs/CONTRACT.md`.

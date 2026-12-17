# Evidence — 1.9.15 (210)

Fix for the last open point of #25: when the topic changes, the time prefix of the name comes from the
meeting's existing name (the files on Drive) instead of being recomputed from `start + duration`
(which could differ by a minute).

| Observation | Before | After |
|---|---|---|
| „Zmień temat” on zadbano (`2026-12-15_13-36_14-06 — zadbano-catchup`) | `Nazwa pliku: 2026-12-15_13-36_14-07 — zadbano-catchup` (end from the record: 14:07) | `Nazwa pliku: 2026-12-15_13-36_14-06 — zadbano-catchup` |
| „Zmień temat” on Akamai (`2026-12-11_16-32_17-19 — Akamai Interview Alan Williams`) | `…16-32_17-18…` | `…16-32_17-19…` |

After „Zapisz temat” with the unchanged topic (the app renames only the files whose name differs from the base):

- `topic.apply id=7d225a01 base=2026-12-15_13-36_14-06 — zad rows=4 plan=1 modes=AUDIO:INHERIT,PDF:CURRENT,SUMMARY:INHERIT,TXT:CURRENT`
  → `2026-12-15_13-36_14-06 — zadbano-catchup.podsumowanie.md` (was `…_13-36_14-06.podsumowanie.md`, without the topic)
- `topic.apply id=e28fb49d base=2026-12-11_16-32_17-19 — Aka rows=4 plan=1 …`
  → `2026-12-11_16-32_17-19 — Akamai Interview Alan Williams.{m4a,txt,pdf,podsumowanie.md}` (summary was `…_17-18.podsumowanie.md`)

Folder after: 8 m4a / 8 txt / 4 pdf / 8 `.podsumowanie.md`, every summary now carries its meeting's
canonical name (`<date>_<HH-mm>_<HH-mm> — <topic>.podsumowanie.md`).

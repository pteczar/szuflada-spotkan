# 2026-12-21 — cleanup after the #27–#29 tests + one E2E cycle (Moto, 1.9.19 / 214)

## Cleanup (only artifacts created by today's tests)

Deleted through the library (long-press → Usuń → „Usuń także pliki z Dysku (do kosza)”) — each
`delete.done … alsoDrive=true trashed=1`:

| Meeting | mid | Log |
|---|---|---|
| Spotkanie · 20:03–20:03 (Nagranie przerwane) | `744aa7ba-11ad-4c7c-8a0d-5d59dbce4794` | `20:07:27.457 delete.done … trashed=1` |
| Spotkanie · 19:52–20:00 | `f53f33d8-4688-434a-bee0-c3a3d3dee0d0` | `20:07:56.396 delete.done … trashed=1` |
| Spotkanie · 19:42–19:43 | `f364c6b7-abca-4e6c-aaf0-8bd7b05d3d0e` | `20:08:15.400 delete.done … trashed=1` |
| Spotkanie · 19:39–19:40 | `496aac18-4ba7-4f85-97a8-a1e6769a8082` | `20:08:34.675 delete.done … trashed=1` |

After: `G:\My Drive\Szuflada Test\2026-12-21` holds only the four real meetings
(`… — Lina Sokol`, `… Andrzej Holoj …`, `… gildia hub plany q1 part1/part2`), and the list starts with
„Lina Sokol”. Deleted: `beep.mp3` (push to `/sdcard/Music`, removed). Nothing that existed before the
tests was touched — the call meeting's file name was restored beforehand (`… — Lina Sokol.m4a`).

## E2E cycle (record → pause/resume → stop → topic → upload → rename → refresh → delete)

All on the Moto, 1.9.19 (214), log `diag/rec.log`:

```
20:10:21.741 start.request id=b7f78e0e-108b-4eb0-bc1a-8b182944ad7f phase=STARTING
20:10:34.640 pause.request id=b7f78e0e-… phase=RECORDING
20:10:34.767 pause.done id=b7f78e0e-… elapsed=12458
20:10:42.528 resume.request id=b7f78e0e-… phase=PAUSED
20:10:52.629 finalize.mux id=b7f78e0e-… ok=true frames=1050 size=187929 dur=22400 err=-
20:10:52.657 queue.run due=1 types=UPLOAD_AUDIO
20:11:05.123 topic.apply id=b7f78e0e base=2026-12-21_20-10_20-10 — E2E rows=1 plan=1
20:11:05.126 queue.run due=1 types=APPLY_TOPIC
20:11:12.832 topic.exec id=b7f78e0e plan=1
20:11:20.153 topic.base id=b7f78e0e now=2026-12-21_20-10_20-10 — E2E
20:11:23.110 state.push id=b7f78e0e result=Published
```

- Recording with a pause inside: wall 20:10:21 → 20:10:52 = 31 s, pause 20:10:34.8 → 20:10:42.5 = 7.7 s
  → audio 22.4 s = `dur=22400`; timer 00:08 → 00:12 (paused) → 00:18 after resume.
- Topic `E2Etemat` → Drive `2026-12-21_20-10_20-10 — E2Etemat.m4a`; card showed `00:22`, `Odsłuch z Dysku`.
- Rename from the card (Zmień temat → `E2Etemat 2`): `20:11:56.035 topic.apply` → `20:12:05.538 topic.exec` →
  `20:12:15.347 topic.base` → Drive `2026-12-21_20-10_20-10 — E2Etemat 2.m4a`; after a library refresh
  the list still showed `E2Etemat 2`; `state.push Published` (ver 3).
- Delete (alsoDrive): `20:13:10.159 delete.done mid=b7f78e0e … alsoDrive=true trashed=1` — row gone,
  file gone from the day folder; banner „Usunięto spotkanie i przeniesiono pliki na Dysku do kosza.”

## Left open (noticed during the pass)

- `notice.put id=call-202 before=Lina Sokol after=Lina Sokol Test R2 R3` keeps appearing on pulls: the
  state document `1sx4lhI3` (ver 22, rev 32) still carries the test topic `Lina Sokol Test R2 R3`,
  while the phone reads `Lina Sokol` from the Drive file name. The list and the card show
  `Lina Sokol` (no banner on the card); the doc needs to converge when the BOOX is refreshed /
  renamed back during the update.

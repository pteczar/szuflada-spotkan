# 1.9.17 (212) — rename on a synced meeting is no longer reverted by a concurrent import (#27)

Moto g200 5G, 2026-12-21, app 1.9.17 (212).

## `rename-list.png`

Library list after the fix, with the test call meeting back on its original topic `Lina Sokol`
(`21 grudnia 2026 · 16:23–16:31 · 08:31`). The banner reads `Biblioteka jest aktualna.`

## What was tested (log from `diag/rec.log.1` / `rec.log`)

The bug was a race: `saveTopic` → queue `APPLY_TOPIC`, and a refresh that was already running
overwrote `topic` with the still-old Drive file name (`import.renamed`) before the queue renamed
the file. Reproduced by saving a topic while the list refresh was in flight:

```
19:27:40.834 topic.apply id=call-202 base=2026-12-21_16-23_16-31 — Lin rows=1 plan=1 modes=AUDIO:INHERIT
19:27:40.834 topic.enqueue id=call-202 plan=1
19:27:40.836 queue.run due=1 types=APPLY_TOPIC
19:27:42.266 import.file base=2026-12-21_16-23_16-31 — Lina Sokol Test R2 mid=call-20261221_161016
                (no import.renamed here: pendingTopicRenames > 0, import does not overwrite)
19:27:50.207 topic.exec id=call-202 plan=1
19:27:58.519 topic.base id=call-202 now=2026-12-21_16-23_16-31 — Lin
19:28:02.154 state.pub id=call-202 ... remoteTopic=Lina Sokol Test R2 localTopic=Lina Sokol Test R2 R3 ...
19:28:04.410 state.push id=call-202 result=Published msg=
```

Drive file after the queue: `2026-12-21_16-23_16-31 — Lina Sokol Test R2 R3.m4a` (G: listing).

## The other direction still works (pending == 0)

A rename made outside the app (G: rename of the file) is still imported:

```
19:28:53.572 import.file base=2026-12-21_16-23_16-31 — Lina Sokol Test R2 R3 EXT mid=call-20261221_161016
19:28:53.576 import.renamed mid=call-20261221_161016 base=2026-12-21_16-23_16-31 — Lina Sokol Test R2 R3 EXT
19:29:39.988 import.file base=2026-12-21_16-23_16-31 — Lina Sokol mid=call-20261221_161016
19:29:39.991 import.renamed mid=call-20261221_161016 base=2026-12-21_16-23_16-31 — Lina Sokol
```

## Code

- `drive/ImportRenameRule.kt` — pure decision (APPLY / DAY_FOLDER_ONLY / NONE) for an import over
  a known `mid`; unit tests in `drive/ImportRenameRuleTest.kt` (8 cases, incl. the log fixture).
- `DriveRepository.importFromDrive` — skips the topic/baseName overwrite while
  `operationDao().pendingTopicRenames(mid) > 0` (day folder still updated); `"MANUAL"` replaced by
  `TopicMode.USER.name` (both in the known-mid branch and for fresh imports).
- `DriveNames.baseNameFor` — treats the legacy `"MANUAL"` value as `USER` (`LEGACY_TOPIC_MODE`), so
  rows written by older builds derive the name from the topic without a DB migration.
- Tests: 309 / 0.

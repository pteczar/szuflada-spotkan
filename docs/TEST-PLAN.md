# Test plan after state synchronisation (2026-12-08)

Starting version: **1.3.44 / 64** (SHA from `release/Szuflada-spotkan.apk.sha256`).
Goal: check what was left without evidence after the A07 fix — in order from the most dangerous.

## T1 — A07 regression on 1.3.44 (duplicates + playback read)

**Why:** duplicate cleanup is new and may take away a copy that the second device is still using.

1. Motorola: open the 13:18 meeting, move to ~0:20, start and stop playback.
2. Check the Motorola log: `state.write` (the version grows) and `state.dedupe trashed=…` — if they are there, the duplicates were sent to the trash.
3. BOOX: refresh, open the same meeting.

**Passed when:** the BOOX shows the position from the Motorola (±2 s) and there is no read error.

## T2 — Topic conflict: does the user see the choice

**Why:** the logs had `conflicts=5`, and I never saw the selection window. A conflict entry without a window = a dead end.

1. BOOX: turn off the network (`svc wifi disable`, `svc data disable`).
2. BOOX: change the topic of the 13:18 meeting to "Test konfliktu B".
3. Motorola: change the topic of the same meeting to "Test konfliktu A" and wait for the send.
4. BOOX: turn the network on, refresh.

**Passed when:** a selection window appears (local/remote topic) or a consciously adopted "newer wins" rule — but then it must be visible that the topic changed.
**Not passed when:** the topic stays old and nothing informs the user.

## T3 — A05: send queue without "Ponów wysyłkę"

**Why:** two entries hung as "waiting to be sent" despite a network; the cause was not established.

1. Motorola: record 20 s of a meeting, finish.
2. Do not touch the screen for 3 minutes.
3. Check whether the entry moved to sent by itself and whether the file is on Drive.

**Passed when:** sending starts by itself in ≤2 min. **Not passed:** "Ponów wysyłkę" has to be clicked.

## T4 — PDF the other way round

**Why:** generating and sharing a PDF from the application was never checked end-to-end.

1. Motorola: a meeting with a transcript → generate a PDF note.
2. Share it to any application (e.g. Files/Gmail).
3. Check whether the file has content, is not empty and has a sensible name.

**Passed when:** the PDF opens and contains the transcript/summary.

## T5 — A12/A13: content search

1. In a meeting with a transcript, type in the search a phrase that is certainly in the text (e.g. "kurwa" from the 81-minute recording).
2. Check whether the result leads to the right place (time).

**Passed when:** the hit shows the fragment and the time.

## T6 — A14: long recording on the device

1. Check the 81-minute meeting in the application (`2026-12-02_17-50`): does the card show ~1:21 and is the transcript attached after a refresh.

**Passed when:** the duration agrees with the file, the transcript is visible without manual adding.

## What this plan does NOT cover

- A "live" test of a 90-minute recording (it takes longer than a session; we have evidence from the computer).
- macOS (no hardware).
- The contrast of the disabled button (A15) — a visual, not functional, fix.

---

## Results (2026-12-08, after cleaning, version 1.3.45 / 65)

### T1 — PASSED
Fresh installation, both devices connected to the new `Szuflada Test` folder:
- The Motorola recorded 00:53, topic "Czysty", file on Drive: `2026-12-08_15-32_15-33 — Czysty.m4a` (443 kB).
- Watcher: transcription in 32 s, TXT next to the recording, the application attached it after a refresh.
- Motorola: pause at `00:35` → BOOX after a refresh: **"Wznów od 00:35"**. The position carries over on clean data.

### T2 — PASSED (1.3.53)
Run: BOOX offline (`cmd wifi set-wifi-enabled disabled`), topic change to "KonfliktB3"; Motorola changes to "KonfliktA3" and sends; BOOX returns to the network and refreshes.

Result: **no selection window**. BOOX published its own name and overwrote the remote one — the Motorola after a refresh shows "KonfliktB3", and "KonfliktA3" disappeared without a trace. `state.pull conflicts=0`.

This is a real defect: two people change the name, one disappears quietly. The `To urządzenie / Drugie urządzenie` window in `MeetingScreen` exists, but it never fires, because the conflict is not detected at publication (the reference point can equal the local write).

**To fix:** publication must first compare the remote state with the last applied one and, on a difference, show a choice instead of overwriting. A simpler and honest alternative: a persistent message "temat zmienił się na innym urządzeniu — dotknij, aby wczytać".

#### What was done under T2

1. **The topic conflict is detected and saved** — `state.conflict … {"topic":{"local":…,"remote":…}}`.
   Previously the merge did not see the dispute, because the reference point could equal the local write.
2. **The banner "Temat zmieniono na innym urządzeniu" + "Było: <nazwa>"** with **Cofnij** / **OK** buttons.
   Confirmed on the BOOX: the banner showed "Było: FinalA", `Cofnij` restored the name, the banner disappeared,
   the message "Przywrócono nazwę: FinalA", and the change went to Drive (`Published`).
3. **An unresolved conflict is no longer deleted** by a state fetch — previously one refresh
   removed the trace of the dispute and the window never appeared.
4. **The "Dwie pozycje odsłuchu" window stays with the positions** — for the topic a banner is used, because that window
   would talk about seconds during a dispute about a name.

Known limitation: the remote read can be stale (the log showed `after=SporA` when Drive already had "FinalA"),
so the "Było:" description may show the value from one change earlier. The entry does not lie about the fact of the overwrite,
but it can be one step behind.

### T3 — PASSED (1.3.53)

A 44 s recording → file on Drive in ~30 s without touching "Ponów wysyłkę" (previously entries hung despite a network).
A bug was also found and fixed along the way: **the file name did not contain the topic given after stop**, because the name
was calculated at the moment the send was ordered. Now it is calculated from the current topic: `2026-12-08_16-42_16-43 — NazwaTest.m4a`.

### T2 — design decision (second opinion: gemini-4-neon)

Neon broke it down into two different phenomena, and that is the crux:

1. **Sequential editing** (device B fetched A's state and then changed it) — **is not a conflict**.
   A modal on every such change would ruin the UX. But "the loser does not know they lost" is a real problem.
   Solution: a non-blocking banner — "Temat zmieniony na [tablet] (było: X)" + **Cofnij**.
2. **A real conflict** (both sides changed without seeing each other) — here a selection window makes sense, but only
   when the field is locally "dirty" (`dirty = true` since the last successful sync).

Specific recommendations that I adopt:

- **Per field: `{value, updatedAtMs, deviceId, fieldRev}`** instead of one `revision` for everything — ~20 lines,
  and a topic edit on the phone and a summary edit on the tablet stop getting in each other's way.
- **CRDT / vector clocks rejected** — with 2 devices and 4 text fields it is cost without gain.
- **Return after a long offline = a full re-merge**, not replaying the operation queue (the queue drifts).
- **The file name is a derived field** — it never takes part in a conflict, it is generated from the topic.
- **Write the JSON before renaming the file**, never the other way round.
- **A risk not visible from the UI: a write race.** Drive v3 does not guarantee an atomic lock, `If-Match` is sometimes
  ignored on content upload. After a write you must check whether `version` grew by exactly 1; if not
  — re-read and re-merge. (This explains some of today's miracles with "Published" without a content change.)
- **Clocks:** an e-ink tablet after a long offline can have a shifted time, and the LWW of the playback position depends on
  the clock — with a large drift it is worth rejecting `updatedAtMs` from the future.
- **Errors that MUST be visible:** expired authorisation, no space (risk of losing a recording), an unresolved
  conflict, a permanent audio send error ("nagranie tylko lokalnie"), a missing audio file for a meeting.
- **To the log:** no network, timeouts, 5xx/429, a JSON write race, skipped sanity guards.

To do after the meeting: a `dirty` field + `fieldRev` in the state, a "zmieniono na innym urządzeniu" banner with undo,
`version+1` verification after a write.

### T4 — NOT APPLICABLE (badly worded in the plan)

The application **does not generate** PDFs. The "Notatka PDF" section accepts a file from Drive or a note shared
from BOOX Notes (A11) — there is no `PdfDocument`, export or `ACTION_SEND` in the UI in the code. PDF/e-mail export
with the "Zabawne nazwy" option is described in a separate document `FEATURE-PARTICIPANTS-AND-EMAIL.md`, i.e. a separate, not yet
implemented feature. The test "generate a PDF from the application" had nothing to check — I am removing it from the plan
as a wrong assumption, not as a failure.

### T5 — PASSED

Typing a phrase in "Szukaj w treści transkryptów" filters the library to meetings whose transcript contains
the searched content (checked on a 46 s recording: the filter narrowed the list to one meeting). The card shows the transcript
with a time (`00:00 — Dziękuję.`) and the "Wybrane fragmenty" section.
Caveat: I did not check highlighting of the hit in a long transcript — with a short recording there is nothing
to highlight.

### T6 — UNDECIDED

After clearing the data the 81-minute recording is no longer in the library (it lies in `Szuflada Test — ARCHIWUM`).
The evidence from the computer stays: 81 min → 4639 s of transcription (0.95×). The "on the device" test requires recording
that length again — to be planned separately.

### Regression after the changes — PASSED (1.3.54)

After all the fixes, checked again from scratch:
- BOOX after a refresh sees all meetings (`NazwaTest`, `TestKolejki`, `FinalA`).
- Motorola pauses at `00:29` → BOOX shows **`Wznów od 00:29`**.
- A regression of our own was found and fixed: keeping the conflict entry (for the banner) blocked the position import —
  the BOOX stayed at `00:00` despite a fresh state. Now the position always comes from Drive, and the topic dispute lives
  separately in a message on the card.

### T2 — what is still left (found at the end)

The last run on 1.3.54 gave the BOOX "Published" **without a conflict** and without a banner, although both devices
changed the topic independently. The log has no `state.conflict` or `notice.put`, and earlier with an identical
setup the conflict did appear.

The common cause of both symptoms (no conflict and the misleading "Było:") is a **stale read of the state document**:
- once the read returned `FinalA` when Drive already had `Final2A` (log `after=SporA` with `FinalA` on Drive),
- with such a read the merge sees "the remote did not change" and quietly takes the local one, so no conflict arises.

To check in the next session, in this order:
1. Log on every `state.push`: `fileId`, `version`, `modifiedTime` and a digest of the document content that
   the application has just read. Compare with what is on Drive (Drive for Desktop shows `modifiedTime`).
2. Check whether there are **two copies of the document with the same name** for the meeting — the read takes the newest
   by `modifiedTime`, but if Drive returns the list with a delay, the "newest" may be old.
3. Only then touch the conflict logic — without a fresh read no rule will work correctly.

### T2 — final diagnosis (17:05, 1.3.55)

The `state.pub` log from the moment of the send: `ver=14 mt=2026-12-08T15:55:16Z remoteTopic=Final2B localTopic=Final2B baseTopic=Final2B`.
So at the moment of sending **all three values were already the same** — there was nothing to resolve.

That closes the puzzle: it is not about a stale read, but about **order**. The send queue starts by itself as soon as
the network returns, and publishes the local state **before** it manages to fetch someone else's. Two devices do this independently,
so the result depends on who writes last — and a conflict appears only when the read during the send
manages to see someone else's write.

**Conclusion to implement (next session):** one synchronisation "tick" instead of two independent paths:
1. fetch all state documents,
2. merge (3-way) in memory,
3. push **one** merged version per meeting,
4. only then rename files and publish the summary.

As long as fetching and sending are separate, every conflict rule will work randomly — depending on what
the send manages to read.

## T2 — PASSED (1.3.62 / 82), device evidence

Scenario: BOOX offline changes the name to `AAA`, Motorola changes to `BBB` and publishes, BOOX returns to the network.

What the devices and logs showed:

| Step | Evidence |
|---|---|
| Dispute detection | `state.pull … conflicts=1`, `state.conflict {topic:{local:AAA, remote:…}}` |
| The local name does NOT disappear | the BOOX card shows `AAA`, banner: "Ta nazwa jest inna na drugim urządzeniu / Tam: Final2B" |
| Sending paused | `state.push … result=Conflict` — nothing overwritten silently |
| Human choice | **Użyj tamtej** / **Zostaw moją** buttons |
| Effect of the choice | `Wczytano nazwę z Dysku: Final2B`, topic on the card `Final2B`, the banner disappears |
| Publication of the choice | `state.push … result=Published` |
| The other side | the Motorola got the same banner, after "Użyj tamtej" it converged to `Final2B` |

The fixes that made this possible:
1. **A topic conflict does not write the remote name into the database** — `merge.state` was applied despite the dispute, so
   the local name disappeared although the log showed a conflict. Now, on a dispute, the local one goes into the database, and the remote
   one waits for a decision.
2. **On a dispute we do not touch the reference point** (`saveRegistry` skipped) — otherwise the next send considered
   the local name agreed and overwrote someone else's without asking.
3. **A saved topic conflict survives a refresh** — `applyState` clears `conflictJson` when importing the position,
   which killed the buttons (the choice had nothing to resolve). The topic conflict is preserved.
4. **The banner has two versions**: `CONF` ("inna na drugim urządzeniu", choice) and `SEQ` ("zmieniono na innym
   urządzeniu", undo). The display filter depends on the kind — previously it compared the wrong value.
5. **A failed choice is visible** — "Nie udało się wczytać nazwy z Dysku…", instead of a false "Wczytano".

### What is still unresolved

The reference point ("base") is sometimes contaminated, so after resolving a conflict another change by one side
can overwrite the other's choice without a new dispute (`base == remote` → "the local one is the change"). It is the same
housekeeping problem as before: fetching and sending are not one cycle. To be done separately.

### Found after T2: a duplicate recording on Drive (the main reason for "jumping" names)

A read of the Motorola's library (`refresh.mid`) showed **two audio files for one meeting**:

```
2026-12-08_16-42_16-42 — Final2B.m4a = 1wF_uEYk / fe35fcfd / AUDIO
2026-12-08_16-42_16-42 — Baza.m4a    = (drugi, ta sama godzina)
```

Both carry the same `mid`, with different names. The import reads the topic from the file name, so the card shows
`Final2B` one moment and `Baza` the next — depending on which file wins in the scan. This explains all of today's
"jumping" names and some of the conflicts that looked like a merge error.

To fix next:
1. `applyTopic` must rename **all** files with the given `mid`, including those not linked in the database
   (today the plan comes from DB rows, so an orphaned copy stays under the old name).
2. Sending must not create a second audio for a meeting that already has a `mid` — check before `reserveFileId`.
3. Cleanup: on a refresh, if there are two audio files for a `mid`, keep the newer one, mark/clean up the older one.

### Time rule for the topic (1.3.63)

Topic merging did not look at `topicUpdatedAtMs` — only at the reference point, so an older change could
overwrite a newer one after any contamination of the database. Now: a difference > 2 s → the newer one wins, below → a conflict
and a human decision (protection against skewed e-ink clocks).

### The rename does not reach Drive — NEW BUG, open (1.3.66)

Symptom: a topic change in the application works locally (the card shows the new name), but the files on Drive stay
under the old one. Evidence from 1.3.66: `topic.apply id=fe35fcfd base=2026-12-08_16-42_16-43 — Dia rows=3 plan=2
modes=AUDIO:INHERIT,SUMMARY:INHERIT,TXT:CURRENT` — the plan is built (2 files to rename),
and on Drive there is still `2026-12-08_16-42_16-42 — Baza.m4a` and `.podsumowanie.md`.

So the entry into `applyTopic` works, and what breaks is **the execution of the `APPLY_TOPIC` operation in the queue**
(`UploadQueue.applyTopic`): no `state.push` entry, no rename. To check in this order:
1. Does the `APPLY_TOPIC` operation reach `operation` (log in `enqueueApplyTopic`).
2. Does `processDue` see it (`due(now)` — is `nextAttemptAtMs` not in the future).
3. Does it not end as `Outcome.Failed` on a name collision — the Motorola has a different `baseName`
   (`…16-42_16-43`) than the file on Drive (`…16-42_16-42`), so the collision is real.
4. Does `queue.processDue()` start at all after a topic change (no network? no permissions?).

An additional note: the same recording has **two different base names** on Drive (`16-42_16-42` and `16-42_16-43`),
which confirms the duplicate problem described above.

Withdrawn: an attempt to rename in `applyTopic` also files outside the database (folder listing) — after it the names
stopped arriving even more, so I went back to the version with the plan from the database and a separate `topic.apply` log.

### RESOLVED: the rename did not reach Drive (1.3.69 / 89)

The cause was in the queue query: `ORDER BY createdAt LIMIT 20` — with a backlog of 20+ sends
(`UPLOAD_SUMMARY`, `UPLOAD_AUDIO`) the `APPLY_TOPIC` operation **never entered the batch**.
Hence "the change works locally, the file on Drive stays under the old name".

Fix: a priority in SQL —
`ORDER BY CASE type WHEN 'APPLY_TOPIC' THEN 0 WHEN 'SYNC_PLAYBACK' THEN 1 WHEN 'MOVE_FILE' THEN 2 ELSE 3 END, createdAt`.

Device evidence after the change:
- `topic.exec id=fe35fcfd plan=2` (previously only `topic.enqueue`, never `exec`),
- on Drive `2026-12-08_16-42_16-43 — SqlPrio.m4a` and `… — SqlPrio.podsumowanie.md`,
- the old `… — Baza.m4a` disappeared (renamed in place, not copied).

Separately left to clean up: `2026-12-08_16-42_16-42 — Baza.txt` — the file belongs to the second, duplicated
base name of the same recording (see the section about duplicates).

### T2 — the "Zostaw moją" variant: NO conflict occurred, the newer name was reverted (23:2x, 1.3.71)

Run: both devices on `SqlPrio` → BOOX offline changes to `WariantB` → Motorola changes to `WariantM`
and publishes (`state.push result=Published`) → BOOX turns the network on and refreshes the card.

Expected: a conflict (both sides changed) → banner → "Zostaw moją".
Actually: `state.pull … conflicts=0`, the banner did not appear, and on the BOOX `WariantB` remained.

The logs explain why:
```
BOOX state.pub id=fe35fcfd fid=11lMWIr ver=80 mt=…22:21:39Z remoteTopic=SqlPrio localTopic=WariantB baseTopic=WariantB
BOOX state.write … ver=81
MOTO state.pub id=fe35fcfd fid=11lMWIr ver=76 mt=…22:15:12Z remoteTopic=SqlPrio localTopic=SqlPrio baseTopic=SqlPrio
```

Two facts:
1. At the moment of publication the BOOX read the document with `remoteTopic=SqlPrio` — that is, **the `WariantM` change from the Motorola
   disappeared from the document**, pushed out by another whole-state write.
2. The `baseTopic` on the BOOX was already `WariantB` **before** publication, so the merge considered the local name
   agreed and had nothing to report.

Conclusion: as long as every write sends **the whole** state from a local, possibly stale image, the last writer
wins, and a dispute does not arise — because at the moment of merging both sides already see their own value as the base.

To do (the next block, not cosmetics):
- one sync pass: fetch → merge → push **one** merged version → rename/summary, without
  separate publish/pull paths;
- update the reference point (`baseTopic`) **only** after a confirmed write of the merged version, never after
  a local change;
- publish a field only when it actually differs from the read document (per field `updatedAtMs`),
  instead of sending the whole document from the local image.

### Rebuild of state writing (1.3.72 / 92, then 1.3.73 / 93) — 23:2x–23:4x

Three changes in the publication path, all because of the earlier silent revert of `WariantM`:

1. **A fresh read right before the write** (`state.fresh`) — between the read and the write the second device could
   append a change; a write "from memory" reverted it without a trace.
2. **No write without changes** (`state.noop`) — the document is not rewritten when the merged state equals the one
   that already lies on Drive. Confirmed: `state.noop id=fe35fcfd ver=86`, `ver=91`.
3. **A rename publishes the state** — `applyTopic` in the queue only renamed files, and the state document was written
   only by the playback sync (`syncPlayback`). Until then the second device saw the new file name,
   but not the new topic. Now `applyTopic` ends with `publishSnapshot` (`topic.pub.conflict` on a dispute).

In addition, fetching before sending now covers `APPLY_TOPIC`, not only `SYNC_PLAYBACK`.

**Convergence works:** after installing 1.3.72 both devices showed `WariantB` without a banner, and the Motorola
wrote `state.noop` instead of rewriting the document.

**Open (to check after the owner returns):** after the `OffB`/`OffM` run the BOOX in the publication log
had `localTopic=OffM`, but the card and the list showed `OffB` — it has to be established whether this is an unrefreshed screen
or another row of the same meeting (the database sometimes had two entries with the same time). To check
`state.doc` for `fe35fcfd` on the BOOX: no entry in this batch (the document was skipped as `unknown`).

### Another T2 run (1.3.74 / 94) — progress and a new blocker

State before the test: both devices converged on `OffB`; the Motorola got the banner
"Temat zmieniono na innym urządzeniu" (SEQ) — so the overwrite **is no longer silent**.

Run: BOOX offline → `TestB`; Motorola → `TestM` and publishes
(`state.pub … remoteTopic=OffB localTopic=TestM …`, `state.push result=Published`); BOOX turns the network on.

What worked:
- `topic.base id=fe35fcfd now=…` — the queue **merges first**, then calculates the names from the current topic,
- `topic.exec plan=3` — three files renamed (audio, summary, txt),
- `state.push result=Published`,
- the banner "Temat zmieniono na innym urządzeniu / Było: TestB" — the change is visible.

What did not work: instead of `TestM` the BOOX showed **`Final2B`**, and the files on Drive were renamed
to that name (`…16-42_16-42 — Final2B.m4a/.txt/.podsumowanie.md`).
So it merged with a **stale copy of the state document** — for this `mid` there is more than one
document on Drive (`1upPcQ3S`, `1_MK98Yo`, `11lMWIr`), and each device reads a different one.

Next step (blocks further T2 tests): **one state document per meeting**.
1. On a read, choose the newest by `modifiedTime`, not the first found.
2. After a successful write, send the remaining copies with this `mid` (the older ones) to the trash.
3. Write `state.dedupe mid=… keep=… trash=…` in the log so it is visible what was closed.

### T2 — WORKS (1.3.76 / 96, SHA `35cdb34f58d9ef71`)

The chain that is finally consistent — a rename on the Motorola:

```
topic.base id=fe35fcfd now=2026-12-08_16-42_16-43 — Czy…     ← nazwa liczona z AKTUALNEGO tematu
topic.exec id=fe35fcfd plan=2                                 ← pliki przemianowane
state.pub … remoteTopic=Final2B localTopic=Czysty1            ← scalanie widzi cudzą wartość
state.push result=Published
```

On Drive: `2026-12-08_16-42_16-43 — Czysty1.m4a` and `.podsumowanie.md`.
BOOX after a refresh: topic `Czysty1` (it accepted the newer change) + the banner "Temat zmieniono na innym
urządzeniu / Było: TestB" with `Cofnij` — so the overwrite is visible and reversible.

The three fixes that produced this:
1. **the file name calculated from the topic, not from the remembered `baseName`** — the old base name came back on
   every send and reverted a fresh change (`DriveNames.baseNameFor`),
2. **the queue merges before renaming** — the order no longer carries a name from several minutes earlier
   (`topic.base` shows the name from the database after merging),
3. **the newest copy of the state document** — the registry could point at an older copy, so the device read
   the state from before the change (`state.newer`).

Open: the "Zostaw moją" variant (CONF) — with the newer time rule a conflict arises only on a tie
(difference < 2 s), so testing it requires two changes in the same second or a reverted BOOX clock.

### Attempt at "Zostaw moją" — the tie was not hit (1.3.76 / 96, 00:00:58)

Method: both devices on `Czysty1`, dialogues prepared (BOOX `ZostB`, Motorola `ZostM`),
a write in the same second (`date` = 00:00:58).

Result: the BOOX got the **SEQ** banner "Temat zmieniono na innym urządzeniu" (so it considered the Motorola's change
newer), not a selection window. `ZostM` on the Motorola, `ZostB` stayed on the BOOX until the merge.

Conclusion: the time difference came out larger than 2 s — two `adb shell input tap` go one after another
with ~1–2 s of overhead, so "the same second" does not mean "the same millisecond range".

To test "Zostaw moją" tomorrow, in one of two ways:
1. **a debug hook**: in the test build a "wymuś remis" button setting `topicUpdatedAtMs` to the value
   from the document — the most reliable, because it does not depend on dexterity,
2. **a unit test on `merge`**: two different topics with the same stamp → `conflict.topic != null`,
   plus a unit test of `resolveConflict(useLocal = true)` on a row with `conflictJson`.

Note: the UI branch "Zostaw moją" itself was already clicked once before (1.3.62, when a conflict arose
still with `base == null`) — but after the time rule change it was not repeated.

## Block 2026-12-09 (morning) — the time rule as code + housekeeping

### Dispute rule in a separate object (1.3.77 / 97, SHA `cddab4ad2720c376`)

`TopicMergeRule.decide(...)` in `drive/TopicMergeRule.kt` — one place that says who wins the topic:
the newer stamp wins, an empty topic is "no opinion", and a difference smaller than 2 s is a tie (ASK).
`AppDataStore.merge` uses this rule instead of its own `when`.

Unit tests `TopicMergeRuleTest`: **7/7**, coverage:
- a newer remote / local change → the right side wins,
- the same time → `ASK`,
- a difference of 1.5 s → `ASK`, 2.1 s → it decides,
- an empty field → no opinion (both sides),
- the same name → no dispute.

This closes the missing evidence for a tie: the rule is checked by a test, not "by eye".

### A name without files also goes to Drive (1.3.78 / 98, SHA `5f6d5147fa59b878`)

`applyTopic` with an empty plan ended quietly. Now it publishes the state, so a meeting without files
on Drive also passes the topic to the second device.

### Device evidence (BOOX, 1.3.78)

```
topic.base id=f4935ae1 now=2026-12-08_16-38_16-38 — Bez…
topic.exec id=f4935ae1 plan=3
state.pub  … remoteTopic=TestKolejki localTopic=BezPlikow
state.write fid=1X9cMs-k ver=9
state.push result=Published
```
On Drive: `2026-12-08_16-38_16-38 — BezPlikow.m4a`, `.txt`, `.podsumowanie.md`.

### Tie works (1.3.79 / 99, SHA `b7536d30c7e6b20c`)

Two topic writes in the same second (`12:00:20`, both `input tap` in one command):

```
MOTO state.pub … remoteTopic=StarB localTopic=StarM baseTopic=StarM
MOTO state.conflict id=f4935ae1 what={"topic":{"local":"StarM","remote":"StarB", …}}
MOTO state.push result=Conflict
```

So with a difference below 2 s the merge **asks the human** (`ASK`), instead of deciding quietly — this is exactly
the branch that was missing. The rule additionally has 7 unit tests.

### Found and fixed along the way

**The dispute banner did not appear, because the publication path saved the dispute as an ordinary "change from the other
side" (`KIND_SEQ`).** The SEQ banner is filtered when the previous name equals the current one — and on a dispute
the local name stays, so the message disappeared. Now the conflict saves `KIND_CONF`, i.e. the version
"Ta nazwa jest inna na drugim urządzeniu" with the **Użyj tamtej / Zostaw moją** buttons.

To be confirmed on the device after installing 1.3.79 on the Motorola (during the recording I did not install it —
it would have interrupted T6).

## T6 — PASSED on the device (1.3.80, 2026-12-09)

A **59 min 41 s** recording on the Motorola (11:39:36 → 12:39:09), including a real conversation from a meeting.

| Step | Evidence |
|---|---|
| Stop and finalisation | the card "9 grudnia 2026 · 11:39–12:39", "Na tym urządzeniu · oczekuje" |
| Topic after stop | `topic.apply id=ac894604 base=2026-12-09_11-39_12-39 — Dlu…` |
| File on Drive | `2026-12-09_11-39_12-39 — DlugieTest.m4a`, **29 358 291 B** (≈61 min by `bytes/8`) |
| Published state | `state.push id=ac894604 result=Published` |
| Watcher | picked up the file (a 60-minute transcription takes longer than the block) |

## Why "Zostaw moją" was still not clicked — the numbers

The `state.pub` log with the new markers shows how much time there really was between the writes:

```
state.pub id=f4935ae1 … remoteTopic=KonfM localTopic=Diag baseTopic=Diag
  localTs=1796816873156 remoteTs=1796816644246 baseTs=1796816869150
```

The `localTs - remoteTs` difference = **228 910 ms (3 min 49 s)** — far outside the 2 s tolerance.
Earlier attempts "in the same second" also gave ~4–5 s, because one `adb shell input tap` on the BOOX
takes ~2 s. Physically it is impossible to trigger a tie through this channel.

Conclusion: **the conflict is not reachable by accident** — only by a real parallel edit
or a hook. To do: a "wymuś spór" button in the test release (it writes `topicUpdatedAtMs` from the document
into the local row) **or** a rule change: a conflict when both sides changed the field since the last confirmed
merge (per-field "dirty"), and time only decides who was first — that was Neon's original
recommendation and it does not depend on dexterity or the clock.

In addition it is visible that `baseTs` (1796816869150) is almost equal to `localTs` — the reference point again
updated after the local change. It is the same problem as before: as long as the baseline updates on
every local change, "both sides changed" can never be detected.

## T2 — "ZOSTAW MOJĄ" VARIANT PASSED (1.3.86 / 106, SHA `f61fa2f741bbfc58`)

### What was wrong

The dispute did not arise, because the reference point (`appliedJson` in the registry) updated after **our**
write, and not after the read from Drive. After its own change the device considered it "already agreed",
so someone else's change won quietly. In addition the queue closed `APPLY_TOPIC` after a dispute, so
the new name did not come back to Drive without an extra click.

### What I changed

1. **The reference point = the last state read from Drive.** After a send the registry keeps the previous base
   (`base ?: remoteNow`), not its own write. That makes "the other side also changed" detectable.
2. **A pending rename as evidence.** `OperationDao.pendingTopicRenames` — if an `APPLY_TOPIC` is waiting
   in the queue, we know the local name is not agreed, regardless of the quality of the base.
3. **The rule `TopicMergeRule.decideWithBase`** (17 unit tests):
   - both sides changed relative to the base → **dispute** (the human decides),
   - only the remote one → remote, only the local one → local,
   - a pending local change while the document is older than the base → local (without threatening a dispute).
4. **After a human decision the write is forced.** `resolveConflict(useLocal)` sets the base to the remote
   state (`state.resolve.base`), so the merge sees only our change and publishes.

### Device evidence (13:2x–13:30)

```
MOTO  state.pub … remoteTopic=Diag localTopic=WalkaM4 baseTopic=WalkaM4
MOTO  state.push result=Published                     ← nowa nazwa na Dysku
BOOX  baner: "Ta nazwa jest inna na drugim urządzeniu / Tam: WalkaM4"
      przyciski: Użyj tamtej | Zostaw moją           ← spór, obie wartości zachowane
BOOX  klik "Zostaw moją" → "Zostaje nazwa: WalkaB"
BOOX  state.resolve.base id=f4935ae1 ver=42
BOOX  state.push result=Published
Dysk  … — WalkaB.m4a / .txt / .podsumowanie.md
MOTO  temat WalkaB + baner "Temat zmieniono na innym urządzeniu / Było: WalkaM4" (z Cofnij)
```

## T6 — the full chain closed

```
Dysk 2026-12-09_11-39_12-39 — DlugieTest.m4a   29 358 291 B
watcher 12:41:24 start → 13:29:27 gotowe (2883 s)
Dysk … — DlugieTest.txt
Aplikacja: karta "DlugieTest", 1:01:09, "Odsłuch z Dysku", import.file mid=ac894604…,
           sekcje Podsumowanie i Transkrypt, transkrypt z pieczątkami (13:00, 13:30, 14:00…)
```

## A15 — contrast of the disabled main action: fixed (1.3.87 / 107)

It was: white text on `BorderSoft` `#BABEB6` → **1.89:1**.
It is: a new colour `BorderDisabled` `#6A6F67`, white on it → **5.14:1** (requirement ≥3:1, for 14 sp text ≥4.5:1).

## Regression after the merge rebuild (1.3.87)

- Library: the cards 15:32, 16:38, 16:42, 11:39 (today's recording) visible on both devices.
- Playback position: a seek on the BOOX → `state.push result=Published`; the Motorola after opening the card
  shows **the same time 00:33** and the same topic `KonfB`.
- Queue: `queue.run due=…` without growing backlogs; `state.noop` instead of unnecessary writes.

## Checks 2026-12-09 in the afternoon (1.3.87 / 107)

### A13 — content search on a real transcript

- **Temat** mode + "Dlu" → finds `DlugieTest` (the earlier "Brak wyników" was my mistake:
  I was typing in a field with the **Treść** mode).
- **Treść** mode + "Dziekuje" (without diacritics — normalisation works) → finds `DlugieTest`,
  a "Transkrypt" chip on the row.
- **Gap:** touching the result opens the card from the top — no scrolling to the fragment, no highlighting,
  no hit counter. This went into implementation (worktree `wt-hit2`, branch `feat/a13-hit`).

### A06 — deleting a downloaded copy without a network

Pin: "Zachowaj offline" → "Odsłuch z urządzenia", button "Usuń pobraną kopię".
Without a network (`Network is unreachable`) touching "Usuń pobraną kopię" → **a refusal with a clear banner**
"Nie można potwierdzić, że nagranie jest …" + OK, the copy stays. This behaviour is correct:
the application does not delete the only copy when it cannot check Drive.

### Repo housekeeping

The repo was not under git (there was only `.gitignore`). Initialised, baseline `7a60415` (1.3.87).
Parallel work goes in worktrees: `wt-pdf` (A11), `wt-hit` (A12), `wt-hit2` (A13).

## Release 1.4.1 / 109 (SHA `93a06acf08cd08d1`) — A11, A12, A13

Parallel work in three worktrees, merged in `72bb88e`; a paragraph fix in `1.4.1`.
Unit tests: **162/162**.

### A12 — summary paragraph: WORKS on the device (BOOX)

A real 61 min transcript: a paragraph of **855 characters, 4 sentences**, above "Wybranymi fragmentami".
The first version produced one block of ~1200 characters (Whisper does not put full stops), so the following were added:
cutting sentences longer than **320 characters** at commas (pieces ≥80 characters), a paragraph limit of
**900 characters** while keeping a minimum of three sentences. Tests: `dluga wypowiedz bez kropek…`,
`akapit konczy sie kropka…` + 10 others.

### A13 — content hit: WORKS on the device (BOOX)

**Treść** mode + "Objective" → `DlugieTest` → after touching, the card opens **Transkrypt**,
scrolls to the first hit, the fragment on an olive background (`#DCE3CB`, contrast 12.5:1,
frame `#77815F` 4.1:1 — confirmed pixel-wise: ~2 thousand background pixels, 1226 frame pixels),
the bar **"Trafienie 1 z 14"**. Arrows ‹ ›: **1 → 2 → 3 z 14**. "Wyczyść filtr" hides the bar.

### A11 — PDF from Share: the screen and errors WORK, the assignment waits for a real share

- `am start … ACTION_SEND` with `file://` and `content://` (DocumentsProvider, MediaStore) →
  the screen "Udostępniono z innej aplikacji", the file name, "Plik PDF", the meeting list from the newest.
- The read ends with "Nie udało się odczytać pliku", because **`adb shell` cannot grant a URI grant**
  (it is not the URI owner) — this is a tool limitation, not an application one: the name
  fallback `notatka.pdf` from `PdfShareRules.FALLBACK_FILE_NAME` confirms that `queryDisplayName` got null.
- The success path has to be confirmed **with one gesture from BOOX Notes** (Udostępnij → Szuflada).
  The assignment logic is covered by 18 tests (`PdfShareRulesTest`).

### A11 — WORKS on the device (1.4.1, 14:15)

Przemek shared a PDF from BOOX Notes; the rest went by itself:

```
pdf.attach id=ac894604 name=Notebook-1.pdf replace=false
queue.run due=1 types=UPLOAD_PDF
refresh.mid id=ac894604 … files=Notebook-1.pdf=1Sshd1ea/ac894604/PDF
link.mid skip=ac894604 role=PDF existing=1Sshd1ea     ← powiązanie po mid, nie po nazwie
baner: "Notatka PDF przypisana do spotkania „DlugieTest"."
```

Drive: `Notebook-1.pdf` in `2026-12-09`. The card: the **Notatka PDF** tab with the file and zoom − / +.
The question "Temat z notatki PDF" (Propozycja: Notebook-1) → **Pomiń** leaves `DlugieTest`.
Conclusion from earlier attempts: `adb shell` will not grant a URI grant, so this path is confirmed only by
a real share from another application.

### A15 — enlarged font and a narrow window (1.4.4 / 112)

- Font 1.3 (MOTO): the "Podsumowanie" tab was cut to "Podsumow…", and after the change to a
  scrollable row with `titleMedium` — "Notatka PDF" went past the edge ("Notatka PD").
  After the change to `titleSmall` all three fit: `Podsumowanie` 40–369 px,
  `Transkrypt` 409–635 px, `Notatka PDF` 675–946 px at a width of 1080 px.
- A narrow window `wm size 800x1400` + font 1.3: the header with the player pushed the tabs
  and content off the screen (there was nothing to scroll with). Now the header has `heightIn(max = 60% wysokości)`
  and its own scrolling; the tabs and "Streszczenie" are visible and reachable.
- Device settings restored: `font_scale 1.0`, `wm size reset`.
- Open: TalkBack, keyboard navigation, switching tabs during playback.

## A10 — TXT from Drive: the "Taka jak nagranie" mode PASSED (1.4.8 / 116, SHA `d13a1e2e0aca2aa0`)

A run on the Motorola, new meeting `TestA10` (20 s of recording):

```
Wybierz plik TXT z Dysku → luźna-notatka.txt (83 B) → TestA10 → "Taka jak nagranie"
dialog: "Zamienić transkrypt? Spotkanie ma już transkrypt"
klik "Zamień"
txt.replace.trash fid=1jXXcPs-                     ← stara kopia do kosza Dysku
txt.assign.done id=d8f20422 fid=1-Yzocea name=2026-12-09_14-39_14-40 — TestA10.txt
baner: "Transkrypt "… — TestA10.txt" przypisany"
```

On Drive: the file disappeared from the library root, it is in `2026-12-09`, the name from the topic,
the content is the loose note. It is **the same ID** (`MOVE_FILE`, not a new upload) and **one parent**.

### Two defects found along the way (both fixed)

1. **An empty picker** — `LibraryScanner.recentFiles` required `viewedByMeTime != null`, and files
   created by the API and by Drive synchronisation do not have that marker. Now it fetches by
   `modifiedTime desc` and sorts in memory by `viewedByMeTime ?: modifiedTime`.
2. **Replacing the same transcript was impossible** — the name collision counted the file
   we are just replacing (first in the repository, then in the `MOVE_FILE` queue). Now
   a confirmed replacement excludes the replaced file from the collision, and the old copy goes to the trash
   **before** the move (the trash is reversible).

### A10 — three naming modes confirmed (1.4.8 / 116)

| Mode | Evidence from the log | Result on Drive |
|---|---|---|
| **Taka jak nagranie** | `txt.assign.done fid=1-Yzocea name=2026-12-09_14-39_14-40 — TestA10.txt` | file in `2026-12-09`, name from the topic, content of the loose note |
| **Zachowaj obecną** | `txt.assign.done fid=1qZtYhff name=surowa-nazwa.txt` | `surowa-nazwa.txt` in `2026-12-09`, name unchanged |
| **Własna nazwa** | `txt.assign.done fid=1RYJgVn3 name=Rozmowa o budzecie.txt` | `Rozmowa o budzecie.txt` in `2026-12-09` |

In every case: `txt.replace.trash fid=…` (the old copy to the trash), the banner
"Transkrypt "…" przypisany do spotkania …", the source file disappears from the library root.
It is **the same ID** of the file on Drive (`MOVE_FILE`), one parent — no new upload.

Observation: after the transcript replacement the desktop watcher generated `… — TestA10.txt` again
(the audio is still on Drive, and the transcript was "missing"). So there are two TXTs in the folder: the active

(`Rozmowa o budzecie.txt`) and an orphan — material for A09.

### A01 — permissions: microphone and notifications (1.4.9 / 117, SHA `1b95671d4bc4ccf5`)

- Motorola, `pm revoke … RECORD_AUDIO` → "Allow … to record audio?" → **Don't allow** →
  the card "Bez mikrofonu nie nagrasz spotkania" ("Zamknij", "Otwórz ustawienia"), no session.
- BOOX, `pm revoke … POST_NOTIFICATIONS` → the recording started **without a warning** that the bar
  would not show the recording. A banner with the "Włącz powiadomienia" button was added.
  After `pm grant` the banner disappears — checked. Permissions restored on both devices.

### A02 — Stop from the notification (1.4.10 / 118, SHA `2b50a68ad8db73df`)

BOOX, user gesture: notification "Nagrywanie spotkania" → arrow → **Stop**.
A 03:43 recording stopped, the question about the topic, topic `tematnowycalkiem`, file on Drive
`2026-12-09_15-15_15-18 — tematnowycalkiem.m4a` (1 833 800 B).

Along the way: the counter in the notification stood at `00:00:00` until the first refresh.
Replaced with the system chronometer (`setUsesChronometer`, `setWhen(now - elapsed)`), the text without
its own time. Checked with screenshots: `00:12` → `00:25` after 12 s.

### A09 — auto-linking a TXT from the day folder, part 1 (1.4.11 / 119, SHA `83bfa9fc5bf7a19c`)

Defect: the **"Dodaj transkrypt"** button always opened the "Dołącz transkrypt z Dysku" picker, although
`LibraryScanner.autoLink` can unambiguously attach a file lying next to the recording. Effect: the file
`2026-12-09_15-21_15-22.txt` lay in the folder, and the card showed "Brak transkryptu".

After the fix `MeetingViewModel.addTxt()` first tries auto-linking (one free pair for this
base name), and opens the picker only when there is no pair. Checked: card 15:21–15:22 →
"Dodaj transkrypt" → **"Transkrypt nie zawiera tekstu"** (the recording was silent, the file 66 B),
the library from "Brak TXT" to **"Transkrypt"**.

### A10 — a file already assigned to another meeting

An attempt to assign `2026-12-08_16-42_16-42 — KonfB.txt` (belongs to `KonfB`) to another meeting:
banner **"Ten plik jest już przypisany do innego spotkania. Jeden transkrypt…"** — behaviour consistent
with the "one TXT per meeting" rule, without a silent rewiring.

**To do in A09:** the extensions `.TXT` and `x.txt.gif`, two TXTs with the same name (a choice),
a file generated late, indicating an older meeting.

### A05 / A09 (continued) / A15 keyboard — 1.4.12 / 120, SHA `57d7911413d2243f`

- **A05 network** (BOOX): WiFi off → a 00:15 recording → the card shows **"Odsłuch z urządzenia"**
  and **"Ponów wysyłkę"**. After turning WiFi on the file went by itself: `2026-12-09_15-41_15-41.m4a` in the day folder.
- **A09 filters**: the TXT picker shows `WielkieLitery.TXT` (upper case OK), **does not show**
  `x.txt.gif`, shows the duplicate `… — kopia.txt`. With two files next to the recording, auto-linking
  took the unambiguous `…_15-39_15-39.txt`, and treated `… — druga.txt` as **a different topic**
  (a name with a topic), so there was no ambiguity. Test files deleted.
- **A15 keyboard**: `DPAD_DOWN`/`TAB` do not move to the list rows — the focus sits in the search
  field or on the container (`focused="true"` on the `View`), and `ENTER` opens the first meeting,
  so the focus exists but **is not visible on the screen**. A focus ring was added (`Modifier.focusRing`,
  2 dp in ink) on the rows and the recording banner — it will work when the focus gets there.
  **To do:** proper D-pad/TAB navigation through the list and the tab bar; a test with a physical keyboard.

### A11 — PDF note replacement PASSED (1.4.14 / 122, SHA `2e034a0983e6e1ee`)

User gesture: share `Akamai.pdf` to Szuflada, assign to `DlugieTest`, confirm the replacement.

```
pdf.replace id=ac894604 old=1Sshd1ea
pdf.attach id=ac894604 name=Akamai.pdf replace=true
queue.run due=4 … UPLOAD_PDF
refresh.mid base=… — Akamai.pdf=18B0mwiI/ac894604/PDF
```
On Drive: `Akamai.pdf` in `2026-12-09`, `Notebook-1.pdf` disappeared (trash). The card showed the question
about the topic from the **new** name ("Teraz: DlugieTest, Propozycja: Akamai") — "Pomiń" left the topic.

### PDF annotations — the preview was white, and it was not our fault

`Akamai.pdf` rendered on both devices as nothing but a grid of dots. It turned out that the page has
**248 `Stamp` annotations** (that is how BOOX Notes saves handwriting), and Android `PdfRenderer`
**does not draw annotations** — PyMuPDF on the desktop shows the handwriting, Android does not.

Added: `data/PdfAnnots.kt` (scanning the file in 1 MB chunks with an overlap at the boundary), a banner on
the card "Ta notatka ma odręczne pismo zapisane jako adnotacje PDF… otwórz plik w czytniku", a log
`pdf.annots`. Tests `PdfAnnotsTest` (4) — **188/188** in total.

### A16 — a pinned copy played offline (1.4.15 / 123, SHA `f5e16a461d10b26d`)

BOOX: "Zachowaj offline" on the 15:41 meeting → the library shows the chip **"Pobrano offline"**,
the card "Odsłuch z urządzenia". The application closed (`am force-stop`), WiFi off, a restart:
the card opens from Drive without a network, "play" plays from the copy — the counter `00:08 → 00:15`
out of 00:16, after a moment **"Wznów od 00:15"**. WiFi restored.

### A11 — handwriting in the note: two exits from the application

`PdfRenderer` does not draw annotations, so the card now has two buttons:

- **"Otwórz w czytniku"** — `FileProvider` (`…fileprovider`) + `ACTION_VIEW` with `application/pdf`;
  the system chooser showed Drive PDF Viewer, Files by Google, Gemini. In **Drive PDF Viewer the handwriting
  is visible** (confirmed by a screenshot: lines, arrows, "18:00", "22:00").
- **"Pokaż na Dysku"** — opens `drive.google.com/file/d/<id>/view` (with several Drive accounts
  it asks for the account).

### PDF annotations — a pop-up instead of a banner (1.4.16 / 124, SHA `bcb6568a42a73de5`)

The banner took up space on the card, so it was replaced with **a pop-up once per file** (`AlertDialog`):

- title "Pismo odręczne może być niewidoczne", content about the annotations and two exits,
- buttons **"Otwórz w czytniku"** (immediately `ACTION_VIEW` from the FileProvider) and **"Zamknij"**,
- remembered in `SharedPreferences` (`annotsShown_<fileId>`), so it does not come back on every entry,
- next to the file name a small **"i"** icon stays, which opens the same pop-up again.

Checked on MOTO: the pop-up on the first entry into the tab, after "Zamknij" and switching
tabs it **does not come back**, the "i" icon opens it again and it can be closed.

### Exclamation mark next to the note (1.4.17 / 125, SHA `e2872c65b6192c7e`)

The "i" icon suggested information, and here there is a problem — replaced with **"!" in a red frame**
(`SzufladaColors.Danger #8C2F1B`, 40 dp, 2 dp border). The TalkBack description:
"Uwaga: pismo odręczne może być niewidoczne". Checked: the exclamation mark is complete, not clipped.

### A15 — TalkBack (1.4.18 / 126, SHA `e1b3ca179ece61f7`)

TalkBack **is only on the Motorola**; the BOOX has no screen reader (only the system accessibility menu).
On the MOTO enabled through `settings put secure enabled_accessibility_services …TalkBackService`:

- a green focus frame appeared on the "Szuflada" header, after gestures it moved to the elements
  of the meeting card (the "Wstecz" button), so the reader **goes through the application and nothing explodes**;
- there is no check of the content of the utterances — the TalkBack logcat is unavailable without permissions, so
  "does it read sensibly" remains to be judged by ear, not by a screenshot;
- disabled after the test (`accessibility_enabled 0` + `am force-stop com.google.android.marvin.talkback`);
  pixel check: 0 green pixels, no process.

Added `Modifier.mergeForA11y()` (`semantics(mergeDescendants = true)`) on containers with `clickable`
(library rows, mode tabs, choice tiles, banners) — a container with text inside stops being
"a button without a name". **Note:** `uiautomator dump` does not reflect Compose's merged semantics,
so an audit of "how many clickables without a label" gives false alarms and does not serve as a measure.

### TalkBack — explanation of the "language mix" (no code changes)

The user confirmed by ear: TalkBack says Polish words, but inserts **"double tap", "button"**.
That is the **TalkBack interface language** (set to English), and not a lack of Polish labels in Szuflada.
Nothing needs to be added to the application; for a Polish voice — change the TalkBack language in the phone
settings (Ustawienia → Dostępność → TalkBack → Język).

### A15 — D-pad enters the list (1.4.20 / 128, SHA `36a16fbdebc89b81`)

`focusProperties { down = … }` alone did not work: the text field **eats the down arrow**
(it moves the cursor). The key has to be intercepted earlier — `onPreviewKeyEvent` on the search field
passes the focus to the first row (`FocusRequester`).

Result on the MOTO (`input keyevent KEYCODE_DPAD_DOWN`):

- focus in the field `EditText [40,435][1040,595]` → after one DOWN: `[45,783][1035,1040]` (first row),
- the next DOWN: `[45,1043][1035,1300]` (second row), a black focus frame visible.

### A09 — duplicates: we ask instead of choosing quietly (1.4.27 / 135, SHA `2637ade5fc5192e1`)

Defect: `…_15-39_15-39.txt` and `…_15-39_15-39 — druga.txt` are **different topics** for the library, so
auto-linking took the exact one and stayed silent about the second. Now:

- `data/TxtDuplicates.kt` — a name starting with the base name + a separator (` — `, ` - `, ` (`, `_`,
  ` kopia`) is **similar**; we treat "— druga" the same as "— inny temat", because by name you
  cannot tell them apart, and the decision belongs to the human;
- the guard works **in synchronisation** (`link.mid`) and in `autoLink`, but only when the meeting does not
  yet have a file — we do not touch an existing transcript;
- on a refusal the meeting screen opens the file selection, and in the dialogue there is **a red reason**:
  "W folderze dnia są też pliki podobne do tego nagrania: …, …. Wybierz właściwy ręcznie."

Evidence (`rec.log`): `autolink base=2026-12-09_16-50_16-50 role=TXT txtFiles=17 near=1 chosen=…txt` —
auto-linking refused, the card stayed "Brak transkryptu", the dialogue showed both files
(`…16-50_16-50.txt` and `…16-50_16-50 — druga.txt`) with the warning. Tests `TxtDuplicatesTest` (6),
**195/195** in total.

**Separately noticed (to check):** after manually selecting the file the card showed "Transkrypt nie
zawiera tekstu", although the file has sentences — it looks like the content saved locally on Drive did not
manage to upload to the cloud when the indexer read it.

### Windows "Transkrybuj nagranie" — fixed (a desktop script, not the APK)

Symptom: `RuntimeError: Library cublas64_12.dll is not found or cannot be loaded`, exit code 5,
TXT untouched. Cause: `ctranslate2` loads the model "dry", and reaches for the CUDA libraries only
at the **first transcription** — so `WhisperModel(device="auto")` alone passed, and it crashed
in `transcribe()`. The card is there, the driver is there, **the CUDA runtime is missing** (cuBLAS 12).

A change in `%LOCALAPPDATA%\Szuflada\whisper_transcribe.py`:

- `_is_cuda_library_error()` recognises `cublas`/`cudnn`/`cuda … not found`;
- on such an error the transcription **repeats on the CPU (int8)** with a message, instead of ending with code 5;
- an additional safeguard at model loading itself (in case CUDA fails earlier).

Evidence (the `.cmd` launcher called as from Explorer): 1 min of recording → "27 segmentów z tekstem, 10.7 s",
`walkaB.txt` saved, exit code **0**. A recording without speech gives "0 segmentów" and does **not** create a TXT —
that is correct behaviour, not a bug.

### Jumps −15 s / +15 s in a short recording — bug and fix (1.4.34 / 142, SHA `0064f0d77fe38f6a`)

User report: with a recording shorter than 15 s, several "+15 s" presses showed e.g. `1:15 / 0:12`,
and the application disappeared from the screen.

Cause in the code: `SecondaryAction("+15 s", { onSeek(state.positionMs + 15_000) })` — without a limit
to the length. The position went to the player and to the progress save, so it came back later as "Wznów od 1:15".

Fix: `playback/SeekRules.kt` (separately, so it can be tested without a device):

- `forward` never goes past the length and **does not set the position exactly at the end** — it keeps 1 s
  of reserve (`EDGE_GUARD_MS`), because a position equal to the length ends the stream, and the player then returned to zero
  (it looked like rewinding the recording);
- at the end and at the start, instead of a jump a message appears: "To już koniec nagrania (0:12) — dalej nie ma
  czego odtwarzać." / "To początek nagrania — wcześniej nic nie ma.";
- no known length → "Nie znam jeszcze długości nagrania. Poczekaj, aż się wczyta.";
- `seekTo()` clamps every position to `0..długość`, so the slider and an old save also will not go out of range.

Checked on the device (Motorola):

| Recording | Clicks | Result |
|---|---|---|
| 00:12 | +15, +15 | `0:11 / 0:12`, then the end message, the position does not change, no crash |
| 00:12 | −15, −15 | `0:00 / 0:12`, then the start message |
| 01:07 | +15, +15, −15, −15 | `0:15` → `0:30` → `0:15` → `0:00` |

Unit tests `SeekRulesTest` (9), **204/204** in total.

### A15 — D-pad across the meeting card tabs (1.4.34 / 142)

The tabs received focus, but it was not visible (the frame based on `onFocusChanged` did not draw
in this row). Now the focus is read from the `selectable`'s own `InteractionSource`:

- a 2 dp frame in ink around the tab where the arrow stands;
- `←` / `→` move between tabs, `Enter` switches (checked: "Brak notatki PDF" → the transcript
  content → "Wybrane fragmenty" in the summary);
- the tabs have the `Tab` role and a full name for TalkBack.

### A05 — errors other than no network (1.4.35 / 143, SHA `13cb6b48cf58e139`)

The queue already distinguished errors (`outcomeFor`), but the 403 message was misleading: Drive in `error.message` writes
generally "insufficient permissions", and the real reason (full Drive, read-only folder) sits
in `error.errors[].reason`. `DriveErrors.messageFromBody` read only `message`, so **a full Drive**
ended with the text "Dysk odmówił dostępu…".

Fix: `messageFromBody` adds `reason` to the content, so:

| Response | What the user sees | Retry? |
|---|---|---|
| 401 | "Dostęp do Dysku wygasł. Odświeżę go automatycznie…" | yes, once |
| 403 + `storageQuotaExceeded` | "Na Dysku brakuje miejsca. Zwolnij miejsce albo wybierz inny folder biblioteki." | no |
| 403 + `insufficientFilePermissions` | "Brak uprawnień do tego pliku lub folderu na Dysku…" | no |
| 403 other | "Dysk odmówił dostępu. Sprawdź uprawnienia konta i wybrany folder biblioteki." | no |
| 404 | "Nie znaleziono pliku na Dysku. Mógł zostać usunięty…" | no |
| 409 / 412 | name collision / the file changed on another device | no |
| 408 / 429 / 5xx | "Dysk jest chwilowo zajęty / nie odpowiada prawidłowo…" + `Retry-After` | yes |

Covered by `DriveErrorsTest` (13), **217/217** in total.

**Honestly:** 401 and 403 were **not forced on the device** — that would require revoking consent
or filling up Drive on the test account. The mapping of codes and message contents is checked; there is no
evidence from the screen for these two cases.

### A13 — content hits on the Motorola (1.4.35 / 143)

Searching in the library: the phrase "wariant" → a row of the 16:50 meeting with a transcript fragment, and after
entering "Trafienie 1 z 1". On the BOOX checked earlier ("Trafienie 1 z 14").



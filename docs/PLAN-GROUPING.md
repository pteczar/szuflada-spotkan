# PLAN-GROUPING — groups and subgroups (a tree in the library list)

Panel 2026-12-24, two rounds with MoA preset `local` (deepseek-v4-pro, gemini-4-neon,
gemini-4-hydrogen, gemini-flash-lite-latest; aggregator deepseek-v4-flash):
- round 1 — `panel_grouping_20261224/panel_r1.md` → `out_r1.md` (feature brief, questions A–H);
- round 2 — `panel_r2.md` → `out_r2.md` (challenge of this plan and the mockups);
- what round 2 changed is listed in §13.
Mockups: `docs/MOCKUPS-GROUPING.html`. **No development yet — plan only.**

## 0. Owner request

„…funkcjonalność grupowania zarówno rozmów jak i spotkań, np. mam spotkania i nagrane rozmowy
z CRE Tech, jak i z Allegro oraz z Lina Sokol, super by było w tej liście mieć coś w rodzaju
drzewka, tak aby dało się pogrupować te rzeczy pod głównym zbiorem oraz poniżej pod grupą
tematów. Przykładem może być np 1. firma lub inny główny zbiór a podzbiór może być np
development, np marketing itp. … to wszystko powinno być prosto i intuicyjnie konfigurowalne …
super design aby był spójny z tym co już jest na telefonie i boox.”

Goal: a two-level tree in the Szuflada list — **Grupa** (a firm / client / person: CRE Tech,
Allegro, Lina Sokol) and **Podgrupa** (a topic: Development, Marketing) — with meetings **and**
calls in one tree, simple to configure, consistent with the phone + BOOX design.

## 1. Decisions (merged verdict)

1. **Two levels, one group per item.** A meeting or a call has at most one `groupId`; `null` =
   „Bez grupy”. An item may sit directly in a group (no subgroup) or in a subgroup. Depth is
   enforced by `GroupRepository` (a subgroup's parent must be a group); the tree builder and the
   sanitizer treat broken parents as „Bez grupy” instead of crashing.
2. **Metadata only.** Drives files stay untouched: `<root>/<data>/<nazwa>.*`, day folders, names.
3. **Naming (UI):** feature **„Grupy”**, level 1 **„Grupa”**, level 2 **„Podgrupa”**, bucket
   **„Bez grupy”**, action **„Przenieś do…”**, screen **„Zarządzaj grupami”**, switch
   **„Lista | Grupy”**. „Temat” is already the meeting title and „folder” is already a Drive
   folder — neither word is reused for the tree.
4. **Where the tree lives.** Szuflada screen, filter-bar row `[▦ Data] … [Lista | Grupy]`
   (**always visible**). `Lista` = today's flat list (default, unchanged). `Grupy` = the tree in
   the same `LazyColumn`. `Bez grupy` is virtual, on top, **collapsible like a group**: expanded
   by default when there are no groups at all; collapsed when groups exist; auto-expanded when
   a new recording/import lands unassigned; the state lives in DataStore (per device).
5. **BOOX.** Wide window (≥ 840 dp): the same switch and tree in the **left column**, the meeting
   card in the right column (as today; no third column). Narrow (split screen, large font):
   phone layout, one column. Mode, expansion, scroll and selection live in the shared ViewModel,
   so a width change does not reset the tree.
6. **Sorting.** Alphabetical `Collator` pl_PL (created per call — not thread-safe) on both
   levels. Inside an expanded group: subgroups first, then the group's direct items (newest
   first). `sortOrder` is in the schema but not in the UI (reserved for v2 manual order).
7. **Sync.** Groups travel between the phone and the BOOX through the user's Drive:
   `groups.json` in `appDataFolder` (per-record LWW, tombstones kept, `revision` verification)
   plus `groupId` + `groupUpdatedAtMs` in the existing per-meeting state document.
8. **Assignment.** Card row „Grupa: …” (48 dp) under the topic → „Przenieś do…” sheet (group,
   then subgroup; inline „Nowa grupa…” / „Nowa podgrupa…” creates and assigns at once; a group
   without subgroups assigns in one tap). Long-press a row → selection mode → „Przenieś
   zaznaczone (N)”. After a move: snackbar with „Cofnij”.
9. **Management.** „Zarządzaj grupami” (Settings → section „Grupy”, and the `Zarządzaj` link in
   the tree header): + Nowa grupa, rename, delete, + Podgrupa, rename, delete. No drag-and-drop.
10. **Never touched:** recorder, `CallDaemon`, playback, TXT/PDF flows, the app lock (`LockGate`,
    FLAG_SECURE), Drive naming, `build.gradle.kts` except `versionCode`/`versionName`.

## 2. UI vocabulary (Polish, final strings)

Plurals via `<plurals>`: `1 wpis / 2–4 wpisy / 5+ wpisów`, `1 grupa / 2–4 grupy / 5+ grup`,
`1 podgrupa / 2–4 podgrupy / 5+ podgrup`. Delete dialogs use counts without verbs where the
Polish agreement is awkward (`Podgrupy: 2 · Wpisy: 12`).

| Where | Text |
|---|---|
| Filter bar | `Lista` · `Grupy` |
| Placeholder in Grupy | `Szukaj po temacie lub grupie` |
| Tree header | `GRUPY` · `Zarządzaj` |
| Virtual bucket | `Bez grupy` (with ▸/▾), TalkBack `Bez grupy, 12 wpisów, rozwinięta` |
| Group row | `CRE Tech` + count; TalkBack `CRE Tech, grupa, 12 wpisów, zwinięta` |
| Subgroup row | `Development` + count; TalkBack `Development, podgrupa, 5 wpisów, rozwinięta` |
| Sheet 1 | `Przenieś do…` · `Teraz: Bez grupy` / `Teraz: różne grupy` · `Bez grupy` / `Zdejmij z grupy` · `Nowa grupa…` |
| Sheet 2 | `‹ CRE Tech` · `Wybierz podgrupę albo zostaw w grupie.` · `Bez podgrupy` / `Zostaw bezpośrednio w CRE Tech` · `Nowa podgrupa…` |
| Snackbar | `Przeniesiono do: CRE Tech › Development` · bulk `Przeniesiono 2 wpisy do: CRE Tech › Development` · `Cofnij` |
| Card row | `Grupa: Bez grupy` + `Dodaj ›` / `Grupa: CRE Tech › Development` + `Zmień ›` |
| Selection | `Zaznaczono 1 wpis` (plurals) · `Anuluj` · `Zaznacz wszystko (N)` / `Odznacz wszystko` · `Przenieś zaznaczone (N)` (disabled at 0) |
| Manage screen | `Zarządzaj grupami` · `＋ Nowa grupa` · `Zmień nazwę grupy` / `Zmień nazwę podgrupy` · `Usuń` · `＋ Podgrupa` · `N wpisów w grupie` (total incl. subgroups) |
| Dialogs | `Nowa grupa` / helper `np. nazwa firmy, klienta albo osoby`; `Nowa podgrupa` / helper `np. Development, Marketing`; buttons `Utwórz` / `Zapisz` / `Anuluj` |
| Validation | `Podaj nazwę` · `Maksymalnie 48 znaków` · `Nazwa musi zawierać litery lub cyfry.` · `Grupa „Allegro” już istnieje.` · `Podgrupa „Marketing” już istnieje.` |
| Delete group | `Usunąć grupę „CRE Tech”?` · `Podgrupy: 2 · Wpisy: 12. Wpisy wrócą do „Bez grupy”, a podgrupy znikną. Nagrania i pliki na Dysku zostają nietknięte.` · `Usuń grupę` |
| Delete subgroup | `Usunąć podgrupę „Development”?` · `Wpisy: 5. Wrócą do grupy CRE Tech. Nagrania zostają.` · `Usuń podgrupę` |
| Empty states | `Brak wpisów w tej podgrupie.` + `Przytrzymaj wpis na liście i wybierz „Przenieś zaznaczone”.` · `Brak wpisów w tej grupie.` · `Pogrupuj spotkania i rozmowy` + `Nowa grupa` (only when the library is empty) · `Brak wyników` + `Wyczyść filtr` |
| Banner under filter | `Wyniki z całej biblioteki · 3 wpisy` (plus `· grupa „Allegro”` when matched by name) |
| Settings | section `Grupy` → row `Zarządzaj grupami` |

## 3. Data model — Room v8

```sql
CREATE TABLE IF NOT EXISTS `groups` (
  `id` TEXT NOT NULL, `parentId` TEXT, `name` TEXT NOT NULL, `nameNorm` TEXT NOT NULL,
  `aliveKey` TEXT,                         -- parentId || '\u0001' || nameNorm, NULL when deleted
  `sortOrder` INTEGER NOT NULL DEFAULT 0, `createdAtMs` INTEGER NOT NULL,
  `updatedAtMs` INTEGER NOT NULL, `updatedByDeviceId` TEXT NOT NULL,
  `deletedAtMs` INTEGER, PRIMARY KEY(`id`));
CREATE UNIQUE INDEX IF NOT EXISTS `index_groups_aliveKey` ON `groups` (`aliveKey`);
CREATE INDEX IF NOT EXISTS `index_groups_parentId` ON `groups` (`parentId`);
ALTER TABLE `meeting` ADD COLUMN `groupId` TEXT;
ALTER TABLE `meeting` ADD COLUMN `groupUpdatedAtMs` INTEGER NOT NULL DEFAULT 0;
CREATE INDEX IF NOT EXISTS `index_meeting_groupId` ON `meeting` (`groupId`);
```

- `GroupEntity` mirrors the table. `MeetingEntity` gains `groupId: String? = null`,
  `groupUpdatedAtMs: Long = 0`.
- `aliveKey`: unique index (SQLite allows many NULLs) enforces unique sibling names in the DB —
  every write path (UI, import, sync) goes through `GroupRepository`, which sets it; a duplicate
  or a corrupt `groups.json` cannot insert a second `Development` under the same parent.
- `name`: trimmed, 1–48 chars, no control chars, **`nameNorm` must be non-blank**
  (`Nazwa musi zawierać litery lub cyfry.`); `nameNorm = TextNormalizer.searchForm`.
  Duplicate check among alive siblings by `nameNorm` („ALLEGRO” = „Allegro”, diacritics folded);
  renaming to its own name is allowed (self excluded).
- Rules: create (parent exists and `parentId = null`), rename (name, nameNorm, aliveKey,
  updatedAtMs, updatedByDeviceId), delete subgroup → its items move to the parent group,
  subgroup tombstoned; delete group → group + subgroups tombstoned, items → `groupId = null`.
  Nothing deletes recordings or files.
- **Resolving a `groupId`** (pure function `resolveGroup(nodeId)`): live node → itself; tombstoned
  node or broken parent chain → walk up `parentId` to the nearest alive ancestor; nothing →
  `null` („Bez grupy”). So an item in a deleted subgroup lands in its live parent group; an item
  in a deleted group lands in „Bez grupy”. The meeting's `groupUpdatedAtMs` becomes
  `max(groupUpdatedAtMs, deletedAtMs)` — deterministic on both devices, not „now”.
- A node whose ancestor is tombstoned is tombstoned during the merge (cascade), so no ghosts
  stay in `Zarządzaj grupami`.
- Unknown `groupId` (node never seen, e.g. an old document): shown in „Bez grupy” **without**
  clearing the field; it is rewritten only by the resolution rule above after a confirmed tombstone.

## 4. Sync

`appDataFolder/groups.json`:

```json
{ "schemaVersion": 1, "revision": 42, "deviceId": "a1b2c3", "records": [
  { "id": "…", "parentId": null, "name": "CRE Tech", "nameNorm": "cre tech",
    "sortOrder": 0, "createdAtMs": 0, "updatedAtMs": 0, "updatedByDeviceId": "a1b2c3",
    "deletedAtMs": null } ] }
```

- **Merge per record:** `updatedAtMs` → `updatedByDeviceId` (tie-break sits in the record, not
  in the file header). `revision` is used only to verify a write, not to order records.
  Timestamps: monotonic-lite — `ts = max(now, highestKnownTs + 1)`; a future timestamp wins
  (documented). Tombstones are kept (v1: no TTL; hundreds of groups are a few KB).
- **Tombstone always wins over a rename**, regardless of timestamps; delete → rename never
  resurrects a group.
- **Name conflict after a merge** (two alive siblings with the same `nameNorm`, created
  offline): the older (`createdAtMs`, then `id`) keeps the name; the newer gets ` (2)`, ` (3)`…
  truncated so the total stays ≤ 48 chars, `nameNorm` recalculated, `updatedAtMs` **not** bumped
  (no ping-pong). Deterministic from the sorted sibling list.
- **Save protocol:** pull → merge into local (never replace local with remote) → push →
  pull/verify; on mismatch merge again and retry. A lost race heals in the next cycle because
  every merge is «merge, not replace». Test: both devices offline add different groups and push
  in parallel → both survive.
- **Assignment:** `groupId` + `groupUpdatedAtMs` in `MeetingAppState`; merged on that pair only.
  **Missing pair in an old document = no opinion** (`groupUpdatedAtMs = 0`) — never “clear”.
  After pulling a document without the fields: self-heal (push our pair).
- **Order of the sync step:** pull `groups.json` → resolve (`resolveGroup`) → merge meeting
  states → push dirty groups → push dirty states. A missing `groups.json` never clears local
  `groupId`s.
- **Import/upsert safety:** `DriveRepository.kt:838` builds a fresh `MeetingEntity(...)` and calls
  `meetingDao().upsert` (REPLACE). Inside a transaction: read the existing row, carry over the
  pair; if the incoming state carries a newer `groupUpdatedAtMs`, take the state's value.
  `:1192`, `:1275`, `LibraryScanner.kt:244` use `meeting.copy(...)` — safe, covered by a test.
  Also verify a playback-position save does not wipe the pair.
- **Migration:** existing meetings get `groupId = null`; no mass push of state documents.
- **Downgrade:** Room refuses to open a v8 database with an old APK → the app would crash. v1:
  **no downgrade support**; the rollback path is uninstall → install the old APK → library
  rebuilds from Drive (local-only, not yet uploaded recordings are lost). Say it in the release
  notes; `fallbackToDestructiveMigrationOnDowngrade` is a separate decision (§11).

## 5. UI spec (phone first; BOOX in 5.9)

**5.1 View switch.** `[▦ Data] … [Lista | Grupy]` in the filter bar, always visible; wraps to a
second row (`FlowRow`) at narrow widths / 200% font. Choice in DataStore (per device, not
synced), default `Lista` (today's behaviour). With no groups the `Grupy` view still works:
a non-blocking bar `Pogrupuj spotkania i rozmowy · Nowa grupa` above `Bez grupy` (all items).
The `Pogrupuj…` empty card appears only when the library has no meetings at all.

**5.2 Lista view.** Unchanged flat list (newest first), rows exactly as today.

**5.3 Grupy view.** One `LazyColumn`, flattened rows, keys `g_<id>` / `m_<id>`. Header:
`GRUPY` + `Zarządzaj`. Then:
- `Bez grupy` (if non-empty): row with ▸/▾, count, same look as a group bar; expanded by
  default only when no groups exist; auto-expanded when a new item lands unassigned; state in
  DataStore.
- groups sorted pl_PL: header bar (Highlight #EAEDE5, 1 dp border, ▸/▾ (bold glyph), name 18 sp,
  count, 48 dp). Expanded: a framed block — subgroup rows (16 sp, 48 dp, own count) — then the
  group's direct items (newest first). Expanded subgroup: its items indented under a 2 dp
  vertical rule. Indents 12–16 dp per level. The selected row (BOOX) is marked by a 3 dp accent
  bar / outline, not colour alone.
- Counters: group = its direct items + sum of its subgroups; subgroup = its items; under a
  filter: hits (or full counters when the filter matched a group name — 5.4).
- Empty subgroup: `Brak wpisów w tej podgrupie.` + hint `Przytrzymaj wpis na liście i wybierz
  „Przenieś zaznaczone”.` (no link — there is nothing selected yet). Empty group: `Brak wpisów
  w tej grupie.`
- Expansion survives opening a card; tree rebuilt off the main thread; a playback tick must not
  rebuild it (§7).

**5.4 Filters (query + date).** Always over the whole library. In `Grupy`:
- a query matching a group/subgroup **name** → the whole branch is shown with real counters;
- a query matching meetings (title / content) → branches without hits hidden, branches with hits
  auto-expanded, counters = hits;
- banner above the list: `Wyniki z całej biblioteki · N wpisy` (+ `· grupa „Allegro”`); at 0 hits
  no banner, just `Brak wyników` + `Wyczyść filtr`; date filter works the same way;
- clearing restores the previously remembered expansion state.
- The `Przenieś do…` sheet always shows **total** counters (never filtered).
(Search inside a selected node = v2.)

**5.5 Assignment.**
- Card: row `Grupa: …` (maxLines 2 + ellipsis; trailing `Dodaj ›` / `Zmień ›` never truncated;
  min 48 dp); opens the sheet. In selection mode on BOOX the row is disabled.
- Long-press a meeting row (both views): selection mode — top bar `Zaznaczono N` + `Anuluj`,
  checkbox replaces the icon; group headers have no checkbox; expanding/collapsing stays allowed;
  bottom bar `Zaznacz wszystko (N)` (toggles to `Odznacz wszystko`) + `Przenieś zaznaczone (N)`.
  `Zaznacz wszystko (N)` = the items rendered in the tree (with a filter: all hits). Changing the
  filter or dates ends the selection; switching `Lista ↔ Grupy` keeps it.
- Sheet: `skipPartiallyExpanded`, `imePadding`; list scrolls, `＋ Nowa grupa…` pinned. Step 1 —
  `Przenieś do…`, subtitle `Teraz: <path>` (bulk: `Teraz: różne grupy` / `Zaznaczono: 3 wpisy`),
  options: `Bez grupy` (always available for a mixed selection), groups + totals, `＋ Nowa
  grupa…` (inline field + `Utwórz`, live validation; field and button stay above the keyboard).
  Tap a group **without subgroups** → assign at once; a group with subgroups → step 2 (`‹
  CRE Tech`): `Bez podgrupy` / subgroups + totals / `＋ Nowa podgrupa…`. Back → step 1.
  Tapping an option applies at once and closes the sheet; creating applies at once too.
- Result: snackbar `Przeniesiono do: …` (+ bulk variant) with `Cofnij` — above the recording bar
  (inset), 5 s on the phone, 8–10 s on the BOOX. `Cofnij` writes `previousGroupId` back with a
  **new** `groupUpdatedAtMs = now`; if the move created a group inline and that group is empty
  after undo, it is deleted too.

**5.6 Zarządzaj grupami.** Entry: Settings → `Grupy` → `Zarządzaj grupami`; `Zarządzaj` in the
tree header. Content: `＋ Nowa grupa`; a group block: name, then actions (`Zmień nazwę grupy`,
`Usuń` — a second line or a ⋮ 48×48 menu; they do not fit one line with a 48-char name at 200%),
subgroup rows (`Zmień nazwę podgrupy`, `Usuń`), `＋ Podgrupa`, `N wpisów w grupie` (total incl.
subgroups). Dialogs: `Nowa grupa` / `Nowa podgrupa` (field + helper, live validation;
`Utwórz`/`Zapisz` disabled when invalid), rename (same titles), delete with counts (§2).
After a change the tree refreshes; a rename or a delete does not touch items or files.

**5.7 Empty states.** Library empty → `Pogrupuj spotkania i rozmowy` + `Nowa grupa`. No groups
but items exist → the `Bez grupy` tree + the `Pogrupuj…` bar (§5.1). Empty subgroup / empty group
→ §5.3. Filter with no hits → `Brak wyników` + `Wyczyść filtr`.

**5.8 Accessibility / E Ink.** Touch targets ≥ 48 dp (rows, subgroup rows, chevrons, links);
TalkBack labels as in §2, checkboxes `zaznaczone` / `niezaznaczone`; expand state by shape
(▸/▾), never colour alone; no animations, shadows, transparency or ripple; dialogs and the sheet
on e-ink **without a translucent scrim** — a 2 dp ink frame instead; sheet max width 480–560 dp;
full refresh at fast expand/collapse (check ghosting); 200% font must not clip counters.

**5.9 BOOX.** Wide (≥ 840 dp): switch + tree in the left column, the meeting card on the right
(tap a row → card; the tree scroll and expansion stay). After moving an item from the card into a
collapsed group, that branch auto-expands so the item does not vanish from the left column.
Selection bars live in the left column only. Mode / expansion / scroll / selection survive a
width change. Narrow: phone layout. No third column.

## 6. Mockups

`docs/MOCKUPS-GROUPING.html` (tokens from DESIGN-SYSTEM.md):

| Fig | What |
|---|---|
| 1 | Phone — `Lista` (unchanged) + `Grupy` tree (`Bez grupy` ▾, CRE Tech collapsed, Allegro expanded → Development / Marketing) |
| 2 | Phone — filter in `Grupy` (auto-expand, banner, counters = hits) + empty subgroup state |
| 3 | Phone — card row `Grupa:` + sheet step 1 / new-group inline field / step 2 (subgroup) |
| 4 | Phone — selection mode + snackbar `Cofnij` after the move |
| 5 | Phone — `Zarządzaj grupami` + `Nowa grupa` dialog + delete-group dialog |
| 6 | BOOX wide — tree in the left column + card on the right |
| 7 | BOOX — `Lista` view and narrow window (phone layout) |
| 8 | Implementation notes (row sizes, colours, counters, a11y, e-ink) |

Mockup deltas from round 2 (applied in the file where cheap, otherwise binding here): the
`Przenieś tu wpisy` link in the empty subgroup is replaced by the hint text; `Bez grupy` has
▾; snackbar sits above the recording bar; in `Zarządzaj grupami` the actions move to a second
line at 200%; plural forms per §2.

## 7. Code architecture

**New:** `data/GroupEntity.kt`, `data/GroupDao.kt`, `data/GroupRepository.kt` (validation,
aliveKey, CRUD, delete rules, resolve, move single/bulk, dirty), `data/GroupTreeBuilder.kt`
(pure: rows + counters + filter/auto-expand), `data/GroupResolve.kt` (pure `resolveGroup`),
`drive/GroupsDocument.kt`, `drive/GroupsMerge.kt` (pure), `ui/library/MoveToGroupSheet.kt`,
`ui/library/GroupTreeRows.kt`, `ui/groups/ManageGroupsScreen.kt` +
`ManageGroupsViewModel.kt`. Tests: `GroupTreeBuilderTest`, `GroupsMergeTest`,
`GroupResolveTest`, `GroupRepositoryRulesTest`, `GroupValidationTest`, migration test.

**Changed:** `data/SzufladaDatabase.kt` (7 → 8, `MIGRATION_7_8`, entity + dao),
`data/Entities.kt` (`MeetingEntity` + 2 fields), `data/Daos.kt` (`MeetingDao`: set group single /
bulk; grouped counts), `ui/library/LibraryViewModel.kt` (view mode, expansion in DataStore,
selection, move + undo), `ui/library/LibraryScreen.kt` (switch, tree rows, selection bar, sheet
host, snackbar), `ui/meeting/MeetingScreen.kt` + `MeetingViewModel.kt` (row `Grupa:`),
`ui/settings/SettingsScreen.kt` (section „Grupy”), `MainActivity.kt` (route `ManageGroups`,
back), `drive/AppDataStore.kt` (state fields), `drive/DriveRepository.kt` (transactional upsert
keeps the pair; pull/push), sync worker (groups.json step).

**Playback isolation:** Room invalidates the whole `meeting` table on a position write, so the
tree input is mapped to a key list that excludes playback fields (`resumeMs`) and goes through
`distinctUntilChanged()`; the projection runs on `Dispatchers.Default`; `Collator` is created per
call. A playback tick must not rebuild the tree.

**Not touched:** recorder (`rec/`), `call/`, `playback/`, `LockGate`, TXT/PDF flows, Drive file
naming, `build.gradle.kts` except the version bump.

## 8. v1 vs later

**v1:** 2 levels; one group per item; assign to group or subgroup; `Bez grupy` collapsible;
`Lista | Grupy` switch; tree view; filter by meetings **and** group names; sheet with inline
create; bulk move; manage screen (CRUD, no reorder); BOOX wide two columns; sync `groups.json` +
per-meeting fields; migration.
**Later (v2):** manual order (`sortOrder` reserved), moving a subgroup between groups, search
inside a node, “recently used” order, icons/colours, suggestions from the title/contact (no AI),
asking for a group after Stop, expand/collapse all, picker of items for an empty subgroup.

## 9. Tests

**JVM (unit):**
- `GroupTreeBuilder`: 2 levels; counters = direct + sum; pl_PL sort (Ł, Ś, Ż); resolve →
  parent group / null; corrupt parent / cycle / 3rd level → Bez grupy (no crash); filter by
  meeting auto-expands hits; filter by group name shows the branch with real counters; clearing
  restores expansion; tombstoned nodes hidden; 2000 items / 100 groups under ~20 ms; build off
  main; playback tick does not rebuild.
- `GroupResolve`: live → itself; tombstoned subgroup → live parent; tombstoned group → null;
  S2→S→G chain; `groupUpdatedAtMs = max(ts, deletedAtMs)`.
- `GroupsMerge`: parallel creation (both survive); parallel push race; tie-break by
  `updatedByDeviceId`; HLC ts (`max(now, known+1)`); tombstone beats rename; cascade of orphans
  (delete group A + create subgroup B offline); same result in both merge orders; name clash →
  older keeps, newer ` (2)`/` (3)` truncated to 48, `nameNorm` recalculated, `updatedAtMs`
  unchanged; duplicated sibling in a corrupt JSON cannot be inserted (aliveKey); unknown
  `schemaVersion` → no crash, no clearing; missing `groups.json` never clears `groupId`;
  old document without the pair = ts 0 (no opinion), self-heal push; tombstone kept (no TTL).
- Validation: trim / empty / 48 chars / `!!!` → `nameNorm` blank → error; rename to own name OK;
  duplicate via case and diacritics; sibling-only uniqueness.
- Delete rules: subgroup → items to parent; group → items null, subgroups tombstoned;
  recordings/files untouched.
- Import/upsert: `:838` in a transaction keeps the pair; newer state ts wins; `:1192`, `:1275`,
  `LibraryScanner.kt:244`; playback-position save does not wipe the pair.
- Undo: bulk from 3 different groups → each returns where it came from; the undo ts beats the
  move ts (sync does not revert it); inline-created empty group removed.
- Selection: `Zaznacz wszystko (N)` covers rendered rows (filter → all hits); filter change ends
  the mode; `Lista ↔ Grupy` keeps it; second tap unselects.
- Migration v7 → v8 on a copy of a real DB: rows intact, `groupId = null`.

**Device E2E (Moto g200 + BOOX Note Air5 C):**
1. Create `CRE Tech › Development` from the sheet with inline create; assign one meeting and one
   call; counters right; visible on both devices after Refresh.
2. New recording / import appears in `Bez grupy` (auto-expanded), without scrolling; with groups
   present `Bez grupy` is collapsed by default.
3. Selection mode: long-press 2 rows → `Przenieś zaznaczone (2)` → assign; `Cofnij` restores.
4. Refresh from Drive after assigning → `groupId` kept; second device gets groups + assignments;
   rename on BOOX → Moto after refresh.
5. Offline both: BOOX adds `Allegro`; Moto renames `CRE Tech` and changes the playback position
   → after sync both groups exist, the name and the position from Moto, nothing lost; a parallel
   push race keeps both new groups.
6. Delete a subgroup on BOOX while Moto has an offline item in it → the item is in the parent
   group after sync; the recording intact.
7. Search `allegro` with collapsed groups → branches auto-expand, banner shows hits; search a
   group name → whole branch with real counters; clear filter restores the earlier expansion.
8. Empty states; delete dialogs (counts, plural forms); rename validation; `Zarządzaj grupami`
   from Settings.
9. BOOX wide: two columns, expand/collapse, selected row by shape, auto-expand after a move,
   ghosting at fast toggling, 200% font, TalkBack; narrow window → phone layout; width change
   keeps mode/expansion/selection.
10. 1000+ items: scroll/expand smooth; playback playing while toggling does not jank the tree.
11. App lock: the gate still hides everything; FLAG_SECURE unchanged.
12. Sheet with the keyboard open at 200% on the Moto and on the BOOX; snackbar does not cover the
    recording bar.

## 10. Tasks (GitHub issues, project 2, Todo)

| # | Task |
|---|---|
| 38 | Data: Room v8 — `groups` (+aliveKey), `meeting.groupId/groupUpdatedAtMs`, DAO, `GroupRepository`, `resolveGroup` + unit tests |
| 39 | Sync: `groups.json` + deterministic merge (HLC, `updatedByDeviceId`, no TTL), pull→merge→push→verify, per-meeting pair, import upsert keeps the pair |
| 40 | Tree view (phone): `Lista | Grupy`, `GroupTreeBuilder`, tree rows, Bez grupy collapsible, counters, filter by text (meetings + group names) and date, playback isolation |
| 41 | Assignment UX: card row, `Przenieś do…` sheet (2 steps, one-tap for group w/o subgroups, inline create), selection mode (`Zaznacz wszystko (N)`), bulk move, `Cofnij` |
| 42 | `Zarządzaj grupami` screen + dialogs + Settings section + empty states + Polish plurals |
| 43 | BOOX: wide two columns, narrow fallback, selected row by shape, state across width change, e-ink (no scrim, ghosting) |
| 44 | E2E (Moto + BOOX, 12 scenarios) + evidence `docs/evidence/<version>/README.md` |
| 45 | Epic: groups and subgroups |

## 11. Open questions for the owner (round 2 recommendations in brackets)

1. **Name** — „Grupy / Podgrupy” [yes; „Zbiory” reads technical].
2. **Switch always visible** [yes — hidden switch kills discovery; empty state teaches].
3. **`Bez grupy` on top, collapsible** — expanded only when there are no groups [yes].
4. **Bulk selection in v1** [yes — cleaning an existing library otherwise is prohibitive].
5. **Sync of groups via Drive in v1** [yes — the feature is useless on two devices otherwise].
6. **Downgrade policy** — no downgrade support (uninstall + reinstall, library from Drive) or
   `fallbackToDestructiveMigrationOnDowngrade` (local-only recordings lost) [recommended: no
   downgrade support, stated in the release notes].
7. **After Stop** — ask for a group right after recording [v2].
8. **Order** — alphabetical [v1]; manual [v2].

## 12. Risks / pitfalls

- No physical Drive sub-folders, no group in the file name — the Drive path is the truth.
- No whole-file LWW on `groups.json`; tie-break in the record; tombstone beats rename.
- No TTL on tombstones in v1 (a device offline > 30 days would resurrect a deleted group).
- Missing `groupId` pair = no opinion (ts 0), never “clear”.
- No `INSERT OR REPLACE` on import that wipes the pair; no `ON DELETE CASCADE`; every write of
  groups (UI, import, sync) through `GroupRepository` (aliveKey).
- No „Temat” for level 2, no „folder” in the UI.
- No N levels, no many-to-many, no drag-and-drop, no animations/ripple/scrim on e-ink.
- Never hide „Przenieś do…” only under long-press; never leave collapsed branches with an
  active filter.
- No mass state push on migration; no wiping of local `groupId`s when `groups.json` is missing.
- Tree projection must exclude playback fields + `distinctUntilChanged` (Room invalidates the
  whole `meeting` table on any position write).
- Downgrade crashes the app (Room v8) — a product decision, not a footnote.

## 13. Round 2 — challenge verdict and what changed

`out_r2.md` found 19 gaps in the plan and raised 8 top changes. Applied in this revision:

1. **Empty states** — `Pogrupuj spotkania i rozmowy` card only when the library is empty; with
   items and no groups the `Grupy` view shows a non-blocking bar above `Bez grupy` (was: the card
   could hide the whole library).
2. **`Bez grupy`** — collapsible; expanded only when no groups exist; auto-expanded for a new
   unassigned item; state in DataStore (was: always expanded, state lost on restart).
3. **Empty-subgroup hint** — text, not a link to the sheet (there is no selected item).
4. **Deleted subgroup + offline assignment** — one rule (`resolveGroup` walks up `parentId`;
   `groupUpdatedAtMs = max(ts, deletedAtMs)`); §3, §4 and E2E #6 now agree.
5. **Orphan cascade** — a node with a tombstoned ancestor is tombstoned in the merge.
6. **Tombstone TTL dropped** in v1 (the 30-day test removed; the ≥ 365 variant noted).
7. **Deterministic merge** — `updatedByDeviceId` in the record, `revision` for verification only,
   HLC-lite timestamps, save protocol pull → merge → push → verify with retry.
8. **Tombstone beats rename** regardless of timestamps.
9. **Name clash** — older keeps the name, newer gets ` (2)`/` (3)` ≤ 48 chars, `nameNorm`
   recalculated, `updatedAtMs` unchanged.
10. **Validation** — `nameNorm` must be non-blank; rename to own name allowed.
11. **DB integrity** — `aliveKey` unique index; all writes through `GroupRepository`.
12. **Backward compatibility** — missing pair = ts 0 (no opinion), self-heal; Room downgrade =
    no support (product decision §11.6).
13. **Import upsert** — inside a transaction, keep the pair, newer state ts wins; tests for all
    upsert paths and the playback save.
14. **Playback isolation** — key-list projection + `distinctUntilChanged`, off main thread.
15. **Undo** — `previousGroupId` map, new ts, inline-created empty group removed, snackbar inset
    and 5 s / 8–10 s.
16. **Selection** — `Zaznacz wszystko (N)` = rendered rows, headers without checkboxes, filter
    change ends the mode, `Lista ↔ Grupy` keeps it.
17. **Filter matches group names too**; banner says which; sheet counters always total.
18. **Layout** — subgroup row 48 dp; filter bar wraps; card row maxLines 2; actions in `Zarządzaj`
    on a second line / ⋮; sheet `skipPartiallyExpanded` + `imePadding`; one tap for a group
    without subgroups.
19. **BOOX** — selected row by 3 dp bar/outline; auto-expand after a move from the card;
    selection bars only in the left column; state survives width change; e-ink without scrim
    (2 dp frame), sheet max 480–560 dp.
20. **Polish texts** — plurals, `Pogrupuj spotkania i rozmowy`, `Brak wpisów w tej grupie.`,
    dialog/rename titles, validation strings, snackbar/selection variants, TalkBack strings.

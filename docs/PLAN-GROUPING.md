# PLAN-GROUPING — groups and subgroups (a tree in the library list)

Panel 2026-12-24: `panel_grouping_20261224/panel_r1.md` → MoA preset `local`
(deepseek-v4-pro, gemini-4-neon, gemini-4-hydrogen, gemini-flash-lite-latest; aggregator
deepseek-v4-flash) → `out_r1.md`. Round 2 challenged this plan and the mockups
(`panel_r2.md` → `out_r2.md`); what changed is in §13. Mockups: `docs/MOCKUPS-GROUPING.html`.

## 0. Owner request

„…funkcjonalność grupowania zarówno rozmów jak i spotkań, np. mam spotkania i nagrane rozmowy
z CRE Tech, jak i z Allegro oraz z Lina Sokol, super by było w tej liście mieć coś w rodzaju
drzewka, tak aby dało się pogrupować te rzeczy pod głównym zbiorem oraz poniżej pod grupą
tematów. Przykładem może być np 1. firma lub inny główny zbiór a podzbiór może być np
development, np marketing itp. … to wszystko powinno być prosto i intuicyjnie konfigurowalne …
super design aby był spójny z tym co już jest na telefonie i boox.”

Goal: a two-level tree in the Szuflada list — **Grupa** (a firm / client / person: CRE Tech,
Allegro, Lina Sokol) and **Podgrupa** (a topic: Development, Marketing) — with meetings **and**
calls in one tree, simple to configure, consistent with the existing phone + BOOX design.
**No development today** — plan and mockups only.

## 1. Decisions (merged panel verdict)

1. **Two levels, one group per item.** A meeting or a call has at most one `groupId`; `null` =
   „Bez grupy”. An item may sit directly in a group (no subgroup: e.g. Lina Sokol needs none) or
   in a subgroup. Depth is enforced in the repository (a subgroup's parent must be a group);
   the tree builder treats a broken parent as „Bez grupy” instead of crashing.
2. **Metadata only.** Grouping never touches files on Drive: names `<root>/<data>/<nazwa>.*`
   and day folders stay exactly as they are. Groups are not Drive folders.
3. **Naming (UI):** feature **„Grupy”**, level 1 **„Grupa”**, level 2 **„Podgrupa”**, bucket
   **„Bez grupy”**, action **„Przenieś do…”**, screen **„Zarządzaj grupami”**, view switch
   **„Lista | Grupy”**. „Temat” is already the meeting title („Bez tematu”, „Szukaj po temacie”)
   and „folder” is already a Drive folder — neither word is reused for the tree.
4. **Where the tree lives.** In the existing Szuflada screen: a `Lista | Grupy` switch next to
   „Data” in the filter bar. `Lista` = today's flat list, unchanged (default). `Grupy` = the tree
   in the same `LazyColumn`: group header rows (▸/▾ + name + count), subgroup rows indented
   inside the group frame, meeting rows indented under the subgroup — same row look as today.
   „Bez grupy” (virtual, no record) sits on top when non-empty and is expanded by default, so a
   fresh recording / an import is visible immediately.
5. **BOOX.** Wide window (≥ 840 dp): the same switch and the same tree in the **left column**,
   the meeting card in the right column (as today; no three columns). Narrow window (split
   screen, large font): phone layout, one column.
6. **Sorting.** Alphabetical `Collator` pl_PL on both levels. Inside an expanded group:
   subgroups first, then the group's direct items (newest first). Inside a subgroup: newest first.
   `sortOrder` is added to the schema but not exposed in the UI (manual order = v2).
7. **Sync.** Groups and assignments travel between the phone and the BOOX through the user's
   Drive: a new document `groups.json` in `appDataFolder` (per-record LWW, tombstones, `revision`
   check) plus `groupId` + `groupUpdatedAtMs` in the existing per-meeting state document.
8. **Assignment.** Single item: the meeting card gets a row „Grupa: …” (48 dp) under the topic,
   opening the „Przenieś do…” sheet (step 1: group, step 2: subgroup; inline „Nowa grupa…” /
   „Nowa podgrupa…” creates and assigns at once). Many items: long-press a row → selection mode
   → „Przenieś zaznaczone (N)” opens the same sheet. After a move: a snackbar with „Cofnij”.
9. **Management.** „Zarządzaj grupami” (entry in Settings → nowa sekcja „Grupy”, and the
   „Zarządzaj” link in the tree header): + Nowa grupa, rename, delete, + Podgrupa, rename, delete.
   No drag-and-drop. Delete dialogs state the counts and what happens to the items.
10. **Never touched:** recorder, `CallDaemon`, playback, TXT/PDF flows, the app lock (`LockGate`,
    FLAG_SECURE), Drive naming, `build.gradle.kts` except `versionCode`/`versionName`.

## 2. UI vocabulary (Polish, final strings)

| Where | Text |
|---|---|
| Filter bar | `Lista` · `Grupy` |
| Tree header | `GRUPY` · `Zarządzaj` |
| Virtual bucket | `Bez grupy` |
| Group row | `CRE Tech` + count (`12`) |
| Sheet 1 | `Przenieś do…` · `Teraz: Bez grupy` · `Bez grupy` / `Zdejmij z grupy` · `Nowa grupa…` |
| Sheet 2 | `‹ CRE Tech` · `Wybierz podgrupę albo zostaw w grupie.` · `Bez podgrupy` / `Zostaw w grupie CRE Tech` · `Nowa podgrupa…` |
| Snackbar | `Przeniesiono do: CRE Tech › Development` · `Cofnij` |
| Card row | `Grupa: Bez grupy` + `Dodaj ›` / `Grupa: CRE Tech › Development` + `Zmień ›` |
| Selection | `Zaznaczono 2` · `Anuluj` · `Zaznacz wszystko` · `Przenieś zaznaczone (2)` |
| Manage screen | `Zarządzaj grupami` · `＋ Nowa grupa` · `Zmień nazwę` · `Zmień` · `Usuń` · `＋ Podgrupa` · `N wpisów w grupie` |
| Dialogs | `Nowa grupa` / `np. nazwa firmy, klienta albo osoby` · `Utwórz` · `Anuluj` |
| Delete group | `Usunąć grupę „CRE Tech”?` · `W grupie są 2 podgrupy i 12 wpisów. Wpisy wrócą do Bez grupy, a podgrupy znikną. Nagrania i pliki na Dysku zostają nietknięte.` · `Usuń grupę` |
| Delete subgroup | `Usunąć podgrupę „Development”?` · `5 wpisów wróci do grupy CRE Tech. Nagrania zostają.` · `Usuń podgrupę` |
| Validation | `Podaj nazwę` · `Maksymalnie 48 znaków` · `Grupa „Allegro” już istnieje.` |
| Empty states | `Brak wpisów w tej podgrupie.` + `Przenieś tu wpisy` · `Pogrupuj spotkania` + `Nowa grupa` · `Brak wyników` |

## 3. Data model — Room v8

```sql
CREATE TABLE IF NOT EXISTS `groups` (
  `id` TEXT NOT NULL, `parentId` TEXT, `name` TEXT NOT NULL, `nameNorm` TEXT NOT NULL,
  `sortOrder` INTEGER NOT NULL DEFAULT 0, `createdAtMs` INTEGER NOT NULL,
  `updatedAtMs` INTEGER NOT NULL, `deletedAtMs` INTEGER, PRIMARY KEY(`id`));
CREATE INDEX IF NOT EXISTS `index_groups_parentId_deletedAtMs` ON `groups` (`parentId`, `deletedAtMs`);
ALTER TABLE `meeting` ADD COLUMN `groupId` TEXT;
ALTER TABLE `meeting` ADD COLUMN `groupUpdatedAtMs` INTEGER NOT NULL DEFAULT 0;
CREATE INDEX IF NOT EXISTS `index_meeting_groupId` ON `meeting` (`groupId`);
```

- `GroupEntity` mirrors the table; `MeetingEntity` gains `groupId: String? = null` and
  `groupUpdatedAtMs: Long = 0` (a separate timestamp so a group change never looks like a
  playback change — the per-meeting state merges fields independently).
- `name`: trimmed, 1–48 chars, no control characters. `nameNorm` = `TextNormalizer.searchForm`
  (lower case, no diacritics, collapsed spaces) — unique among **siblings** (same `parentId`,
  alive) — not globally: `Development` under CRE Tech and under Allegro may coexist.
- Repository rules: create (parent must exist and have `parentId = null`), rename, delete.
  Delete subgroup → its items move to the parent group (`groupUpdatedAtMs = now`), subgroup
  tombstoned. Delete group → group + subgroups tombstoned, items → `groupId = null`.
  Nothing deletes recordings or files.
- Orphans (`groupId` pointing to an unknown node): shown in „Bez grupy”; the `groupId` is cleared
  only when the tombstone is confirmed in `groups.json`.

## 4. Sync

`appDataFolder/groups.json` (single document):

```json
{ "schemaVersion": 1, "revision": 42, "deviceId": "a1b2c3", "records": [
  { "id": "…", "parentId": null, "name": "CRE Tech", "nameNorm": "cre tech",
    "sortOrder": 0, "createdAtMs": 0, "updatedAtMs": 0, "deletedAtMs": null } ] }
```

- Merge **per record**: `updatedAtMs` → `revision` → `deviceId`. Never whole-file LWW.
  Tombstones kept 30 days. Deterministic: both devices converge to the same state.
- Name conflict after a merge (two alive siblings with the same `nameNorm` created offline):
  the newer keeps the name, the older gets ` (2)` appended — a visible duplicate beats silently
  merging two different firms.
- Assignment: `groupId` + `groupUpdatedAtMs` added to `MeetingAppState` (per-meeting state
  document); merged on that field only; missing field in an old document = `null`.
- Delete on one device + offline assignment on the other: the tombstone wins after the merge and
  the item lands in „Bez grupy” — nothing disappears and the group does not resurrect.
- Offline: local dirty flag + the existing WorkManager sync; the groups step pulls `groups.json`
  first, then interprets assignments. A missing `groups.json` (fresh login) never clears local
  `groupId`s.
- **Import/upsert safety:** `DriveRepository.kt:838` builds a fresh `MeetingEntity(...)` and calls
  `meetingDao().upsert` (`OnConflictStrategy.REPLACE`). For an existing id it must carry over
  `groupId` and `groupUpdatedAtMs` (read the existing row first, or a dedicated upsert that keeps
  those two columns). The other upserts (`:1192`, `:1275`, `LibraryScanner.kt:244`) use
  `meeting.copy(...)` on an existing entity and are safe — verify with a test.
- Migration: existing meetings get `groupId = null`; no mass push of state documents on first run.
- Rollback caveat: an older APK ignores the new columns/fields, but its state save would drop
  `groupId` — note it in the release notes once the feature ships.

## 5. UI spec (phone first; BOOX differences in 5.9)

**5.1 View switch.** Row in the filter bar: `[▦ Data] … [Lista | Grupy]`. Always visible.
Choice stored in DataStore (per device, not synced), default `Lista` (today's behaviour).
With no groups, `Grupy` shows the empty-state card (`Pogrupuj spotkania` + `Nowa grupa`).

**5.2 Lista view.** Unchanged flat list (newest first), rows exactly as today.

**5.3 Grupy view.** One `LazyColumn` with flattened rows (no nested lists), keys `g_<id>` /
`m_<id>`. Header row: `GRUPY` + `Zarządzaj`. Then:
- `Bez grupy` (if non-empty): plain row, count, expanded by default; its items are regular
  meeting rows.
- groups sorted pl_PL: header bar (`▸/▾`, name 18 sp, count, 48 dp). Expanded group: a framed
  block with subgroup rows (16 sp, ▸/▾, own count, 44 dp) and then the group's direct items
  (newest first). An expanded subgroup shows its items indented under a 2 dp vertical rule.
- Collapse state: `expandedIds` in `LibraryViewModel` (survives navigation to the card, not an
  app restart). Defaults: `Bez grupy` expanded, groups collapsed.
- Counters: group = its direct items + the sum of its subgroups' items; subgroup = its items.
  Under an active filter, counters show the hits.
- Empty subgroup: `Brak wpisów w tej podgrupie.` + link `Przenieś tu wpisy` (opens step 1).

**5.4 Filters (query + date).** Always search the whole library. In `Grupy`: filter meetings →
hide branches without hits → auto-expand branches with hits → counters = hits; above the list a
banner: `Wyniki z całej biblioteki · N wpisy` + `Wyczyść filtr`. Clearing restores the previous
expansion state. (Search inside a selected node = v2.)

**5.5 Assignment.**
- Card: row under the topic: `Grupa: Bez grupy` + `Dodaj ›` (or `Grupa: CRE Tech › Development` +
  `Zmień ›`); 48 dp; opens the sheet.
- Long-press a meeting row (both views): selection mode — top bar `Zaznaczono N` + `Anuluj`,
  checkbox in place of the icon, bottom bar `Zaznacz wszystko` + `Przenieś zaznaczone (N)`.
- Sheet: bottom sheet (not a full screen). Step 1 — `Przenieś do…`, subtitle `Teraz: <path>`,
  options: `Bez grupy` (only when the item is in a group), each group + count, `＋ Nowa grupa…`
  (inline field + `Utwórz`, live validation). Tapping a group → step 2 (header `‹ <group>`):
  `Bez podgrupy`, subgroups + counts, `＋ Nowa podgrupa…`. Tapping an option applies at once and
  closes the sheet. Creating applies at once too.
- Result: snackbar `Przeniesiono do: CRE Tech › Development` + `Cofnij` (5 s; revert that move).

**5.6 Zarządzaj grupami.** Entry: Settings → section „Grupy” → row `Zarządzaj grupami`, and the
`Zarządzaj` link in the tree header. Content: `＋ Nowa grupa` button; per group a row (name,
`Zmień nazwę`, `Usuń`) with its subgroups indented (name, `Zmień`, `Usuń`), a `＋ Podgrupa` link
and `N wpisów w grupie`. Dialogs: `Nowa grupa` (field + helper `np. nazwa firmy, klienta albo
osoby`, live validation, `Utwórz` disabled when invalid), rename, delete with counts (§2).

**5.7 Empty states.** No groups (in `Grupy`): card `Pogrupuj spotkania` + `Nowa grupa`.
Empty subgroup: `Brak wpisów w tej podgrupie.` + `Przenieś tu wpisy`. Filter with no hits:
`Brak wyników` + `Wyczyść filtr`.

**5.8 Accessibility / E Ink.** Touch targets ≥ 48 dp (rows, chevrons, links); TalkBack:
`CRE Tech, grupa, 12 wpisów, zwinięta` / `…, rozwinięta`, `Spotkanie · 22:58, …`; expand state
by shape (▸/▾), never colour alone; no animations, shadows, transparency or ripple; instant state
change (e-ink ghosting: check fast toggling on the BOOX); 200% font must not clip counters.

**5.9 BOOX.** Wide (≥ 840 dp): same switch + tree in the left column, the meeting card in the
right column (tapping a row opens the card, the tree scroll/expansion stays). Narrow: phone
layout. No third column.

## 6. Mockups

`docs/MOCKUPS-GROUPING.html` (opens from disk; tokens from DESIGN-SYSTEM.md):

| Fig | What |
|---|---|
| 1 | Phone — `Lista` (unchanged) + `Grupy` tree (Bez grupy expanded, Allegro expanded → Development/Marketing) |
| 2 | Phone — filter in `Grupy` (auto-expand, banner, counters = hits) + empty subgroup state |
| 3 | Phone — card row `Grupa:` + sheet step 1 / new-group inline field / step 2 (subgroup) |
| 4 | Phone — selection mode + after: snackbar `Cofnij` |
| 5 | Phone — `Zarządzaj grupami` + `Nowa grupa` dialog + delete-group dialog |
| 6 | BOOX wide — tree in the left column + card on the right |
| 7 | BOOX — `Lista` view (flat list + card) and narrow window (phone layout) |
| 8 | Implementation notes (row sizes, colours, counters, a11y, e-ink) |

## 7. Code architecture

**New:** `data/GroupEntity.kt`, `data/GroupDao.kt`, `data/GroupRepository.kt` (validation, CRUD,
delete rules, move single/bulk, dirty flag), `data/GroupTreeBuilder.kt` (pure: rows + counters +
filter/auto-expand), `drive/GroupsDocument.kt` (JSON), `drive/GroupsMerge.kt` (pure),
`ui/library/MoveToGroupSheet.kt`, `ui/library/GroupTreeRows.kt`, `ui/groups/ManageGroupsScreen.kt`
+ `ManageGroupsViewModel.kt`. Tests: `GroupTreeBuilderTest`, `GroupsMergeTest`,
`GroupRepositoryRulesTest`, `GroupValidationTest`, migration test.

**Changed:** `data/SzufladaDatabase.kt` (version 7 → 8, `MIGRATION_7_8`, entity + dao),
`data/Entities.kt` (`MeetingEntity` + 2 fields), `data/Daos.kt` (`MeetingDao`: set group single /
bulk; optional grouped counts), `ui/library/LibraryViewModel.kt` (view mode, expansion, selection,
move + undo), `ui/library/LibraryScreen.kt` (switch, tree rows, selection bar, sheet host,
snackbar), `ui/meeting/MeetingScreen.kt` + `MeetingViewModel.kt` (row `Grupa:`), `ui/settings/
SettingsScreen.kt` (section „Grupy”), `MainActivity.kt` (route `ManageGroups`, back),
`drive/AppDataStore.kt` (state fields), `drive/DriveRepository.kt` (import upsert keeps group
fields; pull/push state), the sync worker (groups.json step).

**Not touched:** recorder (`rec/`), `call/`, `playback/`, `LockGate`, TXT/PDF flows, Drive file
naming, `build.gradle.kts` except the version bump.

## 8. v1 vs later

**v1:** 2 levels; one group per item; assign to group or subgroup; `Bez grupy` pinned; `Lista |
Grupy` switch; tree view; filter auto-expand; sheet with inline create; bulk move; manage screen
(CRUD, no reorder); BOOX wide two columns; sync `groups.json` + per-meeting fields; migration.
**Later (v2):** manual order; moving a subgroup between groups; search inside a node;
“recently used” order; icons/colours; suggestions from the title/contact (no AI); asking for a
group after Stop; expand/collapse all.

## 9. Tests

**JVM (unit):**
- `GroupTreeBuilder`: 2 levels; counters = direct + sum; pl_PL sort (Ł, Ś, Ż); orphan → Bez grupy;
  cycle / 3rd level from corrupt data → Bez grupy (no crash); filter auto-expands hits; clearing
  restores expansion; tombstoned nodes hidden; 2000 items / 100 groups under ~20 ms.
- `GroupsMerge`: parallel creation on both devices (both survive); name conflict → ` (2)`;
  tombstone vs rename; tombstone expiry 30 days; determinism (both merge orders identical);
  old JSON without group fields; missing `groups.json` never clears `groupId`.
- Validation & rules: trim/empty/48 chars/diacritics/case duplicates among siblings; delete
  subgroup → items to parent; delete group → items to Bez grupy, subgroups tombstoned;
  recordings/files untouched.
- Import/upsert keeps `groupId` (existing id with REPLACE upsert).
- Migration v7 → v8: old rows `groupId = null`, data and FTS intact.

**Device E2E (Moto g200 + BOOX Note Air5 C):**
1. Create `CRE Tech › Development` from the sheet with inline create; assign one meeting and one
   call; counters right; visible on both devices after Refresh.
2. New recording / import appears in `Bez grupy` on top, expanded, without scrolling.
3. Selection mode: long-press 2 rows → `Przenieś zaznaczone (2)` → assign; `Cofnij` restores.
4. Refresh from Drive after assigning → `groupId` kept; second device gets groups + assignments;
   rename on BOOX → Moto after refresh.
5. Offline both: BOOX adds `Allegro`; Moto renames `CRE Tech` and changes the playback position
   → after sync both groups exist, the name and the position from Moto, nothing lost.
6. Delete a subgroup on BOOX while Moto has an offline item in it → the item is in the parent
   group after sync; the recording intact.
7. Search `allegro` with collapsed groups → branches auto-expand, banner shows hits; clear filter
   restores the earlier expansion.
8. Empty states; delete dialogs (counts); rename validation; `Zarządzaj grupami` from Settings.
9. BOOX wide: two columns, expand/collapse, ghosting at fast toggling, 200% font, TalkBack;
   narrow window → phone layout.
10. 1000+ items: scroll/expand smooth (no jank, tree built off the main thread).
11. App lock: the gate still hides everything (groups behind the gate); FLAG_SECURE unchanged.

## 10. Tasks (GitHub issues, project 2, Todo)

| # | Task |
|---|---|
| 38 | Data: Room v8 — `groups` table, `meeting.groupId/groupUpdatedAtMs`, DAO, `GroupRepository` rules + unit tests |
| 39 | Sync: `groups.json` + merge, `groupId` in the per-meeting state, import upsert keeps group fields |
| 40 | Tree view (phone): `Lista | Grupy`, `GroupTreeBuilder`, tree rows, Bez grupy, counters, filter auto-expand |
| 41 | Assignment UX: card row, `Przenieś do…` sheet (2 steps + inline create), selection mode + bulk move, `Cofnij` |
| 42 | `Zarządzaj grupami` screen + dialogs + Settings entry + empty states |
| 43 | BOOX: wide two columns, narrow fallback, e-ink/talkback tuning |
| 44 | E2E (Moto + BOOX) + evidence `docs/evidence/<version>/README.md` |
| 45 | Epic: groups and subgroups |

## 11. Open questions for the owner

1. **Name** — „Grupy / Podgrupy” (panel recommendation) vs „Zbiory / Podzbiory” (closer to the
   words in the request). „Temat” is taken (meeting title), „folder” is taken (Drive).
2. **Switch visibility** — `Lista | Grupy` always visible, or only after the first group exists
   (then the first group is created only from Settings)?
3. **Bez grupy position** — pinned at the top, expanded (panel: new recordings are visible at
   once) vs at the bottom?
4. **Bulk selection in v1** — keep (panel) or cut?
5. **Sync of groups** — confirm that groups + assignments should travel to the other device via
   Drive (recommended) — it is the biggest part of the work.
6. **After Stop** — ask for a group right after finishing a recording (v2?) or leave it manual.
7. **Order** — alphabetical (v1) vs manual order (v2).

## 12. Risks / pitfalls

- Do not create physical Drive sub-folders and do not tie a group to a file name — the Drive path
  is the truth.
- No whole-file LWW on `groups.json` — per record, deterministic.
- Assignments live in Room (per meeting) — not only in `groups.json`; no group name as a string
  on the meeting.
- No `INSERT OR REPLACE` on import that wipes `groupId`; no `ON DELETE CASCADE`.
- Do not reuse „Temat” for level 2, nor „folder” in the UI.
- No N levels, no many-to-many, no drag-and-drop, no animations/ripple on e-ink.
- Do not hide „Przenieś do…” only under long-press; never leave collapsed branches with an
  active filter.
- Do not clear `groupId` when `groups.json` is temporarily missing; no mass state push on
  migration.
- Playback ticks must not rebuild the tree (separate flow for rows and for position).

## 13. Round 2 — challenge verdict

_(to be filled after the panel challenge of this plan and `MOCKUPS-GROUPING.html`)_

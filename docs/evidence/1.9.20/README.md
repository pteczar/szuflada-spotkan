# Evidence — release 1.9.20 (215)

## #30 — manual library refresh pulls the state documents after the import

**Fix**

- `LibraryViewModel.refreshLibrary()` called only `ServiceLocator.drive.importFromDrive()`. A rename
  taken from the Drive file name (`import.renamed`) changed the topic but left the registry baseline
  at the pre-rename state, so the next local rename looked like "both sides changed" and ended in
  `state.push result=Conflict` / `topic.pub.conflict`.
- Now the refresh calls `pullState()` right after the import. `DriveRepository.pullState()` returns
  the `ApplyReport`; the refresh message mentions conflicts („Odświeżono. N spotkań ma konflikt do
  rozstrzygnięcia.”). A failed pull is caught and logged as `state.pull.fail`, the import result
  still shows.

**Verification on 1.9.20 (215)** — Moto `ZY22FD4CSR` + BOOX `e5775c75`, 2026-12-21, fresh test
meeting so the real data was not touched:

1. Test meeting recorded on Moto 21:07 (`id 94e7537b-0961-495e-bc36-ce7e57089f07`), topic „Pull
   Test”: `topic.apply` → `topic.exec` → `state.push id=94e7537b result=Published`;
   Drive `2026-12-21_21-07_21-08 — Pull Test.m4a`.
2. BOOX refresh → imported it (`import.file … mid=94e7537b…`); renamed on BOOX to „Pull Test X”:
   `topic.exec`, `state.write … ver=3`, `state.push id=94e7537b result=Published`;
   Drive `… — Pull Test X.m4a`.
3. Moto refresh (the fix): `import.file base=2026-12-21_21-07_21-08 — Pull Test X mid=94e7537b…`
   and **`state.pull docs=92 applied=13 skipped=0 unknown=79 failed=0 conflicts=0`** — the state
   pull now runs after the import (before the fix this line was absent).
4. Moto rename „Pull Test X” → „Pull Test X Y”: `state.pub … remoteTopic=Pull Test X localTopic=Pull
   Test X Y`, `state.write ver=7`, `state.push id=94e7537b result=Published` — no `state.conflict`,
   no `notice.put`; Drive `… — Pull Test X Y.m4a`.
5. BOOX refresh: `state.pull docs=92 applied=13 skipped=0 unknown=79 failed=0 conflicts=0`;
   `state.doc fid=1X-C4KLs ver=8 … topic=Pull Test X Y localTopic=Pull Test X Y`; list shows
   „Pull Test X Y”.
6. Cleanup: deleted on Moto with „Usuń także pliki z Dysku (do kosza)” →
   `delete.done mid=94e7537b… alsoDrive=true trashed=1`; BOOX refresh `import.hide mid=94e7537b…`;
   the Drive day folder no longer lists the file.

Suite: **316 tests, 0 failures** (`./gradlew testReleaseUnitTest assembleRelease`, BUILD SUCCESSFUL).

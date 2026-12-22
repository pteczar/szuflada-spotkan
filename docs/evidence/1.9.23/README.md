# Evidence — release 1.9.23 (218)

## #22 fix — „Zatrzymaj” left the daemon alive after a call

**Symptom (found in the repeat E2E run):** in a long-lived session, after a call, tapping „Zatrzymaj”
showed the disarm message and the control folder disappeared, but `pidof szuflada-call` still
returned the daemon pid; `CALL ended: gaszę powiadomienie i znacznik` never appeared. On a device
probe (1 s loop) the control folder vanished ~1 s after the tap. Without a call in the session
(armed 23:19:33, no call → „Zatrzymaj” at 23:20) the same button stopped the daemon in ~2 s — the
defect only showed up after the first call.

**Cause:** `CallArmer.stopAndImport` waited for `daemon.log.contains("DONE ")`. In a live session
the first call makes the daemon print `BROADCAST pl.teczar.szuflada.CALL_SEGMENT_DONE at=…` into the
control log — the substring `DONE ` is in `CALL_SEGMENT_DONE ` → the wait loop exited at once,
`dir.deleteRecursively()` removed the folder (and `audio.stop` with it) before the daemon's loop
polled the marker, so the daemon kept recording until a reboot/kill.

**Fix:** `CallArmer.daemonDone(text)` = contains `DONE live at=` or `DONE bytes=` (the two real exit
lines of `CallDaemon`). Unit tests: `LongLiveSessionTest` +2 (segment-broadcast line is not DONE;
real exit lines are) — **327 tests, 0 failures**.

**Verified on 1.9.23 (218), moto g200 5G (A12), `ZY22FD4CSR`:**

- Armed 23:28:17 (`sesja 20261222_232817 pid=31979 live=true`) → call 23:29:08 →
  `import.encode mid=call-live_20261222_232908 bytes=1248000` → „Zatrzymaj” →
  t+3 s `pid=31979`, t+7 s **no pid**, `CALL ended: gaszę powiadomienie i znacznik` 23:29:54.174,
  control folder gone, message „Nagrywanie do wyłączenia zatrzymane — nowych rozmów nie było.”
- Re-armed same build: `sesja 20261222_233011 pid=713 live=true`, banner „Nasłuchuje od 23:30”.
- Repeat run with Drive reconnected: calls at 23:13:02, 23:13:57, 23:15:42, 23:22:28, 23:29:08 →
  five separate entries, each **„Na Dysku”** (uploaded), each opened from the list right after the
  call (library refresh fix from 1.9.22 works). Removed via the app: `delete.done … alsoDrive=true
  trashed=1` for all five.
- Quirk: the system „Allow USB debugging?” dialog for the app key (`61:E4:5B…`) appeared again
  after the 1.9.23 install and once more on a later arm; it can be tapped from the PC: checkbox
  `Always allow from this computer` [102,1220][975,1300] → tap (538,1260), verify `checked=true`,
  `Allow` [823,1350][983,1485] → tap (903,1417).
- Left armed for the 24 h battery measurement: session `20261222_233011`, pid 713, 23:33.

**Note:** the first run (1.9.22) still shows `pid=22479` alive after „Zatrzymaj” — that is the same
defect; the daemon was stopped manually by re-creating `audio.stop` (→ `CALL ended` 23:18:16).

## BOOX Note Air5 C (`e5775c75`) — 1.9.20 → 1.9.23

- `install -r` Success, `versionName=1.9.23`, `enabled=0` (no `pm enable` needed).
- Library loads; Settings: „Konto p.teczar@gmail.com · Połączono”, the call section („Nagrywanie
  rozmów”) is absent — `hasTelephony` gate, BOOX has no telephony.
- Sync both ways: a call recorded on the Moto at 23:41:46 → BOOX refresh „Gotowe / Odświeżono: 1
  nowych spotkań.” → row `000000000 · 22 grudnia 2026 · 23:41–23:41 · 00:11 · Na Dysku` on top;
  after deleting it on the Moto (`delete.done … trashed=1`) BOOX refresh → row gone
  („Zaktualizowano: 1 wpis bez kopii na Dysku.”). No crash in logcat.
- Moto after unplugging USB went to `AC powered: true` (charger) — still charging, so the 24 h
  battery run has not started.

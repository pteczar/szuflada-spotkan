# Evidence — release 1.9.22 (217)

## #22 — opt-in long-lived call recording mode ("nagrywaj do wyłączenia")

**What**

- `CallDaemon` — new argument `live`: the daemon stays alive between calls. Every call (audio-mode
  `MODE_IN_CALL`) opens its own session directory `calls/live_<yyyyMMdd_HHmmss>` (`audio.active`
  while writing → WAV + sidecar + `audio.done` on close) and sends a `CALL_SEGMENT_DONE`
  broadcast so the importer adds the entry without opening the app. The mode poll (`getMode()`)
  now runs on every loop iteration, not only when a data chunk arrives — the stream can go quiet
  right after a call. `READ_ERROR` reopens the source instead of ending the arming; the VoIP
  poller (`dumpsys audio` every 3 s) does not start in this mode; idle sleep 40 ms. Default
  (no `live`) path is untouched: one arming = one session, auto-stop as before.
- `CallArmer` — `long_lived_mode` switch in the `calls` prefs; `armed_long_lived`; `armedLongLiveDead`;
  `recoverStaleLiveSessions` (closes `audio.active` sessions left by a killed daemon);
  `cleanupControlDirs`; control dir marker `live.control`; `stopAndImport` removes the control
  directory (log only) in this mode; `Result.Armed(longLived)`.
- `CallImporter` — skips dirs with `live.control` and `audio.active`; `isEmptySessionJunk` knows
  `audio.done`.
- `CallEndedReceiver` — new action `CALL_SEGMENT_DONE`: import only (no notifier hide, no
  `forgetArmed`); manifest updated.
- UI — settings switch „Nagrywaj każdą rozmowę do wyłączenia” (with private-calls warning), armed
  banner „Nagrywam każdą rozmowę do wyłączenia”, red banner „Nagrywanie rozmów padło” + „Uzbrój”
  when the daemon vanishes, notifier and boot-notification texts, disarm message.
- Library — `state` is shared `Eagerly` instead of `WhileSubscribed(5 s)` (the DB stream went quiet
  while the app sat in the background during a call) and the list scrolls to the top when its
  first row changes (the lazy list kept its old anchor and hid the new call).
- Tests: `LongLiveSessionTest` (6) — 325 tests total, 0 failures.

**Verified on 1.9.22 (217)** — moto g200 5G (Android 12, API 31), `ZY22FD4CSR`, 2026-12-22:

1. Switch on in Settings (`checked=true`) → arm: `CALL arm: tcpip:61579 -> restarting in TCP mode
   port: 61579`, `brama otwarta na 127.0.0.1:61579`, `transport=tcp`, `CALL arm: demon wystartował,
   sesja 20261222_222013 pid=19760 live=true`; TICK `live=idle`.
2. Call 1 (~17 s): `CALL SEG_OPEN` → `LIVE SEG_CLOSE dir=live_20261222_222132 bytes=1680000
   wav=1680000` → `BROADCAST pl.teczar.szuflada.CALL_SEGMENT_DONE` → `CALL segment done: wciągam
   rozmowę do biblioteki` → `import.encode mid=call-live_20261222_222132 bytes=1680000` →
   `Zaimportowano rozmów: 1 (pominięte 1, błędy 5)`; daemon still alive (pid 19760, `live=idle`).
3. Call 2 (~18 s) → separate entry: `import.encode mid=call-live_20261222_222354 bytes=1728000`.
   Library: `000000000 · 22 grudnia 2026 · 22:21–22:21 · 00:17` and `… · 22:23–22:24 · 00:18`,
   both „Na tym urządzeniu · oczekuje na wysłanie”.
4. `kill -9 19760` → after ~15 s (heartbeat) banner „Nagrywanie rozmów padło / Demon zniknął, więc
   telefon nie nagrywa… [Uzbrój]”. „Uzbrój” → `CALL arm: transport=tcp`, new session
   `20261222_222636` pid 23600 `live=true`.
5. „Zatrzymaj” → `CALL ended: gaszę powiadomienie i znacznik`; daemon gone, control dir removed;
   message „Nagrywanie do wyłączenia zatrzymane — nowych rozmów nie było.”
6. Reboot → `service.adb.tcp.port` empty, `adb_wifi_enabled=0`, no banner, switch still
   `checked=true`; BootReceiver notification ~2 min after boot: „Nagrywanie rozmów jest wyłączone”
   with bigText „… Tryb długożyjący jest włączony w ustawieniach — po restarcie trzeba uzbroić go
   jeszcze raz, bo demon nie przeżywa restartu telefonu.”
7. After reboot: wireless debugging on → arm: `NSD: port 42397…`, `tcpip:61579 -> restarting in
   TCP mode port: 61579`, `brama otwarta`, `transport=tcp`, `demon wystartował, sesja
   20261222_223808 pid=27376 live=true`; banner + notifier „Nagrywam każdą rozmowę do wyłączenia”.
8. Call after reboot → `import.persist mid=call-live_20261222_223856` → entry `22:38–22:39 · 00:16`.
9. Library refresh: before the fix, returning to the app after a call showed the pre-call snapshot
   (22:38 top, 22:40 missing though in DB); after the fix a call at 22:47 → returning to the app
   shows `22 grudnia 2026 · 22:47–22:47 · 00:14` at the top (and the earlier 22:44 row), no
   force-stop.
10. Note: after an app update (`install -r`) the first loopback arm asked „Allow USB debugging?”
    for the app key (61:E4:5B:C7…) again; accepted with „Always allow from this computer”. After
    a reboot the key was remembered (no dialog).
11. Test entries removed through the UI: 6 × `000000000` live calls and the leftover
    `call-20261222_214906` (`delete.done … alsoDrive=true trashed=0`).

**Pending (AC6):** 24 h idle battery measurement — phone left armed in the long-lived mode on
2026-12-22 22:46 (session `20261222_224633`, pid 3430), battery 60 % at 22:50. To be recorded
in the issue before closing.

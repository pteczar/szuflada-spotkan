# Evidence — release 1.9.21 (216)

## #31 — recording calls without Wi-Fi: the adbd loopback door (`tcpip`)

**Why**

Wireless debugging needs a Wi-Fi client link (`AdbDebuggingManager` → `ADB_WIFI_ENABLED=0` on
disconnect), and the daemon is one-shot, so every call re-armed over adbd. Away from Wi-Fi there
was no recording.

**What**

- `LoopbackDoor` — random port from the dynamic range 61000–65535, picked once per install,
  stored in the `calls` prefs (never 5555).
- `LocalAdb.requestTcpip(port)` sends the `tcpip:<port>` service over the current connection
  (`shell()` refactored onto `openService()`); `connect(port = …)` takes the target port.
- `CallArmer.connect`: (1) try the door on `127.0.0.1:<port>` (no Wi-Fi needed), (2) if closed and
  Wi-Fi is on: TLS → `tcpip:<port>` → reconnect via loopback, (3) debug builds keep the old
  `127.0.0.1:5555` path. Dedicated message when the door is closed and there is no Wi-Fi.
- `BootReceiver` notification now tells the owner to enable Wi-Fi + wireless debugging once after
  a reboot (the door is not persistent: `service.adb.tcp.port` is cleared on boot).
- Default: always on (owner's decision — no switch). Note: the listener still requires an
  authorized RSA key (unknown key → "Allow USB debugging?" dialog); the app's own traffic is
  loopback only; the door closes itself at reboot.

**Verified on 1.9.21 (216)** — moto g200 5G (Android 12, API 31), `ZY22FD4CSR`, 2026-12-22:

1. Wi-Fi on, wireless debugging on → arm (app button): `CALL arm: tcpip:61579 -> restarting in
   TCP mode port: 61579`, `CALL arm: brama otwarta na 127.0.0.1:61579`, `CALL arm: transport=tcp`,
   `CALL arm: demon wystartował, sesja 20261222_214031 pid=20647`; `service.adb.tcp.port` = 61579.
2. Wi-Fi off (`svc wifi disable` → `adb_wifi_enabled` went 0, TLS gone, `service.adb.tcp.port`
   still 61579) → arm again: `CALL arm: transport=tcp`, daemon `pid=21205`, no `tcpip` step.
   Real call `tel:000000000` (~20 s): `CALL SEG_OPEN`, `AUDIO_START bufPeak=32388`,
   `CALL SEG_CLOSE bytes=1920000`, `import.encode mid=call-20261222_214127 bytes=1968000`,
   `Zaimportowano rozmów: 1`; library entry „000000000 · 22 grudnia 2026 · 21:42–21:42 · 00:20”
   („Na tym urządzeniu · oczekuje na wysłanie”) — test entry deleted afterwards
   (`delete.done mid=call-20261222_214127 alsoDrive=true trashed=0`).
3. Reboot → `service.adb.tcp.port` empty, `adb_wifi_enabled=0`; arm without Wi-Fi shows
   „Brak Wi-Fi, a brama bezprzewodowa jest zamknięta — po restarcie telefonu otwiera ją pierwsze
   połączenie z Wi-Fi. Włącz Wi-Fi choćby na chwilę i uzbrój ponownie; potem nagrywanie działa
   już bez Wi-Fi.”
4. Wi-Fi + wireless debugging again → arm: `tcpip:61579 -> restarting in TCP mode port: 61579`,
   `brama otwarta na 127.0.0.1:61579`, `transport=tcp`, `demon wystartował, sesja 20261222_214906
   pid=27388` — the cycle is repeatable.

Suite: **319 tests, 0 failures** (`./gradlew testReleaseUnitTest assembleRelease`, BUILD SUCCESSFUL).

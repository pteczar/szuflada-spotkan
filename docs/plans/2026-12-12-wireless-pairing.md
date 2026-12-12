# Wireless capture: what Stage 0 proved, and the plan that follows (v4)

> Stage 0 is **closed**. Everything below was measured on the phone on 12 December 2026, not inferred.

## The finding that changed the design

**Pairing is unnecessary.** SPAKE2 was going to be ~680 lines of crypto; it is now zero.

Why: the `adb_keys` file on this phone already authorises the app's key once it is written in the **correct binary format**. The app then presents a self-signed X.509 certificate built from that same key on the wireless port, and `adbd` accepts it. No code, no pairing dialog, no computer.

Proof, in order, from `logcat`:

1. Before the key fix — `adbd: Invalid base64 key AAEAAK…` ×3 and `CERTIFICATE_VERIFY_FAILED`. Our `LocalAdb` wrote the key as `len|modulus|len|exponent`, which `adbd` cannot parse. **This is the root cause of the “Allow” dialog coming back after every restart.**
2. After writing the key in the Android format (`android_pubkey`, 524 B) and granting it once over USB: `TLSPROBE: TLS handshake OK: TLSv1.3, TLS_AES_128_GCM_SHA256` → `wynik shell: uid=2000(shell) …` → `SUKCES: sesja TLS ma uid=2000, bez komputera i bez kodu`.
3. After a **full restart** of the phone: `adb_wifi_enabled=0` (wireless debugging switches itself off), so it was turned on by hand; then `NSDPROBE` found `adb-ZY22FD4CSR-dIChef → 192.168.100.138:41651`, and the TLS probe against that port again returned `uid=2000(shell)` **with no dialog**.

So the honest promise: **no computer, ever; after each restart one trip to Settings to switch wireless debugging on.** Everything else is automatic.

## What the pieces are now

| Layer | Implementation | Status |
|---|---|---|
| adb public key | `AdbPubkey.kt` — 524-byte `android_pubkey` (words, n0inv, modulus, rr, exponent), verified field-by-field against a real `adbkey.pub` | written, proven on device |
| identity for TLS | self-signed X.509 built in-repo from that RSA key (`TlsProbe.selfSignedCertificate`), presented via a one-alias `X509ExtendedKeyManager` | written, proven |
| transport | cleartext `CNXN` → device `STLS` → our `STLS` → TLS 1.3 → `OPEN shell:`; `AUTH` never happens on this path | written, proven |
| port discovery | `NsdManager` lookup of `_adb-tls-connect._tcp`, service name `adb-<serial>-<suffix>`, port from the SRV record | written, proven |
| pairing / SPAKE2 | **not needed** | dropped |
| BouncyCastle | **not needed** (platform `SSLSockets.exportKeyingMaterial` exists from API 31, and this design does not even need the exporter) | dropped |
| manual steps | switch wireless debugging on after a restart; once per network tick “Always allow on this network” | measured |

## What is left to build

### Task 1: Move the proven probe into the real client
- `LocalAdb` gets a wireless mode: discover port → `CNXN`/`STLS`/TLS → `OPEN shell:<cmd>`; the current plaintext 5555 path stays behind a flag until the acceptance run passes.
- Keep the daemon-critical behaviour untouched: 4 s connect, 120 s approval window, `shell()` framing, “wait for `audio.pcm` inside the same shell”. Replay test before and after.
- Delete the probe files (`TlsProbe`, `NsdProbe`, `CallSourceProbe`) once the real path is in.

### Task 2: Arming without the computer
- Arrow: tap the handset icon → discover → TLS → start daemon (detached, `--nice-name`) → heartbeat ≤ 5 s → `ARMED`, else `ARMED_FAILED` naming the step.
- Failure messages in Polish: brak debugowania bezprzewodowego, port nieznaleziony, klucz nieznany („otwórz opcje programisty i zezwól raz”), demon nie wystartował.

### Task 3: Survive a restart without the owner hunting
- Boot receiver: if `adb_wifi_enabled` is 0, show a one-line banner with a deep link straight to the Wireless debugging screen. The app cannot flip that setting itself (needs `WRITE_SECURE_SETTINGS`).
- After the toggle, discovery and TLS are automatic — proven above.

### Task 4: Acceptance (laptop off)
1. Restart → switch wireless debugging on → arm → call 20 s → stop.
2. Entry with the „Rozmowa" chip, both sides audible, `Na Dysku` after sync.
3. Log `transport=tls keyfp=…` and require it — a silent fallback to 5555 fails the test.
4. Repeat on the release APK; `am force-stop` during a recording must not stop the daemon.

## Facts worth keeping in the repo

- `adb_wifi_enabled` is 0 after every restart on this build — the toggle is manual.
- The wireless port is **random** (38789 → 39249 → 41651 across three adbd restarts) and changes on every toggle; `getprop service.adb.tls.port` is empty; mDNS is the only automatic source.
- `adb_keys` entries must be the 524-byte `android_pubkey`; anything else logs `Invalid base64 key` and silently never authorises.
- `NsdManager.resolveService` fires `FAILURE_ALREADY_ACTIVE` (code 3) if the same service is resolved twice concurrently — resolve once per discovery event.
- The wireless listener is reachable on `127.0.0.1` from the phone itself, and on the LAN IP; the resolved mDNS address is the LAN one, so take the **port** and connect to loopback.

## Risks left

| Risk | Mitigation |
|---|---|
| Key format differs on another Android version | the encoder follows `libcrypto_utils/android_pubkey.cpp`; test on the tablet too if it ever gets a phone build |
| Wireless debugging silently off after restart | banner + deep link; stated in the promise |
| Discovery returns another device (laptop's adb server on the same network) | match the service name prefix `adb-<serial>` of this device, or connect only to the resolved port on loopback |
| Nothing else: no crypto to get wrong | — |

## Out of scope

- SPAKE2, pairing codes, BouncyCastle (all dropped).
- Root, Shizuku, a second app.
- Auto-stop on call end (#13), tablet parity (#15), transcription without the laptop.

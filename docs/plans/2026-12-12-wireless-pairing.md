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

## Stage 1 — measured while wiring it into the app (same night)

The probe logic is now part of `LocalAdb` (`connectWireless`), with discovery in `WirelessDiscovery`
and the TLS layer extracted to `AdbTls`. Facts that changed the design:

| Measurement | Consequence |
|---|---|
| mDNS advertised `_adb-tls-connect._tcp` once (23:20) and then **went silent while adbd kept listening** (23:28–23:31); port 38585 answered the whole time | mDNS cannot be the only way to find the port |
| Scanning all 65 535 loopback ports by trying to bind them took **6.7 s** and found **37 busy** ports, among them adbd's 38585 | a scan is a usable fallback: no permissions, no dependency |
| Filtering those 37 candidates by sending `CNXN` and waiting for `STLS` identified **exactly one** port | the filter is precise, no false positives |
| First successful port is cached; the next attempt skips discovery entirely | arming stays fast in normal use: 0.9 s from cache |
| Full arming over TLS, phone on Wi-Fi, laptop only watching the log: `CALL arm: transport=tls` → daemon pid → `audio.pcm` growing at 48 kHz → `audio.stop` → `audio.wav` 768 044 B | the wireless path carries a real recording end to end |

### Discovery order now in the code
1. port cached from the last success (milliseconds),
2. mDNS lookup of `_adb-tls-connect._tcp` (4 s budget, resolves serialized),
3. loopback scan: `bind` each port in `32768..65535`, then `1024..32767`, filter by the `STLS` greeting in 8 parallel threads,
4. otherwise a Polish message telling the owner to switch wireless debugging on.

### Still open
- `PortScanProbe`, `NsdProbe`, `TlsProbe` and `CallSourceProbe` are measurement scaffolding and must be deleted before the release is called finished.
- The scan runs on the arming thread; on a cold start it means ~5 s between the tap and `ARMED`. Decide whether the UI shows progress.
- The fallback to `127.0.0.1:5555` remains only for the transition; the acceptance test must pass with it disabled.

## Review of v4 — what was fixed the same night, what is queued

A security/UX pass over the plan and the call-capture code found two defects that would have cost a
real recording, plus a set of hardening items. Each claim was checked in the code before acting; two
are fixed and measured, the rest are queued with reasons.

### Fixed and measured

1. **The importer could delete a recording in progress.** `SzufladaApp.onCreate` runs
   `CallImporter.importPending` on *every* process start — including a WorkManager wake-up during a
   call — and `importSession` ends with `dir.deleteRecursively()`. The armed directory was eligible.
   Fix: the armed session is skipped while `audio.stop` is absent (`CallImporter.importPendingNow`).
   Measured after: killing the app process and restarting it during recording left the directory
   intact, `audio.pcm` grew 336 000 → 624 000 B and the daemon pid never changed.
2. **Arming reported success without a live daemon.** The old sequence signalled the previous daemon,
   slept 900 ms and asked for its pid — which still answered while a long WAV was closing. Fix: wait
   for the old pid to disappear (20 × 300 ms, then a forced kill), truncate `daemon.log`, start, then
   require a fresh `READY ` line before `rememberArmed`. Measured: `CALL arm: transport=tls … pid=9892`
   two seconds after the tap; stopping produced `audio.wav` (768 044 B) and the process exited.
3. **`isArmed` lied about a dead daemon.** It only checked that `audio.pcm` existed. Fix: require a
   file timestamp younger than 15 s (the daemon prints `TICK` every 5 s).
4. **Key file was written non-atomically.** A truncated `id_rsa.pk8` made the app silently generate a
   new key while the phone still trusted the old one in `adb_keys`. Fix: write `id_rsa.pk8.tmp` and
   rename over the real file; the `.pub` comes from the same key in one format. Explicit “the key was
   recreated, grant it once” messaging is still missing — queued.

### Queued, with the reason

| Item | Why not now |
|---|---|
| Revoke / rotate action in the UI, plus a lost-phone scenario written down | needs a small settings screen; the plan should own it before the feature ships |
| Refuse arming when the build is debuggable, pin the signing certificate | the release build is not debuggable today, but the rule belongs in the plan |
| Persisted “recording armed since HH:MM · 0:12:34 · FULL/DEGRADED” notification with Stop | UI work; today the only proof is a one-off message |
| `BOOT_COMPLETED` receiver that closes the last session and shows the deep-link banner | Task 3 of this plan, not started |
| Disable the 5555 fallback in release, pin the adbd certificate | the fallback keeps the current build usable; it goes away with the acceptance run |
| Mark `mic`-sourced sessions as DEGRADED and split long windows | changes what an entry means in the library — a product decision, not a bug fix |

## Stage 2 — what shipped after the review (12–13 December 2026)

Everything below was measured on the Motorola `ZY22FD4CSR`, release build, with the phone on
`wlan0 192.168.100.138` and wireless debugging enabled by hand.

| Item from the review | What is in the build now | Measurement |
|---|---|---|
| Revoke / rotate | Settings → “Nagrywanie rozmów” shows the key fingerprint (SHA-256 of the 524-byte `android_pubkey` blob) and a “Odwołaj dostęp powłoki” action that stops the daemon, deletes `id_rsa.pk8`/`.pub` and clears the armed marker. The revocation text says the phone still remembers the old print and that the new key needs a tap on “Zezwól” with a cable at hand. | Fingerprint on screen matched the probe log (`F4:FE:FB:9F:…`). The revoke action was **not** pressed on the live device: it cuts the only working path until a new key is authorized. |
| Persisted armed notification with Stop | `CallStatusNotifier`: “Szuflada nagrywa rozmowy · nasłuchuje od HH:MM”, ongoing, Stop action writes `audio.stop` and hides the notification. The receiver works with a dead app process. Re-posted on app start while armed. | `dumpsys notification` shows the record with `actions=1`; Stop stopped the daemon and the import produced one entry. |
| Do Not Disturb | Channel is `IMPORTANCE_DEFAULT` (silent channels are hidden under DND — measured `mIntercept=true`, `mSuppressedVisualEffects=511`). With the owner's policy access granted, the channel sets `setBypassDnd(true)`. | After the grant: `mBypassDnd=true`, `mIntercept=false`, `mSuppressedVisualEffects=0` with Bedtime mode still on. |
| `BOOT_COMPLETED` | `BootReceiver` clears the armed marker after a reboot (the shell daemon cannot survive it) and posts one deep-link notification to the developer options when wireless debugging is off. | Logic only; a clean “reboot → one tap” run is still to do. |
| No plaintext transport in release | `CallArmer.connect` throws the wireless failure in non-debuggable builds instead of falling back to `5555`; without Wi-Fi it refuses with a Polish message. | Release build; arming still uses `transport=tls`. |
| `mic` means DEGRADED | The daemon's `SOURCE <n>` line is parsed at import and stored as `meeting.captureSource` (Room v5). The library row shows “Jedna strona — z mikrofonu” for any source other than `VOICE_CALL`. | This phone grants `SOURCE 4` (`VOICE_CALL`, both sides). A synthetic session with `SOURCE 1` produced the warning chip end to end. |
| Probe scaffolding | `TlsProbe`, `NsdProbe`, `PortScanProbe`, `CallSourceProbe` and their marker branches are gone from the APK. | Release build contains no code path triggered by a file in shared storage. |
| Auto-stop when the call ends | `CallSilenceRule` (pure, unit-tested): the daemon flips `sawAudio` on the first 5 s window with `peak >= 300`, then ends the session after 25 s below the threshold — it writes `audio.stop`, finishes the WAV and exits. Without prior audio it never stops, so an all-day arming does not close itself. | `TICK … peak=0 window=0` every 5 s while idle, no `AUTO_STOP`, daemon alive past 30 s. The stop itself still needs a real call: `VOICE_CALL` delivers zeros unless a call is up. |
| Junk sessions | A session directory with no audio older than an hour is deleted at import instead of being counted as a failure forever. | Eleven leftover directories were removed; the new rule drops a recreated one on the next start with no error line. |

Still open: the degraded split of long recordings.

### VoIP (WhatsApp, Telegram) — built, waiting for one call

`VOICE_CALL` is silent during a VoIP call, so the daemon listens for the other app instead:

- `VoipPresence` parses `dumpsys audio` for an active recorder owned by another package, dropping
  `HOTWORD`, `VOICE_RECOGNITION`, `UNPROCESSED` and our own `com.android.shell`. Seven unit tests
  run on the format measured on this phone.
- While such a recorder exists, `VoipCapture` writes `voip.pcm` from a second `AudioRecord(MIC)`;
  the file opens with the call and closes when the app lets go.
- Auto-stop is `AUTO_STOP reason=voip` 15 s after that recorder disappears — the silence rule
  cannot work on microphone audio.
- Import picks the longest of `voip.pcm` / `audio.pcm` / `audio.wav` and marks a `voip.pcm` import
  as `MIC`, so the row carries “Jedna strona — z mikrofonu”.

Measured: `VOIP micConcurrent=ok` — the second recorder opens next to `VOICE_CALL`. Unverified:
whether Android gives us real audio while WhatsApp holds the microphone (a second capture may
receive silence), and which source WhatsApp reports.

### Certificate pinning: measured impossible on this device

The review asked for a pinned adbd certificate. Implemented, then measured: `adbd` presents a
**different certificate on every connection**. Three consecutive arm attempts produced three
different SHA-256 values (`E4A4C9F9…`, `62B0780A…`, `FE0B41D4…`), so the pin never matched on the
second connect and — because the release build no longer falls back to `5555` — arming failed with
“certyfikat debugowania telefonu się zmienił”. The pin was reverted and the finding written into
`LocalAdb.connectWireless`. What still holds: the socket goes to `127.0.0.1` only, the peer must
speak the ADB binary protocol and answer `STLS`, and the session is only useful if our key is
already authorized in `adb_keys`. A fake adbd on loopback could at most *accept* our commands; it
cannot read the phone or our data.

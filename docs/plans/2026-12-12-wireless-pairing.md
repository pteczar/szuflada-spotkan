# Wireless pairing inside Szuflada — implementation plan (v3)

> **For Hermes:** execute task-by-task; nothing merges until Stage 0 passes. Panel A (3 roles) and Panel B (Gemini) findings are folded in; every row names the source it was checked against.

**Goal:** the phone build pairs itself with its own `adbd` over Android wireless debugging, so arming a call needs **no computer**. One tap on the system dialog after each restart remains — `AdbKeyStore` forgets the wireless-debugging authorisation on this phone every boot (repo record `docs/FEATURE-CALL-RECORDING.md` rows 19–23; measured 12 December 2026). "Zero taps ever" is struck from the plan as false.

**Architecture:** wireless ADB is **one connection with an in-band upgrade**: cleartext `CNXN` → device `STLS` → host `STLS` → TLS 1.3 with our client certificate → `OPEN shell:`. Inside TLS `AUTH` never runs; adbd compares the certificate's public key against `adb_keys`. Pairing is a separate short-lived connection to the **pairing** port: TLS 1.3 first, 64 bytes exported with label `"adb-label\0"`, appended to the six digits, then SPAKE2 (`spake25519`) and an AES-128-GCM `PEER_INFO` carrying our adb public key.

**Tech stack — decided by the owner: zero new dependencies.** Everything comes from the platform that already ships in the app's runtime, plus code written in this repo:

| Need | Source | New dependency |
|---|---|---|
| TLS 1.3 + keying-material exporter | `android.net.ssl.SSLSockets.exportKeyingMaterial(...)`, API 31 | none |
| Client certificate from the adb RSA key | ~120-line DER builder + `java.security.Signature` (`SHA256withRSA`); the public key half is already DER via `RSAPublicKey.getEncoded()` | none |
| Trust-all peer check (pairing authenticates by SPAKE2, not by the server cert) | ~15-line `X509TrustManager`; identity supplied by a custom `X509ExtendedKeyManager` instead of a `KeyStore` | none |
| SPAKE2 (`spake25519`: edwards25519 arithmetic, SHA-512, mask points M/N, cofactor fix, transcript) | written in-repo as pure Kotlin, ~350 lines | none |
| HKDF-SHA256, AES-128-GCM | `javax.crypto.Mac`, `javax.crypto.Cipher("AES/GCM/NoPadding")` | none |
| adb public-key encoding (520-byte `android_pubkey` → base64 text) | written in-repo, ~60 lines | none |
| Port discovery | `NsdManager` (platform), typed port as the documented fallback | none |
| Unused baggage | delete `dev.mobile:dadb:1.2.6` (declared, only mentioned in a comment) | −1 |

Nothing to update, nothing to fetch, no R8 rules for a foreign TLS stack, and the APK does not grow by megabytes. The price, stated plainly: **we own the crypto code**, so its correctness is proven by tests against real vectors, not by trusting a library.

**Why not the 5555 shortcut:** `adb tcpip 5555` dies with the next restart, `setprop persist.adb.tcp.port` is refused to `shell`, and that listener is a **plaintext legacy** path using `A_AUTH` — not the wireless-debugging TLS port.

---

## Ground truth (AOSP sources + verified ports of them)

| Fact | Source |
|---|---|
| Pairing: TLS first, peer cert **not** verified; transport: client cert **required** (`SSL_VERIFY_PEER\|SSL_VERIFY_FAIL_IF_NO_PEER_CERT`) | `pairing_connection.cpp`; `tls_connection.cpp`; `daemon/auth.cpp` |
| Exporter: `label="adb-label\0"`, `label_len=10`, `context=NULL`, `len=64` — the NUL belongs to the label | `tls_connection.cpp` (`sizeof(kExportedKeyLabel)`) |
| PAKE password = 6 ASCII digits ‖ 64-byte exporter = 70 bytes, no separator | `pairing_connection.cpp` `SetupTlsConnection` |
| SPAKE2 is **BoringSSL `spake25519`**, not RFC 9382: `password_hash = SHA-512(password)`, fixed mask points M/N, cofactor fix on the mask scalar, transcript = SHA-512 over length-prefixed client_name, server_name, alice_msg, bob_msg, DH point, password_hash; message 32 B, key 64 B | `pairing_auth.cpp`; BoringSSL `spake25519`; `adb-kt` `PairingAuth.kt` |
| Names are 16 bytes incl. NUL: `adb pair client\0`, `adb pair server\0`; **we are Alice** (TCP client = TLS client) | `pairing_auth.cpp` `kClientName`, `kServerName` |
| Header = version `0x01` ‖ type ‖ uint32 length big-endian; type `0x00` = `SPAKE2_MSG`, `0x01` = `PEER_INFO`; version≠1, unknown type, length 0 or >16384 must be rejected | `proto/pairing.proto`, `ReadHeader` |
| `PEER_INFO` plaintext = exactly 8192 B: byte 0 = `0x00` (`ADB_RSA_PUB_KEY`), then the `.pub` text (base64 of the 520-byte `android_pubkey` + space + comment), zero-padded; ciphertext payload = 8208 | C struct; `adb_wifi.cpp`; `adb-kt` `PeerInfo.kt` |
| The device's reply must be type `0x01` (`ADB_DEVICE_GUID`); any other type = pairing failed even if decryption worked | `pairing_connection.cpp` `DoExchangePeerInfo` |
| AES key = HKDF-SHA256(IKM = the 64-byte SPAKE2 output, salt empty, info `"adb pairing_auth aes-128-gcm key"`, L=16); nonce = 8-byte little-endian counter ‖ 4 zero bytes, separate send/receive counters; 16-byte tag, no AAD | `aes_128_gcm.cpp` |
| TLS pinned to 1.3 (min = max) | `tls_connection.cpp` line 221 |
| Two ephemeral ports: pairing `_adb-tls-pairing._tcp` (alive only while the dialog is open; stops after one success or ~20 bad codes), transport `_adb-tls-connect._tcp` (re-randomised at every adbd start and every toggle) | `adb_wifi.cpp`; measured: `getprop service.adb.tls.port` empty |
| The mDNS **service name is the device GUID**, not a port list; the port travels in the SRV record | `client/adb_wifi.cpp` (`adb_secure_connect_by_service_name(device_guid)`, `mdns_get_pairing_service_info`) |
| Transport auth = certificate comparison (`EVP_PKEY_cmp`); `AUTH` is skipped there and exists only on the plaintext 5555 listener | `daemon/auth.cpp`, `adb_wifi.cpp` |
| Android ships a **public exporter from API 31** — `SSLSockets.exportKeyingMaterial(socket, label, context, keyLength)` | Android API reference, `Added in API level 31` |

## Candidate source code (licences checked 12 December 2026)

| Repo | Licence | Covers | Verdict |
|---|---|---|---|
| `rhythmcache/adb-kt` | Apache-2.0 | pairing + TLS transport in Kotlin (uses BC TLS) | reference for SPAKE2/`PEER_INFO`; its BC dependency is now unnecessary |
| `xswl369/android-wireless-debug` | Apache-2.0 | pure-Java SPAKE2 + adb client | second opinion — check its M/N points and cofactor fix before trusting it |
| `Flyfish233/spake2-java` | GPL-3.0 | SPAKE2 only | rejected — licence would infect the app |

---

## Stage 0 — on the phone, not on the laptop

The panel's strongest correction: a desktop JVM proves BoringSSL↔BouncyCastle, which is no longer the plan, and proves nothing about Conscrypt, the loopback listener, or mDNS. Stage 0 therefore runs inside a debug build on the phone.

### Task 0.1: Settle the promise with a measurement first (cheapest, most decisive)

- Pair a **scratch** key from the laptop over Wi-Fi, restart the phone with the laptop off, reconnect with the stored key.
- Write down what happens: accepted silently, "Allow" tap, or a fresh code — plus the delay.
- This decides whether the goal is "no computer, one tap per boot" or something better. **If the answer differs, the promise is renegotiated with the owner before Stage 1.**

### Task 0.2: On-device harness — pair, then `id`

- Debug-only entry point: enter pairing port + code, run pairing with the code that will ship (platform TLS), then open a `shell:` connection presenting the certificate and print `uid=2000(shell)`.
- Gate: `PAIR OK`, decrypted reply type `0x01`, and `id` returns `uid=2000(shell)`.

### Task 0.3: Negative tests, same harness

- Connect **without** a client certificate → handshake must fail.
- Connect **with a certificate from a different key** → rejected, even though pairing "succeeded".
- Wrong six digits → typed `WrongCode`, not a timeout; the pairing port closes after repeated failures, so the dialog must be reopened.

### Task 0.4: Port discovery

- Can the phone resolve its own `_adb-tls-connect._tcp`? Try `NsdManager` (needs `CHANGE_WIFI_MULTICAST_STATE` + `MulticastLock`) with Wi-Fi on, Wi-Fi off, wireless debugging toggled.
- Record whether the port is visible; if not, the typed port is the primary path and mDNS a convenience.

### Task 0.5: Daemon survival and heartbeat

- Start the daemon over the TLS `shell:`, close the socket, wait 10 s, check `pidof szuflada-call` and a growing `audio.pcm`. Repeat without `setsid` — must fail.
- Confirm a heartbeat within 5 s of arming; otherwise the UI must name the step that failed.

### Task 0.6: Known-answer vectors

- Commit one real trace as test vectors: password, our SPAKE2 message, the peer's, the 64-byte key, the decrypted `PEER_INFO`.
- "Alice agrees with Bob" tests prove only self-consistency — the panel is explicit that they cannot gate this stage.

---

## Stage 1 — identity and build

### Task 1.1: Identity from the existing adb key — no new dependencies (owner's decision)

- Reuse `filesDir/adb` RSA key — **never** a throwaway EC key: adbd authorises by comparing the certificate's RSA public key with `adb_keys`, so a scratch key that works in a spike is not the key the app uses at runtime.
- Mint a self-signed X.509 certificate in-repo: DER builder (~120 lines) over `RSAPublicKey.getEncoded()` for the `SubjectPublicKeyInfo`, signed with `Signature.getInstance("SHA256withRSA")`. No `bcpkix`.
- Supply it through a custom `X509ExtendedKeyManager` returning one alias (cert chain + private key), paired with a deliberate trust-all `X509TrustManager`. No `KeyStore`, no keytool step.
- Store key + cert + device GUID atomically (tmp + rename, one mutex shared with `CallArmer`).
- Delete the unused `dev.mobile:dadb:1.2.6` dependency — declared, referenced only in a comment, and `LocalAdb`'s header records that it crashes this phone's adbd.
- Consent covers: removing `dadb` from `build.gradle.kts`, the new `CHANGE_WIFI_MULTICAST_STATE` manifest permission, and **no** other build changes. `settings.gradle.kts` untouched, R8 untouched, no repository added.

### Task 1.1b: The in-repo modules, with sizes and tests

| Module | Lines (est.) | Proven by |
|---|---|---|
| `Ed25519Field` + point arithmetic | ~220 | RFC 8032 test vectors (scalar mult, encode/decode of compressed points) |
| `Spake2` (masks, cofactor fix, transcript, key) | ~130 | Stage 0 vectors + same-password/`WrongCode` cases |
| `DerCertificate` | ~120 | parse back with `CertificateFactory` and compare fields; openssl cross-check |
| `AdbKey` (520-byte struct, pubkey text) | ~60 | round-trip against a real `.pub` from this phone |
| `PairingConnection` (frames, HKDF, GCM) | ~150 | header length 0/>16384 rejection, sequence-counter nonce test |
| **Total** | **~680** | all pure Kotlin, no dependency

### Task 1.2: Port the pairing code

- `Spake2` port with the BoringSSL mask points and cofactor fix; unit tests include the Stage 0 vectors and a wrong-code case.
- Header encode/decode tests: version, both types, rejection of length 0 and >16384.
- `PeerInfo.encode()` must produce exactly 8192 bytes; the reply parser must require type `0x01`.

---

## Stage 2 — transport, state, UI

### Task 2.1: In-band upgrade in `LocalAdb`

- Sequence: plaintext `CNXN` → device `CNXN` → `STLS` → `STLS` → TLS 1.3 with the client certificate → `OPEN shell:`.
- Keep the legacy plaintext path (5555 + `A_AUTH`) behind a build flag until Stage 3 passes.
- Do not touch daemon-critical behaviour: 4 s connect, 120 s approval window, `shell()` framing, "wait for `audio.pcm` inside the same shell". Add a fake-server replay test before the refactor lands.

### Task 2.2: State as cache, never truth

- Store identity, device GUID (also the mDNS instance name) and the last port.
- Truth is the device's `adb_keys`: "Revoke USB debugging authorizations", factory reset, app-data clear, or our own key regeneration all invalidate it.
- On handshake failure: clear the flag, keep the key, offer "Sparuj ponownie" (forgetting the key brings back the "Allow USB debugging?" tap — no code).

### Task 2.3: Pairing screen (phone build only)

- Two labelled fields — **Port parowania** and **Port połączenia** — plus the six-digit code; the system dialog cannot be read by the app, so the owner copies them.
- Gate on API 31 and `Settings.Global.adb_wifi_enabled`; deep-link to developer settings when off.
- Pairing runs in `viewModelScope` + `Dispatchers.IO`, `withTimeout` (5 s connect, 10 s handshake, 45 s total), socket closed on cancel, button disabled while running, failures mapped to Polish messages (zły kod / port zamknięty / przekroczono czas / debugowanie bezprzewodowe wyłączone).

### Task 2.4: Recovery after a restart

- Boot receiver that reports state; if `WRITE_SECURE_SETTINGS` is held, flip `adb_wifi_enabled` itself, otherwise show the banner with the one-tap instruction.
- Arm = connect → launch detached → heartbeat ≤ 5 s → `ARMED`, else `ARMED_FAILED` naming the step.

---

## Stage 3 — acceptance with the laptop off

1. Restart the phone; laptop **off**; open Szuflada; arm; receive a call; talk 20 s; hang up; stop.
2. Entry with the „Rozmowa" chip, both sides audible, `Na Dysku` after sync; transcription needs the laptop by design — record that "computer-free" covers arming and recording, not the transcript.
3. Three restarts × one call: no code requested on runs 2–3; on run 1 exactly one "Allow" tap.
4. Log `transport=tls keyfp=<sha256>` in the artifact and require it — a silent fallback to the plain 5555 path must fail the test.
5. The daemon must have started **after** the restart (not a leftover); `am force-stop pl.teczar.szuflada` during a recording must not stop it.
6. Audibility judged at the ear with the screen off and both scripted lines present in the transcript — "sounds fine on speaker" proves nothing on this HAL.
7. Wireless debugging off → clear banner, not a silent no-op.

---

## Panel review (12 December 2026)

Two panels, same day, same plan. **A:** three roles on the inherited model — protocol auditor, Android engineer, delivery sceptic (`hermes/cache/delegation/live/deleg_afbc1cc3/`). **B:** `gemini-4-neon`, `gemini-4-hydrogen`, `gemini-3.5-flash-lite` answered at once; `deepseek-v4-pro` timed out twice and answered on the third attempt (3799 B). Its answer was verified like the others — two of its claims are wrong and are recorded as such below.

### What changed because of the panels

| Finding | Source | Verified how | Landed in |
|---|---|---|---|
| Exporter label carries the NUL, length 10 | A-protocol, B-neon, B-hydrogen | `tls_connection.cpp` `sizeof(kExportedKeyLabel)` | facts table, Stage 0 |
| TLS 1.3 pinned; no 1.2 fallback | A-protocol, B-neon, B-hydrogen | `tls_connection.cpp` line 221 | Stage 0 |
| **No BouncyCastle needed** — platform exporter from API 31 | A-engineer | Android API reference (`Added in API level 31`) + Conscrypt example | tech stack rewritten; 9.7 MB and the R8 problem gone |
| Reuse the adb RSA key as the TLS identity, never a scratch EC key | A-engineer | `daemon/auth.cpp` compares cert keys with `adb_keys` | Task 1.1 |
| Wireless ADB upgrades in band (`CNXN`→`STLS`), `AUTH` skipped | A-engineer | `adb_wifi.cpp` | Task 2.1 |
| `PEER_INFO` reply must be type `0x01`; the key is `.pub` text, not X.509 | A-protocol | `DoExchangePeerInfo`, `adb_wifi.cpp` | facts table, Task 1.2 |
| Self-consistency tests cannot gate the stage; need real vectors | A-protocol, A-sceptic | reasoning | Task 0.6 |
| The promise "no tap ever" is false; test it first | A-sceptic | repo rows + measurement | Task 0.1, goal rewritten |
| Two ports, both ephemeral; the pairing port dies after one success | A-protocol, A-engineer | `adb_wifi.cpp` + measured empty `service.adb.tls.port` | Task 2.3 |
| Boot recovery and heartbeat were missing entirely | A-sceptic | — | Task 2.4 |
| `FEATURE_TELEPHONY` is a feature string, not a permission | A-engineer | Android API | Task 2.3 gate |
| Uninstall/clear-data wipes the key → the "Allow" dialog returns | A-sceptic | — | Task 2.2 |
| Estimate: ~3 weeks to "restart, laptop off, one tap"; 1–2 weeks buys "pairs, arms, records with wireless debugging already on" | A-sceptic | — | stated here, not hidden |

### DeepSeek-v4-pro (answered on the third attempt, after two timeouts)

It arrived after the others, so its content was checked rather than trusted — two claims failed that check:

- It gave the exporter label as `"adb pair"`. The source says `"adb-label\0"` (`sizeof` = 10); following its wording yields different keying material and the handshake dies. This is exactly why the facts table exists.
- It claimed the mDNS instance name encodes both ports (`adb-…-<tls>-<pair>`). `client/adb_wifi.cpp` uses the **device GUID** as the service name and takes the port from the SRV record.
- Its useful additions, folded in: capture `A_AUTH` in the spike for the **legacy 5555 path** (not for TLS, where `AUTH` is skipped); re-pair after "Revoke USB debugging authorizations"; a soak of three restarts; and reuse `xswl369/android-wireless-debug` instead of porting SPAKE2 from C++ — the same vendor/dependency trade-off as below.

### Disputes still open

- **Vendor vs dependency — settled by the owner: neither.** Everything lives in the app as code we write (~680 lines, Task 1.1b); no Gradle dependency, no vendored foreign package, no licence headers to carry. The two Apache-2.0 projects stay as *reference reading only* while writing the SPAKE2 port.
- **Shizuku.** Hydrogen's recommendation. Rejected by the owner: no second app on the phone.

### Not settled

- Whether the phone resolves its own transport port (Task 0.4).
- Whether pairing alone keeps the authorisation across a restart (Task 0.1 — the decisive test).
- Whether the hand-rolled ed25519 arithmetic matches BoringSSL byte-for-byte — Task 0.6 vectors answer it, and they are the gate.

---

## Risks

| Risk | Mitigation |
|---|---|
| Conscrypt exporter behaves differently from BoringSSL | Task 0.2 proves it on the device before any UI work |
| Silent fallback to the plaintext 5555 path | `transport=tls` logged and required in Stage 3 |
| Pairing "succeeds", later sessions rejected | Task 0.3 negative tests with a foreign key |
| Port rotates | Task 0.4 decides discovery; typed port is the documented path |
| Contract violation | Task 1.1 lists every file and permission before any edit |
| Size/behaviour regressions | unused `dadb` removed; replay test before the `LocalAdb` refactor |
| Dead end | fallback = computer step per boot, already shipped in #20; the owner is told before, not after |

## Out of scope

- Root, Shizuku, a second app on the phone.
- Auto-stop on call end (#13).
- Tablet parity (#15).
- Transcription without the laptop (Whisper stays on the desktop).

# Wireless pairing inside Szuflada — implementation plan

> **For Hermes:** execute task-by-task with `subagent-driven-development`; nothing merges until Stage 0 passes.

**Goal:** the phone build pairs itself with its own `adbd` over Android wireless debugging, so arming a call needs **no computer**. One tap on the system dialog after each reboot remains — `AdbKeyStore` forgets the wireless-debugging authorisation on this phone every boot (repo record: `docs/FEATURE-CALL-RECORDING.md` rows 19–23; measured again 12 December 2026). A promise of "zero taps ever" would be false and is removed.

**Architecture:** wireless ADB is **one connection with an in-band upgrade**, not two transports chosen up front: cleartext `CNXN` → device answers `STLS` → host answers `STLS` → TLS 1.3 handshake carrying our client certificate; inside TLS `AUTH` is ignored and the certificate is the identity. Pairing is a separate short-lived connection to the *pairing* port (shown with the code): TLS 1.3 first, then 64 bytes of keying material exported with label `adb-label\0`, appended to the six digits, then SPAKE2 (`spake25519`, SHA-512 of the password) and an AES-128-GCM `PEER_INFO` carrying our adb public key.

**Tech stack:** Kotlin, BouncyCastle `bcprov`/`bctls` (MIT), the existing `LocalAdb` wire client reused on top of the TLS socket.

**Why not the current shortcut:** `adb tcpip 5555` dies with the next reboot and `setprop persist.adb.tcp.port` is refused to `shell` (measured 12 December 2026). Pairing is the only computer-free path.

---

## Ground truth taken from AOSP (not memory)

| Fact | Source |
|---|---|
| TLS first, then PAKE; peer certificate is **not** verified | `pairing_connection/pairing_connection.cpp` `SetupTlsConnection` |
| 64 bytes of TLS exporter material are **appended to the pairing code** | same file, `ExportKeyingMaterial(kExportedKeySize)` |
| Packet header = 1 byte version, 1 byte type, 4 bytes payload (network order) | `PairingPacketHeader`, `ReadHeader` |
| Types used: `SPAKE2_MSG`, then `PEER_INFO` encrypted | `DoExchangeMsgs`, `DoExchangePeerInfo` |
| Names include the NUL: `adb pair client\0`, `adb pair server\0` | `pairing_auth.cpp` `kClientName` |
| SPAKE2 is **BoringSSL `spake25519`, not RFC 9382**: `password_hash = SHA-512(password)` kept whole, fixed mask points M and N, message 32 bytes, key material 64 bytes, names `adb pair client\0` / `adb pair server\0` | `pairing_auth.cpp`; BoringSSL `spake25519`; `adb-kt` `PairingAuth.kt` |
| AES key = HKDF-SHA256(key material, salt empty, info `"adb pairing_auth aes-128-gcm key"`), 16 bytes | `aes_128_gcm.cpp` lines 41-47 |
| GCM nonce = 12 bytes: first 8 are a little-endian sequence counter, rest zero; ciphertext = plain + 16-byte tag; separate counters for encrypt and decrypt | `aes_128_gcm.cpp` `Encrypt`/`Decrypt` |
| TLS is forced to **1.3 only** (min = max = `TLS1_3_VERSION`) | `tls/tls_connection.cpp` line 221 |
| Keying material is exported with `SSL_export_keying_material(label="adb-label\0", label_len=10, context=NULL, use_context=false, len=64)` — **the NUL belongs to the label** | `tls/tls_connection.cpp` `ExportKeyingMaterial` (passes `sizeof(kExportedKeyLabel)`) |
| `PEER_INFO` is a fixed **8192-byte** record: 1 byte type (`ADB_RSA_PUB_KEY = 0`), then the adb-format public key string, zero-padded | `pairing_connnection.h` struct + `adb-kt` `PeerInfo.kt` port |
| The X.509 certificate is minted from **the same adb RSA key** and is presented both while pairing and on the transport connection (`_adb-tls-connect` requires a client certificate) | `adb-kt` `PairingIdentity.kt`, AOSP `adb_wifi.cpp` |
| Java's JSSE has **no** keying-material exporter — BouncyCastle TLS is required | `adb-kt` uses `org.bouncycastle.tls` for exactly this reason |

## Candidate source code (licences checked 12 December 2026)

| Repo | Licence | Covers | Verdict |
|---|---|---|---|
| `rhythmcache/adb-kt` | Apache-2.0 | pairing + TLS 1.3 adb transport, Kotlin | primary candidate |
| `xswl369/android-wireless-debug` | Apache-2.0 | pure-Java SPAKE2 + adb client, auto-pair | fallback / second opinion |
| `Flyfish233/spake2-java` | GPL-3.0 | SPAKE2 only | rejected — licence would infect the app |

---

## Stage 0 — feasibility gate (desktop spike, nothing merges)

### Task 0.1: Prove the pairing handshake from a plain JVM program

**Objective:** a throwaway Java/Kotlin program on the laptop pairs a scratch key with the phone's own pairing dialog and then opens a TLS adb session returning `uid=2000(shell)`.

**Files:**
- Create: `desktop/pairing-spike/build.gradle.kts`, `desktop/pairing-spike/src/main/kotlin/Spike.kt`
- Reuse: `scratch/AdbMini.java` for the plain-socket shell client as a reference

**Step 1:** add BouncyCastle + the candidate pairing sources to the spike
```kotlin
dependencies {
    implementation("org.bouncycastle:bcprov-jdk18on:1.78.1")
    implementation("org.bouncycastle:bctls-jdk18on:1.78.1")
}
```

**Step 2:** on the phone open *Wireless debugging → Pair device with pairing code*; read `IP:port` and the six-digit code off the screen (`uiautomator dump` shows both).

**Step 3:** run the spike
```
./gradlew run --args="192.168.100.138 <pairPort> <code>"
```
Expected: `PAIR OK`, then `uid=2000(shell)` from a `shell:` service over the TLS port.

**Step 4:** if it fails, capture the first failing packet boundary — the spike prints each stage (`tls handshake`, `exported key len`, `spake2 msg len`, `peer info decrypt`).

**Gate:** no Stage 1 work starts until Step 3 prints `PAIR OK` **and** the shell output. If it cannot be made to work, stop and take the fallback (computer step per boot, already shipped in #20).

### Task 0.2: Prove mutual TLS, not just TLS

**Objective:** the transport connection (`_adb-tls-connect`) requires a **client certificate** minted from the same adb RSA key that was sent inside `PEER_INFO`. Plain TLS without a client cert must be rejected by adbd — that rejection is the test.

- Export the same key as an X.509 self-signed certificate (BouncyCastle `bcpkix` in the spike only).
- Connect **with** the certificate → `shell:` works. Connect **without** it → handshake fails. Record both outcomes in the spike log.

### Task 0.3: Pin the TLS parameters

- Force TLS 1.3 (min = max), cipher `TLS_AES_128_GCM_SHA256`, group `x25519`.
- Export keying material with the exact label `adb-label` and 64 bytes; print the first 8 bytes as hex so two runs can be compared.
- Failure symptoms to watch for: BC silently negotiating TLS 1.2, JSSE rejecting exporter calls, `DefaultTlsClient` not presenting the certificate.

### Task 0.4: Prove the daemon outlives the session

- Start the daemon over the TLS `shell:` service, close the socket immediately, wait 10 s, then check `pidof szuflada-call` and that `audio.pcm` grew.
- Do it twice: once with `setsid`, once without — the second must fail, confirming the mechanism rather than assuming it.

### Task 0.5: Prove the port can be found

- With wireless debugging on, run `NsdManager` discovery for `_adb-tls-connect._tcp` in a throwaway app (or `adb shell cmd mdns` equivalent) on the phone itself.
- Toggle Wi-Fi off and on, toggle wireless debugging off and on; record whether the port is re-published and whether discovery sees it on the loopback.
- Outcome decides Task 2.2b: if discovery is unreliable, the typed-in port becomes the primary path and mDNS a convenience.

---

## Stage 1 — bring the code into the app

### Task 1.1: Decide dependency vs vendoring, get consent

**Objective:** one written decision, because `CONTRACT.md` forbids `build.gradle.kts` edits without the integrator's consent.

- Option A — Gradle dependency on `adb-kt` plus BouncyCastle. Least code, but adds a third-party runtime dependency and a network fetch to the build.
- Option B — vendor the pairing package (Apache-2.0 allows it) as `app/src/main/java/pl/teczar/szuflada/call/pairing/` with the licence header kept, plus BouncyCastle as the only new dependency.
- **Recommendation:** Option B. It keeps the repo self-contained, keeps the licence question visible in-tree, and avoids depending on a two-star project's release cadence.

**Verification:** the decision recorded in `docs/CAL-CAPTURE-INTEGRATION-PLAN.md` and approved in a comment on #21 before any `build.gradle.kts` change.

### Task 1.2: Add BouncyCastle and prove it builds

**Files:** `app/build.gradle.kts` (needs consent), `gradle/libs.versions.toml`

**Step 1:** add `bctls-jdk18on` + `bcprov-jdk18on`
**Step 2:** `./gradlew :app:assembleRelease` → `BUILD SUCCESSFUL`, APK size delta recorded (panel flagged up to ~6 MB — measure, do not assume)
**Step 3:** R8 rules for BouncyCastle — the library leans on reflection and a release build silently breaks it; add `-keep class org.bouncycastle.** { *; }` plus the provider registration line, then **test the release APK**, not the debug one
**Step 4:** commit

### Task 1.3: Port the pairing package

**Files:**
- Create: `app/src/main/java/pl/teczar/szuflada/call/pairing/PairingConnection.kt`, `Spake2.kt`, `Ed25519Group.kt`, `PeerInfo.kt`
- Test: `app/src/test/java/pl/teczar/szuflada/call/pairing/Spake2Test.kt`

**Step 1:** SPAKE2 unit test — Alice and Bob with the same password derive identical keys:
```kotlin
@Test fun samePasswordSameKey() {
    val a = Spake2(Role.ALICE, CLIENT_NAME, SERVER_NAME)
    val b = Spake2(Role.BOB, SERVER_NAME, CLIENT_NAME)
    val aMsg = a.generateMessage("123456".toByteArray())
    val bMsg = b.generateMessage("123456".toByteArray())
    assertArrayEquals(a.processMessage(bMsg), b.processMessage(aMsg))
}
```
**Step 2:** run it — expect failure until the group arithmetic is in
**Step 3:** implement, re-run, expect green
**Step 4:** packet framing test — header round-trip (version 1, type SPAKE2_MSG, size big-endian)
**Step 5:** commit

---

## Stage 2 — replace the 5555 transport

### Task 2.1: Model wireless ADB as an in-band upgrade

**Files:** modify `app/src/main/java/pl/teczar/szuflada/call/LocalAdb.kt`

**Objective:** the wireless connection is not "a TLS socket instead of a plain one" — it starts cleartext and upgrades in band. Getting this wrong is the difference between "handshake fails" and "works".

**Step 1:** sequence — send plaintext `CNXN`, read the device `CNXN`, send `STLS`, read `STLS`, then wrap the stream in TLS 1.3 with our client certificate, then `OPEN shell:…`
**Step 2:** inside TLS, `AUTH` never happens (the certificate is the identity) — keep the RSA signature dance only in the legacy plaintext path
**Step 3:** keep the 5555 plaintext path behind a build flag for development until Stage 3 passes
**Step 4:** `./gradlew :app:testReleaseUnitTest` → the existing suites stay green
**Step 5:** commit

### Task 2.2: Pairing state in the app

**Files:** create `call/PairingStore.kt`; modify `CallArmer`

- Store the identity (key + certificate), the device GUID received in `PEER_INFO`, and the last known port.
- **`paired` is a cache, never truth**: truth lives in the device's `adb_keys` and dies with "Revoke USB debugging authorizations", a factory reset, or our own key regeneration after a corrupt key file.
- On handshake failure: clear the cached flag, keep the key, ask for a new code.

**Verification:** unit test that `PairingStore` survives a process restart (write, re-read).

### Task 2.2b: Find the connect port (measured fact)

**Objective:** the *connect* port is not fixed and not in any property — `getprop service.adb.tls.port` is empty even with wireless debugging on (measured 12 December 2026), while the pairing port appears only in the pairing dialog. So the app must discover the port instead of remembering it.

**Files:** create `call/WirelessDebuggingDiscovery.kt`; modify `CallArmer`

- Primary: `NsdManager` lookup of `_adb-tls-connect._tcp`, which needs the `CHANGE_WIFI_MULTICAST_STATE` permission and a `MulticastLock`, and only makes sense when `Settings.Global.adb_wifi_enabled` is 1.
- Fallback: one field in the pairing dialog where the owner types the port shown by Android.
- Cache the discovered port only for the running process; re-discover on every connect.

**Verification:** unit test for the resolver with a fake NsdManager; on-device check that arming works after toggling wireless debugging off and on (the port changes).

### Task 2.3: UI on the phone build only

**Files:** modify `ui/library/LibraryScreen.kt`, `MainActivity.kt`; gate with the existing telephony check

- Empty state of the call button: „Sparuj z debugowaniem bezprzewodowym" → dialog with two fields (port, six-digit code) and a line of instructions.
- Never rendered on the tablet (already gated by `FEATURE_TELEPHONY`).

---

## Stage 3 — the real test

### Task 3.1: Computer-free acceptance

**Step 1:** reboot the phone, keep the laptop **off**
**Step 2:** enable wireless debugging (survives reboot), open Szuflada, arm
**Step 3:** place a call, talk 20 s, hang up, stop the recording in the app
**Step 4:** expected: entry with the „Rozmowa" chip, audio playing both sides, `Na Dysku` after sync, transcript after the desktop pass
**Step 5:** screenshot on phone and tablet; attach to #21
**Step 6:** the checks the panel added, each of which can produce a false green:
- **Session-close survival:** arm, close the app's connection, wait 10 s, confirm the daemon still writes (`pidof`, growing `audio.pcm`).
- **adbd restart:** toggle wireless debugging off and on (this restarts adbd and changes the port), then arm again **without re-pairing** — the stored key must still be accepted.
- **Release build:** repeat the arm on the R8-shrunk APK.
- **App force-stop:** `am force-stop pl.teczar.szuflada` while a call record is running — the daemon must keep recording.
- **No Wi-Fi:** wireless debugging off (LTE only) must produce a clear failure message, not a silent no-op.

---

## Panel review (12 December 2026)

Two panels ran the same day; both stay recorded so the decisions are auditable.

- **Panel A — three roles on the same model** (`delegate_task`, inherited model): protocol auditor, Android engineer, delivery sceptic. Transcripts under `hermes/cache/delegation/live/deleg_afbc1cc3/`.
- **Panel B — two model families**: `gemini-4-neon`, `gemini-4-hydrogen`, `gemini-3.5-flash-lite` answered; `deepseek-v4-pro` was launched twice and returned nothing within the time budget (exit 143, empty output) — recorded as **missing**, not invented. One brief (`scratch/panel/brief.md`), answers kept next to it.

### Consensus, and what was verified in source

| Finding | Raised by | Verification | Where it landed |
|---|---|---|---|
| Exporter label is `"adb-label"` **with the NUL**, length 10, no context | A-protocol, B-neon, B-hydrogen | `tls_connection.cpp` uses `sizeof(kExportedKeyLabel)` — **confirmed** | facts table, Task 0.3 |
| TLS pinned to 1.3; BC defaults to 1.2 | A-protocol, B-neon, B-hydrogen | `tls_connection.cpp` line 221 — **confirmed** | Task 0.3 |
| Transport is mutual TLS with a certificate minted from the adb key | A-protocol, A-engineer, B-neon, B-hydrogen | `adb-kt` `PairingIdentity.kt` — **confirmed** | Task 0.2 |
| `PEER_INFO` = 8192-byte record, type 0 = adb key string | B-neon, B-hydrogen | `PeerInfo.kt`, port of the C struct — **confirmed** | facts table, Task 1.3 |
| Wireless ADB upgrades in band (`CNXN` → `STLS` → TLS), `AUTH` is skipped inside TLS | A-engineer | consistent with AOSP `adb_wifi.cpp` — adopted | Task 2.1 rewritten |
| Daemon dies with `SIGHUP` on session close unless detached | B-neon, B-hydrogen | our own empty `daemon.log` earlier that evening | Task 0.4, A/B test |
| "No tap after the first pairing" is false on this phone | A-sceptic | `AdbKeyStore` forgets the authorisation each boot (repo + measurement) | goal rewritten: no computer, one tap per boot |
| R8 breaks BouncyCastle; the release APK must be tested | B-neon, B-hydrogen, B-lite | standard practice | Task 1.2, Stage 3 |
| mDNS needs `CHANGE_WIFI_MULTICAST_STATE` + `MulticastLock` | A-engineer | Android API requirement | Task 2.2b |

### Disputes, and how they were settled

- **Write it yourself vs take a library.** Both strong Gemini voices say do not maintain your own crypto stack: neon wants `adb-kt` as a dependency, hydrogen wants Shizuku. The owner rejected a second app, so Shizuku is out; dependency-vs-vendor stays open as Task 1.1 — the one decision that needs explicit consent.
- **Where the risk really sits.** The sceptic argues the crypto is the likeliest part to work and the *promise* the likeliest to be false; the protocol auditor argues the reverse. Both are recorded, and the plan now gates the promise as hard as the handshake.
- **Estimate.** The sceptic puts "reboot, laptop off, one tap" at ~3 weeks and 1–2 weeks at "pairs, arms, records with wireless debugging already on". The plan keeps the 1–2 week figure but states the second sentence as its price.

### Not settled by either panel

- Whether the phone can resolve its own `_adb-tls-connect._tcp` (Task 0.5 — a measurement, not an opinion).
- Real APK growth (all numbers offered were guesses).
- Whether the stored pairing survives adbd restarts (Task 0.4 and Stage 3 step 5 answer it).

## Risks

| Risk | Mitigation |
|---|---|
| BouncyCastle TLS handshake differs from BoringSSL's adbd expectations | Stage 0 spike proves it before any app change |
| APK grows too much | R8 shrinking, `bctls` only (no `bcpkix`) |
| Pairing port rotates; user must re-pair after „Forget devices" | Store the key; document the one-time step in the plan and in-app text |
| Contract violation (dependency) | explicit consent task 1.1, decision recorded before edits |
| Port dead-ends entirely | fallback = current behaviour (computer step per boot), documented in #20 |
| The tap per boot is mistaken for a bug | the goal states it; the pairing dialog copy repeats it |
| mDNS discovery silently fails on loopback | Task 0.5 decides; typed port is the documented path |

## Explicitly out of scope

- Root, Shizuku, any second app on the phone.
- Auto-stop on call end (that is #13; the daemon owns call state).
- Tablet parity: pairing stays phone-only (#15).

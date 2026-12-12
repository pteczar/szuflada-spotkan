# Wireless pairing inside Szuflada — implementation plan

> **For Hermes:** execute task-by-task with `subagent-driven-development`; nothing merges until Stage 0 passes.

**Goal:** the phone build pairs itself with its own `adbd` over Android wireless debugging, so arming a call needs neither a computer nor a permission tap after the first pairing.

**Architecture:** three layers, ported or vendored from AOSP semantics — TLS transport (BouncyCastle TLS, self-signed certificate, peer verification disabled), PAKE (SPAKE2 over edwards25519, participant names `adb pair client\0` / `adb pair server\0`), and a framed exchange (6-byte header: version, type, payload size big-endian; `SPAKE2_MSG`, then `PEER_INFO` encrypted with AES-128-GCM). The PAKE password is the six-digit code **with 64 bytes of TLS exported keying material appended**. On success the phone keeps our adb public key, and later sessions are plain TLS carrying that key — no dialog.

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
| SPAKE2 message is 32 bytes; key material 64 bytes | `spake25519` / confirmed in `adb-kt` `PairingAuth.kt` |
| AES key = HKDF-SHA256(key material, salt empty, info `"adb pairing_auth aes-128-gcm key"`), 16 bytes | `aes_128_gcm.cpp` lines 41-47 |
| GCM nonce = 12 bytes: first 8 are a little-endian sequence counter, rest zero; ciphertext = plain + 16-byte tag; separate counters for encrypt and decrypt | `aes_128_gcm.cpp` `Encrypt`/`Decrypt` |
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
**Step 2:** `./gradlew :app:assembleRelease` → `BUILD SUCCESSFUL`, APK size delta recorded (expected +2–3 MB; if larger, enable R8 shrinking for `org.bouncycastle.tls` only)
**Step 3:** commit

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

### Task 2.1: Teach `LocalAdb` to speak over the pairing TLS socket

**Files:** modify `app/src/main/java/pl/teczar/szuflada/call/LocalAdb.kt`

**Objective:** `LocalAdb` takes a `Socket`-like transport; `CallArmer` stays untouched.

**Step 1:** extract `interface Transport { fun read(n: Int): ByteArray; fun write(bytes: ByteArray) }`
**Step 2:** `PlainTransport` wraps the current socket (kept for the development path), `TlsTransport` wraps BouncyCastle
**Step 3:** `./gradlew :app:testReleaseUnitTest` → all 21 suites still green
**Step 4:** commit

### Task 2.2: Pairing state in the app

**Files:** create `call/PairingStore.kt`; modify `CallArmer`

- Store the paired key in `filesDir/adb` (existing) and a `paired=true` flag in preferences.
- `CallArmer.arm` order: paired key + TLS connect → if it fails, return a result that says "pair again".

**Verification:** unit test that `PairingStore` survives a process restart (write, re-read).

### Task 2.2b: Find the connect port (measured fact)

**Objective:** the *connect* port is not fixed and not in any property — `getprop service.adb.tls.port` is empty even with wireless debugging on (measured 12 December 2026), while the pairing port appears only in the pairing dialog. So the app must discover the port instead of remembering it.

**Files:** create `call/WirelessDebuggingDiscovery.kt`; modify `CallArmer`

- Primary: `NsdManager` lookup of `_adb-tls-connect._tcp` on the local network; the phone advertises its own adbd, so the record resolves to `127.0.0.1`.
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

---

## Risks

| Risk | Mitigation |
|---|---|
| BouncyCastle TLS handshake differs from BoringSSL's adbd expectations | Stage 0 spike proves it before any app change |
| APK grows too much | R8 shrinking, `bctls` only (no `bcpkix`) |
| Pairing port rotates; user must re-pair after „Forget devices" | Store the key; document the one-time step in the plan and in-app text |
| Contract violation (dependency) | explicit consent task 1.1, decision recorded before edits |
| Port dead-ends entirely | fallback = current behaviour (computer step per boot), documented in #20 |

## Explicitly out of scope

- Root, Shizuku, any second app on the phone.
- Auto-stop on call end (that is #13; the daemon owns call state).
- Tablet parity: pairing stays phone-only (#15).

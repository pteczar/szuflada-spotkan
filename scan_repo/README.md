# spake2-boringssl

SPAKE2 over Edwards25519 in pure Kotlin (usable from Java), **wire-compatible
with BoringSSL** and therefore with **Android's ADB wireless-debugging pairing**.
Apache-2.0, no runtime dependencies, runs on Android and on any JVM 11+.

Android pairs devices for wireless debugging with SPAKE2 from BoringSSL. Apps
that pair with ADB themselves (on-device ADB clients, remote-control and
developer tools) need a SPAKE2 that produces exactly the same bytes. This
library is one, under a permissive licence.

## Usage

```kotlin
import io.github.dinbtechit.spake2.Spake2Context
import io.github.dinbtechit.spake2.Spake2Role

val alice = Spake2Context(Spake2Role.ALICE, "alice".toByteArray(), "bob".toByteArray())
val bob = Spake2Context(Spake2Role.BOB, "bob".toByteArray(), "alice".toByteArray())

val aliceMsg = alice.generateMessage(password)   // 32 bytes, send to Bob
val bobMsg = bob.generateMessage(password)       // 32 bytes, send to Alice

val aliceKey = alice.processMessage(bobMsg)      // 64 bytes
val bobKey = bob.processMessage(aliceMsg)        // equal to aliceKey only if the passwords match
```

Java:

```java
Spake2Context ctx = new Spake2Context(Spake2Role.ALICE, myName, theirName);
byte[] msg = ctx.generateMessage(password);
byte[] key = ctx.processMessage(theirMsg);
```

- Names and passwords are raw bytes; both sides must use exactly the same
  bytes (watch out for trailing NUL characters when matching C code).
- A context is single use: `generateMessage` once, then `processMessage` once.
- `processMessage` throws `IllegalArgumentException` if the peer's message is
  not a valid curve point, as BoringSSL rejects it.
- `disablePasswordScalarHack` mirrors BoringSSL's compatibility switch; leave
  it `false` (BoringSSL's default).

## Compatibility testing

`BoringSslInteropTest` runs the exchange against **BoringSSL itself**, in both
roles, through a small C helper linked with BoringSSL (`interop/`). It is
skipped unless the `BSSL_SPAKE2` environment variable points at the helper;
see [interop/README.md](interop/README.md). The rest of the tests run
everywhere: curve constants, key agreement, wrong passwords, corrupted
messages, single use, and equivalence with the reference implementation.

## Security

- **Status: 0.x, not audited.** Review and issue reports are welcome; see
  [SECURITY.md](SECURITY.md).
- **Constant-time arithmetic.** All operations on secret values (the
  ephemeral key, the password scalar) use fixed-sequence field and group
  arithmetic in the style of TweetNaCl (public domain): no branches or memory
  lookups depend on secrets, and the password-scalar adjustment uses masks.
  Only decoding the peer's public message branches, as in BoringSSL. The JVM
  gives no formal timing guarantees, so treat this as best effort.
- The code is checked against a simple BigInteger reference implementation
  on thousands of random inputs, and against BoringSSL itself.
- Randomness comes from `java.security.SecureRandom` (overridable for tests).

## Origin and licence

Written from BoringSSL's SPAKE2 (`crypto/curve25519/spake25519.cc`,
Apache-2.0), with field arithmetic following TweetNaCl (public domain) and
the standard Edwards25519 formulas. No code from other SPAKE2
implementations was used. Licensed under the [Apache License 2.0](LICENSE);
see [NOTICE](NOTICE).

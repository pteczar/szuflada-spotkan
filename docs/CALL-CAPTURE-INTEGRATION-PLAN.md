# Call capture — integration plan and order of work

Status: planning, 12 December 2026. Evidence behind it: `FEATURE-CALL-RECORDING.md`,
`CALL-CAPTURE-TEST-PLAN.md`, and the first real recording from our own daemon (32.5 s, both sides
transcribed after band-limiting to 200–3400 Hz).

## What already works

- The daemon carried inside the APK starts as `shell` (uid 2000) and records `VOICE_CALL` at 48 kHz
  mono. Verified on the moto g200 with a real call: the caller's IVR prompt and the owner's answers are
  both in the file, in the right order.
- The recording survives being pulled off the phone and transcribed on the desktop.
- The probe harness (`tools/record-call-probe.ps1`) starts the daemon detached and recovers the PCM if
  the WAV header was never written.

## What is missing, and why order matters

Two workstreams, and only one of them is on the critical path for the other:

| Phase | User-visible outcome | Depends on | Risk |
|---|---|---|---|
| A. Entry in the library | After a call the recording appears in Szuflada as a call, syncs to Drive, can be transcribed and exported | nothing new — the file already exists | low, but touches the data model (migration) |
| B. Start from the phone | One tap in Szuflada arms recording; no laptop, no cable | A's file contract (where the daemon writes, what metadata it leaves) | high: SPAKE2/TLS pairing written by us |

**A goes first.** It is the shorter path to something the owner can see and judge, and it fixes the
contract — directory, file names, metadata JSON — that phase B's socket handover must honour. Doing B
first would mean designing the handover against a pipeline nobody has run yet, and the risky piece
would block the visible one. B is not wasted waiting: its pairing spike (0B.1) can run in parallel
because it touches no product code.

## Phase A — the call becomes an entry

1. **Storage contract.** The daemon writes to
   `/sdcard/Android/data/pl.teczar.szuflada/files/calls/<yyyyMMdd_HHmmss>/`:
   `audio.pcm` (48 kHz mono s16le, always final), `audio.wav` (best effort), `call.json`
   (`startedAtUtcMs`, `endedAtUtcMs`, `source`, `sampleRate`, `channels`, `bytes`, `quality`,
   `durationMs`, `version`). Shell can write this directory; the app owns it and needs no permission.
2. **Importer.** A `CallImporter` runs at app start and after each recording stop: it takes every
   complete session directory, encodes PCM → AAC → ADTS frames using the existing `Adts` helpers,
   muxes with the existing `RecordingMuxer`, and inserts the entry with the same code path
   `RecordingRecovery.persistRecovered` uses. No new muxer, no second way to write an entry.
3. **Data model.** `kind` column on `library` (`MEETING` default | `CALL`), Room migration 3 → 4, and
   `appProperties.kind` on the Drive side. A missing value means `MEETING`, so old files keep working.
4. **UI.** The entry shows "Rozmowa" with the phone tile, degradation labels (both sides / only my voice /
   not recorded), and the tablet stays out of it entirely.
5. **Acceptance.** Place a recorded session in the directory, open the app: one call entry, correct
   duration ±3 s against `call.json`, audio plays, uploads to Drive, transcribes. No duplicate on the
   second start. Screenshots on both devices.

## Phase B, step 1 — what was measured before writing a single line of it

Four facts, all measured on the phone on 12 December 2026, that decide the shape of this step:

1. **The app cannot read call audio.** `AudioRecord` with `MediaRecorder.AudioSource.VOICE_CALL`
   returns `state=0` in the app process (probe in `CallSourceProbe`), so a recorder inside the app is
   not an option on this build. Two-sided audio comes only from a process running as `shell`.
2. **The `127.0.0.1:5555` shortcut is a dead end.** `adb tcpip 5555` makes adbd listen there for the
   current boot only; after a restart adbd returns to USB, and `setprop persist.adb.tcp.port` is
   refused for the `shell` user. A computer per boot is exactly what this step must remove.
3. **The reference app is not magic.** `ShizuCallRecorder` records through Shizuku, which is the same
   idea as our daemon: a process with `shell` uid. Shizuku starts itself after a reboot through the
   wireless debugging pairing dialog — that is the piece we are missing.
4. **Pairing is the only computer-free path**, and it is where the effort goes: SPAKE2 over Ed25519,
   AES-GCM framed exchange, TLS with a self-signed certificate on both sides, then a TLS session
   carrying our adb key. The host half lives in AOSP `client/pairing/pairing_client.cpp` — that is the
   reference to port.

## Phase B — arming from the phone

1. Pair the app with the phone's own wireless debugging over `127.0.0.1` (SPAKE2 + TLS, written by us;
   `dadb` covers only the client half).
2. Keep the session for seconds only: start the daemon, close the session, the daemon outlives it.
3. Boot behaviour: one system "Zezwól" tap is acceptable, a fresh pairing code is not.
4. Acceptance = the 0B table in `CALL-CAPTURE-TEST-PLAN.md`, plus the end-to-end test: arm in the app,
   receive a call, talk, hang up, entry appears — with the laptop switched off.

## Two devices, one code base

The BOOX has no modem, so nothing telephone-specific may exist there: no daemon, no pairing screen, no
channel state, no telephony permission. Those live in the phone build only (issue #15 turns the single
APK of today into `Szuflada · Telefon` and `Szuflada · Tablet`).

The recordings themselves are a different matter. Decision (owner, 12 December 2026): **a call entry is
visible on the tablet exactly like on the phone, with the „Rozmowa" chip** — it is ordinary audio on
Drive, the tablet can play it and transcribe it. What must never appear on the tablet is the ability to
arm or manage call capture.

## What is deliberately not in either phase

Incoming calls and Bluetooth are tested in 1.11, after the capture path is proven on outgoing calls.
Auto-stop on call end arrives with phase B (the daemon owns call state); until then a recording covers
the whole armed window and is trimmed at import.

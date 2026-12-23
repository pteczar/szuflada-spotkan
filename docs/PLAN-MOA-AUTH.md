# PLAN-MOA-AUTH — app lock (fingerprint / device credential)

Panel 2026-12-22: `panel_auth_20261222/panel_brief.md` → gemini-4-neon, gemini-4-hydrogen,
gemini-3.5-flash-lite, deepseek-v4-pro (4/4 answered). All four agree on the platform prompt +
`DEVICE_CREDENTIAL` + no app PIN in v1, a gate over the whole app, `FLAG_SECURE` and untouched
recording. deepseek differs on two points: lock on by default after the update, and a Compose PIN
keypad on BOOX as the main track (its fingerprint „bywa zawodny”) — both listed in §7. The
decisions below are the merged verdict; the open questions for the owner are in §7.

## 0. Owner request

„Warstwa uwierzytelnienia, podobnie jak w WhatsApp: trzeba podać odcisk palca lub kod PIN.
Dodatkowe zabezpieczenie przed odsłuchiwaniem przez osoby niepowołane.”

Protect: someone picks up the phone/tablet, opens Szuflada → must not see the meeting list
(titles), transcripts or play audio. **Not** covered (say it plainly in the Settings copy): files in
app storage via adb/root, Google Drive in a browser, an unlocked device handed over on purpose.

## 1. Decisions

1. **Mechanism** — platform `android.hardware.biometrics.BiometricPrompt` (API 28+, minSdk 30) with
   `BIOMETRIC_WEAK or DEVICE_CREDENTIAL`. **No Gradle change** (no `androidx.biometric`).
   - `DEVICE_CREDENTIAL` = the system PIN/pattern/password → that is the „kod PIN” fallback.
   - `BIOMETRIC_WEAK` (not STRONG): the BOOX reader may be a weak-class sensor; on the Moto it also
     lets the enrolled face unlock pass. Fingerprint-only (`BIOMETRIC_STRONG or DEVICE_CREDENTIAL`)
     is a one-line switch — see §7.
   - **No app-level PIN in v1** (3 of 4 voices): a second secret to remember plus a hash, throttle
     and recovery flow to maintain. Revisit only if a device turns out to have no secure lock at all.
2. **Gate** — one full-screen `LockGate` overlay above the current screen in `MainActivity`;
   `screen` state is **not** reset, so the target (library, meeting from a notification, the share
   screen) is what shows after unlock. Locking single actions is out — the titles stay visible.
3. **When** — cold start always (if enabled); returning from the background when
   `elapsedRealtime() - lastStop >= timeout` (clock-change proof); screen off goes through the same
   `onStop` timestamp. Options `Natychmiast / Po 1 min / Po 5 min / Po 15 min`, default **1 min**
   (WhatsApp-like; 2 of 3 Gemini voices; "natychmiast" means a prompt after every browser round-trip).
4. **Leak hygiene** — `FLAG_SECURE` on `MainActivity` while the lock is enabled (recents thumbnail +
   screenshots); notifications `VISIBILITY_PRIVATE` with a neutral public version. Audit: the
   notifiers already carry no meeting titles („Nagrywanie spotkania”, „Nagranie zapisane”,
   „Nagrywam każdą rozmowę do wyłączenia”); `PlaybackController` sets no `MediaMetadata` title —
   keep it that way.
5. **Never touched** — `CallDaemon`, the recorder service, Drive sync, WorkManager: recording and
   syncing continue while the UI is locked. A call or a meeting must record even with the app locked.
6. **Settings** — new section „Bezpieczeństwo”: switch „Blokada aplikacji” („Wymagaj odcisku palca
   lub kodu PIN przy otwieraniu”), selector „Blokuj ponownie”, optional „Zablokuj teraz”. When
   `BiometricManager.canAuthenticate(...) != SUCCESS` the switch is disabled with the caption
   „Ustaw blokadę ekranu w Androidzie, żeby włączyć blokadę aplikacji.” Default: **off** (opt-in),
   same on both devices.

## 2. Flow

Locked → gate: title „Szuflada jest zablokowana”, body „Odblokuj odciskiem palca lub kodem PIN,
żeby zobaczyć spotkania.”, button „Odblokuj”. The system prompt fires once automatically on entry;
cancel → stay with the button; success → content appears. Wrong attempts/throttling: the system
prompt and the device credential own that.

## 3. State (pure, unit-testable) — `AuthLockPolicy`

- `coldStartLocked(enabled) = enabled`
- `relock(enabled, timeoutMs, sinceStopMs) = enabled && sinceStopMs >= timeoutMs`
- `canEnable(canAuthenticate)`
- In memory: `locked`, `lastStopElapsed`, `authenticating`; prefs: `app_lock_enabled`,
  `app_lock_timeout_ms` (default 60_000).
- Lifecycle: `ON_STOP` → `lastStopElapsed = elapsedRealtime()`; `ON_START` → relock decision.
- Process death → cold start → locked (if enabled).
- Guard: prompt only when the window has focus; `authenticating` stops a prompt loop caused by the
  system dialog's own pause/resume.
- Pending entry: an incoming intent (`ACTION_SEND`/`ACTION_VIEW` → AssignTxt/AttachPdf; notification
  → Meeting) stays in `MainActivity` state and opens after unlock.

## 4. Files

- new: `ui/lock/LockGate.kt`, `auth/AuthLockPolicy.kt` (pure), `auth/AuthPrompt.kt` (platform
  `BiometricPrompt` helper), `test/.../auth/AuthLockPolicyTest.kt`
- `MainActivity.kt` — `locked` state, lifecycle observer, `FLAG_SECURE`, gate wrapper
- `ui/settings/SettingsScreen.kt` — section „Bezpieczeństwo”
- `rec/RecordingNotifier.kt`, `call/CallStatusNotifier.kt` — `VISIBILITY_PRIVATE` + public version
- untouched: `CallDaemon`, `RecordingService`, Drive, Room

## 5. Acceptance (E2E, both devices)

1. Lock off → app opens straight to the list (regression, unchanged).
2. Enable (phone has screen PIN + fingerprint): kill → open → gate; `uiautomator dump` has no meeting
   titles; „Odblokuj” → system prompt → success → list.
3. Cancel/wrong → stays locked, nothing of the list in the dump.
4. Recents: no app content in the thumbnail (`FLAG_SECURE`); screencap black/refused — expected.
5. Background: left < timeout → no prompt; ≥ timeout → prompt; screen off/on → prompt.
6. Notification tap while locked → gate → after unlock the meeting card.
7. Share TXT/PDF from another app while locked → gate → AssignTxt/AttachPdf.
8. Recording continues while locked: meeting start → power off screen → unlock → still recording;
   long-lived call mode: arm → lock → call → entry appears after unlock.
9. Device without a secure lock: switch disabled + caption. BOOX: same flow via its fingerprint or
   system PIN (if the tablet has no secure lock — §7).
10. Unit tests green (327 + new), evidence in `docs/evidence/<version>/README.md`.

## 6. Tasks (GitHub issues, project 2, Todo)

- **T1** App lock: policy + prefs (`AuthLockPolicy`, unit tests) — pure decisions, prefs, defaults.
- **T2** App lock: `LockGate` + `BiometricPrompt` in `MainActivity` — overlay, lifecycle, prompt
  guard, pending intent (notification/share).
- **T3** App lock: Settings section — switch, timeout selector, disabled state, „Zablokuj teraz”.
- **T4** App lock: leak hygiene — `FLAG_SECURE`, notification `VISIBILITY_PRIVATE` + public version,
  MediaSession audit.
- **T5** App lock: E2E on Moto + BOOX + evidence — checklist §5.

## 7. Decisions for the owner

1. Default timeout: **1 min** (recommended) or **Natychmiast**?
2. Face unlock allowed next to fingerprint (`BIOMETRIC_WEAK`) or **fingerprint only**
   (`BIOMETRIC_STRONG or DEVICE_CREDENTIAL`; BOOX might then be PIN-only)?
3. Own app PIN (e-ink keypad) at all, or is the **system device credential** enough?
4. `FLAG_SECURE` also blocks your own screenshots/tests — acceptable?
5. After the update the lock stays **off** until you switch it on (3 of 4 voices) — or should it be
   on by default when the device has a secure lock (deepseek)?
6. ~~BOOX fingerprint~~ — decided by the owner 2026-12-23: **BOOX has no fingerprint reader; PIN only**.
   `BIOMETRIC_WEAK or DEVICE_CREDENTIAL` covers it: the system prompt falls back to the device PIN
   (needs a PIN lock screen set on the tablet).

## 8. Risks / pitfalls

- Prompt called without window focus → silent failure; go through `onWindowFocus`/gate layout.
- Lock loop on returning from system screens (permission dialog, Drive picker, Google consent) with
  „Natychmiast” — say it in the Settings copy; `authenticating` flag + onStop-based timing.
- Device credential removed/disabled while the lock is on → catch the error, fall back to the gate
  message instead of crashing.
- Share intent delivered through `onNewIntent` while locked → must not bypass the gate.
- BOOX: e-ink digest slower; `BIOMETRIC_WEAK` needed; if BOOX has no secure lock the switch is
  disabled there (§7.3 decides whether that is acceptable).
- Do not reset `screen` on lock/unlock — the pending target must survive the gate.

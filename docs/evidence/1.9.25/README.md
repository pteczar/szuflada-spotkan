# Evidence — release 1.9.25 (220) — app lock (identity layer), Moto

Branch `feat/app-lock` (commits `6fb059c`, `28300c4`, `fed9aa2`), version **1.9.25 (220)**,
unit suite **335 tests / 0 failures**, `release/Szuflada-spotkan.apk` sha256
`cf922d48c325175c9049984e008f97910ca13521244a1972628df2fe451c2f2f`.

## What shipped (#32–#35)

- `auth/AuthLockPolicy.kt` — pure logic: cold start, `relockOnReturn(enabled, timeoutMs, awayMs)`,
  timeout options Natychmiast / 1 / 5 / 15 min (default 1 min), `normalizeTimeout`, `canEnable`.
- `auth/AppLock.kt` — prefs (`szuflada.applock`: `enabled`, `timeoutMs`), `canAuthenticate`
  (`BIOMETRIC_WEAK or DEVICE_CREDENTIAL`), `hasBiometrics`.
- `auth/AuthPrompt.kt` — platform `android.hardware.biometrics.BiometricPrompt`, no
  `androidx.biometric`: `authenticate` (fingerprint/face + „Use PIN” in the dialog),
  `authenticatePin` (`DEVICE_CREDENTIAL` only — PIN entry directly).
- `ui/lock/LockGate.kt` — full-screen gate replacing the app content
  (`if (locked) LockGate(...) else AppRoot(...)`; no overlay above the tree, so no titles leak
  into `uiautomator`/TalkBack). After the auto prompt closes: **„Odblokuj”** and
  **„Użyj kodu PIN”**; no biometrics (BOOX) → single „Odblokuj kodem PIN”; no screen lock →
  „Wyłącz blokadę aplikacji”.
- `MainActivity` — `locked` state, `onStart` relock after the timeout, `onStop` timestamp,
  prompt auto-opened once per lock episode on window focus (`onWindowFocusChanged` + `onShown`
  from the gate), „Zablokuj teraz”, pending intents (share/notification) stay behind the gate and
  open after unlock, `FLAG_SECURE` while the lock is enabled.
- `SettingsScreen` → „Bezpieczeństwo”: switch „Blokada aplikacji”, „Blokuj ponownie” options,
  „Zablokuj teraz”, disabled switch + caption when no screen lock.
- Notifications (`RecordingNotifier`, `CallStatusNotifier`): `VISIBILITY_PRIVATE` + neutral
  public version.

**Bug found on device (1.9.24):** missing `android.permission.USE_BIOMETRIC` in the manifest made
`canAuthenticate` throw `SecurityException` → the switch stayed disabled with the „Ustaw blokadę
ekranu…” caption. Fix `28300c4` adds the permission (normal, no prompt) and logs failures as
`applock.can.err …` / `applock.can code=…` (logcat `I Szuflada: REC …`).

**Owner UX request (implemented in `fed9aa2`):** the fingerprint dialog opens by itself; when it
closes, the gate shows „Odblokuj” (fingerprint again) **and** „Użyj kodu PIN” (PIN directly — sweaty
fingers); BOOX without a reader goes straight to the PIN dialog.

## Scenario checklist (PLAN-MOA-AUTH §5) — verified on Moto g200 (`ZY22FD4CSR`, Android 12), 1.9.25 (220)

1. **Lock off (fresh install)** — app opens straight to the library, no gate. ✓
2. **Cold start with the lock on** — `am force-stop` → `am start` → the system dialog appears by
   itself: dump = `Odblokuj Szufladę` / `Użyj odcisku palca lub kodu PIN` / `Touch the fingerprint
   sensor` / `Use PIN` — no meeting titles in the dump. ✓
3. **Cancel (BACK)** → gate `Szuflada jest zablokowana` + `Odblokuj` + `Użyj kodu PIN`, no titles.
   `Użyj kodu PIN` → system dialog `Odblokuj Szufladę` / `Wpisz kod PIN`. `Odblokuj` → fingerprint
   dialog again (with `Use PIN` inside). ✓
4. **FLAG_SECURE** — `screencap -p /sdcard/chk.png`: lock on → **0 B**; lock off → **233 992 B**;
   `dumpsys window` shows `fl=… SECURE …` on the MainActivity window. ✓
5. **Background timeout** — 4 s in background → no gate; 70 s → gate + dialog; option
   `Natychmiast` → 3 s → gate + dialog (option then restored to `Po 1 min`). ✓
6. **Notification payload while locked** — `am start … --es meetingId 50e88776-… --ez
   openTopicPrompt true` (the exact extras of the „Nagranie zapisane” notification) → gate stays,
   no `Jaki był temat spotkania?` leak; after unlock the topic dialog appears. ✓
7. **Share PDF while locked** — `am start -a SEND -t application/pdf --eu EXTRA_STREAM <uri>` →
   gate stays; after unlock → `Przypisz notatkę PDF` (`Udostępniono z innej aplikacji`,
   `notatka.pdf`; `Nie udało się odczytać pliku` is the known adb-sender URI-grant limit, not the
   gate's). ✓
8. **Recording continues while locked** — recording 22:58 → 23:09, HOME, 70 s (screen off,
   keyguard), unlock → screen `Nagrywanie` at **04:43**, notification 4101 alive. ✓
9. **No screen lock** — verified on BOOX before the PIN was set: `cmd lock_settings get-disabled` = true →
   the Settings switch is **disabled** with the caption „Ustaw blokadę ekranu w Androidzie (kod PIN),
   żeby włączyć blokadę aplikacji”. After the owner set the PIN, the caption disappeared and the
   switch became enabled. **BOOX: verified** (PIN only, see below).

## BOOX Note Air5 C (`e5775c75`, Android 15 / API 35) — 1.9.25 (220)

- No screen lock at first (`cmd lock_settings get-disabled` → `true`) → switch disabled + caption
  (item 9 pass). Owner set the screen PIN (`get-disabled` → `false`); after re-entering Settings the
  caption was gone, switch enabled, toggled ON (`checked=true`), options and „Zablokuj teraz” shown.
- „Zablokuj teraz” → system dialog `Odblokuj Szufladę` / **`Wpisz kod PIN`** — no fingerprint UI
  (the vendor declares `android.hardware.fingerprint`, but the tablet is used with PIN only) →
  owner PIN → content back.
- Cold start (`am force-stop` → `am start`) → the PIN dialog opens by itself, no meeting titles in
  the dump. After HOME (the system credential dialog ignores BACK) the gate shows a single
  **„Odblokuj kodem PIN”** button — no second „Użyj kodu PIN” button because `hasBiometrics = false`;
  tapping it opens the PIN dialog.
- Background: 65 s → gate + PIN dialog; 4 s → no gate (library).
- FLAG_SECURE: `screencap` while locked → black PNG 1860×2480 (mean 0.0, 23 521 B);
  `dumpsys window` `fl=… SECURE …`.
- Not repeated on BOOX: recording-while-locked and the share/notification payloads (verified on the
  Moto; same code path, UI-independent).
10. **Unit tests** — 335 / 0 (`AuthLockPolicyTest` 8). ✓

## Cleanup

Test recordings deleted through the app (long-press → Usuń → checkbox „Usuń także pliki z Dysku”):
`Spotkanie · 22:58` (`mid=57839901-197e-440b-ab2a-fa85cac42911`) and `Spotkanie · 23:17`
(`mid=50e88776-f289-479a-9783-48873d477178`) → `delete.done … alsoDrive=true trashed=1`.

Note: during a scripted toggle the first `checkable` node was the „Nagrywaj każdą rozmowę do
wyłączenia” switch, not the app lock — flipped off by mistake, restored to ON and verified
(`true`) in the same session.

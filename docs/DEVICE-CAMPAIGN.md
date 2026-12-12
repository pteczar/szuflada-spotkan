# Final campaign on the devices — runbook

An execution document for a session with physical hardware. Requirements: `ACCEPTANCE-E2E.md`,
`TEST-CASES.md`. All commands assume `adb` from
`C:\Users\JobSearch\AppData\Local\Android\Sdk\platform-tools`.

## 0. Preparation (5 min)

```bash
ADB="/c/Users/JobSearch/AppData/Local/Android/Sdk/platform-tools/adb.exe"
"$ADB" kill-server; "$ADB" start-server
"$ADB" devices -l
```

Expected: two `device` rows (BOOX and motorola). If `unauthorized` —
confirm „Zezwól na debugowanie USB" on the device screen.

```bash
BOOX=<serial BOOX>
MOTO=<serial moto>
```

## 1. Installing the same APK (without data loss)

```bash
APK="C:/Users/JobSearch/szuflada-e2e/repo/release/Szuflada-spotkan.apk"
sha256sum "$APK"   # musi zgadzać się z ACCEPTANCE-RESULT.md
"$ADB" -s $BOOX install -r "$APK"
"$ADB" -s $MOTO install -r "$APK"
```

On the BOOX, ONYX disables freshly installed sideloaded apps — without this step
`am start` ends with the error „Activity class does not exist":

```bash
"$ADB" -s $BOOX shell pm enable pl.teczar.szuflada
"$ADB" -s $BOOX shell dumpsys package pl.teczar.szuflada | grep -E "enabled=|stopped="
"$ADB" -s $BOOX shell cmd deviceidle whitelist +pl.teczar.szuflada
```

Verification on both:

```bash
for d in $BOOX $MOTO; do
  "$ADB" -s $d shell dumpsys package pl.teczar.szuflada | grep -E "versionName|versionCode"
  "$ADB" -s $d shell getprop ro.product.model
  "$ADB" -s $d shell getprop ro.build.version.release
done
```

A signature conflict (`INSTALL_FAILED_UPDATE_INCOMPATIBLE`) = stop, recover the correct
key; do **not** uninstall the app.

## 2. First launch and consents

```bash
"$ADB" -s $BOOX shell am start -n pl.teczar.szuflada/.MainActivity
"$ADB" -s $BOOX logcat -c
"$ADB" -s $BOOX logcat -d | grep -iE "FATAL|AndroidRuntime" | head
```

On the device: consent for the microphone, notifications, then
**Settings → Connect Google Drive** (Google consent in the browser), selection of the test
library folder. The same on the phone — **the same folder**.

Verification that the library is shared: the same folder name visible in both `logcat`/UI;
a meeting recorded on one appears on the other after a refresh.

## 3. Main run (30–40 min)

1. BOOX: **Record** → go to BOOX Notes, write a few words with the stylus, turn off the screen,
   wait ~2 min, come back → **Stop**.
2. Set a topic, e.g. `Plan wyjazdu`. Save the local checksum and the M4A size:
   ```bash
   "$ADB" -s $BOOX shell run-as pl.teczar.szuflada ls -l files/spots
   ```
3. Wait for „Na Dysku". On Drive compare the size and SHA-256 with the local one.
4. Computer: right-click on the M4A → **Transcribe recording**. Check the TXT
   (`[HH:MM:SS.mmm]`, UTF-8 without BOM) and the checksum.
5. Phone: refresh the drawer → open the meeting → quotes, listening to a quote,
   searching „zrodlo"/„pociąg", the whole transcript, PDF.
6. Pause playback on the phone, refresh the BOOX, resume — difference ≤ 2 s.
7. A short recording in the other direction (phone → BOOX), **Skip** the topic.

## 4. Edge attempts (separate from the continuous session)

- 90 min in parallel on both, disconnected from USB; control utterances at the beginning,
  in the middle and at the end.
- Microphone refusal → message and return to settings.
- Stop from the notification, a repeated Stop, closing the topic question.
- App restart during an upload → a single send, a single ID.
- Airplane mode → local playback, the queue waits.
- Deleting the file on Drive → "missing" state, recovery from a copy.

## 5. Evidence for the report

For each ID from `TEST-CASES.md`: version, model, system, timestamp,
result, observation, evidence. Compare checksums and sizes numerically, not descriptively.

```bash
"$ADB" -s $BOOX shell dumpsys package pl.teczar.szuflada | grep versionName
"$ADB" -s $MOTO shell getprop ro.build.version.release
```

## 6. After a fix

Every code change = a new `versionCode`, a new signed APK, `install -r` on **both**
devices, a repeat of the affected scenario and of the main run.

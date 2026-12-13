# Capturing WhatsApp (VoIP) call audio on Android

Research note, 2026-12-13. Question: can **Szuflada spotkań** record the audio of a WhatsApp
call on the owner's `moto g200 5G` (Android 12, SDK 31) the way it records ordinary phone
calls?

**Short answer: no, not on this phone as it ships.** Not because of a bug in our code, and not
because of a missing permission we could request — the platform does not hand VoIP call audio
to anything below a system app until Android 14, and this handset never received an official
update past Android 12.

What follows is the evidence, then the options that remain.

## What we measured on the device

A `CallDaemon probe` run during a live WhatsApp call, 8 seconds per source, same conversation.
`com.android.shell` (UID 2000) holds `CAPTURE_AUDIO_OUTPUT` on this ROM — verified with
`dumpsys package com.android.shell`.

| Source | RMS | Peak | Reading |
|---|---|---|---|
| `MIC` (1) | 1890 | 13296 | identical to an empty room (1894) — room noise, not the call |
| `VOICE_COMMUNICATION` (7) | 1138 | 10748 | the same noise, quieter |
| `VOICE_CALL` (4) | 0 | 0 | digital silence |
| `REMOTE_SUBMIX` (8) | 0 | 0 | digital silence |
| `VOICE_RECOGNITION` (6) | 703 | 5273 | noise |
| `UNPROCESSED` (9) | 138 | 2680 | noise |

The same probe on `VOICE_CALL` during a **cellular** call to voicemail returned RMS 7 000–10 900
for the duration of the call and exact zeros outside it. So the source works — for telephony,
not for WhatsApp.

## Why: four independent walls

1. **`AudioPlaybackCapture` excludes voice communication by design.** The configuration only
   captures `USAGE_UNKNOWN`, `USAGE_GAME` and `USAGE_MEDIA`; every other usage "CAN NOT be
   captured" ([AudioPlaybackCaptureConfiguration](https://developer.android.com/reference/android/media/AudioPlaybackCaptureConfiguration)).
   WhatsApp marks its call audio `USAGE_VOICE_COMMUNICATION`, so a screen-recording style
   capture mixes in nothing. [AudioCaptureKit's compatibility matrix](https://github.com/pablo-health/AudioCaptureKit/blob/main/docs/Android-CAPTURE.md)
   states the same for cellular calls: "Not possible — VOICE_COMMUNICATION excluded from
   AudioPlaybackCapture".

2. **Concurrent capture gives the call priority.** Android's sharing rules: a privacy-sensitive
   source (`VOICE_COMMUNICATION`, `CAMCORDER`) wins over an ordinary app, and two ordinary apps
   can never capture at once — the loser "receives silence"
   ([Sharing audio input](https://developer.android.com/media/platform/sharing-audio-input)).
   That is exactly what we see: our `AudioRecord` stays open and returns zeros or room noise
   while WhatsApp holds the call.

3. **`VOICE_CALL` is guarded by a signature permission.** `MediaRecorder.AudioSource.VOICE_CALL`
   compiles in any app but opens only with `CAPTURE_AUDIO_OUTPUT`, declared
   `signature|privileged`. A normal app can never hold it; `com.android.shell` can, which is why
   our daemon records cellular calls
   ([Astra's write-up](https://medium.com/codex/why-an-android-call-recorder-can-only-hear-your-half-of-the-call-3acb66aa445c),
   [JemRec architecture](https://github.com/jemcik/JemRec/blob/main/docs/ARCHITECTURE.md)).
   Crucially, a VoIP call never enters the telephony path, so even that source returns zeros.

4. **The VoIP downlink needs a permission this Android version does not give the shell.**
   Capturing what the other person says requires `CAPTURE_VOICE_COMMUNICATION_OUTPUT`
   (used together with an `AudioPolicy` mix and `voiceCommunicationCaptureAllowed(true)`, the
   technique scrcpy uses — and note scrcpy refuses audio capture below **Android 13**,
   [AudioPlaybackCapture.java](https://github.com/Genymobile/scrcpy/blob/master/server/src/main/java/com/genymobile/scrcpy/audio/AudioPlaybackCapture.java)).
   The permission exists on this ROM, but `com.android.shell` is **not** granted it, and
   signature permissions cannot be granted with `pm grant`.

## Where the Android 14 line comes from

Two independent projects that capture calls exactly the way we do (a shell process started over
ADB/Shizuku) document the same boundary:

- [skvalex Call Recorder](https://callrecorder.skvalex.com/help/record-internet-calls):
  "Root, Android 11 and newer — both sides. **Built-in ADB or Shizuku, Android 14 and newer —
  both sides. Built-in ADB or Shizuku, Android 11–13 — the recording may be silent or have only
  one side, depending on the phone.** Accessibility service only — the app records through the
  microphone, so the other side may be quiet or missing."
- [CallVault](https://iukhan.tech/writing/android-call-recorder-both-sides) (a fork of
  ShizuCallRecorder, which is the app previously installed on this phone): "On Android 14 and
  newer, the shell user also gets `CAPTURE_VOICE_COMMUNICATION_OUTPUT`. That lets CallVault
  record WhatsApp calls and Wi-Fi Calling too: it captures the call's playback audio (the other
  person) with AudioPlaybackCapture and combines it with the microphone (you)."

Our phone is the "Android 11–13" row, and on this ROM the answer is the pessimistic variant:
silent.

## What the commercial apps actually do

- **Cube ACR** records VoIP by noticing the call through its accessibility "App Connector" and
  then recording the **microphone**. Its own FAQ admits the ceiling: "Not all devices are able
  to record VoIP calls due to the hardware limitations and this can't be fixed on a software
  level", and the workaround "will not work for calls using a headset"
  ([FAQ](https://cubeacr.app/faq.html)).
- Google closed the accessibility loophole in 2022: Play Store policy forbids using
  `AccessibilityService` for call recording, which is why every store recorder is a microphone
  recorder with extra steps
  ([Ars Technica](https://arstechnica.com/gadgets/2022/04/googles-accessibility-crackdown-bans-call-recording-apps-from-the-play-store),
  [The Verge](https://theverge.com/2022/4/21/23036078/google-android-call-recording-apps-accessibility-loopholes-play-store-rules)).

## Options for this phone, in order of cost

| Option | Both sides of a WhatsApp call | Cost |
|---|---|---|
| Status quo: microphone only | No — the other side is inaudible unless on speaker | Already the case |
| Speakerphone during the call | Yes, through the microphone, with echo and room noise | Free, user habit, poor quality |
| Root (Magisk) | Yes — full `CAPTURE_AUDIO_OUTPUT`/mix access | Bootloader unlock, data wipe, banking apps at risk |
| Custom ROM with Android 14+ (LineageOS ships `lineage-24.0` for `xpeng` — Android 16) | Yes — shell gets `CAPTURE_VOICE_COMMUNICATION_OUTPUT` | Bootloader unlock, data wipe, camera/DRM caveats |
| Official update to Android 14 | Would work the same as a custom ROM | **Not coming** — the g200 5G shipped with Android 11 and stopped at Android 12 |

## What this means for the app

The honest position: on this hardware the recorder can promise

- cellular calls, both sides — verified on the device;
- everything from the microphone for meetings and voice notes.

It cannot promise a WhatsApp conversation. The chip "Nagrywanie z komunikatora" should either
disappear or say plainly that it is a microphone recording of one side, and the product should
not treat a VoIP entry as a recording of the call.

If the owner ever moves to Android 14+ (custom ROM) or root, the same shell daemon can be
extended: capture the downlink with an `AudioPolicy` mix plus `voiceCommunicationCaptureAllowed`,
mix it with the microphone track, and the feature becomes real. Until then, every extra line of
code in that direction is decoration.

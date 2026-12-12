# Synchronization protocol — decisions (2026-12-07)

Consultation: `gemini-4-neon`, three rounds. The first round was wrong, because the model got a
description of the app without the **purpose** — it advised as for an audiobook and proposed not
synchronizing the playback position. After the purpose was added (internal offline meetings, one
person, two devices), the answer changed. Below is what we accept and what we do not accept.

## The purpose that had to be added

Not an audiobook, not a podcast. A work tool for one person for **internal meetings in a room**:
they record with a phone (often without network — a room without Wi-Fi, airplane mode), then
process it on an e-ink tablet. The only channel between the devices is the user's Drive. **State
synchronization is a product requirement, not an option.**

## What we synchronize and what stays local

| Data | Where | Rule |
|---|---|---|
| Playback position | Drive (`MeetingAppState.playback`) | `{positionMs, updatedAtMs, deviceId, revision}` |
| Bookmarks | Drive (`MeetingAppState.bookmarks[]`) | LWW by `updatedAtMs`, union by `id`, 30-day tombstone |
| Topic, topic mode | Drive | `topicUpdatedAtMs` decides |
| Playback speed | **locally** | in the car 1.5×, when taking notes 1.0× — we do not carry this over |
| Decoder, buffer, audio routing | **locally** | hardware-dependent |
| Offline copy (pin), cache, paths | **locally** | the file `pins/<fileId>.m4a` never travels to Drive |
| Synchronization metadata | **locally** | `lastSyncedRevision`, operation queue |

## Bookmarks — data model

A bookmark is anchored **exclusively in the audio timeline**, never in the transcript segment
identifier (the transcript is created later, on the desktop, and can change):

```json
{ "id": "uuid-v4", "offsetMs": 734000, "label": "decyzja o budżecie",
  "tag": "DECYZJA", "createdAtMs": 0, "updatedAtMs": 0,
  "deletedAtMs": 0, "deviceId": "a1b2c3" }
```

Matching to the transcript is computed on the fly: the nearest segment after `offsetMs`.
Bookmarks must work **before** transcription — also while recording (the „Ważne” marker from the
notification).

## When we save

- **Locally:** every 5 s, on pause, on seek, on `onStop`.
- **Drive:** on pause, on seek (debounce 5 s), on `onStop`, and in the background at most **every
  90 s**, and only when the position changed by more than 10 s.
- No network → a `WorkManager` queue with the `CONNECTED` constraint; the entry in the queue is
  durable (Room), it survives app shutdown and many hours of airplane mode.

## Merging

1. **Position:** the newer `updatedAtMs` wins. The „Dwie pozycje odsłuchu” dialog only when both
   devices changed the position offline since the last common `revision` **and** the difference
   > 15 s.
2. **Bookmarks:** union by `id`; for the same `id` the larger `updatedAtMs` wins, a tie →
   deterministically by `deviceId`. Deletion = `deletedAtMs`, not erasing the entry.
3. **Topic:** the newer `topicUpdatedAtMs`.
4. **Document write:** before sending, check `revision` on Drive; if it changed — download, merge
   again, and only then save. A race must not end in a silent overwrite.

## What we do NOT accept from the model

In the third round Neon proposed **abandoning a single state document in favor of append-only
files per device** (`events_<deviceId>.jsonl`). We are not doing this:

- we already have `revision` + `deviceId` + tombstone and a 3-way merge, so the overwrite problem
  is solved by checking `revision` before writing (optimistic concurrency), not by changing the
  architecture;
- append-only means listing and downloading many files per meeting on every refresh — the API and
  time cost grows linearly with the number of meetings;
- the files grow without end and require their own compaction.

If in practice we see bookmark loss, we will come back to this with data, not on faith.

## Synchronization status UI (rule)

- **No network is a normal state, not an error.** No red messages.
- After a local save: „Zapisano na urządzeniu”; offline additionally a neutral
  „Czeka na sieć (N)”.
- An alarm only when the network **is** there and the upload requires a reaction: expired login,
  no space, a repeated error.

## Extras to consider (cheap, from the same conversation)

- A free-space check before starting a long recording.
- An optional „Nie przeszkadzać” mode for the duration of recording.
- The „Ważne” marker from the notification (we already have the Stop and Dodaj temat actions) → a
  bookmark after recording.
- 2–3 quick bookmark tags: Decyzja / Zadanie / Do przemyślenia.

## Implementation order

1. Bookmarks in `MeetingAppState` + a list on the card + tap-to-seek (we have `seekTo`).
2. Playback speed + −10/+15/+30 s jumps (local, per device).
3. `skipSilenceEnabled`.
4. The „Ważne” marker in the notification while recording.
5. `revision` check before writing the state document (if not there yet).

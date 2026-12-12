# Participants, address book and summary email

Decision of 2026-12-07: the participant list **is not an add-on** — it is promoted to the core of the product.
The user's rationale: at every meeting they want to know who was there, and the list is to grow like a
phone book and serve to send the summary in one move. It saves time, it is not decoration.

## 1. Data model

```text
person        (id PK, name, email?, phone?, note?, createdAtMs, updatedAtMs, deletedAtMs, deviceId)
attendee      (meetingId, personId, role, createdAtMs, updatedAtMs, deletedAtMs, PK(meetingId, personId))
```

- `role`: `PROWADZACY` / `UCZESTNIK` / `OBSERWATOR`. Default `UCZESTNIK`, the host is marked with one click.
- `person` is global (not per meeting). Adding a new person at a meeting **immediately** adds them
  to the address book — that way the list grows on its own, without separate "contact management".
- Suggestions when adding: sorted by `lastUsedAtMs` descending, then alphabetically; we also show
  the number of meetings with a given person („Anna — 7 spotkań"), because that is the best filter with a long list.
- `attendee` does not duplicate the name and email — it is always a reference to `person`. Changing the email in the book
  fixes it in all meetings.
- Deletion: tombstone (`deletedAtMs`), never hard deletion. A person removed from the book stays
  in the meeting history as „(usunięta)", so that they do not disappear from the minutes of a past meeting.

## 2. Synchronization

- `attendee` travels in `MeetingAppState` (the same document as the position and bookmarks):
  `attendees: [{personId, role, updatedAtMs, deletedAtMs}]`, merged by union on `personId` + LWW.
- `person` travels in a separate document `contacts.json` in `appDataFolder`: `{schema, revision, deviceId,
  people: [...]}`. Merge: union by `id`, LWW by `updatedAtMs`, tombstone 30 days.
- Caution rule: if a person is edited offline on both devices, the newer
  `updatedAtMs` wins; on a tie → deterministically by `deviceId`. We show an email conflict only
  when both are non-empty and different — then the choice belongs to the user.
- The address book grows slowly (dozens of records), so one document in `appDataFolder` is enough;
  we do not split it into per-person files.

## 3. Summary email — one click

Overriding principle: **the app does not send anything itself.** It builds a ready message and hands it to
the user's mail client.

- `Intent.ACTION_SEND`, `type = "message/rfc822"`, `EXTRA_EMAIL` = addresses of participants with `email != null`,
  `EXTRA_SUBJECT` = `Spotkanie: <temat> — <data>`, `EXTRA_TEXT` = the summary (deterministic) +
  the list of decisions/tasks, `EXTRA_STREAM` = the note's PDF via `FileProvider` (if the file is already on Drive,
  we download a copy to the cache and share it as a stream).
- No Gmail permissions, no secrets, no sending on the app side → consistent with the ban
  "no meeting content leaves Drive without the user's decision". Clicking „Wyślij" is the decision.
- Recipients by default in the CC/To field, but **editable** — sometimes the summary goes only to the host.
- When there is no PDF: we attach the transcript as `.txt`. When there is neither a PDF nor a transcript: the button is inactive
  with an explanation („Najpierw transkrypt albo notatka").
- A later variant (decision to be made): a draft via the Gmail API (`gmail.compose`) — it allows sending
  from the app without a mail client, but requires extending the OAuth consent. By default we do **not** do this now:
  the intent is cheaper and safer.

## 4. What this gives in practice

1. After the meeting: „Uczestnicy" → you add three people (two are already in the book from previous meetings).
2. After the transcript and the note: „Wyślij podsumowanie" → mail client with a ready subject, body,
   recipients and the PDF as an attachment.
3. A month later: at the next meeting it is enough to type three letters of the surname.

## 5. Order

1. `person` + `attendee` + UI on the meeting card (adding, roles, suggestions) — without synchronization.
2. Synchronization of `attendees` in `MeetingAppState` + `contacts.json`.
3. Summary email via an intent (requires a finished summary and PDF — today the summary is
   „Wybrane fragmenty", so the email starts with the transcript content, and the full paragraph comes later).
4. Later: mapping speakers from desktop diarization to participants.

## 6. Pairing speakers — decision (no AI)

Automatic speaker recognition **rejected by the user**: „nie brałbym ai albo automatu, bo to robi
błędy". Pairing is 100% manual:

- The transcript shows `Mówca 1`, `Mówca 2`, `Mówca 3` (labels from desktop diarization, if available).
- The user assigns a person from the attendance list to each label with one click.
- No assignment = it stays `Uczestnik 1`, `Uczestnik 2` — the transcript never waits for a decision.
- The assignment is saved in the state document (`speakerMap: {label → personId}`), so the second device
  sees the same names. The mapping is per meeting, not per person — we do not build voice profiles.

### „śmieszne nazwy" mode (option, disabled by default)

- Instead of `Mówca 1` the app can show a name such as **„Różowa alpaka"**, **„Niebieski niedźwiedź"**,
  **„Zielona wydra"** — as in Google Meet. A set of name + icon/emoji assigned to the label.
- **"Egg" icons** next to speaker names: an emoji or a simple vector (alpaca, bear, otter, penguin) in a colored
  circle. **BOOX Note Air5 C has a color panel** (limited palette, a row of 16 vivid colors), so color
  is a full-fledged carrier of meaning, not decoration.
- Palette rules for color E-ink: at most 8–10 colors for the whole app, strongly saturated
  (pure red, green, blue, orange, purple); no pastels, because after the filter they blend with the background;
  color as a **fill** with a dark symbol, not a thin colored line; contrast ≥3:1 against the background.
- Color is never the only differentiator: every speaker label gets **color + shape/emoji + name**,
  because with 16 colors two similar greens will blend anyway, and on a panel refresh the shade can jump.
- The mode is enabled **at export** (checkbox „Zabawne nazwy w dokumencie" in the PDF/email generation sheet),
disabled by default, remembered per device. It is not a global setting — you decide for each
document, because sometimes you want minutes and sometimes a cheerful summary for the team.
- The choice belongs to the user at the first pairing: „Nazwij po ludzku czy na wesoło?".

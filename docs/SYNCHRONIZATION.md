# Synchronization between devices

Drive is the only channel. The app has no server, so each device has its own database and knows
only its own local copies. Knowledge about the other device comes from what lies on Drive.

## Four states and one repair action

| Locally | On Drive | What the user sees | Action |
|---|---|---|---|
| present | present | „Na Dysku”, playback from the device | none |
| present | missing | „Nagranie tylko na urządzeniu” | „Wyślij na Dysk” |
| missing | present | „Odsłuch z Dysku” | „Pobierz na urządzenie” |
| missing | missing | the entry disappears from the library | none |

The fourth state is the rule "you deleted it everywhere, so it is gone". The entry gets
`hiddenAt` and drops off the list, but the record stays in the database. If the file comes back
from the Drive trash, the title and the playback position come back too, because nobody deleted
the metadata.

Action labels come from `SyncRules` and are unit-tested. One button in the card, two labels,
zero menus.

## When we hide and when we do not

We hide only when all of the following hold at once: the file is not on Drive, there is no local
copy and the meeting's day was listed without an error. That third condition is more important
than it looks. Without it, a momentary lack of network or truncated pagination looks like
deleted files and the library can evaporate.

We recognize days by name (`2026-12-09`), not by folder identifier. After pointing at the
library again, old entries have a stale `dayFolderId` and otherwise would never get cleaned up.
We fixed that slip in 1.9.6.

## Two kinds of deletion

„Usuń tylko z tego urządzenia” leaves the files on Drive and a `tombstone` entry with
`scope = LOCAL`. Such a meeting has a „Usunięte z urządzenia” screen and a „Przywróć” button.

„Usuń wszędzie” sends the files to the Drive trash and records `scope = REMOTE`. Such an entry
never returns to the list, because there is nothing to restore.

## What we deliberately do not synchronize

The inventory of "what is on which device". Three models (neon, hydrogen, flash-lite) got the
same question and all three advised against it: with two devices and no server such a registry
drifts apart, and it is not needed for any user decision. It is enough to know what is here and
what is on Drive.

We also leave playback speed, decoder choice and audio routing alone. In the car 1.5×, when
taking notes 1.0× — that belongs to the device.

Playback position and bookmarks do travel to Drive, because the conflict
"you finished on the phone, you start on the tablet" is real. A human decides: the app shows a
choice, it does not guess.

## Known edge cases

- File in the Drive trash, local copy on the tablet: the entry stays, because it is the only copy.
  Deletion is manual, by a conscious decision.
- Two devices with different app versions: the older one may not know `hiddenAt` and will show an
  entry that the newer one no longer sees. Update both.
- Library folder change: matching goes by day name and base name, so files stay recognized, but
  `dayFolderId` in old entries is stale.

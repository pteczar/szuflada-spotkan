# Call capture — UI design

Phone build only (`Szuflada · Telefon`). The tablet build never shows any of these states: no pairing
screen, no call tile, no call rows. Mockups: [MOCKUPS-CALLS.html](MOCKUPS-CALLS.html), five frames at
390 × 844 px.

The feature adds one recording source next to meetings. The library stays the same screen; what changes
is a state row under the title, a second action tile, a kind chip on call rows, and three failure
surfaces (banner, notification, entry) that never hide.

## Screen map

| State | Where it appears | Entered when |
|---|---|---|
| `NOT_PAIRED` | Full screen, opened from the call tile or on first run | No valid ADB session has ever been established |
| `ARMED` | Library, state row + tile | The daemon answers the loopback handshake |
| `DAEMON_DOWN` | Library banner + system notification + disabled tile | The channel died after having worked (reboot, debugging switched off, process killed) |
| `IN_CALL` | Library live card + system notification | `OFFHOOK` and the daemon reports a file being written |
| `AFTER_CALL` | One list row, three variants | The call ended and the file was (or was not) collected |

`NOT_PAIRED` and `DAEMON_DOWN` are distinct on purpose. First run is a setup task; a broken channel that
used to work is a failure and must look like one.

## 1 · NOT_PAIRED

Order on screen: title, one-paragraph explanation, three numbered steps, six-digit field, validity hint,
help row, primary action, skip action, restart note.

| Key | Polish string |
|---|---|
| `not_paired.title` | Nagrywanie rozmów |
| `not_paired.intro` | Android pozwala nagrywać rozmowy tylko aplikacji, która dostanie na to zgodę. Zgoda obowiązuje do restartu telefonu, a połączenie zostaje w telefonie. Po połączeniu nagrywanie włącza się samo przy każdej rozmowie. |
| `not_paired.step1` | W Ustawieniach otwórz **Opcje programisty** i włącz **Debugowanie bezprzewodowe**. |
| `not_paired.step2` | Dotknij **Sparuj urządzenie kodem**. Telefon pokaże sześć cyfr. |
| `not_paired.step3` | Przepisz je tutaj. Resztę zrobi Szuflada. |
| `not_paired.code_label` | Kod z telefonu |
| `not_paired.code_hint` | Kod jest ważny dwie minuty. Jeśli wygaśnie, telefon pokaże nowy. |
| `not_paired.help` | Gdzie znajdę ten kod? |
| `not_paired.connect` | Połącz |
| `not_paired.later` | Zrób to później |
| `not_paired.later_note` | Bez tego nagrywają się tylko spotkania. |
| `not_paired.restart_note` | Po restarcie telefonu Android 12 może jeszcze raz poprosić o zgodę. Wystarczy dotknąć „Zezwól” — nowego kodu nie będzie trzeba, dopóki debugowanie bezprzewodowe jest włączone. |
| `not_paired.error` | Kod się nie zgadza. Telefon pokazuje nowy — przepisz go. |

What the user sees: one field, six digits, nothing else to copy from the system dialog. No host, no port,
no "ADB", no "daemon". The port is discovered by the app; asking for it would be a support ticket per
pairing.

Disabled and why: `Połącz` stays disabled until all six digits are present — the reason is visible in the
field itself, so no extra label. `Zrób to później` is never disabled: the app must remain usable for
meetings without call capture, and the note under it says exactly what is lost.

The restart note is mandatory and sits in the same card as the action, not behind a help link. It is the
honest version of "after each restart Android 12 may ask once more": one `Zezwól` tap is acceptable, a
fresh pairing code is not, and the copy says which one to expect.

## 2 · ARMED

| Key | Polish string |
|---|---|
| `state.armed` | Rozmowy: gotowe |
| `tile.call` | Rozmowa |
| `tile.call_sub` | nagrywa się sama |
| `tile.meeting` | Nowe spotkanie |

What the user sees: a full-width state row directly under the title (`Rozmowy: gotowe`, green dot,
chevron), before search and filters, so the answer to "will my next call be recorded?" is visible without
scrolling or opening settings. At the bottom, two tiles: `Nowe spotkanie` (filled, ink) and `Rozmowa`
(outlined, handset icon, subtitle `nagrywa się sama`).

The call tile does not start anything — recording starts by itself on a call. It opens the calls sheet:
state, last call, the `Nagrywaj rozmowy` switch, and `Sprawdź połączenie`. A tile that pretends to start a
call would be a lie; a tile that opens the state is the only honest affordance.

Nothing is disabled in this state: both tiles are active and the state row is informational only.

The primary tile is `Nowe spotkanie` (the brief's `Nagraj`): it now sits beside a second recording source,
so the label names the thing, not the verb. Icon and behaviour are unchanged.

## 3 · DAEMON_DOWN

| Key | Polish string |
|---|---|
| `down.banner_title` | Rozmowy nie są nagrywane |
| `down.banner_body` | Szuflada straciła połączenie z nagrywaniem. Nowe rozmowy nie powstaną, dopóki go nie przywrócisz. |
| `down.banner_action` | Przywróć |
| `state.down` | Rozmowy: brak połączenia |
| `tile.call_reason_down` | brak połączenia |
| `down.notif_title` | Rozmowy nie są nagrywane |
| `down.notif_body` | Brak połączenia z nagrywaniem. Dotknij, aby przywrócić. |
| `down.notif_action` | Przywróć |

What the user sees: a banner at the top of the library, above the state row and the list — red 1.5 dp
border, red title, body, full-width `Przywróć`. It has no close button. It disappears only when the state
changes. A dismissible banner would recreate the silent failure the owner explicitly rejects.

Disabled and why: the call tile is filled with the inert surface, its handset is struck through, and the
subtitle is the reason itself — `brak połączenia`, in red. The reason is inside the control, not in a
tooltip and not only in the banner. Existing recordings stay playable; the banner does not blank the list.

Notification: ongoing, not dismissible, same title as the banner so the two cannot be confused, body says
what to do, tap opens the app on the calls sheet. A call started in this state still produces an entry —
`Nie nagrano` — so the library shows the gap instead of hiding it.

## 4 · IN_CALL

| Key | Polish string |
|---|---|
| `call.live_title` | Nagrywam rozmowę |
| `call.live_meta` | 04:12 · obie strony |
| `call.stop` | Zatrzymaj |
| `call.live_caption` | Plik pojawi się w szufladzie po zakończeniu rozmowy. |
| `state.in_call` | Rozmowy: trwa nagrywanie |
| `tile.call_reason_call` | trwa rozmowa |
| `call.live_degraded_title` | Nagrywam tylko mój głos |
| `call.live_degraded_note` | Nie słychać rozmówcy. |

What the user sees: a card with a 4 dp red left rail, red dot, `Nagrywam rozmowę`, the timer with
`obie strony`, a `Zatrzymaj` button (word + square, per the design system), and one line telling where the
file will land. `Zatrzymaj` is the panic button and stays reachable with a thumb; it is the only stop
control besides the notification action.

If the downlink goes silent mid-call the title changes to `Nagrywam tylko mój głos` and the note appears —
loudly, during the call, not after it. A degradation discovered afterwards is a defect; announced while it
happens it is information.

Disabled and why: the call tile reads `trwa rozmowa`. Meetings can still be started only if the arbiter
allows it; otherwise `Nowe spotkanie` is disabled with the same style of reason (`trwa rozmowa`). The two
captures never run at once — the meeting in progress wins, and the call then produces `Nie nagrano`.

## 5 · AFTER_CALL — one row, three variants

| Key | Polish string |
|---|---|
| `row.kind_chip` | Rozmowa |
| `row.full_chip` | Obie strony |
| `row.degraded_chip` | Tylko mój głos |
| `row.degraded_line` | Nagranie częściowe — nie słychać rozmówcy. |
| `row.off_chip` | Nie nagrano |
| `row.off_line` | Brak pliku dźwiękowego. Połączenie z nagrywaniem było przerwane. |

The row is the meeting row plus a kind chip. Meetings carry no kind chip; `Rozmowa` is the only kind marker
and it never changes. The title is editable (default topic `Rozmowa`), the chip is not — that is why the
kind lives in the chip and not in the title.

- **FULL** — handset icon, chip `Rozmowa`, chip `Obie strony`, then the usual storage chips.
- **DEGRADED** — handset at 50 % opacity, chip `Rozmowa`, chip `Tylko mój głos` (red, 1.5 dp border, tinted
  fill), then `Nagranie częściowe — nie słychać rozmówcy.` in red under the chips. Playable.
- **OFF** — handset struck through, chip `Rozmowa`, filled red chip `Nie nagrano`, then
  `Brak pliku dźwiękowego. Połączenie z nagrywaniem było przerwane.` No duration control, no player, no
  play affordance anywhere in the row.

### The rule

**A degraded recording is always labelled, in the list, before it is opened.** Three independent signals
carry the same fact — icon, word, colour — so the row survives a glance, a small screen and grayscale. The
same label appears in the detail screen header and in the file name; a partial file is never presented as
a full recording in any of the three places. `Nie nagrano` is never styled as a variant of `Obie strony`:
it is a filled chip (absence), not an outline (a state of the file).

## Cross-cutting rules

- **No silent failure.** Every state that stops capture has a surface on the library screen: state row,
  banner, and notification all say the same sentence. Nothing is only in settings, only in a log, or only
  after opening an entry.
- **A disabled control always carries its reason** — inside the control (`brak połączenia`,
  `trwa rozmowa`) and repeated under the action row. No grey button without a cause.
- **The accent means recording in progress.** `#963D26` is used only for the live card and its dot; it is
  no longer on the primary action, so red on this screen always means "a recording is running right now".
- **No new colours.** `Ink #1C201D`, `InkMuted #535953`, `Surface #FFFEFA`, `BorderSoft #BABEB6`,
  `BorderStrong #656A64`, `Highlight #EAEDE5`, `Record #963D26`, `Ok #2E5B3E`, `Danger #8C2F1B`.
- **One hand, at a glance.** Primary actions and the state row live in the lower half or directly under the
  title; nothing important is smaller than 12 sp; every touch target is at least 48 dp.
- **Accessibility.** The call tile reads as one sentence: „Rozmowa. Nagrywa się sama. Otwiera ustawienia
  rozmów.”. The state row is a live region announced on change; the banner is `role=alert`; the degraded
  chip is read as text, never conveyed by colour alone.

## Compose mapping

- `LibraryScreen`: new `CallStateRow` between `TopBar` and `FilterBar`; the bottom area becomes a
  `Row` with `PrimaryAction("Nowe spotkanie")` and `CallTile(state)`; `MeetingRowItem` gains an optional
  `kind` and renders `StatusChip("Rozmowa")` before the audio chips.
- `CallTile`: enabled only in `ARMED`; `IN_CALL` and `DAEMON_DOWN` render it disabled with their own
  subtitle (`trwa rozmowa`, `brak połączenia`). A disabled tile is never a bare `enabled = false`.
- Banner and live card reuse `NoticeBanner` tones: `Danger` for `DAEMON_DOWN`, `Record` for `IN_CALL`.
- Strings go to `res/values-pl/strings.xml` with the keys above; no string is built by concatenation.

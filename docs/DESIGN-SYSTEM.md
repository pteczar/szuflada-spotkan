# Szuflada spotkań — interface on BOOX and phone

[Open the mockups](MOCKUPS.html). The HTML works from a local file. On the BOOX, pick a time at a quote, then go to the transcript. On the phone, open „Plan wyjazdu” or „Bez tematu”. The **Nagraj** button takes you to a sample session; after **Stop** you will see a question about the topic. Under the devices there are the states of folder selection, document matching and recording storage. Bookmarks, time jumps, the text filter and assigning a topic are interactive. The recordings, the search result, the files and the permissions in the patterns are sample data.

## Layout and navigation

**Phone and narrow BOOX window.** The Szuflada and the meeting card occupy separate screens. Returning from the card restores the query, the date range and the place in the list. The **Nagraj** action is available from the list also before connecting Drive. Put the Drive settings in the drawer bar. Returning from settings helps continue an unfinished file selection or granting of access.

**Wide BOOX window.** When two columns leave a readable text width, show the list and the details side by side. The indicative threshold is 840 dp of available window width, of which about 300 dp goes to the list. The details can expand to the reading view shown in the mockup. With a large font, a split screen or an open keyboard, choose one column if content would get clipped. Be guided by the window dimensions.

**Meeting card.** In order: date and times, the topic and its editing, the shared player, the tabs **Podsumowanie · Transkrypt · Notatka PDF**. Opening from the list selects Podsumowanie. A content search result opens a specific utterance in the Transkrypt. On a small screen the playback section should fit the controls and at least the beginning of the first quote at the standard font size. Scrolling the content and switching tabs preserve the player and the position.

## Values for implementation

This is a local set for Szuflada, based on the information hierarchy, spacing and the patterns of buttons, fields and tabs from the Dune project. The mockup and the app can be reproduced without access to organizational libraries. The gallery background and the borders imitating device cases appear only in the HTML document.

| Role | Starting value | Use |
|---|---|---|
| Primary text and active controls | `#1C201D` | Title, marking of the current utterance, filled button, icon. Text on the filled button is white. |
| Secondary text | `#535953` | Date, length, path, field label, connection description. |
| Surface | `#FAFBF7`, on the BOOX screen `#F7F8F4`, on the phone `#FFFEFA` | A light sheet. For the PDF preview keep the document's original background. |
| Borders | `#BABEB6` separator, `#656A64` frame of the active field or button | The separator divides elements, a legible frame marks the control. |
| Highlighted fragment | `#EAEDE5` and a 3 dp vertical line of the primary text | The current utterance keeps its highlight also on E Ink. |
| Recording accent | `#963D26` with white on the phone, on the BOOX primary text with white | **Nagraj** with a circle. Mark **Stop** with a word and a square. |
| Android typography | System sans-serif, usually Roboto | Topic 28–36 sp / 1.12, section heading 18–20 sp, text and quote 16 sp / 24 sp, description 14 sp / 20 sp. Timestamps in tabular figures. |
| Spacing and outlines | 4 dp grid, typical spacing 8, 12, 16, 24 and 32 dp | Phone margins 16–20 dp, tablet 24–32 dp. Radius 8 dp for actions and fields, 12 dp for the player and panels. |
| Active fields | Minimum 48 × 48 dp, focus outline 2 dp | The touch target may extend beyond the icon, but must not overlap another action. The active tab has a 3 dp underline. |

## Components and their behavior

| Place | Android / Compose pattern | What the user should see and be able to do |
|---|---|---|
| Szuflada and filters | `Scaffold`, `LazyColumn` with stable keys, `SegmentedButton`, search field, date button | The row contains the topic or „Bez tematu”, the from–to times, the length, the audio state and the available materials. Choosing **Treść** or **Temat** changes the field. **Data** works on its own or with text. The selected day or period is visible and easy to remove. A content result shows the quote and the time when it is valid. |
| Recording | Main action and session state, system notification with a **Stop** action | Show the start time, the duration and the microphone state. After returning from Notes the same session is visible. A permission denial explains why the microphone does not work and lets the user grant consent again or open the settings. After stopping from the notification the user returns to the saved recording and can add a topic. |
| Topic and names | `AlertDialog` or bottom sheet, `OutlinedTextField`, primary and secondary action | Before saving, show the date and the time range in the full name. **Zapisz temat** and **Pomiń** allow returning to the existing item in the drawer. When changing the topic, show the effect on the related files. |
| Player | One playback session, buttons, `Slider`, current time and duration | Play/pause, ±15 s, seek, **Wznów od…**, **Zachowaj offline** or **Usuń pobraną kopię**. Always indicate the playback source and availability. With no internet and no local file, show „Nagranie dostępne na Dysku” and the possibility to retry after connecting. |
| Summary and transcript | Tabs, a quote row with the time, a segment list | 3–5 chronological, verbatim fragments; with a short TXT there may be fewer. An available time is a playback button. Without a valid time, show the text without a jump action. A missing TXT gives **Dodaj transkrypt**; an empty file gives the message „Transkrypt nie zawiera tekstu”. Show the wait for the file download and a read error separately. |
| PDF note | A tab and a page viewer with scrolling and zoom | Name, current page and the number of pages. When the file is missing, **Dodaj PDF**. A PDF from Drive or from the BOOX Notes share menu has to be assigned to the right recording. With a damaged file, offer a choice of another. |
| Joining TXT/PDF | Selection list, sheet with a preview, **Połącz** / **Przenieś i połącz** / **Pomiń** | An exact, unambiguous TXT match does not interrupt with a dialog. For a suggestion, show the reason, the date and the candidate's times. **Ostatnie nagrania** selects a meeting. **Ostatnie na Dysku** selects a file with the right final extension. Folders can always be browsed. For a move, show the source and target folder and the name choice **Taka jak nagranie**, **Własna nazwa** or **Zachowaj obecną**. |
| Topic suggestion based on a PDF | A one-time panel at the linked meeting | Show the PDF name, the current topic and the proposed topic. Available: **Użyj nazwy PDF**, **Edytuj temat** and **Pomiń**. With several possible meetings, choosing the link precedes the name proposal. |
| Drive access | Account and library settings, system account selection, selection of a writable folder | Display the active account and the folder name. Separate a loss of authorization from a lack of network or space. Make it possible to connect the right account again. The first local recording can be made before finishing the Drive configuration. |

## Save states and messages

Display the state of the last confirmed operation. „Na Dysku” appears after the file has been checked. Separate the user's copy from the working copy awaiting upload. When an action requires stopping playback or network access, give the reason and the next possible move.

| Situation | Message on screen / available action |
|---|---|
| Local file after Stop, network unavailable | „Na tym urządzeniu · oczekuje na wysłanie”. Local playback works. |
| Upload in progress / content comparison in progress | „Wysyłanie” with progress, if known, then „Sprawdzanie pliku na Dysku”. |
| Wrong checksum or interrupted transfer | „Nie udało się potwierdzić kopii na Dysku. Nagranie jest na urządzeniu”. Available **Ponów**. |
| Recording on Drive / downloaded on this device | „Na Dysku” and **Zachowaj offline**, then „Pobrano offline” and **Usuń pobraną kopię**. The deletion must clearly point to this device. |
| Access loss / no space / file in the trash | Give the specific reason and the adequate action, e.g. **Połącz ponownie** or **Wybierz folder**. If the file is local, show the possibility to play it. |
| Two independent playback positions after offline work | Show the device, the playback time and the save date at both positions. The choice establishes a common resume point. |

## E Ink, accessibility and acceptance

- Use buttons with a label or an unambiguous symbol and an accessible name. The recording activity is described by text and a fixed symbol. On the BOOX update only the counter, e.g. every 5 s, and show the **Stop** state and error messages immediately. Disable pulsing, the animated wave and continuous autoscroll. The slider updates also after a jump from a quote.
- Introduce descriptions for the screen reader, e.g. „Odtwórz fragment od 12 minut i 34 sekund” and „Usuń pobraną kopię z tego urządzenia”. Returning from a dialog restores focus. TalkBack announces the start and stop of the session and errors. A change of seconds should not interrupt reading. Keyboard, touch and stylus can perform the same actions.
- Communicate tab selection through the name, the selected state, bold and underline. Normal text must reach a contrast of at least 4.5:1, large text and significant control outlines 3:1. With a system font at 200%, the title and actions may move to the next line. A wide caption must not cover the playback.
- During final acceptance on both devices, check the Polish labels, the grayscale, portrait and landscape, the first tab and the scrolling of a long TXT/PDF. On the BOOX, perform the passage recording → BOOX Notes → lock → return. On the phone, check the behavior during an orientation change, a raised keyboard when entering a topic and returning from a search result.

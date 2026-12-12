You are a mobile application architect. Do not use tools. Answer with a plan in Polish, max. 1100 words, bullet list.

# Product context
"Szuflada spotkań" — Android (Kotlin, Compose, Room, Media3, minSdk 30, targetSdk 35). Records meetings, sends them to the user's private Google Drive at <library>/<yyyy-MM-dd>/<name>.m4a, receives TXT from the desktop Whisper, shows the transcript, quotes, summary, PDF note. Today: 51 Kotlin files, ~12,500 lines. Runs on the E-ink reader BOOX Note Air5 C (Android 15, stylus) and Motorola.

# New requirement (large feature)
Handwritten notes in the app, close to the original BOOX Notes app:
- "infinite" notebook (canvas larger than the screen, scrolling/zoom),
- multiple pens, thicknesses and colours, eraser (pixel and stroke), layers,
- lasso selection and moving/scaling of fragments,
- inserting text typed from the keyboard,
- handwriting recognition → text, then sending by SMS and e-mail,
- automatic addition of the note to Drive just like the listening file (with the meeting).

# Research facts (29.11.2026)
- BOOX Notes has: pens (including Fountain and Calligraphy from firmware 4.1), erasers (pixel, stroke, lasso, layer), layers, lasso with actions (tag, moving), shapes, templates, image insertion, "Convert to Text", Smart Lasso (AI), tags, page panel, Infinite Notes, Dual Notes (firmware 4.3, dragging lasso between notebooks), Talk Insights (AI from meeting recordings). These are features of a closed system.
- The `.note` BOOX format is closed, but reverse-engineered tools exist (boox-note-parser, OnyxNoteRenderer, booxnotetosvg, boox-notes-sync) — no official API; no guarantee of compatibility between firmware versions.
- Android Ink API (androidx.ink) is stable: 1.0.0 from 18.11.2026, 1.1.0-alpha12; low latency through Jetpack Graphics, stylus support, saving of stroke data, export by rendering on the JVM side.
- ML Kit Digital Ink Recognition: 300+ languages, recognizes strokes (not an image), works offline after downloading the model; Polish support unconfirmed in the documentation that was checked — treat it as a risk.
- Android SMS: SmsManager requires the SEND_SMS permission; Google Play restricts this permission to apps meeting the policy (the app is sideloaded, so technically possible). E-mail: Intent ACTION_SENDTO with mailto:, no permissions.
- Project limitations: no LLM calls and no telemetry in the app, no secrets in the sources, no changes to build.gradle.kts without consent, UI in Polish.

# What I expect
1. Architecture: stroke save format (own JSON/protobuf vs PDF as the source of truth), layer model, canvas coordinates, undo/redo, export to PDF/PNG, data size and performance on E-ink.
2. Editor scope in phases: what is MVP, what can be deferred, what not to build at all (e.g. instead of own OCR — integration with BOOX via sharing).
3. Integration with the meeting: linking the note to the recording, file naming, sending to Drive through the existing pipeline (operation queue, idempotency, versioning).
4. OCR: ML Kit vs BOOX "Convert to Text" vs local model; what about Polish; how to handle an error and editing of the result.
5. SMS and e-mail: permissions, OEM/Play restrictions, send confirmation UX.
6. Work estimate: in person-days for an experienced developer, broken down by phases, and how much that is relative to the current application (12.5 thousand lines). Give a range and assumptions.
7. Risks and places where you propose to consciously not meet the requirement (e.g. "infinity" vs A4 pages) — say it outright, with justification.

Answer without introductions, bullet points, concrete class/file names, no generalities.

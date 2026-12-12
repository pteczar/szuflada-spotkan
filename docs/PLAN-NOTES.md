# Handwritten notes in Szuflada — plan and critique (29.11.2026)

**Assumption (confirmed by the user):** the feature is part of the existing Szuflada application, not a separate app. The same APK, the same library on Drive, the same meetings.

## 1. What BOOX Notes has (research)

From the BOOX help center and firmware pages:
- pens: ballpoint, pencil, marker, brush, and since firmware 4.1 Fountain and Calligraphy (thickness depends on pressure and direction),
- erasers: pixel, after a stroke, lasso, "clear layer", "clear all layers",
- layers, templates, image insertion, shapes, tags, page panel and page manager,
- lasso with actions (move, tag, recalculate), Smart Lasso (AI recognises handwriting and objects),
- "Convert to Text" (handwriting recognition), Create Schedule (selection → calendar event),
- **Infinite Notes** — a notebook on a canvas larger than a page,
- **Dual Notes** (firmware 4.3) — two notebooks side by side, the lasso can be dragged between them,
- **Talk Insights** — AI draws conclusions from meeting recordings (a direct competitor to our feature),
- sharing notes by e-mail and export to PDF/PNG (built into the system).

Conclusion: this is a mature, closed product developed for years. We have no API for it. The `.note` format is closed — only reverse-engineered tools exist (`boox-note-parser`, `OnyxNoteRenderer`, `booxnotetosvg`, `boox-notes-sync`), and they break with firmware changes.

## 2. What is realistically available technically

| Element | Status | Conclusion |
|---|---|---|
| Drawing on the screen | **androidx.ink 1.0.0** (stable, 18.11.2026) + 1.1.0-alpha12; low latency, stylus support, stroke saving | doable, without the Onyx SDK |
| Handwriting OCR | **ML Kit Digital Ink** — 300+ languages; **Polish is supported**: `pl` / `pl-x-gesture` (checked in the base models documentation) | doable offline after downloading the model |
| OCR from an image | ML Kit Text Recognition v2 (Latin) | fallback |
| BOOX `.note` format | no API, only reverse engineering | **we don't touch it** |
| SMS | `SmsManager` + `SEND_SMS`; works with sideloading, Play would reject it | better `ACTION_SENDTO smsto:` with no permissions |
| E-mail | `ACTION_SENDTO mailto:` | no permissions |
| Latency on e-ink | androidx.ink ≠ the native Onyx EPD controller | it will be slower than BOOX Notes |

## 3. Feature plan (variants)

### Variant A — parity with BOOX Notes (everything you listed)
F0 spike (2–3 d) → F1 editor (15–20 d) → F2 layers, lasso, text (12–16 d) → F3 OCR + SMS/e-mail (6–9 d)
+ Room/Drive integration (5–7 d) + e-ink tuning (5–8 d) = **45–63 person-days**, +6.5–9 thousand lines.

### Variant B — meeting notebook (recommended)
The same, but without a "general notebook": the note is always pinned to a meeting, the canvas is a large page (pan/zoom, not infinity), pen + eraser + 2 layers + text + lasso (moving), PDF export, OCR → SMS/e-mail, auto-send to Drive next to the `.m4a`. **25–35 person-days**, +4–6 thousand lines.
A unique advantage that BOOX does not have: a stroke can be tied to the recording time (tap → jump in playback).

### Variant C — annotations on an existing note (cheapest, 80/20)
Import PDF/PNG (we already have the PDF path from BOOX Notes) + drawing on it, OCR, export, sending.
You still create notes in BOOX Notes (the best handwriting quality), and Szuflada accepts them, indexes them and sends them.
**8–12 person-days**, +1.2–2 thousand lines.

## 4. Architecture (common to A and B)

- **Format:** our own `InkDocument` (protobuf + gzip), not PDF as the source of truth: PDF loses layers and undo.
  `InkDocument → InkPage[] → InkLayer[] → InkStroke` (Int16 delta points + pressure + time) and `InkTextBlock`.
  `schemaVersion` + forward migrations; `filesDir/ink/<noteId>.ink`.
- **Coordinates:** world-space in points, `ViewportState(scale, offset)` only in the ViewModel.
- **Performance:** `androidx.ink` for live drawing, finished strokes into a tiled cache (512×512),
  hit-testing through a spatial grid, no Compose animations while drawing, a full refresh after `ACTION_UP`.
- **Undo/redo:** `InkCommandStack` (AddStrokes, EraseStrokes, MoveSelection, ScaleSelection, InsertText, LayerOp),
  limit 50, layer checkpoint every 10 commands.
- **Room:** `HandwrittenNoteEntity(id, meetingId?, filePath, pageCount, driveFileId, localHash, syncedHash, revision, updatedAt)`
  — an additive migration.
- **Drive:** files `<nazwa>.notatka.pdf` and `<nazwa>.notatka.ink` in the day folder next to `.m4a`/`.txt`
  (PDF for reading, `.ink` for further editing), sending through the existing operation pipeline, idempotence by SHA-256
  (`files.update` when `driveFileId`, otherwise `files.create`), a conflict between devices → the file `.konflikt-<device>.pdf`,
  never a silent overwrite.
- **PDF export:** `PdfDocument` drawing **vector paths** (`drawPath`), not bitmaps. This corrects the MoA plan,
  which feared a 35 MB bitmap per A4 page at 300 dpi — with vectors this problem does not exist.
- **OCR:** `InkTextRecognizer` with the implementations `MlKitDigitalInkRecognizer` (default, offline) and
  `ShareToBooxFallback` (PNG → "Convert to Text" in BOOX, the best quality, but it leaves the application).
  Always a correction screen before sending; storing `recognizedText` + the model version.
- **SMS/e-mail:** by default `ACTION_SENDTO` (`smsto:`, `mailto:`) — no permissions, the user confirms
  in the system application. `SmsManager` only as a deliberate option (SEND_SMS, dual-SIM, UCS-2 = 70 characters per part).

## 5. Critique of the MoA plan — point by point

**I accept without reservations:**
- our own binary format instead of PDF as the source of truth,
- the tiled cache and spatial grid instead of redrawing all paths,
- consciously limiting "infinity" to a large page with pan/zoom,
- deferring the pixel eraser (stroke-erase is enough; the pixel one breaks vector export),
- the ban on touching BOOX `.note` and pens with ink physics (Fountain/Calligraphy) in the first version,
- splitting into F0–F3 with a hardware gate at the start.

**I correct — a verified fact:**
- MoA wrote that Polish support in ML Kit is "unconfirmed". **It is confirmed**: the base models table
  contains `Polish, Latin script | pl | pl-x-gesture`. F0 is still needed, but to assess the **quality**
  of recognising Polish characters and handwriting, not the availability of the model.

**I reject / change:**
1. **BOOX as the default OCR path** — it is a UX dead end: you leave the application, come back via the clipboard,
   and on the Motorola that path does not exist at all. ML Kit in the application by default; BOOX only as "better quality on request".
2. **Export through 300 dpi tiles** — unnecessary. PDF accepts vector paths; rasterisation only for PNG thumbnails.
3. **"This is a second product in the same APK"** — I agree with the diagnosis, but not with the conclusion that it has to be built in full.
   Variant B gives 80% of the real value for ~55% of variant A's work. Variant C gives 50% of the value for ~20% of the work.
4. **Missing from the plan:** undo after lasso (undo for transformations), behaviour without a stylus (Motorola — a finger?),
   blocking editing on two devices at once, a space limit for `.ink` in private storage (notes grow),
   and the fact that import from Drive must learn to pair `.notatka.pdf`/`.ink`, because today it knows only audio/TXT/PDF.

**What the plan does not address at all, and should:**
- **The contract blocks changes to `build.gradle.kts`** — without your written consent for `androidx.ink` and `com.google.mlkit`
  not even F1 starts. This is not a formality, it is the first decision.
- **Unique value:** cloning BOOX Notes is a race we will not win (BOOX has years of advantage and a native EPD).
  We win only by combining the note with the recording, the transcript and Drive — which BOOX Notes does not do as well.

## 6. How much work this is — comparison

| Item | Value |
|---|---|
| Current application | 51 files, **12 546 lines** of code + 965 lines of tests |
| Variant A (parity) | +6 500–9 000 lines, **45–63 person-days**, 9–12 calendar weeks |
| Variant B (meeting notebook) | +4 000–6 000 lines, **25–35 person-days**, 5–7 weeks |
| Variant C (annotations) | +1 200–2 000 lines, **8–12 person-days**, 2–3 weeks |

In other words: yes, **variant A is bigger than everything we have done so far** — it is roughly as much
code as the whole of Szuflada, but with higher risk (latency on e-ink, OCR quality, refresh tuning).
Variant B is about half of the current application. Variant C is an addition, not a new product.

## 7. Risks

| Risk | Weight | Mitigation |
|---|---|---|
| androidx.ink latency on Kaleido 3 worse than native | high | F0: measurement on your BOOX before the decision |
| OCR quality of Polish handwriting | high | correction screen always; BOOX fallback; test on your samples |
| Ghosting/show-through during pan and zoom | medium | full refresh after `ACTION_UP`, no animations |
| `.ink` grows and takes up storage | medium | chunking, limits, compression, cleanup after export |
| Edit conflict on two devices | medium | versioning and a conflict file, no silent overwrite |
| Scope creep (we want it like BOOX) | **high** | variants A/B/C and a hard "we don't build it" from section 3 |

## 8. Decisions I need from you

1. **Variant:** A (parity), B (meeting notebook) or C (annotations on PDF/PNG from BOOX)?
2. **Consent for dependencies:** `androidx.ink` and `com.google.mlkit` in `build.gradle.kts` — without that there is no editor or OCR.
3. **Stylus or finger:** are the notes to be editable on the Motorola (finger), or only on the BOOX (stylus)?
4. **Tie to the recording:** do you want a jump from a stroke to the recording time (this is our advantage, +2–3 days)?
5. **Sending:** PDF, `.ink`, or both files to Drive? (Both = +1 day, but the note is editable from the second device.)

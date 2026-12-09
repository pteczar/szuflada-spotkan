# Odręczne notatki w Szufladzie — plan i krytyka (29.11.2026)

**Założenie (potwierdzone przez użytkownika):** funkcja jest częścią istniejącej aplikacji Szuflada,
nie osobną apką. Ten sam APK, ta sama biblioteka na Dysku, te same spotkania.

## 1. Co ma BOOX Notes (research)

Z help center BOOX i stron firmware:
- pióra: długopis, ołówek, marker, brush, a od firmware 4.1 Fountain i Calligraphy (grubość zależy od nacisku i kierunku),
- gumki: pikselowa, po pociągnięciu (stroke), lasso, „wyczyść warstwę”, „wyczyść wszystkie warstwy”,
- warstwy, szablony, wstawianie obrazów, kształty, tagi, panel stron i menedżer stron,
- lasso z akcjami (przesuwanie, tag, przeliczanie), Smart Lasso (AI rozpoznaje charakter pisma i obiekty),
- „Convert to Text” (rozpoznawanie pisma), Create Schedule (zaznaczenie → wydarzenie w kalendarzu),
- **Infinite Notes** — notatnik na canvanie większym niż strona,
- **Dual Notes** (firmware 4.3) — dwa notatniki obok siebie, lasso można przeciągać między nimi,
- **Talk Insights** — AI wyciąga wnioski z nagrań spotkań (bezpośredni konkurent naszej funkcji),
- udostępnianie notatek mailem i eksport do PDF/PNG (wbudowane w system).

Wniosek: to dojrzały, zamknięty produkt rozwijany od lat. Nie mamy do niego API. Format `.note` jest
zamknięty — istnieją tylko narzędzia reverse-engineered (`boox-note-parser`, `OnyxNoteRenderer`,
`booxnotetosvg`, `boox-notes-sync`), które łamią się przy zmianach firmware.

## 2. Co jest realnie dostępne technicznie

| Element | Stan | Wniosek |
|---|---|---|
| Rysowanie po ekranie | **androidx.ink 1.0.0** (stabilne, 18.11.2026) + 1.1.0-alpha12; niskie opóźnienie, obsługa rysika, zapis pociągnięć | da się, bez SDK Onyxa |
| OCR pisma | **ML Kit Digital Ink** — 300+ języków; **polski jest wspierany**: `pl` / `pl-x-gesture` (sprawdzone w dokumentacji base models) | da się offline po pobraniu modelu |
| OCR z obrazu | ML Kit Text Recognition v2 (Latin) | fallback |
| Format BOOX `.note` | brak API, tylko reverse engineering | **nie dotykamy** |
| SMS | `SmsManager` + `SEND_SMS`; przy sideloadzie działa, Play by odrzucił | lepiej `ACTION_SENDTO smsto:` bez uprawnień |
| E-mail | `ACTION_SENDTO mailto:` | bez uprawnień |
| Latencja na E-ink | androidx.ink ≠ natywny kontroler EPD Onyxa | będzie wolniejsze niż BOOX Notes |

## 3. Plan funkcji (warianty)

### Wariant A — parity z BOOX Notes (wszystko, co wymieniłeś)
F0 spike (2–3 d) → F1 edytor (15–20 d) → F2 warstwy, lasso, tekst (12–16 d) → F3 OCR + SMS/e-mail (6–9 d)
+ integracja Room/Drive (5–7 d) + strojenie E-ink (5–8 d) = **45–63 osobodni**, +6,5–9 tys. linii.

### Wariant B — notatnik spotkaniowy (rekomendowany)
To samo, ale bez „ogólnego notatnika”: notatka jest zawsze przypięta do spotkania, canvas to duża strona
(pan/zoom, nie nieskończoność), pióro + gumka + 2 warstwy + tekst + lasso (przesuwanie), eksport PDF,
OCR → SMS/e-mail, auto-wysyłka na Drive obok `.m4a`. **25–35 osobodni**, +4–6 tys. linii.
Unikalna przewaga, której BOOX nie ma: pociągnięcie można powiązać z czasem nagrania (dotknięcie →
skok w odtwarzaniu).

### Wariant C — adnotacje na istniejącej notatce (najtańszy, 80/20)
Import PDF/PNG (już mamy ścieżkę PDF z BOOX Notes) + rysowanie po nim, OCR, eksport, wysyłka.
Dalej notatki tworzysz w BOOX Notes (najlepsza jakość pisma), a Szuflada je przyjmuje, indeksuje i wysyła.
**8–12 osobodni**, +1,2–2 tys. linii.

## 4. Architektura (wspólna dla A i B)

- **Format:** własny `InkDocument` (protobuf + gzip), nie PDF jako źródło prawdy: PDF gubi warstwy i undo.
  `InkDocument → InkPage[] → InkLayer[] → InkStroke` (punkty delta Int16 + nacisk + czas) oraz `InkTextBlock`.
  `schemaVersion` + migracje forward; `filesDir/ink/<noteId>.ink`.
- **Współrzędne:** world-space w punktach, `ViewportState(scale, offset)` tylko w ViewModelu.
- **Wydajność:** `androidx.ink` do rysowania na żywo, gotowe pociągnięcia do kafelkowego cache (512×512),
  hit-testing przez siatkę przestrzenną, brak animacji Compose podczas rysowania, pełne odświeżenie po `ACTION_UP`.
- **Undo/redo:** `InkCommandStack` (AddStrokes, EraseStrokes, MoveSelection, ScaleSelection, InsertText, LayerOp),
  limit 50, checkpoint warstwy co 10 komend.
- **Room:** `HandwrittenNoteEntity(id, meetingId?, filePath, pageCount, driveFileId, localHash, syncedHash, revision, updatedAt)`
  — migracja addytywna.
- **Drive:** pliki `<nazwa>.notatka.pdf` i `<nazwa>.notatka.ink` w folderze dnia obok `.m4a`/`.txt`
  (PDF do czytania, `.ink` do dalszej edycji), wysyłka istniejącym potokiem operacji, idempotencja po SHA-256
  (`files.update` gdy `driveFileId`, inaczej `files.create`), konflikt między urządzeniami → plik `.konflikt-<device>.pdf`,
  nigdy ciche nadpisanie.
- **Eksport PDF:** `PdfDocument` rysujący **ścieżki wektorowe** (`drawPath`), nie bitmapy. To koryguje plan MoA,
  który bał się 35 MB bitmapy na stronę A4@300dpi — przy wektorach ten problem nie istnieje.
- **OCR:** `InkTextRecognizer` z implementacjami `MlKitDigitalInkRecognizer` (domyślnie, offline) i
  `ShareToBooxFallback` (PNG → „Convert to Text” w BOOX, jakość najlepsza, ale wyjście z aplikacji).
  Zawsze ekran korekty przed wysłaniem; zapis `recognizedText` + wersji modelu.
- **SMS/e-mail:** domyślnie `ACTION_SENDTO` (`smsto:`, `mailto:`) — bez uprawnień, użytkownik potwierdza
  w systemowej aplikacji. `SmsManager` tylko jako świadoma opcja (SEND_SMS, dual-SIM, UCS-2 = 70 znaków na część).

## 5. Krytyka planu MoA — punkt po punkcie

**Przyjmuję bez zastrzeżeń:**
- własny format binarny zamiast PDF jako źródła prawdy,
- kafelkowy cache i siatka przestrzenna zamiast przerysowywania wszystkich ścieżek,
- świadome ograniczenie „nieskończoności” do dużej strony z pan/zoom,
- odłożenie gumki pikselowej (stroke-erase wystarcza; pikselowa psuje eksport wektorowy),
- zakaz dotykania `.note` BOOX i piór z fizyką atramentu (Fountain/Calligraphy) w pierwszej wersji,
- rozbicie na F0–F3 z bramką sprzętową na początku.

**Koryguję — fakt sprawdzony:**
- MoA napisało, że wsparcie polskiego w ML Kit jest „niepotwierdzone”. **Jest potwierdzone**: w tabeli base models
  występuje `Polish, Latin script | pl | pl-x-gesture`. F0 nadal potrzebne, ale po to, by ocenić **jakość**
  rozpoznawania polskich znaków i pisma odręcznego, a nie dostępność modelu.

**Odrzucam / zmieniam:**
1. **BOOX jako domyślna ścieżka OCR** — to UX-owy ślepy zaułek: wychodzisz z aplikacji, wracasz schowkiem,
   a na Motoroli tej ścieżki nie ma wcale. Domyślnie ML Kit w aplikacji; BOOX tylko jako „lepsza jakość na żądanie”.
2. **Eksport przez kafelki 300 dpi** — niepotrzebne. PDF przyjmuje ścieżki wektorowe; rasteryzacja tylko do PNG-miniatur.
3. **„To drugi produkt w tym samym APK”** — zgadzam się z diagnozą, ale nie z wnioskiem, że trzeba go robić w całości.
   Wariant B daje 80% realnej wartości za ~55% pracy wariantu A. Wariant C daje 50% wartości za ~20% pracy.
4. **Brak w planie:** cofania po lasso (undo dla transformacji), zachowania przy braku rysika (Motorola — palec?),
   blokady edycji dwóch urządzeń jednocześnie, limitu miejsca na `.ink` w prywatnej pamięci (notatki rosną),
   oraz tego, że import z Dysku musi nauczyć się parować `.notatka.pdf`/`.ink`, bo dziś zna tylko audio/TXT/PDF.

**Czego plan w ogóle nie adresuje, a powinien:**
- **Kontrakt blokuje zmiany `build.gradle.kts`** — bez Twojej pisemnej zgody na `androidx.ink` i `com.google.mlkit`
  nie startuje nawet F1. To nie formalność, to pierwsza decyzja.
- **Wartość unikalna:** klonowanie BOOX Notes to wyścig, którego nie wygramy (BOOX ma lata przewagi i natywny EPD).
  Wygrywamy tylko połączeniem notatki z nagraniem, transkryptem i Dyskiem — czego BOOX Notes nie robi tak dobrze.

## 6. Ile to jest pracy — porównanie

| Pozycja | Wartość |
|---|---|
| Obecna aplikacja | 51 plików, **12 546 linii** kodu + 965 linii testów |
| Wariant A (parity) | +6 500–9 000 linii, **45–63 osobodni**, 9–12 tygodni kalendarzowo |
| Wariant B (spotkaniowy) | +4 000–6 000 linii, **25–35 osobodni**, 5–7 tygodni |
| Wariant C (adnotacje) | +1 200–2 000 linii, **8–12 osobodni**, 2–3 tygodnie |

Czyli: tak, **wariant A jest większy niż wszystko, co zrobiliśmy do tej pory** — to mniej więcej tyle samo
kodu co cała Szuflada, ale z wyższym ryzykiem (latencja na E-ink, jakość OCR, strojenie odświeżania).
Wariant B to około połowy obecnej aplikacji. Wariant C to dodatek, nie nowy produkt.

## 7. Ryzyka

| Ryzyko | Waga | Mitygacja |
|---|---|---|
| Latencja androidx.ink na Kaleido 3 gorsza niż natywna | wysoka | F0: pomiar na Twoim BOOX-ie przed decyzją |
| Jakość OCR polskiego pisma odręcznego | wysoka | ekran korekty zawsze; fallback BOOX; test na Twoich próbkach |
| Ghosting/prześwity przy pan i zoom | średnia | pełne odświeżenie po `ACTION_UP`, brak animacji |
| `.ink` rośnie i zajmuje pamięć | średnia | chunkowanie, limity, kompresja, czyszczenie po eksporcie |
| Konflikt edycji na dwóch urządzeniach | średnia | wersjonowanie i plik konfliktu, bez cichego nadpisania |
| Scope creep (chcemy jak BOOX) | **wysoka** | warianty A/B/C i twarde „nie budujemy” z sekcji 3 |

## 8. Decyzje, których potrzebuję od Ciebie

1. **Wariant:** A (parity), B (notatnik spotkaniowy) czy C (adnotacje na PDF/PNG z BOOX-a)?
2. **Zgoda na zależności:** `androidx.ink` i `com.google.mlkit` w `build.gradle.kts` — bez tego nie ma edytora ani OCR-a.
3. **Rysik czy palec:** czy notatki mają być edytowalne na Motoroli (palec), czy tylko na BOOX-ie (rysik)?
4. **Powiązanie z nagraniem:** czy chcesz skok z pociągnięcia do czasu nagrania (to nasza przewaga, +2–3 dni)?
5. **Wysyłka:** PDF, `.ink`, czy oba pliki na Drive? (Oba = +1 dzień, ale notatka edytowalna z drugiego urządzenia.)

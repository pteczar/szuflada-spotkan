Jesteś architektem aplikacji mobilnych. Nie używaj narzędzi. Odpowiedz planem po polsku, maks. 1100 słów, lista punktów.

# Kontekst produktu
"Szuflada spotkań" — Android (Kotlin, Compose, Room, Media3, minSdk 30, targetSdk 35). Nagrywa spotkania, wysyła na prywatny Google Drive użytkownika do <biblioteka>/<yyyy-MM-dd>/<nazwa>.m4a, odbiera TXT z desktopowego Whispera, pokazuje transkrypt, cytaty, podsumowanie, PDF notatki. Dziś: 51 plików Kotlin, ~12 500 linii. Działa na czytniku E-ink BOOX Note Air5 C (Android 15, rysik) i Motorocli.

# Nowe wymaganie (duża funkcja)
Odręczne notatki w aplikacji, zbliżone do oryginalnej aplikacji BOOX Notes:
- notatnik "nieskończony" (canvas większy niż ekran, przewijanie/zoom),
- wiele piór, grubości i kolorów, gumka (pikselowa i po pociągnięciu), warstwy,
- zaznaczanie lasso i przenoszenie/skalowanie fragmentów,
- wstawianie tekstu pisanego z klawiatury,
- rozpoznawanie pisma → tekst, a potem wysyłka SMS-em i mailem,
- automatyczne dodanie notatki do Drive tak jak plik odsłuchowy (przy spotkaniu).

# Fakty z researchu (29.11.2026)
- BOOX Notes ma: pióra (w tym Fountain i Calligraphy od firmware 4.1), gumki (pikselowa, po pociągnięciu, lasso, warstwa), warstwy, lasso z akcjami (tag, przesuwanie), kształty, szablony, wstawianie obrazów, "Convert to Text", Smart Lasso (AI), tagi, panel stron, Infinite Notes, Dual Notes (firmware 4.3, przeciąganie lasso między notatnikami), Talk Insights (AI z nagrań spotkań). To funkcje zamkniętego systemu.
- Format `.note` BOOX jest zamknięty, ale istnieją reverse-engineered narzędzia (boox-note-parser, OnyxNoteRenderer, booxnotetosvg, boox-notes-sync) — brak oficjalnego API; brak gwarancji zgodności między wersjami firmware.
- Android Ink API (androidx.ink) jest stabilne: 1.0.0 z 18.11.2026, 1.1.0-alpha12; niskie opóźnienie przez Jetpack Graphics, wsparcie rysika, zapis danych pociągnięć, eksport przez renderowanie po stronie JVM.
- ML Kit Digital Ink Recognition: 300+ języków, rozpoznaje pociągnięcia (nie obraz), działa offline po pobraniu modelu; wsparcie polskiego niepotwierdzone w dokumentacji, którą sprawdzono — traktuj jako ryzyko.
- Android SMS: SmsManager wymaga uprawnienia SEND_SMS; Google Play ogranicza to uprawnienie do aplikacji spełniających politykę (aplikacja jest sideloadowana, więc technicznie możliwe). E-mail: Intent ACTION_SENDTO z mailto:, bez uprawnień.
- Ograniczenia projektu: zakaz wywołań LLM i telemetrii w aplikacji, brak sekretów w źródłach, brak zmian build.gradle.kts bez zgody, UI po polsku.

# Czego oczekuję
1. Architektura: format zapisu pociągnięć (własny JSON/protobuf vs PDF jako źródło prawdy), model warstw, współrzędne canvasa, undo/redo, eksport do PDF/PNG, rozmiar danych i wydajność na E-ink.
2. Zakres edytora w fazach: co jest MVP, co można odłożyć, czego nie budować wcale (np. zamiast własnego OCR — integracja z BOOX przez udostępnianie).
3. Integracja ze spotkaniem: powiązanie notatki z nagraniem, nazewnictwo plików, wysyłka na Drive przez istniejący potok (kolejka operacji, idempotencja, wersjonowanie).
4. OCR: ML Kit vs BOOX "Convert to Text" vs model lokalny; co z polskim; jak obsłużyć błąd i edycję wyniku.
5. SMS i e-mail: uprawnienia, ograniczenia OEM/Play, UX potwierdzenia wysyłki.
6. Szacunek pracy: w osobodniach dla doświadczonego dewelopera, z rozbiciem na fazy, oraz ile to jest względem obecnej aplikacji (12,5 tys. linii). Podaj przedział i założenia.
7. Ryzyka i miejsca, gdzie proponujesz świadomie nie spełnić wymagania (np. "infinity" vs strony A4) — powiedz wprost, z uzasadnieniem.

Odpowiedź bez wstępów, punkty, konkretne nazwy klas/plików, bez ogólników.

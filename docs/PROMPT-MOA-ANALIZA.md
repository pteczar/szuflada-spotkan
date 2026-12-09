# Prompt do analizy wieloagentowej (MOA) — Szuflada spotkań

## Rola
Jesteś zespołem trzech analityków: (A) Android/OAuth i Compose, (B) Google Drive API i synchronizacja, (C) QA E2E na urządzeniach E-ink. Odpowiadaj po polsku, konkretnie, bez ogólników. Każdą rekomendację uzasadnij mechanizmem, nie opinią.

## Kontekst produktu
Aplikacja **Szuflada spotkań** (`pl.teczar.szuflada`), Android, minSdk 30, targetSdk 35, Kotlin 2.1, Compose, Room, WorkManager, Media3. Nagrywa spotkania, wysyła audio na Dysk Google użytkownika, odbiera transkrypty TXT z desktopowego Whispera, buduje deterministyczne cytaty i podsumowanie (bez LLM, bez telemetrii), generuje notatkę PDF.
Wymagania: F01–F13, scenariusze odbioru A01–A16. Termin użycia: 4 grudnia 2026.
Ograniczenia: zakaz wywołań LLM w aplikacji, zakaz wysyłania treści gdziekolwiek poza Dysk użytkownika, zakaz sekretów w źródłach, komentarze i UI po polsku.

## Środowisko i stan (29.11.2026, wieczór)
- Wydanie 1.0.8 (versionCode 9), APK podpisana kluczem release.
- Urządzenia: BOOX NoteAir5C (Android 15, E-ink, `e5775c75`, na nim 1.0.8) i Motorola moto g200 5G (Android 12, `ZY22FD4CSR`, na niej 1.0.7, urządzenie chwilowo odpięte).
- BOOX: ONYX EAC z `fullPMAccess=true`, `fullPMAccessTimeout=-1`, `supportAutoFreeze=false`; appops `RUN_ANY_IN_BACKGROUND`, `WAKE_LOCK`, `START_FOREGROUND` = allow; `deviceidle whitelist`; `stay_on_while_plugged_in=7`. Po każdej instalacji ONYX potrafi wyłączyć pakiet — wymaga `pm enable`.
- OAuth: klient typu Android (`425060575936-316l...`) w projekcie Google Cloud, włączony „Custom URI scheme"; projekt w trybie „Testing" (refresh token wygasa po 7 dniach — świadoma decyzja).
- Nagrywanie: AAC-LC 48 kHz mono 64 kb/s, dziennik ramek z fsync co 2 s, mux do `.m4a` po Stop z weryfikacją `ftyp`.

## Co jest potwierdzone na sprzęcie
1. Nagranie 3:44 na BOOX przy zgaszonym ekranie: proces przeżył, powiadomienie zostało, plik zapisany, brak `WakeLock ... is forbidden`.
2. Drugie nagranie z rzędu otwiera właściwą kartę i pokazuje właściwą nazwę pliku (wcześniej otwierało poprzednie spotkanie).
3. Trzy spotkania zachowane przez trzy aktualizacje APK (`install -r`).
4. Logowanie Google na BOOX: `wymiana kodu: ok, refresh=true, ttl=3599s`, ekran pokazuje `p.teczar@gmail.com · Połączono`.

## Błędy naprawione dziś (dla kontekstu, nie do ponownego zgłaszania)
- Filtr intentu wymagał ścieżki `/oauth2redirect`; przeglądarki normalizują adres do `scheme://oauth2redirect` → filtr zwężony do schematu.
- `onActivityResult` z `RESULT_CANCELED` kasował `state`/`verifier` 7 ms przed przekierowaniem → karencja 60 s z kontrolą `state`.
- `SettingsViewModel.refreshLater()` odświeżał stan raz po 1,5 s → widok zbiera `drive.authState` na bieżąco.

## Co zostało
1. BOOX: wybór folderu biblioteki (własny wybór folderów przez Drive API, nie Google Picker).
2. Motorola: aktualizacja do 1.0.8, logowanie na to samo konto, ten sam folder.
3. E2E: nagranie → wysyłka → widoczność na drugim urządzeniu; transkrypcja Whisperem; cytaty; PDF.
4. Przejście A01–A16, uzupełnienie raportu odbioru i rejestru usterek.

## Pytania do analizy (odpowiedz punktowo)
1. **Trwałość rozwiązania OAuth.** Czy karencja 60 s jest wystarczająca i bezpieczna? Co się dzieje, jeśli przekierowanie przyjdzie po 61 s albo użytkownik wróci bez zgody? Czy lepiej całkowicie zrezygnować z `startActivityForResult` na rzecz Custom Tabs + wyłącznie `onNewIntent`? Wskaż konkretną zmianę w kodzie i ryzyko regresji.
2. **Dwa urządzenia, jeden folder.** Jakie kolizje powstaną przy dwóch nagraniach o tej samej minucie, przy ponownym wysłaniu tego samego pliku i przy konflikcie nazw TXT? Jak wykrywać rozjazd bibliotek bez pełnego skanowania Dysku przy każdym otwarciu? Podaj regułę identyfikacji i kolejność weryfikacji.
3. **Najkrótsza ścieżka do odbioru w 3 dni (30.11–2.12, zapas do 4.12).** Ułóż plan dnia z podziałem: co zautomatyzować przez `adb` (tapy po współrzędnych, `uiautomator`), a co wymaga kliknięć użytkownika. Uwzględnij, że urządzenia mogą być podłączone tylko przez część czasu.
4. **Kolejność A01–A16 minimalizująca liczbę przełączeń urządzeń** i liczbę zgód Google. Wskaż scenariusze, które można wykonać równolegle.
5. **Ryzyka ONYX/E-ink, których jeszcze nie sprawdziliśmy.** Co może pęknąć przy 30- i 90-minutowym nagraniu, przy odtwarzaniu i przewijaniu PDF, przy imporcie dużego TXT? Jakie progi pamięci przyjąć i jak je zweryfikować na tym sprzęcie?
6. **Dowody do raportu odbioru.** Jaka minimalna lista artefaktów (logi, zrzuty, sumy kontrolne, listing Dysku) jest wiarygodna dla każdego ze scenariuszy? Wskaż, czego nie da się podrobić.
7. **Ryzyko 7-dniowego tokena.** Czy przy dacie użycia 4.12.2026 lepiej włączyć „Publish app" przed testami, czy zaakceptować ponowne logowanie? Podaj skutki uboczne publikacji dla prywatnego projektu z zakresem `drive`.

## Format odpowiedzi
1) Ryzyka krytyczne (max 5, każde z mechanizmem i sposobem weryfikacji).
2) Konkretne poprawki kodu (plik, funkcja, co zmienić, czego nie ruszać).
3) Plan 3 dni w tabeli: dzień, urządzenie, krok, dowód.
4) Lista kontrolna dowodów dla A01–A16.

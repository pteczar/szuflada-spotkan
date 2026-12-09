# Przypadki testowe — Szuflada spotkań

Dokument roboczy kampanii końcowej. Każdy przypadek ma ID, powiązanie z wymaganiem
(F01–F13) i scenariuszem odbioru (A01–A16 z `ODBIOR-E2E.md`), krok, oczekiwany wynik
i miejsce na dowód. Wynik wpisujemy dopiero w kampanii końcowej — wcześniej nie
uruchamiamy testów ani instalacji (AGENTS.md, ODBIOR-E2E.md).

## 1. Testy automatyczne (JVM, `./gradlew testReleaseUnitTest`)

| ID | Zakres | Oczekiwanie |
|---|---|---|
| U01 | Parser: `[HH:MM:SS.mmm]` | Czas w ms, tekst bez znacznika, kolejność zachowana |
| U02 | Parser: `[start --> koniec]` | startMs i endMs z zakresu |
| U03 | Parser: `[MM:SS]`, `[HH:MM:SS]` | Poprawne ms, brak wyjątków |
| U04 | Parser: BOM + CRLF | Brak artefaktów w tekście |
| U05 | Parser: znacznik błędny / poza audio | `startMs = null`, tekst zachowany |
| U06 | Nazwy: temat z polskimi znakami i spacją | Baza bez zmian, separator „ — ” |
| U07 | Nazwy: północ | Data końca w nazwie |
| U08 | Nazwy: znaki `\ / : * ? " < > |` | Zastąpione `-`, brak końcowej kropki |
| U09 | Nazwy: kolizja | `_ss`, potem `_2`, bez nadpisania |
| U10 | Cytaty: 3–5, chronologicznie, bez duplikatów | Spełnione dla TXT długiego |
| U11 | Cytaty: krótki TXT | Mniej cytatów, minimum 1 |
| U12 | Cytaty: znacznik poza audio | Cytat bez akcji skoku |
| U13 | Wyszukiwanie: „zrodlo” ↔ „źródło” | Trafienie |
| U14 | Zakres dat włącznie | Brzegi zakresu trafiają |
| U15 | Autołączenie: identyczna baza, inne rozszerzenie | Para jednoznaczna |
| U16 | Autołączenie: dwie pary/duplikat | Brak automatycznego wyboru |
| U17 | Podsumowanie: nazwa i treść | `<baza>.podsumowanie.md`, temat, daty, cytaty |
| U18 | Migracja Room 1 → 1 (baza z danymi) | Brak utraty danych |

## 2. Testy urządzeniowe (kampania końcowa, oba egzemplarze)

| ID | F | Krok | Oczekiwany wynik |
|---|---|---|---|
| D01 | F01 | Odmów mikrofonu, potem przyznaj | Czytelny powód, powrót do ustawień, nagranie działa po zgodzie |
| D02 | F01 | Nagraj bez konta i sieci | Plik lokalny, kolejka „oczekuje na wysłanie” |
| D03 | F02 | Nagraj 5 min, przejdź do Notes, zgaś ekran, wróć | Ta sama sesja, licznik, Stop w aplikacji i powiadomieniu |
| D04 | F02 | Dotknij Nagraj dwukrotnie | Jedno nagranie, brak drugiej sesji |
| D05 | F02 | Zajmij mikrofon inną aplikacją | Stan błędu, brak cichego nagrania |
| D06 | F03 | Stop, zamknij pytanie o temat | Pytanie wraca przy powrocie, zapis i wysyłka trwają |
| D07 | F03 | Stop z powiadomienia + Dodaj temat | Pytanie widoczne po powrocie |
| D08 | F04 | Dwa nagrania tego samego dnia, podobne tematy | Dwie pozycje, unikalne nazwy, jeden folder daty |
| D09 | F04 | Temat z `\ / : * ? " < > |` | Nazwy bezpieczne dla Windows/macOS |
| D10 | F05 | Stop bez sieci, restart, połączenie | Jedno wysłanie, jedno ID, weryfikacja SHA-256 |
| D11 | F05 | Przerwij wysyłkę w połowie | Wznowienie od offsetu, brak duplikatu |
| D12 | F06 | Odsłuch z Dysku, przewiń, cofnij | Pozycja zgodna, zapis po pauzie |
| D13 | F06 | Wznów na drugim urządzeniu po synchronizacji | Różnica ≤ 2 s |
| D14 | F07 | Transkrypcja M4A lokalnym Whisperem | TXT UTF-8, `[HH:MM:SS.mmm]`, ta sama baza |
| D15 | F07 | Przerwij eksport w połowie | Brak częściowego TXT, poprzedni wynik zachowany |
| D16 | F08 | Dodaj TXT z komputera o identycznej nazwie | Autołączenie bez dialogu |
| D17 | F08 | Dodaj TXT o innej nazwie | Sugestia z powodem, Połącz/Pomiń |
| D18 | F09 | Wskaż TXT z innego folderu, Przenieś i połącz | To samo ID, nowy rodzic, jedna kopia |
| D19 | F10 | Udostępnij PDF z BOOX Notes | PDF w karcie, strony czytelne |
| D20 | F10 | PDF z nazwą obok audio | Propozycja tematu, Pomiń zapamiętane |
| D21 | F11 | Otwórz kartę bez TXT / z pustym TXT | Osobne komunikaty, akcje Dodaj transkrypt/PDF |
| D22 | F11 | Karta z TXT | 3–5 cytatów, kliknięcie czasu gra fragment |
| D23 | F11 | Zmiana tematu | Jedna aktualizacja `.podsumowanie.md`, nazwy spójne |
| D24 | F12 | Szukaj „zrodlo”, potem po dacie | Trafienie otwiera segment, filtr daty działa |
| D25 | F13 | Zmiana nazwy pliku na Dysku z komputera | Odświeżenie pokazuje zmianę, brak duplikatu |
| D26 | F13 | Konflikt tematu na dwóch urządzeniach | Wybór użytkownika, obie propozycje zachowane |
| D27 | F13 | Usuń plik na Dysku | Stan „brak na Dysku”, odzyskanie z kopii |
| D28 | F05 | Zachowaj offline w trakcie wysyłki | Kopia przypięta, odtwarzanie offline po restarcie |
| D29 | F05 | Usuń pobraną kopię na telefonie | Plik zostaje na Dysku i na tablecie |
| D30 | F02 | 90 min równolegle na obu urządzeniach | Wszystkie wypowiedzi kontrolne słyszalne, różnica długości ≤ 2 s |

## 3. Testy komputerowe (Windows wykonany; macOS przygotowany)

| ID | System | Krok | Oczekiwany wynik |
|---|---|---|---|
| W01 | Windows | „Transkrybuj nagranie” z Eksploratora na M4A z Dysku | TXT obok M4A, poprawne czasy |
| W02 | Windows | Ścieżka z `—`, polskimi znakami i spacjami | Działa bez modyfikacji ścieżki |
| W03 | Windows | Plik będący placeholderem Drive | Czytelny komunikat, brak TXT |
| M01 | macOS | „Transkrybuj nagranie” z Findera (Quick Action) | TXT obok M4A |
| M02 | macOS | Brak modelu | Czytelny komunikat, brak TXT |

## 4. Dowody

Dla każdego przypadku zapisujemy: wersję APK (`versionCode`/`versionName`), model
i system urządzenia, znacznik czasu, wynik (zaliczony/niezaliczony/zablokowany/
niewykonany), obserwację i dowód (zrzut, log, suma, opis odsłuchu). Bez treści
prywatnych spotkań, tokenów i identyfikatorów kont.

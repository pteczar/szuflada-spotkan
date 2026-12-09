# Szuflada spotkań

Prywatna aplikacja Android do nagrywania spotkań, prowadzenia transkryptu i notatek
oraz odsłuchu konkretnych wypowiedzi. Nagrania i dokumenty zostają na Dysku Google
użytkownika; transkrypcja działa lokalnie na komputerze (Whisper). Aplikacja nie
korzysta z modeli językowych — cytaty wybiera deterministycznie z tekstu.

## Struktura

```
app/                       aplikacja Android (Kotlin, Compose, Room, Media3)
  src/main/java/pl/teczar/szuflada/
    data/                  model danych, DAO, repozytoria, indeks transkryptu
    rec/                   nagrywanie: AudioRecord + MediaCodec + dziennik ramek
    drive/                 OAuth PKCE, klient Drive, kolejka wysyłki, skan biblioteki
    text/                  parser TXT, nazwy plików, cytaty, wyszukiwanie, podsumowanie
    playback/              odtwarzacz Media3
    ui/                    ekrany Compose (szuflada, karta spotkania, ustawienia)
  src/test/                testy JVM (98 przypadków)
desktop/                   „Transkrybuj nagranie” dla Windows i macOS + Whisper
docs/                      kontrakt, plan, przypadki testowe, runbook kampanii
testdata/                  neutralne próbki tekstów i audio do testów
wydanie/                   APK, suma SHA-256, instrukcja, raport, rejestr usterek
```

## Budowa

Wymagania: JDK 17/21, Android SDK `platforms;android-36`, Gradle przez wrapper.
Konfiguracja podpisu i OAuth: patrz `docs/BUILD.md`.

```bash
./gradlew assembleDebug          # wariant diagnostyczny
./gradlew assembleRelease        # wariant wydaniowy (podpisany, gdy klucz jest skonfigurowany)
./gradlew testReleaseUnitTest    # testy JVM
```

## Zasady

- Nagrywanie wyłącznie po jawnym **Nagraj** i zgodzie na mikrofon.
- Brak telemetrii treści, brak zdalnych podsumowań, brak wysyłania spotkań poza Dysk.
- Klucz podpisujący i tokeny trzymane poza repozytorium.
- Operacje zdalne idempotentne po stałym `fileId`; weryfikacja SHA-256 przed
  zwolnieniem lokalnej kopii.

## Dokumentacja

- `docs/BRIEF.md` — wymagania F01–F13 (źródło: folder zlecenia)
- `docs/CONTRACT.md` — kontrakt implementacyjny modułów
- `docs/BUILD.md` — budowa, podpis, aktualizacja
- `docs/PRZYPADKI-TESTOWE.md` — testy jednostkowe i urządzeniowe
- `docs/KAMPANIA-URZADZENIA.md` — przebieg odbioru na sprzęcie
- `wydanie/OBSLUGA.md` — instrukcja dla użytkownika
- `desktop/README.md` — instalacja transkrypcji na komputerze

# Szuflada spotkań

Aplikacja na Androida do nagrywania i porządkowania wewnętrznych spotkań. Nagrywasz telefonem
albo tabletem, pliki trafiają na Twojego Dysku Google, a transkrypt robi osobny program na
komputerze. Aplikacja nie wysyła treści spotkań nigdzie poza Dysk użytkownika i nie woła żadnego
modelu językowego: streszczenie i cytaty liczy deterministycznie z transkryptu.

To nie jest produkt dla zespołów ani usługa w chmurze. Jedna osoba, dwa urządzenia (telefon
i tablet e-ink), jeden Dysk.

## Stan na 12 grudnia 2026

Wersja 1.9.7 (202). Testy jednostkowe 224/224. Odbiór A01–A16 zaliczony na Motoroli moto g200 5G
i BOOX Note Air5 C. Podpisany APK leży w `wydanie/` (poza gitem, buduje się lokalnie).

Zrobione: nagrywanie i wznawianie, wysyłka na Dysk z weryfikacją SHA-256, zwalnianie kopii
lokalnej po wysyłce, odtwarzanie z urządzenia i z Dysku, transkrypty wciągane z Dysku, notatka
PDF, foldery, tryb ciemny, własne ikony, ekran „Usunięte z urządzenia”, ukrywanie wpisów, które
zniknęły z obu miejsc.

Nie zrobione i wiemy o tym: OAuth w trybie Testing (obce konta dostają `403`), minifikacja R8
wyłączona, brak wersji macOS, cztery ikony z Material pozostały w kodzie.

## Jak to działa

1. Nagrywasz spotkanie. Plik `.m4a` powstaje lokalnie i od razu leci na Dysk, do folderu dnia.
2. Po udanej wysyłce aplikacja zwalnia kopię lokalną, żeby nie trzymać dwóch.
3. Na komputerze watcher (`desktop/watch_transcribe.py`) zauważa nowy plik i robi transkrypt
   lokalnie, modelem Whispera. Wynik to `.txt` obok nagrania.
4. Aplikacja przy odświeżeniu wciąga transkrypt z Dysku, dopasowuje po nazwie bazowej i pozwala
   zrobić podsumowanie oraz notatkę PDF.

## Szybki start

```bash
export JAVA_HOME="/c/Program Files/Android/Android Studio/jbr"
./gradlew :app:testReleaseUnitTest :app:assembleRelease
adb -s <serial> install -r app/build/outputs/apk/release/app-release.apk
```

Szczegóły środowiska, podpisywania i instalacji na tablecie: `docs/ROZWOJ.md`.

## Struktura repo

| Katalog | Co tam jest |
|---|---|
| `app/src/main/java/pl/teczar/szuflada/` | kod aplikacji: `data/`, `drive/`, `playback/`, `ui/` |
| `app/src/test/` | testy jednostkowe reguł (nazwy, duplikaty, synchronizacja, seek) |
| `desktop/` | transkrypcja na komputerze: skrypt Whispera i watcher |
| `docs/` | wymagania, decyzje, audyty UX, opis wydania |
| `wydanie/` | zbudowany APK i karta wydania (APK poza gitem) |

## Dokumentacja

| Plik | O czym |
|---|---|
| `docs/ARCHITEKTURA.md` | warstwy, model danych, przepływy: nagranie, wysyłka, import, odtwarzanie |
| `docs/SYNCHRONIZACJA.md` | co jest lokalnie, co na Dysku, kiedy wpis znika z listy |
| `docs/TRANSKRYPCJA.md` | pipeline na komputerze, modele, zmierzone czasy, pułapki z GPU |
| `docs/ROZWOJ.md` | środowisko, build, podpisywanie, ADB, e-ink |
| `docs/FEATURE-ROZMOWY.md` | plan nagrywania rozmów telefonicznych i granice platformy |
| `docs/PLAN.md` | co dalej i dlaczego |
| `docs/BRIEF.md` | wymagania produktowe (źródło prawdy) |
| `docs/ODBIOR-E2E.md` | scenariusze odbioru A01–A16 |
| `CONTRIBUTING.md` | jak pracujemy: issue, branch, PR, konwencje |

## Wydania: dwie wersje, ten sam pakiet

Od 1.10 aplikacja wychodzi w dwóch wariantach, żeby nie trzeba było zgadywać, co jest zainstalowane:

| Wariant | Nazwa w launcherze | APK | Zakres |
|---|---|---|---|
| telefon | Szuflada · Telefon | `szuflada-telefon-<wersja>.apk` | spotkania i rozmowy telefoniczne |
| tablet | Szuflada · Tablet | `szuflada-tablet-<wersja>.apk` | spotkania, bez telefonii |

Oba mają to samo `applicationId` (`pl.teczar.szuflada`) i ten sam klucz podpisu, bo klient OAuth
jest z nimi związany. Różnią się nazwą, uprawnieniem `READ_PHONE_STATE` (tylko telefon) i flagą
`FEATURE_TELEPHONY`. Nagrywanie rozmów opisuje `docs/FEATURE-ROZMOWY.md`.

## Zasady, których nie łamiemy

Sekrety nie wchodzą do repo: keystore i `keystore.properties` leżą poza drzewem, `.gitignore` je
łapie. Aplikacja nie może wołać modeli AI ani wysyłać telemetrii. Nazwy klas i API po angielsku,
interfejs i komentarze po polsku. Bez zgody nie ruszamy `build.gradle.kts` poza podbiciem wersji.

Repozytorium jest prywatne. Dysk Google działa tylko z wydaniem podpisanym kluczem o odcisku
`25:D4:A2:71:BE:08:53:3C:97:27:34:ED:35:39:87:35:9D:94:A6:8D`.

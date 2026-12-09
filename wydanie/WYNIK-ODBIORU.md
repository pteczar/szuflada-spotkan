# Wynik odbioru — Szuflada spotkań

Status: **odbiór nieukończony** — brak instalacji na fizycznych urządzeniach.

## Artefakt

| Element | Wartość |
|---|---|
| Plik | `wydanie/Szuflada-spotkan.apk` |
| SHA-256 | `93a7eaa164b78b207e268f0d494e03ff9d8a06177bcca1d7d0b64c495d0db531` |
| versionCode / versionName | 2 / 1.0.1 |
| applicationId | `pl.teczar.szuflada` |
| minSdk / targetSdk / compileSdk | 30 / 35 / 36 |
| Certyfikat (SHA-256) | `DA:56:B0:E2:CC:80:4B:7C:D8:E5:8B:D6:9A:CB:6B:97:DD:0F:67:6E:F0:0D:34:DD:18:F1:3E:F9:CE:62:75:A8` |
| Certyfikat (SHA-1) | `25:D4:A2:71:BE:08:53:3C:97:27:34:ED:35:39:87:35:9D:94:A6:8D` |
| Weryfikacja podpisu | `apksigner verify --print-certs` — OK, 1 podpisujący |
| Klient OAuth w APK | `425060575936-…apps.googleusercontent.com`, scheme `com.googleusercontent.apps.425060575936-…` (potwierdzone w manifeście APK) |

## Wykonane kontrole

| Zakres | Wynik | Dowód |
|---|---|---|
| Kompilacja debug i release | zaliczona | `BUILD SUCCESSFUL` |
| Lint wydania | zaliczona po ISSUES-001 | `lintVitalRelease` czysty |
| Testy jednostkowe JVM | **98/98**, 0 błędów | `app/build/test-results/testReleaseUnitTest/*.xml` |
| Test na rzeczywistym TXT z Whispera | zaliczony (3 przypadki) | `RealTranscriptTest`, plik `app/src/test/resources/real-transcript.txt` |
| Podpis i odcisk certyfikatu | zaliczona | `apksigner verify --print-certs` |
| Zgodność SHA-1 z klientem OAuth | zaliczona | odcisk `25:D4:…:A6:8D` |
| Desktop: akcja Windows zainstalowana | zaliczona | skrót „Wyślij do”, wpis HKCU, `%LOCALAPPDATA%\Szuflada` |
| Desktop: rzeczywisty Whisper na M4A | zaliczony | 27,3 s audio → 8 segmentów, TXT UTF-8 501 B, `[HH:MM:SS.mmm]` |
| Kontrola pamięci PDF (limit 8 mln px/stronę) | zaliczona w kodzie | przegląd + kompilacja |
| Start aplikacji na emulatorze (API 35) | zaliczony | `MainActivity` w stanie `ResumedActivity`, brak `FATAL` w logcat, UI renderuje się |
| Nagranie → Stop → temat → karta (emulator) | zaliczony | nagranie 00:33, AAC-LC 48 kHz mono 64 kb/s, pytanie o temat, karta „Bez tematu", zakładki i stany puste |
| Paleta bez fioletu Material3 | zaliczona | zrzut ekranu przed/po; wybrany segment neutralny |
| Instalacja na BOOX | **niewykonana** | brak urządzenia w `adb devices` |
| Instalacja na moto g200 | **niewykonana** | brak urządzenia w `adb devices` |
| Rzeczywisty Dysk Google (APK) | **niewykonany** | wymaga zgody na urządzeniu |
| Przebieg nagranie → odsłuch na drugim urządzeniu | **niewykonany** | wymaga obu urządzeń |

## Zablokowane kroki

1. `adb devices -l` nie zwraca żadnego urządzenia — BOOX Note Air5 C i Motorola moto g200 5G nie są podłączone.
2. Zgoda Google i wybór biblioteki testowej wymagają właściciela przy urządzeniu.
3. Nagranie referencyjne do pełnego E2E powstaje na urządzeniu.

Po podłączeniu sprzętu kampania końcowa obejmuje: instalację `-r` tej samej APK na obu urządzeniach, zgodę Google na obu, nagranie kontrolne, transkrypcję lokalnym Whisperem, odświeżenie na drugim urządzeniu, odsłuch cytatu, wyszukiwanie, PDF, próby offline i usterkowe z `ODBIOR-E2E.md`.

## Aktualizacja 29.11.2026 (wieczor)

- Wydanie: **1.0.8** (`versionCode 9`), SHA-256 `bcf9013d1d97cc73f69858e0f0b2f2661ffe9cd41b85520c3ea180861a6b2124`.
- BOOX: nagranie 3:44 przy zgaszonym ekranie - zaliczone; drugie nagranie z rzedu otwiera wlasciwa karte - zaliczone; konto Google polaczone (p.teczar@gmail.com) - zaliczone.
- Motorola: na urzadzeniu 1.0.7; aktualizacja do 1.0.8 i logowanie Google - do wykonania po powrocie.
- Wybor folderu biblioteki na obu urzadzeniach - do wykonania.
- Status calosci: **odbior nieukonczony** (brak E2E na prawdziwym Dysku i pelnego zestawu A01-A16).

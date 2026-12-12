# Architektura

Kotlin 2.1, Jetpack Compose, Room (schemat w wersji 3), Media3 ExoPlayer, własny klient REST
Dysku Google. Minimum Android 11 (`minSdk 30`), cel `targetSdk 35`, kompilacja `compileSdk 36`.
Bez Hilt, bez Daggera: `ServiceLocator` wystarcza przy tej liczbie zależności.

## Warstwy

| Pakiet | Rola |
|---|---|
| `data/` | encje Room, DAO, repozytorium spotkań, ustawienia, reguły nazw i duplikatów |
| `drive/` | klient Dysku, wysyłka i weryfikacja, skan biblioteki, import plików, tombstone'y |
| `playback/` | jeden wspólny odtwarzacz (ExoPlayer), fallback Dysk ↔ urządzenie, zapis pozycji |
| `ui/` | ekrany: biblioteka, spotkanie, ustawienia, kosz wpisów, przeglądarka folderów, komponenty |
| `desktop/` | poza aplikacją: skrypt transkrypcji i watcher plików na Dysku |

## Model danych

`meeting` — spotkanie: identyfikator (`mid`, ten sam na obu urządzeniach), czasy, temat, nazwa
bazowa na Dysku, `dayFolderId`, `hiddenAt` (wpis chwilowo ukryty, gdy nie ma żadnej kopii).

`meeting_file` — pliki spotkania, klucz `(meetingId, role)`, role `AUDIO`, `TXT`, `PDF`,
`SUMMARY`. Trzyma `driveFileId`, `localPath` i `absent` (plik zniknął z Dysku).

`tombstone` — ślad usunięcia: `scope = LOCAL` znaczy „usunięte tylko tutaj, pliki nadal na
Dysku”, `scope = REMOTE` znaczy „usunięte wszędzie”. Pierwszy typ ma ekran i przywracanie, drugi
nie wraca na listę.

Stan odtwarzania i zakładki jadą na Dysk w pliku `MeetingAppState`, żeby drugie urządzenie mogło
zaproponować „wznów od 12:34” zamiast udawać, że nic nie wie.

## Przepływ nagrania

`RecorderService` pisze `files/spots/<mid>.m4a`. Po zatrzymaniu wpis trafia do bazy, a wysyłka
idzie przez `DriveUploader`: sprawdzenie rozmiaru, wysłanie z metadanymi `mid` i `role`,
weryfikacja SHA-256, dopiero potem zwolnienie pliku lokalnego. Jeśli weryfikacja się nie zgadza,
plik zostaje na urządzeniu i wpis dostaje status błędu — nigdy nie usuwamy jedynej kopii.

## Import z Dysku

`LibraryScanner` listuje foldery dni (`YYYY-MM-DD`) i paruje pliki po nazwie bazowej. Tożsamość
bierze z metadanych `mid` w `appProperties`, dzięki czemu ten sam plik na dwóch urządzeniach to
jedno spotkanie, a nie dwa. Pliki bez metadanych (starsze) dostają identyfikator lokalny.

Po przejściu folderów `DriveRepository.importFromDrive()` robi przegląd: spotkanie, którego
nagrania nie ma już na Dysku i które nie ma kopii lokalnej, dostaje `hiddenAt`. Wpisu nie
kasujemy, bo plik może wrócić z kosza Dysku (30 dni) razem z tytułem i pozycją odsłuchu.

## Odtwarzanie

Jeden `PlaybackController` na całą aplikację. Kartę, która aktualnie jest na ekranie, oznaczamy
przez `onScreenVisible()` / `onScreenHidden()`; tylko ona ma prawo ładować utwór. Bez tej bramki
ukryte karty na zmianę przeładowywały odtwarzacz i dźwięk urywał się po dwóch sekundach.

`play` zawsze startuje od zera. Kapsułka „Wznów od 12:34” to osobna akcja, która przeskakuje do
zapisanej pozycji. Gdy lokalna kopia została zwolniona, karta od razu gra z Dysku i mówi o tym
wprost, zamiast pokazywać błąd o brakującym pliku.

## Usuwanie

Usunięcie „tylko tutaj” zostawia pliki na Dysku i wpis w `tombstone` ze `scope = LOCAL`; takie
spotkanie można przywrócić z ekranu „Usunięte z urządzenia”. Usunięcie „wszędzie” wysyła pliki do
kosza Dysku i zapisuje `scope = REMOTE`.

## Miejsca, w których łatwo się przewrócić

- `LibraryScanner.pair` zakłada nazwę `data_godzina_godzina — temat`; zmiana formatu nazwy psuje
  dopasowanie transkryptów.
- Bramka widoczności karty (`MeetingViewModel.maybeLoadPlayer`) jest obowiązkowa. Bez niej wraca
  błąd „dźwięk zatrzymuje się po 2 s”.
- Reguła ukrywania działa tylko dla dni wylistowanych bez błędu. Wyjątek w skanie nie może
  wyglądać jak „pliku nie ma na Dysku”.
- `dayFolderId` zmienia się, gdy ktoś wskaże bibliotekę od nowa. Porównuj dzień po nazwie
  (`localStartDate`), nie po identyfikatorze folderu.

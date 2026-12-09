# Przeglądarka folderów i folder roboczy (1.2.0)

## Co doszło
- `ui/settings/FolderBrowserScreen.kt` — pełnoekranowa przeglądarka: breadcrumb, lista podfolderów,
  „Wczytaj więcej” przy paginacji, tworzenie folderu, wybór folderu biblioteki, odłączenie i usunięcie pustego folderu.
- `drive/FolderBrowser.kt` — logika: `FolderNames.check` (walidacja nazwy), `page()` (stronicowanie + sortowanie po polsku),
  `create()` (kolizja nazw bez automatycznego „(1)”, blokada Mutex, po utworzeniu wybór najstarszego folderu),
  `verdict()` (blokada „Mojego Dysku”, folderów dnia, kosza), `trashIfEmpty()` (pusty + nazwa wpisana + brak wskazań w bazie).
- `DriveRepository`: `browseFolders`, `createFolderInDrive`, `libraryVerdict`, `applyLibraryRoot` (odmawia przy wysyłce w toku),
  `detachLibraryRoot` (zero operacji na Dysku), `trashLibraryFolder`.
- Ustawienia: przycisk „Przeglądaj foldery” zamiast płaskiej listy; nazwa biblioteki odświeża się po powrocie.

## Decyzje i odstępstwa od planu MoA
- Nie tworzyłem `DriveOp`/`FolderBrowserRepository`/`LibraryRootRepository` — jedna warstwa `FolderBrowser` + metody w `DriveRepository`
  wystarcza, a result-type zamiast wyjątków byłby trzecim stylem obsługi błędów w projekcie. Błędy: `null` + `lastMessage`, jak w reszcie kodu.
- `libraryEpoch` pominięty — nic go jeszcze nie konsumuje (martwy kod).
- Warunek „tylko foldery utworzone przez aplikację” odrzucony jako niewykonalny: Drive nie przechowuje takiej informacji.
  Zastąpione: pusty folder + wpisana nazwa + brak wskazań w `MeetingEntity`.
- Usuwanie zawężone: tylko dla świeżo odłączonego folderu roboczego (bez kasowania dowolnego folderu z drzewa).
- `rootFolderId` nadal per urządzenie. Źródło prawdy w `_szuflada.json` w roocie biblioteki — odłożone, wymaga osobnej decyzji.

## Sprawdzone na Motoroli (1.2.0)
- Wejście w podfoldery i breadcrumb (Mój Dysk › Szuflada Test › …).
- Utworzenie folderu „Test”: pojawił się na Dysku, przeglądarka weszła do środka.
- Kolizja nazw: drugi folder o tej samej nazwie nie powstaje (dialog „Folder już istnieje”).
- Odłączenie folderu: ustawienie wyczyszczone, pliki na Dysku nietknięte.
- Usunięcie: zła nazwa → odmowa; poprawna nazwa → folder w koszu Dysku (sprawdzone: „Test” i „Tst” w koszu).
- Ponowne wskazanie „Szuflada Test” jako biblioteki.
- Przy okazji naprawione: ekran ustawień pokazywał starą nazwę folderu po zmianie.

## Do zrobienia jutro
- Smoke test przeglądarki na BOOX (E-ink): czytelność, rozmiary dotyku.
- „Zachowaj offline” — brak pobierania, do diagnozy.
- Udostępnienie PDF do Szuflady — brak widocznego efektu.
- Tekst podsumowania (dziś tylko „Wybrane fragmenty”).

## 1.2.1 — domknięcie dziur wskazanych w planach (29.11, noc)

Plany trzech agentów dotarły po wdrożeniu 1.2.0. Cztery ich ustalenia były realne i zostały naprawione:

1. **Spotkania bez `rootFolderId` przechodziłyby do nowej biblioteki po cichu.** `UploadQueue` bierze
   `meeting.rootFolderId ?: settings.rootFolderId`, więc zmiana ustawienia przekierowałaby stare wpisy.
   Teraz `applyLibraryRoot` i `detachLibraryRoot` najpierw przypinają takie spotkania do dotychczasowego folderu.
2. **Brak sprawdzenia prawa zapisu przy wyborze folderu.** `verdict()` czyta teraz `capabilities/canAddChildren`
   i `canEdit`; folder tylko do odczytu jest odrzucany od razu, a nie dopiero przy wysyłce.
3. **`ensureDayFolder` akceptował folder dnia z innej biblioteki.** Doszedł warunek `rootFolderId in parents`,
   więc po zmianie folderu pliki nie trafią do folderu dnia starego roota.
4. **`detachLibraryRoot` był synchroniczny i nie zabezpieczał wysyłek** — teraz jest zawieszeniowy,
   przypina spotkania przed odłączeniem i raportuje, ile z nich zachowało stary folder.

Sprawdzone po zmianie (Motorola, 1.2.1): odświeżenie biblioteki, transkrypt podpięty, odsłuch z Dysku (00:09/00:27).

### Świadomie odłożone (z planów agentów)
- `Outcome.WaitingForLibrary` + stan `WAITING_LIBRARY` w kolejce — dziś odłączenie przy pustym ustawieniu kończy się
  jawnym błędem operacji, dane lokalne zostają. Pełna obsługa „czekam na wybór folderu” to osobny etap.
- Migracja istniejących spotkań między bibliotekami (`migrateExisting`) — faza 2, wymaga operacji przenoszenia folderów dni.
- `_szuflada.json` w roocie biblioteki jako źródło prawdy dla obu urządzeń — `rootFolderId` nadal lokalny.
- Kontrast przycisku w stanie `disabled` (`PrimaryAction`, 1,89:1) — realny problem na E-ink, do poprawy w komponencie wspólnym.
- `notesExportName` pokazuje identyfikator zamiast nazwy folderu notatek.
- Testy odbioru B01–B39 z planu QA nie są jeszcze w `ODBIOR-E2E.md`.

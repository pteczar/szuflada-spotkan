# Spotkania: zmiana nazwy i usuwanie (must, 30.11)

Nie implementowane. Ustalenia i pytania, żeby jutro wejść od razu w kod.

## Co już jest w kodzie
- `DriveClient.rename(id, name)` i `DriveClient.trashFile(id)` — gotowe operacje Drive.
- `meetingDao.delete(id)` — samo usunięcie wiersza, bez kaskady i bez plików.
- `NameBuilder` — nazwa pliku to `<data>_<HH-mm>_<HH-mm> — <temat>.m4a`; `.txt`, `.pdf` i `.podsumowanie.md`
  dzielą ten sam `baseName`. Czyli **nazwa pliku = tożsamość spotkania** w folderze dnia i w imporcie z Dysku.
- Brak jakiegokolwiek UI do zmiany nazwy lub usunięcia spotkania.

## Część 1: zmiana nazwy

### Dwa możliwe zakresy (decyzja)
- **A. Tytuł wyświetlany** — zmienia się tylko nagłówek w bibliotece i na karcie; pliki zostają.
  Tanie i bezpieczne, ale na Dysku dalej leży stara nazwa, więc porządek jest pozorny.
- **B. Wszędzie** (rekomendacja) — nowy `baseName`, zmiana nazw plików lokalnych (`.m4a`, `.txt`, `.pdf`),
  `files.rename` na Dysku dla każdego z nich, aktualizacja `meeting_file`, indeksu FTS i `baseName` w bazie.
  Droższe, ale to jedyny wariant, który spełnia „must".

### Co musi być spójne po zmianie
1. Nowa nazwa przechodzi walidację `NameBuilder` (temat ≤ 80 znaków, bez separatora w temacie, bez znaków `/\:*?"<>|`).
2. Kolizja: jeśli taki `baseName` już istnieje w tym folderze dnia, dopisujemy `_2`/`_3` — nigdy nadpisanie.
3. Pliki, które już są na Dysku, zmieniamy przez `files.update` (rename), a nie przez ponowny upload.
4. Jeśli spotkanie czeka w kolejce wysyłki, operacja uploadu musi dostać nową nazwę (albo zostać anulowana
   i zastąpiona) — inaczej wyśle plik pod starą nazwą.
5. Drugie urządzenie: po odświeżeniu widzi nową nazwę, bo tożsamością jest `driveFileId`, a nie nazwa —
   ale parowanie `.txt`/`.pdf` po `baseName` musi się zaktualizować, inaczej transkrypt „odepnie się”.
6. Historia zmiany nazw: jedna operacja w kolejce + wpis w logu, żeby dało się wrócić.

### Pytania
1. Zmieniamy tylko tytuł, czy nazwy plików też? (rekomendacja: pliki też)
2. Czy zmiana nazwy ma być możliwa offline (kolejka dogra zmianę później), czy wymaga sieci?
3. Czy zmiana nazwy może objąć spotkanie, którego plik zniknął z Dysku?

## Część 2: usuwanie

### Cztery stany, które trzeba rozróżnić
1. **Usuń z tego urządzenia** — czyści pliki lokalne i pinezkę, wpis zostaje, spotkanie nadal na Dysku.
2. **Usuń wszędzie (także Dysk)** — plik na Dysku do kosza (odwracalne 30 dni), wpis i pliki lokalne znikają.
3. **Usuń wpis bez ruszania plików** — porządki w bazie; plik zostaje na Dysku i może wrócić przy imporcie.
4. **Plik zniknął z Dysku** — pokazać „brak nagrania na Dysku” i zaproponować decyzję, nie kasować po cichu.

### Pułapka: wskrzeszanie
Usunięcie offline przy pliku pozostawionym na Dysku → `importFromDrive` przy następnym odświeżeniu
utworzy spotkanie ponownie. Potrzebny **tombstone**: `deleted_meeting(driveFileId, baseName, deletedAt, reason)`;
import pomija te identyfikatory, a użytkownik ma jawne „przywróć z Dysku”. Tombstone czyścimy, gdy plik
zniknie również z Dysku, inaczej rośnie w nieskończoność.

### Co musi być w jednej operacji
- wiersz `meeting` + `meeting_file` + `segment` + `playback` + `operation` (anulowanie wysyłek) + FTS,
- pliki lokalne: audio, `.txt`, `.pdf`, `.podsumowanie.md`, pinezka offline (`pins/`),
- plik zdalny: `trashFile` (nigdy trwałe usunięcie), a dla folderu dnia — opcjonalne sprzątanie, gdy pusty.

### Pytania
1. Domyślne usunięcie: lokalne czy z Dyskiem? (rekomendacja: lokalne domyślnie, „także z Dysku” osobno, z potwierdzeniem)
2. Kosz w aplikacji (7 dni) czy od razu twardo z potwierdzeniem?
3. Plik zniknął z Dysku, a mamy kopię lokalną: zostawić do odsłuchu czy czyścić z wpisem?
4. Pinezki offline: usuwać razem ze spotkaniem czy zostawiać jako ostatnią kopię?
5. Czy usunięcie na jednym urządzeniu ma być widoczne na drugim natychmiast, czy jako „plik zniknął z Dysku”?
6. Czy pusty folder dnia sprzątać automatycznie (mamy `trashIfEmpty` dla folderu biblioteki)?


## Część 3: tożsamość i synchronizacja między urządzeniami (ustalenie: rename wszędzie)

Problem: dziś tożsamością spotkania jest **nazwa pliku**. Przy zmianie nazwy i dwóch urządzeniach
na wspólnym Dysku to się rozjedzie. Sam „log na Dysku" tego nie naprawi, bo Drive nie ma transakcji
ani atomowego dopisywania — dwa urządzenia piszące ten sam plik JSON nadpiszą się nawzajem.

### Rozwiązanie: tożsamość w metadanych pliku, nie w nazwie
Każdy plik aplikacji na Dysku dostaje `appProperties` (prywatne dla aplikacji, 30 pól, 124 B na pole):
```
appProperties: { "mid": "<uuid spotkania>", "role": "AUDIO|TXT|PDF|NOTES|SUMMARY", "rev": "7" }
```
- `mid` jest nadawany przy nagraniu i **nie zmienia się nigdy** — przeżywa zmianę nazwy, przenosiny,
  zmianę folderu biblioteki i reinstalację aplikacji.
- Nazwa pliku staje się **warstwą kosmetyczną**: import wiąże pliki po `mid`, nie po nazwie.
- Zmiana nazwy = `files.update` (name + `rev+1`) na każdym pliku spotkania — bez globalnego pliku do scalania.
- Usunięcie wszędzie = `trashFile` na plikach spotkania; inne urządzenia widzą brak plików przy odświeżeniu.
- Pliki bez `mid` (starsze) dostają go przy pierwszym odświeżeniu — migracja jednorazowa, zapis do pliku.

### Pamięć lokalna (szybka, offline)
- `meeting(id = mid, driveFileId, baseName, nameRev, deletedAt?)` — `id` przestaje być lokalnym UUID,
  staje się `mid`.
- `tombstone(mid, driveFileId, scope: LOCAL|REMOTE, deletedAt)` — wpis `LOCAL` chroni przed wskrzeszeniem
  przy imporcie; `REMOTE` jest tylko śladem, bo plik już nie wróci z Dysku.
- `operation(opId, mid, type, payload, createdAt, attempts)` — kolejka trwała; kolejność per spotkanie,
  `opId` daje idempotencję po restarcie.

### Pamięć na Dysku (wspólna, ale nie jako źródło prawdy)
1. **`appProperties` na plikach** — źródło prawdy o tożsamości. Odporne na równoległe zapisy, bo każdy
   plik jest osobny; konflikt dotyczy jednego spotkania, nie całej biblioteki.
2. **`appDataFolder/_szuflada/registry.json`** — ukryty folder aplikacji (niewidoczny w Drive UI,
   synchronizowany między urządzeniami tego samego konta): `schemaVersion`, `libraryRootId`, lista urządzeń,
   `lastSync`. Mały plik, zapis z kontrolą `modifiedTime` i retry; przy konflikcie wygrywa nowszy,
   a stary trafia do `registry.bak.json`.
3. **`appDataFolder/_szuflada/journal.json`** — pierścień ostatnich ~500 operacji
   (`opId, ts, device, action, mid, from, to, result`). To **nie** jest mechanizm synchronizacji,
   tylko ślad do diagnozy: „dlaczego ta nazwa się zmieniła", „kto usunął spotkanie".
   Scalamy po `opId` (unia), nie przez nadpisanie.

### Reguły, które muszą być w kodzie
1. Import: najpierw `mid`, potem `driveFileId`, na końcu `baseName` (tylko dla plików bez metadanych).
2. Rename: jedna operacja obejmuje wszystkie pliki spotkania; jeśli któryś zwróci 404 → spotkanie usunięte
   gdzie indziej, operacja przerywa się i oznacza konflikt, zamiast tworzyć półzmienioną nazwę.
3. Wysyłka czeka na wcześniejsze operacje tego samego `mid` (kolejka per spotkanie), inaczej wyśle plik
   pod starą nazwą po zmianie.
4. Usunięcie offline: tombstone `LOCAL` + wpis w kolejce; przy powrocie sieci — jeśli plik nadal jest na Dysku
   i wybrano „tylko lokalnie", nic nie wysyłamy; jeśli „wszędzie", wysyłamy `trashFile`.
5. Konflikt nazw na dwóch urządzeniach: wygrywa późniejszy zapis, oba urządzenia czytają nazwę z Dysku
   przy odświeżeniu — bez automatycznego `_2` na drugim urządzeniu (sufiks nadaje tylko ten, kto zmienia).
6. Kolizja `mid` przy migracji starych plików: pierwszy zapis wygrywa, drugie urządzenie czyta i przyjmuje.

### Koszt
To nie jest „dodatek do rename": zmienia tożsamość w imporcie, wysyłce i bazie. Realnie **+2–3 dni**
ponad samo rename/delete. Bez tego każde rozwiązanie „po nazwie" będzie się rozjeżdżać przy dwóch urządzeniach.

### Pytania otwarte
1. Czy `journal.json` ma być widoczny dla użytkownika (eksport do diagnozy), czy tylko wewnętrzny?
2. Czy przy „usuń wszędzie" kasować też pliki TXT/PDF/notatki, czy tylko audio i zostawić transkrypt?
3. Czy migracja starych plików (nadanie `mid`) ma iść automatycznie przy odświeżeniu, czy po zgodzie użytkownika?

## Kolejność wdrożenia (propozycja)
1. Tożsamość: `mid` w `appProperties` + migracja starych plików + import po `mid`.
2. Model danych: tombstone + kaskadowe DAO + operacja `RenameMeeting`/`DeleteMeeting` w kolejce.
2. Usuwanie lokalne + potwierdzenie + sprzątanie plików (najmniejszy wycinek, od razu testowalny).
3. Usuwanie z Dyskiem (kosz) + blokada wskrzeszania w imporcie.
4. Zmiana nazwy: tytuł, pliki lokalne, pliki na Dysku, parowanie TXT/PDF, obsługa kolejki.
5. Testy: offline delete → refresh nie wskrzesza; rename przy oczekującym uploadzie; rename na jednym urządzeniu → drugie widzi;
   delete w trakcie wysyłki; pusty folder dnia.

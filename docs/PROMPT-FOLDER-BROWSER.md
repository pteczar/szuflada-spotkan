Jesteś architektem aplikacji Android. Nie używaj narzędzi, nie modyfikuj plików — odpowiedz planem.

# Aplikacja
"Szuflada spotkań" (Kotlin, Jetpack Compose Material3, Room, Media3, minSdk 30, targetSdk 35, pakiet pl.teczar.szuflada). UI i komentarze po polsku. Nagrywa spotkania, wysyła je do prywatnego Google Drive użytkownika w strukturze:
<folder biblioteki>/<yyyy-MM-dd>/<yyyy-MM-dd_HH-mm_HH-mm — temat>.m4a (+ .txt z transkryptu desktopowego Whispera, + .pdf z notatki BOOX Notes).
Testowana na dwóch urządzeniach: czytnik E-ink BOOX Note Air5 C (Android 15) i Motorola moto g200 5G (Android 12), to samo konto Google.

# Co już istnieje w kodzie
- DriveClient: listFiles(query, pageSize, fields, pageToken), listAll(query, pageSize, maxPages), getFile(id, fields), createFolder(name, parentId), updateFile(id, body, addParents, removeParents), moveFile(id, fromParents, toParent), trashFile(id), rename(id, name), resumable upload.
- DriveQuery: inParents, nameEquals, folderOnly, notTrashed, build().
- LibraryScanner: findDayFolder(rootFolderId, date) — przy duplikatach wybiera najstarszy; ensureDayFolder(rootFolderId, date, existingFolderId) — z Mutex, po utworzeniu sprawdza czy nie jest duplikatem i kasuje własny pusty folder; scanDay(date, rootFolderId, existingFolderId, createIfMissing) — odrzuca folder z kosza i szuka po dacie; mergeDayDuplicates(rootFolderId): Map<duplikatId, kanonicznyId> — przenosi pliki i wysyła puste duplikaty do kosza; pair(); listFolder(id).
- DriveRepository: authState (connected/needsReconnect/email), refreshLibrary(), importFromDrive(), pickFolder().
- Settings: globalny rootFolderId, deviceId. MeetingEntity: własne rootFolderId i dayFolderId (mogą być null).
- UI: ui/settings/SettingsScreen.kt + SettingsViewModel.kt (sekcja konta i folderu biblioteki, przycisk "Wybierz folder" pokazujący PŁASKĄ listę folderów z korzenia Dysku), ui/library/LibraryScreen.kt.

# Zgłoszony problem
Przez płaską listę użytkownik nie widzi podfolderów, nie może utworzyć folderu, nie może zmienić ani odłączyć folderu roboczego. W praktyce wrzucał pliki do złego miejsca, a równoległe wysyłki utworzyły dwa foldery dnia o tej samej nazwie (już naprawione: Mutex + scalanie duplikatów). Użytkownik wymaga: przeglądarka folderów z możliwością tworzenia folderu oraz zmiana/usunięcie folderu roboczego. "To jest must."

# Zakazy
Bez wywołań modeli AI w aplikacji, bez telemetrii, bez sekretów w źródłach, bez zmian build.gradle.kts.

# Czego oczekuję (zwięźle, konkretnie, po polsku)
1. Przeglądarka folderów: ekran, breadcrumb, paginacja, stany (ładowanie/błąd/pusty/brak połączenia), tworzenie folderu (walidacja nazwy, kolizja nazw), wybór folderu, zachowanie na E-ink.
2. Zmiana folderu roboczego: kolejność operacji, co dzieje się ze spotkaniami z własnym rootFolderId, co z wysyłkami w toku, kiedy blokować zmianę.
3. Odłączenie folderu i ewentualne usunięcie na Dysku: co wolno czyścić, czego nie ruszać, warunki dla trashFile (pusty folder, jawne potwierdzenie).
4. Warstwa danych: nazwy plików i sygnatury funkcji (Kotlin), co zwracają przy błędzie, gdzie trzymać stan.
5. Testy: co dopisać do testów jednostkowych JVM i do scenariuszy odbioru (w tym przypadki negatywne i regresja duplikatów).
6. Ryzyka i miejsca, gdzie bezpieczny domyślny wybór jest twoim zdaniem zły — powiedz to wprost.

Odpowiedź: maksymalnie 900 słów, lista punktów, bez wstępów.

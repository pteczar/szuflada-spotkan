1) PRZEGLĄDARKA FOLDERÓW
- Osobny pełnoekranowy `ui/settings/FolderPickerScreen.kt` + `FolderPickerViewModel.kt`. Nie bottom sheet, nie dialog — na 10" E-ink dialog zjada pół ekranu i gubi kontekst.
- Stos w ViewModelu: `List<Crumb(id, name)>`, korzeń = „Mój Dysk". `BackHandler` zdejmuje poziom, zamyka dopiero na korzeniu.
- Breadcrumb: `LazyRow` z separatorami „›", klik = obcięcie stosu do poziomu; przewijanie bez animacji (`scrollToItem`).
- Lista: `DriveQuery(inParents=current, folderOnly, notTrashed)`, `pageSize=50`, `fields="nextPageToken,files(id,name,mimeType,trashed)"`. Paginacja jawnym przyciskiem „Wczytaj więcej" (infinite scroll + E-ink = utracone dotknięcia). Sortowanie `Collator.getInstance(Locale("pl","PL"))` lokalnie.
- Stan: `sealed interface FolderPickerUiState { Loading; Content(crumbs, folders, nextPageToken, isLoadingMore); Empty; Error(kind, retry) }`, `kind ∈ {NeedsReconnect, Offline, Forbidden, NotFound, Api}`.
- Stany: brak animowanego spinnera (tekst „Wczytywanie…"), błąd = komunikat + „Ponów", 401 = CTA „Połącz ponownie z Google", pusty = „Brak podfolderów" + „Nowy folder", offline = baner, lista z cache bieżącej strony zostaje widoczna.
- Tworzenie: `AlertDialog` z `TextField`; przycisk nieaktywny przy błędzie; pod polem powód. Walidacja: trim, niepusta, ≤255 B UTF-8, zakaz `/ \ :` znaków kontrolnych, `"."`, `".."`, końcowej kropki.
- Kolizja: `listFiles(inParents=current + nameEquals(trim) + folderOnly + notTrashed)` + porównanie lokalne (Drive bywa czuły na wielkość liter). Kolizja = `NameConflict(existing)` z wyborem „Użyj istniejącego" / „Anuluj". Nigdy automatyczne „(1)".
- Tworzenie pod Mutexem; po `createFolder` ponowne sprawdzenie duplikatu i skasowanie własnego pustego (wzorzec z `ensureDayFolder`). Po sukcesie wejście do nowego folderu.
- Wybór: dolny pasek „Wybierz ten folder", `validateAsLibraryRoot` przed akceptacją.
- E-ink: `LocalIndication provides null` (brak ripple), `HorizontalDivider` 1.dp zamiast elevation, wiersze min. 56.dp, brak przezroczystości i cieni, duże pole dotyku 48.dp+.

2) ZMIANA FOLDERU ROBOCZEGO
- Kolejność: (1) walidacja celu `getFile(id,"id,name,mimeType,trashed")` — istnieje, nietrashed, `mimeType=application/vnd.google-apps.folder`, nie pasuje do `^\d{4}-\d{2}-\d{2}$` (to folder dnia), nie jest przodkiem/ potomkiem obecnego roota; (2) guard `activeUploads==0`, brak trwającego `scanDay`/`mergeDayDuplicates`, `authState==connected`; (3) zapis `rootFolderId`+`rootFolderName` w Settings pod Mutexem; (4) inkrementacja `libraryEpoch` (unieważnia cache data→dayFolderId); (5) `refreshLibrary()` w tle — jego błąd NIE cofa ustawienia, tylko snackbar.
- `MeetingEntity.rootFolderId/dayFolderId` = zapis historyczny, nie plan. Nie zerować, nie przenosić plików, nie przepinać wysłanych. UI pokazuje lokalizację z rekordu.
- Wysyłki: zadanie robi snapshot roota na starcie. Spotkanie z niepustym `dayFolderId` kończy tam, gdzie zaczęło; bez `dayFolderId` bierze nowy root. Aktywna wysyłka blokuje zmianę (przycisk nieaktywny + powód + „Anuluj wysyłkę"), bez cichego kolejkowania.
- Blokady: `activeUploads>0`, trwający skan/scalanie, brak sieci, `needsReconnect`. No-op dla tego samego folderu dozwolony.

3) ODŁĄCZENIE I USUWANIE NA DYSKU
- Trzy osobne akcje: „Zmień folder" (tylko zapis), „Odłącz folder" (czyści `rootFolderId/name`, zero operacji na Dysku, lokalne nagrania i historia nietknięte, baner „Brak folderu biblioteki — wysyłka wstrzymana"), „Usuń folder z Dysku" (destrukcyjna, osobna).
- `trashFile` dozwolone tylko gdy: to właśnie odłączony root, `listFolder(id)` puste (ponowne sprawdzenie tuż przed), użytkownik wpisze nazwę folderu, żadne `MeetingEntity.rootFolderId` na niego nie wskazuje, to nie korzeń Dysku i nie folder dnia.
- Kolejność: `trashFile` → weryfikacja `trashed=true` → dopiero czyszczenie ustawień. Nigdy rekurencyjnie, nigdy z zawartością, nigdy foldery nieutworzone przez aplikację.

4) WARSTWA DANYCH
- `data/drive/DriveOp.kt`: `data class DriveFolder(id, name)`; `FolderPage(folders, nextPageToken)`; `sealed interface DriveOp<out T> { Ok(value); NeedsReconnect; Offline(cause); Api(code, message) }` — żaden wyjątek nie wychodzi do UI; mapowanie 401/403/404/IO przy granicy repozytorium.
- `FolderBrowserRepository`: `suspend fun browse(parentId: String, pageToken: String?): DriveOp<FolderPage>`; `suspend fun createFolder(parentId: String, rawName: String): DriveOp<CreateResult>` (`CreateResult.Created(folder) | CreateResult.Conflict(existing)`); `fun normalizeFolderName(raw: String): NameResult` (`Valid(String) | Empty | TooLong | IllegalChars`); `suspend fun validateAsLibraryRoot(id: String): DriveOp<RootCheck>`.
- `LibraryRootRepository`: `suspend fun setRoot(folder: DriveFolder): DriveOp<Unit>`; `suspend fun unlinkRoot(): DriveOp<UnlinkResult>`; `suspend fun trashUnlinkedRoot(folderId: String, typedName: String): DriveOp<TrashResult>` (`Trashed` | `NotAllowedNotEmpty` | `NameMismatch` | `StillReferenced`).
- Stan: `SettingsRepository.rootFolderId/rootFolderName: StateFlow<String?>`, `activeUploads: StateFlow<Int>`, `libraryEpoch: StateFlow<Int>`. Breadcrumb i strony tylko w ViewModelu — zero cache drzewa.
- Cache `dayFolderId` kluczowany `(rootFolderId, date)`, nie samą datą.

5) TESTY
- JVM z fake `DriveClient` (graf in-memory): paginacja 2+ stron bez gubienia/duplikatów; puste; mapowanie 401/403/404/IO; breadcrumb i Back na korzeniu; walidacja nazw (pusta, `/`, `..`, 300 B, diakrytyki); kolizja bez wywołania `createFolder`; dwa równoległe `createFolder` = jedna kreacja; `setRoot` odmawia przy `activeUploads>0`; nieudana walidacja zostawia stary root; `setRoot` nie modyfikuje historii spotkań; `unlinkRoot` = zero ruchu na Dysku; `trashUnlinkedRoot` odmawia dla niepustego, dla wskazywanego przez spotkanie, dla złej wpisanej nazwy; brak czyszczenia Settings przy błędzie API.
- Regresja duplikatów: zmiana roota + równoległe `ensureDayFolder` tej samej daty + `mergeDayDuplicates` → jeden folder kanoniczny.
- Odbiór: 5 poziomów zagnieżdżenia i powrót na obu urządzeniach; utworzenie folderu na moto → wybór tego samego na BOOX → nagrania obu w jednym dniu = jeden folder `yyyy-MM-dd`; próba wyboru „Mój Dysk"; próba kolizji nazwy; tryb samolotowy w trakcie przeglądania; unieważniony token; zmiana folderu w trakcie wysyłki (blokada); odłączenie niepustego folderu z zaznaczonym usunięciem (odmowa); uśpienie/obudzenie BOOX w trakcie.

6) RYZYKA I ZŁE „BEZPIECZNE" DOMYŚLNE
- Automatyczne „(1)" przy kolizji to odtworzenie waszego buga poziom wyżej. Wprost złe.
- Blokada wyboru „Mój Dysk" jako root jest bezpieczna, ale w praktyce zła — użytkownik z jednym folderem utknie. Kompromis: blokada + jednoklikowe „Utwórz folder biblioteki" z proponowaną nazwą.
- „Nie ruszaj historii spotkań" jest słuszne, ale w połączeniu z automatycznym retry daje duplikaty plików. Wymuś idempotencję: przed uploadem szukaj pliku o docelowej nazwie w folderze dnia.
- Cache drzewa „dla szybkości E-ink" — zły: stale po utworzeniu, pamięć, mylące.
- Automatyczne `mergeDayDuplicates` przy każdej zmianie roota — zbyt agresywne; tylko na żądanie i po wykryciu duplikatu.
- Brak transakcyjności Settings↔Drive: zawsze ustawienie pierwsze, kasowanie na Dysku ostatnie.
- Realne ryzyko: `rootFolderId` jest lokalny per urządzenie (`deviceId`). Zmiana na BOOX nie zmieni moto — trzeba to powiedzieć w UI wprost albo trzymać konfigurację w pliku `_szuflada.json` w roocie biblioteki jako źródle prawdy dla obu (poza zakresem tego etapu, ale to jedyne czyste rozwiązanie).
- Brak rozróżnienia „root wybrany" od „root istnieje" po usunięciu folderu z Dysku ręcznie: waliduj przy starcie i pokaż baner „folder biblioteki niedostępny".
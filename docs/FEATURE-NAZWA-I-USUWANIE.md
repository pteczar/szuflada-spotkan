# Zmiana nazwy i usuwanie spotkań — stan wdrożenia (2026-12-07, 1.3.2)

## Zmiana nazwy — wdrożona
- **Długie przytrzymanie karty** w bibliotece → menu: „Zmień nazwę" / „Usuń".
- „Zmień nazwę" → pole z aktualnym tematem → zapis podmienia temat, przebudowuje `baseName`,
  przelicza podsumowanie i kolejkuje zmianę nazw plików na Dysku (`applyTopic`).
- Kolizja nazw na Dysku jest wykrywana po stronie operacji (komunikat zamiast nadpisania).
- Tożsamość: import wiąże pliki po `mid` z `appProperties`; przy znanym `mid` odświeża `baseName`
  (log `import.renamed`), więc zmiana nazwy na jednym urządzeniu dojdzie na drugim przy odświeżeniu.

Sprawdzone na Motoroli: zmiana „Bez tematu" → „Test nazwy" widoczna na liście.
**Nie sprawdzone:** zmiana nazw plików na Dysku — wymaga połączonego konta (token wygasł, ISSUES-011).

## Usuwanie — wdrożona pierwsza wersja
- Potwierdzenie z opcją **„Usuń także pliki z Dysku (do kosza)"** (domyślnie odznaczona).
- Usuwa: wpis spotkania, pliki `meeting_file`, segmenty transkryptu, pozycję odtwarzania,
  operacje w kolejce (żeby nie wysłały plików po usunięciu), audio z `spots/` i pinezki z `pins/`.
- **Tombstone** (`tombstone`, migracja bazy 1 → 2): `LOCAL` gdy plik zostaje na Dysku, `REMOTE` gdy
  poszedł do kosza. Import pomija `mid`/`baseName` z tombstone — bez tego usunięcie offline byłoby
  wskrzeszane przy najbliższym odświeżeniu.
- Baner po usunięciu: „Usunięto spotkanie z tego urządzenia. Pliki na Dysku zostały."

Sprawdzone: usunięcie na Motoroli i na BOOX (log `delete.done … alsoDrive=false`), migracja bazy
przeszła bez utraty danych, aplikacja wstaje na obu.
**Nie sprawdzone:** wariant „także z Dysku" (wymaga sieci i zgody) oraz to, że import realnie nie
wskrzesza usuniętego spotkania — kod jest, dowodu z urządzenia brak.

## Znane braki
- Tombstone rośnie bez limitu — czyszczenie (np. gdy plik znika z Dysku) do zrobienia.
- Brak kosza w aplikacji: usunięcie jest natychmiastowe, ratunkiem jest kosz Dysku (30 dni).
- „Usuń także z Dysku" nie jest wyszarzone, gdy spotkanie nie ma plików na Dysku.
- Rename nie sprawdza kolizji lokalnej przed zapisem — robi to dopiero operacja na Dysku.


## Wyniki testów na urządzeniach (2026-12-07, 1.3.3)

### Działa — potwierdzone
1. **Tożsamość `mid` w obie strony.** BOOX zaimportował nagrania z Motoroli z tymi samymi
   identyfikatorami (`import.file … mid=8024e99f…`, `mid=c6eba2c6…`), a Motorola przy odświeżeniu
   zaktualizowała nazwy (`import.renamed`). Tożsamość jest w `appProperties`, nie w nazwie pliku.
2. **Wysyłka po ponownym połączeniu konta** — karta pokazuje „Odsłuch z Dysku".
3. **Tombstone blokuje wskrzeszanie.** Usunięte na BOOX-ie spotkanie (18:52) nie wróciło po
   odświeżeniu, mimo że plik nadal leżał na Dysku.
4. **„Usuń także z Dysku"** — `delete.done … alsoDrive=true trashed=1`, plik przeniesiony do kosza.
5. **Usuwanie i migracja bazy** działają na obu urządzeniach, bez utraty danych.

### Błąd znaleziony i naprawiony w 1.3.3
Pierwsza wersja tombstone zapisywała `baseName` z rekordu, który dla świeżego nagrania jest `null`,
a stare pliki nie mają `mid` — więc usunięte spotkanie wróciło przy odświeżeniu. Teraz tombstone
zapisuje `driveFileId` pliku audio i import blokuje po nim, a `baseName` bierze z nazwy pliku na Dysku.

### Usunięcie na innym urządzeniu — wykrywanie (1.3.5)
Plik w koszu Dysku nie jest już widziany przy odświeżeniu, więc skaner oznacza wpis jako nieobecny
(`MeetingFileEntity.absent`), a lista pokazuje **„Nagranie usunięte z Dysku"**; karta nie pozwala
odtwarzać (przycisk zablokowany, etykieta mówi wprost) i nie próbuje pobierać pliku. Wpis **zostaje**
— decyzja „oznaczyć" wybrana zamiast automatycznego kasowania, żeby nie tracić notatek i historii
przy chwilowym braku sieci lub błędzie uprawnień.
Sprawdzone: spotkanie usunięte na BOOX-ie z opcją „także z Dysku" na Motoroli po odświeżeniu dostało
chip „Nagranie usunięte z Dysku", pozostałe pięć wpisów dalej „Na Dysku" (brak fałszywych alarmów).

Do zrobienia dalej: przycisk „Usuń wpis" na karcie z brakującym nagraniem; rozróżnienie „plik
w koszu" od „brak uprawnień/sieci" (teraz oba dają ten sam stan, gdy skan się nie uda).

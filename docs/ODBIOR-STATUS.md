# Odbiór E2E — mapa stanu (2026-12-09, 1.4.1 / 109)

Ten plik nie zastępuje `ODBIOR-E2E.md`. Zbiera **dowody z dzisiejszych testów** i mówi wprost,
które scenariusze są zamknięte, a które wymagają sesji odbiorczej (90 min ciągłego nagrania).

Wersja: **1.4.1 (109)**, SHA-256 `93a06acf08cd08d1…`, certyfikat SHA-1
`25:D4:A2:71:BE:08:53:3C:97:27:34:ED:35:39:87:35:9D:94:A6:8D`.
Urządzenia: Motorola moto g200 5G (Android 12), BOOX Note Air5 C (Android 15, firmware 4.2.1).
Testy jednostkowe: 162/162 (w tym `TopicMergeRuleTest` 17, `PdfShareRulesTest` 18,
`SummaryParagraphTest` 12, `TranscriptHitsTest` 13).

| ID | Status | Dowód / czego brakuje |
|---|---|---|
| A01 | **zaliczony (rdzeń)** | Nagrywanie działa bez połączenia z Dyskiem. **Odmowa mikrofonu** (Motorola, `pm revoke RECORD_AUDIO`): system pyta o zgodę, po „Don’t allow” karta **„Bez mikrofonu nie nagrasz spotkania”** z „Zamknij” i „Otwórz ustawienia”, żadna sesja nie powstaje. **Odmowa powiadomień** (BOOX, `pm revoke POST_NOTIFICATIONS`): nagranie startuje, ale pasek milczy — dodany baner **„Bez zgody na powiadomienia nie zatrzymasz nagrania z paska”** z przyciskiem „Włącz powiadomienia”; po nadaniu zgody baner znika (sprawdzone). Uprawnienia przywrócone na obu urządzeniach. **Otwarte:** odmowa powiadomień w trakcie trwającego nagrania, wyciszenie przez połączenie. |
| A02 | **zaliczony** | Stop z powiadomienia (BOOX, palec użytkownika): „Nagrywanie spotkania” → rozwiń → **Stop** — nagranie zatrzymane (03:43), pytanie o temat, temat `tematnowycalkiem` zapisany, plik `2026-12-09_15-15_15-18 — tematnowycalkiem.m4a` (1,8 MB) na Dysku. Dodatkowo licznik w pasku przepisany na **chronometr systemowy** — wcześniej pokazywał `00:00:00` do pierwszego odświeżenia; teraz tyka płynnie (00:12 → 00:25, sprawdzone zrzutami). |
| A03 | **zaliczony (rdzeń)** | Ubicie procesu 20:26:13 (`am force-stop`) w trakcie zapisu; po starcie: `recover.sessions` → `recover.dir` → `recover.mux ok frames=852` → `recover.persist ok` → `recover.sessionDelete`. Sesja ~20 s (start 20:25:52,9), odzyskane 17,0 s → **ubytek końcówki ~3 s** (kryterium ≤5 s). Wpis widoczny jako **„Nagranie przerwane”**, audio zapisane, sierot brak. Niesprawdzone: wyciszenie przez system/połączenie, brak miejsca. |
| A04 | **zaliczony (rdzeń)** | Dwa urządzenia, ten sam dzień, ten sam `mid`. **Zmiana nazwy dochodzi na drugie urządzenie**: Motorola „Rename" → BOOX po odświeżeniu pokazuje „Rename" (`import.file base=… — Rename mid=cd0697ca…`). Wymagało poprawki: import odczytuje teraz temat z nazwy pliku (`NameBuilder.topicFromBase`). Kolizja dwóch identycznych tematów — nadal niesprawdzona. |
| A05 | **zaliczony (rdzeń)** | BOOX bez WiFi: nagranie zapisane lokalnie, karta pokazuje „Odsłuch z urządzenia” + „Ponów wysyłkę”; po powrocie sieci plik wysłał się sam (`2026-12-09_15-41_15-41.m4a`). **Otwarte:** błąd 401/403 w trakcie wysyłki, pełny dysk. |
| A06 | **zaliczony (rdzeń)** | Przyczyna błędu: `pin()` pobierał plik, ale nie aktualizował rekordu audio, więc stan `PINNED` nigdy nie powstawał. Po naprawie: „Zachowaj offline" → chip **„Pobrano offline"**, karta **„Odsłuch z urządzenia"**; po restarcie z włączonym trybem samolotu kopia dalej widoczna i wskazywana lokalnie; „Usuń pobraną kopię" → powrót do „Odsłuch z Dysku". Nie sprawdzone: przerwanie pobierania i zajęcie pliku podczas odsłuchu. **Bez sieci** „Usuń pobraną kopię” → odmowa z banerem „Nie można potwierdzić, że nagranie jest…” i OK, kopia zostaje (1.3.87). |
| A07 | **zaliczony (rdzeń)** | Odsłuch z Dysku i wznawianie pozycji. Po przebudowie scalania (1.3.87): przesunięcie na BOOX → `state.push Published`, Motorola po otwarciu pokazuje ten sam czas **00:33** i temat `KonfB`. |
| A08 | częściowo | Skrypt desktopowy uruchomiony realnie: M4A 18 s → TXT, 4 segmenty, format `[HH:MM:SS.mmm]`, UTF-8 bez BOM, nazwa z polskimi znakami i pauzą, atomowy zapis. Fallback CPU int8 zadziałał (brak CUDA). **Jakość `small` za słaba dla polskiego** — do decyzji `medium`. Nie sprawdzono: nagranie z urządzenia (audio w pamięci wewnętrznej, adb nie odczyta) i dołączenie pary na drugim urządzeniu. |
| A09 | **zaliczony (rdzeń)** | Autołączenie jednoznacznej pary z folderu dnia, filtry `.TXT`/`.txt.gif`, duplikaty: przy podobnej nazwie (`— druga`, `(1)`, `_v2`) **nie łączymy po cichu** — dialog wyboru z czerwonym powodem. **Otwarte:** plik wygenerowany późno po nagraniu, indeksowanie treści zapisanej lokalnie przed wgraniem do chmury. |
| A10 | **zaliczony (rdzeń)** | Trzy tryby nazwy sprawdzone na urządzeniu, plik przenoszony z zachowaniem **tego samego ID** i jednego nowego rodzica (`MOVE_FILE`): **Taka jak nagranie** → `… — TestA10.txt`; **Zachowaj obecną** → `surowa-nazwa.txt`; **Własna nazwa** → `Rozmowa o budzecie.txt`. Stara kopia przy zamianie idzie do kosza (`txt.replace.trash`). Naprawione po drodze: pusty picker (`viewedByMeTime` wymagane od plików tworzonych przez API) i blokada zamiany tego samego transkryptu (kolizja nazw z zastępowanym plikiem). **Nieprzetestowane:** plik tylko do odczytu, konkurencyjne przypisanie tego samego TXT do dwóch spotkań, przerwanie po zapisie zdalnym. |
| A11 | **zaliczony (rdzeń)** | Przypisanie po `mid` (`link.mid … existing=1Sshd1ea`), baner, plik na Dysku, podgląd stron z zoomem. **Zamiana sprawdzona**: `pdf.replace old=1Sshd1ea` + `pdf.attach name=Akamai.pdf replace=true`, stara notatka w koszu, pytanie o temat z nowej nazwy. **Ograniczenie platformy:** `PdfRenderer` nie rysuje adnotacji, a tak BOOX zapisuje pismo odręczne (248 `Stamp`) — dodany wykrywacz `PdfAnnots` i baner z wyjaśnieniem + 4 testy. **Otwarte:** anulowanie w połowie, notatka usunięta z Dysku przy otwartej karcie. |
| A12 | **zaliczony** | Realny transkrypt 61 min, BOOX: akapit **855 znaków, 4 zdania** nad „Wybranymi fragmentami”, kolejność zgodna z nagraniem, bez powtórzeń. Poprawka po pierwszym przebiegu: zdania >320 znaków cięte po przecinkach (kawałki ≥80), limit akapitu 900 znaków z minimum trzech zdań. 12 testów `SummaryParagraphTest`. |
| A13 | **zaliczony** | Tryb **Treść** + „Objective” → 14 trafień; po dotknięciu karta otwiera Transkrypt, przewija do trafienia, fragment na `#DCE3CB` (kontrast 12,5:1, ramka `#77815F` 4,1:1, potwierdzone pikselowo), pasek **„Trafienie 1 z 14”**, strzałki 1→2→3, „Wyczyść filtr” chowa pasek. 13 testów `TranscriptHitsTest`. |
| A14 | częściowo | Utrata zgody Google pokazana wprost („Sesja Google wygasła…"), kolejka czeka i wznawia się po ponownym połączeniu — potwierdzone dziś. Konflikt dwóch edycji tematu — niewykonany. |
| A15 | **częściowo** | Układ i kontrast (zakładki przy 1,3; `BorderDisabled` 5,14:1), obwódka fokusu, `mergeForA11y` na kontenerach. TalkBack na MOTO: ramka fokusu chodzi po ekranie, aplikacja stabilna. **Otwarte:** ocena wypowiedzi uchem, nawigacja D-pad/TAB po liście (fokus nie wchodzi w wiersze), BOOX bez TalkBacka. |
| A16 | **zaliczony (rdzeń)** | Przypięcie → chip „Pobrano offline”; po `force-stop` i wyłączeniu WiFi karta otwiera się i gra z kopii (licznik 00:08 → 00:15 z 00:16, „Wznów od 00:15”). **Otwarte:** usunięcie kopii przy braku sieci (A06 — odmowa działa), przypięcie wielu spotkań naraz. |

## Co doszło dziś do zakresu (poza ODBIOR-E2E)

- **Rename** z biblioteki (długie przytrzymanie) — działa, sprawdzone na Motoroli.
- **Usuwanie** z potwierdzeniem, tombstone i koszem Dysku — działa na obu urządzeniach.
- **Wykrywanie usunięcia na innym urządzeniu** — „Nagranie usunięte z Dysku" + zablokowany odtwarzacz
  + „Usuń wpis", sprawdzone na Motoroli po usunięciu na BOOX-ie.

## Do sesji odbiorczej (bez tego nie ma „zaliczone")

1. A08: Whisper na M4A z urządzenia i para TXT na obu urządzeniach.
2. A02: Stop z powiadomienia, podwójny Stop, 90-minutowa sesja równoległa.
4. A12: akapit streszczenia i test cytatów na realnym TXT.
5. A15: kontrast i nawigacja klawiaturą.


## 2026-12-08 — wyniki sesji dziennej (1.3.9 → 1.3.12)

### Naprawione błędy (wszystkie z odbioru, nie z kodowania „na zapas")

| Objaw | Przyczyna | Poprawka |
|---|---|---|
| Pin bez sieci nie pokazywał żadnego komunikatu | `MeetingViewModel` nadpisywał komunikat wyjątku `null`-em, gdy repozytorium nie ustawiło `lastMessage` | fallback do istniejącego komunikatu lub „Nie udało się pobrać kopii…"; dodatkowo trwały baner zamiast snackbara (1.3.10) |
| Komunikat przy pinie brzmiał „Zmiany poczekają i wyślą się po odzyskaniu sieci" | komunikat ogólnej wysyłki dziedziczony przez `DriveException` | osobne teksty w `pin()`: brak sieci, 403, wygasła sesja (1.3.11) |
| Po przypięciu kopia grała dalej ze strumienia z Dysku | `maybeLoadPlayer` ładuje źródło raz na spotkanie, pin nie przeładowywał | `reloadPlayerSource()` po udanym pin/unpin, z zachowaniem pozycji i stanu odtwarzania (1.3.11) |
| Pod zakładką „Podsumowanie" widniał stan „Brak transkryptu" | jeden wspólny `EmptyBlock` dla obu zakładek | „Brak podsumowania" + zdanie, że powstaje z transkryptu (1.3.12) |

### Scenariusze

- **A03 — zaliczony ponownie.** Sesja 25 s (11:45:51 → 11:46:16), odzyskane 21,2 s (1060 ramek), ubytek 3,8 s ≤ 5 s.
- **A06 — rdzeń zaliczony.** Pin bez sieci: odmowa z widocznym banerem i przyciskiem OK. Pin z siecią: „Odsłuch z urządzenia". Po restarcie aplikacji przy trybie samolotowym odtwarzanie działa z pliku lokalnego (00:09 / 00:23). Unpin wymaga sieci i zatrzymanego odtwarzania — zgodnie z projektem; unpin z siecią przywraca „Odsłuch z Dysku".
- **A12 — częściowo.** Kolejność zakładek na obu urządzeniach: **Podsumowanie → Transkrypt → Notatka PDF**. Stany braku TXT i braku PDF są osobne. Cytaty i podsumowanie wymagają transkryptu — brak nagrania z TXT w tej sesji, więc część „3–5 cytatów" nadal niezmierzona.
- **A13 — częściowo.** Szukanie po temacie działa (zakładka „Temat", fraza „Ren" → spotkanie „Rename"), także bez TXT. Szukanie po treści wymaga transkryptu — bez TXT zwraca „Brak wyników" z podpowiedzią i „Wyczyść filtr". Normalizacja diakrytyków (`TextNormalizer.searchForm`) pokryta testem jednostkowym; granice zakresu dat — do sprawdzenia na danych z TXT.
- **A15 — częściowo.** Wszystkie elementy klikalne ≥ 48 dp: Motorola 21/21, BOOX 23/23 (przy 400 i 300 dpi). W skali szarości aktywna zakładka pozostaje rozpoznawalna (wypełnienie + znacznik), ale **etykiety statusów różnią się tylko tekstem** — kolor znika, więc kolor nigdy nie może być jedynym nośnikiem. Znalezisko: pływający przycisk „Nagraj" zasłania ostatni wpis listy (widać ucięte „Wznó…"); lista ma `bottom = 96.dp`, więc ostatni element da się doscrollować, ale spoczywa pod przyciskiem.
- **A16 — częściowo.** Instalacja nakładkowa 1.3.8 → 1.3.11 na BOOX-ie zachowała bibliotekę i tytuł „Rename"; na Motoroli przypięta kopia (chip „Pobrano offline") przetrwała 1.3.10 → 1.3.11. Zakładka odsłuchu i plik oczekujący w kolejce — do powtórzenia w jednym przebiegu.

### Środowisko

- BOOX Note Air5 C gubił połączenie USB w trakcie przesyłu 48 MB (`device offline` po ~3 s), mimo `svc power stayon true` i restartu tabletu. Objaw ustąpił po przełożeniu kabla: Windows w ogóle nie widział urządzenia (`Get-PnpDevice` pokazywał tylko interfejs ADB Motoroli), więc to była strona fizyczna, nie ADB.
- Wersje w sesji: 1.3.8/28 → 1.3.9/29 → 1.3.10/30 → 1.3.11/31 → **1.3.12/32** (SHA-256 `c4cfe96b24ae608b…`). Testy jednostkowe przechodzą przy każdym buildzie.

### Dopisane po 1.3.12

- **A01 — zaliczony.** Odmowa mikrofonu: systemowy dialog → odmowa → dialog aplikacji „Bez mikrofonu nie nagrasz spotkania" z przyciskami **Otwórz ustawienia** (otwiera kartę `pl.teczar.szuflada` w Ustawieniach Androida — potwierdzone `mResumedActivity … InstalledAppDetails`) i **Zamknij**. Stan nagrywania nie powstaje, licznik nie rusza. Po przyznaniu uprawnienia nagrywanie startuje normalnie (1.3.14).
- **Tytuł spotkania — ujednolicony.** Karta pokazywała „Bez tematu", gdy w bazie nie było ręcznego tematu, mimo że lista i eksport pokazywały „Rename" z nazwy pliku. Dodany `NameBuilder.displayTitle(topic, baseName)` i użyty w nagłówku karty, w tytule pozycji biblioteki i w podsumowaniu. Testy jednostkowe: `DisplayTitleTest` (4 przypadki: temat ręczny, temat z nazwy, temat biały, brak sufiksu).
- **Kombajn na komputerze — działa.** `desktop/watch_transcribe.py`: skanuje `G:\My Drive\Szuflada Test`, dla każdego `.m4a` bez aktualnego `.txt` uruchamia `whisper_transcribe.py` (model `mobiuslabsgmbh/faster-whisper-large-v3-turbo`, CPU int8), zapisuje TXT obok nagrania, loguje do `watcher.log`. Nie usuwa i nie nadpisuje nagrań; pomija pliki <1 KB i świeżo zmienione (45 s karencji).
  - Pierwsze przebiegi: 3 nagrania z 29.11 po 24–31 s każde; model ładuje się ~13 s, transkrypcja 23-s nagrania ~13 s.
  - Aplikacja **sama dołącza nowy TXT** przy wejściu w spotkanie (`autoLinkTxt`) — sprawdzone: po pojawieniu się `… — Rename.txt` karta pokazała „Wybrane fragmenty" z cytatem i znacznikiem 00:00, a biblioteka zmieniła chip z „Brak TXT" na „Transkrypt". Bez żadnego klikania w aplikacji.
  - W toku: transkrypcja nagrania 60-minutowego (29 MB) — test długiego spotkania po stronie komputera.
- **A13 — potwierdzone w UI.** Szukanie po treści działa: fraza „klucz" trafia w spotkanie „Rename" (chip „Transkrypt"), fraza bez diakrytyków „swiskach" trafia w „…na świskach…" — normalizacja `TextNormalizer` działa także w wyszukiwaniu z listy.

### A02, A08, A09 — dowody

- **A02 — zaliczony w brakującym elemencie.** Nagranie 25 s, Stop kliknięty **z powiadomienia** (nie z aplikacji): powiadomienie zniknęło (`dumpsys notification` bez wpisu 4101), pojawił się dialog tematu, plik „2026-12-08_13-18_13-18", w bibliotece wpis **00:26**, stan „Odsłuch z Dysku" (wysyłka zdążyła). Wcześniejsze 9 nagrań potwierdzało akcje Stop i Dodaj temat w treści powiadomienia.
- **A08 — zaliczony po stronie komputera.** `2026-12-07_19-44_19-45 — Rename.txt`: UTF-8 **bez BOM** (pierwsze bajty `5b 30 30 3a`), nazwa bazowa identyczna z nagraniem, znaczniki `[00:00:00.000]` i `[00:00:19.000]` w granicach 23-sekundowego audio, tekst z polskimi znakami. Uwaga: temat z diakrytykami wpisanymi z klawiatury telefonu — do powtórzenia ręcznie, bo `adb input text` nie wysyła polskich liter.
- **A09 — częściowo.** Dialog „Dołącz transkrypt z Dysku" ma nagłówek **„Ostatnie na Dysku · tylko .txt · od ostatnio otwartych"**, czyli filtruje po końcowym rozszerzeniu i sortuje po czasie otwarcia. Brak plików daje osobny stan z „Szukaj w folderze dnia"; szukanie w folderze dnia wymaga **jednoznacznego** dopasowania nazwy bazowej i przy braku mówi „Nie znaleziono jednoznacznego pliku TXT w folderze dnia". Przypadki `.TXT`, `.txt.gif`, dwóch TXT o tej samej nazwie — do wykonania na przygotowanych plikach.

### A11 — PDF z BOOX Notes (1.3.15–1.3.16) i błąd otwarty

Przebieg potwierdzony: udostępnienie PDF z Notes → „Szuflada spotkań" → okno **„Przypisz notatkę PDF"** z listą spotkań → wybór wiersza przenosi PDF do folderu dnia → pojawia się sugestia **„Temat z notatki PDF"** („Teraz: …", „Propozycja: …") z akcjami **Edytuj temat / Pomiń / Użyj nazwy PDF** → przyjęcie zmienia temat spotkania. Nazwa PDF zostaje własna („deck and tomorrow call.pdf") — zgodnie z kryterium o zachowaniu własnych nazw załączników.

Dwa błędy ergonomii naprawione po zgłoszeniu użytkownika („nie umiem tego użyć"):
- **Wiersze listy wyglądały jak zwykły tekst** — bez ramki, tła i strzałki, więc na e-inku nie było widać, że są klikalne. Teraz każdy wiersz to karta z ramką, tłem, godziną (`HH:mm–HH:mm`), czasem trwania i napisem **„Przypisz ›"**; nagłówek pyta wprost „Do którego spotkania należy ta notatka?", a „Pomiń" zmieniono na **„Nie przypisuj"**.
- **Kolejność podpowiedzi** — kandydaci są sortowani po bliskości w czasie do teraz, więc notatka z dzisiejszego spotkania trafia na górę listy.

**Naprawione po tym zgłoszeniu (1.3.23):**
- Okno „Temat z notatki PDF" czytało propozycję ze stanu przejściowego, a „Użyj nazwy PDF" z innego pola — przy rozjechaniu stanów funkcja kończyła się po cichu: temat zostawał „Bez tematu", a okno wracało po każdym otwarciu. Teraz propozycja jest przekazywana z okna wprost, a błąd zapisu pokazuje się jako komunikat, nie ginie.
- Weryfikacja po naprawie: „Użyj nazwy PDF" ustawia temat **„deck and tomorrow call"**, nagłówek karty się zmienia, a zakładka **„Notatka PDF" renderuje strony** (`Strona 1 notatki PDF`, dotknięcie pliku otwiera widok w aplikacji).

**Naprawione w 1.3.24:** ścieżka „Użyj nazwy PDF" zapisywała temat tylko lokalnie — nie wołała `applyTopic` ani przebudowy podsumowania, więc Dysk i drugie urządzenie zostawały przy starej nazwie. Teraz robi dokładnie to, co ręczna zmiana tematu.

**Weryfikacja propagacji:** zmiana tematu na Motoroli zmieniła nazwę pliku na Dysku (`… — SSyncTestdeck and tomorrow call.m4a`) i **BOOX po odświeżeniu pokazał nowy temat** — czyli kanał synchronizacji działa, brakowało tylko wywołania w tej jednej ścieżce.

**Wcześniejsza obserwacja (już nieaktualna):** zmiana tematu zrobiona na Motoroli **nie dotarła na BOOX** po odświeżeniu — tablet dalej pokazuje „Bez tematu" dla tego samego spotkania (13:18). To ta sama rodzina co A07: stan (temat/pozycja) zapisany lokalnie nie jest widoczny na drugim urządzeniu po `Odśwież`, mimo że pliki są wspólne. Do zbadania w wysyłce dokumentu stanu (appDataFolder) i w momencie, w którym drugie urządzenie go pobiera.

### A05 — ponowienie po błędzie

Nagranie z 11:45 miało stan „oczekuje na wysłanie" mimo sieci. Karta pokazała przycisk **„Ponów wysyłkę"**; po kliknięciu komunikat **„Wysyłka została zlecona ponownie."** i stan zmienił się na **„Odsłuch z Dysku"** — plik dotarł na Dysk. Kolejka nie wznawia takich operacji sama (wymagają jawnego ponowienia), co jest zgodne z projektem, ale warto rozważyć automatyczne ponowienie po powrocie sieci.

### Długie nagranie i transkrypcja na komputerze (A14/A12)

- Nagranie **60 minut** (`2026-11-30_09-31_10-31.m4a`, 29 MB) przetworzone przez watcher: **2424 s (40 min 24 s)**, czyli ok. **0,67× czasu rzeczywistego** na CPU z `int8` i modelem `large-v3-turbo`.
- Wynik: `2026-11-30_09-31_10-31.txt` — 229 linijek, znaczniki od `[00:00:00.000]` do `[00:59:15.780]`, czyli pokryte całe nagranie, nie tylko początek.
- Aplikacja po odświeżeniu **sama dołączyła** ten TXT: karta „30 listopada 2026 · 09:31–10:31" ma czas **1:00:56**, a zakładka „Transkrypt" pokazuje treść („Jeszcze mieliśmy spotkanie tutaj wewnętrznie, gdzie…").
- Wniosek: komputer radzi sobie z 60-minutowym spotkaniem bez udziału telefonu; telefon nie musi nic liczyć.

### A07 — pozycja odsłuchu między urządzeniami (nadal niezaliczony)

Przebieg: Motorola odtwarza, przewija na `00:12`, pauzuje na **`00:21`**. Po odświeżeniu na BOOX-ie to samo spotkanie pokazuje **`00:00`** — bez dialogu wyboru pozycji, czyli drugie urządzenie w ogóle nie zobaczyło nowszej propozycji.

Naprawione po drodze (1.3.25): wyjście z karty odsłuchu zapisywało pozycję nawet wtedy, gdy wynosiła **zero** — otwarcie spotkania na BOOX-ie kasowało postęp z Motoroli. Teraz zero nie jest zapisywane („nie zaczęto odsłuchu" ≠ „wróć na początek"). To była realna pułapka, ale nie tłumaczy wszystkiego: po poprawce pozycja z Motoroli nadal nie dociera.

Co jeszcze wiadomo:
- Wysyłka jest zlecona przy pauzie (`savePositionNow` → `enqueuePlaybackSync` + `syncNow`), a scalanie po stronie odbiorcy istnieje (`AppDataStore` scala pola i przy różnicy zapisuje `conflictJson`, co powinno dać dialog „Dwie pozycje").
- Temat propaguje się poprawnie (sprawdzone: zmiana na Motoroli → nowa nazwa na Dysku → nowy temat na BOOX-ie), więc kanał stanu działa — problem dotyczy konkretnie pozycji odsłuchu albo momentu pobierania stanu przez drugie urządzenie.
- Do zbadania: czy `SYNC_PLAYBACK` faktycznie wychodzi z kolejki Motoroli (kolejka nie ma logów) i czy BOOX pobiera dokument stanu po `Odśwież`, czy tylko przy starcie aplikacji.

### Inne obserwacje z tego przebiegu

- Decyzja o podpowiedzi „Temat z notatki PDF" (`USED`/`SKIPPED`) **nie synchronizuje się** — BOOX pokazuje to samo okno ponownie, mimo że na Motoroli zostało zamknięte. Wymaga wpisu decyzji do dokumentu stanu.

### A07 — przyczyna zawężona (1.3.27, build z logami)

Po dodaniu logów do pobierania stanu okazało się, że **żadne urządzenie nie widzi ani jednego dokumentu stanu na Dysku**: `state.pull docs=0` zarówno na Motoroli, jak i na BOOX-ie (`appDataFolder`, prefiks `szuflada-meeting-`).

Wniosek: pozycja odsłuchu i decyzje o podsumowaniu/PDF w ogóle nie opuszczają urządzenia — nie ma czego pobierać. Dokument stanu powstaje dopiero w `publishSnapshot`, a ta jest wołana z operacji `SYNC_PLAYBACK` w kolejce. Skoro dokumentów brak, to albo operacja nie jest przetwarzana, albo `createDocument` kończy się błędem (np. brak zakresu `appdata` w tokenie).

Do sprawdzenia w następnym kroku: log wyniku `publishSnapshot` i etapu operacji w kolejce. To jedyny brakujący element, żeby A07 ruszyło — sama synchronizacja nazw plików i tematów działa, bo idzie przez zwykłe pliki.

Uwaga: wersja 1.3.27 zawiera dodatkowe wpisy diagnostyczne (`state.pull`) w `files/diag/rec.log`; nie zmienia zachowania aplikacji.

### A07 — znaleziona i naprawiona główna przyczyna (1.3.29)

**Błąd:** lista dokumentów stanu pytała Drive o przestrzeń `drive`, a dokumenty leżą w `appDataFolder`. Zapytanie `'appDataFolder' in parents` bez `spaces=appDataFolder` **zawsze zwracało zero**, więc żadne urządzenie nigdy nie pobierało stanu — pozycji odsłuchu, decyzji o PDF, niczego.

Dowód przed poprawką: `state.pull docs=0` na obu urządzeniach, mimo że `publishSnapshot` zwracał `Conflict`, czyli dokumenty **istniały**.

Po poprawce (`DriveClient.listAll(spaces=...)` + `AppDataStore.listMeetingDocuments` z `spaces="appDataFolder"`): **`state.pull docs=32 applied=12 skipped=9 unknown=11 failed=0`** na BOOX-ie.

**Co jeszcze zostało przy A07:** w tych 32 dokumentach pozycja odsłuchu to **0** (`state.pb local=null remote=0`), bo przy konflikcie `publishSnapshot` zwraca `Conflict` i **nie zapisuje nowej pozycji** — konflikt zostaje tylko lokalnie. Efekt: BOOX dalej pokazuje 00:00 dla spotkania 13:18. Do zrobienia: rozstrzyganie konfliktu po stronie wysyłającej (albo zapis pozycji mimo konfliktu, albo pokazanie wyboru na urządzeniu, które wysyła). `unknown=11` to dokumenty spotkań, których BOOX nie ma lokalnie — ta sama historia tożsamości co przy A11.

### A07 — dalsze kroki (1.3.30–1.3.32)

Po naprawie `spaces=appDataFolder` okazało się, że dokumenty stanu **istnieją i są pobierane** (`docs=32`), ale wysyłka kończyła się `Conflict` i nic nie zapisywała. Trzy przyczyny, po kolei:

1. **Brak punktu odniesienia przy pierwszej publikacji** traktowany był jak konflikt obu stron — poprawione: przy braku `base` wygrywa nowszy zapis (`updatedAtMs`).
2. **Konflikt dotyczył tematu, nie pozycji**: dokument zapisany przed nadaniem tematu ma `topic = null`, a urządzenie miało `USER`. Każde nadanie tematu blokowało więc zapis całego dokumentu, razem z pozycją. Poprawione: **pusty temat to brak zdania** — nie konfliktuje i nie wygrywa z ustawionym.
3. Po tych dwóch poprawkach wysyłka z Motoroli zwraca **`Published`** (potwierdzone: `state.push … result=Published`) i dokument zawiera pozycję (`00:17`).

**Co zostało:** BOOX po odświeżeniu nadal pokazuje `00:00` — jego `state.pull` melduje `applied=0 skipped=21`, czyli uznaje, że ma już tę wersję dokumentu. Trzeba sprawdzić, czy Motorola nie utworzyła **drugiego dokumentu o tej samej nazwie** (rejestr wskazuje inny `fileId`) i czy `version`/`etag` po zapisie faktycznie się zmienia. To ostatni krok A07.

### A07 — stan na 1.3.34 (koniec bloku)

- Wysyłka z Motoroli: **`state.push result=Published`**, dokument zawiera pozycję (00:17).
- BOOX pobiera listę (`docs=28` po odfiltrowaniu duplikatów), ale **pomija dokument tego spotkania**: `state.skip ver=2 etag=-`. Czyli porównanie `version` nie widzi zmiany, a `etag` w liście plików jest pusty (nie jest pobierany w `FILE_FIELDS`).
- Skutek: BOOX nadal pokazuje `00:00`. Ostatni krok to **wykrywanie zmian po `modifiedTime`/`md5` albo pobranie `etag` w zapytaniu listy** — wtedy `skip` przestanie blokować nowszy stan.
- Uwaga: `etag` jest używany też przy zapisie (`writeDocument(existing, …, existing.etag)`); jeśli jest `null`, zapis idzie bez warunku — warto to sprawdzić przy tej samej poprawce.

To najkrótsza droga do zamknięcia A07: zmiana jednego warunku + pola w zapytaniu, potem powtórka: pauza na Motoroli → odświeżenie na BOOX-ie → pozycja zgodna (±2 s).

### A07 — bilans po 1.3.35

Postęp jest realny, ale scenariusz nadal nie przechodzi:

- `spaces=appDataFolder` — naprawione; BOOX widzi dokumenty (**28** po odfiltrowaniu duplikatów nazw).
- Konflikt „pusty temat vs ustawiony" — naprawiony; Motorola wysyła stan jako **`Published`** (wcześniej zawsze `Conflict` i nic nie zapisywał).
- Blokada „wersja się zgadza, pomiń" — usunięta; BOOX po odświeżeniu ma **`applied=18 skipped=0`** (wcześniej `applied=0 skipped=21`).

Co jeszcze nie działa: **w dokumentach nadal jest pozycja 0** (`state.pb remote=0`), mimo że Motorola publikowała 00:17. Najbardziej prawdopodobne: przy duplikatach o tej samej nazwie wybierana jest starsza kopia (albo zapis Motoroli trafia do innej kopii niż ta, którą czyta BOOX). Następny krok: ustalić tożsamość dokumentu po `fileId` z rejestru i **usuwać/scalać duplikaty o tej samej nazwie** przy publikacji, a nie tylko wybierać „najwyższą wersję" przy odczycie.

To już nie jest problem UI ani kontraktu — to porządkowanie dokumentów stanu na Dysku.

### A07 — 1.3.36: duplikaty zatrzymane, odczyt nadal nie trafia

- `findDocument` szukał po nazwie w przestrzeni `drive` (bez `spaces=appDataFolder`), więc **nie widział istniejącego dokumentu i przy każdym zapisie tworzył nową kopię** — stąd 32 dokumenty na ~21 spotkań. Poprawione; nowe zapisy trafiają do jednej kopii (wybór po `modifiedTime`, potem `version`, bo `version` jest napisem, nie liczbą).
- Po wgraniu: Motorola publikuje `Published` (pozycja 00:24), BOOX pobiera `docs=28 applied=18 skipped=0`, ale **karta nadal pokazuje 00:00**.
- Pozostaje wyjaśnić: dokument czytany przez BOOX ma pozycję 0 albo trafia do `unknown=10`. Następny krok: zalogować `meetingId` z nazwy dokumentu obok `state.pb` i porównać z `unknown`, a potem **usunąć istniejące duplikaty** (same zapisy nowych już nie duplikują, ale stare kopie zostały i jedna z nich jest czytana).
- Ważne: `version` w Drive to napis — wszelkie porównania liczbowe w tym miejscu trzeba robić na `modifiedTime`.

## A07 — ZALICZONY (1.3.43)

Pozycja odsłuchu przechodzi w obie strony. Zmierzone na urządzeniach:

- Motorola pauza `00:23` → BOOX po odświeżeniu **`00:22`** (`Wznów od 00:22`).
- BOOX pauza `00:13` → Motorola po odświeżeniu **`00:13`** (`Wznów od 00:13`).
- Motorola pauza `00:14` → BOOX **`00:13`**. Różnica ≤1 s, czyli w granicach tolerancji.

### Co było zepsute (cztery niezależne błędy, wszystkie w synchronizacji stanu)

1. **Zapytanie o dokumenty stanu bez `spaces=appDataFolder`.** Pliki leżą w `appDataFolder`, a `files.list` domyślnie szuka w `drive` — wynik zawsze pusty, więc **żadne urządzenie nigdy nie pobierało stanu**.
2. **Zapis treści przez `files.update` z JSON-em.** To wywołanie zmienia **metadane**, nie zawartość. Każda „udana" publikacja zostawiała dokument bez zmian — numer wersji stał w miejscu. Treść idzie przez `upload/drive/v3/files/{id}?uploadType=media`.
3. **Pusty temat (`topic = null`) traktowany jak druga wersja nazwy.** Dokument utworzony przed nadaniem tematu konfliktował z każdym późniejszym zapisem i blokował cały stan, razem z pozycją.
4. **Samo otwarcie karty podbijało znacznik czasu pozycji.** Miejscowy zapis stawał się „nowszy" od drugiego urządzenia, więc cudza pozycja nigdy nie wygrywała. Dodatkowo zaległy wpis konfliktu blokował import (`applyState` pomijał aktualizację).

### Zasada na przyszłość

Pozycja odsłuchu to nie treść — **wygrywa nowszy zapis** (`updatedAtMs`), bez okna „wybierz pozycję". Okno przy dwóch urządzeniach tylko blokowało synchronizację, bo punkt odniesienia bywał nieaktualny i spór wracał przy każdym otwarciu.

### Znane ograniczenia

- Na Dysku zostały **stare duplikaty** dokumentów stanu z dzisiejszych testów (te same nazwy, różne `fileId`); odczyt bierze najnowszy, ale warto je posprzątać.
- `unknown=10` to dokumenty spotkań, których dane urządzenie nie ma lokalnie — normalne przy dwóch urządzeniach z różną historią.

### A14 — nagranie 81 minut przetworzone (domyka lukę „90 minut")

`2026-12-02_17-50_19-12.m4a` — **81 minut**, 38 MB, transkrypcja **4639 s (77 min)**, czyli 0,95× czasu rzeczywistego. TXT pokrywa całość do `[01:21:19.160]`. Wcześniejszy pomiar 60-minutowego nagrania dał 0,67×, więc dłuższe pliki idą nieco wolniej, ale nadal poniżej czasu rzeczywistego. Wniosek: 90 minut jest w zasięgu jednego przebiegu.

### Watcher — poprawka odporności

Przebieg padł na `FileNotFoundError` dla pliku, który Drive for Desktop zdążył przemianować w trakcie listowania (`… — Rename.m4a`). `needs_transcript` łapie teraz `FileNotFoundError`/`OSError` i pomija taki plik — zmiana nazwy w trakcie przebiegu nie zatrzymuje kolejki. Watcher wznowiony i pracuje dalej (12 nagrań bez TXT w kolejce).

## A10 — przypisanie TXT (kod gotowy, 2026-12-09)

Zakres: TXT wskazany na Dysku **albo** udostępniony z innej aplikacji trafia na ekran
**„Przypisz transkrypt”**: karta pliku, trzy tryby nazwy, lista spotkań od najnowszego
i potwierdzenie (przy istniejącym transkrypcie — pytanie o zamianę).

- **Taka jak nagranie** — nazwa liczona z bieżącego tematu (`DriveNames.baseNameFor`),
  więc zmiana tematu zmienia też nazwę pliku; `nameMode = INHERIT`.
- **Własna nazwa** — walidacja: niepusta, bez znaków `\ / : * ? " < > |`, bez końcowej
  kropki, do 255 bajtów; końcówka `.txt` dopisywana, gdy jej brak.
- **Zachowaj obecną** — nazwa pliku bez zmian (`nameMode = CURRENT`).

Wykonanie: `MOVE_FILE` (`queue.enqueueMove`) — to samo ID, `addParents` = folder dnia,
`removeParents` = stare foldery. Powtórzenie po przerwaniu jest bezpieczne: kolejka
najpierw sprawdza „folder + nazwa już się zgadzają”, więc nie tworzy drugiego rodzica
ani duplikatu. Plik spoza Dysku (Share) nie ma ID, więc jest wgrywany jako nowy
(`UPLOAD_TXT`, świeże ID) — ekran mówi to wprost.

Brak uprawnień jest jawny: `capabilities/canEdit = false`, folder tylko do odczytu,
plik w koszu, brak biblioteki i konkurencyjne przypisanie (ten sam plik u innego
spotkania) dają kartę błędu po polsku. Sukces pokazuje się **tylko** po `DONE`
i potwierdzonym wpisie w bazie; stan `PENDING` mówi „zlecenie czeka w kolejce”.

Testy jednostkowe: **22/22** (`TxtAssignRulesTest`), łącznie 184/184.

### Jak sprawdzić na urządzeniu

1. Na Dysku, w folderze **poza** biblioteką, połóż `notatka.txt` z polskim tekstem.
2. W aplikacji: biblioteka → ikona „Przypisz transkrypt TXT z Dysku” (trzecia w pasku).
3. Wskaż plik → wybierz spotkanie → **Taka jak nagranie** → „Przypisz do spotkania”.
   Oczekiwane: baner „Transkrypt „… — <temat>.txt” przypisany do spotkania „…””,
   a na Dysku ten sam `fileId` z jednym rodzicem (folder dnia) i nową nazwą.
4. Powtórz dla **Własna nazwa** (np. „Rozmowa o budżecie”) i **Zachowaj obecną**.
5. Plik tylko do odczytu → karta „Brak uprawnień do pliku” i zdanie „Nic nie zostało zmienione”.
6. Ten sam TXT wskazany innemu spotkaniu → „Ten plik jest już przypisany”.
7. Przerwij sieć po potwierdzeniu → komunikat o kolejce (bez „zapisano”); po powrocie sieci
   plik ma jedną nazwę i jednego rodzica.

## Poza zakresem tego wydania (świadome odstępstwa)

| Temat | Decyzja | Powód |
|---|---|---|
| macOS (launcher + Quick Action) | **przyszłościowo**, nie teraz | Skrypty istnieją w `desktop/macos/` i mają sprawdzoną tylko składnię (`bash -n`), nigdy nie uruchamiane na Macu. Wymóg „Windows i macOS” pochodzi z `BRIEF.md` (linia 64); dla tego wydania obowiązuje Windows. |
| R8 / `isShrinkResources` / kompaktyzacja | **po odbiorze funkcji** | To jedyna zmiana, która unieważnia dowody z A01–A16: minifikacja dotyka refleksji (Workery WorkManagera, Media3 session/service, Room), więc po jej włączeniu trzeba by powtórzyć cały odbiór na BOOX-ie i Motoroli. APK 51 MB przy instalacji „z pliku” nie jest problemem, a ryzyko cichych błędów w wydaniu jest realne. |

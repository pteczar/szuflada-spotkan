# Plan testów po synchronizacji stanu (2026-12-08)

Wersja wyjściowa: **1.3.44 / 64** (SHA z `wydanie/Szuflada-spotkan.apk.sha256`).
Cel: sprawdzić to, co po naprawie A07 zostało bez dowodu — kolejność od najgroźniejszego.

## T1 — Regresja A07 na 1.3.44 (duplikaty + odczyt)

**Po co:** sprzątanie duplikatów jest nowe i może zabrać kopię, której drugie urządzenie jeszcze używa.

1. Motorola: otwórz spotkanie 13:18, przesuń na ~0:20, włącz i zatrzymaj odtwarzanie.
2. Sprawdź log Motoroli: `state.write` (wersja rośnie) oraz `state.dedupe trashed=…` — jeśli są, duplikaty zostały odesłane do kosza.
3. BOOX: odśwież, otwórz to samo spotkanie.

**Zaliczone, gdy:** BOOX pokazuje pozycję z Motoroli (±2 s) i nie ma błędu odczytu.

## T2 — Konflikt tematu: czy użytkownik widzi wybór

**Po co:** w logach było `conflicts=5`, a okna wyboru nigdy nie widziałem. Wpis konfliktu bez okna = slepa uliczka.

1. BOOX: wyłącz sieć (`svc wifi disable`, `svc data disable`).
2. BOOX: zmień temat spotkania 13:18 na „Test konfliktu B".
3. Motorola: zmień temat tego samego spotkania na „Test konfliktu A" i poczekaj na wysyłkę.
4. BOOX: włącz sieć, odśwież.

**Zaliczone, gdy:** pojawia się okno wyboru (miejscowy/zdalny temat) albo świadomie przyjęta reguła „wygrywa nowszy" — ale wtedy musi być widoczne, że temat się zmienił.
**Nie zaliczone, gdy:** temat zostaje stary i nic nie informuje użytkownika.

## T3 — A05: kolejka wysyłki bez „Ponów wysyłkę"

**Po co:** dwie pozycje wisiały „oczekuje na wysłanie" mimo sieci; przyczyna nieustalona.

1. Motorola: nagraj 20 s spotkania, zakończ.
2. Nie dotykaj ekranu 3 minuty.
3. Sprawdź, czy pozycja sama przeszła na wysłaną i czy plik jest na Dysku.

**Zaliczone, gdy:** wysyłka rusza sama w ≤2 min. **Nie zaliczone:** trzeba klikać „Ponów wysyłkę".

## T4 — PDF w drugą stronę

**Po co:** generowanie i udostępnianie PDF-a z aplikacji nigdy nie było sprawdzone end-to-end.

1. Motorola: spotkanie z transkryptem → wygeneruj notatkę PDF.
2. Udostępnij ją (share) na dowolną aplikację (np. Files/Gmail).
3. Sprawdź, czy plik ma treść, nie jest pusty i ma sensowną nazwę.

**Zaliczone, gdy:** PDF otwiera się i zawiera transkrypt/podsumowanie.

## T5 — A12/A13: wyszukiwanie w treści

1. W spotkaniu z transkryptem wpisz w wyszukiwaniu frazę, która na pewno jest w tekście (np. „kurwa" z nagrania 81-minutowego).
2. Sprawdź, czy wynik prowadzi do właściwego miejsca (czas).

**Zaliczone, gdy:** trafienie pokazuje fragment i czas.

## T6 — A14: długie nagranie na urządzeniu

1. Sprawdź w aplikacji spotkanie 81-minutowe (`2026-12-02_17-50`): czy karta pokazuje ~1:21 oraz czy transkrypt jest podpięty po odświeżeniu.

**Zaliczone, gdy:** czas trwania zgadza się z plikiem, transkrypt widoczny bez ręcznego dodawania.

## Czego ten plan NIE obejmuje

- Testu 90-minutowego nagrania „na żywo" (trwa dłużej niż sesja; mamy dowód z komputera).
- macOS (brak sprzętu).
- Kontrastu przycisku nieaktywnego (A15) — poprawka wizualna, nie funkcjonalna.

---

## Wyniki (2026-12-08, po czyszczeniu, wersja 1.3.45 / 65)

### T1 — ZALICZONY
Świeża instalacja, oba urządzenia podpięte do nowego folderu `Szuflada Test`:
- Motorola nagrała 00:53, temat „Czysty", plik na Dysku: `2026-12-08_15-32_15-33 — Czysty.m4a` (443 kB).
- Watcher: transkrypcja w 32 s, TXT obok nagrania, aplikacja podpięła go po odświeżeniu.
- Motorola: pauza na `00:35` → BOOX po odświeżeniu: **„Wznów od 00:35"**. Pozycja przechodzi na czystych danych.

### T2 — ZALICZONY (1.3.53)
Przebieg: BOOX offline (`cmd wifi set-wifi-enabled disabled`), zmiana tematu na „KonfliktB3"; Motorola zmienia na „KonfliktA3" i wysyła; BOOX wraca do sieci i odświeża.

Wynik: **żadnego okna wyboru**. BOOX opublikował swoją nazwę i nadpisał zdalną — Motorola po odświeżeniu pokazuje „KonfliktB3", a „KonfliktA3" zniknęło bez śladu. `state.pull conflicts=0`.

To jest realna wada: dwie osoby zmieniają nazwę, jedna znika po cichu. Okno `To urządzenie / Drugie urządzenie` w `MeetingScreen` istnieje, ale nigdy się nie odpala, bo konflikt nie zostaje wykryty przy publikacji (punkt odniesienia bywa równy zapisowi miejscowemu).

**Do naprawy:** publikacja musi najpierw porównać stan zdalny z ostatnio zastosowanym i przy różnicy pokazać wybór, zamiast nadpisywać. Alternatywa prostsza i uczciwa: trwały komunikat „temat zmienił się na innym urządzeniu — dotknij, aby wczytać".


#### Co zostało zrobione pod T2

1. **Konflikt tematu jest wykrywany i zapisywany** — `state.conflict … {"topic":{"local":…,"remote":…}}`.
   Wcześniej merge nie widział sporu, bo punkt odniesienia bywał równy zapisowi miejscowemu.
2. **Baner „Temat zmieniono na innym urządzeniu" + „Było: <nazwa>"** z przyciskami **Cofnij** / **OK**.
   Potwierdzone na BOOX-ie: baner pokazał „Było: FinalA", `Cofnij` przywrócił nazwę, baner zniknął,
   komunikat „Przywrócono nazwę: FinalA", a zmiana poszła na Dysk (`Published`).
3. **Nierozstrzygnięty konflikt nie jest już kasowany** przez pobranie stanu — wcześniej jedno odświeżenie
   usuwało ślad sporu i okno nigdy się nie pokazywało.
4. **Okno „Dwie pozycje odsłuchu" zostaje przy pozycjach** — dla tematu używa się banera, bo tamto okno
   mówiłoby o sekundach przy sporze o nazwę.

Znane ograniczenie: zdalny odczyt bywa nieświeży (log pokazał `after=SporA`, gdy na Dysku było już „FinalA"),
więc opis „Było:" może pokazać wartość sprzed jednej zmiany. Wpis nie kłamie co do faktu nadpisania,
ale bywa o krok opóźniony.

### T3 — ZALICZONY (1.3.53)

Nagranie 44 s → plik na Dysku w ~30 s bez dotykania „Ponów wysyłkę" (wcześniej pozycje wisiały mimo sieci).
Przy okazji wykryty i naprawiony błąd: **nazwa pliku nie zawierała tematu nadanego po stopie**, bo nazwę
liczono w chwili zlecenia wysyłki. Teraz liczy się z aktualnego tematu: `2026-12-08_16-42_16-43 — NazwaTest.m4a`.


### T2 — decyzja projektowa (druga opinia: gemini-4-neon)

Neon rozłożył to na dwa różne zjawiska i to jest sedno:

1. **Edycja sekwencyjna** (urządzenie B pobrało stan A i potem zmieniło) — **nie jest konfliktem**.
   Modal przy każdej takiej zmianie zepsułby UX. Ale „przegrany nie wie, że przegrał" jest realnym problemem.
   Rozwiązanie: nieblokujący baner — „Temat zmieniony na [tablet] (było: X)" + **Cofnij**.
2. **Prawdziwy konflikt** (obie strony zmieniły, nie widząc się) — tu okno wyboru ma sens, ale tylko wtedy,
   gdy pole jest lokalnie „brudne" (`dirty = true` od ostatniego udanego syncu).

Konkretne zalecenia, które przyjmuję:

- **Per pole: `{value, updatedAtMs, deviceId, fieldRev}`** zamiast jednego `revision` dla całości — ~20 linii,
  a edycja tematu na telefonie i podsumowania na tablecie przestają wchodzić sobie w drogę.
- **CRDT / vector clocki odrzucone** — przy 2 urządzeniach i 4 polach tekstowych to koszt bez zysku.
- **Powrót po długim offline = pełny re-merge**, nie odtwarzanie kolejki operacji (kolejka się rozjeżdża).
- **Nazwa pliku jest polem pochodnym** — nigdy nie uczestniczy w konflikcie, generowana z tematu.
- **Zapis JSON przed przemianowaniem pliku**, nigdy odwrotnie.
- **Ryzyko, którego nie widać z UI: wyścig zapisu.** Drive v3 nie gwarantuje atomowego locka, `If-Match` bywa
  ignorowany przy uploadzie treści. Po zapisie trzeba sprawdzić, czy `version` wzrosło dokładnie o 1; jeśli nie
  — ponowny odczyt i re-merge. (To tłumaczy część dzisiejszych cudów z „Published" bez zmiany treści.)
- **Zegary:** tablet e-ink po długim offline potrafi mieć przesunięty czas, a LWW pozycji odsłuchu zależy od
  zegara — przy dużym rozjeździe warto odrzucać `updatedAtMs` z przyszłości.
- **Błędy, które MUSZĄ być widoczne:** wygasła autoryzacja, brak miejsca (ryzyko utraty nagrania), nierozwiązany
  konflikt, trwały błąd wysyłki audio („nagranie tylko lokalnie"), brak pliku audio przy spotkaniu.
- **Do logu:** brak sieci, timeouty, 5xx/429, wyścig zapisu JSON, pominięte sanity guardy.

Do zrobienia po spotkaniu: pole `dirty` + `fieldRev` w stanie, baner „zmieniono na innym urządzeniu" z cofaniem,
weryfikacja `version+1` po zapisie.

### T4 — NIE DOTYCZY (źle sformułowany w planie)

Aplikacja **nie generuje** PDF-ów. Sekcja „Notatka PDF" przyjmuje plik z Dysku albo notatkę udostępnioną
z BOOX Notes (A11) — w kodzie nie ma `PdfDocument`, eksportu ani `ACTION_SEND` w UI. Eksport PDF/maila
z opcją „Zabawne nazwy" opisuje osobny dokument `FEATURE-UCZESTNICY-I-MAIL.md`, czyli osobna, jeszcze
niezaimplementowana funkcja. Test „wygeneruj PDF z aplikacji" nie miał czego sprawdzić — usuwam go z planu
jako błędne założenie, nie jako porażkę.

### T5 — ZALICZONY

Wpisanie frazy w „Szukaj w treści transkryptów" filtruje bibliotekę do spotkań, których transkrypt zawiera
szukaną treść (sprawdzone na nagraniu 46 s: filtr zawęził listę do jednego spotkania). Karta pokazuje transkrypt
z czasem (`00:00 — Dziękuję.`) oraz sekcję „Wybrane fragmenty".
Zastrzeżenie: nie sprawdzałem podświetlania trafienia w długim transkrypcie — przy krótkim nagraniu nie ma
czego wyróżniać.

### T6 — NIEROZSTRZYGNIĘTY

Po wyczyszczeniu danych 81-minutowe nagranie nie jest już w bibliotece (leży w `Szuflada Test — ARCHIWUM`).
Dowód z komputera zostaje: 81 min → 4639 s transkrypcji (0,95×). Test „na urządzeniu" wymaga ponownego
nagrania tej długości — do zaplanowania osobno.

### Regresja po zmianach — ZALICZONA (1.3.54)

Po wszystkich poprawkach sprawdzone od nowa:
- BOOX po odświeżeniu widzi wszystkie spotkania (`NazwaTest`, `TestKolejki`, `FinalA`).
- Motorola pauzuje na `00:29` → BOOX pokazuje **`Wznów od 00:29`**.
- Wykryta i naprawiona regresja własna: zachowanie wpisu konfliktu (dla banera) blokowało import pozycji —
  BOOX został na `00:00` mimo świeżego stanu. Teraz pozycja zawsze wchodzi z Dysku, a spór o temat żyje
  osobno w komunikacie na karcie.

### T2 — co jeszcze zostało (znalezione na końcu)

Ostatni przebieg na 1.3.54 dał BOOX-owi „Published" **bez konfliktu** i bez banera, choć oba urządzenia
zmieniły temat niezależnie. W logu nie ma `state.conflict` ani `notice.put`, a wcześniej przy identycznym
układzie konflikt się pojawiał.

Wspólna przyczyna obu objawów (brak konfliktu i mylące „Było:") to **nieświeży odczyt dokumentu stanu**:
- raz odczyt zwrócił `FinalA`, gdy na Dysku było już `Final2A` (log `after=SporA` przy `FinalA` na Dysku),
- przy takim odczycie merge widzi „zdalny się nie zmienił" i po cichu bierze miejscowy, więc konflikt nie powstaje.

Do sprawdzenia w następnej sesji, w tej kolejności:
1. Zalogać przy każdym `state.push`: `fileId`, `version`, `modifiedTime` i skrót treści dokumentu, który
   aplikacja właśnie przeczytała. Porównać z tym, co jest na Dysku (Drive for Desktop pokazuje `modifiedTime`).
2. Sprawdzić, czy dla spotkania istnieją **dwie kopie dokumentu o tej samej nazwie** — odczyt bierze najnowszą
   po `modifiedTime`, ale jeśli Drive zwraca listę z opóźnieniem, „najnowsza" może być stara.
3. Dopiero potem ruszać logikę konfliktu — bez świeżego odczytu żadna reguła nie zadziała poprawnie.

### T2 — diagnoza końcowa (17:05, 1.3.55)

Log `state.pub` z momentu wysyłki: `ver=14 mt=2026-12-08T15:55:16Z remoteTopic=Final2B localTopic=Final2B baseTopic=Final2B`.
Czyli w chwili wysyłki **wszystkie trzy wartości były już takie same** — nie było czego rozstrzygać.

To domyka zagadkę: nie chodzi o nieświeży odczyt, a o **kolejność**. Kolejka wysyłki startuje sama, gdy tylko
wróci sieć, i publikuje miejscowy stan, **zanim** zdąży pobrać cudzy. Dwa urządzenia robią to niezależnie,
więc wynik zależy od tego, kto zapisze ostatni — a konflikt pojawia się tylko wtedy, gdy odczyt w trakcie
wysyłki zdąży zobaczyć cudzy zapis.

**Wniosek do wdrożenia (następna sesja):** jeden „tick" synchronizacji zamiast dwóch niezależnych ścieżek:
1. pobierz wszystkie dokumenty stanu,
2. scal (3-way) w pamięci,
3. wypchnij **jedną** scaloną wersję na spotkanie,
4. dopiero potem renaming plików i publikacja podsumowania.

Dopóki pobieranie i wysyłanie są rozdzielone, każda reguła konfliktu będzie działać losowo — zależnie od tego,
co zdąży przeczytać wysyłka.

---

## T2 — ZALICZONY (1.3.62 / 82), dowód z urządzeń

Scenariusz: BOOX offline zmienia nazwę na `AAA`, Motorola zmienia na `BBB` i publikuje, BOOX wraca do sieci.

Co pokazały urządzenia i logi:

| Krok | Dowód |
|---|---|
| Wykrycie sporu | `state.pull … conflicts=1`, `state.conflict {topic:{local:AAA, remote:…}}` |
| Nazwa miejscowa NIE ginie | karta BOOX pokazuje `AAA`, baner: „Ta nazwa jest inna na drugim urządzeniu / Tam: Final2B” |
| Wysyłka wstrzymana | `state.push … result=Conflict` — nic nie nadpisane po cichu |
| Wybór człowieka | przyciski **Użyj tamtej** / **Zostaw moją** |
| Skutek wyboru | `Wczytano nazwę z Dysku: Final2B`, temat na karcie `Final2B`, baner znika |
| Publikacja wyboru | `state.push … result=Published` |
| Druga strona | Motorola dostała ten sam baner, po „Użyj tamtej” zbiegła do `Final2B` |

Poprawki, które to umożliwiły:
1. **Konflikt tematu nie wpisuje zdalnej nazwy do bazy** — `merge.state` był aplikowany mimo sporu, więc
   miejscowa nazwa ginęła, choć log pokazywał konflikt. Teraz przy sporze do bazy idzie miejscowa, a zdalna
   czeka na decyzję.
2. **Przy sporze nie ruszamy punktu odniesienia** (`saveRegistry` pominięty) — inaczej następna wysyłka uznawała
   miejscową nazwę za uzgodnioną i nadpisywała cudzą bez pytania.
3. **Zapisany konflikt tematu przeżywa odświeżenie** — `applyState` czyści `conflictJson` przy imporcie pozycji,
   co zabijało przyciski (wybór nie miał czego rozstrzygnąć). Konflikt tematu jest zachowywany.
4. **Baner ma dwie wersje**: `CONF` („inna na drugim urządzeniu”, wybór) i `SEQ` („zmieniono na innym
   urządzeniu”, cofnięcie). Filtr pokazywania zależy od rodzaju — wcześniej porównywał złą wartość.
5. **Nieudany wybór jest widoczny** — „Nie udało się wczytać nazwy z Dysku…”, zamiast fałszywego „Wczytano”.

### Co nadal jest nieustalone

Punkt odniesienia („base”) bywa zanieczyszczony, więc po rozstrzygnięciu konfliktu kolejna zmiana jednej strony
może nadpisać wybór drugiej bez nowego sporu (`base == remote` → „to miejscowa jest zmianą”). To ten sam
problem porządkowy, co wcześniej: pobieranie i wysyłka nie są jednym cyklem. Do zrobienia osobno.

### Znalezione po T2: duplikat nagrania na Dysku (główny powód „skaczących" nazw)

Odczyt biblioteki Motoroli (`refresh.mid`) pokazał **dwa pliki audio dla jednego spotkania**:

```
2026-12-08_16-42_16-42 — Final2B.m4a = 1wF_uEYk / fe35fcfd / AUDIO
2026-12-08_16-42_16-42 — Baza.m4a    = (drugi, ta sama godzina)
```

Oba niosą to samo `mid`, a różne nazwy. Import czyta temat z nazwy pliku, więc karta raz pokazuje
`Final2B`, raz `Baza` — zależnie od tego, który plik wygra w skanie. To wyjaśnia całe dzisiejsze
„skakanie" nazw i część konfliktów, które wyglądały na błąd scalania.

Do naprawy w następnej kolejności:
1. `applyTopic` musi przemianowywać **wszystkie** pliki z danym `mid`, także te niepowiązane w bazie
   (dziś plan bierze się z wierszy DB, więc osierocona kopia zostaje pod starą nazwą).
2. Wysyłka nie może utworzyć drugiego audio dla spotkania, które już ma `mid` — sprawdzać przed `reserveFileId`.
3. Sprzątanie: przy odświeżeniu jeśli dla `mid` są dwa audio, zostawić nowsze, starsze oznaczyć/posprzątać.

### Reguła czasu dla tematu (1.3.63)

Scalanie tematu nie patrzyło na `topicUpdatedAtMs` — tylko na punkt odniesienia, więc starsza zmiana mogła
nadpisać nowszą po dowolnym zanieczyszczeniu bazy. Teraz: różnica > 2 s → wygrywa nowsza, poniżej → konflikt
i decyzja człowieka (zabezpieczenie przed rozjechanymi zegarami e-inku).

### Zmiana nazwy nie dochodzi do Dysku — NOWY BŁĄD, otwarty (1.3.66)

Objaw: zmiana tematu w aplikacji działa lokalnie (karta pokazuje nową nazwę), ale pliki na Dysku zostają
pod starą. Dowód z 1.3.66: `topic.apply id=fe35fcfd base=2026-12-08_16-42_16-43 — Dia rows=3 plan=2
modes=AUDIO:INHERIT,SUMMARY:INHERIT,TXT:CURRENT` — plan jest budowany (2 pliki do przemianowania),
a na Dysku nadal `2026-12-08_16-42_16-42 — Baza.m4a` i `.podsumowanie.md`.

Czyli wejście do `applyTopic` działa, a psuje się **wykonanie operacji `APPLY_TOPIC` w kolejce**
(`UploadQueue.applyTopic`): brak wpisu `state.push`, brak zmiany nazwy. Do sprawdzenia w tej kolejności:
1. Czy operacja `APPLY_TOPIC` trafia do `operation` (log w `enqueueApplyTopic`).
2. Czy `processDue` ją widzi (`due(now)` — czy `nextAttemptAtMs` nie jest w przyszłości).
3. Czy nie kończy się `Outcome.Failed` na kolizji nazw — Motorola ma inny `baseName`
   (`…16-42_16-43`) niż plik na Dysku (`…16-42_16-42`), więc kolizja jest realna.
4. Czy `queue.processDue()` w ogóle startuje po zmianie tematu (brak sieci? brak uprawnień?).

Uwaga dodatkowa: to samo nagranie ma na Dysku **dwie różne nazwy bazowe** (`16-42_16-42` i `16-42_16-43`),
co potwierdza problem duplikatów opisany wyżej.

Wycofane: próba przemianowania w `applyTopic` także plików spoza bazy (lista folderu) — po niej nazwy
przestały dochodzić jeszcze bardziej, więc wróciłem do wersji z planem z bazy i osobnym logiem `topic.apply`.

### ROZWIĄZANE: zmiana nazwy nie dochodziła do Dysku (1.3.69 / 89)

Przyczyna była w zapytaniu o kolejkę: `ORDER BY createdAt LIMIT 20` — przy zaległości 20+ wysyłek
(`UPLOAD_SUMMARY`, `UPLOAD_AUDIO`) operacja `APPLY_TOPIC` **nigdy nie wchodziła do partii**.
Stąd „zmiana działa lokalnie, plik na Dysku zostaje pod starą nazwą”.

Poprawka: priorytet w SQL —
`ORDER BY CASE type WHEN 'APPLY_TOPIC' THEN 0 WHEN 'SYNC_PLAYBACK' THEN 1 WHEN 'MOVE_FILE' THEN 2 ELSE 3 END, createdAt`.

Dowód z urządzenia po zmianie:
- `topic.exec id=fe35fcfd plan=2` (wcześniej tylko `topic.enqueue`, nigdy `exec`),
- na Dysku `2026-12-08_16-42_16-43 — SqlPrio.m4a` i `… — SqlPrio.podsumowanie.md`,
- stary `… — Baza.m4a` zniknął (przemianowany w miejscu, nie skopiowany).

Zostaje do sprzątnięcia osobno: `2026-12-08_16-42_16-42 — Baza.txt` — plik należy do drugiej, zdublowanej
nazwy bazowej tego samego nagrania (patrz sekcja o duplikatach).

### T2 — wariant „Zostaw moją”: konflikt NIE wystąpił, nazwa nowsza została cofnięta (23:2x, 1.3.71)

Przebieg: oba urządzenia na `SqlPrio` → BOOX offline zmienia na `WariantB` → Motorola zmienia na `WariantM`
i publikuje (`state.push result=Published`) → BOOX włącza sieć i odświeża kartę.

Oczekiwane: konflikt (obie strony zmieniły) → baner → „Zostaw moją”.
Faktycznie: `state.pull … conflicts=0`, baner się nie pojawił, a na BOOX-ie zostało `WariantB`.

Logi wyjaśniają dlaczego:
```
BOOX state.pub id=fe35fcfd fid=11lMWIr ver=80 mt=…22:21:39Z remoteTopic=SqlPrio localTopic=WariantB baseTopic=WariantB
BOOX state.write … ver=81
MOTO state.pub id=fe35fcfd fid=11lMWIr ver=76 mt=…22:15:12Z remoteTopic=SqlPrio localTopic=SqlPrio baseTopic=SqlPrio
```

Dwa fakty:
1. BOOX w chwili publikacji czytał dokument z `remoteTopic=SqlPrio` — czyli **zmiana `WariantM` z Motoroli
   zniknęła z dokumentu**, wypchnięta innym zapisem całego stanu.
2. `baseTopic` na BOOX-ie był już `WariantB` **przed** publikacją, więc scalanie uznało miejscową nazwę za
   uzgodnioną i nie miało czego zgłosić.

Wniosek: dopóki każdy zapis wysyła **cały** stan z lokalnego, możliwie nieświeżego obrazu, ostatni zapisujący
wygrywa, a spór nie powstaje — bo w chwili scalania obie strony widzą już swoją wartość jako bazę.

Do zrobienia (kolejny blok, nie kosmetyka):
- jedno przejście sync: pobierz → scal → wypchnij **jedną** scaloną wersję → rename/podsumowanie, bez
  osobnych ścieżek publish/pull;
- punkt odniesienia (`baseTopic`) aktualizować **tylko** po potwierdzonym zapisie scalonej wersji, nigdy po
  lokalnej zmianie;
- publikować pole tylko wtedy, gdy faktycznie różni się od odczytanego dokumentu (per pole `updatedAtMs`),
  zamiast wysyłać cały dokument z lokalnego obrazu.

### Przebudowa zapisu stanu (1.3.72 / 92, potem 1.3.73 / 93) — 23:2x–23:4x

Trzy zmiany w ścieżce publikacji, wszystkie z powodu wcześniejszego cichego cofnięcia `WariantM`:

1. **Świeży odczyt tuż przed zapisem** (`state.fresh`) — między odczytem a zapisem drugie urządzenie mogło
   dopisać zmianę; zapis „z pamięci” cofał ją bez śladu.
2. **Brak zapisu bez zmian** (`state.noop`) — dokument nie jest przepisywany, gdy scalony stan równa się temu,
   który już leży na Dysku. Potwierdzone: `state.noop id=fe35fcfd ver=86`, `ver=91`.
3. **Zmiana nazwy publikuje stan** — `applyTopic` w kolejce tylko przemianowywał pliki, a dokument stanu pisała
   dopiero synchronizacja odsłuchu (`syncPlayback`). Do tego czasu drugie urządzenie widziało nową nazwę pliku,
   ale nie nowy temat. Teraz `applyTopic` kończy się `publishSnapshot` (`topic.pub.conflict` przy sporze).

Dodatkowo pobieranie przed wysyłką obejmuje teraz `APPLY_TOPIC`, nie tylko `SYNC_PLAYBACK`.

**Zbieżność działa:** po instalacji 1.3.72 oba urządzenia pokazały `WariantB` bez banera, a Motorola
zapisała `state.noop` zamiast przepisywać dokument.

**Otwarte (do sprawdzenia po powrocie właściciela):** po przebiegu `OffB`/`OffM` BOOX w logu publikacji
miał `localTopic=OffM`, ale karta i lista pokazywały `OffB` — trzeba ustalić, czy to nieodświeżony ekran,
czy inny wiersz tego samego spotkania (w bazie bywały dwa wpisy o tej samej godzinie). Do sprawdzenia
`state.doc` dla `fe35fcfd` na BOOX-ie: brak wpisu w tej partii (dokument pominięty jako `unknown`).

### Kolejny przebieg T2 (1.3.74 / 94) — postęp i nowa blokada

Stan przed testem: oba urządzenia zbiegły się na `OffB`; Motorola dostała baner
„Temat zmieniono na innym urządzeniu” (SEQ) — czyli nadpisanie **nie jest już ciche**.

Przebieg: BOOX offline → `TestB`; Motorola → `TestM` i publikuje
(`state.pub … remoteTopic=OffB localTopic=TestM …`, `state.push result=Published`); BOOX włącza sieć.

Co zadziałało:
- `topic.base id=fe35fcfd now=…` — kolejka **najpierw scala**, potem liczy nazwy z aktualnego tematu,
- `topic.exec plan=3` — przemianowane trzy pliki (audio, podsumowanie, txt),
- `state.push result=Published`,
- baner „Temat zmieniono na innym urządzeniu / Było: TestB” — zmiana jest widoczna.

Co nie zadziałało: zamiast `TestM` na BOOX-ie pojawiło się **`Final2B`**, i pod tę nazwę zostały
przemianowane pliki na Dysku (`…16-42_16-42 — Final2B.m4a/.txt/.podsumowanie.md`).
Czyli scalał z **nieaktualną kopią dokumentu stanu** — dla tego `mid` na Dysku leży więcej niż jeden
dokument (`1upPcQ3S`, `1_MK98Yo`, `11lMWIr`), a każde urządzenie czyta inny.

Następny krok (blokuje dalsze testy T2): **jeden dokument stanu na spotkanie**.
1. Przy odczycie wybrać najnowszy po `modifiedTime`, a nie pierwszy znaleziony.
2. Po udanym zapisie przenieść do kosza pozostałe kopie z tym `mid` (starsze).
3. Wypisać w logu `state.dedupe mid=… keep=… trash=…`, żeby było widać, co zostało zamknięte.

### T2 — DZIAŁA (1.3.76 / 96, SHA `35cdb34f58d9ef71`)

Łańcuch, który w końcu jest spójny — zmiana nazwy na Motoroli:

```
topic.base id=fe35fcfd now=2026-12-08_16-42_16-43 — Czy…     ← nazwa liczona z AKTUALNEGO tematu
topic.exec id=fe35fcfd plan=2                                 ← pliki przemianowane
state.pub … remoteTopic=Final2B localTopic=Czysty1            ← scalanie widzi cudzą wartość
state.push result=Published
```

Na Dysku: `2026-12-08_16-42_16-43 — Czysty1.m4a` i `.podsumowanie.md`.
BOOX po odświeżeniu: temat `Czysty1` (przyjął nowszą zmianę) + baner „Temat zmieniono na innym
urządzeniu / Było: TestB” z `Cofnij` — czyli nadpisanie jest widoczne i odwracalne.

Trzy poprawki, które to dały:
1. **nazwa pliku liczona z tematu, nie z zapamiętanej `baseName`** — stara nazwa bazowa wracała przy
   każdej wysyłce i cofała świeżą zmianę (`DriveNames.baseNameFor`),
2. **kolejka scala przed przemianowaniem** — zlecenie nie niesie już nazwy sprzed kilku minut
   (`topic.base` pokazuje nazwę z bazy po scaleniu),
3. **najnowsza kopia dokumentu stanu** — rejestr mógł wskazywać starszą kopię, więc urządzenie czytało
   stan sprzed zmiany (`state.newer`).

Otwarte: wariant „Zostaw moją” (CONF) — przy nowszej regule czasu konflikt powstaje tylko przy remisie
(różnica < 2 s), więc do sprawdzenia trzeba dwóch zmian w tej samej sekundzie albo cofniętego zegara BOOX-a.

### Próba „Zostaw moją” — remis nie został trafiony (1.3.76 / 96, 00:00:58)

Metoda: oba urządzenia na `Czysty1`, dialogi przygotowane (BOOX `ZostB`, Motorola `ZostM`),
zapis w tej samej sekundzie (`date` = 00:00:58).

Wynik: BOOX dostał baner **SEQ** „Temat zmieniono na innym urządzeniu” (czyli uznał zmianę Motoroli
za nowszą), a nie okno wyboru. `ZostM` na Motoroli, `ZostB` zostało na BOOX-ie do czasu scalenia.

Wniosek: różnica czasów wyszła większa niż 2 s — dwa `adb shell input tap` idą jeden po drugim
z narzutem ~1–2 s, więc „ta sama sekunda” nie znaczy „ten sam milisekundowy zakres”.

Do sprawdzenia „Zostaw moją” jutro, jednym z dwóch sposobów:
1. **hak debugowy**: w buildzie testowym przycisk „wymuś remis” ustawiający `topicUpdatedAtMs` na wartość
   z dokumentu — najpewniejsze, bo nie zależy od zręczności,
2. **test jednostkowy na `merge`**: dwa różne tematy z tą samą pieczęcią → `conflict.topic != null`,
   plus jednostkowy test `resolveConflict(useLocal = true)` na wierszu z `conflictJson`.

Uwaga: sama gałąź UI „Zostaw moją” była już raz kliknięta wcześniej (1.3.62, gdy konflikt powstawał
jeszcze przy `base == null`) — ale po zmianie reguły czasu nie została powtórzona.

## Blok 2026-12-09 (rano) — reguła czasu jako kod + porządki

### Reguła sporu w osobnym obiekcie (1.3.77 / 97, SHA `cddab4ad2720c376`)

`TopicMergeRule.decide(...)` w `drive/TopicMergeRule.kt` — jedno miejsce, które mówi, kto wygrywa temat:
nowsza pieczęć wygrywa, pusty temat to „brak zdania”, a różnica mniejsza od 2 s to remis (ASK).
`AppDataStore.merge` korzysta z tej reguły zamiast własnego `when`.

Testy jednostkowe `TopicMergeRuleTest`: **7/7**, pokrycie:
- nowsza zmiana zdalna / miejscowa → wygrywa odpowiednia strona,
- ten sam czas → `ASK`,
- różnica 1,5 s → `ASK`, 2,1 s → rozstrzyga,
- puste pole → brak zdania (obie strony),
- ta sama nazwa → brak sporu.

To domyka brakujący dowód na remis: reguła jest sprawdzona testem, a nie „na oko”.

### Nazwa bez plików też jedzie na Dysk (1.3.78 / 98, SHA `5f6d5147fa59b878`)

`applyTopic` przy pustym planie kończył się po cichu. Teraz publikuje stan, więc spotkanie bez plików
na Dysku też przekazuje temat drugiemu urządzeniu.

### Dowód z urządzenia (BOOX, 1.3.78)

```
topic.base id=f4935ae1 now=2026-12-08_16-38_16-38 — Bez…
topic.exec id=f4935ae1 plan=3
state.pub  … remoteTopic=TestKolejki localTopic=BezPlikow
state.write fid=1X9cMs-k ver=9
state.push result=Published
```
Na Dysku: `2026-12-08_16-38_16-38 — BezPlikow.m4a`, `.txt`, `.podsumowanie.md`.

### Remis działa (1.3.79 / 99, SHA `b7536d30c7e6b20c`)

Dwa zapisy tematu w tej samej sekundzie (`12:00:20`, oba `input tap` w jednym poleceniu):

```
MOTO state.pub … remoteTopic=StarB localTopic=StarM baseTopic=StarM
MOTO state.conflict id=f4935ae1 what={"topic":{"local":"StarM","remote":"StarB", …}}
MOTO state.push result=Conflict
```

Czyli przy różnicy poniżej 2 s scalanie **pyta człowieka** (`ASK`), a nie rozstrzyga po cichu — to jest
dokładnie ta gałąź, której brakowało. Reguła ma dodatkowo 7 testów jednostkowych.

### Znalezione i naprawione przy okazji

**Baner sporu nie pojawiał się, bo ścieżka publikacji zapisywała spór jako zwykłą „zmianę z drugiej
strony” (`KIND_SEQ`).** Baner SEQ jest filtrowany, gdy poprzednia nazwa równa się obecnej — a przy sporze
lokalna nazwa zostaje, więc komunikat znikał. Teraz konflikt zapisuje `KIND_CONF`, czyli wersję
„Ta nazwa jest inna na drugim urządzeniu” z przyciskami **Użyj tamtej / Zostaw moją**.

Do potwierdzenia na urządzeniu po wgraniu 1.3.79 na Motorolę (w trakcie nagrania nie instalowałem —
przerwałoby T6).

## T6 — ZALICZONY na urządzeniu (1.3.80, 2026-12-09)

Nagranie **59 min 41 s** na Motoroli (11:39:36 → 12:39:09), w tym realna rozmowa ze spotkania.

| Krok | Dowód |
|---|---|
| Stop i finalizacja | karta „9 grudnia 2026 · 11:39–12:39”, „Na tym urządzeniu · oczekuje” |
| Temat po stopie | `topic.apply id=ac894604 base=2026-12-09_11-39_12-39 — Dlu…` |
| Plik na Dysku | `2026-12-09_11-39_12-39 — DlugieTest.m4a`, **29 358 291 B** (≈61 min po `bytes/8`) |
| Stan opublikowany | `state.push id=ac894604 result=Published` |
| Watcher | podjął plik (transkrypcja 60-minutowa trwa dłużej niż blok) |

## Dlaczego „Zostaw moją” nadal nie zostało kliknięte — liczby

Log `state.pub` z nowymi znacznikami pokazuje, ile naprawdę było między zapisami:

```
state.pub id=f4935ae1 … remoteTopic=KonfM localTopic=Diag baseTopic=Diag
  localTs=1796816873156 remoteTs=1796816644246 baseTs=1796816869150
```

Różnica `localTs - remoteTs` = **228 910 ms (3 min 49 s)** — czyli daleko poza tolerancją 2 s.
Wcześniejsze próby „w tej samej sekundzie” też dały ~4–5 s, bo jeden `adb shell input tap` na BOOX-ie
trwa ~2 s. Fizycznie nie da się tym kanałem wywołać remisu.

Wniosek: **konflikt nie jest osiągalny przez przypadek** — tylko przez prawdziwą równoległą edycję
albo hak. Do zrobienia: przycisk „wymuś spór” w wydaniu testowym (wpisuje `topicUpdatedAtMs` z dokumentu
do wiersza lokalnego) **albo** zmiana reguły: konflikt, gdy obie strony zmieniły pole od ostatniego
potwierdzonego scalania (per-pole „dirty”), a czas tylko rozstrzyga, kto był pierwszy — to była pierwotna
rekomendacja Neona i ona nie zależy od zręczności ani zegara.

Dodatkowo widać, że `baseTs` (1796816869150) jest prawie równy `localTs` — punkt odniesienia znów
zaktualizował się po miejscowej zmianie. To ten sam problem co wcześniej: dopóki baseline aktualizuje się
przy każdej lokalnej zmianie, „obie strony zmieniły” nigdy nie da się wykryć.

## T2 — WARIANT „ZOSTAW MOJĄ” ZALICZONY (1.3.86 / 106, SHA `f61fa2f741bbfc58`)

### Co było nie tak

Spór nie powstawał, bo punkt odniesienia (`appliedJson` w rejestrze) aktualizował się po **naszym**
zapisie, a nie po odczycie z Dysku. Urządzenie po własnej zmianie uznawało ją za „już uzgodnioną”,
więc cudza zmiana wygrywała po cichu. Do tego kolejka zamykała `APPLY_TOPIC` po sporze, przez co
nowa nazwa nie wracała na Dysk bez dodatkowego kliknięcia.

### Co zmieniłem

1. **Punkt odniesienia = ostatni stan odczytany z Dysku.** Po wysyłce rejestr zachowuje poprzednią bazę
   (`base ?: remoteNow`), a nie własny zapis. Dzięki temu „druga strona też zmieniła” jest wykrywalne.
2. **Zaległa zmiana nazwy jako dowód.** `OperationDao.pendingTopicRenames` — jeśli w kolejce czeka
   `APPLY_TOPIC`, wiemy że miejscowa nazwa jest nieuzgodniona, niezależnie od jakości bazy.
3. **Reguła `TopicMergeRule.decideWithBase`** (17 testów jednostkowych):
   - obie strony zmieniły względem bazy → **spór** (człowiek decyduje),
   - tylko zdalna → zdalna, tylko miejscowa → miejscowa,
   - zaległa miejscowa zmiana, a dokument starszy od bazy → miejscowa (bez straszenia sporem).
4. **Po decyzji człowieka zapis jest wymuszony.** `resolveConflict(useLocal)` ustawia bazę na stan
   zdalny (`state.resolve.base`), więc scalanie widzi już tylko naszą zmianę i publikuje.

### Dowód z urządzeń (13:2x–13:30)

```
MOTO  state.pub … remoteTopic=Diag localTopic=WalkaM4 baseTopic=WalkaM4
MOTO  state.push result=Published                     ← nowa nazwa na Dysku
BOOX  baner: „Ta nazwa jest inna na drugim urządzeniu / Tam: WalkaM4”
      przyciski: Użyj tamtej | Zostaw moją           ← spór, obie wartości zachowane
BOOX  klik „Zostaw moją” → „Zostaje nazwa: WalkaB”
BOOX  state.resolve.base id=f4935ae1 ver=42
BOOX  state.push result=Published
Dysk  … — WalkaB.m4a / .txt / .podsumowanie.md
MOTO  temat WalkaB + baner „Temat zmieniono na innym urządzeniu / Było: WalkaM4” (z Cofnij)
```

## T6 — pełny łańcuch domknięty

```
Dysk 2026-12-09_11-39_12-39 — DlugieTest.m4a   29 358 291 B
watcher 12:41:24 start → 13:29:27 gotowe (2883 s)
Dysk … — DlugieTest.txt
Aplikacja: karta „DlugieTest”, 1:01:09, „Odsłuch z Dysku”, import.file mid=ac894604…,
           sekcje Podsumowanie i Transkrypt, transkrypt z pieczątkami (13:00, 13:30, 14:00…)
```

## A15 — kontrast wyłączonej akcji głównej: poprawione (1.3.87 / 107)

Było: biały tekst na `BorderSoft` `#BABEB6` → **1,89:1**.
Jest: nowa barwa `BorderDisabled` `#6A6F67`, biel na niej → **5,14:1** (wymaganie ≥3:1, dla tekstu 14 sp ≥4,5:1).

## Regresja po przebudowie scalania (1.3.87)

- Biblioteka: karty 15:32, 16:38, 16:42, 11:39 (dzisiejsze nagranie) widoczne na obu urządzeniach.
- Pozycja odsłuchu: przesunięcie na BOOX → `state.push result=Published`; Motorola po otwarciu karty
  pokazuje **ten sam czas 00:33** i ten sam temat `KonfB`.
- Kolejka: `queue.run due=…` bez zaległości rosnących; `state.noop` zamiast zbędnych zapisów.

## Sprawdzenia 2026-12-09 po południu (1.3.87 / 107)

### A13 — wyszukiwanie w treści na realnym transkrypcie

- Tryb **Temat** + „Dlu” → znajduje `DlugieTest` (wcześniejsze „Brak wyników” było moim błędem:
  pisałem w polu z trybem **Treść**).
- Tryb **Treść** + „Dziekuje” (bez ogonków — normalizacja działa) → znajduje `DlugieTest`,
  chip „Transkrypt” na wierszu.
- **Luka:** dotknięcie wyniku otwiera kartę od góry — brak przewinięcia do fragmentu, brak podświetlenia,
  brak licznika trafień. To trafiło do realizacji (worktree `wt-hit2`, gałąź `feat/a13-hit`).

### A06 — usuwanie pobranej kopii bez sieci

Pin: „Zachowaj offline” → „Odsłuch z urządzenia”, przycisk „Usuń pobraną kopię”.
Bez sieci (`Network is unreachable`) dotknięcie „Usuń pobraną kopię” → **odmowa z czytelnym banerem**
„Nie można potwierdzić, że nagranie jest …” + OK, kopia zostaje. To zachowanie jest poprawne:
aplikacja nie usuwa jedynej kopii, gdy nie może sprawdzić Dysku.

### Porządki w repo

Repo nie było pod gitem (był tylko `.gitignore`). Zainicjowane, baseline `7a60415` (1.3.87).
Praca równoległa idzie w worktree: `wt-pdf` (A11), `wt-hit` (A12), `wt-hit2` (A13).

## Wydanie 1.4.1 / 109 (SHA `93a06acf08cd08d1`) — A11, A12, A13

Praca równoległa w trzech worktree, scalona w `72bb88e`; poprawka akapitu w `1.4.1`.
Testy jednostkowe: **162/162**.

### A12 — akapit streszczenia: DZIAŁA na urządzeniu (BOOX)

Realny transkrypt 61 min: akapit **855 znaków, 4 zdania**, nad „Wybranymi fragmentami”.
Pierwsza wersja dawała jeden blok ~1200 znaków (Whisper nie stawia kropek), więc dodane:
cięcie zdań dłuższych niż **320 znaków** po przecinkach (kawałki ≥80 znaków), limit akapitu
**900 znaków** z zachowaniem minimum trzech zdań. Testy: `dluga wypowiedz bez kropek…`,
`akapit konczy sie kropka…` + 10 pozostałych.

### A13 — trafienie w treści: DZIAŁA na urządzeniu (BOOX)

Tryb **Treść** + „Objective” → `DlugieTest` → po dotknięciu karta otwiera **Transkrypt**,
przewija do pierwszego trafienia, fragment na oliwkowym tle (`#DCE3CB`, kontrast 12,5:1,
ramka `#77815F` 4,1:1 — potwierdzone pikselowo: ~2 tys. pikseli tła, 1226 pikseli ramki),
pasek **„Trafienie 1 z 14”**. Strzałki ‹ ›: **1 → 2 → 3 z 14**. „Wyczyść filtr” chowa pasek.

### A11 — PDF z Share: ekran i błędy DZIAŁAJĄ, przypisanie czeka na prawdziwe udostępnienie

- `am start … ACTION_SEND` z `file://` i `content://` (DocumentsProvider, MediaStore) →
  ekran „Udostępniono z innej aplikacji”, nazwa pliku, „Plik PDF”, lista spotkań od najnowszego.
- Odczyt kończy się „Nie udało się odczytać pliku”, bo **`adb shell` nie może nadać grantu URI**
  (nie jest właścicielem URI) — to ograniczenie narzędzia, nie aplikacji: fallback nazwy
  `notatka.pdf` z `PdfShareRules.FALLBACK_FILE_NAME` potwierdza, że `queryDisplayName` dostał null.
- Ścieżkę sukcesu trzeba potwierdzić **jednym gestem z BOOX Notes** (Udostępnij → Szuflada).
  Logika przypisania pokryta 18 testami (`PdfShareRulesTest`).

### A11 — DZIAŁA na urządzeniu (1.4.1, 14:15)

Przemek udostępnił PDF z BOOX Notes; dalej poszło samo:

```
pdf.attach id=ac894604 name=Notebook-1.pdf replace=false
queue.run due=1 types=UPLOAD_PDF
refresh.mid id=ac894604 … files=Notebook-1.pdf=1Sshd1ea/ac894604/PDF
link.mid skip=ac894604 role=PDF existing=1Sshd1ea     ← powiązanie po mid, nie po nazwie
baner: „Notatka PDF przypisana do spotkania „DlugieTest”.”
```

Dysk: `Notebook-1.pdf` w `2026-12-09`. Karta: zakładka **Notatka PDF** z plikiem i zoomem − / +.
Pytanie „Temat z notatki PDF” (Propozycja: Notebook-1) → **Pomiń** zostawia `DlugieTest`.
Wniosek z wcześniejszych prób: `adb shell` nie nada grantu URI, więc tę ścieżkę potwierdza tylko
prawdziwe udostępnienie z innej aplikacji.

### A15 — powiększona czcionka i wąskie okno (1.4.4 / 112)

- Czcionka 1,3 (MOTO): zakładka „Podsumowanie” ucinała się do „Podsumow…”, a po zmianie na
  przewijalny rząd z `titleMedium` — „Notatka PDF” wychodziła za krawędź („Notatka PD”).
  Po zmianie na `titleSmall` wszystkie trzy mieszczą się: `Podsumowanie` 40–369 px,
  `Transkrypt` 409–635 px, `Notatka PDF` 675–946 px przy szerokości 1080 px.
- Wąskie okno `wm size 800x1400` + czcionka 1,3: nagłówek z odtwarzaczem wypychał zakładki
  i treść poza ekran (nie było czym przewinąć). Teraz nagłówek ma `heightIn(max = 60% wysokości)`
  i własne przewijanie; zakładki oraz „Streszczenie” są widoczne i osiągalne.
- Ustawienia urządzenia przywrócone: `font_scale 1.0`, `wm size reset`.
- Otwarte: TalkBack, nawigacja klawiaturą, przełączanie zakładek w trakcie odsłuchu.

## A10 — TXT z Dysku: tryb „Taka jak nagranie” ZALICZONY (1.4.8 / 116, SHA `d13a1e2e0aca2aa0`)

Przebieg na Motoroli, nowe spotkanie `TestA10` (20 s nagrania):

```
Wybierz plik TXT z Dysku → luźna-notatka.txt (83 B) → TestA10 → „Taka jak nagranie”
dialog: „Zamienić transkrypt? Spotkanie ma już transkrypt”
klik „Zamień”
txt.replace.trash fid=1jXXcPs-                     ← stara kopia do kosza Dysku
txt.assign.done id=d8f20422 fid=1-Yzocea name=2026-12-09_14-39_14-40 — TestA10.txt
baner: „Transkrypt „… — TestA10.txt” przypisany”
```

Na Dysku: plik zniknął z katalogu głównego biblioteki, jest w `2026-12-09`, nazwa z tematu,
treść to luźna notatka. To **to samo ID** (`MOVE_FILE`, nie nowy upload) i **jeden rodzic**.

### Dwie wady znalezione po drodze (oba naprawione)

1. **Pusty picker** — `LibraryScanner.recentFiles` wymagał `viewedByMeTime != null`, a pliki
   utworzone przez API i przez synchronizację Dysku tego znacznika nie mają. Teraz pobiera po
   `modifiedTime desc` i sortuje w pamięci po `viewedByMeTime ?: modifiedTime`.
2. **Zamiana tego samego transkryptu była nie do zrobienia** — kolizja nazw liczyła się z plikiem,
   który właśnie zastępujemy (najpierw w repozytorium, potem w kolejce `MOVE_FILE`). Teraz
   potwierdzona zamiana wyklucza zastępowany plik z kolizji, a stara kopia idzie do kosza
   **przed** przeniesieniem (kosz jest odwracalny).

### A10 — trzy tryby nazwy potwierdzone (1.4.8 / 116)

| Tryb | Dowód z logu | Wynik na Dysku |
|---|---|---|
| **Taka jak nagranie** | `txt.assign.done fid=1-Yzocea name=2026-12-09_14-39_14-40 — TestA10.txt` | plik w `2026-12-09`, nazwa z tematu, treść luźnej notatki |
| **Zachowaj obecną** | `txt.assign.done fid=1qZtYhff name=surowa-nazwa.txt` | `surowa-nazwa.txt` w `2026-12-09`, nazwa bez zmian |
| **Własna nazwa** | `txt.assign.done fid=1RYJgVn3 name=Rozmowa o budzecie.txt` | `Rozmowa o budzecie.txt` w `2026-12-09` |

W każdym przypadku: `txt.replace.trash fid=…` (stara kopia do kosza), baner
„Transkrypt „…” przypisany do spotkania …”, plik źródłowy znika z katalogu głównego biblioteki.
To **to samo ID** pliku na Dysku (`MOVE_FILE`), jeden rodzic — bez nowego uploadu.

Obserwacja: po zamianie transkryptu watcher desktopowy wygenerował ponownie `… — TestA10.txt`
(audio nadal jest na Dysku, a transkryptu „brakowało”). W folderze są więc dwa TXT: aktywny
(`Rozmowa o budzecie.txt`) i sierota — materiał pod A09.

### A01 — zgody: mikrofon i powiadomienia (1.4.9 / 117, SHA `1b95671d4bc4ccf5`)

- Motorola, `pm revoke … RECORD_AUDIO` → „Allow … to record audio?” → **Don’t allow** →
  karta „Bez mikrofonu nie nagrasz spotkania” („Zamknij”, „Otwórz ustawienia”), brak sesji.
- BOOX, `pm revoke … POST_NOTIFICATIONS` → nagranie startowało **bez ostrzeżenia**, że pasek
  nie pokaże nagrywania. Dodany baner z przyciskiem „Włącz powiadomienia”.
  Po `pm grant` baner znika — sprawdzone. Uprawnienia przywrócone na obu urządzeniach.

### A02 — Stop z powiadomienia (1.4.10 / 118, SHA `2b50a68ad8db73df`)

BOOX, gest użytkownika: powiadomienie „Nagrywanie spotkania” → strzałka → **Stop**.
Nagranie 03:43 zatrzymane, pytanie o temat, temat `tematnowycalkiem`, plik na Dysku
`2026-12-09_15-15_15-18 — tematnowycalkiem.m4a` (1 833 800 B).

Przy okazji: licznik w powiadomieniu stał na `00:00:00` do pierwszego odświeżenia.
Zamieniony na systemowy chronometr (`setUsesChronometer`, `setWhen(now - elapsed)`), tekst bez
własnego czasu. Sprawdzone zrzutami: `00:12` → `00:25` po 12 s.

### A09 — autołączenie TXT z folderu dnia, część 1 (1.4.11 / 119, SHA `83bfa9fc5bf7a19c`)

Wada: przycisk **„Dodaj transkrypt”** zawsze otwierał picker „Dołącz transkrypt z Dysku”, mimo że
`LibraryScanner.autoLink` umie jednoznacznie podłączyć plik leżący obok nagrania. Efekt: plik
`2026-12-09_15-21_15-22.txt` leżał w folderze, a karta pokazywała „Brak transkryptu”.

Po poprawce `MeetingViewModel.addTxt()` najpierw próbuje autołączenia (jedna wolna para dla tej
nazwy bazowej), a picker otwiera tylko wtedy, gdy pary nie ma. Sprawdzone: karta 15:21–15:22 →
„Dodaj transkrypt” → **„Transkrypt nie zawiera tekstu”** (nagranie było ciche, plik 66 B),
biblioteka z „Brak TXT” na **„Transkrypt”**.

### A10 — plik już przypisany do innego spotkania

Próba przypisania `2026-12-08_16-42_16-42 — KonfB.txt` (należy do `KonfB`) do innego spotkania:
baner **„Ten plik jest już przypisany do innego spotkania. Jeden transkrypt…”** — zachowanie zgodne
z regułą „jeden TXT na spotkanie”, bez cichego przepinania.

**Do zrobienia w A09:** rozszerzenia `.TXT` i `x.txt.gif`, dwa TXT o tej samej nazwie (wybór),
plik wygenerowany późno, wskazanie starszego spotkania.

### A05 / A09 (ciąg dalszy) / A15 klawiatura — 1.4.12 / 120, SHA `57d7911413d2243f`

- **A05 sieć** (BOOX): WiFi wyłączone → nagranie 00:15 → karta pokazuje **„Odsłuch z urządzenia”**
  i **„Ponów wysyłkę”**. Po włączeniu WiFi plik poszedł sam: `2026-12-09_15-41_15-41.m4a` w folderze dnia.
- **A09 filtry**: picker TXT pokazuje `WielkieLitery.TXT` (wielkie litery OK), **nie pokazuje**
  `x.txt.gif`, pokazuje duplikat `… — kopia.txt`. Przy dwóch plikach obok nagrania autołączenie
  wzięło jednoznaczny `…_15-39_15-39.txt`, a `… — druga.txt` potraktowało jako **inny temat**
  (nazwa z tematem), więc nie było dwuznaczności. Pliki testowe usunięte.
- **A15 klawiatura**: `DPAD_DOWN`/`TAB` nie przechodzą na wiersze listy — fokus siedzi w polu
  szukajki albo na kontenerze (`focused="true"` na `View`), a `ENTER` otwiera pierwsze spotkanie,
  czyli fokus istnieje, ale **nie widać go na ekranie**. Dodana obwódka fokusu (`Modifier.focusRing`,
  2 dp w atramencie) na wierszach i banerze nagrywania — zadziała, gdy fokus tam trafi.
  **Do zrobienia:** porządna nawigacja D-pad/TAB po liście i pasku zakładek; test z fizyczną klawiaturą.

### A11 — zamiana notatki PDF ZALICZONA (1.4.14 / 122, SHA `2e034a0983e6e1ee`)

Gest użytkownika: udostępnij `Akamai.pdf` do Szuflady, przypisz do `DlugieTest`, potwierdź zamianę.

```
pdf.replace id=ac894604 old=1Sshd1ea
pdf.attach id=ac894604 name=Akamai.pdf replace=true
queue.run due=4 … UPLOAD_PDF
refresh.mid base=… — Akamai.pdf=18B0mwiI/ac894604/PDF
```
Na Dysku: `Akamai.pdf` w `2026-12-09`, `Notebook-1.pdf` zniknął (kosz). Karta pokazała pytanie
o temat z **nowej** nazwy („Teraz: DlugieTest, Propozycja: Akamai”) — „Pomiń” zostawił temat.

### Adnotacje PDF — podgląd był biały, i to nie nasz błąd

`Akamai.pdf` renderował się na obu urządzeniach jako sama siatka kropek. Okazało się, że strona ma
**248 adnotacji `Stamp`** (tak BOOX Notes zapisuje pismo odręczne), a Android `PdfRenderer`
**nie rysuje adnotacji** — PyMuPDF na desktopie pokazuje pismo, Android nie.

Dodane: `data/PdfAnnots.kt` (skanowanie pliku porcjami po 1 MB z zakładką na granicy), baner na
karcie „Ta notatka ma odręczne pismo zapisane jako adnotacje PDF… otwórz plik w czytniku”, log
`pdf.annots`. Testy `PdfAnnotsTest` (4) — razem **188/188**.

### A16 — przypięta kopia grana offline (1.4.15 / 123, SHA `f5e16a461d10b26d`)

BOOX: „Zachowaj offline” na spotkaniu 15:41 → biblioteka pokazuje chip **„Pobrano offline”**,
karta „Odsłuch z urządzenia”. Aplikacja zamknięta (`am force-stop`), WiFi wyłączone, ponowne
uruchomienie: karta otwiera się z Dysku bez sieci, „play” gra z kopii — licznik `00:08 → 00:15`
z 00:16, po chwili **„Wznów od 00:15”**. WiFi przywrócone.

### A11 — pismo odręczne w notatce: dwa wyjścia z aplikacji

`PdfRenderer` adnotacji nie rysuje, więc na karcie są teraz dwa przyciski:

- **„Otwórz w czytniku”** — `FileProvider` (`…fileprovider`) + `ACTION_VIEW` z `application/pdf`;
  systemowy wybór pokazał Drive PDF Viewer, Files by Google, Gemini. W **Drive PDF Viewer pismo
  jest widoczne** (potwierdzone zrzutem: linijki, strzałki, „18:00", „22:00").
- **„Pokaż na Dysku”** — otwiera `drive.google.com/file/d/<id>/view` (przy kilku kontach Drive
  pyta o konto).

### Adnotacje PDF — pop-up zamiast banera (1.4.16 / 124, SHA `bcb6568a42a73de5`)

Banner zajmował miejsce na karcie, więc zamieniony na **pop-up raz na plik** (`AlertDialog`):

- tytuł „Pismo odręczne może być niewidoczne”, treść o adnotacjach i dwa wyjścia,
- przyciski **„Otwórz w czytniku”** (od razu `ACTION_VIEW` z FileProvidera) i **„Zamknij”**,
- zapamiętane w `SharedPreferences` (`annotsShown_<fileId>`), więc nie wraca przy każdym wejściu,
- przy nazwie pliku zostaje mała ikonka **„i”**, która otwiera ten sam pop-up ponownie.

Sprawdzone na MOTO: pop-up przy pierwszym wejściu w zakładkę, po „Zamknij” i przełączeniu
zakładek **nie wraca**, ikonka „i” otwiera go z powrotem i da się zamknąć.

### Wykrzyknik przy notatce (1.4.17 / 125, SHA `e2872c65b6192c7e`)

Ikonka „i” sugerowała informację, a tu jest problem — zamieniona na **„!” w czerwonej ramce**
(`SzufladaColors.Danger #8C2F1B`, 40 dp, obwódka 2 dp). Opis dla TalkBack:
„Uwaga: pismo odręczne może być niewidoczne”. Sprawdzone: wykrzyknik kompletny, nieucięty.

### A15 — TalkBack (1.4.18 / 126, SHA `e1b3ca179ece61f7`)

TalkBack **jest tylko na Motoroli**; BOOX nie ma czytnika ekranu (tylko menu dostępności systemu).
Na MOTO włączony przez `settings put secure enabled_accessibility_services …TalkBackService`:

- zielona ramka fokusu pojawiła się na nagłówku „Szuflada”, po gestach przesunęła się na elementy
  karty spotkania (przycisk „Wstecz”), czyli czytnik **przechodzi po aplikacji i nic nie wybucha**;
- sprawdzenia treści wypowiedzi nie ma — logcat TalkBacka jest niedostępny bez uprawnień, więc
  „czyta sensownie” pozostaje do oceny uchem, nie zrzutem;
- wyłączone po teście (`accessibility_enabled 0` + `am force-stop com.google.android.marvin.talkback`);
  kontrola pikselowa: 0 zielonych pikseli, procesu brak.

Dodane `Modifier.mergeForA11y()` (`semantics(mergeDescendants = true)`) na kontenerach z `clickable`
(wiersze biblioteki, zakładki trybu, kafle wyboru, banery) — kontener z tekstem w środku przestaje być
„przyciskiem bez nazwy”. **Uwaga:** `uiautomator dump` nie odzwierciedla scalonej semantyki Composa,
więc audyt „ile klikalnych bez etykiety” daje fałszywe alarmy i nie służy jako miara.

### TalkBack — wyjaśnienie „mieszanki językowej” (bez zmian w kodzie)

Użytkownik potwierdził uchem: TalkBack mówi polskie słowa, ale wtrąca **„double tap”, „button”**.
To **język interfejsu TalkBacka** (ustawiony na angielski), a nie brak polskich etykiet w Szufladzie.
Do aplikacji nic nie trzeba dopisywać; chcąc polski głos — zmiana języka TalkBacka w ustawieniach
telefonu (Ustawienia → Dostępność → TalkBack → Język).

### A15 — D-pad wchodzi w listę (1.4.20 / 128, SHA `36a16fbdebc89b81`)

Samo `focusProperties { down = … }` nie działało: pole tekstowe **zjada strzałkę w dół**
(przesuwa kursor). Trzeba przechwycić klawisz wcześniej — `onPreviewKeyEvent` na polu szukania
przekazuje fokus do pierwszego wiersza (`FocusRequester`).

Wynik na MOTO (`input keyevent KEYCODE_DPAD_DOWN`):

- fokus w polu `EditText [40,435][1040,595]` → po jednym DOWN: `[45,783][1035,1040]` (pierwszy wiersz),
- kolejny DOWN: `[45,1043][1035,1300]` (drugi wiersz), czarna ramka fokusu widoczna.

### A09 — duplikaty: pytamy zamiast wybierać po cichu (1.4.27 / 135, SHA `2637ade5fc5192e1`)

Wada: `…_15-39_15-39.txt` i `…_15-39_15-39 — druga.txt` to dla biblioteki **różne tematy**, więc
autołączenie brało ten dokładny i milczało o drugim. Teraz:

- `data/TxtDuplicates.kt` — nazwa zaczynająca się od nazwy bazowej + separator (` — `, ` - `, ` (`, `_`,
  ` kopia`) jest **podobna**; tak samo traktujemy „— druga”, jak i „— inny temat”, bo po nazwie ich
  nie odróżnisz, a decyzja należy do człowieka;
- strażnik działa **w synchronizacji** (`link.mid`) i w `autoLink`, ale tylko gdy spotkanie nie ma
  jeszcze pliku — istniejącego transkryptu nie ruszamy;
- przy odmowie ekran spotkania otwiera wybór pliku, a w dialogu jest **czerwony powód**:
  „W folderze dnia są też pliki podobne do tego nagrania: …, …. Wybierz właściwy ręcznie.”

Dowód (`rec.log`): `autolink base=2026-12-09_16-50_16-50 role=TXT txtFiles=17 near=1 chosen=…txt` —
autołączenie odmówiło, karta została „Brak transkryptu”, dialog pokazał oba pliki
(`…16-50_16-50.txt` i `…16-50_16-50 — druga.txt`) z ostrzeżeniem. Testy `TxtDuplicatesTest` (6),
razem **195/195**.

**Osobno zauważone (do sprawdzenia):** po ręcznym wybraniu pliku karta pokazała „Transkrypt nie
zawiera tekstu”, mimo że plik ma zdania — wygląda na to, że treść zapisana lokalnie na Dysku nie
zdążyła się wgrać do chmury, gdy indekser ją czytał.

### Windows „Transkrybuj nagranie” — naprawione (skrypt desktopowy, nie APK)

Objaw: `RuntimeError: Library cublas64_12.dll is not found or cannot be loaded`, kod wyjścia 5,
TXT nietknięty. Przyczyna: `ctranslate2` ładuje model „na sucho”, a po biblioteki CUDA sięga dopiero
przy **pierwszej transkrypcji** — więc samo `WhisperModel(device="auto")` przechodziło, a wywalało się
w `transcribe()`. Karta jest, sterownik jest, **brakuje runtime CUDA** (cuBLAS 12).

Zmiana w `%LOCALAPPDATA%\Szuflada\whisper_transcribe.py`:

- `_is_cuda_library_error()` rozpoznaje `cublas`/`cudnn`/`cuda … not found`;
- przy takim błędzie transkrypcja **powtarza się na CPU (int8)** z komunikatem, a nie kończy kodem 5;
- dodatkowe zabezpieczenie przy samym ładowaniu modelu (gdyby CUDA padła wcześniej).

Dowód (launcher `.cmd` wołany jak z Eksploratora): 1 min nagrania → „27 segmentów z tekstem, 10.7 s”,
`walkaB.txt` zapisany, kod wyjścia **0**. Nagranie bez mowy daje „0 segmentów” i **nie** tworzy TXT —
to poprawne zachowanie, nie błąd.

### Skoki −15 s / +15 s w krótkim nagraniu — błąd i naprawa (1.4.34 / 142, SHA `0064f0d77fe38f6a`)

Zgłoszenie użytkownika: przy nagraniu krótszym niż 15 s kilkukrotne „+15 s” pokazywało np. `1:15 / 0:12`,
a aplikacja znikała z ekranu.

Przyczyna w kodzie: `SecondaryAction("+15 s", { onSeek(state.positionMs + 15_000) })` — bez ograniczenia
do długości. Pozycja szła do odtwarzacza i do zapisu postępu, więc wracała potem jako „Wznów od 1:15”.

Naprawa: `playback/SeekRules.kt` (osobno, żeby dało się testować bez urządzenia):

- `forward` nigdy nie wychodzi za długość i **nie ustawia pozycji dokładnie na końcu** — trzyma 1 s
  zapasu (`EDGE_GUARD_MS`), bo pozycja równa długości kończy strumień, a odtwarzacz wracał wtedy do zera
  (wyglądało to jak cofnięcie nagrania);
- na końcu i na starcie zamiast skoku pojawia się komunikat: „To już koniec nagrania (0:12) — dalej nie ma
  czego odtwarzać.” / „To początek nagrania — wcześniej nic nie ma.”;
- brak znanej długości → „Nie znam jeszcze długości nagrania. Poczekaj, aż się wczyta.”;
- `seekTo()` przycina każdą pozycję do `0..długość`, więc także suwak i stary zapis nie wyjdą za zakres.

Sprawdzone na urządzeniu (Motorola):

| Nagranie | Kliknięcia | Wynik |
|---|---|---|
| 00:12 | +15, +15 | `0:11 / 0:12`, potem komunikat o końcu, pozycja się nie zmienia, brak crashu |
| 00:12 | −15, −15 | `0:00 / 0:12`, potem komunikat o początku |
| 01:07 | +15, +15, −15, −15 | `0:15` → `0:30` → `0:15` → `0:00` |

Testy jednostkowe `SeekRulesTest` (9), razem **204/204**.

### A15 — D-pad po zakładkach karty spotkania (1.4.34 / 142)

Zakładki dostawały fokus, ale nie było tego widać (obwódka oparta o `onFocusChanged` nie rysowała się
w tym rzędzie). Teraz fokus czytamy z `InteractionSource` samego `selectable`:

- obwódka 2 dp w atramencie wokół zakładki, na której stoi strzałka;
- `←` / `→` przenoszą między zakładkami, `Enter` przełącza (sprawdzone: `Brak notatki PDF` → treść
  transkryptu → „Wybrane fragmenty” w podsumowaniu);
- zakładki mają rolę `Tab` i pełną nazwę dla TalkBacka.

### A05 — błędy inne niż brak sieci (1.4.35 / 143, SHA `13cb6b48cf58e139`)

Kolejka już rozróżniała błędy (`outcomeFor`), ale komunikat 403 był mylący: Drive w `error.message` pisze
ogólnie „insufficient permissions”, a prawdziwy powód (pełny Dysk, folder tylko do odczytu) siedzi
w `error.errors[].reason`. `DriveErrors.messageFromBody` czytał tylko `message`, więc **pełny Dysk**
kończył się tekstem „Dysk odmówił dostępu…”.

Naprawa: `messageFromBody` dokłada `reason` do treści, więc:

| Odpowiedź | Co widzi użytkownik | Ponawiać? |
|---|---|---|
| 401 | „Dostęp do Dysku wygasł. Odświeżę go automatycznie…” | tak, raz |
| 403 + `storageQuotaExceeded` | „Na Dysku brakuje miejsca. Zwolnij miejsce albo wybierz inny folder biblioteki.” | nie |
| 403 + `insufficientFilePermissions` | „Brak uprawnień do tego pliku lub folderu na Dysku…” | nie |
| 403 inne | „Dysk odmówił dostępu. Sprawdź uprawnienia konta i wybrany folder biblioteki.” | nie |
| 404 | „Nie znaleziono pliku na Dysku. Mógł zostać usunięty…” | nie |
| 409 / 412 | kolizja nazwy / plik zmienił się na innym urządzeniu | nie |
| 408 / 429 / 5xx | „Dysk jest chwilowo zajęty / nie odpowiada prawidłowo…” + `Retry-After` | tak |

Pokryte testami `DriveErrorsTest` (13), razem **217/217**.

**Uczciwie:** 401 i 403 nie zostały **wymuszone na urządzeniu** — wymagałoby to unieważnienia zgody
albo zapełnienia Dysku na koncie testowym. Sprawdzone są mapowanie kodów i treści komunikatów; brak
dowodu z ekranu dla tych dwóch przypadków.

### A13 — trafienia w treści na Motoroli (1.4.35 / 143)

Wyszukiwanie w bibliotece: fraza „wariant” → wiersz spotkania 16:50 z fragmentem transkryptu, a po
wejściu „Trafienie 1 z 1”. Na BOOX-ie sprawdzone wcześniej („Trafienie 1 z 14”).

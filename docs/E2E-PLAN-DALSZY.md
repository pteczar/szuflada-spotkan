# Dalszy plan E2E — Szuflada spotkań

Stan bazowy: **1.3.69 / 89** (SHA `8ddf672cc729555e`) na Motoroli `ZY22FD4CSR` i BOOX-ie `e5775c75`.
Data planu: 2026-12-08, spisany po sesji, w której domknięto T2 i naprawiono kolejkę (`LIMIT 20`).

## Co jest już potwierdzone na urządzeniach

| Scenariusz | Dowód |
|---|---|
| T1 — nagranie, transkrypt, pauza i wznowienie na drugim urządzeniu | „Wznów od 00:35” na BOOX-ie |
| T2 — konflikt nazwy z wyborem człowieka | baner „Ta nazwa jest inna na drugim urządzeniu / Tam: …”, `state.push result=Conflict`, po wyborze `Published` |
| T3 — temat nadany po stopie trafia do nazwy pliku | `… — NazwaTest.m4a`, `… — SqlPrio.m4a` |
| T5 — szukanie w treści transkryptu | filtr zawęża bibliotekę, karta pokazuje `00:00 — Dziękuję.` |
| A07 — pozycja odsłuchu między urządzeniami | 00:23 → 00:22, 00:13 → 00:13, 00:14 → 00:13 |
| Rename dochodzi do Dysku | `topic.exec plan=2` + nowe nazwy plików na Dysku |

## Blok A — Higiena danych (bez tego każdy test kłamie)

Dlaczego pierwszy: jedno nagranie ma na Dysku **dwa zestawy plików** pod różnymi nazwami bazowymi
(`2026-12-08_16-42_16-42 — Baza.*` i `…16-42_16-43 — SqlPrio.*`). Import czyta temat z nazwy pliku, więc
karta migocze, a każdy scenariusz syncu daje inny wynik w dwóch kolejnych przebiegach.

1. **Policz kopie per `mid`** — w `diag/rec.log` linie `refresh.mid`; wypisz `mid → liczba plików` dla
   całego folderu. Kryterium: dla każdego `mid` wiadomo, ile jest audio (`UPLOAD_AUDIO` w kolejce).
2. **`applyTopic` przemianowuje też sieroty** — pliki z tym samym `appProperties.mid`, ale nieobecne
   w bazie. Uwaga: pierwsza próba (lista folderu wewnątrz `applyTopic`) została wycofana, bo nazwy
   przestały dochodzić; wracać do tego **po** naprawie kolejki i z testem: `topic.exec` → nazwy na Dysku.
   Jeśli `appProperties.mid` jest pusty na starych plikach — dopasowanie po prefiksie
   `<data>_<godz>_<godz>` w obrębie folderu dnia, nie po całej nazwie.
3. **Jedno audio na spotkanie** — przed `reserveFileId` sprawdzić, czy spotkanie ma już plik AUDIO
   z tym `mid`; jeśli tak, nie tworzyć drugiego.
4. **Sprzątanie** — starszą kopię do kosza (`trashFile`), nigdy na stałe. Kryterium: po odświeżeniu obu
   urządzeń biblioteka pokazuje **jedną** nazwę na spotkanie i `refresh.mid` daje po jednym pliku AUDIO.

Szacunek: 1 sesja (kod + 1 przebieg na dwóch urządzeniach).

## Blok B — Kolejka wysyłki

1. **Zejść z 20 zaległych `UPLOAD_SUMMARY`** — obejrzeć `queue.run due=N types=…`; jeśli podsumowania
   wracają w kółko, to nie zaległość, a pętla: sprawdzić `lastError` operacji i `stage`.
2. **Limit kopii podsumowania** — jedno podsumowanie na spotkanie na wersję; nadmiarowe scalić.
3. Kryterium: `queue.run` pokazuje `due=0` po ustabilizowaniu, a zmiana nazwy wchodzi w tej samej partii
   (`topic.exec` bez czekania).

Szacunek: pół sesji.

## Blok C — Powtórka T2 na czystych danych (domknięcie)

Zasada z poprzedniej sesji: **najpierw zbieżność, potem test**. Obie listy muszą pokazywać tę samą nazwę,
inaczej test się nie zaczął.

1. Zbieżność: odśwież oba urządzenia, porównaj listy, w razie różnicy rozstrzygnij banerem.
2. Wariant **„Zostaw moją”** — dotąd sprawdzony tylko „Użyj tamtej”. Kryterium: nazwa zostaje miejscowa,
   `Published`, druga strona dostaje baner albo przyjmuje nowszą nazwę.
3. Wariant **starsza zmiana nie wygrywa** — BOOX zmienia nazwę, czeka, Motorola zmienia później i publikuje;
   BOOX po powrocie ma przyjąć nowszą (bez banera, z komunikatem „Było: …”). To test reguły 2 s.
4. Wariant **remis** — zmiany w tej samej sekundzie (albo zegar cofnięty na BOOX-ie): musi pojawić się wybór,
   nie cichy wybór jednej strony.
5. Kryterium końcowe: obie listy ta sama nazwa, brak banerów, pliki na Dysku pod tą samą nazwą bazową.

Szacunek: 1 sesja.

## Blok D — T6: długie nagranie na urządzeniu

1. Nagranie **10 minut** na Motoroli (bez sieci), stop, temat.
2. Sprawdzić: plik w `spots/`, brak `finalize` bez `persist`, rozmiar/8 = czas ±2 s.
3. Włączyć sieć → wysyłka → transkrypcja watcherem → podpięcie TXT.
4. BOOX: pozycja i „Wznów od …” zgodne z telefonem.
5. 81-minutowe nagranie jest już zmierzone na desktopie (0,95× realtime), więc nie powtarzać — chodzi
   o ścieżkę urządzenie → Dysk → watcher.

Szacunek: 1 sesja (nagranie idzie w tle).

## Blok E — Zaległości z odbioru

| Pozycja | Co sprawdzić | Kryterium |
|---|---|---|
| A10 | ekran bez transkryptu i bez podsumowania | dwa różne komunikaty, nie jeden wspólny |
| A12/A13 | podświetlenie trafienia w długim transkrypcie | trafienie widoczne po skoku z szukania |
| A11 | PDF z BOOX Notes podpięty po `mid`, nie po nazwie | plik widoczny na obu urządzeniach |
| A15 | kontrast `PrimaryAction` disabled (1,89:1) | ≥3:1 po poprawce |
| unpin offline | komunikat nazywa pobieranie, nie ogólną wysyłkę | „…kopię offline pobierzesz dopiero przy sieci” |

Szacunek: 1 sesja na całość.

## Blok F — Regresje po ostatnich zmianach

Jeden cykl na obu urządzeniach, po Blokach A–C:

1. Nagranie 60 s → stop → temat → plik na Dysku z nową nazwą.
2. Rename → `topic.exec` + nazwa na Dysku + druga strona po odświeżeniu.
3. Delete → karta znika, plik w koszu, nie wraca po odświeżeniu.
4. Kill w trakcie nagrania (`am force-stop`) → odzyskanie, `stop.recover`.
5. Stop z powiadomienia (ręka właściciela).
6. `pin`/`unpin` → `pin.ok` / `unpin.ok`, `AudioState` zmienia się na karcie.

## Decyzje właściciela (2026-12-08)

1. **Duplikaty — zawsze pytać.** Żadnego automatycznego kosza. Blok A zmienia się z „sprzątania” na
   **pytanie w aplikacji**: gdy dla jednego `mid` są dwa pliki audio, karta pokazuje „To nagranie jest na
   Dysku dwa razy” z listą kopii (nazwa, data, rozmiar) i przyciskami „Zostaw tę / Przenieś tamtą do kosza”.
   Do decyzji człowieka nic nie jest ruszane — nawet jeśli kopia jest oczywistym duplikatem.
2. **Zaległe podsumowania** — właściciel nie wiedział, co to znaczy (wyjaśnienie w czacie). Do ustalenia
   po pokazaniu, co leży w kolejce; na razie **nie kasować**.
3. **Kolejność obojętna** — zostaje A → B → C, bo tak najmniej sprzecznych wyników.
4. **Publikacja OAuth — na koniec**, jako zmiana konfiguracyjna; w trakcie bloków zostajemy na „Testing”
   i pilnujemy `invalid_grant` w `diag/oauth.log`.

## Kolejność wykonania

```
Blok A (higiena)  →  Blok B (kolejka)  →  Blok C (T2 domknięcie)  →  Blok F (regresje)
                                                    ↘  Blok D (T6)  →  Blok E (zaległości odbioru)
```

A i B muszą być przed C — inaczej T2 znowu da sprzeczne wyniki na zdublowanych plikach.

## Zanim zaczniemy

- Włączyć watcher transkrypcji (`desktop/watch_transcribe.py --interval 60`) — teraz nie działa.
- Podpiąć oba urządzenia po kablu; sprawdzić `adb devices` i wersję każdego (`dumpsys package … versionName`).
- Sprawdzić `diag/oauth.log` na obu: brak `invalid_grant`.

## Blok B — ZROBIONE (1.3.70 / 90, SHA `4529a603262dfbd9`)

Przyczyna mnożenia zleceń: deduplikacja w `enqueue()` pomijała wpisy `FAILED`, więc nieudane zlecenia
nie były „widziane” i każde odświeżenie dokładało nowy wiersz obok starego.

Poprawki:
1. deduplikacja liczy każdy wpis poza `DONE` (także `FAILED`),
2. `pruneDuplicateSummaries()` przy każdej partii: jedno zlecenie podsumowania na spotkanie, resztę zamyka
   jako `DONE` — nic nie wysyła i nic nie kasuje z Dysku.

Dowód z urządzeń: Motorola `queue.prune removed=17`, potem `removed=5`, `queue.run due` 20 → 9;
BOOX `removed=7`, `removed=3`, `due` 4 → 3. Kolejka nie rośnie, rename wchodzi od razu.

Pozostałość, nie blokuje: każde odświeżenie nadal tworzy jedno nowe zlecenie podsumowania na spotkanie
i jest ono natychmiast scalane. Docelowo wysyłać tylko wtedy, gdy treść podsumowania faktycznie się zmieniła.

## Blok A — zbudowane (1.3.71 / 91, SHA `e9e4683e42d0c2a4`)

Zgodnie z decyzją „zawsze pytać” nie ma żadnego automatycznego kosza:

- `data/AudioCopies.kt` — lista kopii jednego nagrania (plik, rozmiar, data) w osobnych preferencjach,
  bez zmiany schematu bazy; `dismiss()` chowa pytanie tylko dla tego samego zestawu kopii,
- `LibraryScanner.refreshMeeting` — przy każdym odświeżeniu karty zapisuje kopie audio o tym samym `mid`,
- `DriveRepository.trashAudioCopy` — kosz **wyłącznie** z kliknięcia „Do kosza”,
- karta spotkania: baner „To nagranie jest na Dysku dwa razy”, wiersz na kopię (nazwa, MB, data),
  przyciski „Do kosza” przy każdej i „Zostaw obie” na końcu.

**Nieprzetestowane na urządzeniu:** po udanym przemianowaniu (`…16-42_16-43 — SqlPrio.m4a`) dla
`mid=fe35fcfd` na Dysku jest **jedno** audio, więc baner nie ma czego pokazać. `refresh.mid` potwierdza
jeden plik AUDIO z tym `mid`; drugi wpis to sierota `…16-42_16-42 — Baza.txt` bez `mid` (nie audio,
więc poza tym blokiem). Do sprawdzenia będzie przy pierwszym realnym duplikacie — albo przez ponowną
wysyłkę tego samego nagrania z drugiego urządzenia.

Wniosek do zapamiętania: „dwie kopie” widziane wcześniej na Motoroli to prawdopodobnie ten sam plik pod
starą i nową nazwą (cache Dysku), a nie dwa pliki — po przemianowaniu został jeden.

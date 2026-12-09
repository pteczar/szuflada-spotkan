# Transkrybuj nagranie — lokalny Whisper dla Windows i macOS

> **Status tego wydania:** obsługiwany i sprawdzony jest **Windows**. Wersja macOS jest
> przygotowana przyszłościowo (`macos/`), ale nie została uruchomiona na Macu — nie traktuj jej
> jako zweryfikowanej.

Narzędzie desktopowe do akcji **Transkrybuj nagranie**: wskazujesz plik `.m4a`
nagrany przez aplikację Szuflada, a lokalny model Whisper tworzy obok niego
plik `<ta sama nazwa bazowa>.txt` w UTF-8 bez BOM, z jednym segmentem na
wiersz:

```text
[00:00:00.000] Ustalmy godzinę powrotu.
[00:00:03.480] Dobrze, sprawdzę rozkład jazdy.
```

Audio i tekst nie są wysyłane do żadnej usługi. Transkrypcja odbywa się na
komputerze użytkownika. APK na tablecie/telefonie nie wykonuje transkrypcji.

## Zawartość

| Plik | Przeznaczenie |
|---|---|
| `whisper_transcribe.py` | wspólny skrypt CLI: walidacja M4A, Whisper, atomowy zapis TXT |
| `windows/Transkrybuj nagranie.cmd` | launcher Windows dla „Wyślij do” i menu kontekstowego |
| `windows/install-windows.ps1` | instalator Windows (bez administratora) |
| `macos/Transkrybuj nagranie.command` | launcher macOS dla Findera/Quick Action |
| `macos/install-macos.sh` | instalator macOS: `~/Library/Scripts/Szuflada` + Quick Action |

## Wymagania

- **Python 3.10+** (Windows: `py -3` lub `python`; macOS: `python3`).
- **ffmpeg** w `PATH`:
  - Windows: np. build z <https://www.gyan.dev/ffmpeg/builds/>, katalog `bin`
    dodany do `PATH`.
  - macOS: `brew install ffmpeg`.
  - faster-whisper używa PyAV, ale ffmpeg jest nadal zalecany i wymagany przez
    openai-whisper oraz do diagnostyki.
- **Jedna biblioteka Whisper**:
  ```bash
  # Windows
  py -3 -m pip install --user faster-whisper
  # lub
  py -3 -m pip install --user openai-whisper

  # macOS
  python3 -m pip install --user faster-whisper
  # lub
  python3 -m pip install --user openai-whisper
  ```
  Skrypt preferuje `faster-whisper` (`WhisperModel`), a gdy go brak — używa
  `openai-whisper`. Wybrany backend jest wypisywany na początku pracy.
- **Model**: domyślnie `small`. Do polskich nagrań dobre wyniki daje `medium`;
  `small` jest szybszy i lżejszy. Model pobiera się jednorazowo przy pierwszym
  uruchomieniu (z Hugging Face dla faster-whisper albo z OpenAI dla
  openai-whisper). Audio nie jest przy tym wysyłane.
- Miejsce na dysku: model `small` to kilkaset MB, `medium` około 1,5 GB.

Sprawdzenie:

```bash
python desktop/whisper_transcribe.py --version
```

Wynik pokazuje wersję Pythona, dostępność faster-whisper/openai-whisper oraz
ścieżkę ffmpeg. `--version` nie wymaga pliku M4A.

## Windows — instalacja

W folderze `desktop\windows`:

```powershell
powershell -NoProfile -ExecutionPolicy Bypass -File .\install-windows.ps1
```

Instalator:

1. kopiuje `Transkrybuj nagranie.cmd` i `whisper_transcribe.py` do
   `%LOCALAPPDATA%\Szuflada`,
2. tworzy skrót `Transkrybuj nagranie.lnk` w folderze „Wyślij do”
   (`shell:sendto`),
3. dodaje wpis `Transkrybuj nagranie (Szuflada)` do menu kontekstowego plików
   `.m4a` w `HKCU\Software\Classes\SystemFileAssociations\.m4a\shell\...`,
4. wypisuje wykrytego Pythona, ffmpeg i dalsze kroki.

Wszystko działa w profilu użytkownika — **bez uprawnień administratora**.
W Windows 11 klasyczny wpis może być widoczny pod **Pokaż więcej opcji**.

Jeśli chcesz pominąć menu kontekstowe i zostawić tylko „Wyślij do”:

```powershell
powershell -NoProfile -ExecutionPolicy Bypass -File .\install-windows.ps1 -NoContextMenu
```

Deinstalacja:

```powershell
powershell -NoProfile -ExecutionPolicy Bypass -File .\install-windows.ps1 -Uninstall
```

### Użycie na Windows

1. Kliknij plik `.m4a` prawym przyciskiem.
2. Wybierz **Wyślij do → Transkrybuj nagranie** albo
   **Transkrybuj nagranie (Szuflada)**.
3. Poczekaj. Przy błędzie okno zostanie otwarte i pokaże komunikat po polsku
   oraz kod wyjścia. Przy sukcesie okno zamyka się po zakończeniu.

Launcher przekazuje ścieżkę jako osobny argument procesu, w cudzysłowie, bez
zmiany znaków. Działają spacje, polskie litery i długie myślniki „—”. Plik
tymczasowy i docelowy TXT powstają w folderze nagrania.

Uruchomienie z wiersza poleceń (np. z innym modelem):

```bat
cd /d "%LOCALAPPDATA%\Szuflada"
py -3 whisper_transcribe.py "C:\Dysk Google\2026-12-04_10-00_10-45 — Plan.m4a" --model medium --compute-type int8
```

## macOS — instalacja

W folderze `desktop/macos`:

```bash
chmod +x install-macos.sh
./install-macos.sh
```

Instalator:

1. kopiuje launcher i skrypt do `~/Library/Scripts/Szuflada` i ustawia bit
   wykonania na `.command`,
2. tworzy Quick Action `~/Library/Services/Transkrybuj nagranie.workflow`
   (Automator, akcja „Run Shell Script”, wejście jako argumenty),
3. rejestruje workflow w Launch Services (`lsregister`) i sprawdza poprawność
   plist (`plutil -lint`),
4. wypisuje instrukcję i stan Pythona/ffmpeg.

### Użycie na macOS

1. W Finderze zaznacz jeden lub kilka plików `.m4a`.
2. Kliknij prawym przyciskiem → **Szybkie akcje** → **Transkrybuj nagranie**.
3. Otworzy się Terminal z postępem; po zakończeniu okno czeka na Enter.

Można też dwukliknąć `~/Library/Scripts/Szuflada/Transkrybuj nagranie.command`.
Bez argumentów pokaże systemowe okno wyboru pliku (filtr audio MPEG-4).

Quick Action jest zarejestrowana dla typów `public.mpeg-4-audio` i
`com.apple.m4a-audio`, więc pojawia się dla `.m4a` (także `.M4A`). Sam
launcher dodatkowo sprawdza rozszerzenie i odrzuca inne pliki czytelnym
komunikatem.

### „Otwórz za pomocą”

Quick Action jest dostępna w menu **Szybkie akcje** i można przypisać jej
skrót klawiszowy w **Ustawienia systemowe → Klawiatura → Skróty → Usługi**.
macOS nie traktuje pliku `.command` jako aplikacji dokumentowej, więc Finder
zwykle nie pokazuje go w **Otwórz za pomocą → Inne** dla `.m4a`. Jeśli jednak
będzie widoczny, można go wskazać; w praktyce do otwierania nagrań używaj
Quick Action.

Sam launcher można otworzyć przez **Otwórz za pomocą → Terminal** (albo
dwuklik). Jeśli Quick Action nie jest widoczna: wyloguj się i zaloguj ponownie,
uruchom `killall Finder` i sprawdź
**Ustawienia systemowe → Prywatność i bezpieczeństwo → Rozszerzenia → Finder**.

Deinstalacja:

```bash
./install-macos.sh --uninstall
```

## Pliki z Dysku Google

Nagrania mogą leżeć w folderze synchronizowanym przez **Drive for desktop**.
Zanim uruchomisz transkrypcję, plik musi być **pobrany lokalnie**:

- **Windows:** w Dysk Google kliknij plik prawym przyciskiem → **Dostępne
  offline** (lub **Pobierz**). Poczekaj, aż zniknie ikona chmury. Rozmiar w
  Eksploratorze musi być większy od zera.
- **macOS:** w Dysk Google wybierz **Dostępne offline** i poczekaj na pełne
  pobranie. Pliki File Provider mogą być widoczne, ale nie mieć lokalnej treści.

Skrypt wykrywa typowe placeholdery: rozmiar 0 B, błąd otwarcia/odczytu,
pierwsze 8 KB samych zer albo atrybut pliku w chmurze. Wtedy kończy się kodem
**3** i wypisuje instrukcję ustawienia „Dostępne offline”. Nie tworzy ani nie
nadpisuje TXT.

Po transkrypcji TXT powstaje w tym samym folderze Dysku i zostanie
zsynchronizowany przez Drive for desktop. Jeśli folder jest tylko do odczytu
(albo plik TXT jest otwarty w innym programie), zapis kończy się kodem **6**,
a poprzedni TXT pozostaje nietknięty.

## Format wyniku i bezpieczeństwo zapisu

- Jeden niepusty segment Whispera = jeden wiersz `[HH:MM:SS.mmm] tekst`.
- Czas liczony od początku wskazanego pliku M4A, z pola `start` segmentu.
- Puste segmenty są pomijane; wewnętrzne znaki nowej linii są sklejane spacją.
- UTF-8 **bez BOM**, zakończenia linii LF, końcowy newline.
- Zapis: `<baza>.txt.tmp-<pid>` w tym samym katalogu → `flush` → `fsync` →
  ponowny odczyt i porównanie → `os.replace()` na `<baza>.txt` → `fsync`
  katalogu (POSIX). Błąd przed podmianą usuwa tylko plik tymczasowy.
- Jeśli model nie zwróci żadnego tekstu, TXT nie powstaje (kod 5) — dzięki
  temu nie nadpisujemy dobrego wcześniejszego wyniku pustym plikiem.
- Plik M4A nie jest modyfikowany.

## Opcje CLI

```text
python whisper_transcribe.py ŚCIEŻKA.m4a [opcje]

  --model NAZWA        tiny, base, small, medium, large-v3 lub ścieżka
                       (domyślnie small)
  --language KOD       pl, en, ... albo auto (domyślnie pl)
  --device URZĄDZENIE  auto, cpu, cuda (domyślnie auto)
  --compute-type TYP   default, auto, int8, int8_float16, float16, float32
                       (domyślnie default; openai-whisper ignoruje)
  --dry-run            tylko walidacja pliku, bez modelu
  --version            wersje i dostępność bibliotek
```

Przykłady:

```bash
# Szybko na CPU
python whisper_transcribe.py "nagranie — 04.12.m4a" --model small --compute-type int8

# Lepsza jakość
python whisper_transcribe.py "nagranie.m4a" --model medium

# Tylko sprawdzenie ścieżki i placeholdera Dysku
python whisper_transcribe.py "nagranie.m4a" --dry-run
```

## Kody wyjścia

| Kod | Znaczenie |
|---|---|
| 0 | sukces, `--dry-run` lub `--version` |
| 2 | brak argumentów, złe argumenty, rozszerzenie inne niż `.m4a` |
| 3 | plik nie istnieje / katalog / 0 B / placeholder lub brak odczytu |
| 4 | brak biblioteki Whisper, błąd wczytania modelu, Python < 3.10 |
| 5 | błąd dekodowania/transkrypcji albo brak tekstu |
| 6 | błąd zapisu TXT (uprawnienia, plik zajęty, brak miejsca) |
| 130 | przerwanie Ctrl+C; TXT nietknięty |

## Diagnostyka

```bash
# Co jest zainstalowane?
python desktop/whisper_transcribe.py --version

# Czy plik jest lokalny i ma poprawną nazwę?
python desktop/whisper_transcribe.py "plik.m4a" --dry-run

# Czy Python widzi biblioteki?
py -3 -c "import faster_whisper; print(faster_whisper.__version__)"
python3 -c "import whisper; print(whisper.__version__)"

# Czy ffmpeg działa?
ffmpeg -version
```

Typowe problemy:

- **„Brak działającej biblioteki Whisper”** — zainstaluj faster-whisper lub
  openai-whisper tym samym Pythonem, którym uruchamiasz launcher. Na Windows
  sprawdź `py -3 -m pip show faster-whisper`.
- **„Plik ma 0 bajtów” / „same zera”** — nagranie nie jest pobrane z Dysku
  Google. Ustaw „Dostępne offline” i poczekaj.
- **Błąd modelu / brak sieci przy pierwszym uruchomieniu** — model nie jest
  jeszcze w pamięci podręcznej. Połącz się z internetem na czas pobrania wag
  albo wskaż lokalny katalog modelu w `--model`.
- **Długo trwa** — `small` na CPU jest wolniejszy niż w czasie rzeczywistym;
  użyj `--compute-type int8`, zamknij inne ciężkie programy, rozważ `medium`
  tylko gdy potrzebna jest lepsza jakość.
- **Polskie znaki w konsoli Windows są krzakami** — launcher ustawia
  `chcp 65001` i `PYTHONUTF8=1`. Nie usuwaj tych linii. TXT i tak jest zawsze
  UTF-8. Same komunikaty launchera `.cmd` są celowo bez diakrytyków (cmd.exe
  gubi składnię przy UTF-8 w pliku wsadowym); komunikaty Pythona są pełne.
- **macOS pyta o sterowanie Terminalem** — przy pierwszym uruchomieniu Quick
  Action zezwól w oknie prywatności na sterowanie aplikacją Terminal. Bez tego
  transkrypcja wykona się w tle, ale może nie otworzyć okna z postępem.
- **Plik TXT jest zajęty** — zamknij Notatnik/edytor albo poczekaj, aż Drive
  skończy synchronizację; uruchom ponownie.

## Ograniczenia

- Brak rozpoznawania mówców (diaryzacji) i brak oznaczania zakresu
  `start --> end`; wynik ma tylko czas początku segmentu, zgodnie z F07.
- Jakość zależy od modelu, jakości mikrofonu i języka. Model może się mylić;
  transkrypt nie jest korygowany przez LLM.
- Nie ma podglądu postępu w procentach — tylko liczba segmentów i czas.
- Długie nagrania zużywają dużo RAM/CPU; `large-v3` może nie zmieścić się na
  słabszym laptopie.
- Na macOS instalator tworzy Quick Action i launcher; nie tworzy aplikacji
  `.app` ani nie zmienia domyślnej aplikacji dla `.m4a`.
- Na tej maszynie Windows obecny jest **faster-whisper 1.2.1** i ffmpeg;
  **openai-whisper nie jest zainstalowany**, więc ścieżka fallback została
  sprawdzona tylko składniowo, nie wykonawczo.
- **Wariant Windows** został uruchomiony fizycznie: launcher `.cmd` z plikiem
  zawierającym polskie znaki, spacje i „—” (`--dry-run`), skrypt przez
  `python -m py_compile`, a instalator PowerShell w piaskownicy (kopiowanie,
  skrót „Wyślij do”, wpis rejestru HKCU i deinstalacja). Nie uruchamiano
  modelu na prawdziwym nagraniu.
- **Wariant macOS** został sprawdzony tylko przez `bash -n` oraz walidację XML
  workflow — na tej maszynie nie ma macOS, więc nie wykonano go na żywo.

## Bezpieczeństwo

- Brak sekretów, tokenów, kluczy API i telemetrii.
- Brak usług zdalnych do transkrypcji; jedyny ruch sieciowy to jednorazowe
  pobranie wag modelu, jeśli nie ma ich lokalnie.
- Skrypt nie usuwa M4A ani wcześniejszego TXT przy błędzie.
- Launchery nie używają `eval` na ścieżce pliku; każdy argument jest cytowany.

## Jakość modelu przy polskim (2026-12-07)

Domyślny model `small` jest za słaby dla polskiego: na próbce kontrolnej „Spotkanie w sprawie garażu
przy ulicy Jana Pawła Drugiego odbędzie się w czwartek o dziesiątej" zwrócił
„Spokini w sproju garazu PRZY Yulicy Janapala Drużiego Odbedzi SIEW TŁORTEK ODZIŚ".
Format, znaczniki czasu i UTF-8 są poprawne — zawodzi rozpoznawanie mowy.

Rekomendacja: `--model medium` (albo `large-v3` przy mocnym CPU/GPU). Na tym komputerze bez CUDA
transkrypcja idzie fallbackiem CPU int8: próbka 18 s → 6 s pracy modelu `small`.
Nie zmieniaj domyślnego modelu bez zgody użytkownika — to świadoma decyzja o czasie i jakości.

# Nagrywanie rozmów telefonicznych

Plan funkcji, która ma robić jedną rzecz: naciskasz w trakcie rozmowy „Nagraj", nagranie leci tym
samym torem co spotkania, a po rozłączeniu kończy się samo. Nazwa wpisu to „Rozmowa", nie
„Spotkanie". Działa tylko na telefonie.

## Co jest możliwe, a co nie (bez owijania)

Android od wersji 10 nie pozwala aplikacjom trzecim dotknąć strumienia rozmowy. `VOICE_CALL`,
`VOICE_UPLINK`, `VOICE_DOWNLINK` i `AudioPlaybackCapture` są zablokowane uprawnieniem systemowym,
którego nie dostaje podpisany kluczem własnym APK. Root i moduły Xposed to inna rozmowa i nie
wchodzimy w to.

Zostaje droga akustyczna, ta sama, którą Cube ACR nagrywa u Ciebie dzisiaj: mikrofon zbiera głos
z głośnika, więc rejestruje obie strony. To znaczy, że:

- działa tylko na głośnomówiącym; przy słuchawce i Bluetooth rozmówca po prostu nie istnieje
  w nagraniu,
- jakość zależy od głośności i akustyki pomieszczenia, a nie od aplikacji,
- telefon musi zgodzić się na dostęp do mikrofonu w trakcie połączenia. Część modeli wycisza
  mikrofon dla apek w trybie rozmowy. To trzeba sprawdzić na Twojej Motoroli, zanim obiecamy cokolwiek.

Trzy modele (neon, hydrogen, flash-lite) dostały ten sam brief i zgodziły się co do jednego:
na fabrycznym telefonie pełne nagranie „obu stron z linii" jest nieosiągalne. Najbliższy sensowny
produkt to nagranie akustyczne z głośnika, a nie udawanie, że mamy dostęp do linii.

## Spike: dwie godziny, żeby nie zbudować martwej funkcji

Przed pisaniem produktu robimy mały test na Motoroli moto g200 5G. Wynik decyduje o tym, czy
funkcja ma sens.

Co mierzymy, na trzech krótkich rozmowach GSM (30 s każda):

| Próba | Źródło | Co sprawdzamy |
|---|---|---|
| 1 | `VOICE_RECOGNITION` + głośnik | czy `AudioRecord` startuje w trakcie rozmowy, czy poziom nie jest zerem |
| 2 | `MIC` + głośnik | różnica poziomów i ile słychać rozmówcę |
| 3 | `UNPROCESSED` + głośnik | czy HAL nie wycisza i czy szum nie zabija transkryptu |

Dodatkowo sprawdzamy `AudioRecord.getActiveRecordingConfiguration()` i `isClientSilenced`, bo to
najszybszy sposób, żeby zobaczyć, czy system nas wycisza, zanim zgadujemy z pliku.

Kryteria GO: obie strony słyszalne na głośniku, transkrypt z Whispera sensowny, plik zamyka się
w ≤ 3 s po rozłączeniu, rozmowa nie jest zakłócona.

Kryteria NO-GO: cisza, tylko nasz głos albo transkrypt nieczytelny. Wtedy nie robimy własnej
nagrywarki, tylko import z Cube ACR: „Udostępnij" plik do Szuflady albo wrzucenie go na Dysk,
a Szuflada przygarnia jak każdy inny plik. To jest uczciwsze niż przycisk, który udaje, że nagrywa.

## Jak to wpasować w to, co już jest

Zasada: zero nowych rur. Nagranie rozmowy to spotkanie z inną etykietą i innym trybem mikrofonu.

**Baza.** Jedna kolumna `kind` w tabeli `meeting`, wartości `MEETING` i `CALL`, domyślnie `MEETING`.
Migracja 3 → 4 to jedno `ALTER TABLE`. Ten sam znacznik jedzie na Dysk w `appProperties.kind`,
żeby drugie urządzenie wiedziało, co to jest; brak wartości znaczy spotkanie, więc stare pliki
działają bez zmian.

**Nagrywanie.** Rozszerzamy `RecordingService` o tryb `CALL`, a nie piszemy drugiego serwisu.
Tryb `CALL` musi wyłączyć dwie rzeczy, które dziś są słuszne dla spotkań, a dla rozmowy zabójcze:
utratę audio focus przerywającą nagranie i kontrolę trybu audio, która traktuje `MODE_IN_CALL`
jak „nagranie nie ma sensu". Źródło dźwięku: `VOICE_RECOGNITION`, z `MIC` jako zapasem, jeśli
pierwsze nie wystartuje.

**Start i stop.** Start jest ręczny, bo inaczej być nie może: od Androida 14 usługa mikrofonu nie
może wystartować z tła, więc ani broadcast o stanie połączenia, ani automat nie mają prawa jej
uruchomić. Przycisk w aplikacji albo akcja w powiadomieniu, którą pokazujemy, gdy telefon jest
w trakcie rozmowy. Stop jest automatyczny: `TelephonyCallback` łapie `CALL_STATE_IDLE`, czekamy
1,5–2 s (debounce, bo system potrafi mrugnąć stanem) i domykamy plik. Dla VoIP, gdzie telefon nie
widzi połączenia, stopem jest powrót `AudioManager.mode` do `MODE_NORMAL` utrzymany przez kilka
sekund.

**Interfejs.** Bez nowej sekcji. W bibliotece na telefonie dochodzi przycisk „Nagraj rozmowę",
a wpisy rozmów dostają chip „Rozmowa" i domyślny temat „Rozmowa". Reszta ekranów bez zmian.
Na tablecie funkcja nie istnieje: brak przycisku, brak uprawnienia `READ_PHONE_STATE` w manifeście.

**To, czego nie ruszamy.** Nazwy bazowe plików, folder dnia, wysyłka z weryfikacją SHA-256,
zwalnianie kopii lokalnej, import z Dysku, ukrywanie wpisów bez kopii, jedna akcja naprawcza.
Rozmowa to spotkanie z inną etykietą, więc cała reszta działa bez wiedzy o nowym typie.

## Wersje: telefon i tablet mają się różnić na pierwszy rzut oka

Jedno `applicationId` (`pl.teczar.szuflada`) i ten sam klucz podpisu, bo klient OAuth jest z tym
związany i zmiana oznacza utratę dostępu do Dysku. Rozróżnienie robimy product flavors:

| Wariant | Nazwa w launcherze | APK | Co ma |
|---|---|---|---|
| `phone` | Szuflada · Telefon | `szuflada-telefon-<wersja>.apk` | tryb rozmów, `READ_PHONE_STATE` |
| `tablet` | Szuflada · Tablet | `szuflada-tablet-<wersja>.apk` | bez telefonii, bez tego uprawnienia |

To lepsze niż wykrywanie urządzenia w runtime, bo tablet nie dostaje uprawnienia, którego nigdy nie
użyje, a nazwy widać w launcherze i w plikach. Koszt: flaga `BuildConfig.FEATURE_TELEPHONY`,
trzy linijki manifestu w `src/phone/` i dwa `app_name`.

## Ryzyka, które trzeba mieć na stole

1. **HAL Motoroli wycisza mikrofon w trybie rozmowy.** Wtedy nie ma czego nagrywać i spike to wykaże.
2. **Rozmówca z głośnika jest za cichy dla Whispera.** Nagranie będzie, transkrypt nie.
3. **Bluetooth i słuchawka.** Tam nie ma drugiej strony, niezależnie od uprawnień.
4. **Prawo.** Nagrywanie własnej rozmowy na własny użytek w Polsce jest legalne, publikowanie nie.
   Aplikacja ma być do rozmów wewnętrznych, ale przy rozmowach z klientami warto o tym pamiętać.

Plan B, jeśli spike wypadnie negatywnie: Szuflada dostaje tylko import plików z Cube ACR przez
„Udostępnij" i tyle. Bez przycisku, który nic nie nagrywa.

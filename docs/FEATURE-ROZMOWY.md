# Nagrywanie rozmów telefonicznych

Wersja poprawiona po researchu. Poprzednia wersja twierdziła, że bez roota zostaje tylko
głośnomówiący i mikrofon. To było nieprawda i warto to zapisać, żeby nikt nie powtórzył błędu:
skoro słyszysz rozmówcę, jego głos da się odebrać. Nie zwykłą aplikacją, ale procesem
o uprawnieniach powłoki (uid 2000), uruchomionym przez ADB.

## Jak to naprawdę działa

Android blokuje aplikacjom trzecim źródła `VOICE_CALL`, `VOICE_UPLINK`, `VOICE_DOWNLINK`
i przechwytywanie dźwięku z ekranu, bo wymagają uprawnienia systemowego. Konto `shell`, do którego
dostajemy się przez ADB, ma te uprawnienia nadane fabrycznie. Sztuczka polega na tym, żeby nasz kod
uruchomić jako `shell`, a nie jako aplikację.

Trzy działające dowody, że to nie teoria:

| Projekt | Licencja | Jak | Co potrafi |
|---|---|---|---|
| ShizuCallRecorder | GPL-3.0 | Shizuku (ADB) + `AudioRecord` pod uid shell | obie strony, uplink i downlink rozdzielone w stereo, „działa też przy Bluetooth” |
| JemRec | Apache-2.0 | sam paruje ADB na 127.0.0.1 i trzyma demona uid 2000 | obie strony, przycisk w powiadomieniu, auto-stop, alerty ciszy |
| scrcpy `AudioDirectCapture` | Apache-2.0 | referencyjna implementacja przechwytywania pod shellem | źródło, z którego oba powyższe czerpały |

Co z tego wynika:

- działa na fabrycznym telefonie, bez roota, na Androidzie 11+,
- wymaga jednorazowego sparowania ADB i ponownego uzbrojenia po każdym restarcie (na Androidzie 11+
  przez debugowanie bezprzewodowe, bez komputera),
- jakość zależy od HAL-a producenta: jedne modele dają stereo rozdzielone, inne mono albo jedną stronę,
- VoIP (WhatsApp, Teams) jest loterią do Androida 13; sensowna obsługa pojawia się od Androida 14.

## Co to znaczy dla moto g200 5G

Ten model kończy wsparcie na Androidzie 12. Rozmowy przez operatora (GSM/VoLTE) są w zasięgu,
VoIP i Wi-Fi Calling praktycznie odpadają. Po restarcie tunel trzeba uzbroić jeszcze raz, bo bez
roota nie ma jak przetrwać rebootu.

## Dwie drogi, jedna decyzja

**Droga B — import z zewnętrznego rejestratora.** JemRec albo ShizuCallRecorder nagrywa rozmowę
u siebie, a Szuflada obserwuje ich katalog nagrań i tworzy z nich wpisy „Rozmowa” w swoim pipeline:
nazwa bazowa, folder dnia, wysyłka z SHA-256, zwolnienie kopii, transkrypt i PDF bez zmian.

Koszt: kilkaset linii importu i filtrów. Ryzyko regresji w istniejących funkcjach bliskie zeru,
bo nie dotykamy nagrywania spotkań. Minus: dwie aplikacje i przycisk nagrywania poza Szufladą.

**Droga A — własne przechwytywanie w Szufladzie.** Moduł z usługą shell (Shizuku UserService),
`AudioRecord` z `VOICE_CALL` albo parą `UPLINK`+`DOWNLINK`, zapis przez `ParcelFileDescriptor`
do katalogu staging, potem zwykły pipeline. Pełna kontrola UX: nasz przycisk, nasze powiadomienie,
nasz auto-stop.

Koszt: to nie jest „dorobienie funkcji”, a drugi silnik nagrywania. Oba projekty, które to robią,
mają po 2500–4000 linii owiniętych wokół ukrytych API Androida (`FakeContext`, `ActivityThread`,
`AttributionSource`, refleksja, obejścia na Androida 11 i 14). Do tego stały dług: aktualizacja
systemu potrafi to zabić, a każdy nowy telefon wymaga nowego testu.

## Rekomendacja po panelu

Panel (neon, hydrogen, flash-lite) był zgodny bez wyjątku: **B teraz, A tylko jeśli B zawiedzie
albo przeszkadza**. Trzy modele niezależnie policzyły to samo — import to dni, własny silnik to
tygodnie i ryzyko, którego nie da się zamknąć testami jednostkowymi.

Moja rekomendacja jest taka sama, z jednym zastrzeżeniem: najpierw sprawdzamy, czy moto g200 w ogóle
oddaje obie strony przy uchu i przez Bluetooth. Jeśli nie oddaje, obie drogi są martwe i zostaje root
albo przyznanie, że ten telefon tego nie potrafi.

## Próba go/no-go: godzina, cztery rozmowy

Do wykonania na telefonie, zanim napiszemy kod:

1. Zainstaluj JemRec i ShizuCallRecorder, sparuj ADB. Sprawdź `getprop ro.build.version.release`.
2. Nagraj cztery rozmowy po około 45 s, mówiąc naprzemiennie: przy uchu z wygaszonym ekranem
   (najważniejsza próba), przez Bluetooth, przy zablokowanym ekranie oraz jedną w trybie mono,
   jeśli aplikacja na to pozwala.
3. Zmierz poziomy kanałów: `ffmpeg -i plik -af volumedetect -f null -`, osobno dla L i R.
4. Próg GO: rozmówca powyżej −35 dBFS przy uchu i na Bluetooth, brak urwania po wygaszeniu ekranu,
   transkrypt Whispera czytelny. NO-GO: cisza, jedna strona albo proces ubijany przy blokadzie ekranu.
5. Zrób restart i zmierz, ile zajmuje ponowne uzbrojenie. To tarcie będziesz powtarzał codziennie.

## Jeśli wybierzemy A: jak zbudować, żeby nie zabić reszty

- Osobny moduł Gradle `:call-capture`, wchodzący tylko do wariantu `phone`. Tablet nie dostaje
  ani kodu, ani uprawnień.
- Przechwytywanie w procesie shell (Shizuku UserService), zapis przez `ParcelFileDescriptor`
  do katalogu staging. Shell nie dotyka Room ani Dysku, to zostaje w aplikacji.
- Nie piszemy strumieniowo do `.m4a` przez `MediaMuxer`, bo ubicie procesu zostawia plik bez
  nagłówka `moov`. Zapisujemy ADTS-AAC albo fMP4 i domykamy kontener na końcu, a po crashu przy
  starcie aplikacji.
- Odzysk: istniejący `RecordingRecovery` dostaje plik staging i robi z niego normalne nagranie.
- Nadzór: `pingBinder()`, `linkToDeath`, watchdog „brak nowych bajtów przez 2 s”, pomiar RMS obu
  kanałów. Cisza i jednostronność muszą być widoczne jako ostrzeżenie, nie milczeć.
- Licencje: z ShizuCallRecorder (GPL-3.0) nie bierzemy ani linijki, bo zaraża całą aplikację.
  JemRec i scrcpy są na Apache-2.0, z nich można adaptować, z notą licencyjną i opisem zmian.

## Interfejs, niezależnie od drogi

Przycisk „Nagraj rozmowę” w bibliotece na telefonie, aktywny w trakcie połączenia. Przy uchu
wygodniejsza bywa akcja w powiadomieniu, więc dajemy oba wejścia. Po zakończeniu rozmowy nagranie
zamyka się samo (`CALL_STATE_IDLE` plus 1,5–2 s debounce), a wpis dostaje chip „Rozmowa”, domyślny
temat „Rozmowa” i idzie tym samym torem co spotkania.

Gdy tunel ADB nie jest uzbrojony, przycisk nie udaje, że działa: pokazujemy baner z odnośnikiem
do Shizuku albo JemRec i jednym zdaniem, co trzeba zrobić.

## Baza i wersje

Kolumna `kind` w tabeli `meeting` (`MEETING`/`CALL`, domyślnie `MEETING`) i ten sam znacznik
w `appProperties.kind` na Dysku. Migracja 3 → 4 to jedno `ALTER TABLE`. Brak wartości znaczy
spotkanie, więc stare pliki działają bez zmian.

Wydania zostają rozdzielone na warianty: `Szuflada · Telefon` i `Szuflada · Tablet`, pliki
`szuflada-telefon-<wersja>.apk` i `szuflada-tablet-<wersja>.apk`. To samo `applicationId`
i ten sam klucz podpisu, bo klient OAuth jest z nimi związany.

## To, czego nie ruszamy

Nazwy bazowe plików, foldery dni, wysyłka z weryfikacją SHA-256, zwalnianie kopii lokalnej, import
z Dysku, ukrywanie wpisów bez kopii, jedna akcja naprawcza, tablet bez telefonii. Rozmowa jest
spotkaniem z inną etykietą i innym źródłem dźwięku, nie osobnym produktem.

## Prawo

Nagrywanie własnej rozmowy na własny użytek jest w Polsce legalne, publikowanie nie. Przy rozmowach
wewnętrznych problemu nie ma, przy rozmowach z klientami warto o tym pamiętać.

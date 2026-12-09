# Test: nagranie znika po Stop (30.11)

## Co podejrzewałem w kodzie
1. **Stop przy `phase == IDLE`** — `handleStop()` gasił usługę i nic więcej, a dziennik sesji
   (`files/rec/<id>/frame.log`) zostawał na dysku. Domknięcie następowało dopiero przy zimnym starcie
   aplikacji, więc nagranie „nie istniało" do restartu. To najlepszy kandydat na „raz mi zniknęło".
2. **Porzucenie Stop przez system** — `RecordingRepository.stop()` wołał `startService` i połykał wyjątek
   (`runCatching` + tylko `Log.w`), więc Stop mógł nie dotrzeć do usługi bez żadnego sygnału w UI.
3. **Błąd finalizacji** — mux albo zapis do bazy kończył się `publishFailure`, plik zostawał w `spots/`,
   ale wpisu w bibliotece nie było. Wygląda jak skasowane nagranie.

## Co zmieniono w 1.2.2
- **Domknięcie sierot przy Stop**: jeśli runtime jest IDLE, a dziennik istnieje, usługa finalizuje sesję
  zamiast tylko gasnąć (`handleStop` → `stop.recover`).
- **Sweep przy starcie nagrania**: po otwarciu mikrofonu usługa domyka wszystkie pozostałe dzienniki;
  wcześniej robił to tylko `Application.onCreate`, czyli raz na proces.
- **Stop nie ginie po cichu**: brak `startService` → fallback `startForegroundService` → komunikat w UI.
- **RecLog**: `files/diag/rec.log` (zewnętrzny katalog, `adb pull` bez roota) — zdarzenia:
  `service.action`, `start.request`, `stop.request`, `stop.recover`, `finalize.mux`,
  `finalize.persist`, `finalize.sessionDelete`, `failure`, `recover.*`, `recover.orphanAudio`.
- **Audyt przy starcie**: `recover.orphanAudio` loguje M4A w `spots/` bez wpisu w bazie — czyli dokładnie
  stan „plik jest, spotkania nie ma".

## Test do wykonania na urządzeniach (10 cykli)
Dla każdego cyklu: `Nagraj` → 20–30 s → `Stop` → sprawdzić kartę w bibliotece → `adb pull` logu.

Warianty, które muszą przejść:
1. Stop z otwartej aplikacji, 5×.
2. Stop z powiadomienia (ekran zgaszony), 2×.
3. Stop 2 s po starcie (przed pierwszymi ramkami).
4. Stop po 10 minutach (dłuższy mux).
5. Stop tuż po zabiciu procesu: `am force-stop` w trakcie nagrania → restart aplikacji → czy odzyskuje.
6. Stop offline (tryb samolotowy) — wpis w bibliotece ma zostać, wysyłka czeka.

Kryteria zaliczenia: wpis w bibliotece, plik w `files/spots/`, brak `failure` w logu, brak
`recover.orphanAudio` po restarcie, poprawny czas trwania (rozmiar/8 przy 64 kb/s).

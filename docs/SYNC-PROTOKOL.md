# Protokół synchronizacji — ustalenia (2026-12-07)

Konsultacja: `gemini-4-neon`, trzy rundy. Pierwsza runda była błędna, bo model dostał opis
aplikacji bez **celu** — doradzał jak przy audiobooku i zaproponował, żeby nie synchronizować
pozycji odtwarzania. Po dopisaniu celu (wewnętrzne spotkania offline, jedna osoba, dwa urządzenia)
odpowiedź się zmieniła. Poniżej to, co przyjmujemy, i to, czego nie przyjmujemy.

## Cel, który trzeba było dopisać

Nie audiobook, nie podcast. Narzędzie pracy jednej osoby do **wewnętrznych spotkań na sali**:
nagrywa telefonem (często bez sieci — sala bez Wi-Fi, tryb samolotowy), potem opracowuje na
tablecie e-ink. Jedynym kanałem między urządzeniami jest Dysk użytkownika. **Synchronizacja stanu
jest wymogiem produktu, nie opcją.**

## Co synchronizujemy, a co zostaje lokalne

| Dana | Gdzie | Reguła |
|---|---|---|
| Pozycja odtwarzania | Dysk (`MeetingAppState.playback`) | `{positionMs, updatedAtMs, deviceId, revision}` |
| Zakładki | Dysk (`MeetingAppState.bookmarks[]`) | LWW po `updatedAtMs`, unia po `id`, tombstone 30 dni |
| Temat, tryb tematu | Dysk | `topicUpdatedAtMs` rozstrzyga |
| Prędkość odtwarzania | **lokalnie** | w aucie 1,5×, przy notowaniu 1,0× — nie przenosimy tego |
| Dekoder, bufor, routing audio | **lokalnie** | zależne od sprzętu |
| Kopia offline (pin), cache, ścieżki | **lokalnie** | plik `pins/<fileId>.m4a` nigdy nie jedzie na Dysk |
| Metadane synchronizacji | **lokalnie** | `lastSyncedRevision`, kolejka operacji |

## Zakładki — model danych

Zakładka jest zakotwiczona **wyłącznie w osi czasu audio**, nigdy w identyfikatorze segmentu
transkryptu (transkrypt powstaje później, na desktopie, i może się zmienić):

```json
{ "id": "uuid-v4", "offsetMs": 734000, "label": "decyzja o budżecie",
  "tag": "DECYZJA", "createdAtMs": 0, "updatedAtMs": 0,
  "deletedAtMs": 0, "deviceId": "a1b2c3" }
```

Dopasowanie do transkryptu liczone w locie: najbliższy segment po `offsetMs`. Zakładki muszą
działać **przed** transkrypcją — także w trakcie nagrywania (znacznik „Ważne” z powiadomienia).

## Kiedy zapisujemy

- **Lokalnie:** co 5 s, przy pauzie, przy przewinięciu, przy `onStop`.
- **Dysk:** przy pauzie, przy przewinięciu (debounce 5 s), przy `onStop` oraz w tle najwyżej
  **co 90 s**, i tylko gdy pozycja zmieniła się o więcej niż 10 s.
- Brak sieci → kolejka `WorkManager` z ograniczeniem `CONNECTED`; wpis w kolejce jest trwały
  (Room), przeżywa zamknięcie aplikacji i wielogodzinny tryb samolotowy.

## Scalanie

1. **Pozycja:** wygrywa nowsza `updatedAtMs`. Dialog „Dwie pozycje odsłuchu” tylko wtedy, gdy oba
   urządzenia zmieniały pozycję offline od ostatniej wspólnej `revision` **i** różnica > 15 s.
2. **Zakładki:** unia po `id`; przy tym samym `id` wygrywa większe `updatedAtMs`, remis →
   deterministycznie po `deviceId`. Usunięcie = `deletedAtMs`, nie kasowanie wpisu.
3. **Temat:** nowsze `topicUpdatedAtMs`.
4. **Zapis dokumentu:** przed wysłaniem sprawdź `revision` na Dysku; jeśli się zmieniła — pobierz,
   scal ponownie, dopiero potem zapisz. Wyścig nie może kończyć się cichym nadpisaniem.

## Czego NIE przyjmujemy od modelu

Neon w trzeciej rundzie zaproponował **porzucenie jednego dokumentu stanu na rzecz plików
append-only per urządzenie** (`events_<deviceId>.jsonl`). Nie robimy tego:

- mamy już `revision` + `deviceId` + tombstone i 3-way merge, więc problem nadpisywania rozwiązuje
  kontrola `revision` przed zapisem (optimistic concurrency), a nie zmiana architektury;
- append-only oznacza listowanie i pobieranie wielu plików na spotkanie przy każdym odświeżeniu —
  koszt API i czasu rośnie liniowo z liczbą spotkań;
- pliki rosną bez końca i wymagają własnego kompaktowania.

Jeśli w praktyce zobaczymy utratę zakładek, wrócimy do tego z danymi, nie na wiarę.

## UI stanu synchronizacji (reguła)

- **Brak sieci to stan normalny, nie błąd.** Żadnych czerwonych komunikatów.
- Po zapisie lokalnym: „Zapisano na urządzeniu”; w offline dodatkowo neutralne „Czeka na sieć (N)”.
- Alarm dopiero, gdy sieć **jest**, a wysyłka wymaga reakcji: wygasłe logowanie, brak miejsca,
  powtarzający się błąd.

## Dodatki do rozważenia (tanie, z tej samej rozmowy)

- Sprawdzenie wolnego miejsca przed startem długiego nagrania.
- Opcjonalny tryb „Nie przeszkadzać” na czas nagrywania.
- Znacznik „Ważne” z powiadomienia (mamy już akcje Stop i Dodaj temat) → zakładka po nagraniu.
- 2–3 szybkie tagi zakładki: Decyzja / Zadanie / Do przemyślenia.

## Kolejność wdrożenia

1. Zakładki w `MeetingAppState` + lista na karcie + tap-to-seek (mamy `seekTo`).
2. Prędkość odtwarzania + skoki −10/+15/+30 s (lokalne, per urządzenie).
3. `skipSilenceEnabled`.
4. Znacznik „Ważne” w powiadomieniu podczas nagrywania.
5. Kontrola `revision` przed zapisem dokumentu stanu (jeśli jeszcze nie ma).

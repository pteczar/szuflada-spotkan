# Uczestnicy, książka adresowa i mail z podsumowaniem

Decyzja z 2026-12-07: lista uczestników **nie jest dodatkiem** — awansuje do rdzenia produktu.
Uzasadnienie użytkownika: przy każdym spotkaniu chce wiedzieć, kto był, a lista ma rosnąć jak
książka telefoniczna i służyć do wysłania podsumowania jednym ruchem. To oszczędność czasu, nie ozdoba.

## 1. Model danych

```text
person        (id PK, name, email?, phone?, note?, createdAtMs, updatedAtMs, deletedAtMs, deviceId)
attendee      (meetingId, personId, role, createdAtMs, updatedAtMs, deletedAtMs, PK(meetingId, personId))
```

- `role`: `PROWADZACY` / `UCZESTNIK` / `OBSERWATOR`. Domyślnie `UCZESTNIK`, prowadzący oznaczany jednym klikiem.
- `person` jest globalna (nie per spotkanie). Dodanie nowej osoby przy spotkaniu **od razu** dopisuje ją
  do książki adresowej — tak lista rośnie sama, bez osobnego „zarządzania kontaktami”.
- Podpowiedzi przy dodawaniu: sortowane po `lastUsedAtMs` malejąco, potem alfabetycznie; pokazujemy też
  liczbę spotkań z daną osobą („Anna — 7 spotkań”), bo to najlepszy filtr przy dużej liście.
- `attendee` nie duplikuje imienia i maila — to zawsze referencja do `person`. Zmiana maila w książce
  poprawia go we wszystkich spotkaniach.
- Usuwanie: tombstone (`deletedAtMs`), nigdy twarde kasowanie. Osoba usunięta z książki zostaje
  w historii spotkań jako „(usunięta)”, żeby nie zniknęła z protokołu przeszłego spotkania.

## 2. Synchronizacja

- `attendee` jedzie w `MeetingAppState` (ten sam dokument co pozycja i zakładki):
  `attendees: [{personId, role, updatedAtMs, deletedAtMs}]`, scalanie unią po `personId` + LWW.
- `person` jedzie w osobnym dokumencie `contacts.json` w `appDataFolder`: `{schema, revision, deviceId,
  people: [...]}`. Scalanie: unia po `id`, LWW po `updatedAtMs`, tombstone 30 dni.
- Reguła ostrożności: jeśli osoba jest edytowana offline na obu urządzeniach, wygrywa nowsza
  `updatedAtMs`; przy remisie → deterministycznie po `deviceId`. Konflikt maila pokazujemy tylko wtedy,
  gdy oba są niepuste i różne — wtedy wybór należy do użytkownika.
- Książka adresowa rośnie wolno (dziesiątki rekordów), więc jeden dokument w `appDataFolder` wystarcza;
  nie dzielimy jej na pliki per osoba.

## 3. Mail z podsumowaniem — jedno kliknięcie

Zasada nadrzędna: **aplikacja nie wysyła nic sama.** Buduje gotową wiadomość i oddaje ją do klienta
poczty użytkownika.

- `Intent.ACTION_SEND`, `type = "message/rfc822"`, `EXTRA_EMAIL` = adresy uczestników z `email != null`,
  `EXTRA_SUBJECT` = `Spotkanie: <temat> — <data>`, `EXTRA_TEXT` = podsumowanie (deterministyczne) +
  lista decyzji/zadań, `EXTRA_STREAM` = PDF notatki przez `FileProvider` (jeśli plik jest już na Dysku,
  pobieramy kopię do cache i udostępniamy jako strumień).
- Brak uprawnień Gmaila, brak sekretów, brak wysyłki po stronie aplikacji → zgodne z zakazem
  „żadne treści spotkań nie opuszczają Dysku bez decyzji użytkownika”. Kliknięcie „Wyślij” jest decyzją.
- Odbiorcy domyślnie w polu DW/Do, ale **edytowalni** — czasem podsumowanie idzie tylko do prowadzącego.
- Gdy nie ma PDF: załączamy transkrypt `.txt`. Gdy nie ma ani PDF, ani transkryptu: przycisk nieaktywny
  z wyjaśnieniem („Najpierw transkrypt albo notatka”).
- Wariant późniejszy (decyzja do podjęcia): szkic przez Gmail API (`gmail.compose`) — pozwala wysłać
  z aplikacji bez klienta poczty, ale wymaga rozszerzenia zgody OAuth. Domyślnie **nie** robimy tego teraz:
  intent jest tańszy i bezpieczniejszy.

## 4. Co to daje w praktyce

1. Po spotkaniu: „Uczestnicy” → dodajesz trzy osoby (dwie już są w książce z poprzednich spotkań).
2. Po transkrypcie i notatce: „Wyślij podsumowanie” → klient poczty z gotowym tematem, treścią,
   odbiorcami i PDF-em w załączniku.
3. Za miesiąc: przy kolejnym spotkaniu wystarczy wpisać trzy litery nazwiska.

## 5. Kolejność

1. `person` + `attendee` + UI na karcie spotkania (dodawanie, role, podpowiedzi) — bez synchronizacji.
2. Synchronizacja `attendees` w `MeetingAppState` + `contacts.json`.
3. Mail z podsumowaniem przez intent (wymaga gotowego podsumowania i PDF — dziś podsumowanie to
   „Wybrane fragmenty”, więc mail startuje z treścią transkryptu, a pełny akapit dochodzi później).
4. Później: mapowanie mówców z desktopowej diaryzacji na uczestników.

## 6. Parowanie mówców — decyzja (bez AI)

Automatyczne rozpoznawanie mówców **odrzucone przez użytkownika**: „nie brałbym ai albo automatu, bo to robi
błędy”. Parowanie jest w 100% ręczne:

- Transkrypt pokazuje `Mówca 1`, `Mówca 2`, `Mówca 3` (etykiety z diaryzacji desktopowej, jeśli jest).
- Użytkownik przypisuje każdej etykiecie osobę z listy obecności jednym klikiem.
- Brak przypisania = zostaje `Uczestnik 1`, `Uczestnik 2` — transkrypt nigdy nie czeka na decyzję.
- Przypisanie zapisuje się w dokumencie stanu (`speakerMap: {label → personId}`), więc drugie urządzenie
  widzi te same nazwiska. Mapowanie jest per spotkanie, nie per osoba — nie budujemy profili głosowych.

### Tryb „śmieszne nazwy” (opcja, domyślnie wyłączony)

- Zamiast `Mówca 1` aplikacja może pokazać nazwę typu **„Różowa alpaka”**, **„Niebieski niedźwiedź”**,
  **„Zielona wydra”** — jak w Google Meet. Zestaw nazwa + ikona/emoji przypisany do etykiety.
- **Ikony „jajowe”** przy nazwach mówców: emoji lub prosty wektor (alpaka, miś, wydra, pingwin) w kolorowym
  kółku. **BOOX Note Air5 C ma panel kolorowy** (ograniczona paleta, rząd 16 wyrazistych kolorów), więc kolor
  jest pełnoprawnym nośnikiem znaczenia, a nie ozdobą.
- Zasady palety dla E-inku kolorowego: maksymalnie 8–10 kolorów na całą aplikację, mocno nasyconych
  (czysty czerwony, zielony, niebieski, pomarańczowy, fiolet); bez pasteli, bo po filtrze zlewają się z tłem;
  kolor jako **wypełnienie** z ciemnym symbolem, nie cienka kolorowa kreska; kontrast ≥3:1 wobec tła.
- Kolor nigdy nie jest jedynym rozróżnikiem: każda etykieta mówcy dostaje **kolor + kształt/emoji + nazwę**,
  bo przy 16 kolorach dwie podobne zielenie i tak się zleją, a przy odświeżaniu panelu odcień potrafi skoczyć.
- Tryb włączany **przy eksporcie** (checkbox „Zabawne nazwy w dokumencie” w arkuszu generowania PDF/maila),
domyślnie wyłączony, zapamiętywany per urządzenie. Nie jest to ustawienie globalne — decydujesz przy każdym
dokumencie, bo raz chcesz protokół, a raz wesołe podsumowanie dla zespołu.
- Wybór należy do użytkownika przy pierwszym parowaniu: „Nazwij po ludzku czy na wesoło?”.

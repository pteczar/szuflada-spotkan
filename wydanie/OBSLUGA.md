# Szuflada spotkań — instrukcja obsługi

Wersja 1.0.0 · BOOX Note Air5 C (Android 15) i Motorola moto g200 5G (Android 11/12)

## Co robi aplikacja

Nagrywa mikrofonem spotkanie, zapisuje je na Twoim Dysku Google w folderze daty,
a po transkrypcji na komputerze pokazuje dosłowne cytaty, pełny transkrypt i notatkę PDF.
Nie używa modeli językowych ani chmury do streszczeń — cytaty wybiera deterministycznie z tekstu.

## Pierwsze uruchomienie

1. Zainstaluj APK (patrz „Instalacja”).
2. Dotknij **Nagraj** — system zapyta o mikrofon. Zgoda jest potrzebna tylko do nagrywania;
   bez konta Google i bez internetu też możesz nagrywać.
3. Otwórz **Ustawienia → Połącz Dysk Google**, wybierz konto i **zapisywalny folder**
   (np. „Moje spotkania”). Ta sama para konto + folder na drugim urządzeniu daje tę samą szufladę.
4. Zezwól na powiadomienia (Android 13+). Dzięki nim **Stop** jest dostępny także
   po wyjściu z aplikacji.

Uprawnienie do Dysku jest pełne, bo aplikacja musi: pokazać ostatnio otwierane pliki
(także spoza biblioteki), przenieść wskazany plik do folderu spotkania i zapisać w prywatnej
przestrzeni aplikacji dane potrzebne do odtworzenia biblioteki. Nic nie jest wysyłane
poza Twoje konto Google.

## Nagrywanie

1. **Nagraj** (na liście lub w karcie). Pojawia się licznik, godzina startu i **Stop**.
2. Możesz przejść do BOOX Notes, pisać rysikiem, zgasić ekran, zamknąć etui.
   Nagrywanie trwa dalej; po powrocie widzisz tę samą sesję.
3. **Stop** w aplikacji albo w powiadomieniu. Plik jest od razu w szufladzie.
4. Pytanie **„Jaki był temat spotkania?”** — wpisz temat i **Zapisz temat** albo **Pomiń**.
   Zamknięcie pytania nic nie psuje; wrócisz do niego później przyciskiem **Zmień temat**.
   Puste pole oznacza tytuł **Bez tematu**.

Jedno dotknięcie **Nagraj** = jedno nagranie. Drugie dotknięcie w trakcie nie tworzy kopii.

## Co dzieje się z plikami

Folder daty (data **początku** nagrania), np. `2026-12-04/`:

```
2026-12-04_10-00_10-45 — Plan wyjazdu.m4a
2026-12-04_10-00_10-45 — Plan wyjazdu.txt
2026-12-04_10-00_10-45 — Plan wyjazdu.pdf
2026-12-04_10-00_10-45 — Plan wyjazdu.podsumowanie.md
```

Po północy nazwa zawiera też datę końca: `2026-12-04_23-50_2026-12-05_00-15`.
Polskie znaki są zachowane, znaki niedozwolone w Windows/macOS zastępowane `-`.
Zmiana tematu zmienia nazwy audio, podsumowania i tych załączników, które mają ustawione
„Taka jak nagranie”; pliki z własną nazwą zostają.

## Wysyłka i kopia offline

- Po **Stop** plik czeka w kolejce („oczekuje na wysłanie”) i można go od razu odsłuchać.
- Po wysłaniu aplikacja sprawdza plik na Dysku (rozmiar, wersja, SHA-256). Dopiero wtedy
  usuwa roboczą kopię. Jeśli czegokolwiek nie potwierdzi, nagranie zostaje na urządzeniu.
- **Zachowaj offline** przypina pełny plik na tym urządzeniu. **Usuń pobraną kopię**
  zwalnia miejsce tylko tutaj — plik na Dysku i kopia na drugim urządzeniu zostają.

## Transkrypcja na komputerze (Windows lub macOS)

1. Zainstaluj lokalny Whisper i launcher — szczegóły w `desktop/README.md`.
2. Upewnij się, że plik M4A jest pobrany na komputer (Dysk Google dla komputerów:
   „Dostęp offline”).
3. Kliknij plik prawym przyciskiem → **Transkrybuj nagranie** (Windows: „Wyślij do”,
   macOS: Quick Action / Otwórz za pomocą).
4. Powstaje `<ta sama nazwa>.txt` w tym samym folderze. Po synchronizacji na telefonie
   pojawiają się cytaty.

Aplikacja nie transkrybuje i nie potrzebuje do tego internetu na telefonie.
Błędny albo przerwany przebieg nie nadpisuje poprzedniego poprawnego TXT.

## Odsłuch i wznowienie

Odtwarzacz jest jeden na całą kartę: odtwarzanie, pauza, suwak, ±15 s, **Wznów od…**.
Źródło jest zawsze opisane („Odsłuch z urządzenia” / „Odsłuch z Dysku”).
Pozycja zapisuje się przy pauzie, przewinięciu i wyjściu z aplikacji; po synchronizacji
drugie urządzenie wznawia w tym samym miejscu (tolerancja 2 s). Jeśli oba urządzenia
grały offline niezależnie, aplikacja pokaże dwie pozycje do wyboru.

## Karta spotkania

Zakładki w stałej kolejności: **Podsumowanie**, **Transkrypt**, **Notatka PDF**.

- **Podsumowanie** — 3–5 dosłownych cytatów w kolejności rozmowy. Dotknięcie czasu
  przenosi do tego miejsca w nagraniu. Brak TXT → **Dodaj transkrypt**.
- **Transkrypt** — pełny tekst; wiersze z poprawnym czasem mają przycisk odsłuchu.
  Tekst bez czasu (albo czas poza nagraniem) jest nadal widoczny i przeszukiwalny.
- **Notatka PDF** — strony z przewijaniem i powiększeniem; **Dodaj PDF** wskazuje plik
  z Dysku albo przyjmuje PDF udostępniony z BOOX Notes.

Plik `<nazwa>.podsumowanie.md` jest tworzony automatycznie po pojawieniu się tekstu
i aktualizowany po zmianie tematu lub transkryptu. Na obu urządzeniach to jeden plik.

## Szukanie

- **Treść** — szuka w transkryptach, pokazuje fragment, temat i dzień; dotknięcie
  otwiera właściwe miejsce w zakładce Transkrypt.
- **Temat** — działa też bez transkryptu.
- **Data** — pojedynczy dzień albo zakres włącznie; można łączyć z treścią i tematem.
- Wyszukiwanie nie wymaga polskich znaków: „zrodlo” znajdzie „źródło”. Działa offline
  na pobranym indeksie.

## BOOX — ustawienia do potwierdzenia na egzemplarzu

Poniższe punkty opisują konfigurację przewidzianą dla tego modelu. Zostaną
potwierdzone na Twoim egzemplarzu podczas odbioru i wtedy trafią tu jako sprawdzone.

- Aplikacja nie blokuje usypiania; podczas nagrywania trzyma proces i mikrofon.
- W BOOX Settings → **Power** wyłącz „Auto power off” na czas spotkania; tryb uśpienia
  jest bezpieczny (nagrywanie trwa), ale twarde wyłączenie odetnie ostatnie sekundy
  i plik zostanie oznaczony jako **Nagranie przerwane**.
- Aby wrócić do sesji: ikona aplikacji w pasku zadań albo powiadomienie „Nagrywanie”.
- Jasność i odświeżanie: aplikacja używa jasnego motywu o wysokim kontraście;
  na E Ink wyłącz animacje systemowe, jeśli są włączone.

## Aktualizacja

```
adb -s <SERIAL> install -r Szuflada-spotkan.apk
```

Aktualizacja zachowuje nagrania, kopie offline, kolejkę, ustawienia konta i pozycję
odsłuchu. Nie odinstalowuj aplikacji — to usuwa dane.

## Gdy coś nie działa

| Objaw | Co zrobić |
|---|---|
| „Brak dostępu do folderu” | Ustawienia → **Połącz ponownie** lub **Wybierz folder** |
| Brak sieci, nagranie lokalne | Odsłuch działa; wysyłka wznowi się sama |
| „Nie udało się potwierdzić kopii na Dysku” | **Ponów**; plik zostaje na urządzeniu |
| Brak cytatów | Dodaj TXT (transkrypcja na komputerze) |
| PDF się nie otwiera | Plik uszkodzony lub z hasłem — wskaż inny |
| Transkrypcja nie startuje | Sprawdź `desktop/README.md`: Python, ffmpeg, model, plik offline |
| „Brak bibliotek CUDA” | Skrypt sam przełącza się na CPU (int8). Jeśli błąd wraca, uruchom z `--device cpu --compute-type int8` |

## Prywatność

Nagrania i teksty zostają na Twoim Dysku i na Twoich urządzeniach. Aplikacja nie ma
telemetrii treści, nie wysyła spotkań do narzędzi deweloperskich i nie generuje
podsumowań modelem językowym.

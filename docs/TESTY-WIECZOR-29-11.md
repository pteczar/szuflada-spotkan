# Testy wieczorne 29.11.2026 (wersja 1.1.3, oba urzadzenia)

## Zaliczane
- Wyszukiwanie w tresci transkryptow: wpisanie "wyjazd" zawęża liste do spotkania z TXT; chip "Wyczysc filtr" dziala.
- Przewijanie ±15 s na pliku strumieniowanym z Dysku: 00:00 -> 00:15 -> 00:00, odtwarzacz nie pada.
- Transkrypt z Dysku: podpiety automatycznie, segmenty z czasami, "Wybrane fragmenty" z dwoma cytatami.

## Do potwierdzenia / podejrzenia bledow
1. "Zachowaj offline" — po tapnieciu etykieta sie nie zmienia, w katalogu aplikacji nie ma zadnego pliku audio.
   Mozliwe przyczyny: brak obslugi kliknięcia w chip, pobieranie do innego katalogu, blad cichy.
   Jutro: sprawdzic kod akcji offline + logcat; jesli dziala, sprawdzic odtwarzanie w trybie samolotowym.
2. Udostepnienie PDF do Szuflady (sciezka notatki BOOX Notes) — aplikacja jest na liscie udostepniania i przyjmuje intent,
   ale nie pokazuje dialogu wyboru spotkania ani potwierdzenia dodania. Nie potwierdzono, czy plik zostal dolaczony.
   Jutro: sprawdzic ViewModel obslugi ACTION_SEND z PDF i zakladke "Notatka PDF".

## Jutro (kolejnosc)
1. Test na zywo: nagranie w trakcie spotkania (ekran zgaszony na BOOX), po Stop karta nowego spotkania, upload, widocznosc na drugim urzadzeniu.
2. PDF: BOOX Notes -> udostepnij do Szuflady -> wybor spotkania -> plik widoczny na obu urzadzeniach.
3. Offline: pobranie, tryb samolotowy, odtwarzanie, restart aplikacji.
4. Po wdrozeniu: przegladarka folderow, tworzenie folderu, zmiana i odlaczenie folderu roboczego.

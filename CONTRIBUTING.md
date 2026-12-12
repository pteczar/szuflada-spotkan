# Jak pracujemy

Repozytorium jest prywatne i jednoosobowe, ale prowadzimy je jak zespół: board, issue, branch,
pull request. Nie dlatego, że lubimy ceremonie, tylko dlatego, że po tygodniu nikt nie pamięta,
po co zmienił `hiddenAt` w skanie.

## Obieg pracy

1. Issue na boardzie: co jest zepsute albo czego brakuje, jaki jestDowód (zrzut, log, numer wersji).
2. Branch od `main`: `feat/krotki-opis`, `fix/krotki-opis`, `docs/...`.
3. Kod plus test, jeśli zmiana dotyczy reguły, którą da się sprawdzić bez urządzenia.
4. Pull request z opisem: co się zmieniło, jak sprawdzone, czego nie sprawdzono.
5. Merge dopiero, gdy `./gradlew :app:testReleaseUnitTest` jest zielone i przynajmniej jedno
   urządzenie zostało przetestowane ręcznie. Wynik testu wpisujemy w PR, nie „powinno działać".

## Commity

Jedno zdanie po polsku, bez „update" i „fix". Jeśli commit zmienia zachowanie widoczne dla
użytkownika, mówi o tym wprost: „Ukrywanie wpisow bez kopii + jedna akcja naprawcza (1.9.2/197)”.
Wersja w nawiasie pomaga znaleźć build, którego dotyczy zmiana.

## Czego nie wrzucamy

Keystore'ów, `keystore.properties`, `local.properties`, tokenów OAuth, zbudowanych APK i logów
watchera. `.gitignore` to łapie, ale i tak patrz na `git status` przed commitem.

## Gdzie pytać o decyzje

Wymagania są w `docs/BRIEF.md`, kontrakt pracy w `docs/CONTRACT.md`, decyzje projektowe
w `docs/SYNC-PROTOKOL.md` i `docs/AUDYT-UX-2026-12-09.md`. Jeśli kod przeczy dokumentowi,
dokument jest źródłem prawdy do momentu, w którym świadomie go zmienimy.

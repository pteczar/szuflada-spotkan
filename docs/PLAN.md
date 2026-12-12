# Co dalej

Lista jest krótka, bo większość rzeczy już działa. Kolejność ma znaczenie: najpierw to, co blokuje
normalne używanie, potem porządki, na końcu rzeczy odłożone świadomie.

## Teraz

1. **OAuth poza tryb Testing.** Ekran zgody jest w trybie testowym, więc konto spoza listy dostaje
   `403 access_denied`. Trzeba przejść weryfikację albo przynajmniej dodać konta testowe i wiedzieć,
   kiedy wygasa token odświeżania (w praktyce koło 7 dni).
2. **Testy jednostkowe dla usuwania, ponownej wysyłki i odtwarzania.** 224 testy pokrywają reguły
   nazw, duplikaty, seek i synchronizację, ale `trashOnRequest`, `reuploadMissingAudio`
   i `PlaybackController` nadal nie mają własnych testów. To najsłabsze miejsce w zestawie.
3. **Pomiar czasów transkrypcji dla `medium` i `turbo` na tym sprzęcie.** Wiemy, że `large-v3`
   na GTX 1050 potrzebuje 7 godzin na 47 minut audio. Trzeba mieć liczby dla pozostałych modeli,
   żeby domyślne ustawienie było decyzją, a nie wiarą.

## Potem

4. **Minifikacja R8 z regułami `-keep`** dla Gsona, Room i Media3. Zysk w rozmiarze 51 MB → 40–45 MB.
   Odłożone, bo unieważnia dotychczasowe dowody odbioru i wymaga ponownego przejścia A01–A16.
5. **Udostępnianie nagrania z aplikacji** (share intent), żeby transkrypcję można było odpalić
   bez szukania pliku w Dysku.
6. **Wymiana czterech ikon Material** na własne wektory, dla spójności z resztą.
7. **CI: build i testy na pushu.** Na razie wszystko idzie z lokalnej maszyny, więc „zielone"
   znaczy „u mnie zielone".

## Odłożone świadomie

- **macOS** dla pipeline'u transkrypcji. Windows wystarcza, dopóki jest jedna maszyna.
- **Kosz w aplikacji.** Zamiast niego jest `hiddenAt` i kosz Dysku. Trzeci kosz to trzeci stan
  do wytłumaczenia użytkownikowi.
- **Rejestr „co jest na jakim urządzeniu".** Odrzucony przez trzy modele i przez zdrowy rozsądek.

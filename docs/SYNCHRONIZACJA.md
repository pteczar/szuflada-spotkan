# Synchronizacja między urządzeniami

Dysk jest jedynym kanałem. Aplikacja nie ma serwera, więc każde urządzenie ma własną bazę
i zna tylko swoje kopie lokalne. Wiedza o drugim urządzeniu bierze się z tego, co leży na Dysku.

## Cztery stany i jedna akcja naprawcza

| Lokalnie | Na Dysku | Co widzi użytkownik | Akcja |
|---|---|---|---|
| jest | jest | „Na Dysku”, odsłuch z urządzenia | brak |
| jest | nie ma | „Nagranie tylko na urządzeniu” | „Wyślij na Dysk” |
| nie ma | jest | „Odsłuch z Dysku” | „Pobierz na urządzenie” |
| nie ma | nie ma | wpis znika z biblioteki | brak |

Czwarty stan to zasada „usunąłeś wszędzie, to go nie ma”. Wpis dostaje `hiddenAt` i wypada
z listy, ale rekord zostaje w bazie. Jeśli plik wróci z kosza Dysku, wrócą też tytuł i pozycja
odsłuchu, bo nikt nie kasował metadanych.

Etykiety akcji pochodzą z `SyncRules` i są testowane jednostkowo. Jeden przycisk w karcie,
dwie etykiety, zero menu.

## Kiedy ukrywamy, a kiedy nie

Ukrywamy tylko wtedy, gdy jednocześnie: pliku nie ma na Dysku, nie ma kopii lokalnej i dzień
spotkania został wylistowany bez błędu. Ten trzeci warunek jest ważniejszy, niż wygląda. Bez niego
chwilowy brak sieci albo ucięta paginacja wygląda jak skasowane pliki i biblioteka potrafi
wyparować.

Dni rozpoznajemy po nazwie (`2026-12-09`), nie po identyfikatorze folderu. Po ponownym wskazaniu
biblioteki stare wpisy mają nieaktualny `dayFolderId` i inaczej nigdy nie trafiałyby do sprzątania.
Tę wpadkę naprawiliśmy w 1.9.6.

## Dwa rodzaje usunięcia

„Usuń tylko z tego urządzenia” zostawia pliki na Dysku i wpis `tombstone` ze `scope = LOCAL`.
Takie spotkanie ma ekran „Usunięte z urządzenia” i przycisk „Przywróć”.

„Usuń wszędzie” wysyła pliki do kosza Dysku i zapisuje `scope = REMOTE`. Taki wpis nie wraca na
listę, bo nie ma czego przywracać.

## Czego świadomie nie synchronizujemy

Inwentarza „co jest na jakim urządzeniu”. Trzy modele (neon, hydrogen, flash-lite) dostały to samo
pytanie i wszystkie trzy odradzały: przy dwóch urządzeniach bez serwera taki rejestr się rozjeżdża,
a do żadnej decyzji użytkownika nie jest potrzebny. Wystarczy wiedzieć, co jest tu i co jest na
Dysku.

Prędkości odtwarzania, wyboru dekodera i routingu audio też nie ruszamy. W aucie 1,5×, przy
notowaniu 1,0× — to należy do urządzenia.

Pozycja odtwarzania i zakładki jadą na Dysk, bo konflikt „skończyłeś na telefonie, zaczynasz na
tablecie” jest realny. Rozstrzyga człowiek: aplikacja pokazuje wybór, nie zgaduje.

## Znane przypadki brzegowe

- Plik w koszu Dysku, kopia lokalna na tablecie: wpis zostaje, bo to jedyna kopia. Usunięcie
  ręczne, świadomą decyzją.
- Dwa urządzenia z różnymi wersjami aplikacji: starsza może nie znać `hiddenAt` i pokaże wpis,
  którego nowsza już nie widzi. Aktualizuj oba.
- Zmiana folderu biblioteki: dopasowanie idzie po nazwie dnia i nazwie bazowej, więc pliki
  pozostają rozpoznane, ale `dayFolderId` w starych wpisach jest nieaktualny.

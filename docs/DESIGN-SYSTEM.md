# Szuflada spotkań — interfejs na BOOX i telefon

[Otwórz makiety](MAKIETY.html). HTML działa z lokalnego pliku. Na BOOX-ie wybierz czas przy cytacie, a potem przejdź do transkryptu. Na telefonie otwórz „Plan wyjazdu” lub „Bez tematu”. Przyciskiem **Nagraj** przejdziesz do przykładowej sesji, po **Stop** zobaczysz pytanie o temat. Pod urządzeniami są stany wyboru folderu, dopasowania dokumentów oraz przechowywania nagrania. Zakładki, skoki czasu, filtr tekstu i nadawanie tematu są interaktywne. Nagrania, wynik wyszukiwania, pliki i uprawnienia we wzorcach to dane przykładowe.

## Układ i nawigacja

**Telefon i wąskie okno BOOX-a.** Szuflada i karta spotkania zajmują osobne ekrany. Powrót z karty przywraca zapytanie, zakres dat i miejsce na liście. Akcja **Nagraj** jest dostępna z listy także przed połączeniem Dysku. Ustawienia Dysku umieść w pasku szuflady. Powrót z ustawień pomaga kontynuować niedokończony wybór pliku lub udzielanie dostępu.

**Szerokie okno BOOX-a.** Gdy dwie kolumny pozostawiają czytelną szerokość tekstu, pokaż listę i szczegóły obok siebie. Orientacyjny próg to 840 dp szerokości dostępnego okna, z czego ok. 300 dp przypada na listę. Szczegóły można rozwinąć do widoku czytania pokazanego na makiecie. Przy dużej czcionce, podzielonym ekranie lub otwarciu klawiatury wybierz jedną kolumnę, jeśli miałoby dojść do obcięcia treści. Kieruj się wymiarami okna.

**Karta spotkania.** Kolejno data i godziny, temat i jego edycja, wspólny odtwarzacz, zakładki **Podsumowanie · Transkrypt · Notatka PDF**. Otwarcie z listy wybiera Podsumowanie. Wynik wyszukiwania po treści otwiera konkretną wypowiedź w Transkrypcie. Sekcja odtwarzania na małym ekranie powinna zmieścić sterowanie i co najmniej początek pierwszego cytatu przy standardowej wielkości pisma. Przewijanie treści i zmiana zakładek zachowują odtwarzacz oraz pozycję.

## Wartości do implementacji

To lokalny zestaw dla Szuflady, oparty na hierarchii informacji, odstępach i wzorcach przycisków, pól oraz zakładek z projektu Dune. Makietę i aplikację można odtworzyć bez dostępu do organizacyjnych bibliotek. Tło galerii oraz obramowania imitujące obudowy urządzeń występują tylko w dokumencie HTML.

| Rola | Wartość startowa | Zastosowanie |
|---|---|---|
| Tekst główny i kontrolki aktywne | `#1C201D` | Tytuł, oznaczenie bieżącej wypowiedzi, pełny przycisk, ikona. Tekst na pełnym przycisku biały. |
| Tekst pomocniczy | `#535953` | Data, długość, ścieżka, etykieta pola, opis połączenia. |
| Powierzchnia | `#FAFBF7`, na ekranie BOOX `#F7F8F4`, na telefonie `#FFFEFA` | Jasna kartka. Dla podglądu PDF zachowaj oryginalne tło dokumentu. |
| Obramowania | `#BABEB6` separator, `#656A64` ramka aktywnego pola lub przycisku | Separator oddziela elementy, czytelna ramka wyznacza kontrolkę. |
| Zaznaczony fragment | `#EAEDE5` i pionowa linia tekstu głównego 3 dp | Bieżąca wypowiedź zachowuje wyróżnienie również na E Ink. |
| Akcent nagrywania | `#963D26` z bielą na telefonie, na BOOX-ie tekst główny z bielą | **Nagraj** z kołem. **Stop** oznacz słowem i kwadratem. |
| Typografia Androida | Systemowa bezszeryfowa, zwykle Roboto | Temat 28–36 sp / 1,12, nagłówek sekcji 18–20 sp, tekst i cytat 16 sp / 24 sp, opis 14 sp / 20 sp. Znaczniki czasu cyframi tabelarycznymi. |
| Odstępy i obrysy | Siatka 4 dp, typowe odstępy 8, 12, 16, 24 i 32 dp | Marginesy telefonu 16–20 dp, tabletu 24–32 dp. Promień 8 dp dla akcji i pól, 12 dp dla odtwarzacza i paneli. |
| Aktywne pola | Minimum 48 × 48 dp, obrys fokusu 2 dp | Pole dotyku może wykraczać poza ikonę, lecz nie może nakładać się na inną akcję. Aktywna zakładka ma podkreślenie 3 dp. |

## Komponenty i ich zachowanie

| Miejsce | Wzorzec Android / Compose | Co ma widzieć i móc zrobić użytkownik |
|---|---|---|
| Szuflada i filtry | `Scaffold`, `LazyColumn` z trwałymi kluczami, `SegmentedButton`, pole wyszukiwania, przycisk daty | Wiersz zawiera temat lub „Bez tematu”, godziny od–do, długość, stan audio i dostępne materiały. Wybór **Treść** lub **Temat** zmienia pole. **Data** działa samodzielnie lub z tekstem. Wybrany dzień lub okres jest widoczny i łatwy do usunięcia. Wynik po treści pokazuje cytat i czas, gdy poprawny. |
| Nagrywanie | Główna akcja i stan sesji, powiadomienie systemu z akcją **Stop** | Podaj czas startu, czas trwania i stan mikrofonu. Po powrocie z Notes widać tę samą sesję. Odmowa uprawnienia wyjaśnia, dlaczego mikrofon nie działa, i pozwala ponowić zgodę lub otworzyć ustawienia. Po zatrzymaniu z powiadomienia użytkownik wraca do zapisanego nagrania i może dodać temat. |
| Temat i nazwy | `AlertDialog` lub dolny arkusz, `OutlinedTextField`, główna i drugorzędna akcja | Przed zapisem pokaż datę i zakres godzin w pełnej nazwie. **Zapisz temat** i **Pomiń** umożliwiają powrót do istniejącej pozycji w szufladzie. Przy zmianie tematu pokaż wpływ na powiązane pliki. |
| Odtwarzacz | Jedna sesja odtwarzania, przyciski, `Slider`, czas bieżący i długość | Odtwórz/pauza, ±15 s, przewijanie, **Wznów od…**, **Zachowaj offline** lub **Usuń pobraną kopię**. Zawsze wskaż źródło odsłuchu i dostępność. Przy braku internetu oraz pliku lokalnego pokaż „Nagranie dostępne na Dysku” i możliwość ponowienia po połączeniu. |
| Podsumowanie i transkrypt | Zakładki, wiersz cytatu z czasem, lista segmentów | 3–5 chronologicznych, dosłownych fragmentów, przy krótkim TXT może być mniej. Dostępny czas jest przyciskiem odsłuchu. Bez poprawnego czasu pokaż tekst bez akcji skoku. Brak TXT daje **Dodaj transkrypt**, pusty plik komunikat „Transkrypt nie zawiera tekstu”. Oddzielnie pokaż oczekiwanie na pobranie pliku i błąd jego odczytu. |
| Notatka PDF | Zakładka i czytnik stron z przewijaniem oraz powiększeniem | Nazwa, bieżąca strona i liczba stron. Przy braku pliku **Dodaj PDF**. PDF z Dysku lub z menu udostępniania BOOX Notes trzeba przypisać do właściwego nagrania. Przy uszkodzonym pliku udostępnij wybór innego. |
| Łączenie TXT/PDF | Lista wyboru, arkusz z podglądem, **Połącz** / **Przenieś i połącz** / **Pomiń** | Dokładne, jednoznaczne dopasowanie TXT nie przeszkadza dialogiem. Przy sugestii pokaż powód, datę oraz godziny kandydata. **Ostatnie nagrania** wybiera spotkanie. **Ostatnie na Dysku** wybiera plik o odpowiednim końcowym rozszerzeniu. Zawsze można przejrzeć foldery. Dla przenosin pokaż folder źródłowy i docelowy oraz wybór nazwy **Taka jak nagranie**, **Własna nazwa** lub **Zachowaj obecną**. |
| Sugestia tematu na podstawie PDF | Jednorazowy panel przy powiązanym spotkaniu | Pokaż nazwę PDF, obecny temat i proponowany temat. Dostępne **Użyj nazwy PDF**, **Edytuj temat** oraz **Pomiń**. Przy kilku możliwych spotkaniach wybór powiązania poprzedza propozycję nazwy. |
| Dostęp do Dysku | Ustawienia konta i biblioteki, systemowy wybór konta, wybór zapisywalnego folderu | Wyświetl aktywne konto i nazwę folderu. Oddziel utratę autoryzacji od braku sieci lub miejsca. Umożliw ponowne połączenie właściwego konta. Pierwsze lokalne nagranie można wykonać przed zakończeniem konfiguracji Dysku. |

## Stany zapisu i komunikaty

Wyświetlaj stan ostatniej potwierdzonej operacji. „Na Dysku” pojawia się po sprawdzeniu pliku. Oddziel kopię użytkownika od roboczej kopii oczekującej na wysyłkę. Gdy akcja wymaga zatrzymania odtwarzania lub dostępu do sieci, podaj przyczynę i kolejny możliwy ruch.

| Sytuacja | Komunikat na ekranie / dostępna akcja |
|---|---|
| Lokalny plik po Stop, sieć niedostępna | „Na tym urządzeniu · oczekuje na wysłanie”. Odtwarzanie lokalne działa. |
| Trwa wysyłka / trwa porównanie zawartości | „Wysyłanie” z postępem, jeśli znany, potem „Sprawdzanie pliku na Dysku”. |
| Błędna suma lub przerwany transfer | „Nie udało się potwierdzić kopii na Dysku. Nagranie jest na urządzeniu”. Dostępne **Ponów**. |
| Nagranie na Dysku / pobrane na tym urządzeniu | „Na Dysku” i **Zachowaj offline**, potem „Pobrano offline” i **Usuń pobraną kopię**. Usunięcie ma wyraźnie wskazywać to urządzenie. |
| Utrata dostępu / brak miejsca / plik w koszu | Wskaż konkretny powód i adekwatną czynność, np. **Połącz ponownie** lub **Wybierz folder**. Jeśli plik jest lokalnie, pokaż możliwość jego odsłuchania. |
| Dwie niezależne pozycje odsłuchu po pracy offline | Pokaż urządzenie, czas odsłuchu i datę zapisu przy obu pozycjach. Wybór ustala wspólny punkt wznowienia. |

## E Ink, dostępność i odbiór

- Stosuj przyciski z etykietą lub jednoznacznym symbolem i dostępną nazwą. Aktywność nagrywania opisuje tekst i stały symbol. Na BOOX-ie aktualizuj jedynie licznik, np. co 5 s, a stan **Stop** i komunikaty błędów pokaż natychmiast. Wyłącz pulsowanie, animowaną falę i ciągły autoscroll. Suwak aktualizuje się także po skoku z cytatu.
- Wprowadź opisy dla czytnika ekranu, np. „Odtwórz fragment od 12 minut i 34 sekund” i „Usuń pobraną kopię z tego urządzenia”. Powrót z dialogu przywraca fokus. TalkBack ogłasza start i stop sesji oraz błędy. Zmiana sekund nie powinna przerywać czytania. Klawiatura, dotyk i rysik mogą wykonać te same akcje.
- Wybór zakładki komunikuj przez nazwę, stan wybrania, pogrubienie i podkreślenie. Zwykły tekst ma osiągać kontrast co najmniej 4,5:1, duży tekst i istotne kontury kontrolek 3:1. Przy systemowej czcionce 200% tytuł i akcje mogą przejść do kolejnego wiersza. Szeroki podpis nie może zasłaniać odtwarzania.
- Podczas końcowego odbioru na obu urządzeniach sprawdź polskie etykiety, skalę szarości, portret i poziom, pierwszą zakładkę oraz przewijanie długiego TXT/PDF. Na BOOX-ie wykonaj przejście nagrywanie → Notatki BOOX → blokada → powrót. Na telefonie sprawdź zachowanie podczas zmiany orientacji, podniesionej klawiatury przy wpisywaniu tematu i powrotu z wyniku wyszukiwania.

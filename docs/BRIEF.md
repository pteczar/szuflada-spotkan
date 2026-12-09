# Szuflada spotkań · brief wykonawczy

**Zbuduj, zainstaluj i odbierz prywatną aplikację na dwa urządzenia z Androidem.** Użytkownik zapisuje odręczne notatki podczas spotkania na BOOX Note Air5 C. Chce wrócić na tablecie lub telefonie Motorola moto g200 5G do konkretnej wypowiedzi, mając razem nagranie, transkrypt, notatkę PDF i kilka cytatów. Przed spotkaniem ma nacisnąć jeden przycisk. Po spotkaniu może nadać temat. Organizacją plików, zapisem i synchronizacją zajmuje się aplikacja.

**Wydanie ma jeden odbiór końcowy. Celem kalendarzowym jest 4 grudnia 2026.** Cały opis poniżej wchodzi do tego wydania. Budowniczy może pracować w kilku etapach i z kilkoma agentami. Jedna osoba lub jeden agent prowadzący odpowiada za integrację, realną instalację na obu urządzeniach oraz naprawy po odbiorze. Pierwsza instalacja i uruchomienie prób następują po zintegrowaniu pełnego produktu. Budżet czasu nie zmienia kryteriów odbioru.

## Materiały do realizacji

| Plik w folderze | Do czego służy |
|---|---|
| [AGENTS.md](AGENTS.md) | Zasady projektu, granice operacji na danych i odpowiedzialność agenta prowadzącego. |
| [PLAN-WDROZENIA.md](PLAN-WDROZENIA.md) | Jak przygotować środowisko, zbudować i połączyć aplikację, Dysk, proces na komputerze i podpisane wydanie. |
| [DESIGN-SYSTEM.md](DESIGN-SYSTEM.md) | Wygląd, zachowanie komponentów, dostępność i różnice między E Ink a telefonem. |
| [MAKIETY.html](MAKIETY.html) | Samodzielna makieta w przeglądarce. Zawiera m.in. szczegóły spotkania i nawigację na telefonie. |
| [ODBIOR-E2E.md](ODBIOR-E2E.md) | Kolejność końcowej instalacji, próby, oczekiwane wyniki, dowody, poprawki i ponowny odbiór. |
| [PROMPT-STARTOWY.md](PROMPT-STARTOWY.md) | Gotowa wiadomość uruchamiająca pracę w Codexie, Copilocie lub Hermesie. |

## Jak wygląda cała droga jednego spotkania

Na BOOX-ie użytkownik wybiera **Nagraj**, wraca do pisania w BOOX Notes i może wygasić ekran. Po **Stop** widzi zapis w szufladzie. Nadaje temat albo wybiera **Pomiń**. Aplikacja wysyła M4A do wcześniej wskazanego folderu daty, weryfikuje plik i zwalnia roboczą kopię. Na Windowsie albo Macu użytkownik wybiera to audio i uruchamia **Transkrybuj nagranie**. Lokalny Whisper odkłada TXT z rzeczywistymi czasami przy M4A. Po synchronizacji na telefonie pojawiają się cytaty. Użytkownik może odsłuchać jeden z nich, otworzyć pełny transkrypt lub notatkę PDF. Po pauzie na telefonie może wrócić do tego samego miejsca na tablecie. Działa również odwrotny kierunek, w tym nagrywanie mikrofonem Motoroli.

## Funkcje i ich zachowanie

### F01 · Pierwsze użycie, konto i biblioteka

**Nagraj** jest dostępne po zgodzie na mikrofon, także przed połączeniem konta i bez sieci. W **Ustawieniach → Połącz Dysk Google** wybiera się konto Google i zapisywalny folder. Przy łączeniu pokaż, do czego potrzebne są uprawnienia, zwłaszcza wyszukiwanie plików poza biblioteką. Zapamiętaj konto i identyfikator folderu. Na obu urządzeniach wybór tego samego konta i folderu daje tę samą szufladę. Wycofanie zgody umożliwia ponowne połączenie. Przy zmianie konta oddziel biblioteki i pokaż nagrania czekające na wysyłkę na poprzednie konto. Poczta Gmail nie uczestniczy w nagrywaniu ani w synchronizacji.

### F02 · Nagrywanie mikrofonu do Stop

Start następuje wyłącznie po świadomym dotknięciu **Nagraj**. Rejestruj mikrofon, z czytelnym stanem, czasem początku, licznikiem oraz **Stop** w aplikacji i systemowym powiadomieniu tam, gdzie użytkownik pozwolił je wyświetlić. Użytkownik może przełączyć aplikację, pisać rysikiem, zablokować ekran i wrócić do tej samej sesji. Kolejne dotknięcie startu nie tworzy równoległego nagrania. Dostarcz mono AAC-LC w M4A o jakości wystarczającej dla Whisper. Obsłuż zajęcie mikrofonu, brak miejsca, przerwanie procesu i odzyskanie utrwalonej części z oznaczeniem przerwy. Zadbaj o słyszalność długiego spotkania także podczas uśpienia BOOX-a.

### F03 · Zatrzymanie i temat

Po **Stop** utrwal plik i pokaż go w szufladzie nawet wtedy, gdy użytkownik odłoży urządzenie. Pytanie **„Jaki był temat spotkania?”** ma akcje **Zapisz temat** i **Pomiń**. Zamknięcie pytania jest równoznaczne z odłożeniem edycji. Po Stop z powiadomienia udostępnij **Dodaj temat** i pokaż pytanie przy najbliższym powrocie do aplikacji. Ponowienie Stop ma ten sam wynik. Później można zmienić temat. Puste pole oznacza wyświetlany tytuł **Bez tematu**. Godziny i data pozostają w nazwie pliku.

### F04 · Foldery, nazwy i trwałe powiązania

W wybranej bibliotece utwórz lub odnajdź podfolder lokalnej daty **początku** nagrania. Przykładowa zawartość jednego dnia po wybraniu tematu i nazw zgodnych z audio wygląda tak:

```text
2026-12-04/
  2026-12-04_10-00_10-45 — Plan wyjazdu.m4a
  2026-12-04_10-00_10-45 — Plan wyjazdu.txt
  2026-12-04_10-00_10-45 — Plan wyjazdu.pdf
  2026-12-04_10-00_10-45 — Plan wyjazdu.podsumowanie.md
```

Przed wpisaniem tematu pomiń separator i temat. Po północy użyj daty także przy końcu, np. `2026-12-04_23-50_2026-12-05_00-15`. Pamiętaj strefę i rozróżnij powtórzoną godzinę przy zmianie czasu. Polskie litery mają się zachować, nazwy mają działać w systemach Windows i macOS. Kolizje rozstrzygaj sekundami, a w ostatniej kolejności krótkim wyróżnikiem, nigdy przez nadpisanie. Powiązania, kopie offline i postęp odtwarzania należą do stałego ID spotkania. Zmiana tematu ma aktualizować audio, podsumowanie i tylko te załączniki, którym użytkownik wybrał nazwę dziedziczoną.

### F05 · Trwała wysyłka, weryfikacja i pobranie offline

Od Stop do potwierdzenia zawartości na Dysku trzymaj pełny plik lokalny i umożliwiaj odsłuch. Pokazuj zapis lokalny, kolejkę, wysyłkę, sprawdzanie, **Na Dysku**, **Zachowane offline** i stan błędu z dostępną akcją. Ponawiaj po odzyskaniu sieci lub dostępu, również po restarcie. Przed usunięciem kopii roboczej potwierdź ID, właściwe konto i folder, stan poza koszem, liczbę bajtów i zgodność sumy SHA-256. Gdy serwer nie zwraca sumy, oblicz ją przez ponowny odczyt zawartości. Brak potwierdzenia zachowuje plik. Po weryfikacji usuń robocze audio automatycznie.

**Zachowaj offline** przypina pełny, zweryfikowany plik na wybranym urządzeniu. Przypięcie podczas wysyłki również chroni kopię. **Usuń pobraną kopię** zwalnia tylko miejsce na tym urządzeniu po upewnieniu się, że nagranie jest na Dysku. Chroń aktywny odczyt i decyzję użytkownika przy równoległym pobieraniu lub sprzątaniu. Przy usunięciu pliku na Dysku pokaż brak i umożliw odzyskanie z istniejącej kopii. Użytkownik zachowuje dostęp do spotkania, zapisanej pozycji i wcześniej pobranego tekstu.

### F06 · Odsłuch i wznowienie

Jeden odtwarzacz działa w całej karcie. Ma odtwórz/pauzę, suwak, czas aktualny i całkowity, przeskok o 15 sekund do tyłu i do przodu, wznowienie oraz dostęp offline. Najpierw korzysta ze zweryfikowanej kopii lokalnej, w pozostałych przypadkach strumieniuje z prywatnego Dysku z możliwością przewijania. Gdy nie ma ani sieci, ani pliku audio, pokazuje przyczynę. Podsumowanie i zindeksowany tekst nadal można czytać.

Zapamiętaj także ręczne cofnięcie audio. Zapis lokalny przy pauzie, przewinięciu i opuszczeniu aplikacji przeżywa restart. Po synchronizacji na drugim urządzeniu wznowienie ma się zgadzać z dokładnością do 2 s. Gdy obie pozycje zostały zmienione niezależnie offline, pokaż oba miejsca do wyboru. Zmiana zakładki zachowuje odtwarzanie.

### F07 · Transkrypcja na Windowsie i Macu

Dostarcz jedną akcję użytkownika **Transkrybuj nagranie**, dostępną przez dwa dołączone sposoby uruchomienia, osobno dla Windows i macOS. Agent ustala, jak wykorzystać faktycznie dostępny lokalny Whisper. Komputer budujący APK może być inny niż komputer z Whisper. OBS nie jest wymagany. Użytkownik wskazuje M4A nagrane przez aplikację. Wynik to TXT UTF-8 z tą samą nazwą bazową w tym samym folderze Dysku. W razie błędu nie publikuj częściowego TXT, nie usuwaj wcześniejszego poprawnego wyniku i pokaż co wymaga poprawy. APK nie wykonuje transkrypcji.

Kanoniczny wiersz ma postać `[00:12:34.500] Ustalmy godzinę powrotu.` Czas uzyskaj z segmentu Whisper dla dokładnie tego audio. Obsłuż również tekst bez czasów oraz wiersz z zakresem `[00:12:34.500 --> 00:12:37.200]`. Błędny znacznik, czas poza nagraniem lub zwykły TXT zachowują czytelność i wyszukiwanie. Przeskok ma działać tylko, gdy jest uzasadniony czasem w źródle.

### F08 · Automatyczne łączenie i sugestie

W folderze daty połącz jednoznaczną parę audio–TXT o tej samej pełnej nazwie bazowej. Ignoruj wielkość liter rozszerzenia i różnice kodowania znaków Unicode. Jeśli nazwa jest inna, pokaż powód sugestii, np. zgodne daty i godziny, ten sam folder daty lub wspólne słowa. Dla kilku kandydatów pokaż godzinę i temat każdego oraz **Połącz**, **Pomiń**, **Ostatnie nagrania** i możliwość wybrania starszego. Przy nazwie identycznej dla dwóch plików albo przypisanym już TXT nie zgaduj. Zmiana zawartości wybranej wersji uruchamia ponowną indeksację i odświeża cytaty.

**Ostatnie nagrania** to spotkania według rozpoczęcia. **Ostatnie na Dysku** to ostatnio otwierane przez tego użytkownika pliki, również spoza biblioteki. Pokaż czasy otwarcia. Filtruj po ostatnim rozszerzeniu, niezależnie od wielkości liter. Przy dodawaniu transkryptu pokaż wyłącznie TXT, przy notatce wyłącznie PDF. `.txt.gif`, MP4, GIF, skróty, kosz i natywne dokumenty Google pomiń. Pobieraj następne strony wyników, gdy wcześniejsze zawierają niepasujące pliki. Plik bez historii otwarć jest nadal dostępny przez przeglądanie folderów.

### F09 · Ręczne dołączenie, przeniesienie i nazwa

Z karty spotkania można wskazać właściwy plik z folderu daty lub innego dostępnego folderu Dysku. Przed zatwierdzeniem pokaż źródło, cel i końcową nazwę. Zaproponuj **Taka jak nagranie**, **Własna nazwa** i **Zachowaj obecną**. **Przenieś i połącz** działa na istniejącym pliku z zachowaniem jego ID. W tym samym folderze wystarczy **Połącz**. Przy braku uprawnień lub kolizji pokaż przyczynę przed ogłoszeniem sukcesu. Po utracie sieci potwierdź stan po ID, żeby ponowienie nie stworzyło drugiej kopii. Samo przeglądanie lub pominięcie sugestii nie powoduje żadnego przeniesienia.

### F10 · Odręczna notatka i temat z PDF

Obsłuż wybór PDF z Dysku, przyjęcie PDF przez systemowe **Udostępnij** z BOOX Notes i jego czytelny podgląd w karcie na obu urządzeniach. Oryginalny notatnik pozostaje edytowalny w BOOX Notes. Wykryj również PDF zapisany obok nagrania i TXT bezpośrednio na Dysku. Po ustaleniu spotkania pokaż pytanie **„Użyć nazwy notatki PDF jako tematu spotkania?”**, także dla istniejącego roboczego tytułu. Pokaż obecną i proponowaną nazwę po zdjęciu rozszerzenia oraz prefiksu czasowego. Dostępne akcje to **Użyj nazwy PDF**, **Edytuj temat** i **Pomiń**. Przed zapisem pokaż nazwy zmienianych plików. Pustą albo identyczną sugestię pomiń. Odpowiedź zapamiętaj dla spotkania, ID notatki i proponowanego tematu na obu urządzeniach.

Jeśli kilka spotkań pasuje, najpierw wybiera się nagranie. Jeśli użytkownik ma osobny folder eksportu Notes na Dysku, może go wskazać jako dodatkowe źródło sugestii spośród PDF. Rozpoznanie eksportu dotyczy pliku udostępnionego przez użytkownika. Wersja pierwsza nie zależy od dostępu do prywatnej bazy BOOX Notes ani od odczytu ostatnio otwartej strony.

### F11 · Karta spotkania i podsumowanie bez AI

Kolejność zakładek jest stała — **Podsumowanie**, **Transkrypt**, **Notatka PDF**. Zwykłe otwarcie spotkania pokazuje od razu kilka cytatów. Po przypisaniu TXT na urządzeniu wybierz deterministycznie 3–5 krótkich dosłownych fragmentów, a przy krótkim źródle odpowiednio mniej. Wybór może punktować powtarzające się istotne słowa, pomijać popularne słowa i powtórzenia oraz preferować różne części rozmowy. Przy remisie wybierz wcześniejszy fragment. Pokaż cytaty chronologicznie w oryginalnym brzmieniu. Kliknięcie prawidłowego czasu przenosi do miejsca w audio. Bez znacznika tekst nadal jest widoczny. Nie dopowiadaj decyzji, terminów ani nazwisk.

Brak TXT daje krótki komunikat i akcję **Dodaj transkrypt**. Pusty plik pokazuje **Transkrypt nie zawiera tekstu**. Bez PDF użytkownik widzi **Dodaj PDF**. Każdy materiał działa niezależnie od pozostałych. Jeden plik `<nazwa bazowa nagrania>.podsumowanie.md` zawiera temat, datę, godziny i cytaty z dostępnymi czasami. Utwórz go po uzyskaniu tekstu, także lokalnie bez sieci. Po powrocie sieci zsynchronizuj do folderu dnia. Po zmianie tematu lub przypisanego TXT aktualizuj ten sam dokument. Na obu urządzeniach ma istnieć jeden wspólny plik na spotkanie, powiązany po ID. Modele językowe i usługi generujące podsumowania są poza zakresem tego wydania.

### F12 · Szukanie po treści, temacie i dacie

**Treść** przeszukuje transkrypty, pokazuje oryginalny fragment, temat i dzień. Dotknięcie trafienia prowadzi bezpośrednio do właściwego segmentu w zakładce Transkrypt. **Temat** działa także bez TXT. **Data** pozwala podać pojedynczy dzień lub zakres włącznie, użyć samej daty albo zawęzić nią temat i treść. Filtr da się wyczyścić jednym ruchem. Obsłuż puste wyniki i wyszukiwanie bez polskich znaków, np. „zrodlo” znajduje „źródło”. Wyszukiwanie na posiadanym indeksie działa offline.

### F13 · Jedna szuflada na obu urządzeniach

Odświeżaj przy otwieraniu, na żądanie i okresowo przy dostępnej sieci. Uwzględnij dodanie, zmianę, przeniesienie i usunięcie zewnętrznego pliku. Oba urządzenia ostatecznie widzą ten sam tytuł, powiązania źródłowe, plik podsumowania, odpowiedź dotyczącą nazwy PDF i zsynchronizowany stan odsłuchu. Przypięcie audio pozostaje decyzją lokalną każdego urządzenia. Przy konflikcie dwóch różnych edycji zachowaj obie propozycje i umożliw wybór. Ponowienie operacji po błędzie albo po restarcie ma zbiegać do jednej kopii i użytkownik ma widzieć, co czeka na działanie.

## Urządzenia i środowisko

| Cel | Warunki istotne dla wdrożenia |
|---|---|
| BOOX Note Air5 C | Android 15, kolorowy E Ink 10,3″, 2480 × 1860 w czerni i bieli, 6 GB RAM, 64 GB pamięci, mikrofon i głośniki, rysik. Główny scenariusz to równoczesne używanie Notes, zgaszony ekran i etui. Ustal wersję firmware konkretnego egzemplarza przy odbiorze. |
| Motorola moto g200 5G | Wariant EMEA, Android 11 fabrycznie i udokumentowana aktualizacja do 12, LCD 6,8″ 1080 × 2460, 8 GB RAM, mikrofony i głośnik. Ustal faktyczną wersję Androida przy odbiorze. |
| Komputer wykonawczy i komputer z Whisper | Dowolna kombinacja Windows i macOS, także jedno urządzenie. Przygotuj uruchamianie dla obu systemów. Pełne E2E przeprowadź na rzeczywiście dostępnym komputerze i podaj jego system. Opisz zakres potwierdzony na każdym dostępnym systemie. |

## Co właściciel ma dostać

Jedną podpisaną APK zainstalowaną na obu urządzeniach, pełne źródła z odtwarzalną instrukcją budowy i aktualizacji, narzędzie Whisper z akcjami dla Windows i macOS, krótką polską instrukcję obsługi oraz raport z końcowego odbioru razem z rejestrem usterek i wynikami powtórek. Użytkownik zapewnia fizyczny sprzęt i potwierdza operacje związane ze swoją tożsamością, uprawnieniami lub dostępem. Diagnozowanie usterek i doprowadzenie do działającego wydania należy do budowniczego.

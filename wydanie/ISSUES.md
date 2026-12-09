# Rejestr usterek

| ID | Scenariusz | Wersja | Urządzenie | Kroki odtworzenia | Oczekiwane | Uzyskane | Wpływ | Poprawka | Ponowna próba |
|---|---|---|---|---|---|---|---|---|---|
| ISSUES-001 | A16 / start aplikacji | 1.0.0 (przed wydaniem) | build release | `./gradlew assembleRelease` | Czysty lint wydania | `lintVitalRelease`: `RemoveWorkManagerInitializer` — podwójna inicjalizacja WorkManagera | Ryzyko wyścigu inicjalizacji; ostrzeżenie blokowało wydanie | Usunięto `androidx.work.WorkManagerInitializer` z `InitializationProvider`, inicjalizacja tylko przez `SzufladaApp` | `assembleRelease` — BUILD SUCCESSFUL, lint czysty |
| ISSUES-002 | A08 / F07 transkrypcja | 1.0.0 | Windows 11, faster-whisper 1.2.1 | `py -3 desktop/whisper_transcribe.py "…Plan wyjazdu.m4a"` | TXT z czasami | `RuntimeError: Library cublas64_12.dll is not found` — faster-whisper wykrył GPU, ale komputer nie ma bibliotek CUDA; TXT nie powstał | Transkrypcja nie działała na komputerze bez CUDA; brak utraty danych | Wykrywanie błędu GPU (`cublas/cudnn/cuda`) i automatyczne powtórzenie na CPU `int8`, także przy transkrypcji | Ponowiony przebieg: 8 segmentów, TXT UTF-8 z `[HH:MM:SS.mmm]`, 8,3 s |
| ISSUES-003 | A07 / F06 wznowienie | 1.0.0 | — (przegląd kodu) | Otwarcie karty spotkania z zapisaną pozycją | Odtwarzacz startuje od zapisanej pozycji | `PlaybackController.load()` wołane z UI z pozycją 0 — pozycja z bazy nie była wczytywana przed pierwszym renderem | Wznowienie po restarcie i na drugim urządzeniu nie działałoby | Inicjalizacja odtwarzacza przeniesiona do `MeetingViewModel` (po wczytaniu rekordu), zapis cykliczny bez zleceń sieciowych, sync przy pauzie/wyjściu | Kompilacja i testy 98/98; próba na urządzeniu w kampanii |
| ISSUES-005 | F01 instalacja na BOOX | 1.0.0 | BOOX NoteAir5C, Android 15 | Po `adb install` aplikacja nie startuje: `Activity class does not exist`, w logcat `isEnable:false` | Aplikacja startuje po instalacji | ONYX po cichu wyłącza sideloadowane aplikacje: `dumpsys package` → `enabled=3`, `pm list packages -d` pokazuje pakiet | Bez tego kroku dostawa na BOOX jest pozornie udana, a aplikacji nie da się uruchomić | Po instalacji wykonać `pm enable pl.teczar.szuflada` i zweryfikować `enabled=0` oraz `pidof` | Naprawione i potwierdzone na urządzeniu |
| ISSUES-006 | F03/F10 pytanie o temat | 1.0.0 | BOOX NoteAir5C, Android 15 | Po drugim nagraniu z rzędu okno tematu pokazało nazwę pliku pierwszego spotkania i otworzyło jego kartę | Pytanie dotyczy zawsze świeżo zakończonego nagrania | `pollLatestMeetingAfterStop()` brał pierwszy niepusty `meetingDao().latest()`; przy istniejącym rekordzie zwracał stare spotkanie, zanim nowe trafiło do bazy | Temat i podsumowanie trafiałyby do niewłaściwego spotkania, pliki bez zmian | Oczekiwanie na `RecordingRepository.lastCompletedMeetingId` różne od wartości sprzed Stop, limit 12 s | Naprawione, zbudowane 1.0.1, potwierdzone na BOOX: dialog `11-02_11-02`, karta `11:02 · 00:15` |
| ISSUES-007 | F06 logowanie Google | 1.0.2-1.0.6 | BOOX NoteAir5C, Brave i Chromium | Po zgodzie aplikacja nie dostawala kodu; gdy dochodzil, ginal zapis zadania | Zgoda konczy sie podlaczeniem konta | Filtr intentu wymagal sciezki /oauth2redirect, a przegladarki normalizuja adres; dodatkowo onActivityResult z RESULT_CANCELED kasowal state/verifier 7 ms przed przekierowaniem | Logowanie niemozliwe na obu urzadzeniach | Filtr zwezony do schematu; karencja 60 s przed kasowaniem zapisu | Naprawione, potwierdzone: wymiana kodu ok, refresh=true |
| ISSUES-008 | F11 ekran ustawien | 1.0.0-1.0.7 | BOOX NoteAir5C | Po udanym logowaniu ekran dalej pokazywal lacz konto | Konto widoczne jako polaczone | refreshLater() odswiezal stan tylko raz, 1,5 s po kliknieciu, gdy uzytkownik byl jeszcze w przegladarce | Uzytkownik mogl nie wiedziec, ze konto jest polaczone | Widok zbiera drive.authState na biezaco | Naprawione w 1.0.8, potwierdzone na BOOX: p.teczar@gmail.com, Polaczono |
| ISSUES-009 | F07/F13 foldery dnia | 1.0.x-1.1.1 | BOOX + Motorola | W folderze biblioteki pojawialy sie dwa foldery z ta sama data, pliki trafialy do roznych | Jeden folder dnia na date | Dwie rownolegle wysylki (audio i TXT) sprawdzaly folder dnia jednoczesnie, obie go nie widzialy i kazda tworzyla wlasny; Drive pozwala na dwie foldery o identycznej nazwie | Uzytkownik nie wiedzial, gdzie wgrac TXT; czesc plikow byla niewidoczna dla drugiego urzadzenia | Serializacja tworzenia (Mutex) + po utworzeniu wybor najstarszego i kosz dla pustego duplikatu; scalanie istniejacych duplikatow; przepiecie dayFolderId; fallback gdy zapisany folder jest w koszu | Naprawione w 1.1.3, sprawdzone na Drive uzytkownika (zostal jeden folder) |

## ISSUES-010 — nagranie może zniknąć po Stop (1.2.2)

**Objaw:** po zatrzymaniu nagrania zdarza się, że spotkania nie ma w bibliotece.

**Przyczyna (dwa tory):**
1. `handleStop()` przy `RecordingRuntime.phase == IDLE` tylko gasił usługę, a dziennik sesji
   zostawał na dysku. Domknięcie następowało wyłącznie w `Application.onCreate`, czyli przy
   zimnym starcie — do tego czasu nagranie „nie istniało".
2. `RecordingRepository.stop()` wołał `startService` w `runCatching` i połykał wyjątek, więc Stop
   mógł nie dotrzeć do usługi bez żadnego sygnału dla użytkownika.

**Poprawka:** finalizacja dziennika także przy fazie IDLE; sweep sierot po starcie mikrofonu;
fallback `startForegroundService` + komunikat w UI; dziennik `files/diag/rec.log`; audyt
`recover.orphanAudio` (plik M4A bez wpisu w bazie).

**Status:** poprawka zbudowana w 1.2.2, **do potwierdzenia na urządzeniach** — scenariusze w
`docs/TEST-STOP-NAGRANIA.md`.

## ISSUES-011 — wygasły token Google pokazuje się jako „Ponów wysyłkę" (1.2.3)

**Objaw:** po kilku dniach wysyłka przestaje działać, karta spotkania pokazuje „Ponów wysyłkę",
bez informacji, że to wygasła zgoda Google.

**Dowód:** `diag/oauth.log` na BOOX: `token: http=400 error=invalid_grant opis=Token has been expired or revoked.`
Przyczyna: consent screen w trybie **Testing** — refresh token żyje 7 dni.

**Skutek:** plik zostaje lokalnie, nic nie ginie, ale użytkownik nie wie, co zrobić.

**Do zrobienia:** gdy `invalid_grant` — pokazać „Sesja Google wygasła. Połącz Dysk ponownie",
wyłączyć „Ponów wysyłkę" do czasu ponownego połączenia. Docelowo: publikacja aplikacji
(Google Auth Platform → Audience → Publish app), wtedy token nie wygasa co tydzień.

**Status:** 1.3.2 — karta pokazuje „Sesja Google wygasła. Połącz Dysk ponownie w Ustawieniach."
zamiast „Ponów wysyłkę" (potwierdzone na Motoroli). Wymaga jeszcze ponownego połączenia konta,
żeby sprawdzić całą ścieżkę wysyłki.

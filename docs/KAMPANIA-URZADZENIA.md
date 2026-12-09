# Kampania końcowa na urządzeniach — runbook

Dokument wykonawczy na sesję z fizycznym sprzętem. Wymagania: `ODBIOR-E2E.md`,
`PRZYPADKI-TESTOWE.md`. Wszystkie komendy zakładają `adb` z
`C:\Users\JobSearch\AppData\Local\Android\Sdk\platform-tools`.

## 0. Przygotowanie (5 min)

```bash
ADB="/c/Users/JobSearch/AppData/Local/Android/Sdk/platform-tools/adb.exe"
"$ADB" kill-server; "$ADB" start-server
"$ADB" devices -l
```

Oczekiwane: dwa wiersze `device` (BOOX i motorola). Jeśli `unauthorized` —
potwierdź „Zezwól na debugowanie USB” na ekranie urządzenia.

```bash
BOOX=<serial BOOX>
MOTO=<serial moto>
```

## 1. Instalacja tej samej APK (bez utraty danych)

```bash
APK="C:/Users/JobSearch/szuflada-e2e/repo/wydanie/Szuflada-spotkan.apk"
sha256sum "$APK"   # musi zgadzać się z WYNIK-ODBIORU.md
"$ADB" -s $BOOX install -r "$APK"
"$ADB" -s $MOTO install -r "$APK"
```

Na BOOX-ie ONYX wyłącza świeżo zainstalowane sideloadowane aplikacje — bez tego kroku
`am start` kończy się błędem „Activity class does not exist":

```bash
"$ADB" -s $BOOX shell pm enable pl.teczar.szuflada
"$ADB" -s $BOOX shell dumpsys package pl.teczar.szuflada | grep -E "enabled=|stopped="
"$ADB" -s $BOOX shell cmd deviceidle whitelist +pl.teczar.szuflada
```

Weryfikacja na obu:

```bash
for d in $BOOX $MOTO; do
  "$ADB" -s $d shell dumpsys package pl.teczar.szuflada | grep -E "versionName|versionCode"
  "$ADB" -s $d shell getprop ro.product.model
  "$ADB" -s $d shell getprop ro.build.version.release
done
```

Konflikt podpisu (`INSTALL_FAILED_UPDATE_INCOMPATIBLE`) = stop, odzyskać właściwy
klucz; **nie** odinstalowywać aplikacji.

## 2. Pierwsze uruchomienie i zgody

```bash
"$ADB" -s $BOOX shell am start -n pl.teczar.szuflada/.MainActivity
"$ADB" -s $BOOX logcat -c
"$ADB" -s $BOOX logcat -d | grep -iE "FATAL|AndroidRuntime" | head
```

Na urządzeniu: zgoda na mikrofon, powiadomienia, potem
**Ustawienia → Połącz Dysk Google** (zgoda Google w przeglądarce), wybór folderu
biblioteki testowej. To samo na telefonie — **ten sam folder**.

Weryfikacja, że biblioteka jest wspólna: w obu `logcat`/UI widoczna ta sama nazwa
folderu; spotkanie nagrane na jednym pojawia się po odświeżeniu na drugim.

## 3. Przebieg główny (30–40 min)

1. BOOX: **Nagraj** → przejdź do BOOX Notes, napisz kilka słów rysikiem, zgaś ekran,
   odczekaj ~2 min, wróć → **Stop**.
2. Nadaj temat, np. `Plan wyjazdu`. Zapisz lokalnie sumę i rozmiar M4A:
   ```bash
   "$ADB" -s $BOOX shell run-as pl.teczar.szuflada ls -l files/spots
   ```
3. Poczekaj na „Na Dysku”. Na Dysku porównaj rozmiar i SHA-256 z lokalnym.
4. Komputer: prawy przycisk na M4A → **Transkrybuj nagranie**. Sprawdź TXT
   (`[HH:MM:SS.mmm]`, UTF-8 bez BOM) i sumę.
5. Telefon: odśwież szufladę → otwórz spotkanie → cytaty, odsłuch cytatu,
   wyszukiwanie „zrodlo”/„pociąg”, cały transkrypt, PDF.
6. Wstrzymaj odtwarzanie na telefonie, odśwież BOOX-a, wznów — różnica ≤ 2 s.
7. Krótkie nagranie w drugą stronę (telefon → BOOX), **Pomiń** temat.

## 4. Próby brzegowe (osobno od sesji ciągłej)

- 90 min równolegle na obu, odłączone od USB; wypowiedzi kontrolne na początku,
  w środku i na końcu.
- Odmowa mikrofonu → komunikat i powrót do ustawień.
- Stop z powiadomienia, powtórzony Stop, zamknięcie pytania o temat.
- Restart aplikacji w trakcie wysyłki → jedno wysłanie, jedno ID.
- Tryb samolotowy → odsłuch lokalny, kolejka czeka.
- Usunięcie pliku na Dysku → stan „brak”, odzyskanie z kopii.

## 5. Dowody do raportu

Dla każdego ID z `PRZYPADKI-TESTOWE.md`: wersja, model, system, znacznik czasu,
wynik, obserwacja, dowód. Sumy i rozmiary porównuj liczbowo, nie opisowo.

```bash
"$ADB" -s $BOOX shell dumpsys package pl.teczar.szuflada | grep versionName
"$ADB" -s $MOTO shell getprop ro.build.version.release
```

## 6. Po poprawce

Każda zmiana kodu = nowy `versionCode`, nowa podpisana APK, `install -r` na **obu**
urządzeniach, powtórka dotkniętego scenariusza i przebiegu głównego.

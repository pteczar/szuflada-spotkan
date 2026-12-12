# Praca nad kodem

## Środowisko

Windows, Android Studio z JDK 21 (`C:\Program Files\Android\Android Studio\jbr`), Android SDK 36,
Gradle wrapper z repo. `minSdk 30`, `targetSdk 35`, `compileSdk 36`. Kotlin 2.1.0, AGP 8.10.1.

```bash
export JAVA_HOME="/c/Program Files/Android/Android Studio/jbr"
export PATH="$JAVA_HOME/bin:$PATH"
```

## Build i testy

```bash
./gradlew :app:testReleaseUnitTest        # testy jednostkowe
./gradlew :app:assembleRelease            # podpisany APK
```

Testy nie wymagają urządzenia. Reguły, które mają sens bez Androida (nazwy plików, duplikaty,
seek, synchronizacja), siedzą w `app/src/test/` i tam trzeba dopisywać nowe przypadki.

## Instalacja na urządzeniach

```bash
adb devices
adb -s ZY22FD4CSR install -r app/build/outputs/apk/release/app-release.apk   # Motorola
adb -s e5775c75 install -r app/build/outputs/apk/release/app-release.apk     # BOOX
```

Testujemy na obu. Motorola to telefon 1080×2460, BOOX to e-ink 1860×2480 z Androidem 11 i nakładką
4.2.1, która ignoruje jasne ikony paska statusu — dlatego aplikacja chodzi tam pełnoekranowo.

## Podpisywanie

Keystore i `keystore.properties` leżą **poza** repo i są wpisane w `.gitignore`. Klient OAuth
Androida jest związany z odciskiem klucza, więc wydanie z innym podpisem nie dostanie się do Dysku.
Odcisk: `25:D4:A2:71:BE:08:53:3C:97:27:34:ED:35:39:87:35:9D:94:A6:8D`.

## Wersjonowanie

`versionCode` rośnie o jeden przy każdym wydaniu, `versionName` w stylu `1.9.7`. Podbicie wersji
w `app/build.gradle.kts` to jedyna zmiana w tym pliku, na jaką nie trzeba osobnej zgody.

## Interfejs i e-ink

BOOX wyświetla 16 kolorów, więc kolor musi nieść informację razem z kształtem i opisem. Paleta
trzyma się kilku nasyconych barw, kontrast tekstu minimum 4,5:1. Tryb ciemny działa przez
dynamiczne gettery `SzufladaColors`, nie przez `Color.White` w komponencie.

Ikony są własne (`res/drawable/ic_*`). Z Material zostały cztery: `DateRange`, `Refresh`,
`PlayArrow`, `ArrowBack`. Wymiana to zadanie z boardu.

## Czego nie robimy bez zgody

Nie ruszamy architektury ani `build.gradle.kts` poza wersją. Nie dodajemy bibliotek ikon.
Nie wołamy modeli AI z aplikacji. Nie wysyłamy telemetrii. Nie wrzucamy do repo keystore'ów,
tokenów ani zbudowanych APK.

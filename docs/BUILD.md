# Budowa i podpisywanie

## Wymagania

- JDK 17 lub 21 (build testowany na JDK 21 z Android Studio).
- Android SDK: `platforms;android-36`, `build-tools;36.1.0` (lub 35.0.0).
- Gradle 8.14.3 przez wrapper w repo (nie trzeba instalować Gradle).
- Zmienne: `JAVA_HOME`, `ANDROID_HOME` albo `local.properties` z `sdk.dir`.

## Konfiguracja poza repozytorium

Dwa pliki w katalogu głównym repo, oba w `.gitignore`:

`keystore.properties`
```
storeFile=../keys/szuflada-release.jks
storePassword=…
keyAlias=szuflada
keyPassword=…
```

`oauth.properties`
```
clientId=1234567890-xxxxxxxx.apps.googleusercontent.com
redirectScheme=com.googleusercontent.apps.1234567890-xxxxxxxx
```

Bez `oauth.properties` APK buduje się, ale ekran Dysku pokaże brak konfiguracji.
Bez `keystore.properties` powstanie niepodpisany wariant `release`.

## Budowa

Windows (git-bash lub cmd):
```
./gradlew.bat assembleRelease
```
macOS/Linux:
```
./gradlew assembleRelease
```

Wynik: `app/build/outputs/apk/release/app-release.apk` (podpisany, gdy klucz jest
skonfigurowany).

## Weryfikacja podpisu i suma

```
apksigner verify --print-certs app/build/outputs/apk/release/app-release.apk
sha256sum app/build/outputs/apk/release/app-release.apk
```

Odcisk certyfikatu wydania (SHA-256):
`DA:56:B0:E2:CC:80:4B:7C:D8:E5:8B:D6:9A:CB:6B:97:DD:0F:67:6E:F0:0D:34:DD:18:F1:3E:F9:CE:62:75:A8`

## Aktualizacja tym samym kluczem

```
adb -s <SERIAL> install -r wydanie/Szuflada-spotkan.apk
```

`-r` zachowuje dane aplikacji. Nie odinstalowuj aplikacji i nie czyść jej pamięci —
to usuwa lokalne nagrania, kopie offline i kolejkę.

## Wersjonowanie

`versionCode` rośnie przy każdym wydaniu; `versionName` opisuje wydanie.
Migracje Room muszą być dodane przed podniesieniem `versionCode`.

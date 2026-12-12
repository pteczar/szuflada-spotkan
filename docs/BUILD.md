# Building and signing

## Requirements

- JDK 17 or 21 (the build is tested on JDK 21 with Android Studio).
- Android SDK: `platforms;android-36`, `build-tools;36.1.0` (or 35.0.0).
- Gradle 8.14.3 via the wrapper in the repo (no need to install Gradle).
- Variables: `JAVA_HOME`, `ANDROID_HOME` or `local.properties` with `sdk.dir`.

## Configuration outside the repository

Two files in the repo root, both in `.gitignore`:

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

Without `oauth.properties` the APK still builds, but the Drive screen will show a missing configuration.
Without `keystore.properties` an unsigned `release` variant is produced.

## Build

Windows (git-bash or cmd):
```
./gradlew.bat assembleRelease
```
macOS/Linux:
```
./gradlew assembleRelease
```

Output: `app/build/outputs/apk/release/app-release.apk` (signed when the key is
configured).

## Signature and checksum verification

```
apksigner verify --print-certs app/build/outputs/apk/release/app-release.apk
sha256sum app/build/outputs/apk/release/app-release.apk
```

Release certificate fingerprint (SHA-256):
`DA:56:B0:E2:CC:80:4B:7C:D8:E5:8B:D6:9A:CB:6B:97:DD:0F:67:6E:F0:0D:34:DD:18:F1:3E:F9:CE:62:75:A8`

## Update with the same key

```
adb -s <SERIAL> install -r release/Szuflada-spotkan.apk
```

`-r` preserves the app data. Do not uninstall the app and do not clear its storage —
that deletes local recordings, offline copies and the queue.

## Versioning

`versionCode` increments with every release; `versionName` describes the release.
Room migrations must be added before raising `versionCode`.

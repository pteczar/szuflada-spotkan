# Working on the code

## Environment

Windows, Android Studio with JDK 21 (`C:\Program Files\Android\Android Studio\jbr`), Android SDK 36, the Gradle wrapper from the repo. `minSdk 30`, `targetSdk 35`, `compileSdk 36`. Kotlin 2.1.0, AGP 8.10.1.

```bash
export JAVA_HOME="/c/Program Files/Android/Android Studio/jbr"
export PATH="$JAVA_HOME/bin:$PATH"
```

## Build and tests

```bash
./gradlew :app:testReleaseUnitTest        # testy jednostkowe
./gradlew :app:assembleRelease            # podpisany APK
```

Tests do not require a device. The rules that make sense without Android (file names, duplicates, seek, synchronisation) live in `app/src/test/` and that is where new cases have to be added.

## Installation on devices

```bash
adb devices
adb -s ZY22FD4CSR install -r app/build/outputs/apk/release/app-release.apk   # Motorola
adb -s e5775c75 install -r app/build/outputs/apk/release/app-release.apk     # BOOX
```

We test on both. The Motorola is a 1080×2460 phone, the BOOX is a 1860×2480 e-ink device with Android 11 and a 4.2.1 overlay that ignores light status-bar icons — that is why the application runs full-screen there.

## Signing

The keystore and `keystore.properties` live **outside** the repo and are listed in `.gitignore`. The Android OAuth client is bound to the key fingerprint, so a release with a different signature will not get into Drive. Fingerprint: `25:D4:A2:71:BE:08:53:3C:97:27:34:ED:35:39:87:35:9D:94:A6:8D`.

## Versioning

`versionCode` grows by one with every release, `versionName` in the style `1.9.7`. Bumping the version in `app/build.gradle.kts` is the only change in that file that does not require separate consent.

## Interface and e-ink

BOOX displays 16 colours, so colour must carry information together with shape and description. The palette sticks to a few saturated hues, text contrast minimum 4.5:1. Dark mode works through dynamic `SzufladaColors` getters, not through `Color.White` in a component.

The icons are our own (`res/drawable/ic_*`). Four remain from Material: `DateRange`, `Refresh`, `PlayArrow`, `ArrowBack`. Replacing them is a task from the board.

## What we don't do without consent

We don't touch the architecture or `build.gradle.kts` beyond the version. We don't add icon libraries. We don't call AI models from the application. We don't send telemetry. We don't put keystores, tokens or built APKs into the repo.

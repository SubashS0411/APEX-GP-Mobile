# Apex GP Mobile

Native Android Kotlin + Jetpack Compose open-wheel circuit racing game featuring 6 procedural circuits, a 4-car grid, 120 Hz Pacejka rigid-body vehicle physics, dynamic weather & Doppler radar, 2.5 s pit stops, multi-season career mode (Room + DataStore), TV replay, Photo Mode, and procedural `AudioTrack` sound.

## Local Setup

### Prerequisites
- JDK 17+ (note: Robolectric unit tests are pinned to SDK `35` in `app/src/test/resources/robolectric.properties` so tests pass on both JDK 17 and JDK 21)
- Android SDK with `platforms/android-37.0` and `build-tools/37.0.0` (`ANDROID_HOME` or `local.properties`)

### Generate Local `debug.keystore` (Required for Fresh Clones)
`app/build.gradle.kts` references `${rootDir}/debug.keystore` (gitignored) for the `debugConfig` signing configuration used by AI Studio. On a fresh clone, generate it once before running `assembleDebug`:

**Windows (PowerShell):**
```powershell
keytool -genkeypair -keystore debug.keystore -storepass android -alias androiddebugkey -keypass android -keyalg RSA -keysize 2048 -validity 10000 -dname "CN=Android Debug,O=Android,C=US"
```

**macOS / Linux:**
```bash
keytool -genkeypair -keystore debug.keystore -storepass android -alias androiddebugkey -keypass android -keyalg RSA -keysize 2048 -validity 10000 -dname "CN=Android Debug,O=Android,C=US"
```

> Release builds read `KEYSTORE_PATH` (defaulting to `${rootDir}/my-upload-key.jks`), `STORE_PASSWORD`, and `KEY_PASSWORD` from the environment.

## Build, Test & Lint

**Windows:**
```powershell
.\gradlew.bat :app:compileDebugKotlin :app:testDebugUnitTest :app:assembleDebug :app:lintDebug
```

**macOS / Linux:**
```bash
./gradlew :app:compileDebugKotlin :app:testDebugUnitTest :app:assembleDebug :app:lintDebug
```

## Regenerating Car Visual Docs

By default, `CarVisualReportTest` writes SVGs and metrics under `build/reports/car-views/` so routine test runs do not modify tracked files. To update `docs/car-views/` intentionally:

```bash
./gradlew :app:testDebugUnitTest --tests "com.example.CarVisualReportTest" -Dcar.updateDocs=true
```

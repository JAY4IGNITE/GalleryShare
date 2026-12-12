# Android Application Setup & Build Guide

The native Android client resides in `android/` (package ID `com.galleryshare.app`, minimum SDK 26 / Android 8.0, compile/target SDK 35 / Android 15 compatibility).

## Tech Stack

- Kotlin + Jetpack Compose + Material 3
- ViewModel + StateFlow (`MainViewModel`)
- `NsdManager` (`_gallerysync._tcp.`) + `WifiP2pManager` (Wi-Fi Direct peer check)
- `GSYNC1` AES-256-GCM TCP client & HTTP chunked client (`ChunkTransferEngine` + `HttpSyncClient`)
- `TransferForegroundService` (`foregroundServiceType="dataSync"` for Android 14+/15+ long-running transfers)
- Storage Access Framework file picker & Share Sheet (`ACTION_SEND`, `ACTION_SEND_MULTIPLE`)

## Building from Command Line (Windows)

```powershell
$env:JAVA_HOME = "C:\Program Files\Android\Android Studio\jbr"
Push-Location android
gradle testDebugUnitTest assembleDebug --no-daemon
Pop-Location
```

Or with the cached Gradle binary installed by Android Studio:

```powershell
$env:JAVA_HOME = "C:\Program Files\Android\Android Studio\jbr"
Push-Location android
& "C:\Users\ramuv\.gradle\wrapper\dists\gradle-9.7.1-bin\1w1c7tv4s851m17nbqdsro2tv\gradle-9.7.1\bin\gradle.bat" testDebugUnitTest assembleDebug --no-daemon
Pop-Location
```

Outputs:
- Debug APK: `android/app/build/outputs/apk/debug/app-debug.apk`
- JVM Unit Test Report: `android/app/build/test-results/testDebugUnitTest/`

## Installing via ADB

```powershell
adb install -r android\app\build\outputs\apk\debug\app-debug.apk
```

## Release Signing

1. Generate a keystore outside the repository (`keytool -genkey -v -keystore gallery-release.jks ...`). Never commit `.jks` keystores or signing passwords into Git.
2. Provide `signingConfigs` in `android/app/build.gradle.kts` reading properties from environment variables or a local git-ignored `keystore.properties`.
3. Build via `gradle assembleRelease --no-daemon`.

## Android OS Restrictions & Permissions

- **Runtime permissions**: Requests `POST_NOTIFICATIONS` on Android 13+ (API 33+) and `NEARBY_WIFI_DEVICES` / Wi-Fi discovery permissions only as required by OS level.
- **No broad MANAGE_EXTERNAL_STORAGE**: Uses the Android System Document Picker (`ActivityResultContracts.OpenMultipleDocuments`) and `ACTION_SEND` Share Sheet for reading originals, and `MediaStore.Downloads` (`Environment.DIRECTORY_DOWNLOADS/GallerySync`) for saving received files on Android 10+.
- **Wi-Fi Direct vs Hotspot**: Some Android devices cannot act simultaneously as a Wi-Fi Direct group owner with certain Windows Wi-Fi adapters. If direct P2P group connection fails, connect via Hotspot (`192.168.137.x` or Android portable hotspot) — all transfer and mDNS features work identically without internet.

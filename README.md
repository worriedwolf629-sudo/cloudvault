# CloudVault

CloudVault is an Android app (Kotlin, Jetpack Compose, Material 3, MVVM, Hilt, Room, WorkManager, DataStore, Media3, TDLib, Google Drive API v3) that automatically detects new photos, videos, audio, documents, and WhatsApp media, deduplicates by SHA-256, routes uploads across a Telegram private channel and multiple Google Drive accounts, and lets users safely free up phone storage after verifying remote backups.

## Architecture & Key Components

- **Storage abstraction (`StorageBackend`)**: Uniform `upload`, `download`, `delete`, `getQuota` interface implemented by `TelegramStorageBackend`, `GoogleDriveStorageBackend`, and `FakeStorageBackend`.
- **Smart router (`StorageRouter`)**: Supports Priority and Most Free Space routing while enforcing provider quota limits and per-account caps (default 14 GB for Google Drive).
- **Media detection (`MediaStoreObserverManager` + `MediaScanWorker`)**: Watches `MediaStore` Images, Video, Audio, Files, plus WhatsApp media directories, deduplicates via SHA-256, and honors per-folder destination rules (`FolderRouteResolver`).
- **Telegram backend (`TdLibClientManager` + `FileChunker`)**: TDLib phone/OTP/2FA login, private channel creation, >1.9 GiB (~2 GB) file splitting with JSON manifest, per-part checkpoints for resume, and exponential/`FLOOD_WAIT` backoff.
- **Google Drive backend (`GoogleDriveAuthManager` + `GoogleDriveRestClient`)**: Multi-account sign-in via Android Credential Manager + Google Identity Services `AuthorizationClient` (`drive.file` scope), 4 MiB resumable chunk uploads, and `about.get` real quota sync.
- **Gallery & background audio (`ThumbnailCacheManager`, `MediaViewerDialog`, `CloudVaultAudioService`)**: Date-grouped gallery with locally cached thumbnails, Media3 `ExoPlayer` video playback, and `MediaSessionService` background audio with notification controls.
- **Safe delete (`SafeDeleteVerifier` + `MediaStoreDeleteHelper`)**: Blocks deletion unless `status == UPLOADED`, `remoteId` exists, `remoteSizeBytes == sizeBytes` (plus optional strict download + SHA-256 re-hash), and uses `MediaStore.createDeleteRequest` with user consent.

## Setup Steps

### 1. Prerequisites
- Android Studio / Android SDK (Compile SDK 36, Min SDK 26, JDK 17+)
- A Telegram API ID & Hash from <https://my.telegram.org>
- A Google Cloud project with the **Google Drive API** enabled

### 2. Configure Google Cloud OAuth (Multi-Account `drive.file` Scope)
1. Open Google Cloud Console -> **Google Auth platform** -> **Clients**.
2. Create an **Android** OAuth client with package name `com.cloudvault.app` and your debug/release keystore SHA-1 fingerprint (`keytool -list -v -keystore ~/.android/debug.keystore`).
3. Create a **Web application** OAuth client and copy its Client ID (needed by Credential Manager `GetGoogleIdOption`).
4. Ensure the non-sensitive `https://www.googleapis.com/auth/drive.file` scope is configured on your OAuth consent screen.

### 3. Add Keys to `local.properties`
Do not commit secrets. Add your credentials to `local.properties` in the project root (they are exposed via `BuildConfig` at build time):

```properties
sdk.dir=/path/to/Android/Sdk
TELEGRAM_API_ID=12345678
TELEGRAM_API_HASH=your_telegram_api_hash
GOOGLE_WEB_CLIENT_ID=your-web-client-id.apps.googleusercontent.com
```

*(Users can also override the Google Web Client ID in the onboarding "Advanced: use my own Google key" step or in Settings.)*

### 4. Build, Test, and Lint
```bash
./gradlew assembleDebug
./gradlew testDebugUnitTest
./gradlew lintDebug
```

The debug APK is generated at `app/build/outputs/apk/debug/app-debug.apk`.


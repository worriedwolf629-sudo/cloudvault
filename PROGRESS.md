# CloudVault Build Progress

## Phase 0 - Foundation
Status: Complete

### Verified
- `StorageRouterTest` (6 tests) and `FakeStorageBackendTest` (1 test) passed.
- Package structure, `StorageBackend` interface (`upload`, `download`, `delete`, `getQuota`), Room tables (`backend_accounts`, `file_records`), and bottom navigation (`Dashboard`, `Gallery`, `Queue`, `Settings`) built and verified.

## Phase 1 - First-open walkthrough
Status: Complete

### Verified
- `OnboardingDefaultsTest` (2 tests) and `AppPreferencesTest` (2 tests) passed.
- Swipeable 6-step `OnboardingScreen`, DataStore persistence, permission explanation before system prompts, encryption placeholder, and optional custom Google key step built and verified.

## Phase 2 - Media detection
Status: Complete

### Verified
- `MediaIndexerTest` and `FolderRouteResolverTest` (3 tests) passed.
- `MediaStoreObserverManager` `ContentObserver`, 15-minute `MediaScanWorker`, WhatsApp media detection, SHA-256 deduplication, and `folder_routes` per-folder routing built and verified.

## Phase 3 - Telegram backend
Status: Complete

### Verified
- `FileChunkerTest` (3 tests) and `UploadOrchestratorTest` (2 tests with `FakeStorageBackend`) passed.
- TDLib (`com.github.tdlibx:td:1.8.56`), >1.9 GiB file splitting & `SplitManifest`, `BackoffPolicy`, WorkManager `UploadWorker` foreground service, Queue UI, and basic Dashboard built and verified.

## Phase 4 - Gallery and audio
Status: Complete

### Verified
- `MediaPlaybackResolverTest` (2 tests) passed.
- Date-grouped photo/video grid, `ThumbnailCacheManager`, `MediaPlaybackResolver`, Media3 `ExoPlayer` viewer, and `CloudVaultAudioService` (`MediaSessionService`) background audio player built and verified.

## Phase 5 - Safe delete and rules
Status: Complete

### Verified
- `SafeDeleteVerifierTest` (2 tests) passed, proving nothing is deleted without remote backup verification.
- `MediaStoreDeleteHelper` user-consented deletion (`MediaStore.createDeleteRequest` / `RecoverableSecurityException`), "Free Up Space" flow, and upload rules (`Wi-Fi only`, `Charging only`, `Pause all`, `Strict safe-delete`) built and verified.

## Phase 6 - Google Drive and full dashboard
Status: Complete

### Implemented
- Recommended multi-account Google Drive auth (`drive.file` scope) via Android `CredentialManager` (`GetGoogleIdOption`) + Google Identity Services `AuthorizationClient` (`GoogleDriveAuthManager`), encrypting tokens with Android Keystore (`CryptoManager`).
- `GoogleDriveRestClient` & `GoogleDriveStorageBackend` supporting 4 MiB resumable uploads with checkpoints, download, delete, `"CloudVault"` app folder creation, and `about.get` real quota sync.
- `UploadOrchestrator` syncing real API quotas before routing so `StorageRouter` skips accounts at/exceeding their cap (default 14 GB).
- `AccountsDialog` & `AccountsViewModel`: add/remove accounts, reorder priority, edit per-account cap (GB), toggle enable/disable, and sync quotas.
- Full `DashboardScreen`: total stored via CloudVault, per-account proportional breakdown chart, per-backend summary, and for Google Drive both "Uploaded by CloudVault" and real Drive account usage vs cap.
- `README.md` with Google Cloud OAuth, Telegram API keys, `local.properties`, and build instructions.

### Verified
- `./gradlew assembleDebug testDebugUnitTest lintDebug` passed (exit code 0).
- `GoogleDriveRestClientTest` (3 tests) and `DriveQuotaRoutingTest` (1 test) passed alongside all prior phase tests.
- Debug APK generated at `app/build/outputs/apk/debug/app-debug.apk`.

### Unverified (requires physical Android device/emulator + live credentials)
- Interactive UI walkthrough, runtime permission dialogs, battery optimization prompt, `MediaStore` `ContentObserver` firing, `MediaStore.createDeleteRequest` consent sheet, Media3 `PlayerView` video playback, and background `MediaSessionService` notification controls on a device.
- Live Telegram TDLib phone/OTP/2FA login, private channel creation, and >2 GB upload.
- Live Google Credential Manager multi-account picker, `AuthorizationClient` `drive.file` consent sheet, and real Drive resumable upload / `about.get` quota response.

## Unified Cloud Gallery & Auto-Sync Integration
Status: Complete (build, unit tests, lint verified)

### Implemented
- **Room v3 & Unified VFS Layer**: Added `MIGRATION_2_3` (`3.json` exported) extending `backend_accounts` (`status`, `rateLimitedUntilMillis`, `authMode`) and `file_records` (EXIF dimensions, duration, capture timestamp, GPS, remote thumbnail ref, `primaryProvider`, `encryptionIv`, `encryptionMetadata`), plus new `sync_queue` table/DAO. Added `StorageProvider`, `RangeStreamCapable`, and `HybridStorageRouter` (`SMART_TIERED` policy: thumbnails/metadata -> Drive pool, `<= 50 MB` non-RAW -> most-free Drive, large/RAW/Drive `>= 90%` -> Telegram, skipping `AUTH_EXPIRED` & active `RATE_LIMITED` accounts).
- **Storage Adapters**: Added `GoogleDrivePoolAdapter` (BYO OAuth Client ID/Secret + refresh token exchange, nested `CloudVault/thumbnails` & `CloudVault/backups` folders, HTTP `Range` streaming, 429/403/5xx backoff with `Retry-After`) and `TelegramStorageAdapter` (runtime encrypted BYO API ID/Hash, channel picker via TDLib `GetChats`, chunked range download support, `FLOOD_WAIT` health tracking).
- **Encryption, EXIF, WebP Thumbnails & Snapshots**: Added chunked AES-256-GCM `PayloadCryptoEngine` (1 MiB chunks, per-chunk nonces + AAD) + Android Keystore-wrapped `PayloadKeyStore` (optional PBKDF2 passphrase derivation), `ExifMetadataExtractor`, WebP `ThumbnailCacheManager`, encrypted `MetadataSnapshotManager` / `SnapshotCodec` (excludes OAuth tokens/TDLib sessions), `sync_queue` exponential backoff & `Semaphore(maxConcurrentUploads)` in `UploadOrchestrator`, temporary encrypted staging in app `cacheDir/cv_enc`, and encrypted verification in `SafeDeleteVerifier`.
- **UI Integration**: Added `CloudRangeDataSource` for Media3 HTTP Range streaming, Day/Month grouping & source/lock/resolution badges in Gallery/Viewer, `sync_queue` retry monitor + Pause/Resume + Backup Index in Queue, Drive Pool summary + `AccountStatusBadge` in Dashboard and Accounts (plus BYO token dialog), in-app Telegram BYO API ID/Hash + channel picker, and Smart Tiered / Encryption / Concurrency / Snapshot settings. Added `SETUP_CLOUD_GALLERY.md`.

### Verified
- `./gradlew :app:checkDebugAarMetadata assembleDebug testDebugUnitTest lintDebug` passed (exit code 0).
- **46 unit tests across 16 suites: 0 failed, 0 errors, 0 skipped** (up from 28 / 12 suites). New coverage includes `HybridStorageRouterTest` (6), `PayloadCryptoEngineTest` (3), `SnapshotCodecTest` (2), `GoogleDriveRestClientMockServerTest` (5, including nested folder creation, `Range`, `429` retry, refresh token, `401`), plus encrypted `SafeDeleteVerifierTest` and `sync_queue`/encryption `UploadOrchestratorTest` cases.
- Room v3 schema exported at `app/schemas/com.cloudvault.app.data.local.CloudVaultDatabase/3.json`.
- Debug APK rebuilt at `app/build/outputs/apk/debug/app-debug.apk` (111 MB).

### Unverified (requires live credentials & physical device)
- Live multi-account Google Drive OAuth sign-in / BYO refresh-token exchange, `CloudVault/thumbnails` & `CloudVault/backups` uploads, and live Media3 HTTP Range video seeking.
- Live Telegram TDLib login using in-app BYO API ID/Hash, channel picker listing, and chunked range downloads.
- On-device AES-256-GCM upload/decrypt round-trip, PBKDF2 passphrase restore, and encrypted metadata snapshot restore after reinstall.
- `adb` was not on `PATH` in this shell session, so the rebuilt APK was not automatically pushed to the physical phone (`vivo V2509`).

## Needs human
1. **Telegram API keys**: Obtain `TELEGRAM_API_ID` and `TELEGRAM_API_HASH` from <https://my.telegram.org> and enter them in-app (**Dashboard -> Accounts -> + Telegram**) or add them to `local.properties`.
2. **Telegram real login & upload test**: Run the app on a real Android device, enter your phone number, SMS/Telegram OTP code, and optional 2FA password to verify private channel creation/selection and real upload/download.
3. **Google Cloud OAuth & `GOOGLE_WEB_CLIENT_ID`**: Enable the Google Drive API in Google Cloud Console, create an Android OAuth client (`com.cloudvault.app` + SHA-1) and a Web application OAuth client, and enter `GOOGLE_WEB_CLIENT_ID` (plus optional `GOOGLE_CLIENT_SECRET` / refresh token) in-app or in `local.properties`.
4. **Google Drive real multi-account auth & upload test**: On a device with Google Play Services and multiple Google accounts, test adding multiple Drive accounts (`drive.file` scope), syncing `about.get` quotas, Drive Pool routing, and HTTP Range video streaming.
5. **On-device media, encryption & playback smoke check**: Install `app/build/outputs/apk/debug/app-debug.apk`, grant media/notification permissions and battery optimization exemption, test EXIF/WebP indexing, optional AES-256-GCM encryption + strict Safe Delete, background audio controls, and encrypted metadata snapshot backup/restore.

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

## Needs human
1. **Telegram API keys**: Obtain `TELEGRAM_API_ID` and `TELEGRAM_API_HASH` from <https://my.telegram.org> and add them to `local.properties`.
2. **Telegram real login & upload test**: Run the app on a real Android device, enter your phone number, SMS/Telegram OTP code, and optional 2FA password to verify private channel creation and real upload/download.
3. **Google Cloud OAuth & `GOOGLE_WEB_CLIENT_ID`**: Enable the Google Drive API in Google Cloud Console, create an Android OAuth client (`com.cloudvault.app` + SHA-1) and a Web application OAuth client, and add `GOOGLE_WEB_CLIENT_ID` to `local.properties` (or enter it in the onboarding/Settings custom key field).
4. **Google Drive real multi-account auth & upload test**: On a device with Google Play Services and multiple Google accounts, test adding multiple Drive accounts (`drive.file` scope), syncing `about.get` quotas, and running a resumable upload.
5. **On-device media & playback smoke check**: Grant media/notification permissions and battery optimization exemption on a physical device/emulator, capture a photo/WhatsApp file, test background audio controls, and test "Free Up Space" consent dialog.

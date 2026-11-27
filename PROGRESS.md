# CloudVault Build Progress

## Phase 0 - Foundation
Status: Complete

### Implemented
- Package structure under `com.cloudvault.app` (`data`, `domain`, `di`, `ui`).
- Stable `StorageBackend` interface (`upload`, `download`, `delete`, `getQuota`) and `BackendRegistry`.
- `FakeStorageBackend` in-memory implementation for unit tests and offline verification.
- Room database (`CloudVaultDatabase`) with `BackendAccountEntity` (`backend_accounts`) and `FileRecordEntity` (`file_records`, status `PENDING`/`UPLOADING`/`UPLOADED`/`FAILED`).
- `StorageRouter` supporting `PRIORITY` and `MOST_FREE_SPACE`, skipping disabled, unauthenticated, full, or cap-exceeded accounts.
- Android Keystore AES-256-GCM `CryptoManager` and `BuildConfig` fields wired from `local.properties`.
- Material 3 bottom navigation (`Dashboard`, `Gallery`, `Queue`, `Settings`) with Hilt ViewModels.
- Manifest permissions (`READ_MEDIA_IMAGES/VIDEO/AUDIO`, `READ_EXTERNAL_STORAGE` maxSdk 32, `POST_NOTIFICATIONS`, foreground service & battery optimization permissions).

### Verified
- `./gradlew :app:checkDebugAarMetadata assembleDebug testDebugUnitTest lintDebug` passed (exit code 0).
- `StorageRouterTest` (6 tests) and `FakeStorageBackendTest` (1 test) passed.

## Phase 1 - First-open walkthrough
Status: Complete

### Implemented
- Swipeable 6-step `OnboardingScreen` (`HorizontalPager`) with hook, quick questions, explainer, permission explanations before prompts, rules & encryption placeholder, and optional custom Google key.
- `OnboardingDefaultsCalculator` and `AppPreferences` persisting answers to DataStore and computing initial `UserSettings` defaults.
- `MainViewModel` and `MainActivity` showing walkthrough only on first launch (`!onboardingCompleted`), skippable.
- `PermissionHelper` handling API 33+ granular media/notification permissions, API 32- `READ_EXTERNAL_STORAGE`, and battery optimization exemption intent.

### Verified
- `./gradlew assembleDebug testDebugUnitTest lintDebug` passed (exit code 0).
- `OnboardingDefaultsTest` (2 tests) and `AppPreferencesTest` (2 tests) passed.

## Phase 2 - Media detection
Status: Complete

### Implemented
- `MediaStoreObserverManager` registering `ContentObserver` on `MediaStore` Images, Video, Audio, and Files URIs with 2s debounce plus periodic 15-minute `MediaScanWorker`.
- `MediaStoreQuerySource` querying MediaStore collections and WhatsApp media paths (scoped `Android/media/com.whatsapp/WhatsApp/Media` and legacy `WhatsApp/Media`).
- `Sha256Hasher` and `MediaIndexer` deduplicating by `contentUri` and SHA-256 before inserting `PENDING` `FileRecordEntity` rows.
- `FolderRouteEntity` / `FolderRouteDao` (Room v2 migration) and `FolderRouteResolver` supporting per-folder destination routing (default `WhatsApp -> Telegram`) and enable/disable toggles in `SettingsScreen`.

### Verified
- `./gradlew assembleDebug testDebugUnitTest lintDebug` passed (exit code 0).
- `MediaIndexerTest` and `FolderRouteResolverTest` passed, proving new files appear in the queue once and exact SHA-256 duplicates are skipped.

### Unverified
- End-to-end `MediaStore` ContentObserver firing on a physical Android device or emulator (no device attached).

## Needs human
- Configure `TELEGRAM_API_ID`, `TELEGRAM_API_HASH`, and `GOOGLE_WEB_CLIENT_ID` in `local.properties` when testing real Telegram/Drive logins in later phases.

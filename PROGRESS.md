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
- Debug APK built and Lint passed.

### Unverified
- Runtime launch on a physical Android device or emulator (no device attached in build environment).

## Needs human
- Configure `TELEGRAM_API_ID`, `TELEGRAM_API_HASH`, and `GOOGLE_WEB_CLIENT_ID` in `local.properties` when testing real Telegram/Drive logins in later phases.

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
- Swipeable 6-step `OnboardingScreen` (`HorizontalPager`): storage-problem hook, quick questions (phone storage tier, file sources, Telegram/Drive/Both), "how it works" explainer, permission explanations before system prompts (media, notifications, battery optimization), upload rules & encryption preference placeholder, and optional "Advanced: use my own Google key" step.
- `OnboardingDefaultsCalculator` and `AppPreferences` persisting answers to DataStore and computing initial `UserSettings` defaults.
- `MainViewModel` and `MainActivity` showing walkthrough only on first launch (`!onboardingCompleted`), skippable, plus "Replay Setup Walkthrough" in `SettingsScreen`.
- `PermissionHelper` handling API 33+ granular media/notification permissions, API 32- `READ_EXTERNAL_STORAGE`, and battery optimization exemption intent.

### Verified
- `./gradlew assembleDebug testDebugUnitTest lintDebug` passed (exit code 0).
- `OnboardingDefaultsTest` (2 tests) and `AppPreferencesTest` (2 tests) passed.
- Debug APK built and Lint passed.

### Unverified
- Interactive UI walkthrough & system permission prompts on a physical Android device or emulator (no device attached in build environment).

## Needs human
- Configure `TELEGRAM_API_ID`, `TELEGRAM_API_HASH`, and `GOOGLE_WEB_CLIENT_ID` in `local.properties` when testing real Telegram/Drive logins in later phases.

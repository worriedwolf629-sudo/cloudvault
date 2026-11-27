# CloudVault Build Progress

## Phase 0 - Foundation
Status: Complete

### Verified
- `./gradlew :app:checkDebugAarMetadata assembleDebug testDebugUnitTest lintDebug` passed (exit code 0).
- `StorageRouterTest` (6 tests) and `FakeStorageBackendTest` (1 test) passed.

## Phase 1 - First-open walkthrough
Status: Complete

### Verified
- `./gradlew assembleDebug testDebugUnitTest lintDebug` passed (exit code 0).
- `OnboardingDefaultsTest` (2 tests) and `AppPreferencesTest` (2 tests) passed.

## Phase 2 - Media detection
Status: Complete

### Verified
- `./gradlew assembleDebug testDebugUnitTest lintDebug` passed (exit code 0).
- `MediaIndexerTest` and `FolderRouteResolverTest` passed.

## Phase 3 - Telegram backend
Status: Complete

### Implemented
- Integrated TDLib (`com.github.tdlibx:td:1.8.56`) via `TdLibClientManager` (phone, OTP code, 2FA password, encrypted DB key via `CryptoManager`, private backup channel creation).
- Implemented `TelegramStorageBackend : StorageBackend` with `FileChunker` (>1.9 GiB / ~2 GB splitting with `SplitManifest`), per-part resume checkpoints (`TelegramUploadResumeState`), `BackoffPolicy` (`FLOOD_WAIT` + exponential backoff), and throttling.
- Implemented `UploadOrchestrator`, `UploadWorker` (WorkManager foreground service with `FOREGROUND_SERVICE_TYPE_DATA_SYNC`), and `UploadScheduler`.
- Updated `QueueScreen` (status, live progress bar, retry, retry failed, scan/upload triggers) and `DashboardScreen` (total used + per-backend breakdown + Telegram connect dialog).

### Verified
- `./gradlew assembleDebug testDebugUnitTest lintDebug` passed (exit code 0).
- `FileChunkerTest` (3 tests) and `UploadOrchestratorTest` (2 tests with `FakeStorageBackend`) passed.

### Unverified
- Live Telegram login (phone/code/2FA), channel creation, and real file upload on a device (requires real phone number + Telegram API keys).

## Needs human
- Configure `TELEGRAM_API_ID` and `TELEGRAM_API_HASH` in `local.properties` (from https://my.telegram.org) and complete real phone/OTP/2FA login on a device.
- Configure `GOOGLE_WEB_CLIENT_ID` in `local.properties` for Google Drive auth (Phase 6).

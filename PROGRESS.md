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

### Verified
- `./gradlew assembleDebug testDebugUnitTest lintDebug` passed (exit code 0).
- `FileChunkerTest` (3 tests) and `UploadOrchestratorTest` (2 tests with `FakeStorageBackend`) passed.

## Phase 4 - Gallery and audio
Status: Complete

### Verified
- `./gradlew assembleDebug testDebugUnitTest lintDebug` passed (exit code 0).
- `MediaPlaybackResolverTest` (2 tests) passed.

## Phase 5 - Safe delete and rules
Status: Complete

### Implemented
- `SafeDeleteVerifier` enforcing that local deletion is permitted ONLY when `status == UPLOADED`, `remoteId` is present, `remoteSizeBytes == sizeBytes`, and (in strict mode) remote file downloads cleanly and matches local SHA-256.
- `MediaStoreDeleteHelper` using `MediaStore.createDeleteRequest` (API 30+) and `RecoverableSecurityException` (API 29) for user-consented deletion.
- "Free Up Space" workflow on `DashboardScreen` / `DashboardViewModel` with verification progress, summary, skipped unverified count, and consent dialog.
- Upload & cleanup rules in `SettingsScreen` / `SettingsViewModel` (`Wi-Fi only`, `Charging only`, `Pause all`, `Strict safe-delete`) wired to `UploadScheduler`.

### Verified
- `./gradlew assembleDebug testDebugUnitTest lintDebug` passed (exit code 0).
- `SafeDeleteVerifierTest` (2 tests) passed, proving `PENDING`/`UPLOADING`/`FAILED`, missing remote IDs, size mismatches, download failures, and SHA-256 mismatches are never deleted.

### Unverified
- Android system `MediaStore.createDeleteRequest` consent sheet on a physical device or emulator (no device attached).

## Needs human
- Configure `TELEGRAM_API_ID` and `TELEGRAM_API_HASH` in `local.properties` (from https://my.telegram.org) and complete real phone/OTP/2FA login on a device.
- Configure `GOOGLE_WEB_CLIENT_ID` in `local.properties` for Google Drive auth (Phase 6).

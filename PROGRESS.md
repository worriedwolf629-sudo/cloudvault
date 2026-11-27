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

### Implemented
- `ThumbnailCacheManager` generating and caching JPEG thumbnails locally under `cacheDir/thumbnails` (persists even after local originals are freed).
- `MediaPlaybackResolver` & `MediaFileFetcher` resolving local files or fetching remote backups on demand via `StorageBackend.download`.
- `GalleryScreen` & `GalleryViewModel`: date-grouped photo/video grid with cached thumbnails and Media3 `ExoPlayer` + `PlayerView` video/photo viewer (`MediaViewerDialog`).
- `CloudVaultAudioService` (`MediaSessionService`) + `AudioPlayerController` providing audio queue, seekbar, background playback, and `MediaSession` notification controls.

### Verified
- `./gradlew assembleDebug testDebugUnitTest lintDebug` passed (exit code 0).
- `MediaPlaybackResolverTest` (2 tests) passed.

### Unverified
- Video playback surface, audio notification controls, and background playback on a physical Android device or emulator (no device attached).

## Needs human
- Configure `TELEGRAM_API_ID` and `TELEGRAM_API_HASH` in `local.properties` (from https://my.telegram.org) and complete real phone/OTP/2FA login on a device.
- Configure `GOOGLE_WEB_CLIENT_ID` in `local.properties` for Google Drive auth (Phase 6).

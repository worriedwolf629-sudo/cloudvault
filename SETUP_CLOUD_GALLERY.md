# Unified Cloud Gallery Setup Guide (`SETUP_CLOUD_GALLERY.md`)

CloudVault integrates a unified virtual file system (VFS) combining **multi-account Google Drive pooling** and **unlimited Telegram private channel storage**, rendered from a local Room metadata index (`file_records`, `backend_accounts`, `sync_queue`, `folder_routes`).

No API keys, OAuth secrets, or Telegram credentials are hardcoded in this repository. You can configure credentials either **in-app** (encrypted at rest via Android Keystore AES-256-GCM) or via `local.properties` -> `BuildConfig`.

---

## 1. Google Drive Multi-Account Pool (BYO OAuth)

CloudVault supports linking multiple Google accounts using the narrow `https://www.googleapis.com/auth/drive.file` scope in two ways:
- **Interactive Android Sign-In** (Credential Manager + `AuthorizationClient`)
- **BYO OAuth Refresh Token** (recommended if you want headless token refresh across multiple personal Google Cloud OAuth clients)

### Step A — Create Your Google Cloud Project & Clients
1. Open [Google Cloud Console](https://console.cloud.google.com/) and create or select a project (e.g., `CloudVault`).
2. Under **APIs & Services -> Library**, enable **Google Drive API**.
3. Under **Google Auth platform** (OAuth consent screen):
   - Choose **External** (or Internal for Workspace).
   - Add your app name (`CloudVault`) and contact emails.
   - Under **Audience -> Test users**, add every Gmail address you plan to pool (avoiding public OAuth verification while in Testing mode).
   - Under **Data Access -> Scopes**, add `https://www.googleapis.com/auth/drive.file`.
4. Under **Google Auth platform -> Clients**, create:
   - **Android OAuth Client**:
     - Package name: `com.cloudvault.app`
     - Debug keystore SHA-1 (current machine): `B6:EF:DB:FD:CC:A5:56:D3:55:88:51:C0:C1:7E:B7:89:E4:11:34:C9`
     - *(To get the SHA-1 on another machine, run `keytool -list -v -keystore ~/.android/debug.keystore -alias androiddebugkey -storepass android -keypass android`.)*
   - **Web application OAuth Client**:
     - Copy the **Client ID** (`...apps.googleusercontent.com`) and, if using BYO refresh-token exchange, the **Client Secret**.

### Step B — Enter Your Google Credentials
**Option 1: In-App (Recommended — No Rebuild Required)**
1. Open **Settings** -> paste your **Google Web Client ID** and optional **Google Client Secret** (stored encrypted via Android Keystore).
2. Open **Dashboard -> Accounts**:
   - Tap **`+ Google Drive`** to link accounts using Android Credential Manager + `drive.file` consent.
   - Or tap **`+ BYO Token`** to enter a Google email, optional Client ID/Secret (defaults to saved values or `BuildConfig`), and OAuth **Refresh Token**. CloudVault automatically refreshes short-lived access tokens against `https://oauth2.googleapis.com/token`.

**Option 2: Build-Time via `local.properties`**
Add any subset of these keys to `/home/arish/.gemini/antigravity/scratch/cloudvault/local.properties` (git-ignored):
```properties
GOOGLE_WEB_CLIENT_ID=your-web-client-id.apps.googleusercontent.com
GOOGLE_CLIENT_SECRET=your-oauth-client-secret
```

### Folder Layout in Google Drive
CloudVault automatically creates nested folders inside each linked Drive account:
- `CloudVault/` — standard photos/videos/documents
- `CloudVault/thumbnails/` — compressed WebP thumbnails for fast gallery sync
- `CloudVault/backups/` — encrypted metadata database snapshots

Each Google Drive account defaults to a **14 GB app cap** (leaving 1 GB buffer on standard 15 GB free accounts) and can be customized per account in **Dashboard -> Accounts -> Set Cap**.

---

## 2. Telegram Unlimited Storage Vault (BYO API ID & Hash)

CloudVault uses **TDLib (`com.github.tdlibx:td:1.8.56`)** over MTProto directly on-device—avoiding the Telegram Bot API 20 MB / 50 MB limits.

### Step A — Obtain Telegram API Credentials
1. Visit [my.telegram.org](https://my.telegram.org/) and log in with your Telegram phone number.
2. Open **API development tools**, create a new application, and copy your numeric **API ID** and **API Hash**.

### Step B — Enter Your Telegram Credentials
**Option 1: In-App (Recommended)**
1. Open **Dashboard -> Accounts -> `+ Telegram`**.
2. Enter your **API ID** and **API Hash** (saved encrypted in DataStore via Android Keystore).
3. Enter your phone number (international format, e.g., `+15551234567`), verification code, and optional 2FA password.
4. Select an existing supergroup/channel or let CloudVault auto-create a private vault channel.

**Option 2: Build-Time via `local.properties`**
```properties
TELEGRAM_API_ID=12345678
TELEGRAM_API_HASH=0123456789abcdef0123456789abcdef
```

Files larger than ~1.9 GiB are automatically split into parts with a manifest and uploaded with exponential backoff and Telegram `FLOOD_WAIT` handling.

---

## 3. Smart Tiered Routing Policy

Configure routing in **Settings**:
- **`SMART_TIERED` (Unified VFS policy)**:
  - Compressed WebP **thumbnails** and **metadata backups** -> Google Drive account with the most free space.
  - Standard **photos/videos/documents <= threshold** (default **50 MB**, non-RAW) -> Google Drive account with the most free space.
  - **Large videos (> threshold)**, **RAW files** (`.dng`, `.cr2`, `.cr3`, `.nef`, `.arw`, `.orf`, `.rw2`, `.raf`, `.srw`, `.raw`), or **overflow** when the Drive pool reaches **>= 90%** capacity -> Telegram private vault.
  - Automatically skips `AUTH_EXPIRED` accounts and accounts inside an active `RATE_LIMITED` cooldown window.
  - Per-folder overrides (e.g., WhatsApp -> Telegram) continue to take precedence.
- **`PRIORITY`** and **`MOST_FREE_SPACE`** legacy modes remain available in **Settings**.

---

## 4. Client-Side Encryption (Optional AES-256-GCM)

1. In **Settings**, toggle **Client-Side AES-256-GCM Encryption**.
2. By default, CloudVault generates a random 256-bit Data Encryption Key (DEK) wrapped by the Android Keystore master key (`PayloadKeyStore`).
3. Optionally enter a recovery passphrase in **Settings** to derive the DEK via PBKDF2-HMAC-SHA256 (`120,000` iterations) so you can decrypt remote files and snapshots on a new device.
4. Files are encrypted in 1 MiB chunks with per-chunk nonces (`baseNonce XOR chunkIndex`) and chunk-index AAD binding. Temporary encrypted upload files are written to app cache (`cacheDir/cv_enc`) and deleted immediately after upload.
5. **Safe Delete** (`Free Up Space`) verifies encrypted remote size and, in strict mode, downloads and decrypts the remote file before verifying its original SHA-256 hash.

---

## 5. Sync Queue, Concurrency & Metadata Snapshots

- **EXIF & WebP Thumbnails**: `MediaScanWorker` extracts resolution, duration, EXIF capture timestamp, and GPS coordinates via `ExifInterface` / `MediaMetadataRetriever`, and generates local WebP thumbnails (`thumbnails/<sha256>.webp`).
- **Concurrency & Retries**: Configure **Max Concurrent Uploads** (`1–4`, default `2`), Wi-Fi-only, charging-only, and global Pause/Resume in **Settings** or **Queue**. Failed uploads persist exponential backoff timestamps in the `sync_queue` Room table.
- **Encrypted DB Snapshot**: Tap **Backup Index** in **Queue** or **Settings** (or leave **Auto Snapshot** enabled) to export and upload an encrypted JSON snapshot of `backend_accounts` (excluding OAuth tokens and TDLib sessions), `file_records`, and `folder_routes`.

---

## 6. Build, Test & Lint Commands

```bash
cd /home/arish/.gemini/antigravity/scratch/cloudvault
./gradlew :app:checkDebugAarMetadata assembleDebug testDebugUnitTest lintDebug
```

- Debug APK output: `app/build/outputs/apk/debug/app-debug.apk`
- Room v3 schema export: `app/schemas/com.cloudvault.app.data.local.CloudVaultDatabase/3.json`
- Test reports: `app/build/test-results/testDebugUnitTest/`

## 7. Security Notes

- Do **not** commit `local.properties`, OAuth Client Secrets, refresh tokens, or Telegram API hashes.
- Do **not** log access tokens, refresh tokens, or encryption passphrases.
- If you enable client-side encryption with a custom passphrase, keep a safe copy of that passphrase—CloudVault cannot recover encrypted cloud objects without the matching key.

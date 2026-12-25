# CloudVault

**CloudVault** is an open-source Android cloud gallery & auto-sync app that backs up your photos, videos, audio, documents, and WhatsApp media to **your own Telegram private channel** and **Google Drive accounts** — with **always-on AES-256-GCM encryption** so cloud providers cannot read your files.

> **Disclaimer:** CloudVault is a personal backup utility built on official APIs (**TDLib** and **Google Drive API v3**). Neither Telegram nor Google guarantees unlimited free backup storage. Always keep a separate copy of irreplaceable memories (3-2-1 backup rule).

---

## What CloudVault Does

- **Gallery-First Experience** — Date-grouped timeline (`By Day` / `By Month`) for photos, videos, audio, and documents, with fast locally cached thumbnails, **Media3** video playback, background audio with notification controls, and a manual **`+ Pick File`** button.
- **Always-On Client-Side Encryption (Fail-Closed)** — Every file, uploaded filename (`cv_<id>.cvenc`), Telegram caption, and cloud thumbnail is locked on your phone with **AES-256-GCM** before upload. If encryption fails, the upload is blocked instead of sending plaintext. Real filenames stay only inside your local database and encrypted backups.
- **Smart Storage Routing** — Routes backups across **Telegram** (private channel, >1.9 GiB chunk splitting with resume manifests) and **Google Drive** (multi-account pool with `14 GB` default cap per account). Supports `Smart Tiered Routing`, `Priority`, `Most Free Space`, and per-folder rules (e.g., WhatsApp → Telegram).
- **Upload Scheduling & Data Control** — Choose **Always Auto**, **Scheduled / Night** (default `11:00 PM – 6:00 AM`, adjustable start/end hours), or **Manual Only**. Dashboard shows queued MB/GB size with **Pause / Resume Queue** and **Upload Now** controls.
- **Battery-Friendly Auto-Sync** — Uses Android `WorkManager` `ContentUriTrigger` for new camera/gallery files plus a low-battery-aware 60-minute fallback scan, SHA-256 duplicate skipping, **Wi-Fi only**, and **Charging only** rules.
- **Safe Free Up Space** — Deletes a local copy only after verifying the remote upload exists and matches size (plus optional strict download + SHA-256 re-hash), using Android's `MediaStore.createDeleteRequest` consent dialog.
- **Encrypted DB Snapshots & Recovery Key** — Export/restore an encrypted snapshot of your metadata index, and back up or import your **Recovery Key** in **Settings**.

### Included Folders
- `app/` — Native Android app (Kotlin, Jetpack Compose Material 3, MVVM, Hilt, Room, WorkManager, DataStore, Media3, TDLib, Google Drive API v3; Min SDK 26, Compile/Target SDK 36).
- `web-companion/` — Optional local Node.js web companion for testing Telegram & Google Drive linking on your laptop.
- `web-preview/` — Static UI preview with mock data.

---

## How to Install (Build From Source)

CloudVault uses **your own** Telegram and Google credentials (no hardcoded secrets are included).

### Prerequisites
- **Android Studio** (or Android SDK Platform 36 + JDK 17+)
- **Android phone** running **Android 8.0 (API 26)** or newer (with **USB debugging** enabled)
- Optional: **Telegram API ID & Hash** from [my.telegram.org](https://my.telegram.org)
- Optional: **Google Cloud project** with **Google Drive API** enabled (see [SETUP_CLOUD_GALLERY.md](./SETUP_CLOUD_GALLERY.md))

### Option A — Android Studio (Easiest)
1. Clone this repository:
   ```bash
   git clone https://github.com/worriedwolf629-sudo/cloudvault.git
   ```
2. Open the `cloudvault` folder in **Android Studio** and let Gradle sync.
3. Connect your Android phone via USB (enable Developer Options → USB debugging).
4. Press **Run ▶** to build and install CloudVault on your phone.

### Option B — Command Line (Gradle + ADB)
```bash
git clone https://github.com/worriedwolf629-sudo/cloudvault.git
cd cloudvault
./gradlew assembleDebug
adb install -r app/build/outputs/apk/debug/app-debug.apk
```
*(The APK is generated at `app/build/outputs/apk/debug/app-debug.apk`. Once installed, you can unplug the cable — the app runs standalone on your phone.)*

### Optional Build-Time Keys (`local.properties`)
You can enter your Telegram API ID/Hash and Google Web Client ID **directly inside the app** (encrypted via Android Keystore) — no rebuild required. Alternatively, put them in a git-ignored `local.properties` file:

```properties
sdk.dir=/path/to/Android/Sdk
TELEGRAM_API_ID=12345678
TELEGRAM_API_HASH=your_telegram_api_hash
GOOGLE_WEB_CLIENT_ID=your-web-client-id.apps.googleusercontent.com
```

### Run Tests & Lint
```bash
./gradlew testDebugUnitTest
./gradlew lintDebug
```

---

## Connect Your Storage

Detailed walkthroughs live in [SETUP_CLOUD_GALLERY.md](./SETUP_CLOUD_GALLERY.md) and inside the app (**Dashboard → Accounts** / **Settings**):

- **Telegram Private Channel:**
  1. Sign in at [my.telegram.org](https://my.telegram.org) → **API development tools** → copy your `API ID` and `API Hash`.
  2. In CloudVault, tap **Connect Telegram**, enter those keys, then sign in with your phone number, code, and optional 2FA password.
  3. CloudVault automatically creates a **private channel** (no public username) for your encrypted backups.
- **Google Drive (`drive.file` scope):**
  1. In [Google Cloud Console](https://console.cloud.google.com/), enable **Google Drive API**.
  2. Under **Google Auth platform**, add your Gmail account(s) as **Test users**, add scope `https://www.googleapis.com/auth/drive.file`, and create an **Android** OAuth client (`com.cloudvault.app` + your keystore SHA-1) and a **Web application** OAuth client.
  3. Paste the **Web Client ID** into **Settings**, then add accounts under **Dashboard → Accounts**.

### Important: Save Your Recovery Key
Because encryption is **always on**, open **Settings → Upload Rules & Security → Privacy Encryption → Show / Back Up Recovery Key** and save a copy somewhere safe (password manager or offline note). If you uninstall the app or reset your phone without it, neither Telegram nor Google nor this app can unlock your encrypted backups.

---

## Using Free Storage Safely (Without Violating Rules or Getting Suspended)

There is **no guaranteed "unlimited free storage" loophole**, and **no app can promise you won't be rate-limited or suspended** if you abuse a provider's platform. Follow these practical habits to stay well within normal personal usage:

### Telegram
- **Use your own real account** and your own API ID/Hash from `my.telegram.org`.
- **Keep upload traffic calm:** Use **Scheduled / Night** (`11:00 PM – 6:00 AM`), **Wi-Fi only**, **Charging only**, and **Max parallel uploads = 1 or 2** rather than uploading tens of gigabytes in one nonstop burst.
- **Respect rate limits (`FloodWait`):** CloudVault automatically throttles multi-part transfers and backs off exponentially when Telegram asks it to wait — do not disable backoff or hammer retries.
- **Store only your own legal personal files:** Avoid spam, copyrighted/pirated media sharing, public distribution, or automated throwaway accounts.

### Google Drive
- **Connect only Google accounts you genuinely own** (for example, your personal account and a secondary/work account) via the official `drive.file` scope.
- **Do not mass-create free accounts** just to dodge the 15 GB storage limit — doing so can violate Google's Terms of Service and risk account suspension.
- **Keep the default 14 GB cap** per account so your Gmail and Google Photos still have free space.

### General Safety
- **Keep a second copy** of anything irreplaceable (local drive / NAS / paid cloud). Platforms can change free-tier limits or lock accounts at any time.
- **If you publish a fork publicly** (Play Store or public APKs), add a privacy policy, complete Google OAuth verification, comply with Telegram's API terms, and include clear user disclaimers.

---

## Privacy & Security

- **Always-on AES-256-GCM chunked encryption** (1 MiB chunks with per-chunk nonces) for uploaded media, documents, and cloud thumbnails.
- **Opaque remote names:** Telegram and Google Drive see `cv_<id>.cvenc` and `application/octet-stream`, not your real file names or MIME types.
- **Android Keystore protection:** Your Data Encryption Key, Telegram API Hash, Google Client Secret, and tokens are encrypted at rest with Android Keystore and never logged or committed.
- **No secrets in git:** `local.properties`, `.env`, keys, and local companion data directories are excluded in `.gitignore`.

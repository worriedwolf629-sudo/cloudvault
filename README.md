# CloudVault

> **[⬇ Download CloudVault APK (`v1.1.0-beta`)](https://github.com/worriedwolf629-sudo/cloudvault/releases/download/v1.1.0-beta/CloudVault-v1.1.0-beta.apk)** · [Release Notes & Checksum](https://github.com/worriedwolf629-sudo/cloudvault/releases/tag/v1.1.0-beta)  
> Android 8.0+ · Universal debug-signed beta · Zero hardcoded API keys (bring your own Telegram / Google Drive keys via the in-app **Setup Guide**).

**CloudVault** is an open-source cloud gallery & auto-sync app for **Android** (with a local **laptop web companion**) that lets you browse all your photos, videos, music, PDFs, PPTs, and documents — and back up only what you choose to **your own Telegram private channel** and **Google Drive accounts**, with **always-on AES-256-GCM encryption** so cloud providers cannot read your files.

> **Disclaimer:** CloudVault is a personal backup utility built on official APIs (**TDLib** and **Google Drive API v3**). Neither Telegram nor Google guarantees unlimited free backup storage. Always keep a separate copy of irreplaceable memories (3-2-1 backup rule).

---

## What CloudVault Does

- **Gallery-First All-Files Browser** — Date-grouped timeline (`By Day` / `By Month`) for **photos & videos**, plus tabs for **Music** and **Docs & Files** (`All Files`, `Docs`, `PDF`, `PPT`, `Video`, `Music`, `Other`), a manual **`+ Pick File`** button, and **All Files Access** support on Android 11+.
- **Swipe, Pinch-to-Zoom & Photo Editing** — Move left/right between photos & videos (`HorizontalPager`), pinch or double-tap to zoom up to 5× (**[saket/telephoto](https://github.com/saket/telephoto)**), and crop, rotate, or flip (**[CanHub/Android-Image-Cropper](https://github.com/CanHub/Android-Image-Cropper)**). Edited images save as new copies in `Pictures/CloudVault/`.
- **Local-First Queue + Phone Storage Breakdown** — Scanning keeps files **On phone (`LOCAL_ONLY`)** by default so the queue never swells unexpectedly. Under **Dashboard → Uploads (Queue)**, see your real phone storage bar (e.g., 128 GB) broken down by **Photos, Videos, Music, PDF, PPT, and Docs & Other**, filter by **date range, month, or folder**, and bulk-queue to **Telegram**, **Google Drive**, or **Auto Router** (plus a 1-tap **Clear Queue** button).
- **Always-On Client-Side Encryption (Fail-Closed)** — Every uploaded file, remote filename (`cv_<id>.cvenc`), Telegram caption, and cloud thumbnail is locked on your phone with **AES-256-GCM** before leaving it. If encryption fails, the upload is blocked instead of sending plaintext. Real filenames stay only inside your local database and encrypted backups.
- **Upload Scheduling & Battery-Friendly Sync** — Choose **Always Auto**, **Scheduled / Night** (default `11:00 PM – 6:00 AM`, adjustable hours), or **Manual Only**, with **Wi-Fi only**, **Charging only**, **Pause / Resume Queue**, **Upload Now**, queued MB/GB indicator, low-battery-aware scanning, and SHA-256 duplicate skipping.
- **Built-In Step-by-Step Setup Guides** — Plain-English tutorials with direct links are right at the top of **Dashboard → `Setup Guide`** and **Settings → `Show Easy Steps`**.
- **Safe Free Up Space & Recovery Key** — Only deletes local copies after verifying the remote backup exists and matches size (plus optional strict download + SHA-256 re-hash), using Android's delete consent dialog. Back up or restore your **Recovery Key** and encrypted DB snapshots anytime.

### Included Folders
- `app/` — Native Android app (Kotlin, Jetpack Compose Material 3, MVVM, Hilt, Room, WorkManager, DataStore, Media3, TDLib, Google Drive API v3; Min SDK 26, Compile/Target SDK 36).
- `web-companion/` — Local Node.js backend + browser UI for running CloudVault on your laptop (real Telegram MTProto + multi-account Google Drive pooling).
- `web-preview/` — Static UI preview with mock data (no setup needed).

---

## Easy Install on Your Phone (Android)

CloudVault works on **Android 8.0 (API 26) or newer**. You do **not** need to put any API keys into code — enter your own Telegram / Google keys inside the app after installing.

### Step 1: Build & Install From Source (5 Minutes)

#### Option A — Android Studio (No Terminal Needed)
1. Install **[Android Studio](https://developer.android.com/studio)**.
2. Download or clone this repo:
   ```bash
   git clone https://github.com/worriedwolf629-sudo/cloudvault.git
   ```
3. Open the `cloudvault` folder in **Android Studio** and wait for Gradle sync to finish.
4. On your Android phone, turn on **Developer options → USB debugging** and plug it in with a USB cable.
5. Click the green **Run ▶** button. Once CloudVault opens on your phone, you can unplug the cable — it runs completely standalone!

#### Option B — Command Line (USB Cable)
Prerequisites: **JDK 17+**, **Android SDK (Platform 36)**, and `adb` (included with Android Studio / Android Platform-Tools).

**Linux / macOS:**
```bash
git clone https://github.com/worriedwolf629-sudo/cloudvault.git
cd cloudvault
./gradlew assembleDebug
adb install -r app/build/outputs/apk/debug/app-debug.apk
```

**Windows (PowerShell):**
```powershell
git clone https://github.com/worriedwolf629-sudo/cloudvault.git
cd cloudvault
.\gradlew.bat assembleDebug
adb install -r app\build\outputs\apk\debug\app-debug.apk
```
*(No USB cable? Copy `app/build/outputs/apk/debug/app-debug.apk` to your phone, tap it, allow "Install unknown apps", and tap Install.)*

> **Fastest Install:** Download the ready-made **[CloudVault-v1.1.0-beta.apk](https://github.com/worriedwolf629-sudo/cloudvault/releases/download/v1.1.0-beta/CloudVault-v1.1.0-beta.apk)** from **[GitHub Releases](https://github.com/worriedwolf629-sudo/cloudvault/releases/tag/v1.1.0-beta)**, tap it on your phone, and allow **Install unknown apps**. The public signing SHA-1 for connecting Google Drive is listed in the release notes.

### Step 2: First-Time Permissions on Phone
1. Open **Gallery** and tap **`Allow`** for **Photos, Videos & Music**.
2. Tap **`Allow`** on the **All Files Access** banner so **PDFs, PPTs, Word, Excel, ZIPs, APKs, Downloads, and WhatsApp Documents** appear in Gallery.
3. Open **Dashboard → `Setup Guide`** (or **Settings → `Show Easy Steps`**) to connect **Telegram** or **Google Drive**.

---

## Easy Install on Your Laptop (`web-companion`)

You can run CloudVault directly in your browser on **Windows, macOS, or Linux** to test linking Telegram and Google Drive, uploading files, and browsing your gallery.

### Prerequisites
- **[Node.js](https://nodejs.org/) 22.5 or newer** (required for built-in `node:sqlite`)
- **[Git](https://git-scm.com/)** (or click **Code → Download ZIP** on GitHub)

### Start in 3 Commands
**Linux / macOS:**
```bash
git clone https://github.com/worriedwolf629-sudo/cloudvault.git
cd cloudvault/web-companion
npm install
npm start
```

**Windows (PowerShell):**
```powershell
git clone https://github.com/worriedwolf629-sudo/cloudvault.git
cd cloudvault\web-companion
npm install
npm start
```

Then open **`http://127.0.0.1:8765`** in your browser.
- Press **`Ctrl + C`** in the terminal to stop it anytime.
- Run companion tests with `npm test`.
- *(Your local data, tokens, and session stay strictly in `web-companion/data/`, which is git-ignored.)*

### Quick Static Preview (Zero Install)
If you only want to peek at the UI with sample data (no Node.js needed), open `web-preview/index.html` directly in your browser.

---

## Connect Your Storage

Detailed walkthroughs live in [SETUP_CLOUD_GALLERY.md](./SETUP_CLOUD_GALLERY.md) and inside the app (**Dashboard → `Setup Guide`** / **Settings → `Show Easy Steps`**):

- **Telegram Private Channel:**
  1. Sign in at [my.telegram.org](https://my.telegram.org) → **API development tools** → copy your `API ID` and `API Hash`.
  2. In CloudVault, tap **Connect Telegram**, enter those keys, then sign in with your phone number, code, and optional 2FA password.
  3. CloudVault automatically creates a **private channel** (no public username) for your encrypted backups.
- **Google Drive (`drive.file` scope):**
  1. In [Google Cloud Console](https://console.cloud.google.com/), enable **Google Drive API**.
  2. Under **Google Auth platform**, add your Gmail account(s) as **Test users**, add scope `https://www.googleapis.com/auth/drive.file`, and create an **Android** OAuth client (`com.cloudvault.app` + your keystore SHA-1) and a **Web application** OAuth client.
  3. Paste the **Web Client ID** into **Settings**, then add accounts under **Dashboard → Accounts**.

### Optional Build-Time Keys (`local.properties`)
You can enter credentials inside the app (recommended), or put them in a git-ignored `local.properties` file before building:

```properties
sdk.dir=/path/to/Android/Sdk
TELEGRAM_API_ID=12345678
TELEGRAM_API_HASH=your_telegram_api_hash
GOOGLE_WEB_CLIENT_ID=your-web-client-id.apps.googleusercontent.com
```

### Run Android Tests & Lint
```bash
./gradlew testDebugUnitTest
./gradlew lintDebug
```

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
- **Keep the default 13 GB cap** per account (leaves 2 GB free on 15 GB Gmail accounts; e.g., 10 accounts = 130 GB usable). Once an account hits 13 GB, CloudVault skips it and picks the next Drive automatically.

### General Safety
- **Keep a second copy** of anything irreplaceable (local drive / NAS / paid cloud). Platforms can change free-tier limits or lock accounts at any time.
- **If you publish a fork publicly** (Play Store or public APKs), add a privacy policy, complete Google OAuth verification, comply with Telegram's API terms, and include clear user disclaimers.

---

## Privacy & Security

- **Always-on AES-256-GCM chunked encryption** (1 MiB chunks with per-chunk nonces) for uploaded media, documents, and cloud thumbnails.
- **Opaque remote names:** Telegram and Google Drive see `cv_<id>.cvenc` and `application/octet-stream`, not your real file names or MIME types.
- **Android Keystore protection:** Your Data Encryption Key, Telegram API Hash, Google Client Secret, and tokens are encrypted at rest with Android Keystore and never logged or committed.
- **No secrets in git:** `local.properties`, `.env`, keys, and `web-companion/data/` are excluded in `.gitignore`.

## Open-Source Libraries Used
- **[saket/telephoto](https://github.com/saket/telephoto)** — Zoomable Compose image viewer with `HorizontalPager` gesture handoff.
- **[CanHub/Android-Image-Cropper](https://github.com/CanHub/Android-Image-Cropper)** — Image cropping, rotation, and flipping.
- **[TDLib](https://github.com/tdlibx/td)** — Official Telegram MTProto library for Android.
- **AndroidX Compose, Room, WorkManager, DataStore, Hilt, Media3, and Coil 3.**

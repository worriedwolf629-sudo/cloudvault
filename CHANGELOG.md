# Changelog

All notable changes to **CloudVault** are documented here.

## [v1.1.0-beta] — 2026-12-27
### Added
- **Clean 9-division Screenshots Organizer (`Gallery → Albums → Screenshots`)** — silently classifies screenshots on-device via offline ML Kit OCR + deterministic keyword rules into **Other, Shopping, Finance, Work, Social Media, Messages, Documents, Travel, and Food**.
- **3-column `Albums` grid** — zero-ML SQL `GROUP BY` folder grouping (`Camera`, `Screenshots`, `WhatsApp Images`, `Telegram`, `Snapchat`, `Downloads`, `Restored / Cloud Only`, plus 2×2 `Other albums` collage) and battery-safe *Intelligent Classification* toggle (`Off` by default).
- **Room v5 performance upgrade** — 7 new SQLite indexes (`MIGRATION_3_4`, `MIGRATION_4_5`), `LIMIT 50` paginated `Files` tab with 150ms debounced search & sort menu, incremental delta media scanner, and solid dark surfaces to cut GPU overdraw.
- **Persistent global mini-player** — instant single-track audio playback across all tabs with configurable LRU cache limit (`100 / 200 / 500 MB`, default `200 MB`).
- **Battery & queue controls in Settings** — *Auto-sync only checked folders*, 1–2 worker cap, and one-tap *Pause All / Clear Pending Queue*.
- **Web companion Screenshot Organizer (`web-companion/`)** — dedicated `Screenshots` tab with SQLite FTS5 search, throttled OCR worker (`tesseract` CLI / optional `tesseract.js`), and manual-only optional Gemini sort.

## [v1.0.0-beta] — 2026-12-27
### Added
- Universal debug-signed Android APK with **zero hardcoded keys**.
- **Interactive Telegram (5-step) & Google Drive (6-step) setup wizards** with 5 real highlighted, tap-to-zoom screenshots.
- Always-on fail-closed **AES-256-GCM encryption** with hidden remote filenames, Recovery Key export/import, and optional Telegram Phone + OTP + Vault Password restore.
- Multi-account Google Drive storage pooling with **13 GB safety caps** + unlimited Telegram private vault channel routing.
- Gallery-first UI (Photos/Videos, Music, Docs & Files), pinch-to-zoom viewer (`telephoto`), image cropper, two delete modes (*Phone Only* vs *Cloud + Phone*), and Safe Free Up Space verification.

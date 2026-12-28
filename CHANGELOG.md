# Changelog

All notable changes to **CloudVault** are documented here.

## [v1.3.0-beta] — 2026-12-28
### Changed
- **Titanium Graphite Bento UI Redesign** — matte `#0E0F12` graphite canvas (removed noisy waterfall backdrop behind grids for razor-sharp contrast), `#181A1F` cards with `1dp` `#2A2E37` hairline borders, compact `CloudVault` header with pure-white `+ Pick` pill, segmented pill tab bar (`Photos | Albums | Music | Files`), and sleek `#14161A` bottom nav bar.
- **Velvet Slate Dashboard** — `22dp` rounded hero card with one combined multi-cloud segmented storage bar (Google Drive `#8AB4F8` + Telegram `#5EEAD4`), dot legend, and crisp 3-column Uploaded / Queued / Failed strip.
- **Tinted Option-1 Icons in Collapsible Settings** — rounded tinted minimal icon badges across all 8 collapsed dropdown rows (cyan, teal, amber, sky blue, violet, coral, emerald, gold) and cleared deprecated icon warnings.
- **New `Layered Photo Vault` Adaptive App Icon** — crisp vector 3-card fan (titanium white, sky blue `#8AB4F8`, seafoam mint `#5EEAD4`) in a matte graphite vault slot, Android 13+ monochrome themed icon, and refreshed `.webp` mipmaps (`mdpi`–`xxxhdpi`).

## [v1.2.0-beta] — 2026-12-28
### Added
- **Native Long-Press Drag-to-Select Multi-Selection** across **Photos**, **Albums (all folders + Screenshots)**, and **Files** — slide-to-select with haptic feedback, edge auto-scroll, date-group checkboxes, Quick Peek preview, Back-to-exit selection, and Share / Sync / Delete batch actions.
- **Upgraded `Files` & `Music` Tabs + Full-Screen Now Playing Sheet** — horizontal folder tabs, date-grouped headers with group-select checkmarks, cached PDF Page-1 previews and embedded album art/ID3 metadata, decluttered `⋮` action menus, Shuffle/Repeat, playback speed (`0.75×–2×`), Sleep Timer, and `Up Next` queue.
- **R8-Optimized Release APK** — enabled R8 minification & resource shrinking (`155 MB → 130 MB`), converted hero backdrop to WebP (`975 KB → 199 KB`), isolated fast-scroller recompositions with `derivedStateOf`, moved Dashboard stats to SQL `GROUP BY`/`SUM`, and moved startup observers off the main thread.

### Changed
- **Always-Queued Auto-Sync** — every new photo, video, audio file, download, picked file, and edited photo enters the upload queue automatically (`MediaStore.Downloads` + `MediaStore.Files` triggers added); removed *"On phone (not queued)"* and *Clear Queue* from Dashboard overview.
- **Photos & Videos Only in `Albums`** — filtered both the album grid and opened album folders strictly to `IMAGE` and `VIDEO` (documents and music stay in `Files` and `Music`).
- **Collapsible Dropdown `Settings`** — removed folder-route cards from Settings and grouped all 8 remaining sections into compact, collapsed-by-default accordion rows with live 1-line summaries.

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

// CloudVault Web Companion Preview — Demo Data, Procedural SVG Artwork, & HybridStorageRouter port

const GB = 1024 * 1024 * 1024;
const MB = 1024 * 1024;

function svgDataUri(svg) {
  return "data:image/svg+xml;charset=UTF-8," + encodeURIComponent(svg.trim());
}

function makeArt(kind, seed = 0) {
  const scenes = {
    sunset: `
      <svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 640 420">
        <defs><linearGradient id="g" x1="0" y1="0" x2="0" y2="1"><stop offset="0" stop-color="#0b3c5d"/><stop offset="0.52" stop-color="#f29f05"/><stop offset="1" stop-color="#ffd84d"/></linearGradient></defs>
        <rect width="640" height="420" fill="url(#g)"/>
        <circle cx="430" cy="215" r="58" fill="#fff6cc"/>
        <path d="M0 290 Q140 215 290 280 T640 250 V420 H0Z" fill="#0d3b46"/>
        <path d="M0 325 Q210 275 420 330 T640 310 V420 H0Z" fill="#051c24"/>
        <rect x="0" y="348" width="640" height="72" fill="#021116" opacity="0.55"/>
        <ellipse cx="430" cy="370" rx="90" ry="7" fill="#ffd84d" opacity="0.55"/>
      </svg>`,
    coast: `
      <svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 640 420">
        <defs><linearGradient id="s" x1="0" y1="0" x2="1" y2="1"><stop offset="0" stop-color="#008b9a"/><stop offset="1" stop-color="#b2f0f7"/></linearGradient></defs>
        <rect width="640" height="420" fill="url(#s)"/>
        <circle cx="150" cy="95" r="38" fill="#fff6c2"/>
        <path d="M0 210 Q180 185 360 215 T640 200 V420 H0Z" fill="#006b7a"/>
        <path d="M0 265 Q160 245 340 275 T640 255 V420 H0Z" fill="#0284c7"/>
        <path d="M0 330 Q220 295 430 345 T640 315 V420 H0Z" fill="#e8d29c"/>
        <path d="M60 315 Q200 290 360 328" stroke="#fff" stroke-width="5" fill="none" opacity="0.7"/>
      </svg>`,
    mountains: `
      <svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 640 420">
        <defs><linearGradient id="m" x1="0" y1="0" x2="0" y2="1"><stop offset="0" stop-color="#09212a"/><stop offset="1" stop-color="#196678"/></linearGradient></defs>
        <rect width="640" height="420" fill="url(#m)"/>
        <circle cx="515" cy="90" r="24" fill="#e6f8fc" opacity="0.9"/>
        <polygon points="0,330 140,140 290,330" fill="#103d49"/>
        <polygon points="140,140 190,205 148,200 125,218" fill="#d9f3f8"/>
        <polygon points="180,350 355,115 540,350" fill="#0a2933"/>
        <polygon points="355,115 412,190 360,180 328,202" fill="#e9f9fc"/>
        <polygon points="410,360 560,195 660,360" fill="#071d24"/>
        <rect y="330" width="640" height="90" fill="#051318"/>
      </svg>`,
    city: `
      <svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 640 420">
        <defs><linearGradient id="c" x1="0" y1="0" x2="0" y2="1"><stop offset="0" stop-color="#06141d"/><stop offset="1" stop-color="#0e3c4a"/></linearGradient></defs>
        <rect width="640" height="420" fill="url(#c)"/>
        <rect x="40" y="160" width="76" height="260" fill="#0a2530"/>
        <rect x="132" y="105" width="90" height="315" fill="#0c2f3c"/>
        <rect x="242" y="185" width="70" height="235" fill="#09212b"/>
        <rect x="332" y="75" width="106" height="345" fill="#113c4b"/>
        <rect x="458" y="145" width="84" height="275" fill="#0b2833"/>
        <rect x="556" y="210" width="70" height="210" fill="#092029"/>
        <g fill="#ffd84d" opacity="0.85">
          <rect x="150" y="128" width="12" height="12"/><rect x="180" y="128" width="12" height="12"/><rect x="150" y="162" width="12" height="12"/>
          <rect x="355" y="102" width="14" height="14"/><rect x="392" y="102" width="14" height="14"/><rect x="355" y="140" width="14" height="14"/>
          <rect x="478" y="172" width="12" height="12"/><rect x="506" y="204" width="12" height="12"/>
        </g>
        <g fill="#2ce3f5" opacity="0.72">
          <rect x="58" y="190" width="10" height="10"/><rect x="86" y="220" width="10" height="10"/>
          <rect x="392" y="180" width="14" height="14"/><rect x="355" y="220" width="14" height="14"/>
          <rect x="260" y="215" width="10" height="10"/><rect x="285" y="245" width="10" height="10"/>
        </g>
      </svg>`,
    forest: `
      <svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 640 420">
        <defs><linearGradient id="f" x1="0" y1="0" x2="0" y2="1"><stop offset="0" stop-color="#b2f0f7"/><stop offset="1" stop-color="#0b6e6d"/></linearGradient></defs>
        <rect width="640" height="420" fill="url(#f)"/>
        <path d="M0 300 Q180 265 360 300 T640 285 V420 H0Z" fill="#094a48"/>
        <g fill="#063130">
          <polygon points="90,340 135,140 180,340"/><polygon points="180,350 235,110 290,350"/>
          <polygon points="310,360 365,160 420,360"/><polygon points="440,345 505,105 570,345"/>
        </g>
        <rect y="335" width="640" height="85" fill="#052122"/>
      </svg>`,
    receipt: `
      <svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 640 420">
        <rect width="640" height="420" fill="#e1f6fa"/>
        <rect x="190" y="36" width="260" height="348" rx="14" fill="#ffffff" stroke="#5fa6b5" stroke-width="3"/>
        <rect x="220" y="70" width="120" height="16" rx="4" fill="#008b9a"/>
        <rect x="220" y="110" width="200" height="10" rx="4" fill="#b4e2ec"/>
        <rect x="220" y="138" width="170" height="10" rx="4" fill="#b4e2ec"/>
        <rect x="220" y="166" width="190" height="10" rx="4" fill="#b4e2ec"/>
        <rect x="220" y="218" width="200" height="2" fill="#008b9a"/>
        <rect x="220" y="242" width="110" height="18" rx="4" fill="#e09f00"/>
        <circle cx="385" cy="306" r="28" fill="#b2f0f7"/>
        <path d="m372 306 9 9 18-19" fill="none" stroke="#005662" stroke-width="5" stroke-linecap="round" stroke-linejoin="round"/>
      </svg>`,
    studio: `
      <svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 640 420">
        <defs><linearGradient id="st" x1="0" y1="0" x2="1" y2="1"><stop offset="0" stop-color="#00363d"/><stop offset="1" stop-color="#008b9a"/></linearGradient></defs>
        <rect width="640" height="420" fill="url(#st)"/>
        <circle cx="320" cy="210" r="130" fill="none" stroke="#2ce3f5" stroke-width="4" opacity="0.5"/>
        <circle cx="320" cy="210" r="85" fill="none" stroke="#ffd84d" stroke-width="4" opacity="0.8"/>
        <polygon points="295,165 295,255 370,210" fill="#ffd84d"/>
      </svg>`,
    rawcam: `
      <svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 640 420">
        <defs><linearGradient id="rc" x1="0" y1="0" x2="1" y2="1"><stop offset="0" stop-color="#09212a"/><stop offset="1" stop-color="#0284c7"/></linearGradient></defs>
        <rect width="640" height="420" fill="url(#rc)"/>
        <path d="M120 320 L250 180 L345 265 L455 135 L540 320Z" fill="#2ce3f5" opacity="0.32"/>
        <text x="320" y="218" font-family="sans-serif" font-weight="800" font-size="68" fill="#ffd84d" text-anchor="middle">RAW</text>
        <text x="320" y="258" font-family="monospace" font-size="22" fill="#e6f8fc" text-anchor="middle">DNG • 14-BIT</text>
      </svg>`,
    whatsapp: `
      <svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 640 420">
        <defs><linearGradient id="wa" x1="0" y1="0" x2="1" y2="1"><stop offset="0" stop-color="#0b6e6d"/><stop offset="1" stop-color="#2ce3f5"/></linearGradient></defs>
        <rect width="640" height="420" fill="url(#wa)"/>
        <rect x="85" y="90" width="290" height="90" rx="22" fill="#ffffff" opacity="0.92"/>
        <rect x="260" y="220" width="300" height="96" rx="22" fill="#fff0b3" opacity="0.95"/>
        <rect x="115" y="120" width="180" height="12" rx="6" fill="#008b9a"/>
        <rect x="115" y="146" width="130" height="10" rx="5" fill="#b4e2ec"/>
        <rect x="290" y="252" width="205" height="12" rx="6" fill="#b88200"/>
        <rect x="290" y="278" width="140" height="10" rx="5" fill="#e09f00"/>
      </svg>`,
  };
  return svgDataUri(scenes[kind] || scenes.coast);
}

function createInitialState() {
  return {
    activeScreen: "gallery",
    galleryTab: "photos",
    timelineGrouping: "DAY",
    sourceFilter: "ALL",
    settings: {
      routingStrategy: "SMART_TIERED",
      tieredThresholdMb: 50,
      driveOverflowPercent: 90,
      maxConcurrentUploads: 2,
      wifiOnly: true,
      chargingOnly: false,
      pauseAllUploads: false,
      strictDeleteVerification: true,
      encryptionEnabled: true,
      uploadThumbnailsToCloud: true,
      autoSnapshotEnabled: true,
      lastSnapshotAt: "Dec 25, 23:40",
      googleClientId: "",
      googleClientSecretSet: false,
      telegramApiId: "",
      telegramChannel: "CloudVault Private Vault",
      themeMode: localStorage.getItem("cv-color-scheme") || "system",
    },
    accounts: [
      {
        id: 1,
        backendType: "GOOGLE_DRIVE",
        displayName: "Google Drive #1",
        accountIdentifier: "personal.demo@gmail.com",
        authMode: "OAUTH_CREDENTIAL_MANAGER",
        priority: 0,
        isEnabled: true,
        status: "ACTIVE",
        usedBytes: 9.8 * GB,
        appUsedBytes: 4.1 * GB,
        totalBytes: 15 * GB,
        capBytes: 14 * GB,
      },
      {
        id: 2,
        backendType: "GOOGLE_DRIVE",
        displayName: "Google Drive #2",
        accountIdentifier: "backup.demo@gmail.com",
        authMode: "BYO_REFRESH_TOKEN",
        priority: 1,
        isEnabled: true,
        status: "ACTIVE",
        usedBytes: 3.2 * GB,
        appUsedBytes: 2.9 * GB,
        totalBytes: 15 * GB,
        capBytes: 14 * GB,
      },
      {
        id: 3,
        backendType: "TELEGRAM",
        displayName: "Telegram Vault",
        accountIdentifier: "Private Channel • MTProto",
        authMode: "TDLIB_BYO",
        priority: 2,
        isEnabled: true,
        status: "ACTIVE",
        usedBytes: 18.6 * GB,
        appUsedBytes: 18.6 * GB,
        totalBytes: Number.MAX_SAFE_INTEGER,
        capBytes: null,
      },
    ],
    folderRoutes: [
      { folderKey: "whatsapp", displayName: "WhatsApp Media", preferredBackendType: "TELEGRAM", isEnabled: true },
      { folderKey: "camera", displayName: "DCIM / Camera", preferredBackendType: "AUTO", isEnabled: true },
      { folderKey: "screenshots", displayName: "Screenshots", preferredBackendType: "GOOGLE_DRIVE", isEnabled: true },
    ],
    files: [
      {
        id: 101,
        fileName: "IMG_20261225_1742.jpg",
        mimeType: "image/jpeg",
        category: "IMAGE",
        bucketName: "Camera",
        sizeBytes: 4.8 * MB,
        remoteSizeBytes: 4.8 * MB,
        dateLabelDay: "December 25, 2026",
        dateLabelMonth: "December 2026",
        exifTakenAt: "2026-12-25 17:42:11",
        width: 4000,
        height: 3000,
        gps: "28.6139° N, 77.2090° E",
        sha256: "9a3f881b44dc92e1c5711d0fa40e7198c24f88de01a9bb230829fe4c2d5e8a10",
        status: "UPLOADED",
        accountId: 2,
        provider: "GDRIVE_POOL",
        encrypted: false,
        localDeleted: false,
        thumb: makeArt("sunset"),
      },
      {
        id: 102,
        fileName: "VID_HOLIDAY_4K.mp4",
        mimeType: "video/mp4",
        category: "VIDEO",
        bucketName: "Camera",
        sizeBytes: 186 * MB,
        remoteSizeBytes: 186.1 * MB,
        dateLabelDay: "December 25, 2026",
        dateLabelMonth: "December 2026",
        exifTakenAt: "2026-12-25 15:18:04",
        width: 3840,
        height: 2160,
        durationMs: 134000,
        gps: "15.2993° N, 74.1240° E",
        sha256: "e1b8902dc711245b9a6f013e5d7041c244fa2b78a0e654bc119e3c42a6b7f301",
        status: "UPLOADED",
        accountId: 3,
        provider: "TELEGRAM",
        encrypted: true,
        localDeleted: true,
        thumb: makeArt("coast"),
      },
      {
        id: 103,
        fileName: "IMG_ALPINE_001.DNG",
        mimeType: "image/x-adobe-dng",
        category: "IMAGE",
        bucketName: "Camera",
        sizeBytes: 34.2 * MB,
        remoteSizeBytes: 34.24 * MB,
        dateLabelDay: "December 25, 2026",
        dateLabelMonth: "December 2026",
        exifTakenAt: "2026-12-25 07:05:51",
        width: 6000,
        height: 4000,
        gps: "32.2396° N, 77.1887° E",
        sha256: "f7c42009ab2e89d11417d9d821a09cf443652b8c1f098b32a7e5c623d14b211a",
        status: "UPLOADED",
        accountId: 3,
        provider: "TELEGRAM",
        encrypted: true,
        localDeleted: false,
        thumb: makeArt("rawcam"),
      },
      {
        id: 104,
        fileName: "CITY_NIGHT_WALK.jpg",
        mimeType: "image/jpeg",
        category: "IMAGE",
        bucketName: "Camera",
        sizeBytes: 6.1 * MB,
        remoteSizeBytes: 6.1 * MB,
        dateLabelDay: "December 22, 2026",
        dateLabelMonth: "December 2026",
        exifTakenAt: "2026-12-22 21:30:19",
        width: 4032,
        height: 3024,
        gps: "19.0760° N, 72.8777° E",
        sha256: "4b7c12a089d3e441239c5d87e910fa3b201c9d4e55a8f6732b19cd0e7a2f1584",
        status: "UPLOADED",
        accountId: 1,
        provider: "GDRIVE_POOL",
        encrypted: false,
        localDeleted: false,
        thumb: makeArt("city"),
      },
      {
        id: 105,
        fileName: "PINE_TRAIL_DRONE.mp4",
        mimeType: "video/mp4",
        category: "VIDEO",
        bucketName: "Camera",
        sizeBytes: 42 * MB,
        remoteSizeBytes: 42 * MB,
        dateLabelDay: "December 22, 2026",
        dateLabelMonth: "December 2026",
        exifTakenAt: "2026-12-22 10:11:42",
        width: 1920,
        height: 1080,
        durationMs: 68000,
        gps: "30.3165° N, 78.0322° E",
        sha256: "7a1d5e9c80b4f21234a5d6e7f8901b2c3d4e5f60718293a4b5c6d7e8f901a2b3",
        status: "UPLOADED",
        accountId: 2,
        provider: "GDRIVE_POOL",
        encrypted: false,
        localDeleted: true,
        thumb: makeArt("forest"),
      },
      {
        id: 106,
        fileName: "IMG_WA_20261220_09.jpg",
        mimeType: "image/jpeg",
        category: "IMAGE",
        bucketName: "WhatsApp Images",
        sizeBytes: 1.9 * MB,
        remoteSizeBytes: null,
        dateLabelDay: "December 20, 2026",
        dateLabelMonth: "December 2026",
        exifTakenAt: "2026-12-20 14:22:08",
        width: 1600,
        height: 1200,
        gps: "Unavailable",
        sha256: "1f9e8d7c6b5a40312233445566778899aabbccddeeff00112233445566778899",
        status: "PENDING",
        accountId: null,
        provider: "LOCAL",
        encrypted: false,
        localDeleted: false,
        bytesUploaded: 0,
        retryCount: 0,
        thumb: makeArt("whatsapp"),
      },
      {
        id: 107,
        fileName: "MISTY_PEAKS_PANORAMA.jpg",
        mimeType: "image/jpeg",
        category: "IMAGE",
        bucketName: "Camera",
        sizeBytes: 14.3 * MB,
        remoteSizeBytes: 14.1 * MB, // intentionally mismatched to showcase Safe Delete rejection!
        dateLabelDay: "November 28, 2026",
        dateLabelMonth: "November 2026",
        exifTakenAt: "2026-11-28 06:48:33",
        width: 8192,
        height: 3000,
        gps: "27.0410° N, 88.2663° E",
        sha256: "887766554433221100ffeeddccbbaa99887766554433221100ffeeddccbbaa99",
        status: "UPLOADED",
        accountId: 1,
        provider: "GDRIVE_POOL",
        encrypted: false,
        localDeleted: false,
        thumb: makeArt("mountains"),
      },
      {
        id: 108,
        fileName: "CONCERT_CLIP_1080P.mp4",
        mimeType: "video/mp4",
        category: "VIDEO",
        bucketName: "WhatsApp Video",
        sizeBytes: 76.4 * MB,
        remoteSizeBytes: null,
        dateLabelDay: "November 28, 2026",
        dateLabelMonth: "November 2026",
        exifTakenAt: "2026-11-28 22:03:12",
        width: 1920,
        height: 1080,
        durationMs: 92000,
        gps: "Unavailable",
        sha256: "3344556677889900aabbccddeeff11223344556677889900aabbccddeeff1122",
        status: "FAILED",
        accountId: 3,
        provider: "LOCAL",
        encrypted: false,
        localDeleted: false,
        bytesUploaded: 18 * MB,
        retryCount: 2,
        nextRetryInSec: 45,
        lastError: "FLOOD_WAIT_45 (Telegram rate limit backoff)",
        thumb: makeArt("studio"),
      },
      {
        id: 109,
        fileName: "RECEIPT_FLIGHT_DEL.pdf",
        mimeType: "application/pdf",
        category: "DOCUMENT",
        bucketName: "Documents",
        sizeBytes: 0.9 * MB,
        remoteSizeBytes: 0.92 * MB,
        dateLabelDay: "December 20, 2026",
        dateLabelMonth: "December 2026",
        exifTakenAt: "2026-12-20 09:14:00",
        sha256: "aabbccddeeff00112233445566778899a1b2c3d4e5f6a7b8c9d0e1f2a3b4c5d6",
        status: "UPLOADED",
        accountId: 2,
        provider: "GDRIVE_POOL",
        encrypted: true,
        localDeleted: false,
        thumb: makeArt("receipt"),
      },
      {
        id: 110,
        fileName: "cloudvault_snapshot_20261225.enc.json",
        mimeType: "application/json",
        category: "DOCUMENT",
        bucketName: "Backups",
        sizeBytes: 0.4 * MB,
        remoteSizeBytes: 0.42 * MB,
        dateLabelDay: "December 25, 2026",
        dateLabelMonth: "December 2026",
        exifTakenAt: "2026-12-25 23:40:00",
        sha256: "f0e1d2c3b4a5968778695a4b3c2d1e0ff0e1d2c3b4a5968778695a4b3c2d1e0f",
        status: "UPLOADED",
        accountId: 2,
        provider: "GDRIVE_POOL",
        encrypted: true,
        localDeleted: true,
        thumb: makeArt("receipt"),
      },
      {
        id: 111,
        fileName: "tax_invoice_december.pdf",
        mimeType: "application/pdf",
        category: "DOCUMENT",
        bucketName: "Downloads",
        sizeBytes: 1.6 * MB,
        remoteSizeBytes: null,
        dateLabelDay: "December 22, 2026",
        dateLabelMonth: "December 2026",
        exifTakenAt: "2026-12-22 12:04:00",
        sha256: "11223344aabbccdd55667788eeff001199887766554433221100aabbccddeeff",
        status: "PENDING",
        accountId: null,
        provider: "LOCAL",
        encrypted: false,
        localDeleted: false,
        bytesUploaded: 0,
        retryCount: 0,
        thumb: makeArt("receipt"),
      },
      {
        id: 201,
        fileName: "Cyan Horizon (Ambient).flac",
        artist: "CloudVault Demo Synth",
        mimeType: "audio/flac",
        category: "AUDIO",
        bucketName: "Music",
        sizeBytes: 24.5 * MB,
        remoteSizeBytes: 24.5 * MB,
        durationMs: 214000,
        freq: 261.63,
        status: "UPLOADED",
        accountId: 2,
        provider: "GDRIVE_POOL",
        encrypted: false,
        localDeleted: false,
        sha256: "5544332211aa22bb33cc44dd55ee66ff7788990011223344556677889900aabb",
      },
      {
        id: 202,
        fileName: "Midnight Monsoon Loop.mp3",
        artist: "Field Recordings",
        mimeType: "audio/mpeg",
        category: "AUDIO",
        bucketName: "Music",
        sizeBytes: 8.4 * MB,
        remoteSizeBytes: 8.4 * MB,
        durationMs: 185000,
        freq: 329.63,
        status: "UPLOADED",
        accountId: 1,
        provider: "GDRIVE_POOL",
        encrypted: false,
        localDeleted: true,
        sha256: "665544332211aa22bb33cc44dd55ee66ff7788990011223344556677889900cc",
      },
      {
        id: 203,
        fileName: "Podcast_Cloud_Architecture.m4a",
        artist: "Systems Weekly",
        mimeType: "audio/mp4",
        category: "AUDIO",
        bucketName: "WhatsApp Audio",
        sizeBytes: 62.1 * MB,
        remoteSizeBytes: 62.15 * MB,
        durationMs: 1920000,
        freq: 392.0,
        status: "UPLOADED",
        accountId: 3,
        provider: "TELEGRAM",
        encrypted: true,
        localDeleted: true,
        sha256: "77665544332211aa22bb33cc44dd55ee66ff77889900112233445566778899dd",
      },
    ],
  };
}

function formatBytes(bytes) {
  if (!Number.isFinite(bytes) || bytes < 0) return "0 B";
  if (bytes >= GB) return `${(bytes / GB).toFixed(bytes >= 10 * GB ? 1 : 2)} GB`;
  if (bytes >= MB) return `${(bytes / MB).toFixed(bytes >= 100 * MB ? 0 : 1)} MB`;
  if (bytes >= 1024) return `${(bytes / 1024).toFixed(0)} KB`;
  return `${Math.round(bytes)} B`;
}

function formatDuration(ms) {
  if (!ms) return "";
  const totalSec = Math.round(ms / 1000);
  const m = Math.floor(totalSec / 60);
  const s = totalSec % 60;
  return `${m}:${String(s).padStart(2, "0")}`;
}

function remainingEffectiveBytes(acc) {
  const quotaRem = acc.totalBytes === Number.MAX_SAFE_INTEGER
    ? Number.MAX_SAFE_INTEGER
    : Math.max(0, acc.totalBytes - acc.usedBytes);
  const capRem = acc.capBytes != null
    ? Math.max(0, acc.capBytes - Math.max(acc.usedBytes, acc.appUsedBytes))
    : Number.MAX_SAFE_INTEGER;
  return Math.min(quotaRem, capRem);
}

function computeDrivePoolSummary(accounts) {
  const healthyDrives = accounts.filter(a => a.backendType === "GOOGLE_DRIVE" && a.isEnabled && a.status === "ACTIVE");
  if (!healthyDrives.length) return { accountCount: 0, totalBytes: 0, usedBytes: 0, effectiveCapBytes: 0, freeBytes: 0, utilizationRatio: 1 };
  let totalBytes = 0, usedBytes = 0, capBytes = 0, freeBytes = 0;
  for (const a of healthyDrives) {
    totalBytes += a.totalBytes;
    capBytes += Math.min(a.capBytes ?? a.totalBytes, a.totalBytes);
    usedBytes += Math.max(a.usedBytes, a.appUsedBytes);
    freeBytes += remainingEffectiveBytes(a);
  }
  const denom = capBytes || totalBytes;
  return {
    accountCount: healthyDrives.length,
    totalBytes,
    usedBytes,
    effectiveCapBytes: denom,
    freeBytes,
    utilizationRatio: denom > 0 ? Math.min(1, usedBytes / denom) : 0,
  };
}

function isRawMedia(fileName, mimeType = "") {
  const ext = (fileName.split(".").pop() || "").toLowerCase();
  return ["dng", "raw", "cr2", "cr3", "nef", "arw", "orf", "rw2", "raf", "srw"].includes(ext) ||
    mimeType.toLowerCase().includes("raw") || mimeType.toLowerCase().includes("dng");
}

function selectDestination(state, req) {
  const eligible = state.accounts.filter(a => a.isEnabled && a.status === "ACTIVE" && req.sizeBytes <= remainingEffectiveBytes(a));
  if (!eligible.length) return null;

  const byMostFree = (list) => [...list].sort((a, b) => remainingEffectiveBytes(b) - remainingEffectiveBytes(a) || a.priority - b.priority || a.id - b.id)[0] || null;
  const byPriority = (list) => [...list].sort((a, b) => a.priority - b.priority || remainingEffectiveBytes(b) - remainingEffectiveBytes(a) || a.id - b.id)[0] || null;

  if (req.preferredBackendType && req.preferredBackendType !== "AUTO") {
    const matches = eligible.filter(a => a.backendType === req.preferredBackendType);
    if (matches.length) {
      const picked = state.settings.routingStrategy === "PRIORITY" ? byPriority(matches) : byMostFree(matches);
      return { account: picked, reason: `Per-folder override → ${req.preferredBackendType}` };
    }
  }

  if (state.settings.routingStrategy === "PRIORITY") {
    return { account: byPriority(eligible), reason: "Selected by PRIORITY order" };
  }
  if (state.settings.routingStrategy === "MOST_FREE_SPACE") {
    return { account: byMostFree(eligible), reason: "Selected by MOST_FREE_SPACE" };
  }

  const drives = eligible.filter(a => a.backendType === "GOOGLE_DRIVE");
  const telegrams = eligible.filter(a => a.backendType === "TELEGRAM");
  const pool = computeDrivePoolSummary(state.accounts);

  if (req.isThumbnail || req.isMetadataBackup) {
    const d = byMostFree(drives) || byMostFree(telegrams);
    return d ? { account: d, reason: "Low-latency Google Drive pool for thumbnail/metadata" } : null;
  }

  const thresholdBytes = state.settings.tieredThresholdMb * MB;
  const overflowRatio = state.settings.driveOverflowPercent / 100;
  const raw = isRawMedia(req.fileName, req.mimeType);
  const big = req.sizeBytes > thresholdBytes;
  const nearFull = pool.accountCount > 0 && pool.utilizationRatio >= overflowRatio;

  if (raw || big || nearFull) {
    const why = raw
      ? "RAW media routed to Telegram unlimited vault"
      : big
        ? `File exceeds ${state.settings.tieredThresholdMb} MB threshold → Telegram`
        : `Drive pool ≥ ${state.settings.driveOverflowPercent}% full → overflow to Telegram`;
    const tg = byMostFree(telegrams);
    if (tg) return { account: tg, reason: why };
    const fallback = byMostFree(drives);
    return fallback ? { account: fallback, reason: `${why} (fallback to Drive pool)` } : null;
  }

  const drive = byMostFree(drives);
  if (drive) return { account: drive, reason: `Standard media ≤ ${state.settings.tieredThresholdMb} MB → most free Drive account` };
  const tg = byMostFree(telegrams);
  return tg ? { account: tg, reason: "No Drive account available → Telegram" } : null;
}

window.CVData = {
  GB, MB, makeArt, createInitialState, formatBytes, formatDuration,
  remainingEffectiveBytes, computeDrivePoolSummary, isRawMedia, selectDestination,
};

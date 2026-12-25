import fs from "node:fs";
import os from "node:os";
import path from "node:path";
import {
  sha256File, encryptFileChunked, decryptFileChunked,
  encryptBufferChunked, decryptBufferChunked,
} from "./crypto.js";
import { matchFolderRoute, selectDestination } from "./router.js";
import { DriveApiError } from "./gdrive.js";
import { parseFloodWaitSeconds } from "./telegram.js";

const MIME_MAP = {
  jpg: "image/jpeg", jpeg: "image/jpeg", png: "image/png", webp: "image/webp", gif: "image/gif",
  heic: "image/heic", dng: "image/x-adobe-dng", raw: "application/octet-stream", cr2: "image/x-canon-cr2",
  mp4: "video/mp4", mkv: "video/x-matroska", mov: "video/quicktime", webm: "video/webm", avi: "video/x-msvideo",
  mp3: "audio/mpeg", flac: "audio/flac", wav: "audio/wav", m4a: "audio/mp4", ogg: "audio/ogg", opus: "audio/opus",
  pdf: "application/pdf", txt: "text/plain", zip: "application/zip", json: "application/json", apk: "application/vnd.android.package-archive",
};

export function inferMime(fileName, fallback = "application/octet-stream") {
  const ext = String(fileName).split(".").pop().toLowerCase();
  return MIME_MAP[ext] || fallback;
}

export function inferCategory(mimeType, fileName = "") {
  const m = String(mimeType).toLowerCase();
  const ext = String(fileName).split(".").pop().toLowerCase();
  if (m.startsWith("image/") || ["dng", "raw", "cr2", "cr3", "nef", "arw"].includes(ext)) return "IMAGE";
  if (m.startsWith("video/")) return "VIDEO";
  if (m.startsWith("audio/")) return "AUDIO";
  return "DOCUMENT";
}

function expandHome(p) {
  if (!p) return "";
  if (p === "~") return os.homedir();
  if (p.startsWith("~/")) return path.join(os.homedir(), p.slice(2));
  return p;
}

export function createSyncEngine({ store, gdrive, telegram, dataDir, emit }) {
  const uploadsDir = path.join(dataDir, "uploads");
  const cacheDir = path.join(dataDir, "cache");
  fs.mkdirSync(uploadsDir, { recursive: true });
  fs.mkdirSync(cacheDir, { recursive: true });

  let running = false;

  async function ingestFile({ filePath, fileName, mimeType, bucketName = "Uploads", localManaged = false }) {
    const stat = fs.statSync(filePath);
    const sha256 = await sha256File(filePath);
    const existing = store.findFileBySha256(sha256);
    if (existing) {
      if (localManaged && filePath !== existing.localPath) {
        try { fs.unlinkSync(filePath); } catch (_) {}
      }
      return { duplicate: true, record: existing };
    }
    const resolvedMime = mimeType || inferMime(fileName);
    const rec = store.insertFile({
      fileName,
      mimeType: resolvedMime,
      category: inferCategory(resolvedMime, fileName),
      bucketName,
      localPath: path.resolve(filePath),
      localManaged,
      sizeBytes: stat.size,
      sha256,
      createdAtMillis: Date.now(),
      dateModifiedMillis: stat.mtimeMs || Date.now(),
      status: "PENDING",
    });
    emit?.("queue", { type: "enqueued", fileId: rec.id, fileName });
    return { duplicate: false, record: rec };
  }

  async function scanWatchFolders() {
    const folders = store.getSettingsPublic().watchFolders || [];
    let scanned = 0;
    let added = 0;
    let duplicates = 0;
    const errors = [];

    for (const rawFolder of folders) {
      const resolved = expandHome(rawFolder);
      if (!fs.existsSync(resolved) || !fs.statSync(resolved).isDirectory()) {
        errors.push(`Folder not found: ${rawFolder}`);
        continue;
      }
      const bucketName = path.basename(resolved);
      const entries = fs.readdirSync(resolved, { withFileTypes: true });
      for (const entry of entries) {
        if (!entry.isFile() || entry.name.startsWith(".")) continue;
        const full = path.join(resolved, entry.name);
        scanned++;
        try {
          const res = await ingestFile({
            filePath: full,
            fileName: entry.name,
            bucketName,
            localManaged: false, // Never delete user's original folder files outside data/uploads/
          });
          if (res.duplicate) duplicates++;
          else added++;
        } catch (err) {
          errors.push(`${entry.name}: ${err.message}`);
        }
      }
    }
    return { scanned, added, duplicates, errors };
  }

  async function processQueue({ ignoreBackoff = false } = {}) {
    if (running) return { alreadyRunning: true };
    const settings = store.getSettingsPublic();
    if (settings.pauseAllUploads) return { skippedPaused: true, attempted: 0, succeeded: 0, failed: 0 };

    const now = Date.now();
    const queueMap = new Map(store.listQueue().map((q) => [q.assetId, q]));
    const candidates = store.listFiles().filter((f) => {
      if (f.status !== "PENDING" && f.status !== "FAILED") return false;
      const q = queueMap.get(f.id);
      if (!q || ignoreBackoff) return true;
      return Number(q.nextRetryAt || 0) <= now;
    });

    if (!candidates.length) return { attempted: 0, succeeded: 0, failed: 0 };

    running = true;
    let succeeded = 0;
    let failed = 0;
    const concurrency = Math.max(1, Math.min(4, Number(settings.maxConcurrentUploads || 2)));
    const pool = [...candidates];

    try {
      emit?.("queue", { type: "batch_start", count: candidates.length, concurrency });
      const workers = Array.from({ length: Math.min(concurrency, pool.length) }, async () => {
        while (pool.length > 0) {
          if (store.getSettingsPublic().pauseAllUploads) break;
          const item = pool.shift();
          const ok = await uploadOne(item);
          if (ok) succeeded++;
          else failed++;
        }
      });
      await Promise.all(workers);

      if (succeeded > 0 && store.getSettingsPublic().autoSnapshotEnabled) {
        await uploadSnapshotToCloud().catch(() => {});
      }
    } finally {
      running = false;
      emit?.("queue", { type: "batch_done", succeeded, failed });
    }
    return { attempted: candidates.length, succeeded, failed };
  }

  async function uploadOne(record) {
    const settings = store.getSettingsPublic();
    const accounts = store.listAccounts(false);
    const routes = store.listFolderRoutes();
    const matchedRoute = matchFolderRoute(routes, record.bucketName, record.localPath);

    const decision = selectDestination({
      accounts,
      routes,
      settings,
      request: {
        fileName: record.fileName,
        mimeType: record.mimeType,
        sizeBytes: record.sizeBytes,
        preferredBackendType: matchedRoute?.preferredBackendType || null,
      },
    });

    if (!decision) {
      const msg = "No eligible healthy Google Drive or Telegram account connected";
      store.markFileFailed(record.id, msg, Date.now() + 60_000, "AUTO");
      emit?.("queue", { type: "failed", fileId: record.id, error: msg });
      return false;
    }

    if (!record.localPath || !fs.existsSync(record.localPath)) {
      const msg = "Local source file no longer exists on disk";
      store.markFileFailed(record.id, msg, Date.now() + 300_000, decision.primaryProvider);
      emit?.("queue", { type: "failed", fileId: record.id, error: msg });
      return false;
    }

    const dest = decision.account;
    store.updateFileProgress(record.id, "UPLOADING", 0, dest.id);
    emit?.("queue", { type: "progress", fileId: record.id, status: "UPLOADING", bytesUploaded: 0, sizeBytes: record.sizeBytes, accountId: dest.id, reason: decision.reason });

    let encTempPath = null;
    let uploadPath = record.localPath;
    let uploadName = record.fileName;
    let uploadMime = record.mimeType;
    let encryptionIv = null;
    let encryptionMetadata = null;

    try {
      if (settings.encryptionEnabled) {
        encTempPath = path.join(cacheDir, `enc_${record.id}_${Date.now()}.cvenc`);
        const meta = await encryptFileChunked(record.localPath, encTempPath, store.getPayloadKey());
        uploadPath = encTempPath;
        uploadName = `${record.fileName}.cvenc`;
        uploadMime = "application/octet-stream";
        encryptionIv = meta.baseNonceB64;
        encryptionMetadata = JSON.stringify(meta);
      }

      const onProgress = (done, total) => {
        store.updateFileProgress(record.id, "UPLOADING", done, dest.id);
        emit?.("queue", { type: "progress", fileId: record.id, status: "UPLOADING", bytesUploaded: done, sizeBytes: total || record.sizeBytes, accountId: dest.id });
      };

      const res = dest.backendType === "GOOGLE_DRIVE"
        ? await gdrive.uploadFileResumable({
          accountId: dest.id, filePath: uploadPath, fileName: uploadName, mimeType: uploadMime, folderPath: "CloudVault", onProgress,
        })
        : await telegram.uploadFile({
          accountId: dest.id, filePath: uploadPath, fileName: uploadName, mimeType: uploadMime, onProgress,
        });

      store.markFileUploaded(record.id, {
        accountId: dest.id,
        primaryProvider: decision.primaryProvider,
        remoteId: res.remoteId,
        remoteMetadata: res.remoteMetadata,
        remoteSizeBytes: res.remoteSizeBytes,
        encryptionIv,
        encryptionMetadata,
      });
      store.incrementAccountUsage(dest.id, res.remoteSizeBytes || record.sizeBytes);
      emit?.("queue", { type: "uploaded", fileId: record.id, accountId: dest.id, primaryProvider: decision.primaryProvider });
      return true;
    } catch (err) {
      const waitSec = parseFloodWaitSeconds(err);
      const retryAfterMs = err instanceof DriveApiError && err.retryAfterMs ? err.retryAfterMs : null;
      const delayMs = waitSec ? waitSec * 1000 : (retryAfterMs || Math.min(30_000 * (2 ** (record.retryCount || 0)), 3_600_000));
      if (err instanceof DriveApiError && err.isRateLimited) {
        store.updateAccountPatch(dest.id, { status: "RATE_LIMITED", rateLimitedUntilMillis: Date.now() + delayMs });
      } else if (err instanceof DriveApiError && err.isAuthExpired) {
        store.updateAccountPatch(dest.id, { status: "AUTH_EXPIRED", rateLimitedUntilMillis: null });
      }
      store.markFileFailed(record.id, err.message, Date.now() + delayMs, decision.primaryProvider);
      emit?.("queue", { type: "failed", fileId: record.id, error: err.message });
      return false;
    } finally {
      if (encTempPath && fs.existsSync(encTempPath)) {
        try { fs.unlinkSync(encTempPath); } catch (_) {}
      }
    }
  }

  /** Downloads & decrypts an encrypted remote file into cache for playback/download/verify. */
  async function ensureDecryptedCache(record) {
    const outPath = path.join(cacheDir, `dec_${record.id}_${record.sha256.slice(0, 12)}`);
    if (fs.existsSync(outPath) && fs.statSync(outPath).size === record.sizeBytes) return outPath;

    const acc = store.getAccount(record.targetAccountId, false);
    if (!acc) throw new Error("Source account no longer connected");

    const encPath = path.join(cacheDir, `dl_${record.id}_${Date.now()}.tmp`);
    try {
      if (acc.backendType === "GOOGLE_DRIVE") {
        await gdrive.downloadToFile({ accountId: acc.id, fileId: record.remoteId, destPath: encPath });
      } else {
        await telegram.downloadToFile({ accountId: acc.id, remoteId: record.remoteId, destPath: encPath });
      }
      if (record.encryptionMetadata) {
        await decryptFileChunked(encPath, outPath, store.getPayloadKey(), record.encryptionMetadata);
      } else {
        fs.renameSync(encPath, outPath);
      }
      return outPath;
    } finally {
      if (fs.existsSync(encPath)) {
        try { fs.unlinkSync(encPath); } catch (_) {}
      }
    }
  }

  async function verifyAndFreeSpace({ strictMode = true, dryRun = false } = {}) {
    const candidates = store.listFiles().filter((f) => !f.localDeleted && f.localManaged && f.localPath && fs.existsSync(f.localPath));
    const verified = [];
    const rejected = [];

    for (const f of candidates) {
      if (f.status !== "UPLOADED") { rejected.push({ id: f.id, fileName: f.fileName, reason: `Status is ${f.status}` }); continue; }
      if (!f.remoteId || !f.targetAccountId) { rejected.push({ id: f.id, fileName: f.fileName, reason: "Missing remote reference" }); continue; }
      const expectedRemote = f.encryptionMetadata ? JSON.parse(f.encryptionMetadata).encryptedSizeBytes : f.sizeBytes;
      if (f.remoteSizeBytes == null || Number(f.remoteSizeBytes) !== Number(expectedRemote)) {
        rejected.push({ id: f.id, fileName: f.fileName, reason: `Size mismatch (remote ${f.remoteSizeBytes} vs expected ${expectedRemote})` });
        continue;
      }

      if (strictMode) {
        let probePath = null;
        try {
          probePath = await ensureDecryptedCache(f);
          const actualSha = await sha256File(probePath);
          if (actualSha.toLowerCase() !== f.sha256.toLowerCase()) {
            rejected.push({ id: f.id, fileName: f.fileName, reason: "Strict mode SHA-256 mismatch" });
            continue;
          }
        } catch (err) {
          rejected.push({ id: f.id, fileName: f.fileName, reason: `Strict download/decrypt failed: ${err.message}` });
          continue;
        }
      }
      verified.push(f);
    }

    let freedCount = 0;
    let freedBytes = 0;
    if (!dryRun) {
      const safeRoot = path.resolve(uploadsDir);
      for (const f of verified) {
        const resolved = path.resolve(f.localPath);
        if (resolved.startsWith(safeRoot + path.sep) && fs.existsSync(resolved)) {
          fs.unlinkSync(resolved);
          store.markLocalDeleted(f.id);
          freedCount++;
          freedBytes += f.sizeBytes;
        }
      }
    }

    return {
      strictMode,
      dryRun,
      verified: verified.map((f) => ({ id: f.id, fileName: f.fileName, sizeBytes: f.sizeBytes })),
      rejected,
      freedCount,
      freedBytes,
    };
  }

  function buildSnapshot() {
    return {
      schemaVersion: 3,
      exportedAtMillis: Date.now(),
      accounts: store.listAccounts(false).map(({ id, backendType, displayName, accountIdentifier, priority, capBytes, channelId }) => ({
        id, backendType, displayName, accountIdentifier, priority, capBytes, channelId,
      })),
      files: store.listFiles().map((f) => ({
        fileName: f.fileName, mimeType: f.mimeType, category: f.category, bucketName: f.bucketName,
        sizeBytes: f.sizeBytes, sha256: f.sha256, status: f.status, targetAccountId: f.targetAccountId,
        primaryProvider: f.primaryProvider, remoteId: f.remoteId, remoteMetadata: f.remoteMetadata,
        remoteSizeBytes: f.remoteSizeBytes, encryptionIv: f.encryptionIv, encryptionMetadata: f.encryptionMetadata,
      })),
      folderRoutes: store.listFolderRoutes(),
    };
  }

  function exportEncryptedSnapshotEnvelope() {
    const raw = Buffer.from(JSON.stringify(buildSnapshot()), "utf8");
    const { metadata, cipherBuf } = encryptBufferChunked(raw, store.getPayloadKey());
    return { encryptionMeta: metadata, payloadBase64: cipherBuf.toString("base64") };
  }

  async function uploadSnapshotToCloud() {
    const envelope = exportEncryptedSnapshotEnvelope();
    const tmp = path.join(cacheDir, `snapshot_${Date.now()}.enc.json`);
    fs.writeFileSync(tmp, JSON.stringify(envelope));
    try {
      const decision = selectDestination({
        accounts: store.listAccounts(false),
        settings: store.getSettingsPublic(),
        request: { fileName: path.basename(tmp), mimeType: "application/json", sizeBytes: fs.statSync(tmp).size, isMetadataBackup: true },
      });
      if (!decision) throw new Error("No healthy storage account available for snapshot backup");

      const uploaded = decision.account.backendType === "GOOGLE_DRIVE"
        ? await gdrive.uploadFileResumable({
          accountId: decision.account.id,
          filePath: tmp,
          fileName: `cloudvault_snapshot_${Date.now()}.enc.json`,
          mimeType: "application/json",
          folderPath: "CloudVault/backups",
        })
        : await telegram.uploadFile({
          accountId: decision.account.id,
          filePath: tmp,
          fileName: `cloudvault_snapshot_${Date.now()}.enc.json`,
          mimeType: "application/json",
        });

      const ref = `${decision.account.id}:${uploaded.remoteId}`;
      store.setRawSetting("lastSnapshotAtMillis", String(Date.now()));
      store.setRawSetting("lastSnapshotRemoteRef", ref);
      return { ref, account: decision.account.displayName };
    } finally {
      if (fs.existsSync(tmp)) fs.unlinkSync(tmp);
    }
  }

  function restoreSnapshotEnvelope(envelope) {
    const cipherBuf = Buffer.from(envelope.payloadBase64, "base64");
    const plain = decryptBufferChunked(cipherBuf, store.getPayloadKey(), envelope.encryptionMeta);
    const snapshot = JSON.parse(plain.toString("utf8"));
    let restored = 0;
    for (const f of snapshot.files || []) {
      if (store.findFileBySha256(f.sha256)) continue;
      store.insertFile({ ...f, localPath: null, localManaged: false, localDeleted: true });
      restored++;
    }
    for (const r of snapshot.folderRoutes || []) store.upsertFolderRoute(r);
    return { restoredFiles: restored, totalInSnapshot: (snapshot.files || []).length };
  }

  return {
    uploadsDir, cacheDir, ingestFile, scanWatchFolders,
    processQueue, ensureDecryptedCache, verifyAndFreeSpace,
    buildSnapshot, exportEncryptedSnapshotEnvelope, uploadSnapshotToCloud, restoreSnapshotEnvelope,
  };
}

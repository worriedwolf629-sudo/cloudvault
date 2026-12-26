import { DatabaseSync } from "node:sqlite";
import fs from "node:fs";
import path from "node:path";
import crypto from "node:crypto";
import { ensureMasterKey, deriveKeyFromPassphrase, sealSecret, openSecret } from "./crypto.js";

export const DEFAULT_DRIVE_CAP_BYTES = 13 * 1024 * 1024 * 1024;

export function createStore(dataDir) {
  fs.mkdirSync(dataDir, { recursive: true });
  const masterKey = ensureMasterKey(dataDir);
  const dbPath = path.join(dataDir, "cloudvault.sqlite");
  const db = new DatabaseSync(dbPath);
  db.exec("PRAGMA journal_mode = WAL;");
  db.exec("PRAGMA foreign_keys = ON;");

  db.exec(`
    CREATE TABLE IF NOT EXISTS app_settings (
      key TEXT PRIMARY KEY,
      value TEXT NOT NULL
    );

    CREATE TABLE IF NOT EXISTS backend_accounts (
      id INTEGER PRIMARY KEY AUTOINCREMENT,
      backendType TEXT NOT NULL,
      displayName TEXT NOT NULL,
      accountIdentifier TEXT NOT NULL,
      authMode TEXT NOT NULL DEFAULT 'OAUTH_WEB',
      encryptedCredentials TEXT,
      priority INTEGER NOT NULL DEFAULT 0,
      isEnabled INTEGER NOT NULL DEFAULT 1,
      isAuthenticated INTEGER NOT NULL DEFAULT 1,
      status TEXT NOT NULL DEFAULT 'ACTIVE',
      rateLimitedUntilMillis INTEGER,
      usedBytes INTEGER NOT NULL DEFAULT 0,
      totalBytes INTEGER NOT NULL DEFAULT 0,
      appUsedBytes INTEGER NOT NULL DEFAULT 0,
      capBytes INTEGER,
      channelId TEXT,
      channelAccessHash TEXT,
      lastQuotaSyncAt INTEGER,
      createdAtMillis INTEGER NOT NULL
    );

    CREATE TABLE IF NOT EXISTS file_records (
      id INTEGER PRIMARY KEY AUTOINCREMENT,
      fileName TEXT NOT NULL,
      mimeType TEXT NOT NULL,
      category TEXT NOT NULL,
      bucketName TEXT,
      localPath TEXT,
      localManaged INTEGER NOT NULL DEFAULT 0,
      sizeBytes INTEGER NOT NULL,
      sha256 TEXT NOT NULL UNIQUE,
      createdAtMillis INTEGER NOT NULL,
      dateModifiedMillis INTEGER NOT NULL,
      status TEXT NOT NULL DEFAULT 'PENDING',
      bytesUploaded INTEGER NOT NULL DEFAULT 0,
      targetAccountId INTEGER,
      primaryProvider TEXT,
      remoteId TEXT,
      remoteMetadata TEXT,
      remoteSizeBytes INTEGER,
      localDeleted INTEGER NOT NULL DEFAULT 0,
      thumbnailLocalPath TEXT,
      thumbnailRemoteRef TEXT,
      encryptionIv TEXT,
      encryptionMetadata TEXT,
      retryCount INTEGER NOT NULL DEFAULT 0,
      lastError TEXT,
      updatedAtMillis INTEGER NOT NULL
    );

    CREATE TABLE IF NOT EXISTS sync_queue (
      id INTEGER PRIMARY KEY AUTOINCREMENT,
      assetId INTEGER NOT NULL UNIQUE,
      targetProvider TEXT NOT NULL DEFAULT 'AUTO',
      retryCount INTEGER NOT NULL DEFAULT 0,
      nextRetryAt INTEGER NOT NULL DEFAULT 0,
      lastError TEXT,
      priority INTEGER NOT NULL DEFAULT 10,
      createdAtMillis INTEGER NOT NULL
    );

    CREATE TABLE IF NOT EXISTS folder_routes (
      folderKey TEXT PRIMARY KEY,
      displayName TEXT NOT NULL,
      preferredBackendType TEXT,
      isEnabled INTEGER NOT NULL DEFAULT 1
    );

    CREATE TABLE IF NOT EXISTS screenshot_index (
      asset_id INTEGER PRIMARY KEY,
      category TEXT NOT NULL DEFAULT 'other',
      manual_override INTEGER NOT NULL DEFAULT 0,
      ocr_text TEXT NOT NULL DEFAULT '',
      user_note TEXT NOT NULL DEFAULT '',
      ocr_status TEXT NOT NULL DEFAULT 'PENDING',
      captured_at INTEGER NOT NULL,
      indexed_at INTEGER,
      FOREIGN KEY (asset_id) REFERENCES file_records(id) ON DELETE CASCADE
    );

    CREATE INDEX IF NOT EXISTS idx_screenshot_category ON screenshot_index(category);
    CREATE INDEX IF NOT EXISTS idx_screenshot_captured ON screenshot_index(captured_at DESC);
    CREATE INDEX IF NOT EXISTS idx_screenshot_status ON screenshot_index(ocr_status);

    CREATE VIRTUAL TABLE IF NOT EXISTS screenshot_fts USING fts5(
      asset_id UNINDEXED,
      ocr_text,
      user_note,
      file_name,
      category
    );

    CREATE TRIGGER IF NOT EXISTS trg_screenshot_ai AFTER INSERT ON screenshot_index BEGIN
      INSERT INTO screenshot_fts(asset_id, ocr_text, user_note, file_name, category)
      SELECT NEW.asset_id, NEW.ocr_text, NEW.user_note, COALESCE(f.fileName, ''), NEW.category
      FROM file_records f WHERE f.id = NEW.asset_id;
    END;

    CREATE TRIGGER IF NOT EXISTS trg_screenshot_au AFTER UPDATE OF ocr_text, user_note, category ON screenshot_index BEGIN
      DELETE FROM screenshot_fts WHERE asset_id = OLD.asset_id;
      INSERT INTO screenshot_fts(asset_id, ocr_text, user_note, file_name, category)
      SELECT NEW.asset_id, NEW.ocr_text, NEW.user_note, COALESCE(f.fileName, ''), NEW.category
      FROM file_records f WHERE f.id = NEW.asset_id;
    END;

    CREATE TRIGGER IF NOT EXISTS trg_screenshot_ad AFTER DELETE ON screenshot_index BEGIN
      DELETE FROM screenshot_fts WHERE asset_id = OLD.asset_id;
    END;

    CREATE TRIGGER IF NOT EXISTS trg_file_records_rename_fts AFTER UPDATE OF fileName ON file_records
    WHEN EXISTS (SELECT 1 FROM screenshot_index s WHERE s.asset_id = NEW.id)
    BEGIN
      DELETE FROM screenshot_fts WHERE asset_id = NEW.id;
      INSERT INTO screenshot_fts(asset_id, ocr_text, user_note, file_name, category)
      SELECT s.asset_id, s.ocr_text, s.user_note, NEW.fileName, s.category
      FROM screenshot_index s WHERE s.asset_id = NEW.id;
    END;
  `);

  const defaults = {
    routingStrategy: "SMART_TIERED",
    tieredThresholdMb: "50",
    driveOverflowPercent: "90",
    maxConcurrentUploads: "2",
    pauseAllUploads: "false",
    strictDeleteVerification: "true",
    encryptionEnabled: "false",
    uploadThumbnailsToCloud: "true",
    autoSnapshotEnabled: "false",
    lastSnapshotAtMillis: "0",
    lastSnapshotRemoteRef: "",
    googleClientId: "",
    googleClientSecretEnc: "",
    telegramApiId: "0",
    telegramApiHashEnc: "",
    watchFoldersJson: "[]",
    dekEnc: "",
    dekSaltB64: "",
    geminiApiKeyEnc: "",
  };

  const insertDefault = db.prepare("INSERT OR IGNORE INTO app_settings (key, value) VALUES (?, ?)");
  for (const [k, v] of Object.entries(defaults)) insertDefault.run(k, v);

  // Seed default folder routes if empty
  const routeCount = db.prepare("SELECT COUNT(*) AS c FROM folder_routes").get().c;
  if (routeCount === 0) {
    const ins = db.prepare("INSERT OR IGNORE INTO folder_routes (folderKey, displayName, preferredBackendType, isEnabled) VALUES (?, ?, ?, 1)");
    ins.run("whatsapp", "WhatsApp", "TELEGRAM");
    ins.run("camera", "Camera", null);
    ins.run("screenshots", "Screenshots", "GOOGLE_DRIVE");
  }

  // Ensure a random 256-bit DEK exists, wrapped with masterKey
  if (!getRawSetting("dekEnc")) {
    const dek = crypto.randomBytes(32);
    setRawSetting("dekEnc", sealSecret(dek.toString("base64"), masterKey));
  }

  function getRawSetting(key) {
    const row = db.prepare("SELECT value FROM app_settings WHERE key = ?").get(key);
    return row ? row.value : "";
  }

  function setRawSetting(key, value) {
    db.prepare("INSERT INTO app_settings (key, value) VALUES (?, ?) ON CONFLICT(key) DO UPDATE SET value = excluded.value").run(key, String(value ?? ""));
  }

  function getPayloadKey() {
    const sealed = getRawSetting("dekEnc");
    return Buffer.from(openSecret(sealed, masterKey), "base64");
  }

  function setPayloadPassphrase(passphrase) {
    if (!passphrase) return;
    const { key, saltB64 } = deriveKeyFromPassphrase(passphrase);
    setRawSetting("dekEnc", sealSecret(key.toString("base64"), masterKey));
    setRawSetting("dekSaltB64", saltB64);
  }

  function getSettingsPublic() {
    return {
      routingStrategy: getRawSetting("routingStrategy") || "SMART_TIERED",
      tieredThresholdMb: Number(getRawSetting("tieredThresholdMb") || 50),
      driveOverflowPercent: Number(getRawSetting("driveOverflowPercent") || 90),
      maxConcurrentUploads: Number(getRawSetting("maxConcurrentUploads") || 2),
      pauseAllUploads: getRawSetting("pauseAllUploads") === "true",
      strictDeleteVerification: getRawSetting("strictDeleteVerification") === "true",
      encryptionEnabled: getRawSetting("encryptionEnabled") === "true",
      uploadThumbnailsToCloud: getRawSetting("uploadThumbnailsToCloud") === "true",
      autoSnapshotEnabled: getRawSetting("autoSnapshotEnabled") === "true",
      lastSnapshotAtMillis: Number(getRawSetting("lastSnapshotAtMillis") || 0),
      lastSnapshotRemoteRef: getRawSetting("lastSnapshotRemoteRef") || "",
      googleClientId: getRawSetting("googleClientId") || "",
      googleClientSecretConfigured: Boolean(getRawSetting("googleClientSecretEnc")),
      telegramApiId: Number(getRawSetting("telegramApiId") || 0),
      telegramApiHashConfigured: Boolean(getRawSetting("telegramApiHashEnc")),
      watchFolders: JSON.parse(getRawSetting("watchFoldersJson") || "[]"),
      hasCustomPassphrase: Boolean(getRawSetting("dekSaltB64")),
    };
  }

  function updateSettings(patch) {
    const simpleKeys = [
      "routingStrategy", "tieredThresholdMb", "driveOverflowPercent", "maxConcurrentUploads",
      "pauseAllUploads", "strictDeleteVerification", "encryptionEnabled",
      "uploadThumbnailsToCloud", "autoSnapshotEnabled", "googleClientId",
    ];
    for (const k of simpleKeys) {
      if (patch[k] !== undefined) setRawSetting(k, patch[k]);
    }
    if (patch.googleClientSecret !== undefined && patch.googleClientSecret !== "") {
      setRawSetting("googleClientSecretEnc", sealSecret(String(patch.googleClientSecret).trim(), masterKey));
    }
    if (patch.telegramApiId !== undefined) {
      setRawSetting("telegramApiId", Number(patch.telegramApiId) || 0);
    }
    if (patch.telegramApiHash !== undefined && patch.telegramApiHash !== "") {
      setRawSetting("telegramApiHashEnc", sealSecret(String(patch.telegramApiHash).trim(), masterKey));
    }
    if (Array.isArray(patch.watchFolders)) {
      const cleaned = patch.watchFolders.map((s) => String(s).trim()).filter(Boolean);
      setRawSetting("watchFoldersJson", JSON.stringify(cleaned));
    }
    return getSettingsPublic();
  }

  function getGoogleOAuthConfig() {
    const clientId = getRawSetting("googleClientId") || process.env.GOOGLE_WEB_CLIENT_ID || "";
    const encSecret = getRawSetting("googleClientSecretEnc");
    const clientSecret = encSecret ? openSecret(encSecret, masterKey) : (process.env.GOOGLE_CLIENT_SECRET || "");
    return { clientId, clientSecret };
  }

  function getTelegramAppConfig() {
    const apiId = Number(getRawSetting("telegramApiId") || process.env.TELEGRAM_API_ID || 0);
    const encHash = getRawSetting("telegramApiHashEnc");
    const apiHash = encHash ? openSecret(encHash, masterKey) : (process.env.TELEGRAM_API_HASH || "");
    return { apiId, apiHash };
  }

  function getGeminiApiKey() {
    const enc = getRawSetting("geminiApiKeyEnc");
    return enc ? openSecret(enc, masterKey) : "";
  }

  function setGeminiApiKey(apiKey) {
    const clean = String(apiKey || "").trim();
    setRawSetting("geminiApiKeyEnc", clean ? sealSecret(clean, masterKey) : "");
    return Boolean(clean);
  }

  function mapAccount(row, includeSecrets = false) {
    if (!row) return null;
    const base = {
      id: row.id,
      backendType: row.backendType,
      displayName: row.displayName,
      accountIdentifier: row.accountIdentifier,
      authMode: row.authMode,
      priority: row.priority,
      isEnabled: Boolean(row.isEnabled),
      isAuthenticated: Boolean(row.isAuthenticated),
      status: row.status,
      rateLimitedUntilMillis: row.rateLimitedUntilMillis,
      usedBytes: Number(row.usedBytes),
      totalBytes: Number(row.totalBytes),
      appUsedBytes: Number(row.appUsedBytes),
      capBytes: row.capBytes == null ? null : Number(row.capBytes),
      channelId: row.channelId,
      channelAccessHash: row.channelAccessHash,
      lastQuotaSyncAt: row.lastQuotaSyncAt,
      createdAtMillis: row.createdAtMillis,
    };
    if (includeSecrets) {
      base.credentials = row.encryptedCredentials ? JSON.parse(openSecret(row.encryptedCredentials, masterKey)) : null;
    }
    return base;
  }

  function listAccounts(includeSecrets = false) {
    return db.prepare("SELECT * FROM backend_accounts ORDER BY priority ASC, id ASC").all().map((r) => mapAccount(r, includeSecrets));
  }

  function getAccount(id, includeSecrets = false) {
    return mapAccount(db.prepare("SELECT * FROM backend_accounts WHERE id = ?").get(id), includeSecrets);
  }

  function upsertAccount(acc) {
    const now = Date.now();
    const encCreds = acc.credentials ? sealSecret(JSON.stringify(acc.credentials), masterKey) : null;
    const existing = acc.id
      ? db.prepare("SELECT id FROM backend_accounts WHERE id = ?").get(acc.id)
      : db.prepare("SELECT id FROM backend_accounts WHERE backendType = ? AND accountIdentifier = ?").get(acc.backendType, acc.accountIdentifier);

    if (existing) {
      db.prepare(`
        UPDATE backend_accounts SET
          displayName = ?, authMode = ?,
          encryptedCredentials = COALESCE(?, encryptedCredentials),
          priority = ?, isEnabled = ?, isAuthenticated = ?, status = ?,
          rateLimitedUntilMillis = ?, usedBytes = ?, totalBytes = ?,
          capBytes = ?, channelId = COALESCE(?, channelId),
          channelAccessHash = COALESCE(?, channelAccessHash),
          lastQuotaSyncAt = COALESCE(?, lastQuotaSyncAt)
        WHERE id = ?
      `).run(
        acc.displayName, acc.authMode || "OAUTH_WEB", encCreds,
        acc.priority ?? 0, acc.isEnabled === false ? 0 : 1, acc.isAuthenticated === false ? 0 : 1,
        acc.status || "ACTIVE", acc.rateLimitedUntilMillis ?? null,
        acc.usedBytes ?? 0, acc.totalBytes ?? 0, acc.capBytes ?? null,
        acc.channelId ?? null, acc.channelAccessHash ?? null, acc.lastQuotaSyncAt ?? null,
        existing.id,
      );
      return getAccount(existing.id, false);
    }

    const nextPriority = acc.priority ?? db.prepare("SELECT COALESCE(MAX(priority) + 1, 0) AS p FROM backend_accounts").get().p;
    const res = db.prepare(`
      INSERT INTO backend_accounts (
        backendType, displayName, accountIdentifier, authMode, encryptedCredentials,
        priority, isEnabled, isAuthenticated, status, rateLimitedUntilMillis,
        usedBytes, totalBytes, appUsedBytes, capBytes, channelId, channelAccessHash,
        lastQuotaSyncAt, createdAtMillis
      ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
    `).run(
      acc.backendType, acc.displayName, acc.accountIdentifier, acc.authMode || "OAUTH_WEB", encCreds,
      nextPriority, acc.isEnabled === false ? 0 : 1, acc.isAuthenticated === false ? 0 : 1,
      acc.status || "ACTIVE", acc.rateLimitedUntilMillis ?? null,
      acc.usedBytes ?? 0, acc.totalBytes ?? 0, acc.appUsedBytes ?? 0,
      acc.capBytes ?? null, acc.channelId ?? null, acc.channelAccessHash ?? null,
      acc.lastQuotaSyncAt ?? null, now,
    );
    return getAccount(Number(res.lastInsertRowid), false);
  }

  function updateAccountPatch(id, patch) {
    const cur = getAccount(id, true);
    if (!cur) return null;
    db.prepare(`
      UPDATE backend_accounts SET
        displayName = ?, priority = ?, isEnabled = ?, capBytes = ?,
        status = ?, rateLimitedUntilMillis = ?, channelId = ?, channelAccessHash = ?,
        encryptedCredentials = ?
      WHERE id = ?
    `).run(
      patch.displayName ?? cur.displayName,
      patch.priority ?? cur.priority,
      patch.isEnabled !== undefined ? (patch.isEnabled ? 1 : 0) : (cur.isEnabled ? 1 : 0),
      patch.capBytes !== undefined ? patch.capBytes : cur.capBytes,
      patch.status ?? cur.status,
      patch.rateLimitedUntilMillis !== undefined ? patch.rateLimitedUntilMillis : cur.rateLimitedUntilMillis,
      patch.channelId !== undefined ? patch.channelId : cur.channelId,
      patch.channelAccessHash !== undefined ? patch.channelAccessHash : cur.channelAccessHash,
      patch.credentials ? sealSecret(JSON.stringify(patch.credentials), masterKey) : (cur.credentials ? sealSecret(JSON.stringify(cur.credentials), masterKey) : null),
      id,
    );
    return getAccount(id, false);
  }

  function updateAccountQuota(id, usedBytes, totalBytes, status = "ACTIVE", rateLimitedUntilMillis = null) {
    db.prepare(`
      UPDATE backend_accounts SET usedBytes = ?, totalBytes = ?, status = ?, rateLimitedUntilMillis = ?, lastQuotaSyncAt = ?
      WHERE id = ?
    `).run(usedBytes, totalBytes, status, rateLimitedUntilMillis, Date.now(), id);
  }

  function incrementAccountUsage(id, deltaBytes) {
    db.prepare("UPDATE backend_accounts SET appUsedBytes = appUsedBytes + ?, usedBytes = usedBytes + ? WHERE id = ?").run(deltaBytes, deltaBytes, id);
  }

  function deleteAccount(id) {
    db.prepare("DELETE FROM backend_accounts WHERE id = ?").run(id);
  }

  function mapFile(row) {
    if (!row) return null;
    return {
      ...row,
      localManaged: Boolean(row.localManaged),
      localDeleted: Boolean(row.localDeleted),
      sizeBytes: Number(row.sizeBytes),
      bytesUploaded: Number(row.bytesUploaded),
      remoteSizeBytes: row.remoteSizeBytes == null ? null : Number(row.remoteSizeBytes),
    };
  }

  function listFiles() {
    return db.prepare("SELECT * FROM file_records ORDER BY createdAtMillis DESC, id DESC").all().map(mapFile);
  }

  function getFile(id) {
    return mapFile(db.prepare("SELECT * FROM file_records WHERE id = ?").get(id));
  }

  function findFileBySha256(sha) {
    return mapFile(db.prepare("SELECT * FROM file_records WHERE sha256 = ?").get(sha));
  }

  function insertFile(rec) {
    const now = Date.now();
    const res = db.prepare(`
      INSERT INTO file_records (
        fileName, mimeType, category, bucketName, localPath, localManaged,
        sizeBytes, sha256, createdAtMillis, dateModifiedMillis, status,
        bytesUploaded, targetAccountId, primaryProvider, remoteId, remoteMetadata,
        remoteSizeBytes, localDeleted, thumbnailLocalPath, thumbnailRemoteRef,
        encryptionIv, encryptionMetadata, retryCount, lastError, updatedAtMillis
      ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
    `).run(
      rec.fileName, rec.mimeType, rec.category, rec.bucketName || "Uploads",
      rec.localPath || null, rec.localManaged ? 1 : 0,
      rec.sizeBytes, rec.sha256, rec.createdAtMillis || now, rec.dateModifiedMillis || now,
      rec.status || "PENDING", rec.bytesUploaded || 0, rec.targetAccountId || null,
      rec.primaryProvider || null, rec.remoteId || null, rec.remoteMetadata || null,
      rec.remoteSizeBytes ?? null, rec.localDeleted ? 1 : 0,
      rec.thumbnailLocalPath || null, rec.thumbnailRemoteRef || null,
      rec.encryptionIv || null, rec.encryptionMetadata || null,
      rec.retryCount || 0, rec.lastError || null, now,
    );
    const id = Number(res.lastInsertRowid);
    if ((rec.status || "PENDING") === "PENDING") {
      db.prepare("INSERT OR IGNORE INTO sync_queue (assetId, targetProvider, retryCount, nextRetryAt, createdAtMillis) VALUES (?, 'AUTO', 0, 0, ?)").run(id, now);
    }
    return getFile(id);
  }

  function updateFileProgress(id, status, bytesUploaded, targetAccountId = null) {
    db.prepare("UPDATE file_records SET status = ?, bytesUploaded = ?, targetAccountId = COALESCE(?, targetAccountId), updatedAtMillis = ? WHERE id = ?")
      .run(status, bytesUploaded, targetAccountId, Date.now(), id);
  }

  function markFileUploaded(id, info) {
    const now = Date.now();
    db.prepare(`
      UPDATE file_records SET
        status = 'UPLOADED', bytesUploaded = sizeBytes,
        targetAccountId = ?, primaryProvider = ?, remoteId = ?, remoteMetadata = ?,
        remoteSizeBytes = ?, encryptionIv = ?, encryptionMetadata = ?,
        lastError = NULL, updatedAtMillis = ?
      WHERE id = ?
    `).run(
      info.accountId, info.primaryProvider, info.remoteId, info.remoteMetadata || null,
      info.remoteSizeBytes, info.encryptionIv || null, info.encryptionMetadata || null,
      now, id,
    );
    db.prepare("DELETE FROM sync_queue WHERE assetId = ?").run(id);
  }

  function markFileFailed(id, error, nextRetryAt, targetProvider = "AUTO") {
    const now = Date.now();
    db.prepare("UPDATE file_records SET status = 'FAILED', retryCount = retryCount + 1, lastError = ?, updatedAtMillis = ? WHERE id = ?")
      .run(String(error), now, id);
    const cur = getFile(id);
    db.prepare(`
      INSERT INTO sync_queue (assetId, targetProvider, retryCount, nextRetryAt, lastError, createdAtMillis)
      VALUES (?, ?, ?, ?, ?, ?)
      ON CONFLICT(assetId) DO UPDATE SET
        targetProvider = excluded.targetProvider,
        retryCount = excluded.retryCount,
        nextRetryAt = excluded.nextRetryAt,
        lastError = excluded.lastError
    `).run(id, targetProvider, cur?.retryCount || 1, nextRetryAt, String(error), now);
  }

  function resetFilePending(id) {
    const now = Date.now();
    db.prepare("UPDATE file_records SET status = 'PENDING', lastError = NULL, updatedAtMillis = ? WHERE id = ?").run(now, id);
    db.prepare(`
      INSERT INTO sync_queue (assetId, targetProvider, retryCount, nextRetryAt, lastError, createdAtMillis)
      VALUES (?, 'AUTO', 0, 0, NULL, ?)
      ON CONFLICT(assetId) DO UPDATE SET nextRetryAt = 0, lastError = NULL
    `).run(id, now);
  }

  function markLocalDeleted(id) {
    db.prepare("UPDATE file_records SET localDeleted = 1, localPath = NULL, updatedAtMillis = ? WHERE id = ?").run(Date.now(), id);
  }

  function deleteFileRecord(id) {
    db.prepare("DELETE FROM sync_queue WHERE assetId = ?").run(id);
    db.prepare("DELETE FROM file_records WHERE id = ?").run(id);
  }

  function listQueue() {
    return db.prepare("SELECT * FROM sync_queue ORDER BY priority ASC, nextRetryAt ASC, id ASC").all();
  }

  function listFolderRoutes() {
    return db.prepare("SELECT * FROM folder_routes ORDER BY folderKey ASC").all().map((r) => ({ ...r, isEnabled: Boolean(r.isEnabled) }));
  }

  function upsertFolderRoute(route) {
    db.prepare(`
      INSERT INTO folder_routes (folderKey, displayName, preferredBackendType, isEnabled)
      VALUES (?, ?, ?, ?)
      ON CONFLICT(folderKey) DO UPDATE SET
        displayName = excluded.displayName,
        preferredBackendType = excluded.preferredBackendType,
        isEnabled = excluded.isEnabled
    `).run(route.folderKey.toLowerCase().trim(), route.displayName, route.preferredBackendType || null, route.isEnabled === false ? 0 : 1);
    return listFolderRoutes();
  }

  function deleteFolderRoute(folderKey) {
    db.prepare("DELETE FROM folder_routes WHERE folderKey = ?").run(folderKey);
    return listFolderRoutes();
  }

  // ---- Screenshot Organizer Index & FTS5 Helpers ----
  function upsertScreenshotPending(assetId, capturedAtMillis, initialCategory = "other") {
    db.prepare(`
      INSERT OR IGNORE INTO screenshot_index (asset_id, category, manual_override, ocr_text, user_note, ocr_status, captured_at, indexed_at)
      VALUES (?, ?, 0, '', '', 'PENDING', ?, NULL)
    `).run(assetId, initialCategory, Number(capturedAtMillis || Date.now()));
  }

  function getScreenshotRow(assetId) {
    const row = db.prepare(`
      SELECT s.*, f.fileName, f.mimeType, f.category AS mediaCategory, f.bucketName, f.localPath,
             f.sizeBytes, f.status AS syncStatus, f.primaryProvider, f.remoteId, f.localDeleted,
             f.createdAtMillis, f.dateModifiedMillis, f.targetAccountId, f.encryptionMetadata
      FROM screenshot_index s
      JOIN file_records f ON f.id = s.asset_id
      WHERE s.asset_id = ?
    `).get(assetId);
    if (!row) return null;
    return {
      ...row,
      manual_override: Boolean(row.manual_override),
      localDeleted: Boolean(row.localDeleted),
      sizeBytes: Number(row.sizeBytes),
      captured_at: Number(row.captured_at),
      indexed_at: row.indexed_at == null ? null : Number(row.indexed_at),
    };
  }

  function saveScreenshotOcrResult(assetId, { ocrText = "", status = "INDEXED", category = null }) {
    const cur = db.prepare("SELECT manual_override, category FROM screenshot_index WHERE asset_id = ?").get(assetId);
    if (!cur) return null;
    const nextCategory = cur.manual_override ? cur.category : (category || cur.category || "other");
    db.prepare(`
      UPDATE screenshot_index
      SET ocr_text = ?, ocr_status = ?, category = ?, indexed_at = ?
      WHERE asset_id = ?
    `).run(String(ocrText || ""), status, nextCategory, Date.now(), assetId);
    return getScreenshotRow(assetId);
  }

  function updateScreenshotCategory(assetId, category, manualOverride = true) {
    db.prepare("UPDATE screenshot_index SET category = ?, manual_override = ? WHERE asset_id = ?")
      .run(String(category || "other"), manualOverride ? 1 : 0, assetId);
    return getScreenshotRow(assetId);
  }

  function updateScreenshotNote(assetId, userNote) {
    db.prepare("UPDATE screenshot_index SET user_note = ? WHERE asset_id = ?")
      .run(String(userNote || ""), assetId);
    return getScreenshotRow(assetId);
  }

  function listPendingScreenshots(limit = 500) {
    return db.prepare(`
      SELECT s.asset_id, s.captured_at, f.fileName, f.localPath, f.mimeType, f.bucketName
      FROM screenshot_index s
      JOIN file_records f ON f.id = s.asset_id
      WHERE s.ocr_status = 'PENDING'
      ORDER BY s.captured_at DESC
      LIMIT ?
    `).all(limit);
  }

  function getScreenshotCounts() {
    const totals = db.prepare(`
      SELECT
        COUNT(*) AS totalCount,
        SUM(CASE WHEN ocr_status = 'INDEXED' THEN 1 ELSE 0 END) AS indexedCount,
        SUM(CASE WHEN ocr_status = 'PENDING' THEN 1 ELSE 0 END) AS pendingCount,
        SUM(CASE WHEN ocr_status = 'FAILED' THEN 1 ELSE 0 END) AS failedCount
      FROM screenshot_index
    `).get();
    const monthStart = new Date();
    monthStart.setDate(1);
    monthStart.setHours(0, 0, 0, 0);
    const monthCount = db.prepare("SELECT COUNT(*) AS c FROM screenshot_index WHERE captured_at >= ?").get(monthStart.getTime()).c;
    const catRows = db.prepare("SELECT category, COUNT(*) AS c FROM screenshot_index GROUP BY category").all();
    const countsByCategory = {};
    for (const r of catRows) countsByCategory[r.category] = Number(r.c);
    return {
      totalCount: Number(totals.totalCount || 0),
      indexedCount: Number(totals.indexedCount || 0),
      pendingCount: Number(totals.pendingCount || 0),
      failedCount: Number(totals.failedCount || 0),
      monthCount: Number(monthCount || 0),
      countsByCategory,
    };
  }

  function listScreenshots({ category = "", monthOnly = false, limit = 40, offset = 0 } = {}) {
    const clauses = [];
    const args = [];
    if (category && category !== "all") {
      clauses.push("s.category = ?");
      args.push(category);
    }
    if (monthOnly) {
      const monthStart = new Date();
      monthStart.setDate(1);
      monthStart.setHours(0, 0, 0, 0);
      clauses.push("s.captured_at >= ?");
      args.push(monthStart.getTime());
    }
    const where = clauses.length ? `WHERE ${clauses.join(" AND ")}` : "";
    const total = db.prepare(`SELECT COUNT(*) AS c FROM screenshot_index s ${where}`).get(...args).c;
    const rows = db.prepare(`
      SELECT s.*, f.fileName, f.mimeType, f.bucketName, f.sizeBytes, f.status AS syncStatus,
             f.primaryProvider, f.remoteId, f.localDeleted, f.targetAccountId, f.encryptionMetadata
      FROM screenshot_index s
      JOIN file_records f ON f.id = s.asset_id
      ${where}
      ORDER BY s.captured_at DESC, s.asset_id DESC
      LIMIT ? OFFSET ?
    `).all(...args, Math.max(1, Math.min(200, Number(limit) || 40)), Math.max(0, Number(offset) || 0));
    return {
      totalCount: Number(total || 0),
      items: rows.map((r) => ({
        ...r,
        manual_override: Boolean(r.manual_override),
        localDeleted: Boolean(r.localDeleted),
        sizeBytes: Number(r.sizeBytes),
        captured_at: Number(r.captured_at),
        snippet: "",
      })),
    };
  }

  function searchScreenshotsFts(rawQuery, limit = 40, offset = 0) {
    const cleaned = String(rawQuery || "").trim();
    if (!cleaned) return listScreenshots({ limit, offset });
    // Build safe FTS5 prefix tokens stripping special FTS syntax characters
    const tokens = cleaned
      .replace(/[^\p{L}\p{N}\s₹._-]/gu, " ")
      .split(/\s+/)
      .filter(Boolean)
      .map((t) => `"${t.replace(/"/g, "")}"*`);
    if (!tokens.length) return { totalCount: 0, items: [] };
    const matchExpr = tokens.join(" AND ");
    const total = db.prepare("SELECT COUNT(*) AS c FROM screenshot_fts WHERE screenshot_fts MATCH ?").get(matchExpr).c;
    const rows = db.prepare(`
      SELECT s.*, f.fileName, f.mimeType, f.bucketName, f.sizeBytes, f.status AS syncStatus,
             f.primaryProvider, f.remoteId, f.localDeleted, f.targetAccountId, f.encryptionMetadata,
             snippet(screenshot_fts, -1, '<mark>', '</mark>', '…', 10) AS snippet
      FROM screenshot_fts
      JOIN screenshot_index s ON s.asset_id = screenshot_fts.asset_id
      JOIN file_records f ON f.id = s.asset_id
      WHERE screenshot_fts MATCH ?
      ORDER BY bm25(screenshot_fts), s.captured_at DESC
      LIMIT ? OFFSET ?
    `).all(matchExpr, Math.max(1, Math.min(200, Number(limit) || 40)), Math.max(0, Number(offset) || 0));
    return {
      totalCount: Number(total || 0),
      items: rows.map((r) => ({
        ...r,
        manual_override: Boolean(r.manual_override),
        localDeleted: Boolean(r.localDeleted),
        sizeBytes: Number(r.sizeBytes),
        captured_at: Number(r.captured_at),
        snippet: r.snippet || "",
      })),
    };
  }

  function listNonManualScreenshotsForRecategorize() {
    return db.prepare(`
      SELECT s.asset_id, s.ocr_text, s.category, f.fileName
      FROM screenshot_index s
      JOIN file_records f ON f.id = s.asset_id
      WHERE s.manual_override = 0
    `).all();
  }

  function listOtherNonManualScreenshots() {
    return db.prepare(`
      SELECT s.asset_id, s.ocr_text, f.fileName
      FROM screenshot_index s
      JOIN file_records f ON f.id = s.asset_id
      WHERE s.manual_override = 0 AND s.category = 'other'
    `).all();
  }

  function queueFileToProvider(assetId, targetProvider = "TELEGRAM") {
    const now = Date.now();
    db.prepare("UPDATE file_records SET status = CASE WHEN status = 'UPLOADED' THEN status ELSE 'PENDING' END, primaryProvider = ?, updatedAtMillis = ? WHERE id = ?")
      .run(targetProvider, now, assetId);
    db.prepare(`
      INSERT INTO sync_queue (assetId, targetProvider, retryCount, nextRetryAt, lastError, priority, createdAtMillis)
      VALUES (?, ?, 0, 0, NULL, 5, ?)
      ON CONFLICT(assetId) DO UPDATE SET targetProvider = excluded.targetProvider, nextRetryAt = 0, lastError = NULL
    `).run(assetId, targetProvider, now);
  }

  return {
    db, masterKey, getRawSetting, setRawSetting,
    getPayloadKey, setPayloadPassphrase,
    getSettingsPublic, updateSettings, getGoogleOAuthConfig, getTelegramAppConfig,
    getGeminiApiKey, setGeminiApiKey,
    listAccounts, getAccount, upsertAccount, updateAccountPatch, updateAccountQuota, incrementAccountUsage, deleteAccount,
    listFiles, getFile, findFileBySha256, insertFile, updateFileProgress, markFileUploaded, markFileFailed, resetFilePending, markLocalDeleted, deleteFileRecord,
    listQueue, listFolderRoutes, upsertFolderRoute, deleteFolderRoute,
    upsertScreenshotPending, getScreenshotRow, saveScreenshotOcrResult, updateScreenshotCategory, updateScreenshotNote,
    listPendingScreenshots, getScreenshotCounts, listScreenshots, searchScreenshotsFts,
    listNonManualScreenshotsForRecategorize, listOtherNonManualScreenshots, queueFileToProvider,
  };
}

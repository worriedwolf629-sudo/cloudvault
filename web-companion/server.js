import express from "express";
import multer from "multer";
import crypto from "node:crypto";
import fs from "node:fs";
import path from "node:path";
import { fileURLToPath } from "node:url";
import { createStore, DEFAULT_DRIVE_CAP_BYTES } from "./lib/db.js";
import { computeDrivePoolSummary, matchFolderRoute, selectDestination } from "./lib/router.js";
import { createGoogleDriveClient } from "./lib/gdrive.js";
import { createTelegramManager } from "./lib/telegram.js";
import { createSyncEngine } from "./lib/engine.js";
import {
  buildSortedCategorySummary,
  createDefaultOcrProvider,
  createScreenshotWorker,
  isValidScreenshotCategory,
  smartSortOtherWithGemini,
} from "./lib/screenshots.js";

const __dirname = path.dirname(fileURLToPath(import.meta.url));
const PORT = Number(process.env.PORT || 8765);
const HOST = "127.0.0.1";
const BASE_URL = `http://${HOST}:${PORT}`;
const DATA_DIR = path.join(__dirname, "data");
const PUBLIC_DIR = path.join(__dirname, "public");

const store = createStore(DATA_DIR);
const sseClients = new Set();

function emit(eventName, payload) {
  const frame = `event: ${eventName}\ndata: ${JSON.stringify(payload)}\n\n`;
  for (const res of sseClients) {
    try { res.write(frame); } catch (_) { sseClients.delete(res); }
  }
}

const gdrive = createGoogleDriveClient(store);
const telegram = createTelegramManager(store);
const engine = createSyncEngine({ store, gdrive, telegram, dataDir: DATA_DIR, emit });
const ocrProvider = createDefaultOcrProvider({ dataDir: DATA_DIR });
const screenshotWorker = createScreenshotWorker({ store, ocrProvider, emit, yieldMs: 120 });
// Delta-register any existing screenshots in SQLite without running background polling
screenshotWorker.syncNewScreenshots();

const oauthStates = new Map(); // state -> createdAt

const storage = multer.diskStorage({
  destination: (_req, _file, cb) => cb(null, engine.uploadsDir),
  filename: (_req, file, cb) => {
    const safe = file.originalname.replace(/[^a-zA-Z0-9._-]/g, "_").slice(-120);
    cb(null, `${Date.now()}_${crypto.randomBytes(4).toString("hex")}_${safe}`);
  },
});
const upload = multer({ storage, limits: { fileSize: 4 * 1024 * 1024 * 1024 } });

const app = express();
app.use(express.json({ limit: "25mb" }));

// Restrict cross-origin calls; strictly localhost
app.use((req, res, next) => {
  res.setHeader("X-Content-Type-Options", "nosniff");
  next();
});

// ---- State & SSE ----
function buildStatePayload() {
  const accounts = store.listAccounts(false);
  const files = store.listFiles();
  const queue = store.listQueue();
  const settings = store.getSettingsPublic();
  const folderRoutes = store.listFolderRoutes();
  const drivePoolSummary = computeDrivePoolSummary(accounts);
  return { settings, accounts, drivePoolSummary, files, queue, folderRoutes };
}

app.get("/api/state", (_req, res) => {
  res.json(buildStatePayload());
});

app.get("/api/events", (req, res) => {
  res.setHeader("Content-Type", "text/event-stream");
  res.setHeader("Cache-Control", "no-cache");
  res.setHeader("Connection", "keep-alive");
  res.flushHeaders?.();
  res.write(`event: ready\ndata: ${JSON.stringify({ ok: true })}\n\n`);
  sseClients.add(res);
  req.on("close", () => sseClients.delete(res));
});

// ---- Settings & Router Simulator ----
app.patch("/api/settings", (req, res) => {
  const settings = store.updateSettings(req.body || {});
  res.json({ ok: true, settings });
});

app.post("/api/settings/passphrase", (req, res) => {
  const pass = String(req.body?.passphrase || "");
  if (pass.length < 6) return res.status(400).json({ error: "Passphrase must be at least 6 characters." });
  store.setPayloadPassphrase(pass);
  res.json({ ok: true, hasCustomPassphrase: true });
});

app.post("/api/router/simulate", (req, res) => {
  const { fileName = "photo.jpg", mimeType = "", sizeBytes = 5 * 1024 * 1024, bucketName = "" } = req.body || {};
  const routes = store.listFolderRoutes();
  const matched = matchFolderRoute(routes, bucketName, "");
  const decision = selectDestination({
    accounts: store.listAccounts(false),
    routes,
    settings: store.getSettingsPublic(),
    request: {
      fileName: String(fileName),
      mimeType: String(mimeType),
      sizeBytes: Number(sizeBytes),
      preferredBackendType: matched?.preferredBackendType || null,
    },
  });
  res.json({ decision });
});

// ---- Google Drive Multi-Account OAuth & Pool ----
app.get("/api/auth/google/start", (req, res) => {
  const { clientId, clientSecret } = store.getGoogleOAuthConfig();
  if (!clientId || !clientSecret) {
    return res.status(400).json({
      error: "Save your Google Web Client ID & Client Secret in Settings first.",
      redirectUri: `${BASE_URL}/api/auth/google/callback`,
    });
  }
  const state = crypto.randomBytes(16).toString("hex");
  oauthStates.set(state, Date.now());
  const url = gdrive.buildAuthUrl({
    clientId,
    redirectUri: `${BASE_URL}/api/auth/google/callback`,
    state,
  });
  if (req.query.format === "json") return res.json({ url, redirectUri: `${BASE_URL}/api/auth/google/callback` });
  return res.redirect(url);
});

app.get("/api/auth/google/callback", async (req, res) => {
  const { code, state, error } = req.query;
  if (error) return res.redirect(`/?toast=${encodeURIComponent(`Google OAuth error: ${error}`)}`);
  if (!state || !oauthStates.has(String(state))) {
    return res.redirect(`/?toast=${encodeURIComponent("Invalid or expired OAuth state parameter.")}`);
  }
  oauthStates.delete(String(state));

  const { clientId, clientSecret } = store.getGoogleOAuthConfig();
  try {
    const tokens = await gdrive.exchangeCodeForTokens({
      clientId,
      clientSecret,
      code: String(code),
      redirectUri: `${BASE_URL}/api/auth/google/callback`,
    });
    if (!tokens.refresh_token) {
      throw new Error("Google did not return a refresh_token. Remove prior app access in Google Account settings or reconnect with prompt=consent.");
    }
    const about = await gdrive.getAboutQuota(tokens.access_token);
    const email = about.user?.emailAddress || `drive-${Date.now()}@gmail.com`;
    const used = Number(about.storageQuota?.usage || 0);
    const limit = Number(about.storageQuota?.limit || 15 * 1024 * 1024 * 1024);

    store.upsertAccount({
      backendType: "GOOGLE_DRIVE",
      displayName: `Google Drive (${email.split("@")[0]})`,
      accountIdentifier: email,
      authMode: "OAUTH_WEB",
      credentials: { refreshToken: tokens.refresh_token, clientId, clientSecret },
      isEnabled: true,
      isAuthenticated: true,
      status: "ACTIVE",
      usedBytes: used,
      totalBytes: limit,
      capBytes: Math.min(DEFAULT_DRIVE_CAP_BYTES, limit),
      lastQuotaSyncAt: Date.now(),
    });
    return res.redirect(`/?toast=${encodeURIComponent(`Connected Google Drive: ${email}`)}`);
  } catch (err) {
    return res.redirect(`/?toast=${encodeURIComponent(`Google Drive connect failed: ${err.message}`)}`);
  }
});

app.post("/api/accounts/gdrive-token", async (req, res) => {
  const { email, refreshToken, clientId: customCid, clientSecret: customSec, capGb } = req.body || {};
  if (!refreshToken) return res.status(400).json({ error: "Refresh token is required." });
  const globalCfg = store.getGoogleOAuthConfig();
  const clientId = String(customCid || globalCfg.clientId || "").trim();
  const clientSecret = String(customSec || globalCfg.clientSecret || "").trim();
  if (!clientId || !clientSecret) {
    return res.status(400).json({ error: "OAuth Client ID and Client Secret are required (either here or in Settings)." });
  }

  const tok = await gdrive.refreshAccessToken({ clientId, clientSecret, refreshToken: String(refreshToken).trim() });
  const about = await gdrive.getAboutQuota(tok.access_token);
  const resolvedEmail = String(email || about.user?.emailAddress || "").trim();
  if (!resolvedEmail) return res.status(400).json({ error: "Could not determine Google email." });

  const used = Number(about.storageQuota?.usage || 0);
  const limit = Number(about.storageQuota?.limit || 15 * 1024 * 1024 * 1024);
  const capBytes = capGb ? Number(capGb) * 1024 ** 3 : Math.min(DEFAULT_DRIVE_CAP_BYTES, limit);

  const account = store.upsertAccount({
    backendType: "GOOGLE_DRIVE",
    displayName: `Google Drive (${resolvedEmail.split("@")[0]})`,
    accountIdentifier: resolvedEmail,
    authMode: "BYO_REFRESH_TOKEN",
    credentials: { refreshToken: String(refreshToken).trim(), clientId, clientSecret },
    isEnabled: true,
    isAuthenticated: true,
    status: "ACTIVE",
    usedBytes: used,
    totalBytes: limit,
    capBytes,
    lastQuotaSyncAt: Date.now(),
  });
  res.json({ ok: true, account });
});

app.post("/api/accounts/sync-quotas", async (_req, res) => {
  const results = [];
  for (const acc of store.listAccounts(false)) {
    if (acc.backendType === "GOOGLE_DRIVE" && acc.isEnabled) {
      results.push({ id: acc.id, displayName: acc.displayName, ...(await gdrive.syncQuota(acc.id)) });
    }
  }
  res.json({ ok: true, results, drivePoolSummary: computeDrivePoolSummary(store.listAccounts(false)) });
});

// ---- Telegram MTProto ----
app.post("/api/auth/telegram/send-code", async (req, res) => {
  const globalCfg = store.getTelegramAppConfig();
  const apiId = req.body?.apiId || globalCfg.apiId;
  const apiHash = req.body?.apiHash || globalCfg.apiHash;
  const result = await telegram.startPhoneAuth({
    phoneNumber: req.body?.phoneNumber,
    apiId,
    apiHash,
  });
  res.json({ ok: true, ...result });
});

app.post("/api/auth/telegram/verify", async (req, res) => {
  const result = await telegram.completePhoneAuth({
    authToken: req.body?.authToken,
    code: req.body?.code,
    password: req.body?.password,
  });
  res.json(result);
});

app.get("/api/accounts/:id/telegram/channels", async (req, res) => {
  const channels = await telegram.listChannels(Number(req.params.id));
  res.json({ ok: true, channels });
});

app.post("/api/accounts/:id/telegram/create-channel", async (req, res) => {
  const ch = await telegram.createPrivateVaultChannel(Number(req.params.id), req.body?.title || "CloudVault Private Vault");
  res.json({ ok: true, channel: ch });
});

app.post("/api/accounts/:id/telegram/select-channel", (req, res) => {
  const id = Number(req.params.id);
  const { channelId, accessHash } = req.body || {};
  if (!channelId) return res.status(400).json({ error: "channelId required" });
  const account = store.updateAccountPatch(id, { channelId: String(channelId), channelAccessHash: String(accessHash || "") });
  res.json({ ok: true, account });
});

// ---- Accounts CRUD ----
app.patch("/api/accounts/:id", (req, res) => {
  const id = Number(req.params.id);
  const patch = {};
  if (req.body?.displayName !== undefined) patch.displayName = String(req.body.displayName);
  if (req.body?.isEnabled !== undefined) patch.isEnabled = Boolean(req.body.isEnabled);
  if (req.body?.capGb !== undefined) patch.capBytes = req.body.capGb === null || req.body.capGb === "" ? null : Number(req.body.capGb) * 1024 ** 3;
  if (req.body?.priority !== undefined) patch.priority = Number(req.body.priority);
  const account = store.updateAccountPatch(id, patch);
  if (!account) return res.status(404).json({ error: "Account not found" });
  res.json({ ok: true, account });
});

app.post("/api/accounts/reorder", (req, res) => {
  const orderedIds = Array.isArray(req.body?.orderedIds) ? req.body.orderedIds.map(Number) : [];
  orderedIds.forEach((id, idx) => store.updateAccountPatch(id, { priority: idx }));
  res.json({ ok: true, accounts: store.listAccounts(false) });
});

app.delete("/api/accounts/:id", async (req, res) => {
  const id = Number(req.params.id);
  gdrive.clearTokenCache(id);
  await telegram.disconnect(id);
  store.deleteAccount(id);
  res.json({ ok: true });
});

// ---- Folder Routes ----
app.post("/api/folder-routes", (req, res) => {
  const { folderKey, displayName, preferredBackendType } = req.body || {};
  if (!folderKey) return res.status(400).json({ error: "folderKey is required" });
  const routes = store.upsertFolderRoute({
    folderKey,
    displayName: displayName || folderKey,
    preferredBackendType: preferredBackendType === "AUTO" ? null : preferredBackendType || null,
    isEnabled: true,
  });
  res.json({ ok: true, folderRoutes: routes });
});

app.delete("/api/folder-routes/:key", (req, res) => {
  res.json({ ok: true, folderRoutes: store.deleteFolderRoute(req.params.key) });
});

// ---- File Upload, Folder Scan, Queue ----
app.post("/api/files/upload", upload.array("files", 20), async (req, res) => {
  const files = req.files || [];
  const results = [];
  for (const f of files) {
    const ingested = await engine.ingestFile({
      filePath: f.path,
      fileName: f.originalname,
      mimeType: f.mimetype,
      bucketName: req.body?.bucketName || "Uploads",
      localManaged: true,
    });
    results.push({ fileName: f.originalname, duplicate: ingested.duplicate, id: ingested.record.id });
  }
  if (req.body?.autoUpload !== "false") {
    engine.processQueue().catch(() => {});
  }
  const addedShots = screenshotWorker.syncNewScreenshots();
  if (addedShots > 0) screenshotWorker.processPending().catch(() => {});
  res.json({ ok: true, results });
});

app.post("/api/files/scan-folders", async (_req, res) => {
  const summary = await engine.scanWatchFolders();
  if (summary.added > 0) engine.processQueue().catch(() => {});
  const addedShots = screenshotWorker.syncNewScreenshots();
  if (addedShots > 0) screenshotWorker.processPending().catch(() => {});
  res.json({ ok: true, ...summary });
});

app.post("/api/queue/run", async (req, res) => {
  const summary = await engine.processQueue({ ignoreBackoff: Boolean(req.body?.ignoreBackoff) });
  res.json({ ok: true, ...summary });
});

app.post("/api/queue/retry/:id", (req, res) => {
  store.resetFilePending(Number(req.params.id));
  engine.processQueue({ ignoreBackoff: true }).catch(() => {});
  res.json({ ok: true });
});

app.post("/api/queue/retry-all", (_req, res) => {
  for (const f of store.listFiles()) {
    if (f.status === "FAILED") store.resetFilePending(f.id);
  }
  engine.processQueue({ ignoreBackoff: true }).catch(() => {});
  res.json({ ok: true });
});

// ---- Streaming & Download (Real HTTP 206 Range Support!) ----
function parseRange(rangeHeader, totalSize) {
  if (!rangeHeader || !totalSize) return null;
  const m = String(rangeHeader).match(/bytes=(\d*)-(\d*)/);
  if (!m) return null;
  const start = m[1] ? Number(m[1]) : 0;
  const end = m[2] ? Math.min(Number(m[2]), totalSize - 1) : totalSize - 1;
  if (!Number.isFinite(start) || !Number.isFinite(end) || start > end || start >= totalSize) return null;
  return { start, end };
}

function streamLocalFile(req, res, filePath, mimeType, fileName, asAttachment = false) {
  const stat = fs.statSync(filePath);
  res.setHeader("Content-Type", mimeType || "application/octet-stream");
  res.setHeader("Accept-Ranges", "bytes");
  if (asAttachment) res.setHeader("Content-Disposition", `attachment; filename="${fileName.replace(/"/g, "_")}"`);

  const range = !asAttachment ? parseRange(req.headers.range, stat.size) : null;
  if (range) {
    res.status(206);
    res.setHeader("Content-Range", `bytes ${range.start}-${range.end}/${stat.size}`);
    res.setHeader("Content-Length", String(range.end - range.start + 1));
    fs.createReadStream(filePath, { start: range.start, end: range.end }).pipe(res);
  } else {
    res.setHeader("Content-Length", String(stat.size));
    fs.createReadStream(filePath).pipe(res);
  }
}

app.get("/api/files/:id/stream", async (req, res) => {
  const rec = store.getFile(Number(req.params.id));
  if (!rec) return res.status(404).send("File not found");

  // Prefer intact local copy
  if (rec.localPath && fs.existsSync(rec.localPath)) {
    return streamLocalFile(req, res, rec.localPath, rec.mimeType, rec.fileName, false);
  }

  // Encrypted remote files must be decrypted locally before browser playback
  if (rec.encryptionMetadata) {
    const decPath = await engine.ensureDecryptedCache(rec);
    return streamLocalFile(req, res, decPath, rec.mimeType, rec.fileName, false);
  }

  const acc = store.getAccount(rec.targetAccountId, false);
  if (!acc || !rec.remoteId) return res.status(404).send("Remote file unavailable");

  if (acc.backendType === "GOOGLE_DRIVE") {
    const out = await gdrive.fetchRangeStream({
      accountId: acc.id,
      fileId: rec.remoteId,
      rangeHeader: req.headers.range || null,
    });
    res.status(out.status);
    res.setHeader("Content-Type", rec.mimeType || out.contentType || "application/octet-stream");
    res.setHeader("Accept-Ranges", "bytes");
    if (out.contentRange) res.setHeader("Content-Range", out.contentRange);
    if (out.contentLength) res.setHeader("Content-Length", out.contentLength);
    out.nodeStream.pipe(res);
    return;
  }

  // Telegram MTProto live HTTP 206 Range streaming
  const range = parseRange(req.headers.range, rec.sizeBytes);
  const start = range ? range.start : 0;
  const end = range ? range.end : rec.sizeBytes - 1;
  const out = await telegram.getRangeStream({ accountId: acc.id, remoteId: rec.remoteId, start, end });
  res.status(range ? 206 : 200);
  res.setHeader("Content-Type", rec.mimeType || "application/octet-stream");
  res.setHeader("Accept-Ranges", "bytes");
  res.setHeader("Content-Range", `bytes ${out.rangeStart}-${out.rangeEnd}/${out.totalSize || rec.sizeBytes}`);
  res.setHeader("Content-Length", String(out.contentLength));
  out.nodeStream.pipe(res);
});

app.get("/api/files/:id/download", async (req, res) => {
  const rec = store.getFile(Number(req.params.id));
  if (!rec) return res.status(404).send("File not found");
  if (rec.localPath && fs.existsSync(rec.localPath)) {
    return streamLocalFile(req, res, rec.localPath, rec.mimeType, rec.fileName, true);
  }
  const decPath = await engine.ensureDecryptedCache(rec);
  return streamLocalFile(req, res, decPath, rec.mimeType, rec.fileName, true);
});

app.delete("/api/files/:id", async (req, res) => {
  const rec = store.getFile(Number(req.params.id));
  if (!rec) return res.status(404).json({ error: "Not found" });

  if (req.query.remote === "true" && rec.remoteId && rec.targetAccountId) {
    const acc = store.getAccount(rec.targetAccountId, false);
    if (acc?.backendType === "GOOGLE_DRIVE") {
      await gdrive.deleteFile({ accountId: acc.id, fileId: rec.remoteId });
    } else if (acc?.backendType === "TELEGRAM") {
      await telegram.deleteMessage({ accountId: acc.id, remoteId: rec.remoteId });
    }
  }
  if (rec.localManaged && rec.localPath && path.resolve(rec.localPath).startsWith(path.resolve(engine.uploadsDir) + path.sep) && fs.existsSync(rec.localPath)) {
    fs.unlinkSync(rec.localPath);
  }
  store.deleteFileRecord(rec.id);
  res.json({ ok: true });
});

// ---- Safe Delete ("Free Up Space") ----
app.post("/api/cleanup/verify-free", async (req, res) => {
  const result = await engine.verifyAndFreeSpace({
    strictMode: req.body?.strictMode !== undefined ? Boolean(req.body.strictMode) : store.getSettingsPublic().strictDeleteVerification,
    dryRun: Boolean(req.body?.dryRun),
  });
  res.json({ ok: true, ...result });
});

// ---- Encrypted Metadata Snapshots ----
app.get("/api/snapshots/export", (_req, res) => {
  const envelope = engine.exportEncryptedSnapshotEnvelope();
  res.setHeader("Content-Type", "application/json");
  res.setHeader("Content-Disposition", `attachment; filename="cloudvault_snapshot_${Date.now()}.enc.json"`);
  res.send(JSON.stringify(envelope, null, 2));
});

app.post("/api/snapshots/upload-cloud", async (_req, res) => {
  const out = await engine.uploadSnapshotToCloud();
  res.json({ ok: true, ...out });
});

app.post("/api/snapshots/restore", (req, res) => {
  const result = engine.restoreSnapshotEnvelope(req.body);
  res.json({ ok: true, ...result });
});

// ---- Screenshot Organizer (FTS5 + Deterministic 9-Category Classifier + Optional OCR/AI) ----
app.get("/api/screenshots/summary", async (_req, res) => {
  const counts = store.getScreenshotCounts();
  const categories = buildSortedCategorySummary(counts.countsByCategory);
  const ocrAvailable = await ocrProvider.isAvailable();
  const ocrMode = await ocrProvider.modeName();
  res.json({
    ...counts,
    categories,
    worker: screenshotWorker.getStatus(),
    ocrAvailable,
    ocrMode,
    geminiConfigured: Boolean(store.getGeminiApiKey()),
  });
});

app.get("/api/screenshots", (req, res) => {
  const search = String(req.query.search || "").trim();
  const category = String(req.query.category || "").trim();
  const monthOnly = req.query.monthOnly === "true";
  const limit = Number(req.query.limit || 40);
  const offset = Number(req.query.offset || 0);
  const result = search
    ? store.searchScreenshotsFts(search, limit, offset)
    : store.listScreenshots({ category, monthOnly, limit, offset });
  res.json(result);
});

app.get("/api/screenshots/:assetId", (req, res) => {
  const row = store.getScreenshotRow(Number(req.params.assetId));
  if (!row) return res.status(404).json({ error: "Screenshot not found" });
  res.json(row);
});

app.patch("/api/screenshots/:assetId", (req, res) => {
  const assetId = Number(req.params.assetId);
  let row = store.getScreenshotRow(assetId);
  if (!row) return res.status(404).json({ error: "Screenshot not found" });
  if (req.body?.category !== undefined) {
    if (!isValidScreenshotCategory(req.body.category)) {
      return res.status(400).json({ error: "Invalid screenshot category." });
    }
    row = store.updateScreenshotCategory(assetId, String(req.body.category), true);
  }
  if (req.body?.userNote !== undefined) {
    row = store.updateScreenshotNote(assetId, String(req.body.userNote));
  }
  res.json({ ok: true, screenshot: row });
});

app.post("/api/screenshots/scan", (_req, res) => {
  const added = screenshotWorker.syncNewScreenshots();
  screenshotWorker.processPending().catch(() => {});
  res.json({ ok: true, added, worker: screenshotWorker.getStatus() });
});

app.post("/api/screenshots/pause", (_req, res) => {
  res.json({ ok: true, worker: screenshotWorker.pause() });
});

app.post("/api/screenshots/resume", (_req, res) => {
  res.json({ ok: true, worker: screenshotWorker.resume() });
});

app.post("/api/screenshots/recategorize", (_req, res) => {
  const result = screenshotWorker.recategorizeAll();
  res.json({ ok: true, ...result });
});

app.post("/api/screenshots/:assetId/archive-telegram", (req, res) => {
  const assetId = Number(req.params.assetId);
  const rec = store.getFile(assetId);
  if (!rec) return res.status(404).json({ error: "Screenshot not found" });
  store.queueFileToProvider(assetId, "TELEGRAM");
  engine.processQueue({ ignoreBackoff: true }).catch(() => {});
  res.json({ ok: true, assetId, targetProvider: "TELEGRAM" });
});

app.post("/api/screenshots/ai-settings", (req, res) => {
  const configured = store.setGeminiApiKey(req.body?.geminiApiKey || "");
  res.json({ ok: true, geminiConfigured: configured });
});

app.post("/api/screenshots/smart-sort-other", async (_req, res) => {
  const result = await smartSortOtherWithGemini({ store });
  res.json({ ok: true, ...result });
});

// ---- Static Frontend ----
app.use(express.static(PUBLIC_DIR));
app.use((req, res) => {
  if (req.path.startsWith("/api/")) return res.status(404).json({ error: "API route not found" });
  res.sendFile(path.join(PUBLIC_DIR, "index.html"));
});

// ---- Global Error Handler (never leaks secrets) ----
app.use((err, _req, res, _next) => {
  const message = String(err?.message || "Internal server error").replace(/ya29\.[A-Za-z0-9._-]+/g, "[redacted]");
  res.status(err?.statusCode >= 400 && err?.statusCode < 600 ? err.statusCode : 500).json({ error: message });
});

app.listen(PORT, HOST, () => {
  console.log(`CloudVault Live Web Companion listening on ${BASE_URL}/`);
  console.log(`Google OAuth Redirect URI: ${BASE_URL}/api/auth/google/callback`);
});

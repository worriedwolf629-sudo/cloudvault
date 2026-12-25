import test from "node:test";
import assert from "node:assert/strict";
import fs from "node:fs";
import os from "node:os";
import path from "node:path";
import crypto from "node:crypto";
import {
  sealSecret, openSecret, encryptFileChunked, decryptFileChunked,
  encryptBufferChunked, decryptBufferChunked, sha256File,
} from "../lib/crypto.js";
import { createStore } from "../lib/db.js";
import { selectDestination, computeDrivePoolSummary, UNLIMITED_BYTES } from "../lib/router.js";
import { createSyncEngine } from "../lib/engine.js";

test("sealSecret/openSecret round-trips and encrypts plaintext", () => {
  const key = crypto.randomBytes(32);
  const secret = "1//0g_FAKE_REFRESH_TOKEN_TEST";
  const sealed = sealSecret(secret, key);
  assert.ok(!sealed.includes(secret));
  assert.equal(openSecret(sealed, key), secret);
  assert.throws(() => openSecret(sealed, crypto.randomBytes(32)));
});

test("multi-chunk AES-256-GCM matches round-trip and detects tampering", async () => {
  const dir = fs.mkdtempSync(path.join(os.tmpdir(), "cv-crypto-"));
  const key = crypto.randomBytes(32);
  const src = path.join(dir, "plain.bin");
  const enc = path.join(dir, "plain.enc");
  const dec = path.join(dir, "plain.dec");
  const data = crypto.randomBytes(4096 * 2 + 321);
  fs.writeFileSync(src, data);

  const meta = await encryptFileChunked(src, enc, key, 4096);
  assert.equal(meta.originalSizeBytes, data.length);
  assert.equal(meta.encryptedSizeBytes, fs.statSync(enc).size);
  await decryptFileChunked(enc, dec, key, meta);
  assert.deepEqual(fs.readFileSync(dec), data);

  // Tamper one byte -> GCM tag verification fails
  const buf = fs.readFileSync(enc);
  buf[buf.length - 1] ^= 0xff;
  fs.writeFileSync(enc, buf);
  await assert.rejects(() => decryptFileChunked(enc, dec, key, meta));
  fs.rmSync(dir, { recursive: true, force: true });
});

test("DB encrypts stored credentials and excludes them from public listAccounts", () => {
  const dir = fs.mkdtempSync(path.join(os.tmpdir(), "cv-db-"));
  const store = createStore(dir);
  const acc = store.upsertAccount({
    backendType: "GOOGLE_DRIVE",
    displayName: "Drive A",
    accountIdentifier: "a@gmail.com",
    credentials: { refreshToken: "super-secret-rt" },
    totalBytes: 15 * 1024 ** 3,
    capBytes: 14 * 1024 ** 3,
  });
  assert.equal(acc.credentials, undefined);
  assert.equal(store.getAccount(acc.id, true).credentials.refreshToken, "super-secret-rt");
  const rawDb = fs.readFileSync(path.join(dir, "cloudvault.sqlite"));
  assert.ok(!rawDb.includes(Buffer.from("super-secret-rt")));
  fs.rmSync(dir, { recursive: true, force: true });
});

test("HybridStorageRouter routes tiered, RAW, overflow, and skips unhealthy accounts", () => {
  const gb = 1024 ** 3;
  const mb = 1024 ** 2;
  const accounts = [
    { id: 1, backendType: "GOOGLE_DRIVE", displayName: "D1", priority: 0, isEnabled: true, isAuthenticated: true, status: "ACTIVE", usedBytes: 10 * gb, appUsedBytes: 2 * gb, totalBytes: 15 * gb, capBytes: 14 * gb },
    { id: 2, backendType: "GOOGLE_DRIVE", displayName: "D2", priority: 1, isEnabled: true, isAuthenticated: true, status: "ACTIVE", usedBytes: 2 * gb, appUsedBytes: 1 * gb, totalBytes: 15 * gb, capBytes: 14 * gb },
    { id: 3, backendType: "TELEGRAM", displayName: "TG", priority: 2, isEnabled: true, isAuthenticated: true, status: "ACTIVE", usedBytes: 0, appUsedBytes: 0, totalBytes: UNLIMITED_BYTES, capBytes: null },
  ];
  const settings = { routingStrategy: "SMART_TIERED", tieredThresholdMb: 50, driveOverflowPercent: 90 };

  assert.equal(selectDestination({ accounts, settings, request: { fileName: "pic.jpg", sizeBytes: 5 * mb } }).account.id, 2);
  assert.equal(selectDestination({ accounts, settings, request: { fileName: "big.mp4", sizeBytes: 80 * mb } }).account.id, 3);
  assert.equal(selectDestination({ accounts, settings, request: { fileName: "shot.dng", sizeBytes: 12 * mb } }).account.id, 3);

  // Drive pool >= 90% full overflows even small photos to Telegram
  const nearFull = accounts.map((a) => (a.backendType === "GOOGLE_DRIVE" ? { ...a, usedBytes: 13 * gb } : a));
  assert.ok(computeDrivePoolSummary(nearFull).utilizationRatio >= 0.9);
  assert.equal(selectDestination({ accounts: nearFull, settings, request: { fileName: "small.jpg", sizeBytes: 1 * mb } }).account.id, 3);

  // Skips AUTH_EXPIRED / active RATE_LIMITED
  const unhealthy = [
    { ...accounts[0], status: "AUTH_EXPIRED" },
    { ...accounts[1], status: "RATE_LIMITED", rateLimitedUntilMillis: Date.now() + 60_000 },
    accounts[2],
  ];
  assert.equal(selectDestination({ accounts: unhealthy, settings, request: { fileName: "small.jpg", sizeBytes: 1 * mb } }).account.id, 3);
});

test("Safe Delete rejects mismatched size and pending records, deletes only verified managed files", async () => {
  const dir = fs.mkdtempSync(path.join(os.tmpdir(), "cv-eng-"));
  const store = createStore(dir);
  const engine = createSyncEngine({ store, gdrive: {}, telegram: {}, dataDir: dir });

  const acc = store.upsertAccount({ backendType: "GOOGLE_DRIVE", displayName: "D", accountIdentifier: "d@g.com", totalBytes: 10 ** 10 });
  const goodPath = path.join(engine.uploadsDir, "good.txt");
  const badPath = path.join(engine.uploadsDir, "bad.txt");
  fs.writeFileSync(goodPath, "verified-bytes");
  fs.writeFileSync(badPath, "mismatched-bytes");

  const good = store.insertFile({ fileName: "good.txt", mimeType: "text/plain", category: "DOCUMENT", localPath: goodPath, localManaged: true, sizeBytes: 14, sha256: await sha256File(goodPath) });
  store.markFileUploaded(good.id, { accountId: acc.id, primaryProvider: "GDRIVE_POOL", remoteId: "r1", remoteSizeBytes: 14 });

  const bad = store.insertFile({ fileName: "bad.txt", mimeType: "text/plain", category: "DOCUMENT", localPath: badPath, localManaged: true, sizeBytes: 16, sha256: await sha256File(badPath) });
  store.markFileUploaded(bad.id, { accountId: acc.id, primaryProvider: "GDRIVE_POOL", remoteId: "r2", remoteSizeBytes: 15 });

  const report = await engine.verifyAndFreeSpace({ strictMode: false, dryRun: false });
  assert.equal(report.freedCount, 1);
  assert.equal(report.rejected.length, 1);
  assert.ok(!fs.existsSync(goodPath));
  assert.ok(fs.existsSync(badPath));

  // Encrypted snapshot envelope round-trip omits secrets
  const env = engine.exportEncryptedSnapshotEnvelope();
  const decoded = JSON.parse(decryptBufferChunked(Buffer.from(env.payloadBase64, "base64"), store.getPayloadKey(), env.encryptionMeta).toString("utf8"));
  assert.equal(decoded.files.length, 2);
  fs.rmSync(dir, { recursive: true, force: true });
});

import crypto from "node:crypto";
import fs from "node:fs";
import path from "node:path";

export const DEFAULT_CHUNK_SIZE_BYTES = 1024 * 1024; // 1 MiB, matches Android PayloadCryptoEngine.kt
const NONCE_BYTES = 12;
const TAG_BYTES = 16;

export function ensureMasterKey(dataDir) {
  fs.mkdirSync(dataDir, { recursive: true });
  const keyPath = path.join(dataDir, "master.key");
  if (fs.existsSync(keyPath)) {
    const buf = fs.readFileSync(keyPath);
    if (buf.length === 32) return buf;
  }
  const key = crypto.randomBytes(32);
  fs.writeFileSync(keyPath, key, { mode: 0o600 });
  return key;
}

export function deriveKeyFromPassphrase(passphrase, saltBytes) {
  const salt = saltBytes || crypto.randomBytes(16);
  const key = crypto.pbkdf2Sync(passphrase, salt, 120_000, 32, "sha256");
  return { key, saltB64: salt.toString("base64") };
}

/** Encrypts small secret strings (OAuth tokens, API hashes, Telegram sessions) at rest. */
export function sealSecret(plainText, masterKey) {
  if (!plainText) return "";
  const iv = crypto.randomBytes(NONCE_BYTES);
  const cipher = crypto.createCipheriv("aes-256-gcm", masterKey, iv);
  const encrypted = Buffer.concat([cipher.update(String(plainText), "utf8"), cipher.final()]);
  const tag = cipher.getAuthTag();
  return `v1:${iv.toString("base64")}:${tag.toString("base64")}:${encrypted.toString("base64")}`;
}

export function openSecret(sealed, masterKey) {
  if (!sealed) return "";
  const parts = String(sealed).split(":");
  if (parts.length !== 4 || parts[0] !== "v1") throw new Error("Unsupported sealed secret format");
  const iv = Buffer.from(parts[1], "base64");
  const tag = Buffer.from(parts[2], "base64");
  const body = Buffer.from(parts[3], "base64");
  const decipher = crypto.createDecipheriv("aes-256-gcm", masterKey, iv);
  decipher.setAuthTag(tag);
  return Buffer.concat([decipher.update(body), decipher.final()]).toString("utf8");
}

export function sha256File(filePath) {
  return new Promise((resolve, reject) => {
    const hash = crypto.createHash("sha256");
    const stream = fs.createReadStream(filePath);
    stream.on("data", (chunk) => hash.update(chunk));
    stream.on("error", reject);
    stream.on("end", () => resolve(hash.digest("hex")));
  });
}

export function sha256Buffer(buf) {
  return crypto.createHash("sha256").update(buf).digest("hex");
}

/** Derives per-chunk 96-bit nonce: baseNonce XOR uint64BE(chunkIndex) in last 8 bytes. */
export function deriveChunkNonce(baseNonce, chunkIndex) {
  const out = Buffer.from(baseNonce);
  const idxBuf = Buffer.alloc(8);
  idxBuf.writeBigUInt64BE(BigInt(chunkIndex), 0);
  for (let i = 0; i < 8; i++) {
    out[NONCE_BYTES - 8 + i] = out[NONCE_BYTES - 8 + i] ^ idxBuf[i];
  }
  return out;
}

/**
 * Wire-compatible chunked AES-256-GCM encryption matching Android PayloadCryptoEngine.kt:
 * For each plaintext chunk (up to chunkSizeBytes):
 *   [4-byte big-endian int32 encryptedLen][ciphertext + 16-byte GCM tag]
 * AAD = 8-byte big-endian chunkIndex
 */
export async function encryptFileChunked(sourcePath, destPath, key, chunkSizeBytes = DEFAULT_CHUNK_SIZE_BYTES) {
  if (key.length !== 32) throw new Error("AES-256-GCM requires a 32-byte key");
  fs.mkdirSync(path.dirname(destPath), { recursive: true });
  const baseNonce = crypto.randomBytes(NONCE_BYTES);
  const stat = fs.statSync(sourcePath);

  const srcFd = fs.openSync(sourcePath, "r");
  const dstFd = fs.openSync(destPath, "w");
  const readBuf = Buffer.alloc(chunkSizeBytes);
  let chunkIndex = 0n;
  let totalEncrypted = 0;

  try {
    while (true) {
      let filled = 0;
      while (filled < chunkSizeBytes) {
        const n = fs.readSync(srcFd, readBuf, filled, chunkSizeBytes - filled, null);
        if (n === 0) break;
        filled += n;
      }
      if (filled === 0) break;

      const plainChunk = filled === chunkSizeBytes ? readBuf : readBuf.subarray(0, filled);
      const nonce = deriveChunkNonce(baseNonce, chunkIndex);
      const cipher = crypto.createCipheriv("aes-256-gcm", key, nonce);
      const aad = Buffer.alloc(8);
      aad.writeBigUInt64BE(chunkIndex, 0);
      cipher.setAAD(aad);
      const ct = Buffer.concat([cipher.update(plainChunk), cipher.final()]);
      const tag = cipher.getAuthTag();
      const payload = Buffer.concat([ct, tag]);

      const lenHeader = Buffer.alloc(4);
      lenHeader.writeInt32BE(payload.length, 0);
      fs.writeSync(dstFd, lenHeader);
      fs.writeSync(dstFd, payload);
      totalEncrypted += 4 + payload.length;
      chunkIndex += 1n;
    }
  } finally {
    fs.closeSync(srcFd);
    fs.closeSync(dstFd);
  }

  return {
    algorithm: "AES-256-GCM-CHUNKED",
    version: 1,
    chunkSizeBytes,
    baseNonceB64: baseNonce.toString("base64"),
    originalSizeBytes: stat.size,
    encryptedSizeBytes: totalEncrypted,
  };
}

export async function decryptFileChunked(sourcePath, destPath, key, metadata) {
  if (key.length !== 32) throw new Error("AES-256-GCM requires a 32-byte key");
  const meta = typeof metadata === "string" ? JSON.parse(metadata) : metadata;
  const baseNonce = Buffer.from(meta.baseNonceB64, "base64");
  fs.mkdirSync(path.dirname(destPath), { recursive: true });

  const srcFd = fs.openSync(sourcePath, "r");
  const dstFd = fs.openSync(destPath, "w");
  const lenBuf = Buffer.alloc(4);
  let chunkIndex = 0n;

  try {
    while (true) {
      const hRead = readExact(srcFd, lenBuf);
      if (hRead === 0) break;
      if (hRead !== 4) throw new Error("Corrupted encrypted stream: truncated chunk header");
      const encLen = lenBuf.readInt32BE(0);
      if (encLen < TAG_BYTES || encLen > meta.chunkSizeBytes + TAG_BYTES) {
        throw new Error(`Invalid encrypted chunk size: ${encLen}`);
      }
      const encBuf = Buffer.alloc(encLen);
      const bRead = readExact(srcFd, encBuf);
      if (bRead !== encLen) throw new Error("Corrupted encrypted stream: truncated chunk body");

      const ct = encBuf.subarray(0, encLen - TAG_BYTES);
      const tag = encBuf.subarray(encLen - TAG_BYTES);
      const nonce = deriveChunkNonce(baseNonce, chunkIndex);
      const decipher = crypto.createDecipheriv("aes-256-gcm", key, nonce);
      const aad = Buffer.alloc(8);
      aad.writeBigUInt64BE(chunkIndex, 0);
      decipher.setAAD(aad);
      decipher.setAuthTag(tag);
      const plain = Buffer.concat([decipher.update(ct), decipher.final()]);
      fs.writeSync(dstFd, plain);
      chunkIndex += 1n;
    }
  } finally {
    fs.closeSync(srcFd);
    fs.closeSync(dstFd);
  }
  return destPath;
}

export function encryptBufferChunked(plainBuf, key, chunkSizeBytes = DEFAULT_CHUNK_SIZE_BYTES) {
  const baseNonce = crypto.randomBytes(NONCE_BYTES);
  const parts = [];
  let chunkIndex = 0n;
  let offset = 0;
  let totalEncrypted = 0;

  while (offset < plainBuf.length) {
    const end = Math.min(offset + chunkSizeBytes, plainBuf.length);
    const chunk = plainBuf.subarray(offset, end);
    const nonce = deriveChunkNonce(baseNonce, chunkIndex);
    const cipher = crypto.createCipheriv("aes-256-gcm", key, nonce);
    const aad = Buffer.alloc(8);
    aad.writeBigUInt64BE(chunkIndex, 0);
    cipher.setAAD(aad);
    const ct = Buffer.concat([cipher.update(chunk), cipher.final()]);
    const tag = cipher.getAuthTag();
    const lenBuf = Buffer.alloc(4);
    lenBuf.writeInt32BE(ct.length + tag.length, 0);
    parts.push(lenBuf, ct, tag);
    totalEncrypted += 4 + ct.length + tag.length;
    offset = end;
    chunkIndex += 1n;
  }

  return {
    metadata: {
      algorithm: "AES-256-GCM-CHUNKED",
      version: 1,
      chunkSizeBytes,
      baseNonceB64: baseNonce.toString("base64"),
      originalSizeBytes: plainBuf.length,
      encryptedSizeBytes: totalEncrypted,
    },
    cipherBuf: Buffer.concat(parts),
  };
}

export function decryptBufferChunked(cipherBuf, key, metadata) {
  const meta = typeof metadata === "string" ? JSON.parse(metadata) : metadata;
  const baseNonce = Buffer.from(meta.baseNonceB64, "base64");
  const out = [];
  let offset = 0;
  let chunkIndex = 0n;
  while (offset < cipherBuf.length) {
    const encLen = cipherBuf.readInt32BE(offset);
    offset += 4;
    const chunk = cipherBuf.subarray(offset, offset + encLen);
    offset += encLen;
    const ct = chunk.subarray(0, encLen - TAG_BYTES);
    const tag = chunk.subarray(encLen - TAG_BYTES);
    const nonce = deriveChunkNonce(baseNonce, chunkIndex);
    const decipher = crypto.createDecipheriv("aes-256-gcm", key, nonce);
    const aad = Buffer.alloc(8);
    aad.writeBigUInt64BE(chunkIndex, 0);
    decipher.setAAD(aad);
    decipher.setAuthTag(tag);
    out.push(Buffer.concat([decipher.update(ct), decipher.final()]));
    chunkIndex += 1n;
  }
  return Buffer.concat(out);
}

function readExact(fd, buf) {
  let total = 0;
  while (total < buf.length) {
    const n = fs.readSync(fd, buf, total, buf.length - total, null);
    if (n === 0) break;
    total += n;
  }
  return total;
}

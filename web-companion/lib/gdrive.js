import fs from "node:fs";
import { Readable } from "node:stream";
import { pipeline } from "node:stream/promises";

const DRIVE_API = "https://www.googleapis.com/drive/v3";
const DRIVE_UPLOAD = "https://www.googleapis.com/upload/drive/v3";
const TOKEN_URL = "https://oauth2.googleapis.com/token";
const AUTH_URL = "https://accounts.google.com/o/oauth2/v2/auth";
export const DRIVE_CHUNK_SIZE = 4 * 1024 * 1024; // 4 MiB (multiple of 256 KiB)

export class DriveApiError extends Error {
  constructor(statusCode, message, retryAfterMs = null) {
    super(message);
    this.statusCode = statusCode;
    this.retryAfterMs = retryAfterMs;
    this.isRateLimited = statusCode === 429 || (
      statusCode === 403 && /rateLimitExceeded|userRateLimitExceeded/i.test(message)
    );
    this.isAuthExpired = statusCode === 401;
  }
}

function parseRetryAfterMs(headerVal) {
  if (!headerVal) return null;
  const sec = Number(String(headerVal).trim());
  return Number.isFinite(sec) && sec > 0 ? Math.min(sec * 1000, 60_000) : null;
}

async function withBackoff(fn, maxAttempts = 3, baseDelayMs = 800) {
  let lastErr;
  for (let attempt = 0; attempt < maxAttempts; attempt++) {
    try {
      return await fn();
    } catch (err) {
      lastErr = err;
      const retryable = err instanceof DriveApiError && (err.isRateLimited || (err.statusCode >= 500 && err.statusCode <= 504));
      if (!retryable || attempt === maxAttempts - 1) throw err;
      const waitMs = err.retryAfterMs ?? Math.min(baseDelayMs * (2 ** attempt), 30_000);
      await new Promise((r) => setTimeout(r, waitMs));
    }
  }
  throw lastErr;
}

export function createGoogleDriveClient(store) {
  const tokenCache = new Map(); // accountId -> { accessToken, expiresAt }

  function buildAuthUrl({ clientId, redirectUri, state }) {
    const params = new URLSearchParams({
      client_id: clientId,
      redirect_uri: redirectUri,
      response_type: "code",
      scope: "https://www.googleapis.com/auth/drive.file https://www.googleapis.com/auth/userinfo.email",
      access_type: "offline",
      prompt: "consent select_account",
      state,
    });
    return `${AUTH_URL}?${params.toString()}`;
  }

  async function exchangeCodeForTokens({ clientId, clientSecret, code, redirectUri }) {
    const body = new URLSearchParams({
      code,
      client_id: clientId,
      client_secret: clientSecret,
      redirect_uri: redirectUri,
      grant_type: "authorization_code",
    });
    const res = await fetch(TOKEN_URL, {
      method: "POST",
      headers: { "Content-Type": "application/x-www-form-urlencoded" },
      body,
    });
    const text = await res.text();
    if (!res.ok) throw new DriveApiError(res.status, `OAuth code exchange failed (${res.status})`);
    return JSON.parse(text);
  }

  async function refreshAccessToken({ clientId, clientSecret, refreshToken }) {
    const body = new URLSearchParams({
      client_id: clientId,
      client_secret: clientSecret,
      refresh_token: refreshToken,
      grant_type: "refresh_token",
    });
    const res = await fetch(TOKEN_URL, {
      method: "POST",
      headers: { "Content-Type": "application/x-www-form-urlencoded" },
      body,
    });
    const text = await res.text();
    if (!res.ok) throw new DriveApiError(res.status, `OAuth token refresh failed (${res.status})`);
    return JSON.parse(text);
  }

  async function getFreshAccessToken(accountId) {
    const cached = tokenCache.get(accountId);
    if (cached && cached.expiresAt - Date.now() > 60_000) return cached.accessToken;

    const acc = store.getAccount(accountId, true);
    if (!acc || !acc.credentials?.refreshToken) {
      throw new DriveApiError(401, "Missing refresh token — reconnect Google Drive account");
    }
    const globalCfg = store.getGoogleOAuthConfig();
    const clientId = acc.credentials.clientId || globalCfg.clientId;
    const clientSecret = acc.credentials.clientSecret || globalCfg.clientSecret;
    if (!clientId || !clientSecret) {
      throw new DriveApiError(401, "Missing Google OAuth Client ID or Client Secret in Settings");
    }

    const tok = await refreshAccessToken({
      clientId,
      clientSecret,
      refreshToken: acc.credentials.refreshToken,
    });
    const entry = {
      accessToken: tok.access_token,
      expiresAt: Date.now() + Number(tok.expires_in || 3600) * 1000,
    };
    tokenCache.set(accountId, entry);
    return entry.accessToken;
  }

  async function getAboutQuota(accessToken) {
    return withBackoff(async () => {
      const res = await fetch(`${DRIVE_API}/about?fields=storageQuota,user`, {
        headers: { Authorization: `Bearer ${accessToken}` },
      });
      const text = await res.text();
      if (!res.ok) {
        throw new DriveApiError(res.status, `Drive about.get failed (${res.status}): ${text}`, parseRetryAfterMs(res.headers.get("retry-after")));
      }
      return JSON.parse(text);
    });
  }

  async function ensureSingleFolder(accessToken, segmentName, parentId = null) {
    const qName = segmentName.replace(/\\/g, "\\\\").replace(/'/g, "\\'");
    const parentClause = parentId ? ` and '${parentId}' in parents` : "";
    const q = `name='${qName}' and mimeType='application/vnd.google-apps.folder'${parentClause} and trashed=false`;
    const listRes = await fetch(`${DRIVE_API}/files?q=${encodeURIComponent(q)}&fields=files(id,name)`, {
      headers: { Authorization: `Bearer ${accessToken}` },
    });
    if (listRes.ok) {
      const data = await listRes.json();
      if (data.files?.length) return data.files[0].id;
    }

    const payload = { name: segmentName, mimeType: "application/vnd.google-apps.folder" };
    if (parentId) payload.parents = [parentId];
    return withBackoff(async () => {
      const createRes = await fetch(`${DRIVE_API}/files?fields=id,name`, {
        method: "POST",
        headers: {
          Authorization: `Bearer ${accessToken}`,
          "Content-Type": "application/json",
        },
        body: JSON.stringify(payload),
      });
      const text = await createRes.text();
      if (!createRes.ok) {
        throw new DriveApiError(createRes.status, `Create folder failed (${createRes.status}): ${text}`, parseRetryAfterMs(createRes.headers.get("retry-after")));
      }
      return JSON.parse(text).id;
    });
  }

  async function ensureFolderPath(accessToken, folderPath = "CloudVault") {
    const parts = String(folderPath).split("/").map((p) => p.trim()).filter(Boolean);
    let parentId = null;
    for (const seg of parts) parentId = await ensureSingleFolder(accessToken, seg, parentId);
    return parentId;
  }

  async function uploadFileResumable({ accountId, filePath, fileName, mimeType, folderPath = "CloudVault", onProgress }) {
    const accessToken = await getFreshAccessToken(accountId);
    const parentId = await ensureFolderPath(accessToken, folderPath);
    const stat = fs.statSync(filePath);
    const totalBytes = stat.size;

    const sessionUri = await withBackoff(async () => {
      const res = await fetch(`${DRIVE_UPLOAD}/files?uploadType=resumable&fields=id,name,size,md5Checksum`, {
        method: "POST",
        headers: {
          Authorization: `Bearer ${accessToken}`,
          "Content-Type": "application/json; charset=UTF-8",
          "X-Upload-Content-Type": mimeType || "application/octet-stream",
          "X-Upload-Content-Length": String(totalBytes),
        },
        body: JSON.stringify({ name: fileName, parents: parentId ? [parentId] : undefined }),
      });
      if (!res.ok) {
        const text = await res.text();
        throw new DriveApiError(res.status, `Drive resumable init failed (${res.status}): ${text}`, parseRetryAfterMs(res.headers.get("retry-after")));
      }
      const loc = res.headers.get("location");
      if (!loc) throw new Error("Drive resumable session missing Location header");
      return loc;
    });

    if (totalBytes === 0) {
      const res = await fetch(sessionUri, {
        method: "PUT",
        headers: { "Content-Length": "0" },
      });
      const text = await res.text();
      if (!res.ok) throw new DriveApiError(res.status, `Drive empty upload failed (${res.status}): ${text}`);
      const meta = JSON.parse(text);
      onProgress?.(0, 0);
      return { remoteId: meta.id, remoteMetadata: JSON.stringify(meta), remoteSizeBytes: Number(meta.size || 0) };
    }

    const fd = fs.openSync(filePath, "r");
    let offset = 0;
    let finalMeta = null;
    try {
      while (offset < totalBytes) {
        const len = Math.min(DRIVE_CHUNK_SIZE, totalBytes - offset);
        const buf = Buffer.alloc(len);
        let filled = 0;
        while (filled < len) {
          const n = fs.readSync(fd, buf, filled, len - filled, offset + filled);
          if (n === 0) break;
          filled += n;
        }
        const chunk = filled === len ? buf : buf.subarray(0, filled);
        const end = offset + chunk.length - 1;
        const outcome = await withBackoff(async () => {
          const res = await fetch(sessionUri, {
            method: "PUT",
            headers: {
              "Content-Type": mimeType || "application/octet-stream",
              "Content-Range": `bytes ${offset}-${end}/${totalBytes}`,
            },
            body: chunk,
          });
          if (res.status === 308) {
            const range = res.headers.get("range");
            const m = range && range.match(/bytes=\d+-(\d+)/);
            const nextOffset = m ? Number(m[1]) + 1 : end + 1;
            return { done: false, nextOffset };
          }
          const text = await res.text();
          if (res.status >= 200 && res.status < 300) {
            return { done: true, meta: JSON.parse(text) };
          }
          throw new DriveApiError(res.status, `Drive chunk upload failed (${res.status}): ${text}`, parseRetryAfterMs(res.headers.get("retry-after")));
        });

        if (outcome.done) {
          finalMeta = outcome.meta;
          offset = totalBytes;
          onProgress?.(totalBytes, totalBytes);
        } else {
          offset = outcome.nextOffset;
          onProgress?.(offset, totalBytes);
        }
      }
    } finally {
      fs.closeSync(fd);
    }

    if (!finalMeta) throw new Error("Drive upload ended before server confirmation");
    return {
      remoteId: finalMeta.id,
      remoteMetadata: JSON.stringify(finalMeta),
      remoteSizeBytes: Number(finalMeta.size || totalBytes),
    };
  }

  async function fetchRangeStream({ accountId, fileId, rangeHeader }) {
    const accessToken = await getFreshAccessToken(accountId);
    const headers = { Authorization: `Bearer ${accessToken}` };
    if (rangeHeader) headers.Range = rangeHeader;
    const res = await fetch(`${DRIVE_API}/files/${encodeURIComponent(fileId)}?alt=media`, { headers });
    if (!res.ok) {
      const text = await res.text();
      throw new DriveApiError(res.status, `Drive stream failed (${res.status}): ${text}`, parseRetryAfterMs(res.headers.get("retry-after")));
    }
    return {
      status: res.status,
      contentType: res.headers.get("content-type"),
      contentLength: res.headers.get("content-length"),
      contentRange: res.headers.get("content-range"),
      nodeStream: Readable.fromWeb(res.body),
    };
  }

  async function downloadToFile({ accountId, fileId, destPath }) {
    const { nodeStream } = await fetchRangeStream({ accountId, fileId, rangeHeader: null });
    await pipeline(nodeStream, fs.createWriteStream(destPath));
    return destPath;
  }

  async function deleteFile({ accountId, fileId }) {
    const accessToken = await getFreshAccessToken(accountId);
    await withBackoff(async () => {
      const res = await fetch(`${DRIVE_API}/files/${encodeURIComponent(fileId)}`, {
        method: "DELETE",
        headers: { Authorization: `Bearer ${accessToken}` },
      });
      if (!res.ok && res.status !== 404) {
        const text = await res.text();
        throw new DriveApiError(res.status, `Drive delete failed (${res.status}): ${text}`, parseRetryAfterMs(res.headers.get("retry-after")));
      }
    });
  }

  async function syncQuota(accountId) {
    try {
      const accessToken = await getFreshAccessToken(accountId);
      const about = await getAboutQuota(accessToken);
      const used = Number(about.storageQuota?.usage || 0);
      const limit = Number(about.storageQuota?.limit || 15 * 1024 * 1024 * 1024);
      store.updateAccountQuota(accountId, used, limit, "ACTIVE", null);
      return { ok: true, usedBytes: used, totalBytes: limit, email: about.user?.emailAddress };
    } catch (err) {
      if (err instanceof DriveApiError && err.isRateLimited) {
        store.updateAccountPatch(accountId, { status: "RATE_LIMITED", rateLimitedUntilMillis: Date.now() + (err.retryAfterMs || 300_000) });
      } else if (err instanceof DriveApiError && err.isAuthExpired) {
        store.updateAccountPatch(accountId, { status: "AUTH_EXPIRED", rateLimitedUntilMillis: null });
      }
      return { ok: false, error: err.message };
    }
  }

  function clearTokenCache(accountId) {
    tokenCache.delete(accountId);
  }

  return {
    buildAuthUrl, exchangeCodeForTokens, refreshAccessToken,
    getFreshAccessToken, getAboutQuota, ensureFolderPath,
    uploadFileResumable, fetchRangeStream, downloadToFile, deleteFile,
    syncQuota, clearTokenCache,
  };
}

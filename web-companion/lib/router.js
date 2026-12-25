const RAW_EXTENSIONS = new Set(["dng", "raw", "cr2", "cr3", "nef", "arw", "orf", "rw2", "raf", "srw"]);
export const UNLIMITED_BYTES = 10 ** 15; // Safe JSON integer threshold (~1 PB) used to represent Telegram unlimited storage

export function isRawMedia(fileName = "", mimeType = "") {
  const ext = String(fileName).split(".").pop().toLowerCase();
  if (RAW_EXTENSIONS.has(ext)) return true;
  const mime = String(mimeType).toLowerCase();
  return mime.includes("x-adobe-dng") || mime.includes("x-canon-cr") || mime.includes("x-nikon-nef") || mime.includes("raw");
}

export function isCurrentlyRateLimited(account, nowMillis = Date.now()) {
  if (account.status !== "RATE_LIMITED") return false;
  if (!account.rateLimitedUntilMillis) return true;
  return account.rateLimitedUntilMillis > nowMillis;
}

export function remainingEffectiveBytes(account) {
  const isUnlim = account.backendType === "TELEGRAM" || account.totalBytes >= UNLIMITED_BYTES || account.totalBytes === 0;
  const quotaRem = isUnlim ? UNLIMITED_BYTES : Math.max(0, Number(account.totalBytes) - Number(account.usedBytes));
  const capRem = account.capBytes != null
    ? Math.max(0, Number(account.capBytes) - Math.max(Number(account.usedBytes), Number(account.appUsedBytes)))
    : UNLIMITED_BYTES;
  return Math.min(quotaRem, capRem);
}

export function isAccountEligible(account, fileSizeBytes, nowMillis = Date.now()) {
  if (!account.isEnabled || !account.isAuthenticated) return false;
  if (account.status === "AUTH_EXPIRED") return false;
  if (isCurrentlyRateLimited(account, nowMillis)) return false;
  if (fileSizeBytes < 0) return false;
  return fileSizeBytes <= remainingEffectiveBytes(account);
}

export function computeDrivePoolSummary(accounts, nowMillis = Date.now()) {
  const drives = accounts.filter(
    (a) => a.backendType === "GOOGLE_DRIVE" && a.isEnabled && a.isAuthenticated &&
      a.status !== "AUTH_EXPIRED" && !isCurrentlyRateLimited(a, nowMillis),
  );
  if (!drives.length) {
    return { accountCount: 0, totalBytes: 0, usedBytes: 0, effectiveCapBytes: 0, freeBytes: 0, utilizationRatio: 1 };
  }
  let totalBytes = 0;
  let usedBytes = 0;
  let effectiveCapBytes = 0;
  let freeBytes = 0;
  for (const acc of drives) {
    const limit = Number(acc.totalBytes || 0);
    const cap = acc.capBytes != null ? Math.min(Number(acc.capBytes), limit || Number(acc.capBytes)) : limit;
    totalBytes += limit;
    effectiveCapBytes += cap;
    usedBytes += Math.max(Number(acc.usedBytes || 0), Number(acc.appUsedBytes || 0));
    const rem = remainingEffectiveBytes(acc);
    if (rem < UNLIMITED_BYTES) freeBytes += rem;
  }
  const denom = effectiveCapBytes || totalBytes;
  return {
    accountCount: drives.length,
    totalBytes,
    usedBytes,
    effectiveCapBytes: denom,
    freeBytes,
    utilizationRatio: denom > 0 ? Math.min(1, usedBytes / denom) : 0,
  };
}

function pickMostFree(accounts) {
  return [...accounts].sort(
    (a, b) => remainingEffectiveBytes(b) - remainingEffectiveBytes(a) || a.priority - b.priority || a.id - b.id,
  )[0] || null;
}

function pickPriority(accounts) {
  return [...accounts].sort(
    (a, b) => a.priority - b.priority || remainingEffectiveBytes(b) - remainingEffectiveBytes(a) || a.id - b.id,
  )[0] || null;
}

export function matchFolderRoute(routes, bucketName = "", localPath = "") {
  const hay = `${bucketName || ""} ${localPath || ""}`.toLowerCase();
  return routes.find((r) => r.isEnabled && r.preferredBackendType && hay.includes(r.folderKey.toLowerCase())) || null;
}

export function selectDestination({ accounts, routes = [], settings, request, nowMillis = Date.now() }) {
  const eligible = accounts.filter((a) => isAccountEligible(a, request.sizeBytes, nowMillis));
  if (!eligible.length) return null;

  const strategy = settings.routingStrategy || "SMART_TIERED";
  const thresholdBytes = Number(settings.tieredThresholdMb || 50) * 1024 * 1024;
  const overflowRatio = Number(settings.driveOverflowPercent || 90) / 100;

  if (request.preferredBackendType) {
    const matches = eligible.filter((a) => a.backendType === request.preferredBackendType);
    if (matches.length) {
      const picked = strategy === "PRIORITY" ? pickPriority(matches) : pickMostFree(matches);
      return { account: picked, primaryProvider: labelFor(picked.backendType), reason: `Per-folder override → ${request.preferredBackendType}` };
    }
  }

  if (strategy === "PRIORITY") {
    const picked = pickPriority(eligible);
    return { account: picked, primaryProvider: labelFor(picked.backendType), reason: "Selected by PRIORITY order" };
  }
  if (strategy === "MOST_FREE_SPACE") {
    const picked = pickMostFree(eligible);
    return { account: picked, primaryProvider: labelFor(picked.backendType), reason: "Selected by MOST_FREE_SPACE" };
  }

  const drives = eligible.filter((a) => a.backendType === "GOOGLE_DRIVE");
  const telegrams = eligible.filter((a) => a.backendType === "TELEGRAM");
  const pool = computeDrivePoolSummary(accounts, nowMillis);

  if (request.isThumbnail || request.isMetadataBackup) {
    const picked = pickMostFree(drives) || pickMostFree(telegrams);
    return picked ? { account: picked, primaryProvider: labelFor(picked.backendType), reason: "Drive pool for thumbnail/metadata backup" } : null;
  }

  const isRaw = isRawMedia(request.fileName, request.mimeType);
  const exceeds = request.sizeBytes > thresholdBytes;
  const nearFull = pool.accountCount > 0 && pool.utilizationRatio >= overflowRatio;

  if (isRaw || exceeds || nearFull) {
    const reason = isRaw
      ? "RAW media routed to Telegram unlimited vault"
      : exceeds
        ? `Exceeds ${settings.tieredThresholdMb} MB threshold → Telegram`
        : `Drive pool ≥ ${settings.driveOverflowPercent}% full → overflow to Telegram`;
    const tg = pickMostFree(telegrams);
    if (tg) return { account: tg, primaryProvider: "TELEGRAM", reason };
    const fallback = pickMostFree(drives);
    return fallback ? { account: fallback, primaryProvider: "GDRIVE_POOL", reason: `${reason} (fallback to Drive pool)` } : null;
  }

  const drive = pickMostFree(drives);
  if (drive) {
    return { account: drive, primaryProvider: "GDRIVE_POOL", reason: `Standard file ≤ ${settings.tieredThresholdMb} MB → most free Drive account` };
  }
  const tg = pickMostFree(telegrams);
  return tg ? { account: tg, primaryProvider: "TELEGRAM", reason: "No Drive account connected → Telegram" } : null;
}

function labelFor(backendType) {
  return backendType === "GOOGLE_DRIVE" ? "GDRIVE_POOL" : backendType === "TELEGRAM" ? "TELEGRAM" : backendType;
}

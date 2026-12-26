import { execFile } from "node:child_process";
import fs from "node:fs";
import path from "node:path";
import { promisify } from "node:util";

const execFileAsync = promisify(execFile);

export const SCREENSHOT_CATEGORIES = [
  { id: "other", label: "Other", icon: "image" },
  { id: "shopping", label: "Shopping", icon: "shopping-bag" },
  { id: "finance", label: "Finance", icon: "wallet" },
  { id: "work", label: "Work", icon: "briefcase" },
  { id: "social_media", label: "Social Media", icon: "hash" },
  { id: "messages", label: "Messages", icon: "message-square" },
  { id: "documents", label: "Documents", icon: "file-text" },
  { id: "travel", label: "Travel", icon: "plane" },
  { id: "food", label: "Food", icon: "utensils" },
];

const VALID_CATEGORY_IDS = new Set(SCREENSHOT_CATEGORIES.map((c) => c.id));

// Deterministic weighted keyword rules (<1ms per screenshot, zero LLM cost)
const KEYWORD_RULES = {
  finance: {
    strong: ["upi", "utr", "gpay", "phonepe", "paytm", "ifsc", "payment successful", "neft", "imps"],
    normal: ["₹", "rs.", "inr", "debited", "credited", "paid to", "bank", "transaction", "balance", "receipt", "emi"],
  },
  shopping: {
    strong: ["amazon", "flipkart", "myntra", "ajio", "meesho", "order confirmed", "out for delivery"],
    normal: ["add to cart", "buy now", "m.r.p", "coupon", "checkout", "wishlist", "discount", "subtotal"],
  },
  work: {
    strong: ["github", "pull request", "stack trace", "leetcode", "jira", "slack", "localhost"],
    normal: ["commit", "zoom", "google meet", "notion", "error:", "exception", "import ", "function ", "class ", "terminal", "interview"],
  },
  social_media: {
    strong: ["instagram", "youtube", "reddit", "x.com", "linkedin"],
    normal: ["followers", "following", "subscribe", "repost", "likes", "views", "comments", "reels", "shorts", "share"],
  },
  messages: {
    strong: ["whatsapp", "telegram", "unread messages", "verification code"],
    normal: ["typing...", "last seen", "forwarded", "delivered", "sms", "otp", "replied to"],
  },
  documents: {
    strong: ["syllabus", "application form", "admit card", "timetable", "table of contents"],
    normal: ["pdf", "certificate", "roll no", "usn", "invoice", "agreement", "page 1", "marks", "semester"],
  },
  travel: {
    strong: ["pnr", "irctc", "indigo", "air india", "boarding pass", "make my trip", "makemytrip"],
    normal: ["flight", "train", "uber", "ola", "rapido", "check-in", "terminal", "gate", "hotel", "booking id"],
  },
  food: {
    strong: ["zomato", "swiggy", "blinkit", "zepto", "instamart"],
    normal: ["menu", "restaurant", "order delivered", "kcal", "biryani", "burger", "pizza", "cafe", "dining", "delivery partner"],
  },
};

const SCREENSHOT_NAME_RE = /^(screenshot|screen_shot|screen shot|scr_)/i;
const SCREENSHOT_PATH_RE = /screenshots?/i;

export function isValidScreenshotCategory(id) {
  return VALID_CATEGORY_IDS.has(String(id || ""));
}

export function isScreenshotRecord(record) {
  if (!record) return false;
  const mime = String(record.mimeType || "").toLowerCase();
  if (mime && !mime.startsWith("image/") && record.category !== "IMAGE") return false;
  const name = String(record.fileName || "");
  const bucket = String(record.bucketName || "");
  const localPath = String(record.localPath || "");
  return (
    SCREENSHOT_PATH_RE.test(bucket) ||
    SCREENSHOT_PATH_RE.test(localPath) ||
    SCREENSHOT_NAME_RE.test(name)
  );
}

/**
 * Rule-based weighted keyword classifier (<1ms, zero ML/battery cost).
 * Assigns a category when score >= 2 (either 1 strong brand match or 2+ normal keywords).
 */
export function classifyScreenshot(ocrText = "", fileName = "") {
  const haystack = `${String(fileName || "")}\n${String(ocrText || "")}`.toLowerCase();
  if (!haystack.trim()) return "other";

  let bestCategory = "other";
  let bestScore = 0;

  for (const [categoryId, rule] of Object.entries(KEYWORD_RULES)) {
    let score = 0;
    for (const kw of rule.strong) {
      if (haystack.includes(kw)) score += 2;
    }
    for (const kw of rule.normal) {
      if (haystack.includes(kw)) score += 1;
    }
    if (score > bestScore) {
      bestScore = score;
      bestCategory = categoryId;
    }
  }

  return bestScore >= 2 ? bestCategory : "other";
}

export function buildSortedCategorySummary(countsByCategory = {}) {
  return SCREENSHOT_CATEGORIES
    .map((c) => ({ ...c, count: Number(countsByCategory[c.id] || 0) }))
    .sort((a, b) => b.count - a.count || a.label.localeCompare(b.label));
}

/**
 * Pluggable OcrProvider interface:
 *   { name: string, isAvailable(): Promise<boolean>, recognize(imagePath: string): Promise<string> }
 * Automatically uses local `tesseract` CLI if installed, else optional `tesseract.js` if installed.
 * Never downloads huge models unexpectedly and never fakes extracted OCR text.
 */
export function createDefaultOcrProvider({ dataDir } = {}) {
  let cachedMode = null; // "cli" | "tesseract.js" | "none"
  let tesseractWorker = null;

  async function detectMode() {
    if (cachedMode !== null) return cachedMode;
    try {
      await execFileAsync("tesseract", ["--version"], { timeout: 3_000 });
      cachedMode = "cli";
      return cachedMode;
    } catch (_) {
      // Fall through to optional tesseract.js check
    }
    try {
      await import("tesseract.js");
      cachedMode = "tesseract.js";
      return cachedMode;
    } catch (_) {
      cachedMode = "none";
      return cachedMode;
    }
  }

  return {
    name: "auto-local-ocr",
    async isAvailable() {
      return (await detectMode()) !== "none";
    },
    async modeName() {
      return detectMode();
    },
    async recognize(imagePath) {
      const mode = await detectMode();
      if (mode === "none") return "";
      if (!imagePath || !fs.existsSync(imagePath)) return "";

      if (mode === "cli") {
        const { stdout } = await execFileAsync(
          "tesseract",
          [imagePath, "stdout", "-l", "eng", "--psm", "6"],
          { timeout: 25_000, maxBuffer: 4 * 1024 * 1024 },
        );
        return String(stdout || "").trim();
      }

      // Optional tesseract.js path (cached locally in data/tessdata)
      if (!tesseractWorker) {
        const { createWorker } = await import("tesseract.js");
        const cachePath = dataDir ? path.join(dataDir, "tessdata") : undefined;
        if (cachePath) fs.mkdirSync(cachePath, { recursive: true });
        tesseractWorker = await createWorker("eng", 1, cachePath ? { cachePath } : {});
      }
      const res = await tesseractWorker.recognize(imagePath);
      return String(res?.data?.text || "").trim();
    },
    async dispose() {
      if (tesseractWorker) {
        try { await tesseractWorker.terminate(); } catch (_) {}
        tesseractWorker = null;
      }
    },
  };
}

/**
 * Throttled single-threaded OCR indexing worker (concurrency = 1, short yield delay between images).
 * Never runs continuous polling; only starts when explicitly triggered by scan or upload.
 */
export function createScreenshotWorker({ store, ocrProvider, emit = () => {}, yieldMs = 120 }) {
  let running = false;
  let paused = false;
  let done = 0;
  let total = 0;
  let lastNote = "";

  function getStatus() {
    return { running, paused, done, total, lastNote };
  }

  function broadcast() {
    emit("screenshots", getStatus());
  }

  function syncNewScreenshots() {
    const files = store.listFiles();
    let detected = 0;
    for (const file of files) {
      if (!isScreenshotRecord(file)) continue;
      const before = store.getScreenshotRow(file.id);
      if (before) continue;
      const initialCat = classifyScreenshot("", file.fileName);
      store.upsertScreenshotPending(file.id, file.createdAtMillis, initialCat);
      detected++;
    }
    return detected;
  }

  async function processPending() {
    if (running) return getStatus();
    if (paused) return getStatus();

    const pending = store.listPendingScreenshots(1000);
    if (pending.length === 0) {
      running = false;
      done = 0;
      total = 0;
      lastNote = "";
      broadcast();
      return getStatus();
    }

    const ocrAvailable = await ocrProvider.isAvailable();
    lastNote = ocrAvailable
      ? ""
      : "No local OCR engine found (install tesseract or tesseract.js) — categorized by filename only.";

    running = true;
    done = 0;
    total = pending.length;
    broadcast();

    try {
      for (const item of pending) {
        if (paused) break;
        try {
          let ocrText = "";
          if (ocrAvailable && item.localPath && fs.existsSync(item.localPath)) {
            ocrText = await ocrProvider.recognize(item.localPath);
          }
          const category = classifyScreenshot(ocrText, item.fileName);
          store.saveScreenshotOcrResult(item.asset_id, {
            ocrText,
            status: "INDEXED",
            category,
          });
        } catch (err) {
          const fallbackCat = classifyScreenshot("", item.fileName);
          store.saveScreenshotOcrResult(item.asset_id, {
            ocrText: "",
            status: "FAILED",
            category: fallbackCat,
          });
        }
        done++;
        broadcast();
        if (yieldMs > 0) await new Promise((r) => setTimeout(r, yieldMs));
      }
    } finally {
      running = false;
      if (!paused) {
        done = total;
      }
      broadcast();
    }
    return getStatus();
  }

  async function scanAndIndex() {
    const added = syncNewScreenshots();
    const status = await processPending();
    return { added, status };
  }

  function pause() {
    paused = true;
    broadcast();
    return getStatus();
  }

  function resume() {
    paused = false;
    broadcast();
    processPending().catch(() => {});
    return getStatus();
  }

  function recategorizeAll() {
    const rows = store.listNonManualScreenshotsForRecategorize();
    let updated = 0;
    for (const r of rows) {
      const next = classifyScreenshot(r.ocr_text, r.fileName);
      if (next !== r.category) {
        store.updateScreenshotCategory(r.asset_id, next, false);
        updated++;
      }
    }
    broadcast();
    return { checked: rows.length, updated };
  }

  return {
    getStatus,
    syncNewScreenshots,
    processPending,
    scanAndIndex,
    pause,
    resume,
    recategorizeAll,
  };
}

/**
 * Optional manual-only Gemini sort for 'other' screenshots (strictly OFF by default).
 * Sends only extracted OCR text + filename — never called automatically in background.
 */
export async function smartSortOtherWithGemini({ store, fetchFn = fetch }) {
  const apiKey = store.getGeminiApiKey();
  if (!apiKey) {
    throw Object.assign(new Error("Save your Gemini API key under AI Settings first."), { statusCode: 400 });
  }
  const candidates = store.listOtherNonManualScreenshots().slice(0, 30);
  if (candidates.length === 0) {
    return { checked: 0, updated: 0 };
  }

  const allowed = SCREENSHOT_CATEGORIES.map((c) => c.id).join(", ");
  let updated = 0;
  for (const item of candidates) {
    const prompt = `Classify this screenshot into exactly one category ID from [${allowed}]. Reply with ONLY the single category ID.\nFilename: ${item.fileName}\nOCR text: ${String(item.ocr_text || "").slice(0, 800)}`;
    const url = `https://generativelanguage.googleapis.com/v1beta/models/gemini-2.0-flash:generateContent?key=${encodeURIComponent(apiKey)}`;
    const res = await fetchFn(url, {
      method: "POST",
      headers: { "Content-Type": "application/json" },
      body: JSON.stringify({
        contents: [{ parts: [{ text: prompt }] }],
        generationConfig: { temperature: 0, maxOutputTokens: 12 },
      }),
    });
    if (!res.ok) continue;
    const data = await res.json();
    const rawCat = String(data?.candidates?.[0]?.content?.parts?.[0]?.text || "").trim().toLowerCase().replace(/[^a-z_]/g, "");
    if (isValidScreenshotCategory(rawCat) && rawCat !== "other") {
      store.updateScreenshotCategory(item.asset_id, rawCat, false);
      updated++;
    }
  }
  return { checked: candidates.length, updated };
}

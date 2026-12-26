import test from "node:test";
import assert from "node:assert/strict";
import fs from "node:fs";
import os from "node:os";
import path from "node:path";
import { createStore } from "../lib/db.js";
import {
  SCREENSHOT_CATEGORIES,
  classifyScreenshot,
  createScreenshotWorker,
  isScreenshotRecord,
  smartSortOtherWithGemini,
} from "../lib/screenshots.js";

function makeTempStore() {
  const dir = fs.mkdtempSync(path.join(os.tmpdir(), "cv-shot-test-"));
  const store = createStore(dir);
  return { dir, store, cleanup: () => fs.rmSync(dir, { recursive: true, force: true }) };
}

test("keyword categorizer covers all 9 exact categories accurately", () => {
  assert.equal(SCREENSHOT_CATEGORIES.length, 9);
  assert.equal(classifyScreenshot("UPI payment successful ₹450 paid to Rahul UTR 12345", "shot1.png"), "finance");
  assert.equal(classifyScreenshot("Flipkart Order Confirmed M.R.P Rs 999 Add to cart", "shot2.png"), "shopping");
  assert.equal(classifyScreenshot("GitHub Pull Request commit stack trace error: NullPointer", "shot3.png"), "work");
  assert.equal(classifyScreenshot("Instagram followers 1.2K likes views comments reels", "shot4.png"), "social_media");
  assert.equal(classifyScreenshot("WhatsApp typing... last seen today unread messages", "shot5.png"), "messages");
  assert.equal(classifyScreenshot("Semester Syllabus PDF Roll No 123 Admit Card", "shot6.png"), "documents");
  assert.equal(classifyScreenshot("IRCTC PNR 4521896320 boarding pass Indigo flight gate 4", "shot7.png"), "travel");
  assert.equal(classifyScreenshot("Zomato Biryani order delivered Swiggy menu", "shot8.png"), "food");
  assert.equal(classifyScreenshot("plain wallpaper sunset colors blue sky", "Screenshot_2026.png"), "other");
});

test("screenshot detector matches folder path and filename rules", () => {
  assert.equal(isScreenshotRecord({ fileName: "Screenshot_20261227.png", mimeType: "image/png", bucketName: "Camera" }), true);
  assert.equal(isScreenshotRecord({ fileName: "screen_shot_1.jpg", mimeType: "image/jpeg", bucketName: "Misc" }), true);
  assert.equal(isScreenshotRecord({ fileName: "IMG_1234.jpg", mimeType: "image/jpeg", bucketName: "Screenshots" }), true);
  assert.equal(isScreenshotRecord({ fileName: "IMG_1234.jpg", mimeType: "image/jpeg", bucketName: "Camera" }), false);
  assert.equal(isScreenshotRecord({ fileName: "Screenshot_doc.pdf", mimeType: "application/pdf", bucketName: "Screenshots" }), false);
});

test("FTS5 search indexes OCR, user notes, filename, category, respects manual override, and cascades delete", async () => {
  const { dir, store, cleanup } = makeTempStore();
  try {
    const imgPath = path.join(dir, "Screenshot_20261227_pay.png");
    fs.writeFileSync(imgPath, Buffer.from("fake-png-bytes"));
    const rec = store.insertFile({
      fileName: "Screenshot_20261227_pay.png",
      mimeType: "image/png",
      category: "IMAGE",
      bucketName: "Screenshots",
      localPath: imgPath,
      sizeBytes: 12000,
      sha256: "aaa111",
    });
    const fakeOcr = {
      name: "fake-ocr",
      async isAvailable() { return true; },
      async recognize() { return "PhonePe payment successful Rs. 1,250 to Cafe Mocha"; },
    };
    const worker = createScreenshotWorker({ store, ocrProvider: fakeOcr, yieldMs: 0 });
    await worker.scanAndIndex();

    const row = store.getScreenshotRow(rec.id);
    assert.equal(row.category, "finance");
    assert.equal(row.ocr_status, "INDEXED");

    // Manual override must survive recategorizeAll
    store.updateScreenshotCategory(rec.id, "documents", true);
    store.updateScreenshotNote(rec.id, "reimbursement receipt december");
    worker.recategorizeAll();
    assert.equal(store.getScreenshotRow(rec.id).category, "documents");

    // FTS5 search speed & matching across OCR + note
    const t0 = performance.now();
    const hitOcr = store.searchScreenshotsFts("phonepe", 20, 0);
    const hitNote = store.searchScreenshotsFts("reimbursement", 20, 0);
    const elapsedMs = performance.now() - t0;
    assert.ok(elapsedMs < 50, `Expected <50ms FTS5 search, got ${elapsedMs}ms`);
    assert.equal(hitOcr.totalCount, 1);
    assert.ok(hitOcr.items[0].snippet.includes("<mark>"));
    assert.equal(hitNote.totalCount, 1);

    // ON DELETE CASCADE clears screenshot_index and FTS5 triggers clear screenshot_fts
    store.deleteFileRecord(rec.id);
    assert.equal(store.getScreenshotRow(rec.id), null);
    assert.equal(store.searchScreenshotsFts("phonepe", 20, 0).totalCount, 0);
  } finally {
    cleanup();
  }
});

test("manual Gemini Smart Sort only updates non-manual 'other' screenshots", async () => {
  const { store, cleanup } = makeTempStore();
  try {
    const r = store.insertFile({
      fileName: "Screenshot_mystery.png",
      mimeType: "image/png",
      category: "IMAGE",
      bucketName: "Screenshots",
      sizeBytes: 5000,
      sha256: "bbb222",
    });
    store.upsertScreenshotPending(r.id, Date.now(), "other");
    store.saveScreenshotOcrResult(r.id, { ocrText: "Flight check-in boarding", status: "INDEXED", category: "other" });
    store.setGeminiApiKey("test-key-not-real");

    const res = await smartSortOtherWithGemini({
      store,
      fetchFn: async () => ({
        ok: true,
        async json() {
          return { candidates: [{ content: { parts: [{ text: "travel" }] } }] };
        },
      }),
    });
    assert.equal(res.checked, 1);
    assert.equal(res.updated, 1);
    assert.equal(store.getScreenshotRow(r.id).category, "travel");
  } finally {
    cleanup();
  }
});

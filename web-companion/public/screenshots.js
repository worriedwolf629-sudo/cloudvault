// CloudVault — Lightweight Dedicated Screenshot Organizer Tab (FTS5 + 9-Category + OCR/AI)
(() => {
  const $ = (s, r = document) => r.querySelector(s);
  const esc = (s) => String(s ?? "")
    .replace(/&/g, "&amp;").replace(/</g, "&lt;").replace(/>/g, "&gt;")
    .replace(/"/g, "&quot;").replace(/'/g, "&#39;");

  const ICONS = {
    image: '<rect x="3" y="3" width="18" height="18" rx="3"/><circle cx="8.5" cy="8.5" r="1.5"/><path d="m21 15-5-5L5 21"/>',
    "shopping-bag": '<path d="M6 2 3 6v14a2 2 0 0 0 2 2h14a2 2 0 0 0 2-2V6l-3-4Z"/><path d="M3 6h18"/><path d="M16 10a4 4 0 0 1-8 0"/>',
    wallet: '<path d="M21 12V7H5a2 2 0 0 1 0-4h14v4"/><path d="M3 5v14a2 2 0 0 0 2 2h16v-5"/><path d="M18 12a2 2 0 0 0 0 4h4v-4Z"/>',
    briefcase: '<rect x="2" y="7" width="20" height="14" rx="2"/><path d="M16 21V5a2 2 0 0 0-2-2h-4a2 2 0 0 0-2 2v16"/>',
    hash: '<line x1="4" y1="9" x2="20" y2="9"/><line x1="4" y1="15" x2="20" y2="15"/><line x1="10" y1="3" x2="8" y2="21"/><line x1="16" y1="3" x2="14" y2="21"/>',
    "message-square": '<path d="M21 15a2 2 0 0 1-2 2H7l-4 4V5a2 2 0 0 1 2-2h14a2 2 0 0 1 2 2z"/>',
    "file-text": '<path d="M14 2H6a2 2 0 0 0-2 2v16a2 2 0 0 0 2 2h12a2 2 0 0 0 2-2V8z"/><polyline points="14 2 14 8 20 8"/><line x1="16" y1="13" x2="8" y2="13"/><line x1="16" y1="17" x2="8" y2="17"/>',
    plane: '<path d="M17.8 19.2 16 11l3.5-3.5C21 6 21.5 4 21 3c-1-.5-3 0-4.5 1.5L13 8 4.8 6.2c-.5-.1-.9.2-1.1.6L3 8l6 4-3 3-2.5-.5L2 16l4 2 2 4 1.5-1.5-.5-2.5 3-3 4 6 1.2-.7c.4-.2.7-.6.6-1.1z"/>',
    utensils: '<path d="M3 2v7c0 1.1.9 2 2 2h4a2 2 0 0 0 2-2V2"/><path d="M7 2v20"/><path d="M21 15V2v0a5 5 0 0 0-5 5v6c0 1.1.9 2 2 2h3Zm0 0v7"/>',
  };

  const svgIcon = (name, size = 18) =>
    `<svg aria-hidden="true" viewBox="0 0 24 24" width="${size}" height="${size}" fill="none" stroke="currentColor" stroke-width="1.8" stroke-linecap="round" stroke-linejoin="round">${ICONS[name] || ICONS.image}</svg>`;

  const showToast = (msg) => {
    const host = $("#toastHost");
    if (!host) return;
    const el = document.createElement("div");
    el.className = "toast";
    el.textContent = msg;
    host.appendChild(el);
    setTimeout(() => el.remove(), 3600);
  };

  async function api(url, opts = {}) {
    const res = await fetch(url, {
      ...opts,
      headers: { "Content-Type": "application/json", ...(opts.headers || {}) },
    });
    const data = await res.json().catch(() => ({}));
    if (!res.ok) throw new Error(data.error || "Request failed.");
    return data;
  }

  let summary = null;
  let viewMode = "home"; // "home" | "category" | "all" | "search"
  let activeCategory = null;
  let searchText = "";
  let searchTimer = null;
  let listItems = [];
  let listTotal = 0;
  let monthPreview = [];
  let menuOpen = false;
  let activeDetail = null;
  let zoomScale = 1;
  let sseConnected = false;

  const PAGE_SIZE = 40;

  function ensureMounted() {
    const host = $("#screenshotsContainer");
    return Boolean(host);
  }

  async function loadSummary() {
    summary = await api("/api/screenshots/summary");
  }

  async function loadMonthPreview() {
    const res = await api("/api/screenshots?monthOnly=true&limit=3&offset=0");
    monthPreview = res.items || [];
  }

  async function loadGrid({ append = false } = {}) {
    const offset = append ? listItems.length : 0;
    let url = `/api/screenshots?limit=${PAGE_SIZE}&offset=${offset}`;
    if (viewMode === "search" && searchText.trim()) {
      url += `&search=${encodeURIComponent(searchText.trim())}`;
    } else if (viewMode === "category" && activeCategory) {
      url += `&category=${encodeURIComponent(activeCategory.id)}`;
    }
    const res = await api(url);
    listTotal = Number(res.totalCount || 0);
    listItems = append ? [...listItems, ...(res.items || [])] : (res.items || []);
  }

  async function refreshScreenshotsView({ reloadGrid = true } = {}) {
    if (!ensureMounted()) return;
    try {
      await loadSummary();
      if (viewMode === "home") {
        await loadMonthPreview();
      } else if (reloadGrid) {
        await loadGrid({ append: false });
      }
      render();
    } catch (err) {
      showToast(err.message);
    }
  }

  function renderSnippetHtml(rawSnippet) {
    // Allow only safe <mark> tags emitted by SQLite FTS5 snippet()
    return esc(rawSnippet || "")
      .replace(/&lt;mark&gt;/g, "<mark>")
      .replace(/&lt;\/mark&gt;/g, "</mark>");
  }

  function renderStatusCard() {
    if (!summary) return "";
    const w = summary.worker || {};
    if (w.running) {
      const pct = w.total > 0 ? Math.min(100, Math.round((w.done / w.total) * 100)) : 0;
      return `
        <div class="shot-status-card shot-status-busy">
          <div class="shot-status-row">
            <div>
              <strong>Indexing ${w.done} of ${w.total}…</strong>
              <small>${w.paused ? "Paused" : (summary.ocrAvailable ? "Running single-threaded OCR" : "Filename sorting (no OCR engine installed)")}</small>
            </div>
            <button type="button" class="btn btn-outline btn-sm" id="shotPauseToggle">${w.paused ? "Resume" : "Pause"}</button>
          </div>
          <div class="shot-progress"><span style="width:${pct}%"></span></div>
        </div>
      `;
    }
    if (w.paused) {
      return `
        <div class="shot-status-card">
          <div class="shot-status-row">
            <div>
              <strong>Indexing paused</strong>
              <small>${summary.pendingCount} screenshot(s) waiting</small>
            </div>
            <button type="button" class="btn btn-primary btn-sm" id="shotPauseToggle">Resume</button>
          </div>
        </div>
      `;
    }
    const ocrNote = summary.ocrAvailable
      ? "All searchable"
      : "Sorted by filename · install tesseract or tesseract.js for OCR text search";
    return `
      <div class="shot-status-card shot-status-done">
        <span class="shot-check" aria-hidden="true">✓</span>
        <div style="flex:1;min-width:0">
          <strong>${summary.indexedCount} screenshots indexed</strong>
          <small>${esc(ocrNote)}</small>
        </div>
        ${summary.pendingCount > 0 ? `<button type="button" class="btn btn-outline btn-sm" id="shotQuickScan">Index ${summary.pendingCount}</button>` : ""}
      </div>
    `;
  }

  function renderThumbCard(item, showSnippet = false) {
    const labelCat = (summary?.categories || []).find((c) => c.id === item.category)?.label || "Other";
    return `
      <button type="button" class="shot-thumb-card" data-open-shot="${item.asset_id}">
        <div class="shot-thumb-img-wrap">
          <img src="/api/files/${item.asset_id}/stream" alt="${esc(item.fileName)}" loading="lazy" decoding="async">
          <span class="shot-thumb-badge">${esc(labelCat)}</span>
        </div>
        ${showSnippet && item.snippet ? `<div class="shot-snippet">${renderSnippetHtml(item.snippet)}</div>` : ""}
      </button>
    `;
  }

  function render() {
    const host = $("#screenshotsContainer");
    if (!host || !summary) return;

    const searchActive = viewMode === "search";
    const subView = viewMode === "category" || viewMode === "all" || searchActive;

    host.innerHTML = `
      <div class="shot-shell">
        <!-- 1. Header with 3-dot Overflow Menu -->
        <div class="shot-header">
          <div class="shot-title-row">
            ${subView ? `<button type="button" class="icon-btn" id="shotBackBtn" aria-label="Back to Screenshots">←</button>` : `<span class="shot-header-icon">${svgIcon("image", 18)}</span>`}
            <h2>${viewMode === "category" && activeCategory ? esc(activeCategory.label) : (viewMode === "all" ? `All Screenshots (${summary.totalCount})` : "Screenshots")}</h2>
          </div>
          <div class="shot-menu-wrap">
            <button type="button" class="icon-btn" id="shotMenuBtn" aria-label="Screenshot options" aria-expanded="${menuOpen}">⋮</button>
            ${menuOpen ? `
              <div class="shot-menu" role="menu">
                <button type="button" role="menuitem" data-shot-action="scan">Scan New Screenshots</button>
                <button type="button" role="menuitem" data-shot-action="toggle-pause">${summary.worker?.paused ? "Resume Indexing" : "Pause Indexing"}</button>
                <button type="button" role="menuitem" data-shot-action="recategorize">Re-categorize All</button>
                <button type="button" role="menuitem" data-shot-action="ai-settings">AI Settings (Optional BYO Key)</button>
                ${summary.geminiConfigured ? `<button type="button" role="menuitem" data-shot-action="smart-sort">Smart Sort Other with Gemini API</button>` : ""}
              </div>
            ` : ""}
          </div>
        </div>

        <!-- 2. Pill Search Bar (100ms debounced FTS5) -->
        <div class="shot-search-wrap">
          <input type="search" id="shotSearchInput" class="shot-search-input" placeholder="Search ${summary.totalCount} screenshots" value="${esc(searchText)}" aria-label="Search screenshots">
          ${searchText ? `<button type="button" class="shot-search-clear" id="shotSearchClear" aria-label="Clear search">✕</button>` : ""}
        </div>

        <!-- 3. Indexing Status Card -->
        ${renderStatusCard()}

        ${!subView ? `
          <!-- 4. Exact 9-Category Grid (2-col mobile, 3-4 col desktop) -->
          <div class="shot-section-head">
            <h3>Categories</h3>
          </div>
          <div class="shot-cat-grid">
            ${summary.categories.map((cat) => `
              <button type="button" class="shot-cat-card" data-open-cat="${esc(cat.id)}">
                <span class="shot-cat-icon">${svgIcon(cat.icon, 20)}</span>
                <span class="shot-cat-name">${esc(cat.label)}</span>
                <span class="shot-cat-count">${cat.count}</span>
              </button>
            `).join("")}
          </div>

          <!-- 5. This Month 3-Column Strip -->
          <div class="shot-section-head">
            <div>
              <h3>This month</h3>
              <small style="color:var(--ink-muted)">${summary.monthCount} screenshots</small>
            </div>
            <button type="button" class="btn btn-outline btn-sm" id="shotAllBtn">All ${summary.totalCount} →</button>
          </div>
          ${monthPreview.length ? `
            <div class="shot-month-strip">
              ${monthPreview.map((item) => renderThumbCard(item, false)).join("")}
            </div>
          ` : `
            <div class="shot-empty">
              No screenshots indexed yet. Upload screenshots in Gallery or drop them into a watched Screenshots folder, then tap ⋮ → <strong>Scan New Screenshots</strong>.
            </div>
          `}
        ` : `
          <!-- Filtered / Search / All Grid -->
          <div class="shot-section-head">
            <small style="color:var(--ink-muted)">${listTotal} result(s) — showing ${listItems.length}</small>
          </div>
          ${listItems.length ? `
            <div class="shot-results-grid">
              ${listItems.map((item) => renderThumbCard(item, searchActive)).join("")}
            </div>
            ${listItems.length < listTotal ? `<button type="button" class="btn btn-outline" id="shotLoadMoreBtn" style="align-self:center">Load more (${listTotal - listItems.length} left)</button>` : ""}
          ` : `
            <div class="shot-empty">No matching screenshots found.</div>
          `}
        `}
      </div>
    `;

    bindEvents();
  }

  function bindEvents() {
    $("#shotBackBtn")?.addEventListener("click", () => {
      viewMode = "home";
      activeCategory = null;
      searchText = "";
      refreshScreenshotsView();
    });

    $("#shotMenuBtn")?.addEventListener("click", (e) => {
      e.stopPropagation();
      menuOpen = !menuOpen;
      render();
    });

    document.querySelectorAll("[data-shot-action]").forEach((btn) => {
      btn.addEventListener("click", async () => {
        menuOpen = false;
        const act = btn.dataset.shotAction;
        try {
          if (act === "scan") {
            const res = await api("/api/screenshots/scan", { method: "POST" });
            showToast(res.added ? `Detected ${res.added} new screenshot(s). Indexing…` : "No new screenshots found.");
            await refreshScreenshotsView();
          } else if (act === "toggle-pause") {
            const endpoint = summary.worker?.paused ? "/api/screenshots/resume" : "/api/screenshots/pause";
            await api(endpoint, { method: "POST" });
            await refreshScreenshotsView({ reloadGrid: false });
          } else if (act === "recategorize") {
            const res = await api("/api/screenshots/recategorize", { method: "POST" });
            showToast(`Re-categorized ${res.updated} of ${res.checked} screenshots.`);
            await refreshScreenshotsView();
          } else if (act === "ai-settings") {
            openAiSettingsDialog();
          } else if (act === "smart-sort") {
            showToast("Sorting 'Other' screenshots with Gemini API…");
            const res = await api("/api/screenshots/smart-sort-other", { method: "POST" });
            showToast(`Gemini updated ${res.updated} of ${res.checked} screenshot(s).`);
            await refreshScreenshotsView();
          }
        } catch (err) {
          showToast(err.message);
        }
      });
    });

    $("#shotPauseToggle")?.addEventListener("click", async () => {
      const endpoint = summary.worker?.paused ? "/api/screenshots/resume" : "/api/screenshots/pause";
      await api(endpoint, { method: "POST" });
      await refreshScreenshotsView({ reloadGrid: false });
    });

    $("#shotQuickScan")?.addEventListener("click", async () => {
      await api("/api/screenshots/scan", { method: "POST" });
      await refreshScreenshotsView();
    });

    const input = $("#shotSearchInput");
    input?.addEventListener("input", () => {
      searchText = input.value;
      clearTimeout(searchTimer);
      searchTimer = setTimeout(async () => {
        if (searchText.trim()) {
          viewMode = "search";
          activeCategory = null;
          await loadGrid({ append: false });
        } else {
          viewMode = "home";
          await loadMonthPreview();
        }
        render();
        const nextInput = $("#shotSearchInput");
        if (nextInput) {
          nextInput.focus();
          nextInput.setSelectionRange(searchText.length, searchText.length);
        }
      }, 100);
    });

    $("#shotSearchClear")?.addEventListener("click", async () => {
      searchText = "";
      viewMode = "home";
      await loadMonthPreview();
      render();
    });

    document.querySelectorAll("[data-open-cat]").forEach((btn) => {
      btn.addEventListener("click", async () => {
        const cat = summary.categories.find((c) => c.id === btn.dataset.openCat);
        if (!cat) return;
        activeCategory = cat;
        viewMode = "category";
        await loadGrid({ append: false });
        render();
      });
    });

    $("#shotAllBtn")?.addEventListener("click", async () => {
      activeCategory = null;
      viewMode = "all";
      await loadGrid({ append: false });
      render();
    });

    $("#shotLoadMoreBtn")?.addEventListener("click", async () => {
      await loadGrid({ append: true });
      render();
    });

    document.querySelectorAll("[data-open-shot]").forEach((btn) => {
      btn.addEventListener("click", () => openDetailModal(Number(btn.dataset.openShot)));
    });
  }

  document.addEventListener("click", () => {
    if (menuOpen) {
      menuOpen = false;
      render();
    }
  });

  // ---- 6. Screenshot Detail Modal ----
  async function openDetailModal(assetId) {
    try {
      activeDetail = await api(`/api/screenshots/${assetId}`);
      zoomScale = 1;
      const dlg = $("#screenshotDetailDialog");
      $("#screenshotDetailTitle").textContent = activeDetail.fileName;
      const cats = summary?.categories || [];
      $("#screenshotDetailBody").innerHTML = `
        <div class="shot-viewer-stage" id="shotViewerStage">
          <img id="shotViewerImg" src="/api/files/${activeDetail.asset_id}/stream" alt="${esc(activeDetail.fileName)}">
          <div class="shot-zoom-controls">
            <button type="button" class="btn btn-outline btn-sm" id="shotZoomOut">−</button>
            <button type="button" class="btn btn-outline btn-sm" id="shotZoomReset">100%</button>
            <button type="button" class="btn btn-outline btn-sm" id="shotZoomIn">+</button>
          </div>
        </div>
        <div class="shot-detail-controls">
          <label class="shot-field">
            <span>Category ${activeDetail.manual_override ? "(Pinned manually)" : "(Auto-sorted)"}</span>
            <select id="shotCatSelect">
              ${cats.map((c) => `<option value="${esc(c.id)}" ${c.id === activeDetail.category ? "selected" : ""}>${esc(c.label)}</option>`).join("")}
            </select>
          </label>
          <label class="shot-field">
            <span>Note (searchable)</span>
            <div class="row-actions">
              <input id="shotNoteInput" type="text" placeholder="Add a note..." value="${esc(activeDetail.user_note || "")}" style="flex:1">
              <button type="button" class="btn btn-primary btn-sm" id="shotSaveNoteBtn">Save</button>
            </div>
          </label>
          <details class="shot-ocr-panel" ${activeDetail.ocr_text ? "open" : ""}>
            <summary>Extracted Text (OCR) <button type="button" class="btn btn-outline btn-sm" id="shotCopyOcrBtn" ${activeDetail.ocr_text ? "" : "disabled"}>Copy Text</button></summary>
            <pre class="shot-ocr-text">${esc(activeDetail.ocr_text || "No OCR text extracted for this screenshot yet.")}</pre>
          </details>
          <div class="row-actions">
            <button type="button" class="btn btn-mist btn-sm" id="shotArchiveTgBtn">Archive to Telegram Vault</button>
            <button type="button" class="btn btn-outline btn-sm" id="shotDeleteBtn" style="color:var(--danger)">Delete</button>
          </div>
        </div>
      `;
      if (!dlg.open) dlg.showModal();

      const applyZoom = () => {
        const img = $("#shotViewerImg");
        if (img) img.style.transform = `scale(${zoomScale})`;
        const reset = $("#shotZoomReset");
        if (reset) reset.textContent = `${Math.round(zoomScale * 100)}%`;
      };
      $("#shotZoomIn")?.addEventListener("click", () => { zoomScale = Math.min(4, zoomScale + 0.5); applyZoom(); });
      $("#shotZoomOut")?.addEventListener("click", () => { zoomScale = Math.max(1, zoomScale - 0.5); applyZoom(); });
      $("#shotZoomReset")?.addEventListener("click", () => { zoomScale = 1; applyZoom(); });
      $("#shotViewerImg")?.addEventListener("dblclick", () => { zoomScale = zoomScale > 1.1 ? 1 : 2.2; applyZoom(); });
      $("#shotViewerStage")?.addEventListener("wheel", (e) => {
        e.preventDefault();
        zoomScale = Math.max(1, Math.min(4, zoomScale + (e.deltaY < 0 ? 0.25 : -0.25)));
        applyZoom();
      }, { passive: false });

      $("#shotCatSelect")?.addEventListener("change", async (e) => {
        try {
          await api(`/api/screenshots/${activeDetail.asset_id}`, {
            method: "PATCH",
            body: JSON.stringify({ category: e.target.value }),
          });
          showToast("Category updated (pinned manually).");
          await refreshScreenshotsView();
        } catch (err) { showToast(err.message); }
      });

      $("#shotSaveNoteBtn")?.addEventListener("click", async () => {
        try {
          await api(`/api/screenshots/${activeDetail.asset_id}`, {
            method: "PATCH",
            body: JSON.stringify({ userNote: $("#shotNoteInput").value }),
          });
          showToast("Note saved & indexed!");
          await refreshScreenshotsView();
        } catch (err) { showToast(err.message); }
      });

      $("#shotCopyOcrBtn")?.addEventListener("click", (e) => {
        e.preventDefault();
        e.stopPropagation();
        navigator.clipboard?.writeText(activeDetail.ocr_text || "")
          .then(() => showToast("OCR text copied!"))
          .catch(() => showToast("Could not copy text."));
      });

      $("#shotArchiveTgBtn")?.addEventListener("click", async () => {
        try {
          await api(`/api/screenshots/${activeDetail.asset_id}/archive-telegram`, { method: "POST" });
          showToast("Queued for Telegram Vault!");
        } catch (err) { showToast(err.message); }
      });

      $("#shotDeleteBtn")?.addEventListener("click", async () => {
        if (!confirm(`Delete "${activeDetail.fileName}"?`)) return;
        try {
          await api(`/api/files/${activeDetail.asset_id}`, { method: "DELETE" });
          dlg.close();
          showToast("Screenshot deleted.");
          await refreshScreenshotsView();
        } catch (err) { showToast(err.message); }
      });
    } catch (err) {
      showToast(err.message);
    }
  }

  function openAiSettingsDialog() {
    const dlg = $("#screenshotAiDialog");
    $("#screenshotAiBody").innerHTML = `
      <p style="color:var(--ink-muted);margin:0">
        OFF by default. Your screenshots are sorted automatically using fast local keyword rules (0% AI cost).
        If you want a manual <strong>Smart Sort Other with Gemini API</strong> option in the ⋮ menu, paste your own Gemini API key below. It is encrypted at rest on this laptop and never called in the background.
      </p>
      <label class="shot-field" style="margin-top:12px">
        <span>Gemini API Key (${summary?.geminiConfigured ? "Configured" : "Not set"})</span>
        <input type="password" id="shotGeminiKeyInput" placeholder="AIza...">
      </label>
      <div class="row-actions" style="margin-top:12px">
        <button type="button" class="btn btn-primary btn-sm" id="shotSaveAiKeyBtn">Save Key</button>
        ${summary?.geminiConfigured ? `<button type="button" class="btn btn-outline btn-sm" id="shotClearAiKeyBtn">Remove Key</button>` : ""}
      </div>
    `;
    if (!dlg.open) dlg.showModal();
    $("#shotSaveAiKeyBtn")?.addEventListener("click", async () => {
      try {
        await api("/api/screenshots/ai-settings", {
          method: "POST",
          body: JSON.stringify({ geminiApiKey: $("#shotGeminiKeyInput").value }),
        });
        showToast("Gemini API key saved encrypted.");
        dlg.close();
        await refreshScreenshotsView({ reloadGrid: false });
      } catch (err) { showToast(err.message); }
    });
    $("#shotClearAiKeyBtn")?.addEventListener("click", async () => {
      await api("/api/screenshots/ai-settings", { method: "POST", body: JSON.stringify({ geminiApiKey: "" }) });
      showToast("Gemini API key removed.");
      dlg.close();
      await refreshScreenshotsView({ reloadGrid: false });
    });
  }

  function connectSse() {
    if (sseConnected) return;
    sseConnected = true;
    try {
      const es = new EventSource("/api/events");
      es.addEventListener("screenshots", () => {
        if (!$("#page-screenshots")?.hidden) {
          refreshScreenshotsView({ reloadGrid: viewMode !== "home" });
        }
      });
    } catch (_) {}
  }

  // Hook into top-nav tab switch without modifying existing Gallery/Dashboard/Settings code
  document.addEventListener("click", (e) => {
    const btn = e.target.closest("[data-page]");
    if (!btn) return;
    if (btn.dataset.page === "screenshots") {
      connectSse();
      refreshScreenshotsView();
    }
  });
})();

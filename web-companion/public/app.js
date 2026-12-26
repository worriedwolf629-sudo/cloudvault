// CloudVault Web Companion — Simple, Friendly, Zero-Jargon Live App
(() => {
  const GB = 1024 ** 3;
  const MB = 1024 ** 2;
  const UNLIMITED = 10 ** 15;
  const CHART_COLORS = ["#A9D482", "#E5B95C", "#B7D5DC", "#7AA86E", "#C9963B", "#7FA6B0"];
  const DRIVE_SCOPE = "https://www.googleapis.com/auth/drive.file";
  const OAUTH_PLAYGROUND_URI = "https://developers.google.com/oauthplayground";

  const $ = (s, r = document) => r.querySelector(s);
  const $$ = (s, r = document) => [...r.querySelectorAll(s)];
  const esc = (s) => String(s ?? "")
    .replace(/&/g, "&amp;").replace(/</g, "&lt;").replace(/>/g, "&gt;")
    .replace(/"/g, "&quot;").replace(/'/g, "&#39;");

  const redirectUri = () => `${location.origin}/api/auth/google/callback`;

  let appState = {
    settings: {}, accounts: [],
    drivePoolSummary: { accountCount: 0, totalBytes: 0, usedBytes: 0, effectiveCapBytes: 0, freeBytes: 0, utilizationRatio: 1 },
    files: [], queue: [], folderRoutes: [],
  };
  let activePage = "gallery";
  let sourceFilter = "ALL";
  let searchQuery = "";
  let tgAuthToken = null;
  let tgNeedsPassword = false;

  const formatBytes = (bytes) => {
    const b = Number(bytes || 0);
    if (b >= GB) return `${(b / GB).toFixed(b >= 10 * GB ? 1 : 2)} GB`;
    if (b >= MB) return `${(b / MB).toFixed(b >= 100 * MB ? 0 : 1)} MB`;
    if (b >= 1024) return `${(b / 1024).toFixed(0)} KB`;
    return `${Math.round(b)} B`;
  };

  const friendlyStatus = (st) => ({
    ACTIVE: "Ready",
    RATE_LIMITED: "Taking a Break",
    AUTH_EXPIRED: "Sign In Again",
    UPLOADED: "Saved",
    PENDING: "Waiting",
    UPLOADING: "Uploading",
    FAILED: "Try Again",
  }[st] || st);

  function toast(msg) {
    const el = document.createElement("div");
    el.className = "toast";
    el.textContent = msg;
    $("#toastHost").appendChild(el);
    setTimeout(() => el.remove(), 3800);
  }

  document.addEventListener("click", (e) => {
    const btn = e.target.closest("[data-copy]");
    if (!btn) return;
    navigator.clipboard?.writeText(btn.dataset.copy)
      .then(() => toast("Copied!"))
      .catch(() => toast("Select the box to copy."));
  });

  async function api(url, opts = {}) {
    const res = await fetch(url, {
      ...opts,
      headers: opts.body instanceof FormData ? opts.headers : { "Content-Type": "application/json", ...(opts.headers || {}) },
    });
    const text = await res.text();
    let data = {};
    try { data = text ? JSON.parse(text) : {}; } catch (_) { data = { raw: text }; }
    if (!res.ok) throw new Error(data.error || "Something went wrong.");
    return data;
  }

  if (!("closedBy" in HTMLDialogElement.prototype)) {
    const outside = (e, d) => {
      const r = d.getBoundingClientRect();
      return e.clientX < r.left || e.clientX > r.right || e.clientY < r.top || e.clientY > r.bottom;
    };
    for (const d of $$('dialog[closedby="any"]')) {
      let down = false;
      d.addEventListener("pointerdown", (e) => { down = outside(e, d); });
      d.addEventListener("pointerup", (e) => { if (down && outside(e, d)) d.close(); });
    }
  }

  // ---------- Short, Easy 3-Guide Builders ----------
  function copyBox(label, value) {
    return `
      <div class="copy-box">
        <div><small style="display:block;color:var(--ink-subtle);font-size:0.65rem">${esc(label)}</small><code>${esc(value)}</code></div>
        <button type="button" class="btn btn-outline btn-sm" data-copy="${esc(value)}">Copy</button>
      </div>
    `;
  }

  function telegramGuide() {
    return `
      <ol class="step-list">
        <li class="step-item"><span class="step-num mist">1</span><div>Log in with your phone number.<br><a class="step-link" href="https://my.telegram.org/auth" target="_blank" rel="noopener noreferrer">Open Telegram Site ↗</a></div></li>
        <li class="step-item"><span class="step-num mist">2</span><div>Open <strong>API development tools</strong>. Name it <code>CloudVault</code>.<br><a class="step-link" href="https://my.telegram.org/apps" target="_blank" rel="noopener noreferrer">Create App ↗</a></div></li>
        <li class="step-item"><span class="step-num mist">3</span><div>Paste <strong>API ID</strong> &amp; <strong>API Hash</strong> on the right.</div></li>
        <li class="step-item"><span class="step-num mist">4</span><div>Enter your phone → type the code Telegram sends you.</div></li>
        <li class="step-item"><span class="step-num mist">5</span><div>Tap <strong>Create Private Channel</strong> — done!</div></li>
      </ol>
    `;
  }

  function googleDriveGuide() {
    return `
      <ol class="step-list">
        <li class="step-item"><span class="step-num">1</span><div>Create a project named <code>CloudVault</code>.<br><a class="step-link" href="https://console.cloud.google.com/projectcreate" target="_blank" rel="noopener noreferrer">New Project ↗</a></div></li>
        <li class="step-item"><span class="step-num">2</span><div>Turn ON <strong>Google Drive</strong>.<br><a class="step-link" href="https://console.cloud.google.com/apis/library/drive.googleapis.com" target="_blank" rel="noopener noreferrer">Enable Drive ↗</a></div></li>
        <li class="step-item"><span class="step-num">3</span><div>Click <strong>Get Started</strong> &amp; name your app.<br><a class="step-link" href="https://console.cloud.google.com/auth/overview" target="_blank" rel="noopener noreferrer">App Setup ↗</a></div></li>
        <li class="step-item"><span class="step-num">4</span><div>Add your Gmail(s) under <strong>Test users</strong>.<br><a class="step-link" href="https://console.cloud.google.com/auth/audience" target="_blank" rel="noopener noreferrer">Add Emails ↗</a></div></li>
        <li class="step-item"><span class="step-num">5</span><div>Create a <strong>Web application</strong> key &amp; paste this link:<br><a class="step-link" href="https://console.cloud.google.com/auth/clients" target="_blank" rel="noopener noreferrer">Create Keys ↗</a>${copyBox("Paste in Redirect URIs", redirectUri())}</div></li>
      </ol>
    `;
  }

  function googleKeyGuide() {
    return `
      <ol class="step-list">
        <li class="step-item"><span class="step-num amber">1</span><div>Add this link to your Google Web key:<br><a class="step-link" href="https://console.cloud.google.com/auth/clients" target="_blank" rel="noopener noreferrer">Open Keys ↗</a>${copyBox("Redirect URI", OAUTH_PLAYGROUND_URI)}</div></li>
        <li class="step-item"><span class="step-num amber">2</span><div>Click the <strong>⚙ Gear</strong>, check <strong>Use your own credentials</strong>, paste your Client ID &amp; Secret.<br><a class="step-link" href="https://developers.google.com/oauthplayground/" target="_blank" rel="noopener noreferrer">Open Google Tool ↗</a></div></li>
        <li class="step-item"><span class="step-num amber">3</span><div>Paste this line on the left → click <strong>Authorize</strong>:${copyBox("Scope", DRIVE_SCOPE)}</div></li>
        <li class="step-item"><span class="step-num amber">4</span><div>Click <strong>Exchange code</strong> → copy the <strong>Refresh token</strong> → paste on the right.</div></li>
      </ol>
    `;
  }

  // ---------- 3-Page Navigation ----------
  function switchPage(name) {
    activePage = name;
    $$(".page").forEach((p) => { p.hidden = p.id !== `page-${name}`; });
    $$(".top-nav-item[data-page]").forEach((b) => {
      if (b.dataset.page === name) b.setAttribute("aria-current", "page");
      else b.removeAttribute("aria-current");
    });
    $("#portalPageTitle").textContent = { gallery: "Gallery", screenshots: "Screenshots", dashboard: "Dashboard", settings: "Settings" }[name] || "CloudVault";
    window.scrollTo({ top: 0, behavior: "instant" });
    renderAll();
  }
  $$("[data-page]").forEach((b) => b.addEventListener("click", () => switchPage(b.dataset.page)));
  $("#headerAccountsBtn").addEventListener("click", openAccountsDialog);

  // ---------- Gallery Tabs & Search ----------
  const galleryTabs = $$("[data-gallery-tab]");
  function selectGalleryTab(key, focus = false) {
    galleryTabs.forEach((tab) => {
      const active = tab.dataset.galleryTab === key;
      tab.setAttribute("aria-selected", String(active));
      tab.tabIndex = active ? 0 : -1;
      if (active && focus) tab.focus();
      const panel = $(`#panel-${tab.dataset.galleryTab}`);
      if (active) { panel.hidden = false; panel.tabIndex = 0; }
      else { panel.hidden = "until-found"; panel.removeAttribute("tabindex"); }
    });
    $("#photosToolbar").hidden = key !== "photos";
  }
  galleryTabs.forEach((tab, i) => {
    tab.addEventListener("click", () => selectGalleryTab(tab.dataset.galleryTab));
    tab.addEventListener("keydown", (e) => {
      const dir = e.key === "ArrowRight" ? 1 : e.key === "ArrowLeft" ? -1 : 0;
      if (!dir) return;
      e.preventDefault();
      selectGalleryTab(galleryTabs[(i + dir + galleryTabs.length) % galleryTabs.length].dataset.galleryTab, true);
    });
    $(`#panel-${tab.dataset.galleryTab}`).addEventListener("beforematch", () => selectGalleryTab(tab.dataset.galleryTab));
  });

  $("#gallerySearch").addEventListener("input", (e) => { searchQuery = e.target.value.trim().toLowerCase(); renderGallery(); });
  $$("[data-source-filter]").forEach((c) => c.addEventListener("click", () => {
    sourceFilter = c.dataset.sourceFilter;
    $$("[data-source-filter]").forEach((x) => x.setAttribute("aria-pressed", String(x === c)));
    renderGallery();
  }));

  // ---------- Upload ----------
  async function uploadFiles(fileList) {
    if (!fileList?.length) return;
    const fd = new FormData();
    for (const f of fileList) fd.append("files", f);
    toast(`Saving ${fileList.length} file(s)...`);
    try {
      const res = await api("/api/files/upload", { method: "POST", body: fd });
      const dupes = res.results.filter((r) => r.duplicate).length;
      toast(`Added ${res.results.length - dupes}${dupes ? ` (${dupes} duplicate skipped)` : ""}`);
      await refreshState();
    } catch (err) { toast(err.message); }
  }
  $("#globalUploadBtn").addEventListener("click", () => $("#globalFileInput").click());
  $("#galleryUploadBtn").addEventListener("click", () => $("#globalFileInput").click());
  $("#globalFileInput").addEventListener("change", (e) => { uploadFiles(e.target.files); e.target.value = ""; });

  const dz = $("#dropzone");
  dz.addEventListener("click", () => $("#globalFileInput").click());
  dz.addEventListener("keydown", (e) => { if (e.key === "Enter" || e.key === " ") { e.preventDefault(); $("#globalFileInput").click(); } });
  ["dragenter", "dragover"].forEach((ev) => dz.addEventListener(ev, (e) => { e.preventDefault(); dz.classList.add("dragover"); }));
  ["dragleave", "drop"].forEach((ev) => dz.addEventListener(ev, (e) => { e.preventDefault(); dz.classList.remove("dragover"); }));
  dz.addEventListener("drop", (e) => uploadFiles(e.dataTransfer?.files));

  $("#scanWatchBtn").addEventListener("click", async () => {
    try {
      const res = await api("/api/files/scan-folders", { method: "POST" });
      toast(`Added ${res.added} new file(s)${res.duplicates ? ` • ${res.duplicates} skipped` : ""}`);
      await refreshState();
    } catch (err) { toast(err.message); }
  });

  $("#restoreFileInput").addEventListener("change", async (e) => {
    const file = e.target.files?.[0];
    e.target.value = "";
    if (!file) return;
    try {
      const envelope = JSON.parse(await file.text());
      const res = await api("/api/snapshots/restore", { method: "POST", body: JSON.stringify(envelope) });
      toast(`Restored ${res.restoredFiles} file(s)!`);
      await refreshState();
    } catch (err) { toast(`Could not restore: ${err.message}`); }
  });

  function accountById(id) { return appState.accounts.find((a) => a.id === id) || null; }
  function sourceBadge(f) {
    if (f.status !== "UPLOADED") return { cls: "local", text: friendlyStatus(f.status) };
    const acc = accountById(f.targetAccountId);
    if (f.primaryProvider === "TELEGRAM" || acc?.backendType === "TELEGRAM") return { cls: "telegram", text: "Telegram" };
    return { cls: "gdrive", text: "Drive" };
  }

  async function refreshState() { appState = await api("/api/state"); renderAll(); }
  function connectEvents() {
    const es = new EventSource("/api/events");
    es.addEventListener("queue", () => refreshState().catch(() => {}));
  }

  function renderBannerStrip() {
    const p = appState.drivePoolSummary || { accountCount: 0, freeBytes: 0 };
    const uploaded = appState.files.filter((f) => f.status === "UPLOADED");
    const totalStored = appState.accounts.reduce((s, acc) => {
      const fileSum = uploaded.filter((f) => f.targetAccountId === acc.id).reduce((x, f) => x + f.sizeBytes, 0);
      return s + Math.max(acc.appUsedBytes || 0, fileSum);
    }, 0);
    $("#stripPool").textContent = p.accountCount ? formatBytes(p.freeBytes) : "Connect";
    $("#stripTotal").textContent = formatBytes(totalStored);
    $("#stripFiles").textContent = String(appState.files.length);

    const activeQ = appState.files.filter((f) => f.status !== "UPLOADED").length;
    const badge = $("#navQueueCount");
    badge.textContent = String(activeQ);
    badge.hidden = activeQ === 0;
  }

  function renderQuickConnectCards() {
    return `
      <div class="grid-3">
        <div class="card card-hero">
          <h3>Google Drive</h3>
          <div class="row-actions" style="margin-top:10px"><button type="button" class="btn btn-accent btn-sm" data-open-drive-oauth>Connect + Guide</button></div>
        </div>
        <div class="card card-pool">
          <h3>Google Drive (Login Key)</h3>
          <div class="row-actions" style="margin-top:10px"><button type="button" class="btn btn-amber btn-sm" data-open-byo-drive>Paste Key + Guide</button></div>
        </div>
        <div class="card card-tg">
          <h3>Telegram</h3>
          <div class="row-actions" style="margin-top:10px"><button type="button" class="btn btn-mist btn-sm" data-open-tg-wizard>Connect + Guide</button></div>
        </div>
      </div>
    `;
  }

  function wireQuickConnect(root = document) {
    $$("[data-open-drive-oauth]", root).forEach((b) => b.addEventListener("click", openDriveOAuthDialog));
    $$("[data-open-byo-drive]", root).forEach((b) => b.addEventListener("click", openByoDriveDialog));
    $$("[data-open-tg-wizard]", root).forEach((b) => b.addEventListener("click", openTelegramAuthDialog));
  }

  // ---------- PAGE 1: GALLERY ----------
  function renderGallery() {
    const matchSearch = (f) => !searchQuery || f.fileName.toLowerCase().includes(searchQuery);
    const visual = appState.files.filter((f) => (f.category === "IMAGE" || f.category === "VIDEO") && matchSearch(f));
    const audio = appState.files.filter((f) => f.category === "AUDIO" && matchSearch(f));
    const docs = appState.files.filter((f) => f.category === "DOCUMENT" && matchSearch(f));

    $("#photosCount").textContent = String(visual.length);
    $("#musicCount").textContent = String(audio.length);
    $("#docsCount").textContent = String(docs.length);

    const filtered = visual.filter((f) => {
      if (sourceFilter === "GDRIVE") return f.primaryProvider === "GDRIVE_POOL";
      if (sourceFilter === "TELEGRAM") return f.primaryProvider === "TELEGRAM";
      if (sourceFilter === "ENCRYPTED") return Boolean(f.encryptionMetadata);
      return true;
    });

    if (!filtered.length) {
      $("#photosGridContainer").innerHTML = `
        <div class="card empty-state">
          <h3>${searchQuery ? "No matching files" : "No photos or videos yet"}</h3>
          <div class="row-actions">
            <button type="button" class="btn btn-primary" id="emptyUploadBtn">+ Add Files</button>
            <button type="button" class="btn btn-outline" id="emptyAccBtn">Connect Accounts</button>
          </div>
        </div>
      `;
      $("#emptyUploadBtn").addEventListener("click", () => $("#globalFileInput").click());
      $("#emptyAccBtn").addEventListener("click", openAccountsDialog);
    } else {
      $("#photosGridContainer").innerHTML = `
        <div class="media-grid">
          ${filtered.map((item) => {
            const b = sourceBadge(item);
            return `
              <button type="button" class="media-tile" data-open-id="${item.id}">
                ${item.category === "IMAGE"
                  ? `<img src="/api/files/${item.id}/stream" alt="${esc(item.fileName)}" loading="lazy">`
                  : `<div class="tile-placeholder">▶ VIDEO</div>`}
                <div class="tile-overlay-top">
                  <span class="src-pill ${b.cls}">${esc(b.text)}</span>
                  ${item.encryptionMetadata ? `<span class="lock-pill" title="Locked">🔒</span>` : ""}
                </div>
                <div class="tile-overlay-bottom">
                  <span>${esc(item.fileName.slice(0, 22))}</span>
                  <span>${formatBytes(item.sizeBytes)}</span>
                </div>
              </button>
            `;
          }).join("")}
        </div>
      `;
    }

    $("#musicListContainer").innerHTML = audio.length ? audio.map((t) => {
      const b = sourceBadge(t);
      return `
        <div class="card" style="display:flex;flex-direction:column;gap:8px">
          <div style="display:flex;justify-content:space-between;align-items:center;gap:8px">
            <strong>${esc(t.fileName)}</strong>
            <span class="src-pill ${b.cls}">${esc(b.text)}</span>
          </div>
          <audio controls preload="none" src="/api/files/${t.id}/stream" style="width:100%"></audio>
          <div class="row-actions">
            <small style="color:var(--ink-muted)">${formatBytes(t.sizeBytes)}</small>
            <a class="btn btn-outline btn-sm" href="/api/files/${t.id}/download">Download</a>
          </div>
        </div>
      `;
    }).join("") : `<div class="card empty-state"><p>No music yet.</p></div>`;

    $("#docsListContainer").innerHTML = docs.length ? docs.map((d) => {
      const b = sourceBadge(d);
      return `
        <div class="list-card">
          <div class="list-card-meta"><strong>${esc(d.fileName)}</strong><small>${formatBytes(d.sizeBytes)}</small></div>
          <span class="src-pill ${b.cls}">${esc(b.text)}</span>
          <a class="btn btn-outline btn-sm" href="/api/files/${d.id}/download">Download</a>
          <button type="button" class="btn btn-outline btn-sm" data-open-id="${d.id}">Open</button>
        </div>
      `;
    }).join("") : `<div class="card empty-state"><p>No files yet.</p></div>`;

    $$("[data-open-id]").forEach((el) => el.addEventListener("click", () => openViewer(Number(el.dataset.openId))));
    $("#galleryQuickStart").innerHTML = appState.accounts.length ? "" : renderQuickConnectCards();
    wireQuickConnect($("#galleryQuickStart"));
  }

  function openViewer(id) {
    const f = appState.files.find((x) => x.id === id);
    if (!f) return;
    const acc = accountById(f.targetAccountId);
    const b = sourceBadge(f);
    const isPdf = f.mimeType === "application/pdf" || f.fileName.toLowerCase().endsWith(".pdf");
    $("#viewerTitle").textContent = f.fileName;
    $("#viewerBody").innerHTML = `
      ${f.category === "IMAGE" ? `<div class="viewer-media"><img src="/api/files/${f.id}/stream" alt="${esc(f.fileName)}"></div>` : ""}
      ${f.category === "VIDEO" ? `<div class="viewer-media"><video controls preload="metadata" src="/api/files/${f.id}/stream"></video></div>` : ""}
      ${f.category === "AUDIO" ? `<audio controls src="/api/files/${f.id}/stream" style="width:100%"></audio>` : ""}
      ${isPdf ? `<iframe class="viewer-pdf" src="/api/files/${f.id}/stream" title="${esc(f.fileName)}"></iframe>` : ""}
      <div class="row-actions">
        <span class="src-pill ${b.cls}">${esc(b.text)}</span>
        <span class="status-badge ${f.status.toLowerCase()}">${esc(friendlyStatus(f.status))}</span>
        <span style="color:var(--ink-muted);font-size:0.84rem">${formatBytes(f.sizeBytes)}</span>
        ${f.encryptionMetadata ? `<span class="status-badge rate_limited">🔒 Locked</span>` : ""}
      </div>
      <div class="row-actions">
        <a class="btn btn-primary btn-sm" href="/api/files/${f.id}/download">Download</a>
        <button type="button" class="btn btn-danger btn-sm" id="delLocalOnlyBtn">Remove</button>
        ${f.remoteId ? `<button type="button" class="btn btn-danger btn-sm" id="delRemoteBtn">Delete Everywhere</button>` : ""}
      </div>
      <details style="font-size:0.78rem;color:var(--ink-muted)">
        <summary style="cursor:pointer">File Details</summary>
        <dl class="meta-table" style="margin-top:8px">
          <dt>Where</dt><dd>${esc(acc ? acc.displayName : "Not uploaded yet")}</dd>
          <dt>Type</dt><dd>${esc(f.mimeType)}</dd>
          <dt>Fingerprint</dt><dd class="mono">${esc(f.sha256)}</dd>
        </dl>
      </details>
    `;
    $("#delLocalOnlyBtn").addEventListener("click", async () => {
      await api(`/api/files/${f.id}`, { method: "DELETE" });
      $("#viewerDialog").close();
      toast("Removed.");
      await refreshState();
    });
    $("#delRemoteBtn")?.addEventListener("click", async () => {
      await api(`/api/files/${f.id}?remote=true`, { method: "DELETE" });
      $("#viewerDialog").close();
      toast("Deleted everywhere.");
      await refreshState();
    });
    $("#viewerDialog").showModal();
  }

  // ---------- PAGE 2: DASHBOARD ----------
  function renderDashboard() {
    const s = appState.settings;
    const uploaded = appState.files.filter((f) => f.status === "UPLOADED");
    const waiting = appState.files.filter((f) => f.status === "PENDING" || f.status === "UPLOADING").length;
    const failed = appState.files.filter((f) => f.status === "FAILED").length;
    const reclaimable = uploaded.filter((f) => !f.localDeleted && f.localManaged);
    const reclaimBytes = reclaimable.reduce((sum, f) => sum + f.sizeBytes, 0);

    const perAcc = appState.accounts.map((acc) => ({
      acc,
      bytes: Math.max(acc.appUsedBytes || 0, uploaded.filter((f) => f.targetAccountId === acc.id).reduce((x, f) => x + f.sizeBytes, 0)),
    }));
    const totalStored = perAcc.reduce((sum, x) => sum + x.bytes, 0);
    const pool = appState.drivePoolSummary;
    const poolPct = pool.accountCount ? Math.round(pool.utilizationRatio * 100) : 0;

    $("#dashboardContainer").innerHTML = `
      <div class="grid-2">
        <div class="card card-hero">
          <div style="font-size:0.74rem;color:var(--accent);font-weight:700">SAVED IN CLOUD</div>
          <div class="kpi-num">${formatBytes(totalStored)}</div>
          <div class="kpi-meta"><span>Saved: ${uploaded.length}</span><span>Waiting: ${waiting}</span><span>Failed: ${failed}</span></div>
          <div class="row-actions">
            <button type="button" class="btn btn-primary btn-sm" id="freeSpaceBtn" ${reclaimable.length ? "" : "disabled"}>Free Up Space (${formatBytes(reclaimBytes)})</button>
            <button type="button" class="btn btn-outline btn-sm" id="syncQuotasBtn">Refresh Space</button>
            <button type="button" class="btn btn-outline btn-sm" id="dashAccBtn">Accounts</button>
          </div>
        </div>

        <div class="card card-pool">
          <div style="display:flex;justify-content:space-between;align-items:baseline">
            <span style="font-size:0.74rem;color:var(--amber);font-weight:700">GOOGLE DRIVE FREE SPACE</span>
            <span style="font-size:0.85rem;color:var(--amber);font-weight:600">${pool.accountCount ? `${poolPct}% full` : "Not linked"}</span>
          </div>
          <div class="kpi-num">${pool.accountCount ? formatBytes(pool.freeBytes) : "—"}</div>
          <div class="progress-bar"><div class="progress-fill ${poolPct >= s.driveOverflowPercent ? "danger" : "warn"}" style="width:${poolPct}%"></div></div>
          <div class="row-actions" style="margin-top:12px">
            <button type="button" class="btn btn-outline btn-sm" id="qSnapCloudBtn">Save Backup to Cloud</button>
            <a class="btn btn-outline btn-sm" href="/api/snapshots/export">Download Backup</a>
            <button type="button" class="btn btn-outline btn-sm" id="restoreBtn">Restore Backup</button>
          </div>
        </div>
      </div>

      ${perAcc.length ? `
        <div class="card">
          <h3>Where Your Files Live</h3>
          <div class="breakdown-bar">
            ${perAcc.map((it, i) => `<div class="breakdown-seg" style="width:${totalStored ? ((it.bytes / totalStored) * 100).toFixed(2) : 0}%;background:${CHART_COLORS[i % CHART_COLORS.length]}"></div>`).join("")}
          </div>
          <div class="legend-row">
            ${perAcc.map((it, i) => `<span class="legend-item"><span class="legend-dot" style="background:${CHART_COLORS[i % CHART_COLORS.length]}"></span>${esc(it.acc.displayName)}: ${formatBytes(it.bytes)}</span>`).join("")}
          </div>
        </div>
      ` : renderQuickConnectCards()}

      ${appState.accounts.length ? `
        <div class="grid-3">
          ${appState.accounts.map((acc) => {
            const isUnlim = acc.backendType === "TELEGRAM" || acc.totalBytes >= UNLIMITED;
            const cap = acc.capBytes ?? acc.totalBytes;
            const pct = isUnlim ? 0 : Math.min(100, Math.round((acc.usedBytes / Math.max(1, cap)) * 100));
            return `
              <div class="card">
                <div style="display:flex;justify-content:space-between;align-items:center;gap:8px">
                  <strong>${esc(acc.displayName)}</strong>
                  <span class="status-badge ${acc.status.toLowerCase()}">${esc(friendlyStatus(acc.status))}</span>
                </div>
                <small style="display:block;color:var(--ink-subtle);margin:4px 0 8px">${esc(acc.accountIdentifier)}</small>
                <div style="font-size:0.86rem;margin-bottom:6px">Stored by app: <strong>${formatBytes(acc.appUsedBytes)}</strong></div>
                ${isUnlim
                  ? `<small style="color:var(--mist);font-weight:600">Unlimited private channel</small>`
                  : `<div class="progress-bar"><div class="progress-fill ${pct >= 90 ? "danger" : pct >= 75 ? "warn" : ""}" style="width:${pct}%"></div></div>
                     <small style="color:var(--ink-muted)">${formatBytes(acc.usedBytes)} / ${formatBytes(acc.totalBytes)}</small>`}
              </div>
            `;
          }).join("")}
        </div>
      ` : ""}

      <div class="card">
        <div style="display:flex;flex-wrap:wrap;justify-content:space-between;align-items:center;gap:10px;margin-bottom:10px">
          <h3>Uploads (${s.pauseAllUploads ? "Paused" : "Active"})</h3>
          <div class="row-actions">
            <button type="button" class="btn btn-primary btn-sm" id="qRunBtn">Upload Now</button>
            <button type="button" class="btn btn-outline btn-sm" id="qPauseBtn">${s.pauseAllUploads ? "Resume" : "Pause"}</button>
            ${failed ? `<button type="button" class="btn btn-danger btn-sm" id="qRetryAllBtn">Retry (${failed})</button>` : ""}
          </div>
        </div>
        <div class="list-stack">
          ${appState.files.map((f) => {
            const pct = f.status === "UPLOADED" ? 100 : f.sizeBytes ? Math.round(((f.bytesUploaded || 0) / f.sizeBytes) * 100) : 0;
            return `
              <div class="list-card" style="flex-direction:column;align-items:stretch;gap:6px">
                <div style="display:flex;justify-content:space-between;align-items:center">
                  <strong>${esc(f.fileName)}</strong>
                  <span class="status-badge ${f.status.toLowerCase()}">${esc(friendlyStatus(f.status))}</span>
                </div>
                ${f.status !== "UPLOADED" ? `<div class="progress-bar"><div class="progress-fill ${f.status === "FAILED" ? "danger" : ""}" style="width:${pct}%"></div></div>` : ""}
                ${f.status === "FAILED" ? `<div style="display:flex;justify-content:space-between;font-size:0.78rem;color:var(--danger)"><span>${esc(f.lastError || "Could not upload")}</span><button type="button" class="btn btn-outline btn-sm" data-retry-id="${f.id}">Try Again</button></div>` : ""}
              </div>
            `;
          }).join("") || `<p style="margin:0;color:var(--ink-muted);font-size:0.86rem">Nothing waiting.</p>`}
        </div>
      </div>
    `;

    wireQuickConnect($("#dashboardContainer"));
    $("#dashAccBtn").addEventListener("click", openAccountsDialog);
    $("#syncQuotasBtn").addEventListener("click", async () => {
      const res = await api("/api/accounts/sync-quotas", { method: "POST" });
      toast(`Updated ${res.results.length} Google Drive account(s).`);
      await refreshState();
    });
    $("#restoreBtn").addEventListener("click", () => $("#restoreFileInput").click());
    $("#freeSpaceBtn")?.addEventListener("click", openSafeDeleteDialog);
    $("#qRunBtn").addEventListener("click", async () => { await api("/api/queue/run", { method: "POST", body: JSON.stringify({ ignoreBackoff: true }) }); await refreshState(); });
    $("#qPauseBtn").addEventListener("click", async () => { await api("/api/settings", { method: "PATCH", body: JSON.stringify({ pauseAllUploads: !s.pauseAllUploads }) }); await refreshState(); });
    $("#qSnapCloudBtn").addEventListener("click", async () => {
      try { const res = await api("/api/snapshots/upload-cloud", { method: "POST" }); toast(`Backup saved to ${res.account}`); await refreshState(); }
      catch (err) { toast(err.message); }
    });
    $("#qRetryAllBtn")?.addEventListener("click", async () => { await api("/api/queue/retry-all", { method: "POST" }); await refreshState(); });
    $$("[data-retry-id]").forEach((b) => b.addEventListener("click", async () => { await api(`/api/queue/retry/${b.dataset.retryId}`, { method: "POST" }); await refreshState(); }));
  }

  // ---------- PAGE 3: SETTINGS ----------
  function renderSettings() {
    const s = appState.settings;
    const routes = appState.folderRoutes || [];
    $("#settingsContainer").innerHTML = `
      <div class="grid-3">
        <div class="card card-hero">
          <h3>Google Drive</h3>
          ${googleDriveGuide()}
          <button type="button" class="btn btn-accent btn-sm" style="margin-top:12px" data-open-drive-oauth>Connect Google Drive →</button>
        </div>
        <div class="card card-pool">
          <h3>Google Drive (Login Key)</h3>
          ${googleKeyGuide()}
          <button type="button" class="btn btn-amber btn-sm" style="margin-top:12px" data-open-byo-drive>Paste Login Key →</button>
        </div>
        <div class="card card-tg">
          <h3>Telegram</h3>
          ${telegramGuide()}
          <button type="button" class="btn btn-mist btn-sm" style="margin-top:12px" data-open-tg-wizard>Connect Telegram →</button>
        </div>
      </div>

      <div class="card">
        <h3>Saved Keys</h3>
        <div class="grid-2">
          <div class="field"><label for="setGCid">Google Client ID</label><input id="setGCid" value="${esc(s.googleClientId || "")}" placeholder="...apps.googleusercontent.com"></div>
          <div class="field"><label for="setGSec">Google Client Secret ${s.googleClientSecretConfigured ? "✓" : ""}</label><input id="setGSec" type="password" placeholder="${s.googleClientSecretConfigured ? "Saved" : "Paste secret"}"></div>
          <div class="field"><label for="setTgId">Telegram API ID</label><input id="setTgId" type="number" value="${s.telegramApiId || ""}" placeholder="12345678"></div>
          <div class="field"><label for="setTgHash">Telegram API Hash ${s.telegramApiHashConfigured ? "✓" : ""}</label><input id="setTgHash" type="password" placeholder="${s.telegramApiHashConfigured ? "Saved" : "Paste hash"}"></div>
        </div>
        <div class="row-actions" style="margin-top:12px">
          <button type="button" class="btn btn-primary btn-sm" id="saveCredsBtn">Save Keys</button>
        </div>
      </div>

      <div class="grid-2">
        <div class="card">
          <h3>Where Should Files Go?</h3>
          <div class="field">
            <label for="setStrategy">Saving Rule</label>
            <select id="setStrategy">
              <option value="SMART_TIERED" ${s.routingStrategy === "SMART_TIERED" ? "selected" : ""}>Smart Auto-Sort</option>
              <option value="MOST_FREE_SPACE" ${s.routingStrategy === "MOST_FREE_SPACE" ? "selected" : ""}>Pick Emptiest Space</option>
              <option value="PRIORITY" ${s.routingStrategy === "PRIORITY" ? "selected" : ""}>Use Accounts in Order</option>
            </select>
          </div>
          <div class="field"><label for="setThreshold">Send videos bigger than <strong><span id="tVal">${s.tieredThresholdMb}</span> MB</strong> to Telegram</label><input type="range" id="setThreshold" min="1" max="500" value="${s.tieredThresholdMb}"></div>
          <div class="field"><label for="setOverflow">Switch to Telegram when Drive is <strong><span id="oVal">${s.driveOverflowPercent}</span>%</strong> full</label><input type="range" id="setOverflow" min="50" max="98" value="${s.driveOverflowPercent}"></div>
          <div class="field"><label for="setConc">Upload at the same time: <strong id="cVal">${s.maxConcurrentUploads}</strong></label><input type="range" id="setConc" min="1" max="4" value="${s.maxConcurrentUploads}"></div>
          <div class="router-result" id="simOut"></div>
        </div>

        <div class="card">
          <h3>Safety &amp; Folders</h3>
          <div class="setting-row"><label for="swEnc"><strong>Lock Files With Password</strong><small>Only you can open them</small></label><input id="swEnc" type="checkbox" switch ${s.encryptionEnabled ? "checked" : ""}></div>
          <div class="setting-row"><label for="swStrict"><strong>Double-Check Before Deleting</strong><small>Verify backup matches before freeing space</small></label><input id="swStrict" type="checkbox" switch ${s.strictDeleteVerification ? "checked" : ""}></div>
          <div class="setting-row"><label for="swSnap"><strong>Auto Backup List</strong></label><input id="swSnap" type="checkbox" switch ${s.autoSnapshotEnabled ? "checked" : ""}></div>
          <div class="field"><label for="setPass">Lock Password</label><div class="row-actions"><input id="setPass" type="password" placeholder="At least 6 letters" style="flex:1"><button type="button" class="btn btn-outline btn-sm" id="setPassBtn">Set</button></div></div>
          <div class="field"><label for="setWatchFolders">Auto-Check Laptop Folders (one per line)</label>
            <textarea id="setWatchFolders" rows="2" placeholder="~/Pictures">${esc((s.watchFolders || []).join("\n"))}</textarea>
            <button type="button" class="btn btn-outline btn-sm" style="align-self:start;margin-top:4px" id="saveFoldersBtn">Save &amp; Check Now</button>
          </div>
        </div>
      </div>

      <div class="card">
        <h3>Folder Rules</h3>
        <div class="list-stack" style="margin-bottom:10px">
          ${routes.map((r) => `
            <div class="list-card">
              <strong>${esc(r.displayName)}</strong>
              <span class="src-pill ${r.preferredBackendType === "TELEGRAM" ? "telegram" : r.preferredBackendType === "GOOGLE_DRIVE" ? "gdrive" : "local"}">
                ${r.preferredBackendType === "TELEGRAM" ? "Always Telegram" : r.preferredBackendType === "GOOGLE_DRIVE" ? "Always Google Drive" : "Auto"}
              </span>
              <button type="button" class="btn btn-danger btn-sm" data-del-route="${esc(r.folderKey)}">Remove</button>
            </div>
          `).join("")}
        </div>
        <div class="row-actions">
          <input id="newRouteKey" placeholder="Folder name (e.g. Movies)" style="flex:1;min-width:160px;padding:8px 10px;border-radius:6px;border:1px solid var(--line-strong);background:var(--bg);color:var(--ink)">
          <select id="newRouteTarget" style="padding:8px 10px;border-radius:6px;border:1px solid var(--line-strong);background:var(--bg);color:var(--ink)">
            <option value="TELEGRAM">Always Telegram</option>
            <option value="GOOGLE_DRIVE">Always Google Drive</option>
            <option value="AUTO">Auto</option>
          </select>
          <button type="button" class="btn btn-primary btn-sm" id="addRouteBtn">Add Rule</button>
        </div>
      </div>
    `;

    wireQuickConnect($("#settingsContainer"));
    const patchSetting = async (patch) => { await api("/api/settings", { method: "PATCH", body: JSON.stringify(patch) }); await refreshState(); };

    $("#saveCredsBtn").addEventListener("click", async () => {
      await patchSetting({
        googleClientId: $("#setGCid").value.trim(),
        googleClientSecret: $("#setGSec").value.trim() || undefined,
        telegramApiId: Number($("#setTgId").value) || 0,
        telegramApiHash: $("#setTgHash").value.trim() || undefined,
      });
      toast("Saved!");
    });
    $("#setStrategy").addEventListener("change", (e) => patchSetting({ routingStrategy: e.target.value }));
    $("#setThreshold").addEventListener("input", (e) => { $("#tVal").textContent = e.target.value; });
    $("#setThreshold").addEventListener("change", (e) => patchSetting({ tieredThresholdMb: Number(e.target.value) }));
    $("#setOverflow").addEventListener("input", (e) => { $("#oVal").textContent = e.target.value; });
    $("#setOverflow").addEventListener("change", (e) => patchSetting({ driveOverflowPercent: Number(e.target.value) }));
    $("#setConc").addEventListener("input", (e) => { $("#cVal").textContent = e.target.value; });
    $("#setConc").addEventListener("change", (e) => patchSetting({ maxConcurrentUploads: Number(e.target.value) }));
    $("#swEnc").addEventListener("change", (e) => patchSetting({ encryptionEnabled: e.target.checked }));
    $("#swStrict").addEventListener("change", (e) => patchSetting({ strictDeleteVerification: e.target.checked }));
    $("#swSnap").addEventListener("change", (e) => patchSetting({ autoSnapshotEnabled: e.target.checked }));
    $("#setPassBtn").addEventListener("click", async () => {
      try { await api("/api/settings/passphrase", { method: "POST", body: JSON.stringify({ passphrase: $("#setPass").value }) }); $("#setPass").value = ""; toast("Password saved!"); }
      catch (err) { toast(err.message); }
    });
    $("#saveFoldersBtn").addEventListener("click", async () => {
      const list = $("#setWatchFolders").value.split("\n").map((x) => x.trim()).filter(Boolean);
      await api("/api/settings", { method: "PATCH", body: JSON.stringify({ watchFolders: list }) });
      const res = await api("/api/files/scan-folders", { method: "POST" });
      toast(`Found ${res.added} new file(s).`);
      await refreshState();
    });
    $("#addRouteBtn").addEventListener("click", async () => {
      const key = $("#newRouteKey").value.trim();
      if (!key) return;
      await api("/api/folder-routes", { method: "POST", body: JSON.stringify({ folderKey: key, displayName: key, preferredBackendType: $("#newRouteTarget").value }) });
      await refreshState();
      toast("Rule added!");
    });
    $$("[data-del-route]").forEach((b) => b.addEventListener("click", async () => {
      await api(`/api/folder-routes/${encodeURIComponent(b.dataset.delRoute)}`, { method: "DELETE" });
      await refreshState();
    }));

    api("/api/router/simulate", { method: "POST", body: JSON.stringify({ fileName: "movie.mp4", sizeBytes: 80 * MB }) })
      .then((res) => {
        $("#simOut").innerHTML = res.decision
          ? `Example 80 MB video → <strong>${esc(res.decision.account.displayName)}</strong>`
          : "Connect Google Drive or Telegram to turn on auto-sorting.";
      }).catch(() => {});
  }

  // ---------- Modals ----------
  function openAccountsDialog() { renderAccountsBody(); $("#accountsDialog").showModal(); }
  function renderAccountsBody() {
    $("#accountsBody").innerHTML = `
      <div class="grid-3">
        <button type="button" class="btn btn-accent" id="accDriveOAuthBtn">+ Google Drive</button>
        <button type="button" class="btn btn-amber" id="accByoDriveBtn">+ Google Login Key</button>
        <button type="button" class="btn btn-mist" id="accTgBtn">+ Telegram</button>
      </div>
      <div class="list-stack">
        ${appState.accounts.map((acc, i) => `
          <div class="card" style="padding:14px">
            <div style="display:flex;justify-content:space-between;align-items:center">
              <div><strong>#${i + 1} ${esc(acc.displayName)}</strong><small style="display:block;color:var(--ink-muted)">${esc(acc.accountIdentifier)}</small></div>
              <span class="status-badge ${acc.status.toLowerCase()}">${esc(friendlyStatus(acc.status))}</span>
            </div>
            <div style="font-size:0.78rem;color:var(--ink-muted);margin:6px 0">Saved: ${formatBytes(acc.appUsedBytes)} ${acc.capBytes ? `• Limit: ${formatBytes(acc.capBytes)}` : "• Unlimited"}</div>
            <div class="row-actions">
              ${acc.backendType === "TELEGRAM" ? `<button type="button" class="btn btn-mist btn-sm" data-tg-channels="${acc.id}">Pick Channel</button>` : ""}
              ${acc.backendType === "GOOGLE_DRIVE" ? `<button type="button" class="btn btn-outline btn-sm" data-cap-acc="${acc.id}">Limit (GB)</button>` : ""}
              <button type="button" class="btn btn-outline btn-sm" data-toggle-acc="${acc.id}">${acc.isEnabled ? "Pause" : "Resume"}</button>
              <button type="button" class="btn btn-outline btn-sm" data-up-acc="${acc.id}" ${i === 0 ? "disabled" : ""}>↑</button>
              <button type="button" class="btn btn-outline btn-sm" data-down-acc="${acc.id}" ${i === appState.accounts.length - 1 ? "disabled" : ""}>↓</button>
              <button type="button" class="btn btn-danger btn-sm" data-del-acc="${acc.id}">Remove</button>
            </div>
          </div>
        `).join("") || `<p style="margin:0;color:var(--ink-muted);text-align:center">Tap any button above to link your first account.</p>`}
      </div>
    `;
    $("#accDriveOAuthBtn").addEventListener("click", () => { $("#accountsDialog").close(); openDriveOAuthDialog(); });
    $("#accByoDriveBtn").addEventListener("click", () => { $("#accountsDialog").close(); openByoDriveDialog(); });
    $("#accTgBtn").addEventListener("click", () => { $("#accountsDialog").close(); openTelegramAuthDialog(); });
    $$("[data-toggle-acc]").forEach((b) => b.addEventListener("click", async () => {
      const acc = accountById(Number(b.dataset.toggleAcc));
      await api(`/api/accounts/${acc.id}`, { method: "PATCH", body: JSON.stringify({ isEnabled: !acc.isEnabled }) });
      await refreshState(); renderAccountsBody();
    }));
    $$("[data-cap-acc]").forEach((b) => b.addEventListener("click", async () => {
      const acc = accountById(Number(b.dataset.capAcc));
      const val = prompt("Max GB to use on this Google Drive (blank = no limit):", acc.capBytes ? String(Math.round(acc.capBytes / GB)) : "14");
      if (val === null) return;
      await api(`/api/accounts/${acc.id}`, { method: "PATCH", body: JSON.stringify({ capGb: val.trim() === "" ? null : Number(val) }) });
      await refreshState(); renderAccountsBody();
    }));
    $$("[data-del-acc]").forEach((b) => b.addEventListener("click", async () => {
      await api(`/api/accounts/${b.dataset.delAcc}`, { method: "DELETE" });
      await refreshState(); renderAccountsBody();
    }));
    const reorder = async (idx, dir) => {
      const ids = appState.accounts.map((a) => a.id);
      const j = idx + dir;
      if (j < 0 || j >= ids.length) return;
      [ids[idx], ids[j]] = [ids[j], ids[idx]];
      await api("/api/accounts/reorder", { method: "POST", body: JSON.stringify({ orderedIds: ids }) });
      await refreshState(); renderAccountsBody();
    };
    $$("[data-up-acc]").forEach((b) => b.addEventListener("click", () => reorder(appState.accounts.findIndex((a) => a.id === Number(b.dataset.upAcc)), -1)));
    $$("[data-down-acc]").forEach((b) => b.addEventListener("click", () => reorder(appState.accounts.findIndex((a) => a.id === Number(b.dataset.downAcc)), 1)));
    $$("[data-tg-channels]").forEach((b) => b.addEventListener("click", () => openTelegramChannelsDialog(Number(b.dataset.tgChannels))));
  }

  function openDriveOAuthDialog() {
    const s = appState.settings;
    $("#driveOAuthBody").innerHTML = `
      <div class="tutorial-split">
        <div class="card">${googleDriveGuide()}</div>
        <div class="card card-hero" style="align-self:start">
          <h3>Paste &amp; Sign In</h3>
          <div class="field"><label for="doCid">Client ID</label><input id="doCid" value="${esc(s.googleClientId || "")}" placeholder="...apps.googleusercontent.com"></div>
          <div class="field"><label for="doSec">Client Secret ${s.googleClientSecretConfigured ? "✓" : ""}</label><input id="doSec" type="password" placeholder="${s.googleClientSecretConfigured ? "Saved" : "Paste secret"}"></div>
          <button type="button" class="btn btn-accent" style="margin-top:14px" id="doSaveAndGoBtn">Save &amp; Sign In with Google →</button>
        </div>
      </div>
    `;
    $("#doSaveAndGoBtn").addEventListener("click", async () => {
      try {
        await api("/api/settings", { method: "PATCH", body: JSON.stringify({ googleClientId: $("#doCid").value.trim(), googleClientSecret: $("#doSec").value.trim() || undefined }) });
        location.href = "/api/auth/google/start";
      } catch (err) { toast(err.message); }
    });
    $("#driveOAuthDialog").showModal();
  }

  function openByoDriveDialog() {
    $("#byoDriveBody").innerHTML = `
      <div class="tutorial-split">
        <div class="card">${googleKeyGuide()}</div>
        <div class="card card-pool" style="align-self:start">
          <h3>Paste Your Login Key</h3>
          <div class="field"><label for="byoEmail">Gmail (optional)</label><input id="byoEmail" placeholder="you@gmail.com"></div>
          <div class="field"><label for="byoCid">Client ID (blank = saved)</label><input id="byoCid"></div>
          <div class="field"><label for="byoSec">Client Secret (blank = saved)</label><input id="byoSec" type="password"></div>
          <div class="field"><label for="byoRt">Refresh Token (starts with 1//)</label><input id="byoRt" type="password" placeholder="1//0g..."></div>
          <div class="field"><label for="byoCap">Limit (GB)</label><input id="byoCap" type="number" value="14"></div>
          <button type="button" class="btn btn-amber" style="margin-top:12px" id="byoSubmitBtn">Link Google Drive</button>
        </div>
      </div>
    `;
    $("#byoSubmitBtn").addEventListener("click", async () => {
      try {
        await api("/api/accounts/gdrive-token", { method: "POST", body: JSON.stringify({ email: $("#byoEmail").value, clientId: $("#byoCid").value, clientSecret: $("#byoSec").value, refreshToken: $("#byoRt").value, capGb: Number($("#byoCap").value) || 14 }) });
        $("#byoDriveDialog").close();
        toast("Linked!");
        await refreshState();
      } catch (err) { toast(err.message); }
    });
    $("#byoDriveDialog").showModal();
  }

  function openTelegramAuthDialog() {
    tgAuthToken = null; tgNeedsPassword = false;
    $("#telegramTitle").textContent = "Connect Telegram";
    $("#telegramBody").innerHTML = `
      <div class="tutorial-split">
        <div class="card">${telegramGuide()}</div>
        <div class="card card-tg" style="align-self:start">
          <h3>Log In</h3>
          <div class="field"><label for="tgApiId">API ID</label><input id="tgApiId" type="number" value="${appState.settings.telegramApiId || ""}" placeholder="12345678"></div>
          <div class="field"><label for="tgApiHash">API Hash ${appState.settings.telegramApiHashConfigured ? "✓" : ""}</label><input id="tgApiHash" type="password" placeholder="Paste code"></div>
          <div class="field"><label for="tgPhone">Phone (+country code)</label><input id="tgPhone" placeholder="+919876543210"></div>
          <button type="button" class="btn btn-mist" style="margin-top:12px" id="tgSendCodeBtn">Send Code</button>
          <div id="tgOtpWrap" hidden style="display:flex;flex-direction:column;gap:8px;margin-top:12px;padding-top:12px;border-top:1px solid var(--line)">
            <div class="field"><label for="tgOtp">Code from Telegram</label><input id="tgOtp" placeholder="12345"></div>
            <div class="field" id="tg2faWrap" hidden><label for="tg2fa">Password</label><input id="tg2fa" type="password"></div>
            <button type="button" class="btn btn-accent" id="tgVerifyBtn">Sign In →</button>
          </div>
        </div>
      </div>
    `;
    $("#tgSendCodeBtn").addEventListener("click", async () => {
      try {
        const res = await api("/api/auth/telegram/send-code", { method: "POST", body: JSON.stringify({ apiId: Number($("#tgApiId").value) || undefined, apiHash: $("#tgApiHash").value || undefined, phoneNumber: $("#tgPhone").value }) });
        tgAuthToken = res.authToken; $("#tgOtpWrap").hidden = false; toast("Code sent! Check Telegram.");
      } catch (err) { toast(err.message); }
    });
    $("#tgVerifyBtn").addEventListener("click", async () => {
      try {
        const res = await api("/api/auth/telegram/verify", { method: "POST", body: JSON.stringify({ authToken: tgAuthToken, code: $("#tgOtp").value, password: tgNeedsPassword ? $("#tg2fa").value : undefined }) });
        if (res.needsPassword) { tgNeedsPassword = true; $("#tg2faWrap").hidden = false; toast("Enter your Telegram password."); return; }
        await refreshState();
        openTelegramChannelsDialog(res.account.id);
      } catch (err) { toast(err.message); }
    });
    $("#telegramDialog").showModal();
  }

  async function openTelegramChannelsDialog(accountId) {
    $("#telegramTitle").textContent = "Pick Storage Channel";
    $("#telegramBody").innerHTML = `<p style="color:var(--ink-muted)">Loading channels...</p>`;
    if (!$("#telegramDialog").open) $("#telegramDialog").showModal();
    try {
      const { channels } = await api(`/api/accounts/${accountId}/telegram/channels`);
      $("#telegramBody").innerHTML = `
        <div class="row-actions">
          <input id="newChName" value="CloudVault Private Vault" style="flex:1;padding:8px 10px;border-radius:6px;border:1px solid var(--line-strong);background:var(--bg);color:var(--ink)">
          <button type="button" class="btn btn-mist btn-sm" id="createChBtn">+ Create Private Channel</button>
        </div>
        <div class="list-stack">
          ${channels.map((ch) => `
            <div class="list-card">
              <strong>${esc(ch.title)}</strong>
              <button type="button" class="btn btn-outline btn-sm" data-pick-ch="${esc(ch.channelId)}" data-pick-hash="${esc(ch.accessHash)}">Use</button>
            </div>
          `).join("") || `<p style="color:var(--ink-muted)">Tap Create Private Channel above.</p>`}
        </div>
      `;
      $("#createChBtn").addEventListener("click", async () => {
        try { await api(`/api/accounts/${accountId}/telegram/create-channel`, { method: "POST", body: JSON.stringify({ title: $("#newChName").value }) }); toast("Ready!"); $("#telegramDialog").close(); await refreshState(); }
        catch (err) { toast(err.message); }
      });
      $$("[data-pick-ch]").forEach((b) => b.addEventListener("click", async () => {
        await api(`/api/accounts/${accountId}/telegram/select-channel`, { method: "POST", body: JSON.stringify({ channelId: b.dataset.pickCh, accessHash: b.dataset.pickHash }) });
        toast("Channel picked!"); $("#telegramDialog").close(); await refreshState();
      }));
    } catch (err) {
      $("#telegramBody").innerHTML = `<p style="color:var(--danger)">${esc(err.message)}</p>`;
    }
  }

  async function openSafeDeleteDialog() {
    $("#safeDeleteBody").innerHTML = `<p style="color:var(--ink-muted)">Checking backups...</p>`;
    $("#safeDeleteDialog").showModal();
    try {
      const plan = await api("/api/cleanup/verify-free", { method: "POST", body: JSON.stringify({ dryRun: true, strictMode: appState.settings.strictDeleteVerification }) });
      const total = plan.verified.reduce((s, f) => s + f.sizeBytes, 0);
      $("#safeDeleteBody").innerHTML = `
        <div class="card card-hero"><strong>Safe to remove: ${plan.verified.length} (${formatBytes(total)})</strong><ul>${plan.verified.map((v) => `<li>${esc(v.fileName)}</li>`).join("") || "<li>None</li>"}</ul></div>
        ${plan.rejected.length ? `<div class="card" style="background:var(--danger-soft);color:var(--danger)"><strong>Kept safe: ${plan.rejected.length}</strong><ul>${plan.rejected.map((r) => `<li>${esc(r.fileName)}</li>`).join("")}</ul></div>` : ""}
        <button type="button" class="btn btn-primary" id="doFreeBtn" ${plan.verified.length ? "" : "disabled"}>Free Up Space Now</button>
      `;
      $("#doFreeBtn")?.addEventListener("click", async () => {
        const res = await api("/api/cleanup/verify-free", { method: "POST", body: JSON.stringify({ dryRun: false, strictMode: appState.settings.strictDeleteVerification }) });
        $("#safeDeleteDialog").close(); toast(`Freed ${formatBytes(res.freedBytes)}!`); await refreshState();
      });
    } catch (err) { $("#safeDeleteBody").innerHTML = `<p style="color:var(--danger)">${esc(err.message)}</p>`; }
  }

  function renderAll() {
    renderBannerStrip();
    if (activePage === "gallery") renderGallery();
    else if (activePage === "dashboard") renderDashboard();
    else if (activePage === "settings" && !$("#page-settings").contains(document.activeElement)) renderSettings();
  }

  const params = new URLSearchParams(location.search);
  if (params.get("toast")) { toast(params.get("toast")); history.replaceState({}, "", "/"); }

  selectGalleryTab("photos");
  refreshState().catch(() => toast("Could not reach local app."));
  connectEvents();
})();

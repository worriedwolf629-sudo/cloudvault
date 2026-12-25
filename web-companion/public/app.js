// CloudVault Live Editorial Web Companion — 100% wired to local real backend APIs
(() => {
  const GB = 1024 ** 3;
  const MB = 1024 ** 2;
  const UNLIMITED = 10 ** 15;
  const CHART_COLORS = ["#A9D482", "#E5B95C", "#B7D5DC", "#7AA86E", "#C9963B", "#7FA6B0"];

  const $ = (s, r = document) => r.querySelector(s);
  const $$ = (s, r = document) => [...r.querySelectorAll(s)];
  const esc = (s) => String(s ?? "")
    .replace(/&/g, "&amp;").replace(/</g, "&lt;").replace(/>/g, "&gt;")
    .replace(/"/g, "&quot;").replace(/'/g, "&#39;");

  let appState = {
    settings: {}, accounts: [],
    drivePoolSummary: { accountCount: 0, totalBytes: 0, usedBytes: 0, effectiveCapBytes: 0, freeBytes: 0, utilizationRatio: 1 },
    files: [], queue: [], folderRoutes: [],
  };
  let sourceFilter = "ALL";
  let tgAuthToken = null;
  let tgNeedsPassword = false;

  const formatBytes = (bytes) => {
    const b = Number(bytes || 0);
    if (b >= GB) return `${(b / GB).toFixed(b >= 10 * GB ? 1 : 2)} GB`;
    if (b >= MB) return `${(b / MB).toFixed(b >= 100 * MB ? 0 : 1)} MB`;
    if (b >= 1024) return `${(b / 1024).toFixed(0)} KB`;
    return `${Math.round(b)} B`;
  };

  function toast(msg) {
    const el = document.createElement("div");
    el.className = "toast";
    el.textContent = msg;
    $("#toastHost").appendChild(el);
    setTimeout(() => el.remove(), 4200);
  }

  async function api(url, opts = {}) {
    const res = await fetch(url, {
      ...opts,
      headers: opts.body instanceof FormData ? opts.headers : { "Content-Type": "application/json", ...(opts.headers || {}) },
    });
    const text = await res.text();
    let data = {};
    try { data = text ? JSON.parse(text) : {}; } catch (_) { data = { raw: text }; }
    if (!res.ok) throw new Error(data.error || `Request failed (${res.status})`);
    return data;
  }

  // Light-dismiss fallback for <dialog closedby="any">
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

  // ---------- Scroll Chrome (header frost + left scroll track + active nav spy) ----------
  const header = $("#siteHeader");
  const railThumb = $("#scrollRailThumb");
  const sectionMap = [
    ["hero", $("#hero")],
    ["gallery", $("#section-gallery")],
    ["dashboard", $("#section-dashboard")],
    ["queue", $("#section-queue")],
    ["settings", $("#section-settings")],
  ];

  function updateScrollChrome() {
    const y = window.scrollY;
    header.classList.toggle("scrolled", y > 40);
    const maxScroll = Math.max(1, document.documentElement.scrollHeight - window.innerHeight);
    const ratio = Math.min(1, Math.max(0, y / maxScroll));
    railThumb.style.transform = `translateY(${ratio * 525}%)`;

    let activeKey = "hero";
    const probe = y + window.innerHeight * 0.34;
    for (const [key, el] of sectionMap) {
      if (el && el.offsetTop <= probe) activeKey = key;
    }
    $$("[data-jump]").forEach((btn) => {
      if (btn.classList.contains("top-nav-item")) {
        if (btn.dataset.jump === activeKey) btn.setAttribute("aria-current", "page");
        else btn.removeAttribute("aria-current");
      }
    });
  }
  window.addEventListener("scroll", updateScrollChrome, { passive: true });
  updateScrollChrome();

  $$("[data-jump]").forEach((btn) => {
    btn.addEventListener("click", () => {
      const target = btn.dataset.jump === "hero" ? $("#hero") : $(`#section-${btn.dataset.jump}`);
      target?.scrollIntoView({ behavior: "smooth", block: "start" });
    });
  });

  // ---------- Gallery Tabs (accessible + hidden="until-found") ----------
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
      let idx = i;
      if (e.key === "ArrowRight") idx = (i + 1) % galleryTabs.length;
      else if (e.key === "ArrowLeft") idx = (i - 1 + galleryTabs.length) % galleryTabs.length;
      else return;
      e.preventDefault();
      selectGalleryTab(galleryTabs[idx].dataset.galleryTab, true);
    });
    $(`#panel-${tab.dataset.galleryTab}`).addEventListener("beforematch", () => selectGalleryTab(tab.dataset.galleryTab));
  });

  $$("[data-source-filter]").forEach((c) => c.addEventListener("click", () => {
    sourceFilter = c.dataset.sourceFilter;
    $$("[data-source-filter]").forEach((x) => x.setAttribute("aria-pressed", String(x === c)));
    renderGallery();
  }));

  // ---------- Uploads & Dropzone ----------
  async function uploadFiles(fileList) {
    if (!fileList?.length) return;
    const fd = new FormData();
    for (const f of fileList) fd.append("files", f);
    toast(`Uploading ${fileList.length} file(s)...`);
    try {
      const res = await api("/api/files/upload", { method: "POST", body: fd });
      const dupes = res.results.filter((r) => r.duplicate).length;
      toast(`Added ${res.results.length - dupes} file(s)${dupes ? `, skipped ${dupes} SHA-256 duplicate(s)` : ""}.`);
      await refreshState();
      $("#section-gallery").scrollIntoView({ behavior: "smooth" });
    } catch (err) { toast(`Upload error: ${err.message}`); }
  }

  $("#globalUploadBtn").addEventListener("click", () => $("#globalFileInput").click());
  $("#galleryUploadBtn").addEventListener("click", () => $("#globalFileInput").click());
  $("#globalFileInput").addEventListener("change", (e) => {
    uploadFiles(e.target.files);
    e.target.value = "";
  });

  const dz = $("#dropzone");
  dz.addEventListener("click", () => $("#globalFileInput").click());
  dz.addEventListener("keydown", (e) => { if (e.key === "Enter" || e.key === " ") { e.preventDefault(); $("#globalFileInput").click(); } });
  ["dragenter", "dragover"].forEach((ev) => dz.addEventListener(ev, (e) => { e.preventDefault(); dz.classList.add("dragover"); }));
  ["dragleave", "drop"].forEach((ev) => dz.addEventListener(ev, (e) => { e.preventDefault(); dz.classList.remove("dragover"); }));
  dz.addEventListener("drop", (e) => uploadFiles(e.dataTransfer?.files));

  $("#scanWatchBtn").addEventListener("click", async () => {
    try {
      const res = await api("/api/files/scan-folders", { method: "POST" });
      toast(`Scanned ${res.scanned}: added ${res.added}, duplicates skipped ${res.duplicates}${res.errors?.length ? ` (${res.errors.length} warnings)` : ""}.`);
      await refreshState();
    } catch (err) { toast(err.message); }
  });

  $("#syncQuotasBtn").addEventListener("click", async () => {
    toast("Syncing real Google Drive quotas...");
    try {
      const res = await api("/api/accounts/sync-quotas", { method: "POST" });
      toast(`Synced ${res.results.length} Google Drive account(s).`);
      await refreshState();
    } catch (err) { toast(err.message); }
  });

  $("#navAccountsBtn").addEventListener("click", openAccountsDialog);
  $("#heroConnectBtn").addEventListener("click", openAccountsDialog);
  $("#openAccountsBtn").addEventListener("click", openAccountsDialog);

  function accountById(id) {
    return appState.accounts.find((a) => a.id === id) || null;
  }
  function sourceBadge(f) {
    if (f.status !== "UPLOADED") return { cls: "local", text: f.status };
    const acc = accountById(f.targetAccountId);
    if (f.primaryProvider === "TELEGRAM" || acc?.backendType === "TELEGRAM") return { cls: "telegram", text: "Telegram" };
    return { cls: "gdrive", text: acc ? acc.displayName.replace("Google Drive ", "Drive ") : "Drive Pool" };
  }

  async function refreshState() {
    appState = await api("/api/state");
    renderAll();
  }

  function connectEvents() {
    const es = new EventSource("/api/events");
    es.addEventListener("queue", () => refreshState().catch(() => {}));
  }

  // ---------- Strip ----------
  function renderStrip() {
    const p = appState.drivePoolSummary || { accountCount: 0, freeBytes: 0, utilizationRatio: 0 };
    const uploaded = appState.files.filter((f) => f.status === "UPLOADED");
    const totalStored = appState.accounts.reduce((s, acc) => {
      const fileSum = uploaded.filter((f) => f.targetAccountId === acc.id).reduce((x, f) => x + f.sizeBytes, 0);
      return s + Math.max(acc.appUsedBytes || 0, fileSum);
    }, 0);
    $("#stripStrategy").textContent = appState.settings.routingStrategy || "SMART_TIERED";
    $("#stripPool").textContent = p.accountCount ? `${p.accountCount} linked • ${formatBytes(p.freeBytes)} free` : "0 accounts linked";
    $("#stripTotal").textContent = formatBytes(totalStored);

    const activeQ = appState.files.filter((f) => f.status !== "UPLOADED").length;
    const badge = $("#navQueueCount");
    badge.textContent = String(activeQ);
    badge.hidden = activeQ === 0;
  }

  // ---------- Gallery ----------
  function renderGallery() {
    const visual = appState.files.filter((f) => f.category === "IMAGE" || f.category === "VIDEO");
    const audio = appState.files.filter((f) => f.category === "AUDIO");
    const docs = appState.files.filter((f) => f.category === "DOCUMENT");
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
          <h3>${appState.accounts.length ? "Your vault is ready" : "Begin by linking your cloud storage"}</h3>
          <p>${appState.accounts.length
            ? "Drop photos, videos, RAW (.dng), audio, or documents above to watch live routing across Google Drive Pool & Telegram MTProto."
            : "Connect one or more Google Drive accounts (drive.file scope) and your Telegram account (MTProto), then drop real files to test uploads, streaming, and encryption."}</p>
          <div class="row-actions">
            <button type="button" class="btn btn-primary" id="emptyAccBtn">Connect Accounts</button>
            <button type="button" class="btn btn-outline" id="emptyUploadBtn">Choose Files</button>
          </div>
        </div>
      `;
      $("#emptyAccBtn").addEventListener("click", openAccountsDialog);
      $("#emptyUploadBtn").addEventListener("click", () => $("#globalFileInput").click());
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
                  ${item.encryptionMetadata ? `<span class="lock-pill" title="AES-256-GCM encrypted">🔒</span>` : ""}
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
          <small style="color:var(--ink-muted)">${formatBytes(t.sizeBytes)} ${t.encryptionMetadata ? "• 🔒 AES-256-GCM" : ""} • <a href="/api/files/${t.id}/download">Download</a></small>
        </div>
      `;
    }).join("") : `<div class="card empty-state"><p>No audio files stored yet.</p></div>`;

    $("#docsListContainer").innerHTML = docs.length ? docs.map((d) => {
      const b = sourceBadge(d);
      return `
        <div class="list-card">
          <div class="list-card-meta">
            <strong>${esc(d.fileName)}</strong>
            <small>${esc(d.mimeType)} • ${formatBytes(d.sizeBytes)} ${d.encryptionMetadata ? "• 🔒 Encrypted" : ""}</small>
          </div>
          <span class="src-pill ${b.cls}">${esc(b.text)}</span>
          <a class="btn btn-outline btn-sm" href="/api/files/${d.id}/download">Download</a>
          <button type="button" class="btn btn-outline btn-sm" data-open-id="${d.id}">Details</button>
        </div>
      `;
    }).join("") : `<div class="card empty-state"><p>No documents stored yet.</p></div>`;

    $$("[data-open-id]").forEach((el) => el.addEventListener("click", () => openViewer(Number(el.dataset.openId))));
  }

  function openViewer(id) {
    const f = appState.files.find((x) => x.id === id);
    if (!f) return;
    const acc = accountById(f.targetAccountId);
    const b = sourceBadge(f);
    $("#viewerTitle").textContent = f.fileName;
    $("#viewerBody").innerHTML = `
      ${f.category === "IMAGE" ? `<div class="viewer-media"><img src="/api/files/${f.id}/stream" alt="${esc(f.fileName)}"></div>` : ""}
      ${f.category === "VIDEO" ? `<div class="viewer-media"><video controls preload="metadata" src="/api/files/${f.id}/stream"></video></div>` : ""}
      ${f.category === "AUDIO" ? `<audio controls src="/api/files/${f.id}/stream" style="width:100%"></audio>` : ""}
      <div class="row-actions">
        <span class="src-pill ${b.cls}">${esc(b.text)}</span>
        <span class="status-badge ${f.status.toLowerCase()}">${esc(f.status)}</span>
        ${f.encryptionMetadata ? `<span class="status-badge rate_limited">🔒 AES-256-GCM Chunked</span>` : ""}
      </div>
      <dl class="meta-table">
        <dt>Size</dt><dd>${formatBytes(f.sizeBytes)}${f.remoteSizeBytes != null ? ` (Remote: ${formatBytes(f.remoteSizeBytes)})` : ""}</dd>
        <dt>Account</dt><dd>${esc(acc ? `${acc.displayName} (${acc.accountIdentifier})` : "Pending")}</dd>
        <dt>Remote ID</dt><dd class="mono">${esc(f.remoteId || "—")}</dd>
        <dt>SHA-256</dt><dd class="mono">${esc(f.sha256)}</dd>
      </dl>
      <div class="row-actions">
        <a class="btn btn-primary btn-sm" href="/api/files/${f.id}/download">Download${f.encryptionMetadata ? " (Decrypt)" : ""}</a>
        <button type="button" class="btn btn-danger btn-sm" id="delLocalOnlyBtn">Remove Index</button>
        ${f.remoteId ? `<button type="button" class="btn btn-danger btn-sm" id="delRemoteBtn">Delete Remote + Local</button>` : ""}
      </div>
    `;
    $("#delLocalOnlyBtn").addEventListener("click", async () => {
      await api(`/api/files/${f.id}`, { method: "DELETE" });
      $("#viewerDialog").close();
      toast("Removed from local index.");
      await refreshState();
    });
    $("#delRemoteBtn")?.addEventListener("click", async () => {
      await api(`/api/files/${f.id}?remote=true`, { method: "DELETE" });
      $("#viewerDialog").close();
      toast("Deleted remote object and local index.");
      await refreshState();
    });
    $("#viewerDialog").showModal();
  }

  // ---------- Dashboard ----------
  function renderDashboard() {
    const uploaded = appState.files.filter((f) => f.status === "UPLOADED");
    const queued = appState.files.filter((f) => f.status === "PENDING" || f.status === "UPLOADING").length;
    const failed = appState.files.filter((f) => f.status === "FAILED").length;
    const reclaimable = uploaded.filter((f) => !f.localDeleted && f.localManaged);
    const reclaimBytes = reclaimable.reduce((s, f) => s + f.sizeBytes, 0);

    const perAcc = appState.accounts.map((acc) => ({
      acc,
      bytes: Math.max(acc.appUsedBytes || 0, uploaded.filter((f) => f.targetAccountId === acc.id).reduce((s, f) => s + f.sizeBytes, 0)),
    }));
    const totalStored = perAcc.reduce((s, x) => s + x.bytes, 0);
    const pool = appState.drivePoolSummary;
    const poolPct = pool.accountCount ? Math.round(pool.utilizationRatio * 100) : 0;
    const redirectUri = `${location.origin}/api/auth/google/callback`;

    $("#dashboardContainer").innerHTML = `
      <div class="grid-2">
        <div class="card card-hero">
          <div class="status-label">TOTAL STORED VIA CLOUDVAULT</div>
          <div class="kpi-num">${formatBytes(totalStored)}</div>
          <div class="kpi-meta"><span>Uploaded: ${uploaded.length}</span><span>Queued: ${queued}</span><span>Failed: ${failed}</span></div>
          <div class="row-actions">
            <button type="button" class="btn btn-primary btn-sm" id="freeSpaceBtn" ${reclaimable.length ? "" : "disabled"}>Free Up Space (${formatBytes(reclaimBytes)})</button>
          </div>
        </div>
        <div class="card card-pool">
          <div style="display:flex;justify-content:space-between;align-items:baseline">
            <span class="status-label">GOOGLE DRIVE POOL (${pool.accountCount})</span>
            <span style="font-size:0.86rem;color:var(--amber);font-weight:600">${poolPct}% used</span>
          </div>
          <div class="kpi-num">${pool.accountCount ? formatBytes(pool.freeBytes) : "—"}</div>
          <div class="kpi-meta"><span>${pool.accountCount ? `Free of ${formatBytes(pool.effectiveCapBytes)} capped capacity` : "Link Google Drive accounts to pool free space"}</span></div>
          <div class="progress-bar"><div class="progress-fill ${poolPct >= appState.settings.driveOverflowPercent ? "danger" : "warn"}" style="width:${poolPct}%"></div></div>
        </div>
      </div>

      ${perAcc.length ? `
        <div class="card">
          <h3>Per-Account Distribution</h3>
          <div class="breakdown-bar">
            ${perAcc.map((it, i) => `<div class="breakdown-seg" style="width:${totalStored ? ((it.bytes / totalStored) * 100).toFixed(2) : 0}%;background:${CHART_COLORS[i % CHART_COLORS.length]}"></div>`).join("")}
          </div>
          <div class="legend-row">
            ${perAcc.map((it, i) => `<span class="legend-item"><span class="legend-dot" style="background:${CHART_COLORS[i % CHART_COLORS.length]}"></span>${esc(it.acc.displayName)}: ${formatBytes(it.bytes)}</span>`).join("")}
          </div>
        </div>
      ` : ""}

      <div class="grid-3">
        ${appState.accounts.map((acc) => {
          const isUnlim = acc.backendType === "TELEGRAM" || acc.totalBytes >= UNLIMITED;
          const cap = acc.capBytes ?? acc.totalBytes;
          const pct = isUnlim ? 0 : Math.min(100, Math.round((acc.usedBytes / Math.max(1, cap)) * 100));
          return `
            <div class="card">
              <div style="display:flex;justify-content:space-between;align-items:center;gap:8px;margin-bottom:6px">
                <strong>${esc(acc.displayName)}</strong>
                <span class="status-badge ${acc.status.toLowerCase()}">${esc(acc.status)}</span>
              </div>
              <small style="display:block;color:var(--ink-subtle);margin-bottom:10px">Priority #${acc.priority + 1} • ${esc(acc.accountIdentifier)}</small>
              <div style="font-size:0.86rem;margin-bottom:8px">App stored: <strong>${formatBytes(acc.appUsedBytes)}</strong></div>
              ${isUnlim
                ? `<small style="color:var(--mist);font-weight:600">Unlimited MTProto vault • Ch: ${esc(acc.channelId || "unselected")}</small>`
                : `<small style="display:block;color:var(--ink-muted);margin-bottom:6px">Real Drive: ${formatBytes(acc.usedBytes)} / ${formatBytes(acc.totalBytes)}</small>
                   <div class="progress-bar"><div class="progress-fill ${pct >= 90 ? "danger" : pct >= 75 ? "warn" : ""}" style="width:${pct}%"></div></div>`}
            </div>
          `;
        }).join("")}
      </div>

      <div class="grid-2">
        <div class="card guide-card">
          <h3>Connect Google Drive (OAuth)</h3>
          <ol>
            <li>In Google Cloud Console → <strong>Google Auth platform → Clients</strong>, open your <strong>Web application</strong> client.</li>
            <li>Add this Authorized redirect URI:
              <div class="copy-box" style="margin:6px 0"><code>${esc(redirectUri)}</code><button type="button" class="btn btn-outline btn-sm" id="copyRedirectBtn">Copy</button></div>
            </li>
            <li>Save Client ID &amp; Secret under <strong>Routing &amp; Security</strong>, then link accounts via <strong>Connected Accounts</strong>.</li>
          </ol>
        </div>
        <div class="card guide-card">
          <h3>Connect Telegram Vault (MTProto)</h3>
          <ol>
            <li>Visit <strong>my.telegram.org</strong> → <em>API development tools</em> and copy your <strong>API ID</strong> &amp; <strong>API Hash</strong>.</li>
            <li>Click <strong>Connected Accounts → + Connect Telegram</strong>.</li>
            <li>Enter API ID, API Hash, phone, OTP, and optional 2FA password, then create or pick your private channel.</li>
          </ol>
        </div>
      </div>
    `;

    $("#copyRedirectBtn")?.addEventListener("click", () => navigator.clipboard?.writeText(redirectUri).then(() => toast("Copied Redirect URI!")));
    $("#freeSpaceBtn")?.addEventListener("click", openSafeDeleteDialog);
  }

  // ---------- Queue ----------
  function renderQueue() {
    const s = appState.settings;
    const pending = appState.files.filter((f) => f.status === "PENDING").length;
    const uploading = appState.files.filter((f) => f.status === "UPLOADING").length;
    const uploaded = appState.files.filter((f) => f.status === "UPLOADED").length;
    const failed = appState.files.filter((f) => f.status === "FAILED").length;
    const snapTime = s.lastSnapshotAtMillis ? new Date(s.lastSnapshotAtMillis).toLocaleString() : "Never";

    $("#queueContainer").innerHTML = `
      <div class="card card-hero">
        <div class="kpi-meta" style="color:var(--ink);font-weight:500">
          <span>Pending: ${pending}</span><span>Uploading: ${uploading}</span><span>Synced: ${uploaded}</span><span>Failed: ${failed}</span>
          <span>•</span><span>${s.pauseAllUploads ? "PAUSED" : "ACTIVE"}</span><span>•</span><span>${s.maxConcurrentUploads} parallel</span><span>•</span><span>Snapshot: ${esc(snapTime)}</span>
        </div>
        <div class="row-actions">
          <button type="button" class="btn btn-primary btn-sm" id="qRunBtn">Upload Now</button>
          <button type="button" class="btn btn-outline btn-sm" id="qPauseBtn">${s.pauseAllUploads ? "Resume" : "Pause All"}</button>
          <button type="button" class="btn btn-outline btn-sm" id="qSnapCloudBtn">Backup Index to Cloud</button>
          <a class="btn btn-outline btn-sm" href="/api/snapshots/export">Download .enc.json</a>
          ${failed ? `<button type="button" class="btn btn-danger btn-sm" id="qRetryAllBtn">Retry Failed (${failed})</button>` : ""}
        </div>
      </div>
      ${appState.files.map((f) => {
        const pct = f.status === "UPLOADED" ? 100 : f.sizeBytes ? Math.round(((f.bytesUploaded || 0) / f.sizeBytes) * 100) : 0;
        return `
          <div class="list-card" style="flex-direction:column;align-items:stretch;gap:8px">
            <div style="display:flex;justify-content:space-between;align-items:center;gap:10px">
              <strong>${esc(f.fileName)}</strong>
              <span class="status-badge ${f.status.toLowerCase()}">${esc(f.status)}</span>
            </div>
            <small style="color:var(--ink-muted)">${formatBytes(f.sizeBytes)} • ${esc(f.bucketName || "Uploads")} • ${f.status === "UPLOADED" ? `Stored on ${esc(accountById(f.targetAccountId)?.displayName || f.primaryProvider)}` : `${pct}%`}</small>
            ${f.status !== "UPLOADED" ? `<div class="progress-bar"><div class="progress-fill ${f.status === "FAILED" ? "danger" : ""}" style="width:${pct}%"></div></div>` : ""}
            ${f.status === "FAILED" ? `
              <div style="display:flex;justify-content:space-between;align-items:center;font-size:0.78rem;color:var(--danger)">
                <span>Retry #${f.retryCount || 1} • ${esc(f.lastError || "Error")}</span>
                <button type="button" class="btn btn-outline btn-sm" data-retry-id="${f.id}">Retry Now</button>
              </div>
            ` : ""}
          </div>
        `;
      }).join("") || `<div class="card empty-state"><p>Queue is clear. Drop files into Gallery or configure Watch Folders below.</p></div>`}
    `;

    $("#qRunBtn").addEventListener("click", async () => { await api("/api/queue/run", { method: "POST", body: JSON.stringify({ ignoreBackoff: true }) }); await refreshState(); });
    $("#qPauseBtn").addEventListener("click", async () => { await api("/api/settings", { method: "PATCH", body: JSON.stringify({ pauseAllUploads: !s.pauseAllUploads }) }); await refreshState(); });
    $("#qSnapCloudBtn").addEventListener("click", async () => {
      try {
        const res = await api("/api/snapshots/upload-cloud", { method: "POST" });
        toast(`Uploaded encrypted DB snapshot to ${res.account}`);
        await refreshState();
      } catch (err) { toast(err.message); }
    });
    $("#qRetryAllBtn")?.addEventListener("click", async () => { await api("/api/queue/retry-all", { method: "POST" }); await refreshState(); });
    $$("[data-retry-id]").forEach((b) => b.addEventListener("click", async () => { await api(`/api/queue/retry/${b.dataset.retryId}`, { method: "POST" }); await refreshState(); }));
  }

  // ---------- Settings ----------
  function renderSettings() {
    const s = appState.settings;
    const redirectUri = `${location.origin}/api/auth/google/callback`;
    $("#settingsContainer").innerHTML = `
      <div class="card">
        <h3>Google OAuth &amp; Telegram BYO Credentials</h3>
        <div class="field"><label>Google Web OAuth Redirect URI</label>
          <div class="copy-box"><code>${esc(redirectUri)}</code><button type="button" class="btn btn-outline btn-sm" id="setCopyUri">Copy</button></div>
        </div>
        <div class="grid-2">
          <div class="field"><label for="setGCid">Google Web Client ID</label><input id="setGCid" value="${esc(s.googleClientId || "")}" placeholder="...apps.googleusercontent.com"></div>
          <div class="field"><label for="setGSec">Google Client Secret ${s.googleClientSecretConfigured ? "(saved ✓)" : ""}</label><input id="setGSec" type="password" placeholder="${s.googleClientSecretConfigured ? "Leave blank to keep existing" : "GOCSPX-..."}"></div>
        </div>
        <div class="grid-2">
          <div class="field"><label for="setTgId">Telegram API ID</label><input id="setTgId" type="number" value="${s.telegramApiId || ""}" placeholder="12345678"></div>
          <div class="field"><label for="setTgHash">Telegram API Hash ${s.telegramApiHashConfigured ? "(saved ✓)" : ""}</label><input id="setTgHash" type="password" placeholder="${s.telegramApiHashConfigured ? "Leave blank to keep existing" : "32-char hash"}"></div>
        </div>
        <div class="row-actions" style="margin-top:14px">
          <button type="button" class="btn btn-primary btn-sm" id="saveCredsBtn">Save Credentials</button>
          <button type="button" class="btn btn-outline btn-sm" id="setOpenAccountsBtn">Connect Accounts</button>
        </div>
      </div>

      <div class="grid-2">
        <div class="card">
          <h3>Smart Tiered Routing Policy</h3>
          <div class="field">
            <label for="setStrategy">Strategy</label>
            <select id="setStrategy">
              <option value="SMART_TIERED" ${s.routingStrategy === "SMART_TIERED" ? "selected" : ""}>SMART_TIERED</option>
              <option value="MOST_FREE_SPACE" ${s.routingStrategy === "MOST_FREE_SPACE" ? "selected" : ""}>MOST_FREE_SPACE</option>
              <option value="PRIORITY" ${s.routingStrategy === "PRIORITY" ? "selected" : ""}>PRIORITY</option>
            </select>
          </div>
          <div class="field"><label for="setThreshold">Tiered Threshold (MB): <strong id="tVal">${s.tieredThresholdMb}</strong></label><input type="range" id="setThreshold" min="1" max="500" value="${s.tieredThresholdMb}"></div>
          <div class="field"><label for="setOverflow">Drive Pool Overflow (%): <strong id="oVal">${s.driveOverflowPercent}%</strong></label><input type="range" id="setOverflow" min="50" max="98" value="${s.driveOverflowPercent}"></div>
          <div class="grid-2">
            <div class="field"><label for="simName">Test file name</label><input id="simName" value="video_4k.mp4"></div>
            <div class="field"><label for="simSize">Size (MB)</label><input id="simSize" type="number" value="80" min="1"></div>
          </div>
          <div class="router-result" id="simOut"></div>
        </div>

        <div class="card">
          <h3>Encryption, Rules &amp; Watch Folders</h3>
          <div class="setting-row"><label for="swEnc"><strong>AES-256-GCM Encryption</strong><small>1 MiB chunks matching CloudVault Android</small></label><input id="swEnc" type="checkbox" switch ${s.encryptionEnabled ? "checked" : ""}></div>
          <div class="setting-row"><label for="swStrict"><strong>Strict Safe Delete</strong><small>Download, decrypt, and verify SHA-256</small></label><input id="swStrict" type="checkbox" switch ${s.strictDeleteVerification ? "checked" : ""}></div>
          <div class="setting-row"><label for="swSnap"><strong>Auto DB Snapshot</strong><small>Backup encrypted index after batches</small></label><input id="swSnap" type="checkbox" switch ${s.autoSnapshotEnabled ? "checked" : ""}></div>
          <div class="field"><label for="setConc">Max Parallel Uploads: <strong id="cVal">${s.maxConcurrentUploads}</strong></label><input type="range" id="setConc" min="1" max="4" value="${s.maxConcurrentUploads}"></div>
          <div class="field"><label for="setPass">Recovery Passphrase (PBKDF2 120k iter)</label>
            <div class="row-actions"><input id="setPass" type="password" placeholder="Min 6 chars" style="flex:1"><button type="button" class="btn btn-outline btn-sm" id="setPassBtn">Apply</button></div>
          </div>
          <div class="field"><label for="setWatchFolders">Watch Folders (one per line, e.g. <code>~/Pictures</code>)</label>
            <textarea id="setWatchFolders" rows="2">${esc((s.watchFolders || []).join("\n"))}</textarea>
            <div class="row-actions" style="margin-top:6px"><button type="button" class="btn btn-outline btn-sm" id="saveFoldersBtn">Save &amp; Scan</button></div>
          </div>
        </div>
      </div>
    `;

    $("#setCopyUri").addEventListener("click", () => navigator.clipboard?.writeText(redirectUri).then(() => toast("Copied Redirect URI!")));
    $("#setOpenAccountsBtn").addEventListener("click", openAccountsDialog);
    $("#saveCredsBtn").addEventListener("click", async () => {
      await api("/api/settings", {
        method: "PATCH",
        body: JSON.stringify({
          googleClientId: $("#setGCid").value.trim(),
          googleClientSecret: $("#setGSec").value.trim() || undefined,
          telegramApiId: Number($("#setTgId").value) || 0,
          telegramApiHash: $("#setTgHash").value.trim() || undefined,
        }),
      });
      toast("Credentials saved & encrypted locally.");
      await refreshState();
    });

    const patchSetting = async (patch) => { await api("/api/settings", { method: "PATCH", body: JSON.stringify(patch) }); await refreshState(); };
    $("#setStrategy").addEventListener("change", (e) => patchSetting({ routingStrategy: e.target.value }));
    $("#setThreshold").addEventListener("input", (e) => { $("#tVal").textContent = e.target.value; });
    $("#setThreshold").addEventListener("change", (e) => patchSetting({ tieredThresholdMb: Number(e.target.value) }));
    $("#setOverflow").addEventListener("input", (e) => { $("#oVal").textContent = `${e.target.value}%`; });
    $("#setOverflow").addEventListener("change", (e) => patchSetting({ driveOverflowPercent: Number(e.target.value) }));
    $("#setConc").addEventListener("input", (e) => { $("#cVal").textContent = e.target.value; });
    $("#setConc").addEventListener("change", (e) => patchSetting({ maxConcurrentUploads: Number(e.target.value) }));
    $("#swEnc").addEventListener("change", (e) => patchSetting({ encryptionEnabled: e.target.checked }));
    $("#swStrict").addEventListener("change", (e) => patchSetting({ strictDeleteVerification: e.target.checked }));
    $("#swSnap").addEventListener("change", (e) => patchSetting({ autoSnapshotEnabled: e.target.checked }));
    $("#setPassBtn").addEventListener("click", async () => {
      try {
        await api("/api/settings/passphrase", { method: "POST", body: JSON.stringify({ passphrase: $("#setPass").value }) });
        $("#setPass").value = "";
        toast("AES-256-GCM key derived from passphrase.");
      } catch (err) { toast(err.message); }
    });
    $("#saveFoldersBtn").addEventListener("click", async () => {
      const list = $("#setWatchFolders").value.split("\n").map((x) => x.trim()).filter(Boolean);
      await api("/api/settings", { method: "PATCH", body: JSON.stringify({ watchFolders: list }) });
      const res = await api("/api/files/scan-folders", { method: "POST" });
      toast(`Scan complete: ${res.added} added, ${res.duplicates} duplicates skipped.`);
      await refreshState();
    });

    const runSim = async () => {
      try {
        const res = await api("/api/router/simulate", {
          method: "POST",
          body: JSON.stringify({ fileName: $("#simName").value, sizeBytes: Number($("#simSize").value || 1) * MB }),
        });
        $("#simOut").innerHTML = res.decision
          ? `<strong>${esc(res.decision.account.displayName)}</strong> (${esc(res.decision.primaryProvider)})<br>${esc(res.decision.reason)}`
          : "No healthy Google Drive or Telegram account connected yet.";
      } catch (_) {}
    };
    runSim();
    $("#simName").addEventListener("input", runSim);
    $("#simSize").addEventListener("input", runSim);
  }

  // ---------- Accounts / Telegram / BYO Drive / Safe Delete Modals ----------
  function openAccountsDialog() {
    renderAccountsBody();
    $("#accountsDialog").showModal();
  }

  function renderAccountsBody() {
    const p = appState.drivePoolSummary;
    $("#accountsBody").innerHTML = `
      ${p.accountCount ? `<div class="card card-pool"><strong>Drive Pool (${p.accountCount})</strong> — Free: ${formatBytes(p.freeBytes)} • Used: ${formatBytes(p.usedBytes)} / ${formatBytes(p.effectiveCapBytes)}</div>` : ""}
      <div class="row-actions">
        <a class="btn btn-primary btn-sm" href="/api/auth/google/start">+ Connect Google Drive (OAuth)</a>
        <button type="button" class="btn btn-outline btn-sm" id="accByoDriveBtn">+ BYO Refresh Token</button>
        <button type="button" class="btn btn-outline btn-sm" id="accTgBtn">+ Connect Telegram</button>
      </div>
      <div class="list-stack">
        ${appState.accounts.map((acc, i) => `
          <div class="card" style="padding:14px">
            <div style="display:flex;justify-content:space-between;align-items:center">
              <div>
                <strong>#${i + 1} ${esc(acc.displayName)}</strong>
                <small style="display:block;color:var(--ink-muted)">${esc(acc.backendType)} • ${esc(acc.accountIdentifier)}${acc.channelId ? ` • ch:${esc(acc.channelId)}` : ""}</small>
              </div>
              <span class="status-badge ${acc.status.toLowerCase()}">${esc(acc.status)}</span>
            </div>
            <div style="font-size:0.78rem;color:var(--ink-muted);margin:6px 0">Used: ${formatBytes(acc.usedBytes)} • App: ${formatBytes(acc.appUsedBytes)} • Cap: ${acc.capBytes ? formatBytes(acc.capBytes) : "Unlimited"}</div>
            <div class="row-actions">
              ${acc.backendType === "TELEGRAM" ? `<button type="button" class="btn btn-accent btn-sm" data-tg-channels="${acc.id}">Pick/Create Channel</button>` : ""}
              <button type="button" class="btn btn-outline btn-sm" data-toggle-acc="${acc.id}">${acc.isEnabled ? "Disable" : "Enable"}</button>
              <button type="button" class="btn btn-outline btn-sm" data-up-acc="${acc.id}" ${i === 0 ? "disabled" : ""}>↑</button>
              <button type="button" class="btn btn-outline btn-sm" data-down-acc="${acc.id}" ${i === appState.accounts.length - 1 ? "disabled" : ""}>↓</button>
              <button type="button" class="btn btn-danger btn-sm" data-del-acc="${acc.id}">Remove</button>
            </div>
          </div>
        `).join("") || `<p style="color:var(--ink-muted);font-size:0.88rem">No accounts connected yet. Save Google OAuth credentials under Routing &amp; Security or link Telegram directly above.</p>`}
      </div>
    `;
    $("#accByoDriveBtn").addEventListener("click", () => { $("#accountsDialog").close(); openByoDriveDialog(); });
    $("#accTgBtn").addEventListener("click", () => { $("#accountsDialog").close(); openTelegramAuthDialog(); });
    $$("[data-toggle-acc]").forEach((b) => b.addEventListener("click", async () => {
      const acc = accountById(Number(b.dataset.toggleAcc));
      await api(`/api/accounts/${acc.id}`, { method: "PATCH", body: JSON.stringify({ isEnabled: !acc.isEnabled }) });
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

  function openByoDriveDialog() {
    $("#byoDriveBody").innerHTML = `
      <p style="margin:0;color:var(--ink-muted);font-size:0.86rem">Verifies refresh token live against Google OAuth &amp; Drive <code>about.get</code> before sealing in SQLite.</p>
      <div class="field"><label for="byoEmail">Google Email (optional)</label><input id="byoEmail" placeholder="you@gmail.com"></div>
      <div class="field"><label for="byoCid">OAuth Client ID (blank = use saved)</label><input id="byoCid"></div>
      <div class="field"><label for="byoSec">OAuth Client Secret (blank = use saved)</label><input id="byoSec" type="password"></div>
      <div class="field"><label for="byoRt">Refresh Token</label><input id="byoRt" type="password" placeholder="1//0g..."></div>
      <div class="field"><label for="byoCap">App Cap (GB)</label><input id="byoCap" type="number" value="14"></div>
      <button type="button" class="btn btn-primary" id="byoSubmitBtn">Verify &amp; Link Account</button>
    `;
    $("#byoSubmitBtn").addEventListener("click", async () => {
      try {
        await api("/api/accounts/gdrive-token", {
          method: "POST",
          body: JSON.stringify({
            email: $("#byoEmail").value, clientId: $("#byoCid").value, clientSecret: $("#byoSec").value,
            refreshToken: $("#byoRt").value, capGb: Number($("#byoCap").value) || 14,
          }),
        });
        $("#byoDriveDialog").close();
        toast("Google Drive account verified & linked!");
        await refreshState();
      } catch (err) { toast(err.message); }
    });
    $("#byoDriveDialog").showModal();
  }

  function openTelegramAuthDialog() {
    tgAuthToken = null;
    tgNeedsPassword = false;
    $("#telegramTitle").textContent = "Connect Telegram Vault (MTProto)";
    $("#telegramBody").innerHTML = `
      <div class="field"><label for="tgApiId">API ID (from my.telegram.org)</label><input id="tgApiId" type="number" value="${appState.settings.telegramApiId || ""}"></div>
      <div class="field"><label for="tgApiHash">API Hash ${appState.settings.telegramApiHashConfigured ? "(saved — blank keeps it)" : ""}</label><input id="tgApiHash" type="password"></div>
      <div class="field"><label for="tgPhone">Phone Number (with country code)</label><input id="tgPhone" placeholder="+919876543210"></div>
      <button type="button" class="btn btn-primary" id="tgSendCodeBtn">Send Login Code</button>
      <div id="tgOtpWrap" hidden style="display:flex;flex-direction:column;gap:8px;margin-top:8px">
        <div class="field"><label for="tgOtp">Telegram OTP Code</label><input id="tgOtp" placeholder="12345"></div>
        <div class="field" id="tg2faWrap" hidden><label for="tg2fa">2FA Password</label><input id="tg2fa" type="password"></div>
        <button type="button" class="btn btn-primary" id="tgVerifyBtn">Sign In</button>
      </div>
    `;
    $("#tgSendCodeBtn").addEventListener("click", async () => {
      try {
        const res = await api("/api/auth/telegram/send-code", {
          method: "POST",
          body: JSON.stringify({ apiId: Number($("#tgApiId").value) || undefined, apiHash: $("#tgApiHash").value || undefined, phoneNumber: $("#tgPhone").value }),
        });
        tgAuthToken = res.authToken;
        $("#tgOtpWrap").hidden = false;
        toast(res.isCodeViaApp ? "Code sent to your Telegram app!" : "Code sent via SMS!");
      } catch (err) { toast(err.message); }
    });
    $("#tgVerifyBtn").addEventListener("click", async () => {
      try {
        const res = await api("/api/auth/telegram/verify", {
          method: "POST",
          body: JSON.stringify({ authToken: tgAuthToken, code: $("#tgOtp").value, password: tgNeedsPassword ? $("#tg2fa").value : undefined }),
        });
        if (res.needsPassword) {
          tgNeedsPassword = true;
          $("#tg2faWrap").hidden = false;
          toast("2FA enabled — enter your cloud password.");
          return;
        }
        toast(`Connected ${res.account.displayName}! Pick or create a private vault channel.`);
        await refreshState();
        openTelegramChannelsDialog(res.account.id);
      } catch (err) { toast(err.message); }
    });
    $("#telegramDialog").showModal();
  }

  async function openTelegramChannelsDialog(accountId) {
    $("#telegramTitle").textContent = "Select or Create Vault Channel";
    $("#telegramBody").innerHTML = `<p style="color:var(--ink-muted)">Loading Telegram channels...</p>`;
    if (!$("#telegramDialog").open) $("#telegramDialog").showModal();
    try {
      const { channels } = await api(`/api/accounts/${accountId}/telegram/channels`);
      $("#telegramBody").innerHTML = `
        <div class="row-actions">
          <input id="newChName" value="CloudVault Private Vault" style="flex:1;padding:8px 10px;border-radius:6px;border:1px solid var(--line-strong);background:var(--bg);color:var(--ink)">
          <button type="button" class="btn btn-primary btn-sm" id="createChBtn">+ Create Private Channel</button>
        </div>
        <div class="list-stack">
          ${channels.map((ch) => `
            <div class="list-card">
              <div class="list-card-meta"><strong>${esc(ch.title)}</strong><small>ID: ${esc(ch.channelId)} • ${ch.isBroadcast ? "Channel" : "Supergroup"}</small></div>
              <button type="button" class="btn btn-outline btn-sm" data-pick-ch="${esc(ch.channelId)}" data-pick-hash="${esc(ch.accessHash)}">Use</button>
            </div>
          `).join("") || `<p style="color:var(--ink-muted)">No existing channels found — create a private vault channel above.</p>`}
        </div>
      `;
      $("#createChBtn").addEventListener("click", async () => {
        try {
          const r = await api(`/api/accounts/${accountId}/telegram/create-channel`, { method: "POST", body: JSON.stringify({ title: $("#newChName").value }) });
          toast(`Created & selected: ${r.channel.title}`);
          $("#telegramDialog").close();
          await refreshState();
        } catch (err) { toast(err.message); }
      });
      $$("[data-pick-ch]").forEach((b) => b.addEventListener("click", async () => {
        await api(`/api/accounts/${accountId}/telegram/select-channel`, { method: "POST", body: JSON.stringify({ channelId: b.dataset.pickCh, accessHash: b.dataset.pickHash }) });
        toast("Telegram vault channel selected!");
        $("#telegramDialog").close();
        await refreshState();
      }));
    } catch (err) {
      $("#telegramBody").innerHTML = `<p style="color:var(--danger)">${esc(err.message)}</p>`;
    }
  }

  async function openSafeDeleteDialog() {
    $("#safeDeleteBody").innerHTML = `<p style="color:var(--ink-muted)">Verifying remote backups...</p>`;
    $("#safeDeleteDialog").showModal();
    try {
      const plan = await api("/api/cleanup/verify-free", { method: "POST", body: JSON.stringify({ dryRun: true, strictMode: appState.settings.strictDeleteVerification }) });
      const total = plan.verified.reduce((s, f) => s + f.sizeBytes, 0);
      $("#safeDeleteBody").innerHTML = `
        <p style="margin:0;font-size:0.86rem">Mode: <strong>${plan.strictMode ? "Strict (download + decrypt + SHA-256)" : "Standard (remote ID + size match)"}</strong></p>
        <div class="card card-hero"><strong>Verified ready to free: ${plan.verified.length} (${formatBytes(total)})</strong><ul>${plan.verified.map((v) => `<li>${esc(v.fileName)} (${formatBytes(v.sizeBytes)})</li>`).join("") || "<li>None</li>"}</ul></div>
        <div class="card" style="border-color:rgb(240 138 123 / 0.4);background:var(--danger-soft);color:var(--danger)"><strong>Rejected / blocked: ${plan.rejected.length}</strong><ul>${plan.rejected.map((r) => `<li>${esc(r.fileName)} — ${esc(r.reason)}</li>`).join("") || "<li>None</li>"}</ul></div>
        <button type="button" class="btn btn-primary" id="doFreeBtn" ${plan.verified.length ? "" : "disabled"}>Delete Verified Local Staging Copies</button>
      `;
      $("#doFreeBtn")?.addEventListener("click", async () => {
        const res = await api("/api/cleanup/verify-free", { method: "POST", body: JSON.stringify({ dryRun: false, strictMode: appState.settings.strictDeleteVerification }) });
        $("#safeDeleteDialog").close();
        toast(`Freed ${res.freedCount} file(s) (${formatBytes(res.freedBytes)}). Remote copies intact!`);
        await refreshState();
      });
    } catch (err) {
      $("#safeDeleteBody").innerHTML = `<p style="color:var(--danger)">${esc(err.message)}</p>`;
    }
  }

  function renderAll() {
    renderStrip();
    renderGallery();
    renderDashboard();
    renderQueue();
    const settingsEl = $("#section-settings");
    if (!settingsEl.contains(document.activeElement)) {
      renderSettings();
    }
  }

  const params = new URLSearchParams(location.search);
  if (params.get("toast")) {
    toast(params.get("toast"));
    history.replaceState({}, "", "/");
  }

  selectGalleryTab("photos");
  refreshState().catch((err) => toast(`Failed to load backend: ${err.message}`));
  connectEvents();
})();

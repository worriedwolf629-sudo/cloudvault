// CloudVault Web Companion Preview — Interactive Controller
(() => {
  const {
    GB, MB, makeArt, createInitialState, formatBytes, formatDuration,
    remainingEffectiveBytes, computeDrivePoolSummary, selectDestination,
  } = window.CVData;

  let state = createInitialState();
  let uploadTimer = null;
  let scanToggle = 0;
  let nextId = 300;
  let audioTimer = null;
  let audioCtx = null;
  let audioOsc = null;
  let audioGain = null;
  const audioState = { trackId: null, playing: false, posSec: 0 };

  const CHART_COLORS = ["#008B9A", "#E09F00", "#0284C7", "#0D9488", "#F59E0B", "#00B8D4"];

  const esc = (s) => String(s ?? "")
    .replace(/&/g, "&amp;")
    .replace(/</g, "&lt;")
    .replace(/>/g, "&gt;")
    .replace(/"/g, "&quot;")
    .replace(/'/g, "&#39;");

  const $ = (sel, root = document) => root.querySelector(sel);
  const $$ = (sel, root = document) => [...root.querySelectorAll(sel)];

  // ---------- Toast ----------
  function toast(msg) {
    const host = $("#toastHost");
    const el = document.createElement("div");
    el.className = "toast";
    el.textContent = msg;
    host.appendChild(el);
    setTimeout(() => el.remove(), 3400);
  }

  // ---------- Dialog Light-Dismiss Fallback (MWG closedby="any") ----------
  if (!("closedBy" in HTMLDialogElement.prototype)) {
    const outside = (e, dialog) => {
      const r = dialog.getBoundingClientRect();
      return e.clientX < r.left || e.clientX > r.right || e.clientY < r.top || e.clientY > r.bottom;
    };
    for (const dialog of $$('dialog[closedby="any"]')) {
      let pressedOutside = false;
      dialog.addEventListener("pointerdown", (e) => { pressedOutside = outside(e, dialog); });
      dialog.addEventListener("pointerup", (e) => { if (pressedOutside && outside(e, dialog)) dialog.close(); });
    }
  }

  // ---------- Theme Toggle (MWG dark-mode-toggle) ----------
  function renderedScheme() {
    const meta = $('meta[name="color-scheme"]').content;
    if (meta === "light" || meta === "dark") return meta;
    return matchMedia("(prefers-color-scheme: dark)").matches ? "dark" : "light";
  }

  function setThemeMode(mode) {
    const meta = $('meta[name="color-scheme"]');
    if (mode === "light" || mode === "dark") {
      try { localStorage.setItem("cv-color-scheme", mode); } catch (_) {}
      meta.content = mode;
      state.settings.themeMode = mode;
    } else {
      try { localStorage.removeItem("cv-color-scheme"); } catch (_) {}
      meta.content = "light dark";
      state.settings.themeMode = "system";
    }
    if (state.activeScreen === "settings") renderSettings();
  }

  $("#themeQuickToggle").addEventListener("click", () => {
    const systemDark = matchMedia("(prefers-color-scheme: dark)").matches;
    const target = renderedScheme() === "dark" ? "light" : "dark";
    const matchesSystem = (target === "dark") === systemDark;
    setThemeMode(matchesSystem ? "system" : target);
    toast(`Theme: ${target[0].toUpperCase() + target.slice(1)}${matchesSystem ? " (System)" : ""}`);
  });

  window.addEventListener("storage", (e) => {
    if (e.key === "cv-color-scheme") {
      $('meta[name="color-scheme"]').content = e.newValue || "light dark";
      state.settings.themeMode = e.newValue || "system";
    }
  });

  // ---------- Viewport Mode (Desktop vs Phone Frame) ----------
  $$("[data-mode]").forEach((btn) => {
    btn.addEventListener("click", () => {
      const mode = btn.dataset.mode;
      $("#stage").dataset.mode = mode;
      $$("[data-mode]").forEach((b) => b.setAttribute("aria-pressed", String(b === btn)));
    });
  });

  $("#resetDemoBtn").addEventListener("click", () => {
    stopAudio();
    if (uploadTimer) { clearInterval(uploadTimer); uploadTimer = null; }
    state = createInitialState();
    switchScreen("gallery");
    renderAll();
    toast("Demo state reset.");
  });

  // ---------- Primary Navigation (Gallery 1st, Dashboard 2nd) ----------
  function switchScreen(name) {
    state.activeScreen = name;
    $$(".screen").forEach((sec) => { sec.hidden = sec.id !== `screen-${name}`; });
    $$("[data-screen]").forEach((btn) => {
      if (btn.dataset.screen === name) btn.setAttribute("aria-current", "page");
      else btn.removeAttribute("aria-current");
    });
    $("#mainView").scrollTop = 0;
    renderAll();
  }

  $$("[data-screen]").forEach((btn) => btn.addEventListener("click", () => switchScreen(btn.dataset.screen)));
  $("#railAccountsBtn").addEventListener("click", openAccountsDialog);
  $("#openAccountsBtn").addEventListener("click", openAccountsDialog);

  // ---------- Gallery Tabs (MWG accessible tabs + hidden=until-found) ----------
  const galleryTabs = $$('[data-gallery-tab]');
  function selectGalleryTab(tabKey, focusTab = false) {
    state.galleryTab = tabKey;
    galleryTabs.forEach((tab) => {
      const active = tab.dataset.galleryTab === tabKey;
      tab.setAttribute("aria-selected", String(active));
      tab.tabIndex = active ? 0 : -1;
      if (active && focusTab) tab.focus();
      const panel = $(`#panel-${tab.dataset.galleryTab}`);
      if (active) {
        panel.hidden = false;
        panel.tabIndex = 0;
      } else {
        panel.hidden = "until-found";
        panel.removeAttribute("tabindex");
      }
    });
    $("#photosToolbar").hidden = tabKey !== "photos";
  }

  galleryTabs.forEach((tab, idx) => {
    tab.addEventListener("click", () => selectGalleryTab(tab.dataset.galleryTab));
    tab.addEventListener("keydown", (e) => {
      let targetIdx = idx;
      if (e.key === "ArrowRight") targetIdx = (idx + 1) % galleryTabs.length;
      else if (e.key === "ArrowLeft") targetIdx = (idx - 1 + galleryTabs.length) % galleryTabs.length;
      else if (e.key === "Home") targetIdx = 0;
      else if (e.key === "End") targetIdx = galleryTabs.length - 1;
      else return;
      e.preventDefault();
      selectGalleryTab(galleryTabs[targetIdx].dataset.galleryTab, true);
    });
    $(`#panel-${tab.dataset.galleryTab}`).addEventListener("beforematch", () => {
      selectGalleryTab(tab.dataset.galleryTab);
    });
  });

  $$("[data-group]").forEach((chip) => chip.addEventListener("click", () => {
    state.timelineGrouping = chip.dataset.group;
    $$("[data-group]").forEach((c) => c.setAttribute("aria-pressed", String(c === chip)));
    renderGallery();
  }));

  $$("[data-source-filter]").forEach((chip) => chip.addEventListener("click", () => {
    state.sourceFilter = chip.dataset.sourceFilter;
    $$("[data-source-filter]").forEach((c) => c.setAttribute("aria-pressed", String(c === chip)));
    renderGallery();
  }));

  $("#scanMediaBtn").addEventListener("click", simulateScanMedia);

  // ---------- Helpers ----------
  function accountById(id) {
    return state.accounts.find((a) => a.id === id) || null;
  }

  function sourceBadgeInfo(file) {
    if (file.status !== "UPLOADED") return { cls: "local", text: file.status === "FAILED" ? "Retry" : "Local" };
    const acc = accountById(file.accountId);
    if (file.provider === "TELEGRAM" || acc?.backendType === "TELEGRAM") return { cls: "telegram", text: "Telegram" };
    if (file.provider === "GDRIVE_POOL" || acc?.backendType === "GOOGLE_DRIVE") {
      return { cls: "gdrive", text: acc ? acc.displayName.replace("Google ", "") : "Drive" };
    }
    return { cls: "local", text: "Local" };
  }

  // ---------- Render Rail Summary ----------
  function renderRail() {
    const pool = computeDrivePoolSummary(state.accounts);
    const pct = Math.round(pool.utilizationRatio * 100);
    const barCls = pct >= state.settings.driveOverflowPercent ? "danger" : pct >= 75 ? "warn" : "";
    $("#railPoolSummary").innerHTML = `
      <div style="display:flex;justify-content:space-between;font-weight:700">
        <span>Drive Pool (${pool.accountCount})</span>
        <span>${pct}%</span>
      </div>
      <div class="progress-bar"><div class="progress-fill ${barCls}" style="width:${pct}%"></div></div>
      <small style="color:var(--on-surface-variant)">Free: ${formatBytes(pool.freeBytes)} • Overflow at ${state.settings.driveOverflowPercent}%</small>
    `;
    const activeQueue = state.files.filter((f) => f.status === "PENDING" || f.status === "UPLOADING" || f.status === "FAILED").length;
    const badge = $("#railQueueBadge");
    badge.textContent = String(activeQueue);
    badge.hidden = activeQueue === 0;
  }

  // ---------- Render Gallery ----------
  function renderGallery() {
    const visualItems = state.files.filter((f) => f.category === "IMAGE" || f.category === "VIDEO");
    const audioItems = state.files.filter((f) => f.category === "AUDIO");
    const docItems = state.files.filter((f) => f.category === "DOCUMENT");

    $("#musicCount").textContent = String(audioItems.length);
    $("#docsCount").textContent = String(docItems.length);

    const filtered = visualItems.filter((f) => {
      if (state.sourceFilter === "GDRIVE") return f.provider === "GDRIVE_POOL";
      if (state.sourceFilter === "TELEGRAM") return f.provider === "TELEGRAM";
      if (state.sourceFilter === "ENCRYPTED") return Boolean(f.encrypted);
      return true;
    });

    const groups = new Map();
    for (const item of filtered) {
      const key = state.timelineGrouping === "MONTH" ? item.dateLabelMonth : item.dateLabelDay;
      if (!groups.has(key)) groups.set(key, []);
      groups.get(key).push(item);
    }

    const photosHtml = [...groups.entries()].map(([label, items]) => `
      <div>
        <div class="date-group-header">
          <h2>${esc(label)}</h2>
          <span>${items.length} item${items.length === 1 ? "" : "s"}</span>
        </div>
        <div class="media-grid">
          ${items.map((item) => {
            const badge = sourceBadgeInfo(item);
            const dur = item.category === "VIDEO" ? `▶ ${formatDuration(item.durationMs)}` : item.localDeleted ? "Cloud only" : formatBytes(item.sizeBytes);
            return `
              <button type="button" class="media-tile" data-open-media="${item.id}" aria-label="Open ${esc(item.fileName)}, ${esc(badge.text)}">
                <img src="${item.thumb}" alt="${esc(item.fileName)}" loading="lazy">
                <div class="tile-overlay-top">
                  <span class="src-pill ${badge.cls}">${esc(badge.text)}</span>
                  ${item.encrypted ? `<span class="lock-pill" title="AES-256-GCM encrypted" aria-label="Encrypted">🔒</span>` : ""}
                </div>
                <div class="tile-overlay-bottom">
                  <span>${esc(item.fileName.replace(/\.[^.]+$/, ""))}</span>
                  <span>${esc(dur)}</span>
                </div>
              </button>
            `;
          }).join("")}
        </div>
      </div>
    `).join("") || `<div class="card">No media matches the active source filter.</div>`;

    $("#photosGridContainer").innerHTML = photosHtml;

    $("#musicListContainer").innerHTML = audioItems.map((track) => {
      const badge = sourceBadgeInfo(track);
      const isCurrent = audioState.trackId === track.id;
      return `
        <div class="list-card">
          <div class="mini-art" aria-hidden="true">♪</div>
          <div class="list-card-meta">
            <strong>${esc(track.fileName)}</strong>
            <small>${esc(track.artist || "Audio")} • ${formatDuration(track.durationMs)} • ${formatBytes(track.sizeBytes)} ${track.encrypted ? "• 🔒 AES-256-GCM" : ""}</small>
          </div>
          <span class="src-pill ${badge.cls}">${esc(badge.text)}</span>
          <button type="button" class="btn ${isCurrent && audioState.playing ? "btn-secondary" : "btn-primary"} btn-sm" data-play-track="${track.id}">
            ${isCurrent && audioState.playing ? "Pause" : "Play"}
          </button>
        </div>
      `;
    }).join("");

    $("#docsListContainer").innerHTML = docItems.map((doc) => {
      const badge = sourceBadgeInfo(doc);
      return `
        <div class="list-card">
          <div class="mini-art" aria-hidden="true">📄</div>
          <div class="list-card-meta">
            <strong>${esc(doc.fileName)}</strong>
            <small>${esc(doc.mimeType)} • ${formatBytes(doc.sizeBytes)} • ${esc(doc.bucketName)} ${doc.encrypted ? "• 🔒 Encrypted" : ""}</small>
          </div>
          <span class="src-pill ${badge.cls}">${esc(badge.text)}</span>
          <button type="button" class="btn btn-outline btn-sm" data-open-media="${doc.id}">Details</button>
        </div>
      `;
    }).join("");

    $$("[data-open-media]").forEach((el) => el.addEventListener("click", () => openViewer(Number(el.dataset.openMedia))));
    $$("[data-play-track]").forEach((el) => el.addEventListener("click", () => toggleTrack(Number(el.dataset.playTrack))));
  }

  // ---------- Media Viewer Modal (with Range Streaming Simulation) ----------
  function openViewer(fileId) {
    const file = state.files.find((f) => f.id === fileId);
    if (!file) return;
    const acc = accountById(file.accountId);
    const badge = sourceBadgeInfo(file);
    const isDriveStream = file.category === "VIDEO" && file.status === "UPLOADED" && !file.encrypted && file.provider === "GDRIVE_POOL";
    const isTgStream = file.category === "VIDEO" && file.status === "UPLOADED" && file.provider === "TELEGRAM";
    const isVerified = file.status === "UPLOADED" && file.remoteSizeBytes != null;

    $("#viewerTitle").textContent = file.fileName;
    $("#viewerBody").innerHTML = `
      ${file.thumb ? `<div class="viewer-media"><img src="${file.thumb}" alt="${esc(file.fileName)}"></div>` : ""}
      <div class="row-actions">
        <span class="src-pill ${badge.cls}">${esc(badge.text)}</span>
        <span class="status-badge ${file.status.toLowerCase()}">${esc(file.status)}</span>
        ${file.encrypted ? `<span class="status-badge rate_limited">🔒 AES-256-GCM Chunked</span>` : ""}
        ${file.localDeleted ? `<span class="badge-chip">Local Freed (Cloud Only)</span>` : `<span class="badge-chip">Local + Cloud</span>`}
      </div>
      ${file.category === "VIDEO" ? `
        <div class="card">
          <div style="display:flex;justify-content:space-between;align-items:center;gap:8px;margin-bottom:4px">
            <strong>${isDriveStream ? "HTTP 206 Range Streaming (Drive)" : isTgStream ? "MTProto Chunked Playback (Telegram)" : "Local Media3 Playback"}</strong>
            <span class="mono" id="rangeLabel">bytes=0-1048575</span>
          </div>
          <div class="chunk-bar" id="chunkBar" aria-hidden="true">
            ${Array.from({ length: 12 }, (_, i) => `<div class="chunk-cell ${i < 3 ? "loaded" : i === 3 ? "active" : ""}"></div>`).join("")}
          </div>
          <input type="range" min="0" max="11" value="0" id="videoSeekSim" aria-label="Seek simulated video stream chunk" style="width:100%">
        </div>
      ` : ""}
      <dl class="meta-table">
        <dt>Bucket</dt><dd>${esc(file.bucketName || "—")}</dd>
        <dt>Size</dt><dd>${formatBytes(file.sizeBytes)}${file.remoteSizeBytes != null ? ` (Remote: ${formatBytes(file.remoteSizeBytes)})` : ""}</dd>
        <dt>Dimensions</dt><dd>${file.width ? `${file.width} × ${file.height}` : "—"}</dd>
        <dt>Captured</dt><dd>${esc(file.exifTakenAt || "—")}</dd>
        <dt>GPS</dt><dd>${esc(file.gps || "—")}</dd>
        <dt>Account</dt><dd>${esc(acc ? `${acc.displayName} (${acc.accountIdentifier})` : "Not yet uploaded")}</dd>
        <dt>SHA-256</dt><dd class="mono">${esc(file.sha256)}</dd>
      </dl>
      <div class="row-actions">
        ${file.status === "UPLOADED" && !file.localDeleted ? `<button type="button" class="btn btn-outline btn-sm" id="viewerFreeBtn" ${isVerified ? "" : "disabled"}>Verify &amp; Free Local Copy</button>` : ""}
        <button type="button" class="btn btn-primary btn-sm" id="viewerDownloadBtn">Simulate Download</button>
      </div>
    `;

    const seek = $("#videoSeekSim");
    if (seek) {
      seek.addEventListener("input", () => {
        const idx = Number(seek.value);
        const start = idx * MB;
        const end = start + MB - 1;
        $("#rangeLabel").textContent = file.encrypted
          ? `enc chunk #${idx} (decrypts in-memory)`
          : `bytes=${start}-${end}`;
        $$("#chunkBar .chunk-cell").forEach((cell, i) => {
          cell.classList.toggle("active", i === idx);
          cell.classList.toggle("loaded", i >= idx && i < idx + 3);
        });
      });
    }

    $("#viewerDownloadBtn")?.addEventListener("click", () => {
      toast(file.encrypted
        ? `Downloaded & decrypted ${file.fileName} via AES-256-GCM.`
        : `Downloaded ${file.fileName} from ${badge.text}.`);
    });
    $("#viewerFreeBtn")?.addEventListener("click", () => {
      $("#viewerDialog").close();
      openSafeDeleteDialog();
    });

    $("#viewerDialog").showModal();
  }

  // ---------- Render Dashboard ----------
  function renderDashboard() {
    const uploaded = state.files.filter((f) => f.status === "UPLOADED");
    const pendingCount = state.files.filter((f) => f.status === "PENDING" || f.status === "UPLOADING").length;
    const failedCount = state.files.filter((f) => f.status === "FAILED").length;
    const reclaimableFiles = uploaded.filter((f) => !f.localDeleted);
    const reclaimableBytes = reclaimableFiles.reduce((s, f) => s + f.sizeBytes, 0);

    const perAccountStored = state.accounts.map((acc) => {
      const fileSum = uploaded.filter((f) => f.accountId === acc.id).reduce((s, f) => s + f.sizeBytes, 0);
      return { acc, bytes: Math.max(acc.appUsedBytes, fileSum) };
    });
    const totalStored = perAccountStored.reduce((s, x) => s + x.bytes, 0);
    const pool = computeDrivePoolSummary(state.accounts);
    const poolPct = Math.round(pool.utilizationRatio * 100);
    const poolBarCls = poolPct >= state.settings.driveOverflowPercent ? "danger" : poolPct >= 75 ? "warn" : "";

    $("#dashboardContainer").innerHTML = `
      <div class="card card-primary">
        <div style="font-size:0.86rem;font-weight:700">Total Stored via CloudVault</div>
        <div class="kpi-big">${formatBytes(totalStored)}</div>
        <div class="kpi-row">
          <span>Uploaded: ${uploaded.length}</span>
          <span>Queued: ${pendingCount}</span>
          <span>Failed: ${failedCount}</span>
        </div>
        <div style="font-size:0.82rem;margin-bottom:10px">Reclaimable on phone: ${formatBytes(reclaimableBytes)} (${reclaimableFiles.length} local copies)</div>
        <div class="row-actions">
          <button type="button" class="btn btn-primary" id="freeUpBtn" ${reclaimableFiles.length ? "" : "disabled"}>Free Up Space</button>
          <button type="button" class="btn btn-outline" id="syncQuotasBtn">Sync Quotas</button>
        </div>
      </div>

      ${pool.accountCount > 0 ? `
        <div class="card card-secondary">
          <div style="display:flex;justify-content:space-between;align-items:center;gap:8px;margin-bottom:6px">
            <h2>Google Drive Pool (${pool.accountCount} accounts)</h2>
            <strong>${poolPct}% used</strong>
          </div>
          <div style="font-size:0.86rem;margin-bottom:8px">
            Free: <strong>${formatBytes(pool.freeBytes)}</strong> • Used: ${formatBytes(pool.usedBytes)} / ${formatBytes(pool.effectiveCapBytes)}
          </div>
          <div class="progress-bar"><div class="progress-fill ${poolBarCls}" style="width:${poolPct}%"></div></div>
          <small style="display:block;margin-top:6px">Smart Tiered Routing overflows to Telegram when pool usage crosses <strong>${state.settings.driveOverflowPercent}%</strong>.</small>
        </div>
      ` : ""}

      <div class="card">
        <h2>Per-Account Breakdown</h2>
        <div class="breakdown-bar" role="img" aria-label="Storage distribution across accounts">
          ${perAccountStored.map((item, i) => {
            const pct = totalStored > 0 ? (item.bytes / totalStored) * 100 : 0;
            return `<div class="breakdown-seg" style="width:${pct.toFixed(2)}%;background:${CHART_COLORS[i % CHART_COLORS.length]}" title="${esc(item.acc.displayName)}: ${formatBytes(item.bytes)}"></div>`;
          }).join("")}
        </div>
        <div class="legend-row">
          ${perAccountStored.map((item, i) => {
            const pct = totalStored > 0 ? Math.round((item.bytes / totalStored) * 100) : 0;
            return `<span class="legend-item"><span class="legend-dot" style="background:${CHART_COLORS[i % CHART_COLORS.length]}"></span>${esc(item.acc.displayName)}: ${formatBytes(item.bytes)} (${pct}%)</span>`;
          }).join("")}
        </div>
      </div>

      <h2 style="font-size:1.05rem;margin-top:4px">Account Capacity &amp; Usage</h2>
      <div class="grid-2">
        ${state.accounts.map((acc) => {
          const cap = acc.capBytes ?? acc.totalBytes;
          const pct = acc.totalBytes === Number.MAX_SAFE_INTEGER ? 0 : Math.min(100, Math.round((acc.usedBytes / Math.max(1, cap)) * 100));
          return `
            <div class="card">
              <div style="display:flex;justify-content:space-between;align-items:center;gap:8px">
                <strong>${esc(acc.displayName)}</strong>
                <span class="status-badge ${acc.status.toLowerCase()}">${esc(acc.status)}</span>
              </div>
              <small style="color:var(--on-surface-variant);display:block;margin:4px 0 8px">Priority #${acc.priority + 1} • ${esc(acc.accountIdentifier)}</small>
              <div style="font-size:0.86rem;margin-bottom:6px">Uploaded by CloudVault: <strong>${formatBytes(acc.appUsedBytes)}</strong></div>
              ${acc.backendType === "GOOGLE_DRIVE" ? `
                <small style="color:var(--on-surface-variant);display:block;margin-bottom:6px">Real Drive usage: ${formatBytes(acc.usedBytes)} / ${formatBytes(acc.totalBytes)} (Cap: ${acc.capBytes ? formatBytes(acc.capBytes) : "Unlimited"})</small>
                <div class="progress-bar"><div class="progress-fill ${pct >= 90 ? "danger" : pct >= 75 ? "warn" : ""}" style="width:${pct}%"></div></div>
              ` : `<small style="color:var(--ok);font-weight:600">Unlimited private channel storage • MTProto</small>`}
            </div>
          `;
        }).join("")}
      </div>

      <div class="grid-2" style="margin-top:4px">
        <div class="card guide-card" style="border-color:var(--primary)">
          <h2>How to Connect Telegram</h2>
          <ol>
            <li>Visit <strong>my.telegram.org</strong> and sign in with your phone number.</li>
            <li>Open <em>API development tools</em> and copy your API ID &amp; API Hash.</li>
            <li>Tap <strong>Accounts → + Telegram</strong> and paste them (encrypted via Android Keystore).</li>
            <li>Enter phone, OTP, optional 2FA, and choose or auto-create your vault channel.</li>
          </ol>
        </div>
        <div class="card guide-card" style="border-color:var(--secondary)">
          <h2>How to Connect Google Drive (Multi-Account)</h2>
          <ol>
            <li>Enable <strong>Google Drive API</strong> in Google Cloud Console.</li>
            <li>Add Android OAuth client (<code>com.cloudvault.app</code> + SHA-1) and Web OAuth client.</li>
            <li>Add your Gmail addresses as Test Users under OAuth Audience.</li>
            <li>Tap <strong>Accounts → + Google Drive</strong> or <strong>+ BYO Token</strong> for refresh tokens.</li>
          </ol>
        </div>
      </div>
    `;

    $("#freeUpBtn")?.addEventListener("click", openSafeDeleteDialog);
    $("#syncQuotasBtn")?.addEventListener("click", () => {
      toast("Synced Google Drive about.get quotas and account health.");
      renderDashboard();
    });
  }

  // ---------- Render Queue ----------
  function renderQueue() {
    const pending = state.files.filter((f) => f.status === "PENDING").length;
    const uploading = state.files.filter((f) => f.status === "UPLOADING").length;
    const uploaded = state.files.filter((f) => f.status === "UPLOADED").length;
    const failed = state.files.filter((f) => f.status === "FAILED").length;
    const queueItems = [...state.files].sort((a, b) => {
      const rank = { UPLOADING: 0, PENDING: 1, FAILED: 2, UPLOADED: 3 };
      return rank[a.status] - rank[b.status];
    });

    $("#queueContainer").innerHTML = `
      <div class="card card-primary">
        <div style="font-weight:700;margin-bottom:4px">Pending: ${pending} • Uploading: ${uploading} • Synced: ${uploaded} • Failed: ${failed}</div>
        <div style="font-size:0.8rem;margin-bottom:10px">
          Status: <strong>${state.settings.pauseAllUploads ? "PAUSED" : "ACTIVE"}</strong> • Max parallel uploads: <strong>${state.settings.maxConcurrentUploads}</strong> • Last encrypted DB snapshot: <strong>${esc(state.settings.lastSnapshotAt)}</strong>
        </div>
        <div class="row-actions">
          <button type="button" class="btn btn-primary btn-sm" id="qUploadNow">Upload Now</button>
          <button type="button" class="btn btn-outline btn-sm" id="qTogglePause">${state.settings.pauseAllUploads ? "Resume" : "Pause All"}</button>
          <button type="button" class="btn btn-outline btn-sm" id="qScanMedia">Scan Media</button>
          <button type="button" class="btn btn-outline btn-sm" id="qBackupIndex">Backup Index</button>
          ${failed > 0 ? `<button type="button" class="btn btn-danger btn-sm" id="qRetryFailed">Retry Failed (${failed})</button>` : ""}
        </div>
      </div>

      ${queueItems.map((item) => {
        const decision = item.status === "UPLOADED" ? null : selectDestination(state, item);
        const pct = item.status === "UPLOADED" ? 100 : item.sizeBytes > 0 ? Math.round(((item.bytesUploaded || 0) / item.sizeBytes) * 100) : 0;
        return `
          <div class="card">
            <div style="display:flex;justify-content:space-between;align-items:center;gap:8px;margin-bottom:4px">
              <strong>${esc(item.fileName)}</strong>
              <span class="status-badge ${item.status.toLowerCase()}">${esc(item.status)}</span>
            </div>
            <small style="color:var(--on-surface-variant);display:block;margin-bottom:6px">
              ${formatBytes(item.sizeBytes)} • ${esc(item.bucketName || "Media")} • ${item.status === "UPLOADED" ? `Stored on ${esc(accountById(item.accountId)?.displayName || item.provider)}` : decision ? `Next route: ${esc(decision.account.displayName)} (${esc(decision.reason)})` : "No healthy eligible backend"}
            </small>
            ${item.status === "UPLOADING" || item.status === "FAILED" ? `
              <div class="progress-bar" style="margin-bottom:6px"><div class="progress-fill ${item.status === "FAILED" ? "danger" : ""}" style="width:${pct}%"></div></div>
            ` : ""}
            ${item.status === "FAILED" ? `
              <div style="display:flex;justify-content:space-between;align-items:center;gap:8px;font-size:0.78rem;color:var(--danger)">
                <span>Retry #${item.retryCount || 1} • backoff ${item.nextRetryInSec || 30}s • ${esc(item.lastError || "Transient error")}</span>
                <button type="button" class="btn btn-outline btn-sm" data-retry-item="${item.id}">Retry Now</button>
              </div>
            ` : ""}
          </div>
        `;
      }).join("")}
    `;

    $("#qUploadNow").addEventListener("click", runUploadBatch);
    $("#qTogglePause").addEventListener("click", () => {
      state.settings.pauseAllUploads = !state.settings.pauseAllUploads;
      renderAll();
      toast(state.settings.pauseAllUploads ? "Uploads paused globally." : "Uploads resumed.");
    });
    $("#qScanMedia").addEventListener("click", simulateScanMedia);
    $("#qBackupIndex").addEventListener("click", exportSnapshotDownload);
    $("#qRetryFailed")?.addEventListener("click", () => {
      state.files.forEach((f) => { if (f.status === "FAILED") { f.status = "PENDING"; f.lastError = ""; } });
      renderAll();
      runUploadBatch();
    });
    $$("[data-retry-item]").forEach((btn) => btn.addEventListener("click", () => {
      const target = state.files.find((f) => f.id === Number(btn.dataset.retryItem));
      if (target) { target.status = "PENDING"; target.lastError = ""; renderAll(); runUploadBatch(); }
    }));
  }

  function simulateScanMedia() {
    scanToggle++;
    if (scanToggle % 2 === 0) {
      toast("Scan complete: 1 duplicate skipped by SHA-256 hash.");
      return;
    }
    const presets = [
      { fileName: `IMG_SCAN_${nextId}.jpg`, mimeType: "image/jpeg", category: "IMAGE", bucketName: "Camera", sizeBytes: 5.4 * MB, width: 4000, height: 3000, thumb: makeArt("forest") },
      { fileName: `WA_CLIP_${nextId}.mp4`, mimeType: "video/mp4", category: "VIDEO", bucketName: "WhatsApp Video", sizeBytes: 64 * MB, width: 1920, height: 1080, durationMs: 42000, thumb: makeArt("whatsapp") },
    ];
    const p = presets[scanToggle % presets.length];
    state.files.unshift({
      id: nextId++,
      ...p,
      remoteSizeBytes: null,
      dateLabelDay: "December 26, 2026",
      dateLabelMonth: "December 2026",
      exifTakenAt: "2026-12-26 00:20:00",
      gps: "Unavailable",
      sha256: `${nextId}f8899aabbccddeeff00112233445566778899aabbccddeeff0011223344`,
      status: "PENDING",
      accountId: null,
      provider: "LOCAL",
      encrypted: false,
      localDeleted: false,
      bytesUploaded: 0,
      retryCount: 0,
    });
    renderAll();
    toast(`Detected ${p.fileName} and added to sync_queue.`);
  }

  function runUploadBatch() {
    if (state.settings.pauseAllUploads) {
      toast("Skipped: Pause All Uploads is enabled.");
      return;
    }
    if (uploadTimer) return;
    const candidates = state.files.filter((f) => f.status === "PENDING");
    if (!candidates.length) {
      toast("All eligible items are already synced (or retry failed ones).");
      return;
    }
    const activeBatch = candidates.slice(0, state.settings.maxConcurrentUploads);
    for (const item of activeBatch) {
      const route = selectDestination(state, item);
      if (!route) {
        item.status = "FAILED";
        item.lastError = "No eligible healthy account under cap";
        continue;
      }
      item.status = "UPLOADING";
      item.accountId = route.account.id;
      item.bytesUploaded = item.bytesUploaded || 0;
    }
    renderAll();

    uploadTimer = setInterval(() => {
      let stillActive = false;
      for (const item of activeBatch) {
        if (item.status !== "UPLOADING") continue;
        stillActive = true;
        item.bytesUploaded = Math.min(item.sizeBytes, (item.bytesUploaded || 0) + item.sizeBytes * 0.28);
        if (item.bytesUploaded >= item.sizeBytes) {
          item.status = "UPLOADED";
          item.encrypted = state.settings.encryptionEnabled;
          const acc = accountById(item.accountId);
          item.provider = acc?.backendType === "TELEGRAM" ? "TELEGRAM" : "GDRIVE_POOL";
          item.remoteSizeBytes = item.sizeBytes;
          if (acc) {
            acc.appUsedBytes += item.sizeBytes;
            acc.usedBytes += item.sizeBytes;
          }
          toast(`Uploaded ${item.fileName} → ${acc?.displayName || item.provider}`);
        }
      }
      renderAll();
      if (!stillActive) {
        clearInterval(uploadTimer);
        uploadTimer = null;
        if (state.settings.autoSnapshotEnabled) {
          const now = new Date();
          state.settings.lastSnapshotAt = now.toLocaleString("en-US", { month: "short", day: "numeric", hour: "2-digit", minute: "2-digit", hour12: false });
          renderRail();
          if (state.activeScreen === "queue") renderQueue();
        }
      }
    }, 450);
  }

  function exportSnapshotDownload() {
    const snapshot = {
      schemaVersion: 3,
      exportedAtMillis: Date.now(),
      note: "Demo preview snapshot — OAuth tokens & TDLib sessions are strictly excluded.",
      accounts: state.accounts.map(({ id, backendType, displayName, accountIdentifier, priority, capBytes }) => ({
        id, backendType, displayName, accountIdentifier, priority, capBytes,
      })),
      filesCount: state.files.length,
      folderRoutes: state.folderRoutes,
    };
    const blob = new Blob([JSON.stringify(snapshot, null, 2)], { type: "application/json" });
    const url = URL.createObjectURL(blob);
    const a = document.createElement("a");
    a.href = url;
    a.download = "cloudvault_snapshot_preview.json";
    a.click();
    URL.revokeObjectURL(url);
    state.settings.lastSnapshotAt = new Date().toLocaleString("en-US", { month: "short", day: "numeric", hour: "2-digit", minute: "2-digit", hour12: false });
    renderAll();
    toast("Downloaded metadata snapshot JSON (zero secrets included).");
  }

  // ---------- Render Settings (incl. Live Router Simulator & Web Crypto AES-256-GCM Test) ----------
  function renderSettings() {
    const s = state.settings;
    $("#settingsContainer").innerHTML = `
      <div class="card">
        <h2>Destination Routing Policy</h2>
        <div class="field">
          <label for="routingStrategySel">Strategy</label>
          <select id="routingStrategySel">
            <option value="SMART_TIERED" ${s.routingStrategy === "SMART_TIERED" ? "selected" : ""}>SMART_TIERED (Recommended)</option>
            <option value="MOST_FREE_SPACE" ${s.routingStrategy === "MOST_FREE_SPACE" ? "selected" : ""}>MOST_FREE_SPACE</option>
            <option value="PRIORITY" ${s.routingStrategy === "PRIORITY" ? "selected" : ""}>PRIORITY</option>
          </select>
        </div>
        <div class="grid-2">
          <div class="field">
            <label for="thresholdInput">Tiered Threshold (MB): <strong id="thresholdVal">${s.tieredThresholdMb}</strong></label>
            <input type="range" id="thresholdInput" min="5" max="250" step="5" value="${s.tieredThresholdMb}">
          </div>
          <div class="field">
            <label for="overflowInput">Drive Pool Overflow (%): <strong id="overflowVal">${s.driveOverflowPercent}%</strong></label>
            <input type="range" id="overflowInput" min="50" max="98" step="1" value="${s.driveOverflowPercent}">
          </div>
        </div>

        <div class="card" style="margin-top:12px;background:var(--surface-low)">
          <strong style="font-size:0.9rem">Live Smart Tiered Router Simulator</strong>
          <div class="grid-2">
            <div class="field">
              <label for="simFileName">Sample file name</label>
              <input id="simFileName" value="holiday_clip.mp4">
            </div>
            <div class="field">
              <label for="simFileSize">File size (MB)</label>
              <input id="simFileSize" type="number" min="1" max="4000" value="65">
            </div>
          </div>
          <div class="router-result" id="simResult"></div>
        </div>
      </div>

      <div class="card">
        <h2>Sync Rules &amp; Concurrency</h2>
        <div class="setting-row"><label for="swWifi"><strong>Wi-Fi Only</strong><small>Wait for unmetered network before uploading</small></label><input id="swWifi" type="checkbox" switch ${s.wifiOnly ? "checked" : ""}></div>
        <div class="setting-row"><label for="swCharge"><strong>Charging Only</strong><small>Only run background uploads while plugged in</small></label><input id="swCharge" type="checkbox" switch ${s.chargingOnly ? "checked" : ""}></div>
        <div class="setting-row"><label for="swPause"><strong>Pause All Uploads</strong><small>Stop scheduled WorkManager sync queue</small></label><input id="swPause" type="checkbox" switch ${s.pauseAllUploads ? "checked" : ""}></div>
        <div class="setting-row"><label for="swStrict"><strong>Strict Safe Delete</strong><small>Download &amp; verify decrypted SHA-256 before deleting local copy</small></label><input id="swStrict" type="checkbox" switch ${s.strictDeleteVerification ? "checked" : ""}></div>
        <div class="setting-row"><label for="swThumbs"><strong>Upload WebP Thumbnails to Drive Pool</strong><small>Low-latency cross-device grid sync</small></label><input id="swThumbs" type="checkbox" switch ${s.uploadThumbnailsToCloud ? "checked" : ""}></div>
        <div class="setting-row"><label for="swSnap"><strong>Auto Encrypted DB Snapshot</strong><small>Upload metadata index after each successful batch</small></label><input id="swSnap" type="checkbox" switch ${s.autoSnapshotEnabled ? "checked" : ""}></div>
        <div class="field">
          <label for="maxConcInput">Max Parallel Uploads: <strong id="maxConcVal">${s.maxConcurrentUploads}</strong></label>
          <input type="range" id="maxConcInput" min="1" max="4" step="1" value="${s.maxConcurrentUploads}">
        </div>
      </div>

      <div class="card">
        <h2>Client-Side AES-256-GCM Encryption</h2>
        <div class="setting-row">
          <label for="swEnc"><strong>Encrypt Uploads Before Leaving Device</strong><small>1 MiB chunked AES-256-GCM with per-chunk nonces &amp; AAD</small></label>
          <input id="swEnc" type="checkbox" switch ${s.encryptionEnabled ? "checked" : ""}>
        </div>
        <div class="field">
          <label for="encPass">Test Recovery Passphrase (runs real browser Web Crypto PBKDF2 + AES-GCM locally)</label>
          <input id="encPass" type="password" placeholder="Enter passphrase to test encryption..." autocomplete="off">
        </div>
        <div class="row-actions" style="margin-top:8px">
          <button type="button" class="btn btn-primary btn-sm" id="testCryptoBtn">Test AES-256-GCM Round-Trip</button>
        </div>
        <div id="cryptoOutput" class="router-result" hidden></div>
      </div>

      <div class="card">
        <h2>Appearance (Tri-State Theme)</h2>
        <div class="row-actions" style="margin-top:8px">
          <button type="button" class="chip" data-theme-choice="system" aria-pressed="${s.themeMode === "system"}">System (${matchMedia("(prefers-color-scheme: dark)").matches ? "currently dark" : "currently light"})</button>
          <button type="button" class="chip" data-theme-choice="light" aria-pressed="${s.themeMode === "light"}">Light</button>
          <button type="button" class="chip" data-theme-choice="dark" aria-pressed="${s.themeMode === "dark"}">Dark</button>
        </div>
      </div>

      <div class="card">
        <h2>BYO Credentials (Preview — In-Memory Only)</h2>
        <p class="subtitle">In the Android app these values are encrypted via Android Keystore. Nothing entered here is sent anywhere.</p>
        <div class="field">
          <label for="googleClientIdInput">Google Web OAuth Client ID</label>
          <input id="googleClientIdInput" value="${esc(s.googleClientId)}" placeholder="...apps.googleusercontent.com">
        </div>
        <div class="row-actions" style="margin-top:10px">
          <button type="button" class="btn btn-outline btn-sm" id="settingsAccountsBtn">Manage Google Drive Pool</button>
          <button type="button" class="btn btn-outline btn-sm" id="settingsTelegramBtn">Open Telegram BYO Setup</button>
        </div>
      </div>
    `;

    const updateSim = () => {
      const name = $("#simFileName").value.trim() || "photo.jpg";
      const sizeMb = Math.max(0.1, Number($("#simFileSize").value) || 1);
      const res = selectDestination(state, { fileName: name, mimeType: "", sizeBytes: sizeMb * MB });
      $("#simResult").innerHTML = res
        ? `<strong>Destination: ${esc(res.account.displayName)}</strong> (${esc(res.account.backendType)})<br><span>${esc(res.reason)}</span>`
        : `<strong>No eligible healthy account available.</strong>`;
    };
    updateSim();

    $("#routingStrategySel").addEventListener("change", (e) => { s.routingStrategy = e.target.value; updateSim(); });
    $("#thresholdInput").addEventListener("input", (e) => { s.tieredThresholdMb = Number(e.target.value); $("#thresholdVal").textContent = String(s.tieredThresholdMb); updateSim(); });
    $("#overflowInput").addEventListener("input", (e) => { s.driveOverflowPercent = Number(e.target.value); $("#overflowVal").textContent = `${s.driveOverflowPercent}%`; updateSim(); renderRail(); });
    $("#simFileName").addEventListener("input", updateSim);
    $("#simFileSize").addEventListener("input", updateSim);
    $("#maxConcInput").addEventListener("input", (e) => { s.maxConcurrentUploads = Number(e.target.value); $("#maxConcVal").textContent = String(s.maxConcurrentUploads); });
    $("#swWifi").addEventListener("change", (e) => { s.wifiOnly = e.target.checked; });
    $("#swCharge").addEventListener("change", (e) => { s.chargingOnly = e.target.checked; });
    $("#swPause").addEventListener("change", (e) => { s.pauseAllUploads = e.target.checked; });
    $("#swStrict").addEventListener("change", (e) => { s.strictDeleteVerification = e.target.checked; });
    $("#swThumbs").addEventListener("change", (e) => { s.uploadThumbnailsToCloud = e.target.checked; });
    $("#swSnap").addEventListener("change", (e) => { s.autoSnapshotEnabled = e.target.checked; });
    $("#swEnc").addEventListener("change", (e) => { s.encryptionEnabled = e.target.checked; toast(s.encryptionEnabled ? "AES-256-GCM enabled for new uploads." : "Encryption disabled."); });
    $("#googleClientIdInput").addEventListener("input", (e) => { s.googleClientId = e.target.value; });
    $("#settingsAccountsBtn").addEventListener("click", openAccountsDialog);
    $("#settingsTelegramBtn").addEventListener("click", openTelegramDialog);
    $$("[data-theme-choice]").forEach((btn) => btn.addEventListener("click", () => setThemeMode(btn.dataset.themeChoice)));

    $("#testCryptoBtn").addEventListener("click", async () => {
      const out = $("#cryptoOutput");
      out.hidden = false;
      const pass = $("#encPass").value || "cloudvault-demo-passphrase";
      if (!window.crypto?.subtle) {
        out.textContent = "Web Crypto API requires localhost or HTTPS.";
        return;
      }
      try {
        const enc = new TextEncoder();
        const salt = crypto.getRandomValues(new Uint8Array(16));
        const iv = crypto.getRandomValues(new Uint8Array(12));
        const baseKey = await crypto.subtle.importKey("raw", enc.encode(pass), "PBKDF2", false, ["deriveKey"]);
        const key = await crypto.subtle.deriveKey(
          { name: "PBKDF2", salt, iterations: 120000, hash: "SHA-256" },
          baseKey,
          { name: "AES-GCM", length: 256 },
          false,
          ["encrypt", "decrypt"],
        );
        const sample = `CloudVault AES-256-GCM check @ ${new Date().toISOString()}`;
        const cipher = new Uint8Array(await crypto.subtle.encrypt({ name: "AES-GCM", iv }, key, enc.encode(sample)));
        const plain = new TextDecoder().decode(await crypto.subtle.decrypt({ name: "AES-GCM", iv }, key, cipher));
        const b64 = btoa(String.fromCharCode(...cipher.slice(0, 18)));
        out.innerHTML = `<strong>Verified locally via Web Crypto (PBKDF2 120,000 iter + AES-256-GCM)</strong><br>Cipher preview: <span class="mono">${esc(b64)}...</span> (${cipher.length} bytes)<br>Decrypted match: <span class="mono">${esc(plain)}</span>`;
      } catch (err) {
        out.textContent = `Crypto test failed: ${err.message}`;
      }
    });
  }

  // ---------- Safe Delete ("Free Up Space") Verifier Modal ----------
  function openSafeDeleteDialog() {
    const strict = state.settings.strictDeleteVerification;
    const candidates = state.files.filter((f) => !f.localDeleted);
    const verified = [];
    const rejected = [];

    for (const f of candidates) {
      if (f.status !== "UPLOADED") rejected.push({ f, reason: `Status is ${f.status} (only UPLOADED allowed)` });
      else if (f.remoteSizeBytes == null) rejected.push({ f, reason: "Missing remote size confirmation" });
      else if (Math.abs(f.remoteSizeBytes - f.sizeBytes) > 0.1 * MB && !f.encrypted) {
        rejected.push({ f, reason: `Size mismatch: remote ${formatBytes(f.remoteSizeBytes)} ≠ local ${formatBytes(f.sizeBytes)}` });
      } else verified.push(f);
    }

    const totalReclaim = verified.reduce((s, f) => s + f.sizeBytes, 0);
    $("#safeDeleteBody").innerHTML = `
      <p style="margin:0;font-size:0.88rem">Mode: <strong>${strict ? "Strict (download + SHA-256 verify)" : "Standard (remote record + size match)"}</strong>. Unverified files are strictly blocked from deletion.</p>
      <div class="card card-primary">
        <strong>Verified Ready to Free: ${verified.length} file(s) (${formatBytes(totalReclaim)})</strong>
        <ul style="margin:8px 0 0;padding-left:18px;font-size:0.82rem">
          ${verified.map((f) => `<li>${esc(f.fileName)} (${formatBytes(f.sizeBytes)})</li>`).join("") || "<li>None</li>"}
        </ul>
      </div>
      <div class="card" style="border-color:var(--danger);background:var(--danger-container);color:var(--on-danger-container)">
        <strong>Blocked / Rejected: ${rejected.length} file(s)</strong>
        <ul style="margin:8px 0 0;padding-left:18px;font-size:0.82rem">
          ${rejected.map((r) => `<li><strong>${esc(r.f.fileName)}</strong> — ${esc(r.reason)}</li>`).join("") || "<li>None</li>"}
        </ul>
      </div>
      <div class="row-actions">
        <button type="button" class="btn btn-primary" id="confirmSafeDeleteBtn" ${verified.length ? "" : "disabled"}>Delete Verified Local Copies</button>
        <form method="dialog"><button type="submit" class="btn btn-outline">Cancel</button></form>
      </div>
    `;
    $("#confirmSafeDeleteBtn")?.addEventListener("click", () => {
      verified.forEach((f) => { f.localDeleted = true; });
      $("#safeDeleteDialog").close();
      renderAll();
      toast(`Safely freed ${verified.length} local copies (${formatBytes(totalReclaim)}). Cloud backups intact.`);
    });
    $("#safeDeleteDialog").showModal();
  }

  // ---------- Accounts Manager Modal ----------
  function openAccountsDialog() {
    renderAccountsDialogBody();
    $("#accountsDialog").showModal();
  }

  function renderAccountsDialogBody() {
    const pool = computeDrivePoolSummary(state.accounts);
    $("#accountsBody").innerHTML = `
      <div class="card card-secondary">
        <strong>Google Drive Pool (${pool.accountCount} active)</strong><br>
        <small>Free: ${formatBytes(pool.freeBytes)} • Used: ${formatBytes(pool.usedBytes)} / ${formatBytes(pool.effectiveCapBytes)}</small>
      </div>
      <div class="row-actions">
        <button type="button" class="btn btn-primary btn-sm" id="addDriveAccBtn">+ Google Drive (Demo)</button>
        <button type="button" class="btn btn-outline btn-sm" id="openTgFromAccBtn">+ Telegram BYO</button>
      </div>
      <div class="list-stack">
        ${state.accounts.map((acc, i) => `
          <div class="card" style="padding:12px">
            <div style="display:flex;justify-content:space-between;align-items:center;gap:8px">
              <div>
                <strong>#${i + 1} ${esc(acc.displayName)}</strong>
                <small style="display:block;color:var(--on-surface-variant)">${esc(acc.backendType)} • ${esc(acc.accountIdentifier)}</small>
              </div>
              <button type="button" class="status-badge ${acc.status.toLowerCase()}" style="border:0;cursor:pointer" data-cycle-status="${acc.id}" title="Click to cycle ACTIVE / RATE_LIMITED / AUTH_EXPIRED">
                ${esc(acc.status)} ↻
              </button>
            </div>
            <div style="font-size:0.78rem;margin:6px 0">Used: ${formatBytes(acc.usedBytes)} • App: ${formatBytes(acc.appUsedBytes)} • Cap: ${acc.capBytes ? formatBytes(acc.capBytes) : "Unlimited"}</div>
            <div class="row-actions">
              <button type="button" class="btn btn-outline btn-sm" data-move-up="${acc.id}" ${i === 0 ? "disabled" : ""}>↑ Up</button>
              <button type="button" class="btn btn-outline btn-sm" data-move-down="${acc.id}" ${i === state.accounts.length - 1 ? "disabled" : ""}>↓ Down</button>
              <button type="button" class="btn btn-outline btn-sm" data-toggle-acc="${acc.id}">${acc.isEnabled ? "Disable" : "Enable"}</button>
              ${acc.backendType === "GOOGLE_DRIVE" ? `<button type="button" class="btn btn-danger btn-sm" data-remove-acc="${acc.id}">Remove</button>` : ""}
            </div>
          </div>
        `).join("")}
      </div>
    `;

    $("#addDriveAccBtn").addEventListener("click", () => {
      const idx = state.accounts.filter((a) => a.backendType === "GOOGLE_DRIVE").length + 1;
      state.accounts.push({
        id: nextId++,
        backendType: "GOOGLE_DRIVE",
        displayName: `Google Drive #${idx}`,
        accountIdentifier: `vault${idx}.demo@gmail.com`,
        authMode: "BYO_REFRESH_TOKEN",
        priority: state.accounts.length,
        isEnabled: true,
        status: "ACTIVE",
        usedBytes: 0.4 * GB,
        appUsedBytes: 0.4 * GB,
        totalBytes: 15 * GB,
        capBytes: 14 * GB,
      });
      renderAccountsDialogBody();
      renderAll();
      toast(`Added Google Drive #${idx} (14 GB cap) to pool.`);
    });

    $("#openTgFromAccBtn").addEventListener("click", () => {
      $("#accountsDialog").close();
      openTelegramDialog();
    });

    $$("[data-cycle-status]").forEach((btn) => btn.addEventListener("click", () => {
      const acc = accountById(Number(btn.dataset.cycleStatus));
      const order = ["ACTIVE", "RATE_LIMITED", "AUTH_EXPIRED"];
      acc.status = order[(order.indexOf(acc.status) + 1) % order.length];
      renderAccountsDialogBody();
      renderAll();
      toast(`${acc.displayName} → ${acc.status} (router skips non-ACTIVE accounts).`);
    }));
    $$("[data-toggle-acc]").forEach((btn) => btn.addEventListener("click", () => {
      const acc = accountById(Number(btn.dataset.toggleAcc));
      acc.isEnabled = !acc.isEnabled;
      renderAccountsDialogBody();
      renderAll();
    }));
    $$("[data-move-up]").forEach((btn) => btn.addEventListener("click", () => {
      const i = state.accounts.findIndex((a) => a.id === Number(btn.dataset.moveUp));
      if (i > 0) {
        [state.accounts[i - 1], state.accounts[i]] = [state.accounts[i], state.accounts[i - 1]];
        state.accounts.forEach((a, idx) => { a.priority = idx; });
        renderAccountsDialogBody();
        renderAll();
      }
    }));
    $$("[data-move-down]").forEach((btn) => btn.addEventListener("click", () => {
      const i = state.accounts.findIndex((a) => a.id === Number(btn.dataset.moveDown));
      if (i >= 0 && i < state.accounts.length - 1) {
        [state.accounts[i], state.accounts[i + 1]] = [state.accounts[i + 1], state.accounts[i]];
        state.accounts.forEach((a, idx) => { a.priority = idx; });
        renderAccountsDialogBody();
        renderAll();
      }
    }));
    $$("[data-remove-acc]").forEach((btn) => btn.addEventListener("click", () => {
      state.accounts = state.accounts.filter((a) => a.id !== Number(btn.dataset.removeAcc));
      renderAccountsDialogBody();
      renderAll();
    }));
  }

  // ---------- Telegram BYO Setup Modal ----------
  function openTelegramDialog() {
    $("#telegramBody").innerHTML = `
      <p style="margin:0;font-size:0.86rem;color:var(--on-surface-variant)">
        Demo flow mirroring <code>TelegramSetupDialog.kt</code>. On Android, API ID/Hash are stored encrypted via Android Keystore and connect directly through TDLib MTProto.
      </p>
      <div class="field"><label for="tgApiId">Telegram API ID (my.telegram.org)</label><input id="tgApiId" placeholder="e.g. 12345678" value="${esc(state.settings.telegramApiId)}"></div>
      <div class="field"><label for="tgApiHash">Telegram API Hash</label><input id="tgApiHash" type="password" placeholder="32-char API hash" autocomplete="off"></div>
      <div class="field"><label for="tgChannelSel">Vault Channel</label>
        <select id="tgChannelSel">
          <option value="CloudVault Private Vault">Auto-create: CloudVault Private Vault</option>
          <option value="Existing: Media Archive (Private)">Existing: Media Archive (Private)</option>
          <option value="Existing: Family 4K Vault">Existing: Family 4K Vault</option>
        </select>
      </div>
      <div class="row-actions">
        <button type="button" class="btn btn-primary btn-sm" id="tgSaveBtn">Save Preview Channel</button>
        <form method="dialog"><button type="submit" class="btn btn-outline btn-sm">Close</button></form>
      </div>
    `;
    $("#tgSaveBtn").addEventListener("click", () => {
      state.settings.telegramApiId = $("#tgApiId").value.trim();
      state.settings.telegramChannel = $("#tgChannelSel").value;
      $("#telegramDialog").close();
      toast(`Preview Telegram channel set: ${state.settings.telegramChannel}`);
    });
    $("#telegramDialog").showModal();
  }

  // ---------- Audio Mini-Player (Web Audio Soft Synth Preview) ----------
  function stopTone() {
    try { audioOsc?.stop(); } catch (_) {}
    audioOsc = null;
    if (audioTimer) { clearInterval(audioTimer); audioTimer = null; }
  }

  function stopAudio() {
    stopTone();
    audioState.playing = false;
    audioState.trackId = null;
    audioState.posSec = 0;
    $("#miniPlayer").hidden = true;
  }

  function startTone(freq) {
    stopTone();
    try {
      audioCtx = audioCtx || new (window.AudioContext || window.webkitAudioContext)();
      audioOsc = audioCtx.createOscillator();
      audioGain = audioCtx.createGain();
      audioOsc.type = "sine";
      audioOsc.frequency.value = freq || 261.63;
      audioGain.gain.value = 0.025;
      audioOsc.connect(audioGain).connect(audioCtx.destination);
      audioOsc.start();
    } catch (_) {}
    audioTimer = setInterval(() => {
      const track = state.files.find((f) => f.id === audioState.trackId);
      if (!track || !audioState.playing) return;
      audioState.posSec += 1;
      const totalSec = Math.round((track.durationMs || 60000) / 1000);
      if (audioState.posSec >= totalSec) { nextTrack(); return; }
      syncMiniPlayer(track);
    }, 1000);
  }

  function syncMiniPlayer(track) {
    $("#miniPlayer").hidden = false;
    $("#miniTrackTitle").textContent = track.fileName;
    const totalSec = Math.round((track.durationMs || 60000) / 1000);
    $("#miniTrackMeta").textContent = `${track.artist || "Audio"} • ${formatDuration(audioState.posSec * 1000)} / ${formatDuration(track.durationMs)}`;
    $("#audioPlayPauseBtn").textContent = audioState.playing ? "Pause" : "Play";
    $("#audioSeekSlider").max = String(totalSec);
    $("#audioSeekSlider").value = String(audioState.posSec);
  }

  function toggleTrack(trackId) {
    const track = state.files.find((f) => f.id === trackId);
    if (!track) return;
    if (audioState.trackId === trackId && audioState.playing) {
      audioState.playing = false;
      stopTone();
      syncMiniPlayer(track);
      renderGallery();
      return;
    }
    if (audioState.trackId !== trackId) audioState.posSec = 0;
    audioState.trackId = trackId;
    audioState.playing = true;
    startTone(track.freq);
    syncMiniPlayer(track);
    renderGallery();
  }

  function nextTrack() {
    const list = state.files.filter((f) => f.category === "AUDIO");
    if (!list.length) return;
    const idx = list.findIndex((t) => t.id === audioState.trackId);
    toggleTrack(list[(idx + 1) % list.length].id);
  }

  function prevTrack() {
    const list = state.files.filter((f) => f.category === "AUDIO");
    if (!list.length) return;
    const idx = list.findIndex((t) => t.id === audioState.trackId);
    toggleTrack(list[(idx - 1 + list.length) % list.length].id);
  }

  $("#audioPlayPauseBtn").addEventListener("click", () => { if (audioState.trackId) toggleTrack(audioState.trackId); });
  $("#audioNextBtn").addEventListener("click", nextTrack);
  $("#audioPrevBtn").addEventListener("click", prevTrack);
  $("#audioSeekSlider").addEventListener("input", (e) => {
    audioState.posSec = Number(e.target.value);
    const track = state.files.find((f) => f.id === audioState.trackId);
    if (track) syncMiniPlayer(track);
  });

  // ---------- Render All ----------
  function renderAll() {
    renderRail();
    if (state.activeScreen === "gallery") renderGallery();
    else if (state.activeScreen === "dashboard") renderDashboard();
    else if (state.activeScreen === "queue") renderQueue();
    else if (state.activeScreen === "settings") renderSettings();
  }

  selectGalleryTab("photos");
  renderAll();
})();

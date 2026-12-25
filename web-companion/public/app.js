// CloudVault Live Web Companion — Gallery-First 3-Page Edition with ELI5 Tutorials
(() => {
  const GB = 1024 ** 3;
  const MB = 1024 ** 2;
  const UNLIMITED = 10 ** 15;
  const CHART_COLORS = ["#A9D482", "#E5B95C", "#B7D5DC", "#7AA86E", "#C9963B", "#7FA6B0"];
  const ANDROID_SHA1 = "B6:EF:DB:FD:CC:A5:56:D3:55:88:51:C0:C1:7E:B7:89:E4:11:34:C9";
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

  // Global one-click copy handler for any [data-copy] button
  document.addEventListener("click", (e) => {
    const btn = e.target.closest("[data-copy]");
    if (!btn) return;
    navigator.clipboard?.writeText(btn.dataset.copy)
      .then(() => toast(`Copied: ${btn.dataset.copy.slice(0, 48)}`))
      .catch(() => toast("Could not copy automatically — select text manually."));
  });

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

  // ---------- ELI5 Tutorial HTML Builders (Shared across Cards & Wizards) ----------
  function copyRowHtml(label, value) {
    return `
      <div class="copy-box">
        <div><small style="display:block;color:var(--ink-subtle);font-size:0.66rem;text-transform:uppercase">${esc(label)}</small><code>${esc(value)}</code></div>
        <button type="button" class="btn btn-outline btn-sm" data-copy="${esc(value)}">Copy</button>
      </div>
    `;
  }

  function telegramTutorialHtml() {
    return `
      <div class="teledrive-badge">TeleDrive + Teldrive Style • Runtime Encrypted Keys</div>
      <div class="eli5-note">
        <strong>Imagine you are 5:</strong> Telegram gives you a giant secret locker for free! To open it from CloudVault, you just ask Telegram for your own <strong>Membership Card</strong> (two tiny secrets: <code>API ID</code> and <code>API Hash</code>). Your card stays locked on this computer—nobody else shares it or slows it down.
      </div>
      <ol class="step-list">
        <li class="step-item">
          <span class="step-num mist">1</span>
          <div><strong>Open Telegram's secret card maker &amp; log in</strong> using your phone number (with country code like <code>+91...</code>). Telegram sends a login code inside your Telegram app!
            <br><a class="step-link" href="https://my.telegram.org/auth" target="_blank" rel="noopener noreferrer">Open my.telegram.org/auth ↗</a>
          </div>
        </li>
        <li class="step-item">
          <span class="step-num mist">2</span>
          <div><strong>Click "API development tools"</strong> and fill in anything simple:
            <br>App title: <code>CloudVault</code> &nbsp;•&nbsp; Short name: <code>cloudvault</code> &nbsp;•&nbsp; Platform: <code>Desktop</code>
            <br><a class="step-link" href="https://my.telegram.org/apps" target="_blank" rel="noopener noreferrer">Open my.telegram.org/apps ↗</a>
          </div>
        </li>
        <li class="step-item">
          <span class="step-num mist">3</span>
          <div><strong>Copy two boxes:</strong> the short numbers called <strong>App api_id</strong> and the long letters called <strong>App api_hash</strong>. Paste both into CloudVault — they are encrypted straight onto your laptop (never hardcoded or sent anywhere except Telegram!).</div>
        </li>
        <li class="step-item">
          <span class="step-num mist">4</span>
          <div><strong>Type your phone number → Send Code → enter OTP</strong> (and your 2FA password if you have one turned on).</div>
        </li>
        <li class="step-item">
          <span class="step-num mist">5</span>
          <div><strong>Pick or auto-create a private channel!</strong> Just like Teldrive, CloudVault can create a locked private channel called <code>CloudVault Private Vault</code> automatically so only you can see your backed-up files.</div>
        </li>
      </ol>
    `;
  }

  function driveOAuthTutorialHtml() {
    return `
      <div class="eli5-note">
        <strong>Imagine you are 5:</strong> You want Google Drive to let CloudVault drop your photos inside its own neat box (<code>CloudVault/</code>). So we make a free <strong>VIP Name Tag</strong> at Google, check one box for Google Drive, and tell Google "Hey, these are my own Gmail accounts!"
      </div>
      <ol class="step-list">
        <li class="step-item">
          <span class="step-num">1</span>
          <div><strong>Make a folder (Project)</strong> at Google Cloud and name it <code>CloudVault</code>. (It's free—no credit card needed!)
            <br><a class="step-link" href="https://console.cloud.google.com/projectcreate" target="_blank" rel="noopener noreferrer">Open New Project Page ↗</a>
          </div>
        </li>
        <li class="step-item">
          <span class="step-num">2</span>
          <div><strong>Turn ON the Google Drive switch:</strong> pick your new <code>CloudVault</code> project at the top, then click the blue <strong>Enable</strong> button.
            <br><a class="step-link" href="https://console.cloud.google.com/apis/library/drive.googleapis.com" target="_blank" rel="noopener noreferrer">Open Google Drive API Page ↗</a>
          </div>
        </li>
        <li class="step-item">
          <span class="step-num">3</span>
          <div><strong>Make the app Name Tag (Consent Screen):</strong> click <em>Get Started</em> → App name: <code>CloudVault</code> → pick your Gmail → choose <strong>External</strong> → Save.
            <br><a class="step-link" href="https://console.cloud.google.com/auth/overview" target="_blank" rel="noopener noreferrer">Open Google Auth Overview ↗</a>
          </div>
        </li>
        <li class="step-item">
          <span class="step-num">4</span>
          <div><strong>Add your Gmail(s) to the Guest List:</strong> under <strong>Test users</strong>, click <strong>+ Add users</strong> and type EVERY Gmail account you want to connect!
            <br><a class="step-link" href="https://console.cloud.google.com/auth/audience" target="_blank" rel="noopener noreferrer">Open Audience / Test Users ↗</a>
          </div>
        </li>
        <li class="step-item">
          <span class="step-num">5</span>
          <div><strong>Create a "Web application" Client</strong> and paste this exact <strong>Authorized redirect URI</strong> below, then copy the <strong>Client ID</strong> &amp; <strong>Client Secret</strong> into CloudVault!
            <br><a class="step-link" href="https://console.cloud.google.com/auth/clients" target="_blank" rel="noopener noreferrer">Open OAuth Clients Page ↗</a>
            ${copyRowHtml("Laptop Redirect URI (paste this exact line)", redirectUri())}
          </div>
        </li>
      </ol>
      <details style="margin-top:10px;font-size:0.78rem;color:var(--ink-muted)">
        <summary style="cursor:pointer;color:var(--ink)">Phone App Tip (for later when installing the APK)</summary>
        ${copyRowHtml("Android Package Name", "com.cloudvault.app")}
        ${copyRowHtml("Debug Keystore SHA-1", ANDROID_SHA1)}
      </details>
    `;
  }

  function refreshTokenTutorialHtml() {
    return `
      <div class="eli5-note">
        <strong>Imagine you are 5:</strong> Normal Google logins expire after 1 hour. A <strong>Refresh Token</strong> is like a <strong>spare house key</strong> (it starts with <code>1//...</code>) so CloudVault can quietly unlock your Google Drive anytime without bothering you!
      </div>
      <ol class="step-list">
        <li class="step-item">
          <span class="step-num amber">1</span>
          <div><strong>First add Playground's address</strong> inside your Web OAuth client's <em>Authorized redirect URIs</em> (one click below).
            <br><a class="step-link" href="https://console.cloud.google.com/auth/clients" target="_blank" rel="noopener noreferrer">Open OAuth Clients ↗</a>
            ${copyRowHtml("Add this Redirect URI in Google Cloud", OAUTH_PLAYGROUND_URI)}
          </div>
        </li>
        <li class="step-item">
          <span class="step-num amber">2</span>
          <div><strong>Open Google OAuth Playground</strong>, click the <strong>⚙ Gear icon</strong> (top right), check <strong>"Use your own OAuth credentials"</strong>, and paste your Web <strong>Client ID</strong> &amp; <strong>Client Secret</strong>.
            <br><a class="step-link" href="https://developers.google.com/oauthplayground/" target="_blank" rel="noopener noreferrer">Open OAuth 2.0 Playground ↗</a>
          </div>
        </li>
        <li class="step-item">
          <span class="step-num amber">3</span>
          <div><strong>On the left side</strong> ("Input your own scopes"), paste this exact box and click <strong>Authorize APIs</strong> → pick your Gmail → click Allow.
            ${copyRowHtml("Drive Scope (paste this)", DRIVE_SCOPE)}
          </div>
        </li>
        <li class="step-item">
          <span class="step-num amber">4</span>
          <div><strong>Click "Exchange authorization code for tokens"</strong>, then copy the <strong>Refresh token</strong> (starts with <code>1//</code>) and paste it here!</div>
        </li>
      </ol>
    `;
  }

  // ---------- 3-Page Navigation: 1. Gallery, 2. Dashboard, 3. Settings ----------
  function switchPage(name) {
    activePage = name;
    $$(".page").forEach((p) => { p.hidden = p.id !== `page-${name}`; });
    $$(".top-nav-item[data-page]").forEach((b) => {
      if (b.dataset.page === name) b.setAttribute("aria-current", "page");
      else b.removeAttribute("aria-current");
    });
    const titles = {
      gallery: "The Vault of Infinite",
      dashboard: "Storage Snapshot & Queue",
      settings: "Setup Tutorials & Security",
    };
    $("#portalPageTitle").textContent = titles[name] || "CloudVault";
    window.scrollTo({ top: 0, behavior: "instant" });
    renderAll();
  }

  $$("[data-page]").forEach((b) => b.addEventListener("click", () => switchPage(b.dataset.page)));
  $("#galleryTutorialBtn").addEventListener("click", () => switchPage("settings"));
  $("#headerAccountsBtn").addEventListener("click", openAccountsDialog);
  $("#openAccountsBtn").addEventListener("click", openAccountsDialog);

  // ---------- Gallery Sub-Tabs ----------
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

  // ---------- Uploads ----------
  async function uploadFiles(fileList) {
    if (!fileList?.length) return;
    const fd = new FormData();
    for (const f of fileList) fd.append("files", f);
    toast(`Uploading ${fileList.length} file(s)...`);
    try {
      const res = await api("/api/files/upload", { method: "POST", body: fd });
      const dupes = res.results.filter((r) => r.duplicate).length;
      toast(`Added ${res.results.length - dupes} file(s)${dupes ? `, skipped ${dupes} duplicate(s)` : ""}.`);
      await refreshState();
    } catch (err) { toast(`Upload error: ${err.message}`); }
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
      toast(`Scanned ${res.scanned}: added ${res.added}, dupes ${res.duplicates}${res.errors?.length ? ` (${res.errors.length} warning)` : ""}.`);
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

  function accountById(id) { return appState.accounts.find((a) => a.id === id) || null; }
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

  function renderBannerStrip() {
    const p = appState.drivePoolSummary || { accountCount: 0, freeBytes: 0 };
    const uploaded = appState.files.filter((f) => f.status === "UPLOADED");
    const totalStored = appState.accounts.reduce((s, acc) => {
      const fileSum = uploaded.filter((f) => f.targetAccountId === acc.id).reduce((x, f) => x + f.sizeBytes, 0);
      return s + Math.max(acc.appUsedBytes || 0, fileSum);
    }, 0);
    $("#stripStrategy").textContent = appState.settings.routingStrategy || "SMART_TIERED";
    $("#stripPool").textContent = p.accountCount ? `${p.accountCount} • ${formatBytes(p.freeBytes)} free` : "0 linked";
    $("#stripTotal").textContent = formatBytes(totalStored);

    const activeQ = appState.files.filter((f) => f.status !== "UPLOADED").length;
    const badge = $("#navQueueCount");
    badge.textContent = String(activeQ);
    badge.hidden = activeQ === 0;
  }

  // ---------- 3 Tutorial Cards Strip Helper ----------
  function renderTutorialCardsHtml() {
    return `
      <div class="grid-3">
        <div class="card card-hero">
          <h3>1. Google Drive (OAuth)</h3>
          <p style="margin:0 0 10px;color:var(--ink-muted);font-size:0.84rem">Easiest way! Click once to sign in to 1, 2, or 10 Gmail accounts and pool their free space.</p>
          <div class="row-actions">
            <button type="button" class="btn btn-accent btn-sm" data-open-drive-oauth>Open Guide &amp; Connect →</button>
          </div>
        </div>
        <div class="card card-pool">
          <h3>2. Google Drive (Refresh Token)</h3>
          <p style="margin:0 0 10px;color:var(--ink-muted);font-size:0.84rem">Advanced "spare key" method using Google OAuth Playground so uploads never expire.</p>
          <div class="row-actions">
            <button type="button" class="btn btn-amber btn-sm" data-open-byo-drive>Open Guide &amp; Paste Key →</button>
          </div>
        </div>
        <div class="card card-tg">
          <h3>3. Telegram Unlimited Vault</h3>
          <p style="margin:0 0 10px;color:var(--ink-muted);font-size:0.84rem">TeleDrive/Teldrive-style private channel storage using your own free <code>API ID</code> &amp; <code>API Hash</code>.</p>
          <div class="row-actions">
            <button type="button" class="btn btn-mist btn-sm" data-open-tg-wizard>Open Guide &amp; Connect →</button>
          </div>
        </div>
      </div>
    `;
  }

  function wireTutorialCardButtons(root = document) {
    $$("[data-open-drive-oauth]", root).forEach((b) => b.addEventListener("click", openDriveOAuthDialog));
    $$("[data-open-byo-drive]", root).forEach((b) => b.addEventListener("click", openByoDriveDialog));
    $$("[data-open-tg-wizard]", root).forEach((b) => b.addEventListener("click", openTelegramAuthDialog));
  }

  // ---------- PAGE 1: GALLERY ----------
  function renderGallery() {
    const visual = appState.files.filter((f) => f.category === "IMAGE" || f.category === "VIDEO");
    const audio = appState.files.filter((f) => f.category === "AUDIO");
    const docs = appState.files.filter((f) => f.category === "DOCUMENT");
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
          <h3>${appState.accounts.length ? "Drop your first file to see it appear here" : "Pick one of the 3 easy guides below to connect storage"}</h3>
          <p>${appState.accounts.length
            ? "Uploads are SHA-256 deduplicated, optionally encrypted with AES-256-GCM, and streamed instantly with HTTP 206 Range."
            : "Every guide explains the steps like you're 5 years old, with direct links to the exact Google & Telegram pages."}</p>
          <div class="row-actions">
            <button type="button" class="btn btn-primary" id="emptyUploadBtn">+ Upload Files</button>
            <button type="button" class="btn btn-outline" id="emptyAccBtn">Connected Accounts</button>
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
    }).join("") : `<div class="card empty-state"><p>No music/audio files yet. Drop any MP3, FLAC, M4A, or WAV above.</p></div>`;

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
    }).join("") : `<div class="card empty-state"><p>No documents yet. Drop any PDF, ZIP, APK, or RAW file above.</p></div>`;

    $$("[data-open-id]").forEach((el) => el.addEventListener("click", () => openViewer(Number(el.dataset.openId))));

    // Show quick-start tutorial cards neatly below Gallery
    $("#galleryQuickStart").innerHTML = `
      <div style="display:flex;justify-content:space-between;align-items:baseline;margin-bottom:10px">
        <p class="section-eyebrow" style="margin:0">QUICK CONNECT WIZARDS (ALL 3 METHODS)</p>
        <button type="button" class="btn btn-outline btn-sm" id="viewAllGuidesBtn">Read Full Tutorials in Settings</button>
      </div>
      ${renderTutorialCardsHtml()}
    `;
    wireTutorialCardButtons($("#galleryQuickStart"));
    $("#viewAllGuidesBtn").addEventListener("click", () => switchPage("settings"));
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
      toast("Removed from index.");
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

  // ---------- PAGE 2: DASHBOARD (Capacity + Sync Queue + Connected Accounts + Quick Guides) ----------
  function renderDashboard() {
    const s = appState.settings;
    const uploaded = appState.files.filter((f) => f.status === "UPLOADED");
    const pending = appState.files.filter((f) => f.status === "PENDING").length;
    const uploading = appState.files.filter((f) => f.status === "UPLOADING").length;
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
    const snapTime = s.lastSnapshotAtMillis ? new Date(s.lastSnapshotAtMillis).toLocaleString() : "Never";

    $("#dashboardContainer").innerHTML = `
      <div class="grid-2">
        <div class="card card-hero">
          <div style="font-size:0.72rem;letter-spacing:0.12em;color:var(--accent);font-weight:600">TOTAL STORED VIA CLOUDVAULT</div>
          <div class="kpi-num">${formatBytes(totalStored)}</div>
          <div class="kpi-meta"><span>Uploaded: ${uploaded.length}</span><span>Pending: ${pending}</span><span>Uploading: ${uploading}</span><span>Failed: ${failed}</span></div>
          <div class="row-actions">
            <button type="button" class="btn btn-primary btn-sm" id="freeSpaceBtn" ${reclaimable.length ? "" : "disabled"}>Free Up Space (${formatBytes(reclaimBytes)})</button>
            <button type="button" class="btn btn-outline btn-sm" id="qSnapCloudBtn">Backup Index to Cloud</button>
            <a class="btn btn-outline btn-sm" href="/api/snapshots/export">Download .enc.json</a>
          </div>
          <small style="display:block;color:var(--ink-subtle);margin-top:8px">Last encrypted DB snapshot: ${esc(snapTime)}</small>
        </div>
        <div class="card card-pool">
          <div style="display:flex;justify-content:space-between;align-items:baseline">
            <span style="font-size:0.72rem;letter-spacing:0.12em;color:var(--amber);font-weight:600">GOOGLE DRIVE POOL (${pool.accountCount})</span>
            <span style="font-size:0.85rem;color:var(--amber);font-weight:600">${poolPct}% used</span>
          </div>
          <div class="kpi-num">${pool.accountCount ? formatBytes(pool.freeBytes) : "—"}</div>
          <div class="kpi-meta"><span>${pool.accountCount ? `Free of ${formatBytes(pool.effectiveCapBytes)} capped space` : "No Google Drive accounts linked yet"}</span></div>
          <div class="progress-bar"><div class="progress-fill ${poolPct >= s.driveOverflowPercent ? "danger" : "warn"}" style="width:${poolPct}%"></div></div>
        </div>
      </div>

      ${perAcc.length ? `
        <div class="card">
          <h3>Per-Account Storage Breakdown</h3>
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
              <div style="display:flex;justify-content:space-between;align-items:center;gap:8px;margin-bottom:4px">
                <strong>${esc(acc.displayName)}</strong>
                <span class="status-badge ${acc.status.toLowerCase()}">${esc(acc.status)}</span>
              </div>
              <small style="display:block;color:var(--ink-subtle);margin-bottom:8px">Priority #${acc.priority + 1} • ${esc(acc.accountIdentifier)}</small>
              <div style="font-size:0.84rem;margin-bottom:6px">App stored: <strong>${formatBytes(acc.appUsedBytes)}</strong></div>
              ${isUnlim
                ? `<small style="color:var(--mist);font-weight:600">Unlimited MTProto vault • Ch: ${esc(acc.channelId || "unselected")}</small>`
                : `<small style="display:block;color:var(--ink-muted);margin-bottom:6px">Real Drive: ${formatBytes(acc.usedBytes)} / ${formatBytes(acc.totalBytes)}</small>
                   <div class="progress-bar"><div class="progress-fill ${pct >= 90 ? "danger" : pct >= 75 ? "warn" : ""}" style="width:${pct}%"></div></div>`}
            </div>
          `;
        }).join("")}
      </div>

      <!-- Integrated Sync Queue -->
      <div class="card">
        <div style="display:flex;flex-wrap:wrap;justify-content:space-between;align-items:center;gap:10px;margin-bottom:12px">
          <div>
            <h3>Sync Queue &amp; Activity (${s.pauseAllUploads ? "PAUSED" : "ACTIVE"} • ${s.maxConcurrentUploads} parallel)</h3>
            <small style="color:var(--ink-muted)">Failed uploads automatically wait using exponential backoff &amp; FLOOD_WAIT timers.</small>
          </div>
          <div class="row-actions">
            <button type="button" class="btn btn-primary btn-sm" id="qRunBtn">Upload Now</button>
            <button type="button" class="btn btn-outline btn-sm" id="qPauseBtn">${s.pauseAllUploads ? "Resume" : "Pause All"}</button>
            ${failed ? `<button type="button" class="btn btn-danger btn-sm" id="qRetryAllBtn">Retry Failed (${failed})</button>` : ""}
          </div>
        </div>
        <div class="list-stack">
          ${appState.files.map((f) => {
            const pct = f.status === "UPLOADED" ? 100 : f.sizeBytes ? Math.round(((f.bytesUploaded || 0) / f.sizeBytes) * 100) : 0;
            return `
              <div class="list-card" style="flex-direction:column;align-items:stretch;gap:7px">
                <div style="display:flex;justify-content:space-between;align-items:center;gap:8px">
                  <strong>${esc(f.fileName)}</strong>
                  <span class="status-badge ${f.status.toLowerCase()}">${esc(f.status)}</span>
                </div>
                <small style="color:var(--ink-muted)">${formatBytes(f.sizeBytes)} • ${f.status === "UPLOADED" ? `Stored on ${esc(accountById(f.targetAccountId)?.displayName || f.primaryProvider)}` : `${pct}%`}</small>
                ${f.status !== "UPLOADED" ? `<div class="progress-bar"><div class="progress-fill ${f.status === "FAILED" ? "danger" : ""}" style="width:${pct}%"></div></div>` : ""}
                ${f.status === "FAILED" ? `<div style="display:flex;justify-content:space-between;font-size:0.78rem;color:var(--danger)"><span>Retry #${f.retryCount || 1} • ${esc(f.lastError || "Error")}</span><button type="button" class="btn btn-outline btn-sm" data-retry-id="${f.id}">Retry</button></div>` : ""}
              </div>
            `;
          }).join("") || `<p style="margin:0;color:var(--ink-muted);font-size:0.86rem">Queue is empty. Drop files in Gallery to start uploading.</p>`}
        </div>
      </div>

      ${renderTutorialCardsHtml()}
    `;

    wireTutorialCardButtons($("#dashboardContainer"));
    $("#freeSpaceBtn")?.addEventListener("click", openSafeDeleteDialog);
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

  // ---------- PAGE 3: SETTINGS (3 Full ELI5 Tutorials + Credentials + Routing + Security) ----------
  function renderSettings() {
    const s = appState.settings;
    $("#settingsContainer").innerHTML = `
      <!-- All 3 Complete Step-by-Step ELI5 Tutorials -->
      <div class="grid-3">
        <div class="card card-hero">
          <h3>Tutorial 1 — Google Drive (OAuth)</h3>
          ${driveOAuthTutorialHtml()}
          <div class="row-actions" style="margin-top:14px">
            <button type="button" class="btn btn-accent btn-sm" data-open-drive-oauth>Open Interactive Wizard →</button>
          </div>
        </div>
        <div class="card card-pool">
          <h3>Tutorial 2 — Refresh Token (Spare Key)</h3>
          ${refreshTokenTutorialHtml()}
          <div class="row-actions" style="margin-top:14px">
            <button type="button" class="btn btn-amber btn-sm" data-open-byo-drive>Open Interactive Wizard →</button>
          </div>
        </div>
        <div class="card card-tg">
          <h3>Tutorial 3 — Telegram Vault (MTProto)</h3>
          ${telegramTutorialHtml()}
          <div class="row-actions" style="margin-top:14px">
            <button type="button" class="btn btn-mist btn-sm" data-open-tg-wizard>Open Interactive Wizard →</button>
          </div>
        </div>
      </div>

      <!-- Credentials Form -->
      <div class="card">
        <h3>Save Your API Credentials (Encrypted Locally)</h3>
        <p style="margin:0 0 8px;color:var(--ink-muted);font-size:0.84rem">Saved encrypted inside <code>web-companion/data/cloudvault.sqlite</code> using AES-256-GCM. Never sent anywhere except Google &amp; Telegram.</p>
        <div class="grid-2">
          <div class="field"><label for="setGCid">Google Web Client ID</label><input id="setGCid" value="${esc(s.googleClientId || "")}" placeholder="...apps.googleusercontent.com"></div>
          <div class="field"><label for="setGSec">Google Client Secret ${s.googleClientSecretConfigured ? "(saved ✓)" : ""}</label><input id="setGSec" type="password" placeholder="${s.googleClientSecretConfigured ? "Leave blank to keep saved" : "GOCSPX-..."}"></div>
        </div>
        <div class="grid-2">
          <div class="field"><label for="setTgId">Telegram API ID (numbers only)</label><input id="setTgId" type="number" value="${s.telegramApiId || ""}" placeholder="12345678"></div>
          <div class="field"><label for="setTgHash">Telegram API Hash ${s.telegramApiHashConfigured ? "(saved ✓)" : ""}</label><input id="setTgHash" type="password" placeholder="${s.telegramApiHashConfigured ? "Leave blank to keep saved" : "32-char hash"}"></div>
        </div>
        <div class="row-actions" style="margin-top:14px">
          <button type="button" class="btn btn-primary btn-sm" id="saveCredsBtn">Save Credentials</button>
          <a class="btn btn-accent btn-sm" href="/api/auth/google/start">+ Connect Google Drive Now</a>
          <button type="button" class="btn btn-mist btn-sm" data-open-tg-wizard>+ Connect Telegram Now</button>
        </div>
      </div>

      <!-- Routing & Security -->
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

    wireTutorialCardButtons($("#settingsContainer"));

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
      toast("Credentials saved & encrypted locally!");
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
      toast(`Scan complete: ${res.added} added, ${res.duplicates} dupes skipped.`);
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

  // ---------- MODAL 0: Connected Storage Accounts (with Tutorial Triggers!) ----------
  function openAccountsDialog() {
    renderAccountsBody();
    $("#accountsDialog").showModal();
  }

  function renderAccountsBody() {
    const p = appState.drivePoolSummary;
    $("#accountsBody").innerHTML = `
      ${p.accountCount ? `<div class="card card-pool"><strong>Drive Pool (${p.accountCount})</strong> — Free: ${formatBytes(p.freeBytes)} • Used: ${formatBytes(p.usedBytes)} / ${formatBytes(p.effectiveCapBytes)}</div>` : ""}
      <div class="grid-3">
        <button type="button" class="btn btn-accent" id="accDriveOAuthBtn">+ Google Drive (OAuth + Guide)</button>
        <button type="button" class="btn btn-amber" id="accByoDriveBtn">+ Refresh Token (Guide)</button>
        <button type="button" class="btn btn-mist" id="accTgBtn">+ Telegram Vault (Guide)</button>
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
              ${acc.backendType === "TELEGRAM" ? `<button type="button" class="btn btn-mist btn-sm" data-tg-channels="${acc.id}">Pick/Create Channel</button>` : ""}
              <button type="button" class="btn btn-outline btn-sm" data-toggle-acc="${acc.id}">${acc.isEnabled ? "Disable" : "Enable"}</button>
              <button type="button" class="btn btn-outline btn-sm" data-up-acc="${acc.id}" ${i === 0 ? "disabled" : ""}>↑</button>
              <button type="button" class="btn btn-outline btn-sm" data-down-acc="${acc.id}" ${i === appState.accounts.length - 1 ? "disabled" : ""}>↓</button>
              <button type="button" class="btn btn-danger btn-sm" data-del-acc="${acc.id}">Remove</button>
            </div>
          </div>
        `).join("") || `<div class="eli5-note"><strong>New here?</strong> Click any of the 3 colored buttons above — every button opens a 5-year-old-friendly step-by-step guide with direct links right next to the boxes!</div>`}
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

  // ---------- MODAL 1: Google Drive OAuth Wizard (Side-by-Side Guide + Form) ----------
  function openDriveOAuthDialog() {
    const s = appState.settings;
    $("#driveOAuthBody").innerHTML = `
      <div class="tutorial-split">
        <div class="card">${driveOAuthTutorialHtml()}</div>
        <div class="card card-hero" style="align-self:start">
          <h3>Paste Your Client Keys &amp; Sign In</h3>
          <div class="field"><label for="doCid">Web Client ID</label><input id="doCid" value="${esc(s.googleClientId || "")}" placeholder="...apps.googleusercontent.com"></div>
          <div class="field"><label for="doSec">Web Client Secret ${s.googleClientSecretConfigured ? "(saved ✓)" : ""}</label><input id="doSec" type="password" placeholder="${s.googleClientSecretConfigured ? "Leave blank to keep saved" : "GOCSPX-..."}"></div>
          <div class="row-actions" style="margin-top:14px">
            <button type="button" class="btn btn-accent" id="doSaveAndGoBtn">Save &amp; Sign In with Google →</button>
            <button type="button" class="btn btn-outline btn-sm" id="doSwitchRtBtn">Use Refresh Token Instead</button>
          </div>
          <small style="display:block;color:var(--ink-muted);margin-top:10px">You can repeat Sign In for as many Gmail accounts as you like — CloudVault pools them all automatically!</small>
        </div>
      </div>
    `;
    $("#doSaveAndGoBtn").addEventListener("click", async () => {
      try {
        await api("/api/settings", {
          method: "PATCH",
          body: JSON.stringify({
            googleClientId: $("#doCid").value.trim(),
            googleClientSecret: $("#doSec").value.trim() || undefined,
          }),
        });
        location.href = "/api/auth/google/start";
      } catch (err) { toast(err.message); }
    });
    $("#doSwitchRtBtn").addEventListener("click", () => { $("#driveOAuthDialog").close(); openByoDriveDialog(); });
    $("#driveOAuthDialog").showModal();
  }

  // ---------- MODAL 2: Google Drive BYO Refresh Token Wizard ----------
  function openByoDriveDialog() {
    $("#byoDriveBody").innerHTML = `
      <div class="tutorial-split">
        <div class="card">${refreshTokenTutorialHtml()}</div>
        <div class="card card-pool" style="align-self:start">
          <h3>Paste Your Spare Key (Refresh Token)</h3>
          <div class="field"><label for="byoEmail">Google Email (optional — auto-detected)</label><input id="byoEmail" placeholder="you@gmail.com"></div>
          <div class="field"><label for="byoCid">OAuth Client ID (blank = use saved)</label><input id="byoCid"></div>
          <div class="field"><label for="byoSec">OAuth Client Secret (blank = use saved)</label><input id="byoSec" type="password"></div>
          <div class="field"><label for="byoRt">Refresh Token (starts with 1//)</label><input id="byoRt" type="password" placeholder="1//0g..."></div>
          <div class="field"><label for="byoCap">App Cap (GB, default 14)</label><input id="byoCap" type="number" value="14"></div>
          <button type="button" class="btn btn-amber" style="margin-top:12px" id="byoSubmitBtn">Verify &amp; Link Account</button>
        </div>
      </div>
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

  // ---------- MODAL 3: Telegram MTProto Wizard (TeleDrive + Teldrive Style) ----------
  function openTelegramAuthDialog() {
    tgAuthToken = null;
    tgNeedsPassword = false;
    $("#telegramTitle").textContent = "Connect Telegram Vault (Step-by-Step)";
    $("#telegramBody").innerHTML = `
      <div class="tutorial-split">
        <div class="card">${telegramTutorialHtml()}</div>
        <div class="card card-tg" style="align-self:start">
          <h3>Enter Your Membership Card &amp; Log In</h3>
          <div class="field"><label for="tgApiId">API ID (numbers only)</label><input id="tgApiId" type="number" value="${appState.settings.telegramApiId || ""}" placeholder="12345678"></div>
          <div class="field"><label for="tgApiHash">API Hash ${appState.settings.telegramApiHashConfigured ? "(saved — blank keeps it)" : ""}</label><input id="tgApiHash" type="password" placeholder="32-char code"></div>
          <div class="field"><label for="tgPhone">Phone Number (with country code)</label><input id="tgPhone" placeholder="+919876543210"></div>
          <button type="button" class="btn btn-mist" style="margin-top:12px" id="tgSendCodeBtn">Send Login Code</button>
          <div id="tgOtpWrap" hidden style="display:flex;flex-direction:column;gap:8px;margin-top:12px;padding-top:12px;border-top:1px solid var(--line)">
            <div class="field"><label for="tgOtp">Login Code (check Telegram app / SMS)</label><input id="tgOtp" placeholder="12345"></div>
            <div class="field" id="tg2faWrap" hidden><label for="tg2fa">2FA Cloud Password</label><input id="tg2fa" type="password"></div>
            <button type="button" class="btn btn-accent" id="tgVerifyBtn">Sign In &amp; Pick Channel →</button>
          </div>
        </div>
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
        toast(res.isCodeViaApp ? "Code sent inside your Telegram app!" : "Code sent via SMS!");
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
          toast("2FA is on — type your Telegram cloud password.");
          return;
        }
        toast(`Connected ${res.account.displayName}! Pick or create your vault channel.`);
        await refreshState();
        openTelegramChannelsDialog(res.account.id);
      } catch (err) { toast(err.message); }
    });
    $("#telegramDialog").showModal();
  }

  async function openTelegramChannelsDialog(accountId) {
    $("#telegramTitle").textContent = "Step 5 — Pick or Create Your Private Channel";
    $("#telegramBody").innerHTML = `<p style="color:var(--ink-muted)">Loading your Telegram channels...</p>`;
    if (!$("#telegramDialog").open) $("#telegramDialog").showModal();
    try {
      const { channels } = await api(`/api/accounts/${accountId}/telegram/channels`);
      $("#telegramBody").innerHTML = `
        <div class="eli5-note"><strong>Just like Teldrive:</strong> CloudVault saves your files as private messages inside one channel that only you can open. Click <strong>Create Private Channel</strong> for the easiest setup!</div>
        <div class="row-actions">
          <input id="newChName" value="CloudVault Private Vault" style="flex:1;padding:8px 10px;border-radius:6px;border:1px solid var(--line-strong);background:var(--bg);color:var(--ink)">
          <button type="button" class="btn btn-mist btn-sm" id="createChBtn">+ Auto-Create Private Channel</button>
        </div>
        <div class="list-stack">
          ${channels.map((ch) => `
            <div class="list-card">
              <div class="list-card-meta"><strong>${esc(ch.title)}</strong><small>ID: ${esc(ch.channelId)} • ${ch.isBroadcast ? "Channel" : "Supergroup"}</small></div>
              <button type="button" class="btn btn-outline btn-sm" data-pick-ch="${esc(ch.channelId)}" data-pick-hash="${esc(ch.accessHash)}">Use This Channel</button>
            </div>
          `).join("") || `<p style="color:var(--ink-muted)">No existing channels found — click Auto-Create above!</p>`}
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
    renderBannerStrip();
    if (activePage === "gallery") renderGallery();
    else if (activePage === "dashboard") renderDashboard();
    else if (activePage === "settings") {
      if (!$("#page-settings").contains(document.activeElement)) renderSettings();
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

const MAX_THUMBNAIL_PREVIEWS = 60;

const MODE_GUIDANCE = {
  offline_direct:
    "Offline Direct mode: cloud & Cloudflare Tunnel disabled. Connect phone to your laptop Wi-Fi Hotspot (192.168.137.x), then scan the QR or connect from Android.",
  local_network:
    "Local Wi-Fi mode: direct lossless transfers over the same router without cloud relay.",
  remote_tunnel:
    "Remote Tunnel mode: encrypted HTTPS access across networks via Cloudflare Tunnel (Upload PIN required).",
};

const state = {
  info: null,
  mode: null,
  selectedUrl: null,
  activePair: null,
  queue: [],
  activeUploads: 0,
  maxConcurrency: 2,
  pollTimer: null,
  infoRefreshTimer: null,
  configDirty: false,
  ws: null,
};

const el = {
  connStatus: document.getElementById("connStatus"),
  connStatusText: document.getElementById("connStatusText"),
  modeBadge: document.getElementById("modeBadge"),
  mobileView: document.getElementById("mobileView"),
  laptopView: document.getElementById("laptopView"),
  dropZone: document.getElementById("dropZone"),
  mobileSaveDir: document.getElementById("mobileSaveDir"),
  mobileModeText: document.getElementById("mobileModeText"),
  pinCard: document.getElementById("pinCard"),
  mobilePinInput: document.getElementById("mobilePinInput"),
  unlockPinBtn: document.getElementById("unlockPinBtn"),
  pickAllBtn: document.getElementById("pickAllBtn"),
  pickImagesBtn: document.getElementById("pickImagesBtn"),
  pickRawBtn: document.getElementById("pickRawBtn"),
  batchLimitsText: document.getElementById("batchLimitsText"),
  mobileAlert: document.getElementById("mobileAlert"),
  fileInputAll: document.getElementById("fileInputAll"),
  fileInputImages: document.getElementById("fileInputImages"),
  fileInputRaw: document.getElementById("fileInputRaw"),
  queueCard: document.getElementById("queueCard"),
  queueSummary: document.getElementById("queueSummary"),
  overallProgressFill: document.getElementById("overallProgressFill"),
  queueList: document.getElementById("queueList"),
  retryFailedBtn: document.getElementById("retryFailedBtn"),
  clearDoneBtn: document.getElementById("clearDoneBtn"),
  inboxCard: document.getElementById("inboxCard"),
  inboxSummary: document.getElementById("inboxSummary"),
  refreshInboxBtn: document.getElementById("refreshInboxBtn"),
  inboxAuthNotice: document.getElementById("inboxAuthNotice"),
  inboxList: document.getElementById("inboxList"),
  inboxEmpty: document.getElementById("inboxEmpty"),
  mobileClipboardInput: document.getElementById("mobileClipboardInput"),
  mobileClipboardSendBtn: document.getElementById("mobileClipboardSendBtn"),
  mobileClipboardRefreshBtn: document.getElementById("mobileClipboardRefreshBtn"),
  mobileClipboardList: document.getElementById("mobileClipboardList"),

  connectSubtitle: document.getElementById("connectSubtitle"),
  modeButtons: Array.from(document.querySelectorAll(".segment-btn[data-mode]")),
  modeGuidance: document.getElementById("modeGuidance"),
  qrImage: document.getElementById("qrImage"),
  pairConfirmBox: document.getElementById("pairConfirmBox"),
  pairConfirmDigits: document.getElementById("pairConfirmDigits"),
  startPairBtn: document.getElementById("startPairBtn"),
  showBrowserQrBtn: document.getElementById("showBrowserQrBtn"),
  pendingPairingsList: document.getElementById("pendingPairingsList"),
  lanUrlInput: document.getElementById("lanUrlInput"),
  copyUrlBtn: document.getElementById("copyUrlBtn"),
  networkSelectGroup: document.getElementById("networkSelectGroup"),
  networkSelect: document.getElementById("networkSelect"),
  tunnelBox: document.getElementById("tunnelBox"),
  tunnelStatus: document.getElementById("tunnelStatus"),
  tunnelToggleBtn: document.getElementById("tunnelToggleBtn"),
  tunnelAlert: document.getElementById("tunnelAlert"),
  remoteConfigNotice: document.getElementById("remoteConfigNotice"),
  configForm: document.getElementById("configForm"),
  saveDirInput: document.getElementById("saveDirInput"),
  organizeByCategoryInput: document.getElementById("organizeByCategoryInput"),
  organizeByDateInput: document.getElementById("organizeByDateInput"),
  deviceNameInput: document.getElementById("deviceNameInput"),
  pinConfigInput: document.getElementById("pinConfigInput"),
  maxBatchInput: document.getElementById("maxBatchInput"),
  maxFileMbInput: document.getElementById("maxFileMbInput"),
  chunkSizeSelect: document.getElementById("chunkSizeSelect"),
  autoAcceptInput: document.getElementById("autoAcceptInput"),
  saveConfigBtn: document.getElementById("saveConfigBtn"),
  openFolderBtn: document.getElementById("openFolderBtn"),
  configAlert: document.getElementById("configAlert"),
  statsSaveDir: document.getElementById("statsSaveDir"),
  statFileCount: document.getElementById("statFileCount"),
  statTotalBytes: document.getElementById("statTotalBytes"),
  statDiskFree: document.getElementById("statDiskFree"),
  statSessionUploads: document.getElementById("statSessionUploads"),
  pendingApprovalsCard: document.getElementById("pendingApprovalsCard"),
  pendingApprovalsList: document.getElementById("pendingApprovalsList"),
  discoverySummary: document.getElementById("discoverySummary"),
  refreshDevicesBtn: document.getElementById("refreshDevicesBtn"),
  nearbyDevicesList: document.getElementById("nearbyDevicesList"),
  trustedDevicesList: document.getElementById("trustedDevicesList"),
  devicesEmpty: document.getElementById("devicesEmpty"),
  clipboardInput: document.getElementById("clipboardInput"),
  clipboardSendBtn: document.getElementById("clipboardSendBtn"),
  refreshClipboardBtn: document.getElementById("refreshClipboardBtn"),
  clearClipboardBtn: document.getElementById("clearClipboardBtn"),
  clipboardList: document.getElementById("clipboardList"),
  serverTransfersCard: document.getElementById("serverTransfersCard"),
  serverTransfersList: document.getElementById("serverTransfersList"),

  laptopDropZone: document.getElementById("laptopDropZone"),
  laptopPickBtn: document.getElementById("laptopPickBtn"),
  laptopFileInput: document.getElementById("laptopFileInput"),
  clearOutboxBtn: document.getElementById("clearOutboxBtn"),
  outboxProgressWrap: document.getElementById("outboxProgressWrap"),
  outboxProgressFill: document.getElementById("outboxProgressFill"),
  outboxAlert: document.getElementById("outboxAlert"),
  outboxList: document.getElementById("outboxList"),
  outboxEmpty: document.getElementById("outboxEmpty"),
  recentFilesBody: document.getElementById("recentFilesBody"),
};

const EMPTY_FILES_HTML = `
  <tr>
    <td colspan="4">
      <div class="empty-state">
        <svg class="icon empty-icon" viewBox="0 0 24 24" aria-hidden="true">
          <rect x="3.5" y="4.5" width="17" height="15" rx="3"/>
          <circle cx="8.75" cy="9.5" r="1.25"/>
          <path d="m4.5 16.5 4.25-4.25a1.5 1.5 0 0 1 2.12 0L13.5 14.9l1.88-1.88a1.5 1.5 0 0 1 2.12 0L19.5 15"/>
        </svg>
        <div class="empty-title">No transfers yet</div>
        <div class="empty-sub">Files sent from your phone will appear here.</div>
      </div>
    </td>
  </tr>
`;

const BADGE_MAP = {
  queued: ["badge-queued", "Queued"],
  hashing: ["badge-queued", "Hashing"],
  pending_approval: ["badge-queued", "Awaiting OK"],
  uploading: ["badge-uploading", "0%"],
  verifying: ["badge-uploading", "Verifying"],
  paused: ["badge-queued", "Paused"],
  cancelled: ["badge-error", "Cancelled"],
  saved: ["badge-saved badge-verified", "SHA-256 Verified"],
  duplicate: ["badge-duplicate", "Duplicate"],
  error: ["badge-error", "Failed"],
};

function formatBytes(bytes) {
  if (!bytes) return "0 B";
  const units = ["B", "KB", "MB", "GB"];
  let idx = 0;
  let val = bytes;
  while (val >= 1024 && idx < units.length - 1) {
    val /= 1024;
    idx += 1;
  }
  return `${val.toFixed(idx === 0 ? 0 : 1)} ${units[idx]}`;
}

function formatRate(bytesPerSec) {
  if (!bytesPerSec || bytesPerSec <= 0) return "";
  return `${formatBytes(bytesPerSec)}/s`;
}

function formatEta(seconds) {
  if (!Number.isFinite(seconds) || seconds <= 0) return "";
  if (seconds < 60) return `${Math.ceil(seconds)}s left`;
  const mins = Math.floor(seconds / 60);
  const secs = Math.ceil(seconds % 60);
  return `${mins}m ${secs}s left`;
}

function escapeHtml(str) {
  return String(str)
    .replaceAll("&", "&amp;")
    .replaceAll("<", "&lt;")
    .replaceAll(">", "&gt;")
    .replaceAll('"', "&quot;");
}

function showNotice(target, message, isError = false) {
  if (!target) return;
  target.textContent = message;
  target.classList.remove("hidden", "is-error");
  if (isError) {
    target.classList.add("is-error");
  }
}

function hideNotice(target) {
  if (!target) return;
  target.classList.add("hidden");
}

function applyDeviceMode(isLocal) {
  state.mode = isLocal ? "laptop" : "mobile";
  el.mobileView.classList.toggle("hidden", isLocal);
  el.laptopView.classList.toggle("hidden", !isLocal);
  el.modeBadge.textContent = isLocal ? "Desktop" : "Mobile";
  el.modeBadge.classList.remove("hidden");
}

function updateQrAndUrl(url) {
  state.selectedUrl = url;
  el.lanUrlInput.value = url;
  if (!state.activePair && el.qrImage) {
    el.qrImage.src = `/api/qr.svg?url=${encodeURIComponent(url)}`;
  }
}

function showPairingQr(pair) {
  state.activePair = pair;
  if (el.qrImage) {
    el.qrImage.src = `/api/devices/pair/qr.svg?pair_id=${encodeURIComponent(pair.pair_id)}`;
  }
  el.pairConfirmDigits.textContent = pair.confirm_code;
  el.pairConfirmBox.classList.remove("hidden");
  el.showBrowserQrBtn.classList.remove("hidden");
  el.connectSubtitle.textContent = "Scan with the GallerySync Android app to establish encrypted device trust.";
}

function resetBrowserQr() {
  state.activePair = null;
  el.pairConfirmBox.classList.add("hidden");
  el.showBrowserQrBtn.classList.add("hidden");
  el.connectSubtitle.textContent = "Scan this QR code with your phone browser or native GallerySync app.";
  if (state.selectedUrl && el.qrImage) {
    el.qrImage.src = `/api/qr.svg?url=${encodeURIComponent(state.selectedUrl)}`;
  }
}

function getActivePin() {
  return el.mobilePinInput.value.trim() || sessionStorage.getItem("gallery_pin") || "";
}

function authHeaders(extra = {}) {
  const pin = getActivePin();
  const headers = { ...extra };
  if (pin) {
    headers["X-Auth-Pin"] = pin;
  }
  return headers;
}

async function authenticatePin(pin) {
  const res = await fetch("/api/auth", {
    method: "POST",
    headers: { "X-Auth-Pin": pin },
  });
  return res.ok;
}

function scheduleInfoRefresh() {
  if (state.activeUploads === 0) {
    if (state.infoRefreshTimer) {
      clearTimeout(state.infoRefreshTimer);
      state.infoRefreshTimer = null;
    }
    fetchInfo();
    return;
  }
  if (!state.infoRefreshTimer) {
    state.infoRefreshTimer = setTimeout(() => {
      state.infoRefreshTimer = null;
      fetchInfo();
    }, 1500);
  }
}

function renderModeControls(connectionMode) {
  const mode = connectionMode || "local_network";
  for (const btn of el.modeButtons) {
    btn.classList.toggle("is-active", btn.dataset.mode === mode);
  }
  if (el.modeGuidance) {
    el.modeGuidance.textContent = MODE_GUIDANCE[mode] || MODE_GUIDANCE.local_network;
  }
  if (el.mobileModeText) {
    const labelMap = {
      offline_direct: "Offline Direct · Lossless SHA-256",
      local_network: "Local Wi-Fi · Lossless SHA-256",
      remote_tunnel: "Remote Tunnel · Lossless SHA-256",
    };
    el.mobileModeText.textContent = labelMap[mode] || "Lossless SHA-256";
  }
}

function renderOutboxList(files) {
  const hasFiles = files.length > 0;
  el.clearOutboxBtn.classList.toggle("hidden", !hasFiles);
  el.outboxList.classList.toggle("hidden", !hasFiles);
  el.outboxEmpty.classList.toggle("hidden", hasFiles);

  if (!hasFiles) {
    el.outboxList.innerHTML = "";
    return;
  }

  el.outboxList.innerHTML = "";
  for (const file of files) {
    const li = document.createElement("li");
    li.className = "queue-item";

    const chip = document.createElement("div");
    chip.className = "kind-chip";
    chip.textContent = file.kind || "FILE";
    li.appendChild(chip);

    const meta = document.createElement("div");
    meta.className = "queue-meta";
    const nameEl = document.createElement("div");
    nameEl.className = "queue-name";
    nameEl.textContent = file.name;
    const subEl = document.createElement("div");
    subEl.className = "queue-sub tabular";
    subEl.textContent = `${formatBytes(file.size)} · Ready for phone`;
    meta.append(nameEl, subEl);
    li.appendChild(meta);

    const removeBtn = document.createElement("button");
    removeBtn.type = "button";
    removeBtn.className = "btn btn-plain btn-sm";
    removeBtn.textContent = "Remove";
    removeBtn.addEventListener("click", async () => {
      await fetch(`/api/outbox/${encodeURIComponent(file.id)}`, { method: "DELETE" });
      await fetchInfo();
    });
    li.appendChild(removeBtn);

    el.outboxList.appendChild(li);
  }
}

function renderMobileInbox(info) {
  const locked = Boolean(info.pin_required && !info.authenticated);
  const files = info.outbox_files || [];

  el.inboxAuthNotice.classList.toggle("hidden", !locked);
  if (locked) {
    el.inboxList.classList.add("hidden");
    el.inboxEmpty.classList.add("hidden");
    el.inboxSummary.textContent = info.outbox_count > 0
      ? `${info.outbox_count} file(s) waiting — unlock with PIN`
      : "Unlock with PIN to view shared files.";
    return;
  }

  el.inboxSummary.textContent = files.length > 0
    ? `${files.length} file(s) ready to download`
    : "Files shared from your computer for download.";

  const hasFiles = files.length > 0;
  el.inboxList.classList.toggle("hidden", !hasFiles);
  el.inboxEmpty.classList.toggle("hidden", hasFiles);
  if (!hasFiles) {
    el.inboxList.innerHTML = "";
    return;
  }

  el.inboxList.innerHTML = "";
  for (const file of files) {
    const li = document.createElement("li");
    li.className = "queue-item";

    const chip = document.createElement("div");
    chip.className = "kind-chip";
    chip.textContent = file.kind || "FILE";
    li.appendChild(chip);

    const meta = document.createElement("div");
    meta.className = "queue-meta";
    const nameEl = document.createElement("div");
    nameEl.className = "queue-name";
    nameEl.textContent = file.name;
    const subEl = document.createElement("div");
    subEl.className = "queue-sub tabular";
    subEl.textContent = `${formatBytes(file.size)} · ${new Date(file.shared_at).toLocaleTimeString()}`;
    meta.append(nameEl, subEl);
    li.appendChild(meta);

    const dlBtn = document.createElement("button");
    dlBtn.type = "button";
    dlBtn.className = "btn btn-tinted btn-sm";
    dlBtn.textContent = "Download";
    dlBtn.addEventListener("click", async () => {
      if (state.info && state.info.pin_required) {
        const pin = getActivePin();
        if (!pin || !(await authenticatePin(pin))) {
          showNotice(el.mobileAlert, "Enter the valid Access PIN above to download files.", true);
          el.mobilePinInput.focus();
          return;
        }
      }
      const link = document.createElement("a");
      link.href = `/api/outbox/${encodeURIComponent(file.id)}/download`;
      link.download = file.name;
      document.body.appendChild(link);
      link.click();
      link.remove();
    });
    li.appendChild(dlBtn);

    el.inboxList.appendChild(li);
  }
}

async function fetchDevices() {
  if (!state.info || !state.info.is_local) return;
  try {
    const res = await fetch("/api/devices", { cache: "no-store" });
    if (!res.ok) return;
    const data = await res.json();
    const nearby = data.nearby || [];
    const devices = data.devices || [];
    const pendingPairings = data.pending_pairings || [];

    const pendingApprovals = pendingPairings.filter((p) => p.status === "awaiting_approval");
    el.discoverySummary.textContent = data.mdns_active
      ? `Scanning Wi-Fi · ${nearby.length} nearby · ${devices.length} paired`
      : `${devices.length} paired device(s)`;

    el.pendingPairingsList.classList.toggle("hidden", pendingApprovals.length === 0);
    el.pendingPairingsList.innerHTML = "";
    for (const pair of pendingApprovals) {
      const li = document.createElement("li");
      li.className = "entity-row approval-banner";
      li.innerHTML = `
        <div class="entity-main">
          <div class="entity-title">Pair ${escapeHtml(pair.candidate_name || "Android device")}</div>
          <div class="entity-sub">Code ${escapeHtml(pair.confirm_code)} · ${escapeHtml(pair.candidate_platform || "device")}</div>
        </div>
      `;
      const actions = document.createElement("div");
      actions.className = "entity-actions";
      const okBtn = document.createElement("button");
      okBtn.type = "button";
      okBtn.className = "btn btn-primary btn-xs";
      okBtn.textContent = "Approve";
      okBtn.addEventListener("click", async () => {
        await fetch(`/api/devices/pair/${encodeURIComponent(pair.pair_id)}/confirm`, {
          method: "POST",
          headers: { "Content-Type": "application/json" },
          body: JSON.stringify({ approved: true }),
        });
        resetBrowserQr();
        await fetchDevices();
      });
      const noBtn = document.createElement("button");
      noBtn.type = "button";
      noBtn.className = "btn btn-plain btn-xs";
      noBtn.textContent = "Reject";
      noBtn.addEventListener("click", async () => {
        await fetch(`/api/devices/pair/${encodeURIComponent(pair.pair_id)}/confirm`, {
          method: "POST",
          headers: { "Content-Type": "application/json" },
          body: JSON.stringify({ approved: false }),
        });
        resetBrowserQr();
        await fetchDevices();
      });
      actions.append(okBtn, noBtn);
      li.appendChild(actions);
      el.pendingPairingsList.appendChild(li);
    }

    el.nearbyDevicesList.classList.toggle("hidden", nearby.length === 0);
    el.nearbyDevicesList.innerHTML = "";
    for (const peer of nearby) {
      const li = document.createElement("li");
      li.className = "entity-row";
      li.innerHTML = `
        <div class="entity-main">
          <div class="entity-title">${escapeHtml(peer.display_name)} (${escapeHtml(peer.platform || "peer")})</div>
          <div class="entity-sub">${escapeHtml((peer.addresses || []).join(", "))} : ${peer.port}</div>
        </div>
        <span class="badge badge-saved">Nearby</span>
      `;
      el.nearbyDevicesList.appendChild(li);
    }

    el.trustedDevicesList.classList.toggle("hidden", devices.length === 0);
    el.trustedDevicesList.innerHTML = "";
    for (const dev of devices) {
      const li = document.createElement("li");
      li.className = "entity-row";
      const statusText = dev.revoked
        ? "Revoked"
        : dev.trusted
          ? (dev.auto_accept ? "Trusted · Auto-accept" : "Trusted · Ask")
          : "Pending";
      li.innerHTML = `
        <div class="entity-main">
          <div class="entity-title">${escapeHtml(dev.display_name)}</div>
          <div class="entity-sub">${escapeHtml(dev.platform)} · ${escapeHtml(statusText)}</div>
        </div>
      `;
      const actions = document.createElement("div");
      actions.className = "entity-actions";
      if (!dev.revoked) {
        const autoBtn = document.createElement("button");
        autoBtn.type = "button";
        autoBtn.className = "btn btn-secondary btn-xs";
        autoBtn.textContent = dev.auto_accept ? "Ask First" : "Auto-Accept";
        autoBtn.addEventListener("click", async () => {
          await fetch(`/api/devices/${encodeURIComponent(dev.device_id)}`, {
            method: "PATCH",
            headers: { "Content-Type": "application/json" },
            body: JSON.stringify({ auto_accept: !dev.auto_accept }),
          });
          await fetchDevices();
        });
        const revBtn = document.createElement("button");
        revBtn.type = "button";
        revBtn.className = "btn btn-plain btn-xs";
        revBtn.textContent = "Revoke";
        revBtn.addEventListener("click", async () => {
          await fetch(`/api/devices/${encodeURIComponent(dev.device_id)}/revoke`, { method: "POST" });
          await fetchDevices();
        });
        actions.append(autoBtn, revBtn);
      } else {
        const delBtn = document.createElement("button");
        delBtn.type = "button";
        delBtn.className = "btn btn-plain btn-xs";
        delBtn.textContent = "Remove";
        delBtn.addEventListener("click", async () => {
          await fetch(`/api/devices/${encodeURIComponent(dev.device_id)}`, { method: "DELETE" });
          await fetchDevices();
        });
        actions.appendChild(delBtn);
      }
      li.appendChild(actions);
      el.trustedDevicesList.appendChild(li);
    }

    el.devicesEmpty.classList.toggle("hidden", nearby.length > 0 || devices.length > 0);
  } catch {
    // Non-fatal UI refresh failure.
  }
}

async function fetchClipboard() {
  if (!state.info || (state.info.pin_required && !state.info.authenticated && !state.info.is_local)) return;
  try {
    const res = await fetch("/api/clipboard", { headers: authHeaders(), cache: "no-store" });
    if (!res.ok) return;
    const data = await res.json();
    const entries = data.entries || [];
    const targetList = state.mode === "laptop" ? el.clipboardList : el.mobileClipboardList;
    if (!targetList) return;
    targetList.classList.toggle("hidden", entries.length === 0);
    if (el.clearClipboardBtn) {
      el.clearClipboardBtn.classList.toggle("hidden", entries.length === 0);
    }
    targetList.innerHTML = "";
    for (const entry of entries) {
      const sender = entry.source_device_name || entry.source_device || "Device";
      const created = entry.created_at ? new Date(entry.created_at * 1000).toLocaleTimeString() : "";
      const li = document.createElement("li");
      li.className = "entity-row";
      li.innerHTML = `
        <div class="entity-main">
          <div class="entity-title">${escapeHtml(entry.text)}</div>
          <div class="entity-sub">${escapeHtml(sender)}${created ? ` · ${escapeHtml(created)}` : ""}</div>
        </div>
      `;
      const actions = document.createElement("div");
      actions.className = "entity-actions";
      const copyBtn = document.createElement("button");
      copyBtn.type = "button";
      copyBtn.className = "btn btn-secondary btn-xs";
      copyBtn.textContent = "Copy";
      copyBtn.addEventListener("click", async () => {
        try {
          await navigator.clipboard.writeText(entry.text);
          copyBtn.textContent = "Copied";
          setTimeout(() => { copyBtn.textContent = "Copy"; }, 1200);
        } catch {
          // Clipboard permission may be restricted on insecure HTTP contexts.
        }
      });
      actions.appendChild(copyBtn);
      if (state.info.is_local) {
        const delBtn = document.createElement("button");
        delBtn.type = "button";
        delBtn.className = "btn btn-plain btn-xs";
        delBtn.textContent = "Delete";
        delBtn.addEventListener("click", async () => {
          await fetch(`/api/clipboard/${encodeURIComponent(entry.id)}`, { method: "DELETE" });
          await fetchClipboard();
        });
        actions.appendChild(delBtn);
      }
      li.appendChild(actions);
      targetList.appendChild(li);
    }
  } catch {
    // Ignore transient clipboard polling error.
  }
}

async function fetchServerTransfers() {
  if (!state.info || !state.info.is_local) return;
  try {
    const res = await fetch("/api/transfers", { cache: "no-store" });
    if (!res.ok) return;
    const data = await res.json();
    renderServerTransfers(data.transfers || []);
  } catch {
    // Ignore transient error.
  }
}

function renderServerTransfers(transfers) {
  if (!el.pendingApprovalsCard || !el.serverTransfersCard) return;
  const pending = transfers.filter((t) => t.status === "pending_approval");
  el.pendingApprovalsCard.classList.toggle("hidden", pending.length === 0);
  el.pendingApprovalsList.innerHTML = "";
  for (const t of pending) {
    const li = document.createElement("li");
    li.className = "entity-row approval-banner";
    li.innerHTML = `
      <div class="entity-main">
        <div class="entity-title">${escapeHtml(t.filename)} (${formatBytes(t.original_size)})</div>
        <div class="entity-sub">From ${escapeHtml(t.source_device_name || t.source_device_id || "Device")} · SHA-256 ${escapeHtml((t.expected_sha256 || "").slice(0, 12))}...</div>
      </div>
    `;
    const actions = document.createElement("div");
    actions.className = "entity-actions";
    const approveBtn = document.createElement("button");
    approveBtn.type = "button";
    approveBtn.className = "btn btn-primary btn-xs";
    approveBtn.textContent = "Accept";
    approveBtn.addEventListener("click", async () => {
      await fetch(`/api/transfers/${encodeURIComponent(t.transfer_id)}/approve`, { method: "POST" });
      await fetchServerTransfers();
    });
    const rejectBtn = document.createElement("button");
    rejectBtn.type = "button";
    rejectBtn.className = "btn btn-plain btn-xs";
    rejectBtn.textContent = "Reject";
    rejectBtn.addEventListener("click", async () => {
      await fetch(`/api/transfers/${encodeURIComponent(t.transfer_id)}/reject`, { method: "POST" });
      await fetchServerTransfers();
    });
    actions.append(approveBtn, rejectBtn);
    li.appendChild(actions);
    el.pendingApprovalsList.appendChild(li);
  }

  const active = transfers.filter((t) => t.status === "active" || t.status === "verifying" || t.status === "paused");
  el.serverTransfersCard.classList.toggle("hidden", active.length === 0);
  el.serverTransfersList.innerHTML = "";
  for (const t of active) {
    const doneChunks = (t.completed_chunks || []).length;
    const totalChunks = Math.max(1, t.total_chunks || 1);
    const pct = Math.round((doneChunks / totalChunks) * 100);
    const li = document.createElement("li");
    li.className = "entity-row";
    li.innerHTML = `
      <div class="entity-main">
        <div class="entity-title">${escapeHtml(t.filename)} (${formatBytes(t.original_size)})</div>
        <div class="entity-sub">${escapeHtml(t.source_device_name || "Device")} · ${doneChunks}/${totalChunks} chunks (${pct}%) · ${escapeHtml(t.status)}</div>
      </div>
      <span class="badge badge-uploading">${pct}%</span>
    `;
    el.serverTransfersList.appendChild(li);
  }
}

function ensureWebSocket() {
  if (!state.info) return;
  if (!state.info.is_local && state.info.pin_required && !state.info.authenticated) return;
  if (state.ws && (state.ws.readyState === WebSocket.OPEN || state.ws.readyState === WebSocket.CONNECTING)) {
    return;
  }
  const proto = window.location.protocol === "https:" ? "wss:" : "ws:";
  const pin = getActivePin();
  const qs = pin ? `?pin=${encodeURIComponent(pin)}` : "";
  try {
    const ws = new WebSocket(`${proto}//${window.location.host}/ws/transfers${qs}`);
    ws.onmessage = (evt) => {
      try {
        const msg = JSON.parse(evt.data);
        if (msg.event === "snapshot" && Array.isArray(msg.transfers)) {
          renderServerTransfers(msg.transfers);
        } else if (msg.event && msg.event.startsWith("transfer")) {
          if (state.info && state.info.is_local) {
            fetchServerTransfers();
            scheduleInfoRefresh();
          }
        }
      } catch {
        // Ignore malformed WS message.
      }
    };
    ws.onclose = () => {
      state.ws = null;
    };
    state.ws = ws;
  } catch {
    // WebSocket optional when polling is active.
  }
}

async function fetchInfo() {
  try {
    const res = await fetch("/api/info", { cache: "no-store" });
    if (!res.ok) throw new Error("Server unreachable");
    const info = await res.json();
    state.info = info;

    el.connStatus.classList.remove("offline");
    el.connStatusText.textContent = info.is_local ? "Ready on Wi-Fi" : "Connected";

    if (state.mode === null) {
      applyDeviceMode(Boolean(info.is_local));
    }

    renderModeControls(info.connection_mode);

    const tags = [];
    if (info.organize_by_category !== false) tags.push("Images/Videos/PDFs");
    if (info.organize_by_date) tags.push("YYYY-MM");
    const dirSuffix = tags.length ? ` (${tags.join(" · ")})` : "";
    el.mobileSaveDir.textContent = `${info.save_dir}${dirSuffix}`;
    el.pinCard.classList.toggle("hidden", !info.pin_required);

    const maxBatch = info.max_batch_files || 500;
    const maxMb = info.max_file_size_mb || 4096;
    el.batchLimitsText.textContent = `Up to ${maxBatch} files per batch · Max ${maxMb} MB per file · SHA-256 verified`;

    if (!state.configDirty) {
      el.saveDirInput.value = info.save_dir;
      el.organizeByCategoryInput.checked = info.organize_by_category !== false;
      el.organizeByDateInput.checked = Boolean(info.organize_by_date);
      if (el.deviceNameInput) el.deviceNameInput.value = info.device_name || "";
      el.maxBatchInput.value = String(maxBatch);
      el.maxFileMbInput.value = String(maxMb);
      if (el.chunkSizeSelect) el.chunkSizeSelect.value = String(info.chunk_size_mb || 2);
      if (el.autoAcceptInput) el.autoAcceptInput.value = info.auto_accept_trusted ? "true" : "false";
    }

    el.remoteConfigNotice.classList.toggle("hidden", info.is_local);
    el.saveConfigBtn.disabled = !info.is_local;
    el.openFolderBtn.disabled = !info.is_local;
    el.saveDirInput.readOnly = !info.is_local;
    el.organizeByCategoryInput.disabled = !info.is_local;
    el.organizeByDateInput.disabled = !info.is_local;
    if (el.deviceNameInput) el.deviceNameInput.readOnly = !info.is_local;
    el.pinConfigInput.disabled = !info.is_local;
    el.maxBatchInput.disabled = !info.is_local;
    el.maxFileMbInput.disabled = !info.is_local;
    if (el.chunkSizeSelect) el.chunkSizeSelect.disabled = !info.is_local;
    if (el.autoAcceptInput) el.autoAcceptInput.disabled = !info.is_local;

    const offlineMode = info.connection_mode === "offline_direct";
    el.tunnelBox.classList.toggle("hidden", !info.is_local);
    if (offlineMode) {
      el.tunnelStatus.textContent = "Disabled in Offline Direct mode";
      el.tunnelToggleBtn.textContent = "Offline";
      el.tunnelToggleBtn.disabled = true;
    } else if (info.tunnel_running && info.live_url) {
      el.tunnelStatus.textContent = info.live_url;
      el.tunnelToggleBtn.textContent = "Stop";
      el.tunnelToggleBtn.disabled = false;
    } else if (info.tunnel_error) {
      el.tunnelStatus.textContent = info.tunnel_error;
      el.tunnelToggleBtn.textContent = "Go Live";
      el.tunnelToggleBtn.disabled = false;
    } else if (!info.cloudflared_installed) {
      el.tunnelStatus.textContent = "Requires cloudflared or Tailscale";
      el.tunnelToggleBtn.textContent = "Go Live";
      el.tunnelToggleBtn.disabled = false;
    } else {
      el.tunnelStatus.textContent = info.pin_required
        ? "Ready for remote access"
        : "Set an upload PIN to enable";
      el.tunnelToggleBtn.textContent = "Go Live";
      el.tunnelToggleBtn.disabled = false;
    }

    const urls = info.urls && info.urls.length ? info.urls : [{ url: info.primary_url, interface: "Local" }];
    if (urls.length > 1) {
      el.networkSelectGroup.classList.remove("hidden");
      const currentVal = state.selectedUrl || info.primary_url;
      el.networkSelect.innerHTML = urls
        .map((u) => `<option value="${escapeHtml(u.url)}">${escapeHtml(u.interface)} (${escapeHtml(u.ip)})</option>`)
        .join("");
      el.networkSelect.value = urls.some((u) => u.url === currentVal) ? currentVal : urls[0].url;
    } else {
      el.networkSelectGroup.classList.add("hidden");
    }

    const activeUrl = state.selectedUrl && urls.some((u) => u.url === state.selectedUrl)
      ? state.selectedUrl
      : info.primary_url;
    if (el.lanUrlInput.value !== activeUrl) {
      updateQrAndUrl(activeUrl);
    }

    el.statsSaveDir.textContent = info.save_dir;
    el.statFileCount.textContent = String(info.file_count);
    el.statTotalBytes.textContent = formatBytes(info.total_bytes);
    if (el.statDiskFree && info.disk) {
      el.statDiskFree.textContent = formatBytes(info.disk.free_bytes);
    }
    el.statSessionUploads.textContent = String((info.recent_uploads || []).length);

    if (!info.recent_files || info.recent_files.length === 0) {
      el.recentFilesBody.innerHTML = EMPTY_FILES_HTML;
    } else {
      el.recentFilesBody.innerHTML = info.recent_files
        .map((f) => {
          const dt = new Date(f.modified_at).toLocaleString();
          const dlHref = `/api/files/download?path=${encodeURIComponent(f.name)}`;
          return `<tr><td class="mono">${escapeHtml(f.name)}</td><td class="tabular">${formatBytes(f.size)}</td><td class="tabular">${escapeHtml(dt)}</td><td class="actions-col"><a class="btn btn-secondary btn-xs" href="${dlHref}" download>Save</a></td></tr>`;
        })
        .join("");
    }

    if (info.is_local) {
      renderOutboxList(info.outbox_files || []);
      fetchDevices();
      fetchServerTransfers();
    } else {
      renderMobileInbox(info);
    }
    fetchClipboard();
    ensureWebSocket();
  } catch {
    el.connStatus.classList.add("offline");
    el.connStatusText.textContent = "Offline";
  }
}

function createQueueItemElement(item) {
  const li = document.createElement("li");
  li.className = "queue-item";

  if (item.thumbUrl) {
    const img = document.createElement("img");
    img.className = "thumb";
    img.src = item.thumbUrl;
    img.alt = item.file.name;
    li.appendChild(img);
  } else {
    const icon = document.createElement("div");
    icon.className = "thumb";
    const ext = (item.file.name.split(".").pop() || "").toUpperCase();
    icon.textContent = item.file.type.startsWith("video/") ? "VID" : (ext.slice(0, 4) || "FILE");
    li.appendChild(icon);
  }

  const meta = document.createElement("div");
  meta.className = "queue-meta";

  const nameEl = document.createElement("div");
  nameEl.className = "queue-name";
  nameEl.textContent = item.savedName || item.file.name;

  const subEl = document.createElement("div");
  subEl.className = "queue-sub tabular";
  subEl.textContent = formatBytes(item.file.size);

  const trackEl = document.createElement("div");
  trackEl.className = "progress-track";
  const fillEl = document.createElement("div");
  fillEl.className = "progress-fill";
  trackEl.appendChild(fillEl);

  meta.append(nameEl, subEl, trackEl);
  li.appendChild(meta);

  const controlsEl = document.createElement("div");
  controlsEl.className = "queue-controls";

  const pauseBtn = document.createElement("button");
  pauseBtn.type = "button";
  pauseBtn.className = "btn btn-secondary btn-xs";
  pauseBtn.textContent = "Pause";
  pauseBtn.addEventListener("click", () => togglePauseItem(item));

  const cancelBtn = document.createElement("button");
  cancelBtn.type = "button";
  cancelBtn.className = "btn btn-plain btn-xs";
  cancelBtn.textContent = "Cancel";
  cancelBtn.addEventListener("click", () => cancelItem(item));

  const badgeEl = document.createElement("span");
  badgeEl.className = "badge badge-queued tabular";
  badgeEl.textContent = "Queued";

  controlsEl.append(pauseBtn, cancelBtn, badgeEl);
  li.appendChild(controlsEl);

  item._els = { li, nameEl, subEl, fillEl, badgeEl, pauseBtn, cancelBtn };
  return li;
}

function updateQueueItemElement(item) {
  if (!item._els) return;
  const { nameEl, subEl, fillEl, badgeEl, pauseBtn, cancelBtn } = item._els;
  const itemPct = item.file.size > 0 ? Math.min(100, Math.round((item.loaded / item.file.size) * 100)) : 100;

  nameEl.textContent = item.savedName || item.file.name;
  const parts = [formatBytes(item.file.size)];
  if (item.speedBps > 0 && item.status === "uploading") {
    parts.push(formatRate(item.speedBps));
    const eta = (item.file.size - item.loaded) / item.speedBps;
    const etaStr = formatEta(eta);
    if (etaStr) parts.push(etaStr);
  }
  if (item.message) parts.push(item.message);
  subEl.textContent = parts.join(" · ");
  fillEl.style.width = `${itemPct}%`;

  const [cls, defaultLabel] = BADGE_MAP[item.status] || ["badge-queued", item.status];
  badgeEl.className = `badge ${cls} tabular`;
  badgeEl.textContent = item.status === "uploading" ? `${itemPct}%` : defaultLabel;

  const isTerminal = item.status === "saved" || item.status === "duplicate" || item.status === "cancelled";
  pauseBtn.classList.toggle("hidden", isTerminal || item.status === "error");
  pauseBtn.textContent = item.status === "paused" ? "Resume" : "Pause";
  cancelBtn.classList.toggle("hidden", isTerminal);
}

function updateQueueSummary() {
  const items = state.queue;
  el.queueCard.classList.toggle("hidden", items.length === 0);
  if (items.length === 0) return;

  let totalBytes = 0;
  let loadedBytes = 0;
  let savedCount = 0;
  let dupCount = 0;
  let errCount = 0;

  for (const item of items) {
    totalBytes += item.file.size || 1;
    loadedBytes += item.loaded;
    if (item.status === "saved") savedCount += 1;
    else if (item.status === "duplicate") dupCount += 1;
    else if (item.status === "error") errCount += 1;
  }

  const pct = totalBytes > 0 ? Math.min(100, Math.round((loadedBytes / totalBytes) * 100)) : 0;
  el.overallProgressFill.style.width = `${pct}%`;
  el.queueSummary.textContent = `${items.length} selected · ${savedCount} verified · ${dupCount} skipped · ${errCount} failed`;
  el.retryFailedBtn.classList.toggle("hidden", errCount === 0);
}

function releaseItemThumbnail(item) {
  if (item.thumbUrl) {
    URL.revokeObjectURL(item.thumbUrl);
    item.thumbUrl = null;
  }
}

async function togglePauseItem(item) {
  if (item.status === "paused") {
    item.paused = false;
    item.status = "queued";
    item.message = "Resuming";
    updateQueueItemElement(item);
    pumpQueue();
    return;
  }
  if (item.status === "uploading" || item.status === "hashing" || item.status === "queued" || item.status === "pending_approval") {
    item.paused = true;
    item.status = "paused";
    item.message = "Paused by user";
    if (item._xhr) {
      item._xhr.abort();
      item._xhr = null;
    }
    if (item.transferId) {
      fetch(`/api/transfers/${encodeURIComponent(item.transferId)}/pause`, {
        method: "POST",
        headers: authHeaders(),
      }).catch(() => {});
    }
    updateQueueItemElement(item);
    updateQueueSummary();
  }
}

async function cancelItem(item) {
  item.cancelled = true;
  item.status = "cancelled";
  item.message = "Cancelled";
  if (item._xhr) {
    item._xhr.abort();
    item._xhr = null;
  }
  if (item.transferId) {
    fetch(`/api/transfers/${encodeURIComponent(item.transferId)}/cancel`, {
      method: "POST",
      headers: authHeaders(),
    }).catch(() => {});
  }
  updateQueueItemElement(item);
  updateQueueSummary();
}

function pumpQueue() {
  while (state.activeUploads < state.maxConcurrency) {
    const nextItem = state.queue.find((item) => item.status === "queued" && !item.paused && !item.cancelled);
    if (!nextItem) break;
    startUpload(nextItem);
  }
}

function uploadChunkWithProgress(url, blob, chunkSha256, item, baseLoaded) {
  return new Promise((resolve, reject) => {
    const xhr = new XMLHttpRequest();
    item._xhr = xhr;
    xhr.open("PUT", url);
    xhr.setRequestHeader("Content-Type", "application/octet-stream");
    xhr.setRequestHeader("X-Chunk-SHA256", chunkSha256);
    const pin = getActivePin();
    if (pin) {
      sessionStorage.setItem("gallery_pin", pin);
      xhr.setRequestHeader("X-Auth-Pin", pin);
    }

    const chunkStarted = performance.now();
    let lastPaint = 0;
    xhr.upload.onprogress = (evt) => {
      if (!evt.lengthComputable) return;
      item.loaded = Math.min(item.file.size, baseLoaded + evt.loaded);
      const elapsedSec = Math.max(0.05, (performance.now() - chunkStarted) / 1000);
      item.speedBps = evt.loaded / elapsedSec;
      const now = performance.now();
      if (now - lastPaint >= 100 || evt.loaded >= evt.total) {
        lastPaint = now;
        updateQueueItemElement(item);
        updateQueueSummary();
      }
    };
    xhr.onload = () => {
      item._xhr = null;
      if (xhr.status >= 200 && xhr.status < 300) {
        try {
          resolve(JSON.parse(xhr.responseText));
        } catch {
          resolve({});
        }
      } else {
        let msg = `HTTP ${xhr.status}`;
        try {
          const err = JSON.parse(xhr.responseText);
          msg = err.detail || msg;
        } catch {
          // ignore parse failure
        }
        reject(new Error(msg));
      }
    };
    xhr.onabort = () => {
      item._xhr = null;
      reject(new Error("ABORTED"));
    };
    xhr.onerror = () => {
      item._xhr = null;
      reject(new Error("Connection failed. Check Wi-Fi."));
    };
    xhr.send(blob);
  });
}

async function waitForTransferApproval(transferId, item) {
  while (!item.paused && !item.cancelled) {
    const res = await fetch(`/api/transfers/${encodeURIComponent(transferId)}`, {
      headers: authHeaders(),
      cache: "no-store",
    });
    if (!res.ok) throw new Error(`HTTP ${res.status}`);
    const manifest = await res.json();
    if (!manifest || !manifest.transfer_id) throw new Error("Missing transfer manifest");
    if (manifest.status === "active") return manifest;
    if (manifest.status === "rejected" || manifest.status === "cancelled") {
      throw new Error(`Transfer ${manifest.status} by receiver`);
    }
    await new Promise((r) => setTimeout(r, 1200));
  }
  return null;
}

async function startUpload(item) {
  state.activeUploads += 1;
  try {
    item.status = "hashing";
    item.message = "Computing SHA-256";
    updateQueueItemElement(item);
    updateQueueSummary();

    if (!item.sha256) {
      if (!window.GallerySha256) {
        throw new Error("SHA-256 helper unavailable");
      }
      item.sha256 = await window.GallerySha256.computeFileSha256Hex(item.file, (done, total) => {
        if (total > 0) {
          item.message = `SHA-256 ${Math.round((done / total) * 100)}%`;
          updateQueueItemElement(item);
        }
      });
    }
    if (item.paused || item.cancelled) return;

    const chunkMb = (state.info && state.info.chunk_size_mb) || 2;
    const chunkBytes = chunkMb * 1024 * 1024;
    const initRes = await fetch("/api/transfers", {
      method: "POST",
      headers: authHeaders({ "Content-Type": "application/json" }),
      body: JSON.stringify({
        filename: item.file.name,
        original_size: item.file.size,
        expected_sha256: item.sha256,
        chunk_size: chunkBytes,
        mime_type: item.file.type || "application/octet-stream",
        mtime_ms: item.file.lastModified || null,
        transfer_id: item.transferId || undefined,
      }),
    });
    const initData = await initRes.json();
    if (!initRes.ok) {
      throw new Error(initData.detail || `HTTP ${initRes.status}`);
    }

    let manifest = initData;
    item.transferId = manifest.transfer_id;

    if (manifest.duplicate || manifest.status === "completed") {
      item.loaded = item.file.size;
      item.speedBps = 0;
      item.savedName = manifest.saved_relative_path || manifest.filename || item.file.name;
      item.status = "duplicate";
      item.message = "Already exists (skipped)";
      if (state.queue.length > MAX_THUMBNAIL_PREVIEWS) {
        releaseItemThumbnail(item);
      }
      scheduleInfoRefresh();
      return;
    }

    if (manifest.status === "pending_approval") {
      item.status = "pending_approval";
      item.message = "Waiting for receiver approval";
      updateQueueItemElement(item);
      manifest = await waitForTransferApproval(item.transferId, item);
      if (!manifest) return;
    }

    if (manifest.status === "paused") {
      await fetch(`/api/transfers/${encodeURIComponent(item.transferId)}/resume`, {
        method: "POST",
        headers: authHeaders(),
      });
    }

    const totalChunks = manifest.total_chunks;
    const effectiveChunkSize = manifest.chunk_size;
    const completedSet = new Set(manifest.completed_chunks || []);
    item.status = "uploading";
    item.message = "";
    updateQueueItemElement(item);

    for (let idx = 0; idx < totalChunks; idx += 1) {
      if (item.paused || item.cancelled) return;
      if (completedSet.has(idx)) {
        item.loaded = Math.min(item.file.size, (idx + 1) * effectiveChunkSize);
        updateQueueItemElement(item);
        updateQueueSummary();
        continue;
      }

      const start = idx * effectiveChunkSize;
      const end = Math.min(start + effectiveChunkSize, item.file.size);
      const slice = item.file.slice(start, end);
      const chunkHash = await window.GallerySha256.computeBlobSha256Hex(slice);

      await uploadChunkWithProgress(
        `/api/transfers/${encodeURIComponent(item.transferId)}/chunks/${idx}`,
        slice,
        chunkHash,
        item,
        start
      );
      completedSet.add(idx);
      item.loaded = end;
      updateQueueItemElement(item);
      updateQueueSummary();
    }

    if (item.paused || item.cancelled) return;

    item.status = "verifying";
    item.message = "Verifying SHA-256 on receiver";
    updateQueueItemElement(item);

    const finRes = await fetch(`/api/transfers/${encodeURIComponent(item.transferId)}/finalize`, {
      method: "POST",
      headers: authHeaders(),
    });
    const finData = await finRes.json();
    if (!finRes.ok) {
      throw new Error(finData.detail || `Finalize failed (${finRes.status})`);
    }

    item.loaded = item.file.size;
    item.speedBps = 0;
    item.savedName = finData.saved_relative_path || finData.filename || item.file.name;
    if (finData.duplicate) {
      item.status = "duplicate";
      item.message = "Already exists (skipped)";
    } else {
      item.status = "saved";
      item.message = "Lossless original";
    }

    if (state.queue.length > MAX_THUMBNAIL_PREVIEWS) {
      releaseItemThumbnail(item);
    }
    scheduleInfoRefresh();
  } catch (err) {
    if (err && err.message === "ABORTED") {
      // Handled by pause or cancel handler.
    } else if (!item.paused && !item.cancelled) {
      item.status = "error";
      item.speedBps = 0;
      item.message = (err && err.message) || "Transfer failed";
    }
  } finally {
    state.activeUploads -= 1;
    updateQueueItemElement(item);
    updateQueueSummary();
    pumpQueue();
  }
}

function enqueueFiles(fileList) {
  const incoming = Array.from(fileList || []);
  if (incoming.length === 0) return;

  hideNotice(el.mobileAlert);

  const maxBatchFiles = (state.info && state.info.max_batch_files) || 500;
  const maxFileMb = (state.info && state.info.max_file_size_mb) || 4096;
  const maxBytes = maxFileMb * 1024 * 1024;
  const pendingCount = state.queue.filter(
    (item) => item.status === "queued" || item.status === "uploading" || item.status === "hashing"
  ).length;
  const availableSlots = Math.max(0, maxBatchFiles - pendingCount);

  if (availableSlots === 0) {
    showNotice(
      el.mobileAlert,
      `Queue limit reached (${maxBatchFiles} pending files). Wait for current uploads to finish before adding more.`,
      true
    );
    return;
  }

  let batchTrimmed = 0;
  let filesToCheck = incoming;
  if (incoming.length > availableSlots) {
    batchTrimmed = incoming.length - availableSlots;
    filesToCheck = incoming.slice(0, availableSlots);
  }

  let oversizedCount = 0;
  const accepted = [];
  for (const file of filesToCheck) {
    if (file.size > maxBytes) {
      oversizedCount += 1;
      continue;
    }
    accepted.push(file);
  }

  const warnings = [];
  if (batchTrimmed > 0) {
    warnings.push(`Added ${filesToCheck.length} files (${batchTrimmed} deferred — max ${maxBatchFiles} per batch).`);
  }
  if (oversizedCount > 0) {
    warnings.push(`Skipped ${oversizedCount} file(s) exceeding the ${maxFileMb} MB size limit.`);
  }
  if (warnings.length > 0) {
    showNotice(el.mobileAlert, warnings.join(" "), true);
  }

  if (accepted.length === 0) return;

  const fragment = document.createDocumentFragment();
  const useThumbs = state.queue.length + accepted.length <= MAX_THUMBNAIL_PREVIEWS;
  for (const file of accepted) {
    const thumbUrl = useThumbs && file.type.startsWith("image/") ? URL.createObjectURL(file) : null;
    const item = {
      id: crypto.randomUUID ? crypto.randomUUID() : String(Math.random()),
      file,
      thumbUrl,
      loaded: 0,
      speedBps: 0,
      status: "queued",
      message: "",
      savedName: null,
      sha256: null,
      transferId: null,
      paused: false,
      cancelled: false,
      _xhr: null,
      _els: null,
    };
    state.queue.push(item);
    fragment.appendChild(createQueueItemElement(item));
  }

  el.queueList.appendChild(fragment);
  updateQueueSummary();
  pumpQueue();
}

async function sendFilesFromLaptop(fileList) {
  const files = Array.from(fileList || []);
  if (files.length === 0) return;

  hideNotice(el.outboxAlert);
  const maxBatchFiles = (state.info && state.info.max_batch_files) || 500;
  const maxFileMb = (state.info && state.info.max_file_size_mb) || 4096;
  const maxBytes = maxFileMb * 1024 * 1024;
  const batch = files.slice(0, maxBatchFiles);

  el.laptopPickBtn.disabled = true;
  el.outboxProgressWrap.classList.remove("hidden");
  el.outboxProgressFill.style.width = "0%";

  let staged = 0;
  let dupSkipped = 0;
  let skipped = 0;
  let lastErr = "";

  for (let i = 0; i < batch.length; i += 1) {
    const file = batch[i];
    if (file.size === 0 || file.size > maxBytes) {
      skipped += 1;
      continue;
    }

    try {
      await new Promise((resolve, reject) => {
        const xhr = new XMLHttpRequest();
        xhr.open("POST", "/api/outbox");
        xhr.setRequestHeader("X-File-Name", encodeURIComponent(file.name));
        xhr.setRequestHeader("X-File-Size", String(file.size));
        xhr.upload.onprogress = (evt) => {
          if (evt.lengthComputable) {
            const overall = ((i + evt.loaded / evt.total) / batch.length) * 100;
            el.outboxProgressFill.style.width = `${Math.min(100, Math.round(overall))}%`;
          }
        };
        xhr.onload = () => {
          if (xhr.status >= 200 && xhr.status < 300) {
            try {
              const resJson = JSON.parse(xhr.responseText);
              if (resJson && resJson.file && resJson.file.duplicate) {
                dupSkipped += 1;
              } else {
                staged += 1;
              }
            } catch {
              staged += 1;
            }
            resolve();
          } else {
            try {
              const err = JSON.parse(xhr.responseText);
              lastErr = err.detail || `HTTP ${xhr.status}`;
            } catch {
              lastErr = `HTTP ${xhr.status}`;
            }
            reject(new Error(lastErr));
          }
        };
        xhr.onerror = () => reject(new Error("Network error"));
        xhr.send(file);
      });
    } catch (err) {
      skipped += 1;
      lastErr = err.message || lastErr;
    }
  }

  el.laptopPickBtn.disabled = false;
  el.outboxProgressWrap.classList.add("hidden");
  el.outboxProgressFill.style.width = "0%";

  if (skipped > 0 || files.length > maxBatchFiles) {
    showNotice(
      el.outboxAlert,
      `Shared ${staged} file(s). ${dupSkipped ? `${dupSkipped} duplicate(s) skipped. ` : ""}${skipped ? `${skipped} failed (${lastErr || "invalid/oversized"}).` : ""}`,
      staged === 0 && dupSkipped === 0
    );
  } else if (staged > 0 || dupSkipped > 0) {
    const parts = [];
    if (staged > 0) parts.push(`${staged} file(s) shared`);
    if (dupSkipped > 0) parts.push(`${dupSkipped} already shared (skipped)`);
    showNotice(el.outboxAlert, `Ready on phone: ${parts.join(" · ")}.`);
  }
  await fetchInfo();
}

for (const [btn, input] of [
  [el.pickAllBtn, el.fileInputAll],
  [el.pickImagesBtn, el.fileInputImages],
  [el.pickRawBtn, el.fileInputRaw],
]) {
  btn.addEventListener("click", () => input.click());
  input.addEventListener("change", (e) => {
    enqueueFiles(e.target.files);
    e.target.value = "";
  });
}

if (el.dropZone) {
  el.dropZone.addEventListener("dragover", (e) => {
    e.preventDefault();
    el.dropZone.classList.add("is-dragover");
  });
  el.dropZone.addEventListener("dragleave", () => {
    el.dropZone.classList.remove("is-dragover");
  });
  el.dropZone.addEventListener("drop", (e) => {
    e.preventDefault();
    el.dropZone.classList.remove("is-dragover");
    if (e.dataTransfer && e.dataTransfer.files.length > 0) {
      enqueueFiles(e.dataTransfer.files);
    }
  });
}

el.laptopPickBtn.addEventListener("click", () => el.laptopFileInput.click());
el.laptopFileInput.addEventListener("change", (e) => {
  sendFilesFromLaptop(e.target.files);
  e.target.value = "";
});

if (el.laptopDropZone) {
  el.laptopDropZone.addEventListener("dragover", (e) => {
    e.preventDefault();
    el.laptopDropZone.classList.add("is-dragover");
  });
  el.laptopDropZone.addEventListener("dragleave", () => {
    el.laptopDropZone.classList.remove("is-dragover");
  });
  el.laptopDropZone.addEventListener("drop", (e) => {
    e.preventDefault();
    el.laptopDropZone.classList.remove("is-dragover");
    if (e.dataTransfer && e.dataTransfer.files.length > 0) {
      sendFilesFromLaptop(e.dataTransfer.files);
    }
  });
}

el.clearOutboxBtn.addEventListener("click", async () => {
  await fetch("/api/outbox", { method: "DELETE" });
  hideNotice(el.outboxAlert);
  await fetchInfo();
});

el.refreshInboxBtn.addEventListener("click", () => fetchInfo());

el.unlockPinBtn.addEventListener("click", async () => {
  const pin = el.mobilePinInput.value.trim();
  if (!pin) {
    el.mobilePinInput.focus();
    return;
  }
  hideNotice(el.mobileAlert);
  const ok = await authenticatePin(pin);
  if (!ok) {
    showNotice(el.mobileAlert, "Invalid PIN.", true);
    return;
  }
  sessionStorage.setItem("gallery_pin", pin);
  await fetchInfo();
});

el.retryFailedBtn.addEventListener("click", () => {
  for (const item of state.queue) {
    if (item.status === "error" || item.status === "cancelled") {
      item.status = "queued";
      item.paused = false;
      item.cancelled = false;
      item.loaded = 0;
      item.message = "";
      updateQueueItemElement(item);
    }
  }
  updateQueueSummary();
  pumpQueue();
});

el.clearDoneBtn.addEventListener("click", () => {
  state.queue = state.queue.filter((item) => {
    const keep = ["queued", "hashing", "pending_approval", "uploading", "paused", "error"].includes(item.status);
    if (!keep) {
      releaseItemThumbnail(item);
      if (item._els && item._els.li) {
        item._els.li.remove();
      }
    }
    return keep;
  });
  updateQueueSummary();
});

el.networkSelect.addEventListener("change", (e) => {
  resetBrowserQr();
  updateQrAndUrl(e.target.value);
});

el.copyUrlBtn.addEventListener("click", async () => {
  try {
    await navigator.clipboard.writeText(el.lanUrlInput.value);
    el.copyUrlBtn.textContent = "Copied";
    setTimeout(() => { el.copyUrlBtn.textContent = "Copy"; }, 1500);
  } catch {
    el.lanUrlInput.select();
  }
});

for (const btn of el.modeButtons) {
  btn.addEventListener("click", async () => {
    const mode = btn.dataset.mode;
    const res = await fetch("/api/connection/mode", {
      method: "POST",
      headers: { "Content-Type": "application/json" },
      body: JSON.stringify({ mode }),
    });
    if (res.ok) {
      await fetchInfo();
    }
  });
}

if (el.startPairBtn) {
  el.startPairBtn.addEventListener("click", async () => {
    const res = await fetch("/api/devices/pair/start", { method: "POST" });
    if (res.ok) {
      const pair = await res.json();
      showPairingQr(pair);
      await fetchDevices();
    }
  });
}

if (el.showBrowserQrBtn) {
  el.showBrowserQrBtn.addEventListener("click", () => resetBrowserQr());
}

if (el.refreshDevicesBtn) {
  el.refreshDevicesBtn.addEventListener("click", () => fetchDevices());
}

async function sendClipboardText(inputEl) {
  const text = (inputEl.value || "").trim();
  if (!text) return;
  const senderName = (state.info && state.info.is_local)
    ? (state.info.device_name || "Laptop")
    : "Mobile Browser";
  const res = await fetch("/api/clipboard", {
    method: "POST",
    headers: authHeaders({ "Content-Type": "application/json" }),
    body: JSON.stringify({ text, source_device_name: senderName }),
  });
  if (res.ok) {
    inputEl.value = "";
    await fetchClipboard();
  }
}

if (el.clipboardSendBtn) {
  el.clipboardSendBtn.addEventListener("click", () => sendClipboardText(el.clipboardInput));
}
if (el.refreshClipboardBtn) {
  el.refreshClipboardBtn.addEventListener("click", () => fetchClipboard());
}
if (el.clearClipboardBtn) {
  el.clearClipboardBtn.addEventListener("click", async () => {
    const res = await fetch("/api/clipboard", { method: "DELETE" });
    if (res.ok) await fetchClipboard();
  });
}
if (el.mobileClipboardSendBtn) {
  el.mobileClipboardSendBtn.addEventListener("click", () => sendClipboardText(el.mobileClipboardInput));
}
if (el.mobileClipboardRefreshBtn) {
  el.mobileClipboardRefreshBtn.addEventListener("click", () => fetchClipboard());
}

for (const field of [
  el.saveDirInput,
  el.organizeByCategoryInput,
  el.organizeByDateInput,
  el.deviceNameInput,
  el.maxBatchInput,
  el.maxFileMbInput,
  el.chunkSizeSelect,
  el.autoAcceptInput,
]) {
  if (!field) continue;
  field.addEventListener("input", () => { state.configDirty = true; });
  field.addEventListener("change", () => { state.configDirty = true; });
}

el.configForm.addEventListener("submit", async (e) => {
  e.preventDefault();
  try {
    const res = await fetch("/api/config", {
      method: "POST",
      headers: { "Content-Type": "application/json" },
      body: JSON.stringify({
        save_dir: el.saveDirInput.value.trim(),
        organize_by_category: el.organizeByCategoryInput.checked,
        organize_by_date: el.organizeByDateInput.checked,
        device_name: el.deviceNameInput ? el.deviceNameInput.value.trim() : undefined,
        pin: el.pinConfigInput.value.trim(),
        max_batch_files: Number(el.maxBatchInput.value) || 500,
        max_file_size_mb: Number(el.maxFileMbInput.value) || 4096,
        chunk_size_mb: el.chunkSizeSelect ? Number(el.chunkSizeSelect.value) || 2 : 2,
        auto_accept_trusted: el.autoAcceptInput ? el.autoAcceptInput.value === "true" : false,
      }),
    });
    const data = await res.json();
    if (!res.ok) {
      showNotice(el.configAlert, data.detail || "Unable to save settings.", true);
      return;
    }
    state.configDirty = false;
    showNotice(el.configAlert, `Saved destination: ${data.save_dir}`);
    await fetchInfo();
  } catch {
    showNotice(el.configAlert, "Unable to reach server.", true);
  }
});

el.openFolderBtn.addEventListener("click", async () => {
  try {
    const res = await fetch("/api/open-folder", { method: "POST" });
    if (!res.ok) {
      const err = await res.json();
      showNotice(el.configAlert, err.detail || "Unable to open folder.", true);
    }
  } catch {
    showNotice(el.configAlert, "Unable to reach server.", true);
  }
});

const savedPin = sessionStorage.getItem("gallery_pin");
if (savedPin) {
  el.mobilePinInput.value = savedPin;
}

el.tunnelToggleBtn.addEventListener("click", async () => {
  el.tunnelAlert.classList.add("hidden");
  const isRunning = Boolean(state.info && state.info.tunnel_running);
  const endpoint = isRunning ? "/api/tunnel/stop" : "/api/tunnel/start";
  el.tunnelToggleBtn.disabled = true;
  el.tunnelToggleBtn.textContent = isRunning ? "Stopping" : "Starting";
  try {
    const res = await fetch(endpoint, { method: "POST" });
    const data = await res.json();
    if (!res.ok) {
      showNotice(el.tunnelAlert, data.detail || "Tunnel failed to start.", true);
    } else if (data.live_url) {
      state.selectedUrl = data.live_url;
      showNotice(el.tunnelAlert, "Remote HTTPS tunnel active. Scan the updated QR code.");
    }
  } catch {
    showNotice(el.tunnelAlert, "Unable to toggle tunnel.", true);
  } finally {
    await fetchInfo();
  }
});

async function consumeSharedFiles() {
  if (!("indexedDB" in window)) return;
  try {
    const files = await new Promise((resolve, reject) => {
      const req = indexedDB.open("gallery-sync-share-db", 1);
      req.onupgradeneeded = () => {
        if (!req.result.objectStoreNames.contains("shared-files")) {
          req.result.createObjectStore("shared-files", { autoIncrement: true });
        }
      };
      req.onsuccess = () => {
        const db = req.result;
        const tx = db.transaction("shared-files", "readwrite");
        const store = tx.objectStore("shared-files");
        const getAllReq = store.getAll();
        getAllReq.onsuccess = () => {
          const items = getAllReq.result || [];
          store.clear();
          tx.oncomplete = () => {
            db.close();
            resolve(items);
          };
        };
        tx.onerror = () => {
          db.close();
          reject(tx.error);
        };
      };
      req.onerror = () => reject(req.error);
    });
    if (files && files.length > 0) {
      applyDeviceMode(false);
      enqueueFiles(files);
      if (window.location.search.includes("shared=1")) {
        history.replaceState(null, "", "/");
      }
    }
  } catch {
    // Ignore IndexedDB unavailability in restricted contexts.
  }
}

if ("serviceWorker" in navigator) {
  navigator.serviceWorker.register("/sw.js").catch(() => {});
}

(async () => {
  if (savedPin) {
    await authenticatePin(savedPin).catch(() => {});
  }
  await fetchInfo();
  await consumeSharedFiles();
})();

state.pollTimer = setInterval(() => {
  if (state.mode === "laptop" || state.mode === "mobile") {
    fetchInfo();
  }
}, 4000);

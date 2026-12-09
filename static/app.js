const MAX_THUMBNAIL_PREVIEWS = 60;

const state = {
  info: null,
  mode: null,
  selectedUrl: null,
  queue: [],
  activeUploads: 0,
  maxConcurrency: 3,
  pollTimer: null,
  infoRefreshTimer: null,
  configDirty: false,
};

const el = {
  connStatus: document.getElementById("connStatus"),
  connStatusText: document.getElementById("connStatusText"),
  modeBadge: document.getElementById("modeBadge"),
  mobileView: document.getElementById("mobileView"),
  laptopView: document.getElementById("laptopView"),
  dropZone: document.getElementById("dropZone"),
  mobileSaveDir: document.getElementById("mobileSaveDir"),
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
  qrImage: document.getElementById("qrImage"),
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
  pinConfigInput: document.getElementById("pinConfigInput"),
  maxBatchInput: document.getElementById("maxBatchInput"),
  maxFileMbInput: document.getElementById("maxFileMbInput"),
  saveConfigBtn: document.getElementById("saveConfigBtn"),
  openFolderBtn: document.getElementById("openFolderBtn"),
  configAlert: document.getElementById("configAlert"),
  statsSaveDir: document.getElementById("statsSaveDir"),
  statFileCount: document.getElementById("statFileCount"),
  statTotalBytes: document.getElementById("statTotalBytes"),
  statSessionUploads: document.getElementById("statSessionUploads"),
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
    <td colspan="3">
      <div class="empty-state">
        <svg class="icon empty-icon" viewBox="0 0 24 24" aria-hidden="true">
          <rect x="3" y="4" width="18" height="16" rx="2.5"/>
          <circle cx="8.5" cy="9.5" r="1.5"/>
          <path d="m4 17 5-5 4 4 3-3 4 4"/>
        </svg>
        <div class="empty-title">No transfers yet</div>
        <div class="empty-sub">Files sent from your phone will appear here.</div>
      </div>
    </td>
  </tr>
`;

const BADGE_MAP = {
  queued: ["badge-queued", "Queued"],
  uploading: ["badge-uploading", "0%"],
  saved: ["badge-saved", "Saved"],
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

function escapeHtml(str) {
  return String(str)
    .replaceAll("&", "&amp;")
    .replaceAll("<", "&lt;")
    .replaceAll(">", "&gt;")
    .replaceAll('"', "&quot;");
}

function showNotice(target, message, isError = false) {
  target.textContent = message;
  target.classList.remove("hidden", "is-error");
  if (isError) {
    target.classList.add("is-error");
  }
}

function hideNotice(target) {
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
  el.qrImage.src = `/api/qr.svg?url=${encodeURIComponent(url)}`;
}

function getActivePin() {
  return el.mobilePinInput.value.trim() || sessionStorage.getItem("gallery_pin") || "";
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

async function fetchInfo() {
  try {
    const res = await fetch("/api/info", { cache: "no-store" });
    if (!res.ok) throw new Error("Server unreachable");
    const info = await res.json();
    state.info = info;

    el.connStatus.classList.remove("offline");
    el.connStatusText.textContent = "Connected";

    if (state.mode === null) {
      applyDeviceMode(Boolean(info.is_local));
    }

    const tags = [];
    if (info.organize_by_category !== false) tags.push("Images/Videos/PDFs");
    if (info.organize_by_date) tags.push("YYYY-MM");
    const dirSuffix = tags.length ? ` (${tags.join(" · ")})` : "";
    el.mobileSaveDir.textContent = `${info.save_dir}${dirSuffix}`;
    el.pinCard.classList.toggle("hidden", !info.pin_required);

    const maxBatch = info.max_batch_files || 500;
    const maxMb = info.max_file_size_mb || 4096;
    el.batchLimitsText.textContent = `Up to ${maxBatch} files per batch · Max ${maxMb} MB per file`;

    if (!state.configDirty) {
      el.saveDirInput.value = info.save_dir;
      el.organizeByCategoryInput.checked = info.organize_by_category !== false;
      el.organizeByDateInput.checked = Boolean(info.organize_by_date);
      el.maxBatchInput.value = String(maxBatch);
      el.maxFileMbInput.value = String(maxMb);
    }

    el.remoteConfigNotice.classList.toggle("hidden", info.is_local);
    el.saveConfigBtn.disabled = !info.is_local;
    el.openFolderBtn.disabled = !info.is_local;
    el.saveDirInput.readOnly = !info.is_local;
    el.organizeByCategoryInput.disabled = !info.is_local;
    el.organizeByDateInput.disabled = !info.is_local;
    el.pinConfigInput.disabled = !info.is_local;
    el.maxBatchInput.disabled = !info.is_local;
    el.maxFileMbInput.disabled = !info.is_local;

    el.tunnelBox.classList.toggle("hidden", !info.is_local);
    if (info.tunnel_running && info.live_url) {
      el.tunnelStatus.textContent = info.live_url;
      el.tunnelToggleBtn.textContent = "Stop";
    } else if (info.tunnel_error) {
      el.tunnelStatus.textContent = info.tunnel_error;
      el.tunnelToggleBtn.textContent = "Go Live";
    } else if (!info.cloudflared_installed) {
      el.tunnelStatus.textContent = "Requires cloudflared or Tailscale";
      el.tunnelToggleBtn.textContent = "Go Live";
    } else {
      el.tunnelStatus.textContent = info.pin_required
        ? "Ready for remote access"
        : "Set an upload PIN to enable";
      el.tunnelToggleBtn.textContent = "Go Live";
    }
    el.tunnelToggleBtn.disabled = false;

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
    el.statSessionUploads.textContent = String((info.recent_uploads || []).length);

    if (!info.recent_files || info.recent_files.length === 0) {
      el.recentFilesBody.innerHTML = EMPTY_FILES_HTML;
    } else {
      el.recentFilesBody.innerHTML = info.recent_files
        .map((f) => {
          const dt = new Date(f.modified_at).toLocaleString();
          return `<tr><td class="mono">${escapeHtml(f.name)}</td><td class="tabular">${formatBytes(f.size)}</td><td class="tabular">${escapeHtml(dt)}</td></tr>`;
        })
        .join("");
    }

    if (info.is_local) {
      renderOutboxList(info.outbox_files || []);
    } else {
      renderMobileInbox(info);
    }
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

  const badgeEl = document.createElement("span");
  badgeEl.className = "badge badge-queued tabular";
  badgeEl.textContent = "Queued";
  li.appendChild(badgeEl);

  item._els = { li, nameEl, subEl, fillEl, badgeEl };
  return li;
}

function updateQueueItemElement(item) {
  if (!item._els) return;
  const { nameEl, subEl, fillEl, badgeEl } = item._els;
  const itemPct = item.file.size > 0 ? Math.min(100, Math.round((item.loaded / item.file.size) * 100)) : 100;

  nameEl.textContent = item.savedName || item.file.name;
  subEl.textContent = `${formatBytes(item.file.size)}${item.message ? " · " + item.message : ""}`;
  fillEl.style.width = `${itemPct}%`;

  const [cls, defaultLabel] = BADGE_MAP[item.status] || ["badge-queued", item.status];
  badgeEl.className = `badge ${cls} tabular`;
  badgeEl.textContent = item.status === "uploading" ? `${itemPct}%` : defaultLabel;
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
  el.queueSummary.textContent = `${items.length} selected · ${savedCount} saved · ${dupCount} skipped · ${errCount} failed`;
  el.retryFailedBtn.classList.toggle("hidden", errCount === 0);
}

function releaseItemThumbnail(item) {
  if (item.thumbUrl) {
    URL.revokeObjectURL(item.thumbUrl);
    item.thumbUrl = null;
  }
}

function pumpQueue() {
  while (state.activeUploads < state.maxConcurrency) {
    const nextItem = state.queue.find((item) => item.status === "queued");
    if (!nextItem) break;
    startUpload(nextItem);
  }
}

function startUpload(item) {
  item.status = "uploading";
  item.loaded = 0;
  item.message = "";
  state.activeUploads += 1;
  updateQueueItemElement(item);
  updateQueueSummary();

  const xhr = new XMLHttpRequest();
  xhr.open("POST", "/api/upload");
  xhr.setRequestHeader("X-File-Name", encodeURIComponent(item.file.name));
  xhr.setRequestHeader("X-Last-Modified", String(item.file.lastModified || ""));
  xhr.setRequestHeader("X-File-Size", String(item.file.size));
  const pin = getActivePin();
  if (pin) {
    sessionStorage.setItem("gallery_pin", pin);
    xhr.setRequestHeader("X-Auth-Pin", pin);
  }

  let lastProgressPaint = 0;
  xhr.upload.onprogress = (evt) => {
    if (!evt.lengthComputable) return;
    item.loaded = evt.loaded;
    const now = performance.now();
    if (now - lastProgressPaint >= 100 || evt.loaded >= evt.total) {
      lastProgressPaint = now;
      updateQueueItemElement(item);
      updateQueueSummary();
    }
  };

  xhr.onload = () => {
    state.activeUploads -= 1;
    if (xhr.status >= 200 && xhr.status < 300) {
      try {
        const data = JSON.parse(xhr.responseText);
        item.loaded = item.file.size;
        item.savedName = data.filename || item.file.name;
        if (data.status === "duplicate") {
          item.status = "duplicate";
          item.message = "Already in folder";
        } else if (typeof data.bytes === "number" && data.bytes !== item.file.size) {
          item.status = "error";
          item.message = `Size mismatch (${data.bytes} of ${item.file.size} bytes)`;
        } else {
          item.status = "saved";
          item.message = "Original quality";
        }
      } catch {
        item.status = "saved";
        item.loaded = item.file.size;
      }
      if (state.queue.length > MAX_THUMBNAIL_PREVIEWS && item.status !== "error") {
        releaseItemThumbnail(item);
      }
      scheduleInfoRefresh();
    } else {
      item.status = "error";
      try {
        const err = JSON.parse(xhr.responseText);
        item.message = err.detail || `HTTP ${xhr.status}`;
      } catch {
        item.message = `HTTP ${xhr.status}`;
      }
    }
    updateQueueItemElement(item);
    updateQueueSummary();
    pumpQueue();
  };

  xhr.onerror = () => {
    state.activeUploads -= 1;
    item.status = "error";
    item.message = "Connection failed. Check Wi-Fi.";
    updateQueueItemElement(item);
    updateQueueSummary();
    pumpQueue();
  };

  xhr.send(item.file);
}

function enqueueFiles(fileList) {
  const incoming = Array.from(fileList || []);
  if (incoming.length === 0) return;

  hideNotice(el.mobileAlert);

  const maxBatchFiles = (state.info && state.info.max_batch_files) || 500;
  const maxFileMb = (state.info && state.info.max_file_size_mb) || 4096;
  const maxBytes = maxFileMb * 1024 * 1024;
  const pendingCount = state.queue.filter(
    (item) => item.status === "queued" || item.status === "uploading"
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
      status: "queued",
      message: "",
      savedName: null,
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
            staged += 1;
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
      `Shared ${staged} file(s). ${skipped ? `${skipped} skipped (${lastErr || "invalid/oversized"}).` : ""}`,
      staged === 0
    );
  } else if (staged > 0) {
    showNotice(el.outboxAlert, `Ready on phone: ${staged} file(s) shared.`);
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
    if (item.status === "error") {
      item.status = "queued";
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
    const keep = item.status === "queued" || item.status === "uploading" || item.status === "error";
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

for (const field of [el.saveDirInput, el.organizeByCategoryInput, el.organizeByDateInput, el.maxBatchInput, el.maxFileMbInput]) {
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
        pin: el.pinConfigInput.value.trim(),
        max_batch_files: Number(el.maxBatchInput.value) || 500,
        max_file_size_mb: Number(el.maxFileMbInput.value) || 4096,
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
}, 3000);

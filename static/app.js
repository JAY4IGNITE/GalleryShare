const state = {
  info: null,
  activeTab: null,
  selectedUrl: null,
  queue: [],
  activeUploads: 0,
  maxConcurrency: 2,
  pollTimer: null,
  configDirty: false,
};

const el = {
  connStatus: document.getElementById("connStatus"),
  connStatusText: document.getElementById("connStatusText"),
  installAppBtn: document.getElementById("installAppBtn"),
  tabMobile: document.getElementById("tabMobile"),
  tabLaptop: document.getElementById("tabLaptop"),
  mobileView: document.getElementById("mobileView"),
  laptopView: document.getElementById("laptopView"),
  mobileSaveDir: document.getElementById("mobileSaveDir"),
  pinCard: document.getElementById("pinCard"),
  mobilePinInput: document.getElementById("mobilePinInput"),
  pickAllBtn: document.getElementById("pickAllBtn"),
  pickImagesBtn: document.getElementById("pickImagesBtn"),
  pickRawBtn: document.getElementById("pickRawBtn"),
  fileInputAll: document.getElementById("fileInputAll"),
  fileInputImages: document.getElementById("fileInputImages"),
  fileInputRaw: document.getElementById("fileInputRaw"),
  queueCard: document.getElementById("queueCard"),
  queueSummary: document.getElementById("queueSummary"),
  overallProgressFill: document.getElementById("overallProgressFill"),
  queueList: document.getElementById("queueList"),
  retryFailedBtn: document.getElementById("retryFailedBtn"),
  clearDoneBtn: document.getElementById("clearDoneBtn"),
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
  organizeByDateInput: document.getElementById("organizeByDateInput"),
  pinConfigInput: document.getElementById("pinConfigInput"),
  saveConfigBtn: document.getElementById("saveConfigBtn"),
  openFolderBtn: document.getElementById("openFolderBtn"),
  configAlert: document.getElementById("configAlert"),
  statsSaveDir: document.getElementById("statsSaveDir"),
  statFileCount: document.getElementById("statFileCount"),
  statTotalBytes: document.getElementById("statTotalBytes"),
  statSessionUploads: document.getElementById("statSessionUploads"),
  recentFilesBody: document.getElementById("recentFilesBody"),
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

function showAlert(target, message, isError = false) {
  target.textContent = message;
  target.classList.remove("hidden", "alert-success", "alert-error");
  target.classList.add(isError ? "alert-error" : "alert-success");
}

function setTab(tab) {
  state.activeTab = tab;
  const isMobile = tab === "mobile";
  el.tabMobile.setAttribute("aria-selected", String(isMobile));
  el.tabLaptop.setAttribute("aria-selected", String(!isMobile));
  el.mobileView.classList.toggle("hidden", !isMobile);
  el.laptopView.classList.toggle("hidden", isMobile);
}

function updateQrAndUrl(url) {
  state.selectedUrl = url;
  el.lanUrlInput.value = url;
  el.qrImage.src = `/api/qr.svg?url=${encodeURIComponent(url)}`;
}

async function fetchInfo() {
  try {
    const res = await fetch("/api/info", { cache: "no-store" });
    if (!res.ok) throw new Error("Server unreachable");
    const info = await res.json();
    state.info = info;

    el.connStatus.classList.remove("offline");
    el.connStatusText.textContent = "Connected";

    if (state.activeTab === null) {
      setTab(info.is_local ? "laptop" : "mobile");
    }

    const dirSuffix = info.organize_by_date ? " (YYYY-MM subfolders)" : "";
    el.mobileSaveDir.textContent = `${info.save_dir}${dirSuffix}`;
    el.pinCard.classList.toggle("hidden", !info.pin_required);

    if (!state.configDirty) {
      el.saveDirInput.value = info.save_dir;
      el.organizeByDateInput.checked = Boolean(info.organize_by_date);
    }

    el.remoteConfigNotice.classList.toggle("hidden", info.is_local);
    el.saveConfigBtn.disabled = !info.is_local;
    el.openFolderBtn.disabled = !info.is_local;
    el.saveDirInput.readOnly = !info.is_local;
    el.organizeByDateInput.disabled = !info.is_local;
    el.pinConfigInput.disabled = !info.is_local;

    el.tunnelBox.classList.toggle("hidden", !info.is_local);
    if (info.tunnel_running && info.live_url) {
      el.tunnelStatus.textContent = `Live at ${info.live_url}`;
      el.tunnelToggleBtn.textContent = "Stop Tunnel";
    } else if (info.tunnel_error) {
      el.tunnelStatus.textContent = info.tunnel_error;
      el.tunnelToggleBtn.textContent = "Go Live";
    } else if (!info.cloudflared_installed) {
      el.tunnelStatus.textContent = "Install cloudflared (winget install Cloudflare.cloudflared) or use Tailscale";
      el.tunnelToggleBtn.textContent = "Go Live";
    } else {
      el.tunnelStatus.textContent = info.pin_required
        ? "Off — click Go Live for an HTTPS link usable anywhere"
        : "Set an Upload PIN first before going live";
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
      el.recentFilesBody.innerHTML = '<tr><td colspan="3" class="muted-cell">No files in folder yet.</td></tr>';
    } else {
      el.recentFilesBody.innerHTML = info.recent_files
        .map((f) => {
          const dt = new Date(f.modified_at).toLocaleString();
          return `<tr><td class="mono">${escapeHtml(f.name)}</td><td>${formatBytes(f.size)}</td><td>${escapeHtml(dt)}</td></tr>`;
        })
        .join("");
    }
  } catch {
    el.connStatus.classList.add("offline");
    el.connStatusText.textContent = "Disconnected";
  }
}

function renderQueue() {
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
  el.queueSummary.textContent = `${items.length} selected · ${savedCount} saved · ${dupCount} duplicates skipped · ${errCount} failed`;
  el.retryFailedBtn.classList.toggle("hidden", errCount === 0);

  el.queueList.innerHTML = "";
  for (const item of items) {
    const li = document.createElement("li");
    li.className = "queue-item";

    if (item.thumbUrl) {
      const img = document.createElement("img");
      img.className = "thumb";
      img.src = item.thumbUrl;
      img.alt = "";
      li.appendChild(img);
    } else {
      const icon = document.createElement("div");
      icon.className = "thumb";
      icon.textContent = item.file.type.startsWith("video/") ? "VID" : "FILE";
      li.appendChild(icon);
    }

    const meta = document.createElement("div");
    meta.className = "queue-meta";
    const itemPct = item.file.size > 0 ? Math.min(100, Math.round((item.loaded / item.file.size) * 100)) : 100;
    meta.innerHTML = `
      <div class="queue-name">${escapeHtml(item.savedName || item.file.name)}</div>
      <div class="queue-sub">${formatBytes(item.file.size)}${item.message ? " · " + escapeHtml(item.message) : ""}</div>
      <div class="progress-wrap"><div class="progress-fill" style="width:${itemPct}%"></div></div>
    `;
    li.appendChild(meta);

    const badge = document.createElement("span");
    const badgeMap = {
      queued: ["badge-queued", "Queued"],
      uploading: ["badge-uploading", `${itemPct}%`],
      saved: ["badge-saved", "Saved"],
      duplicate: ["badge-duplicate", "Already saved"],
      error: ["badge-error", "Failed"],
    };
    const [cls, label] = badgeMap[item.status] || ["badge-queued", item.status];
    badge.className = `badge ${cls}`;
    badge.textContent = label;
    li.appendChild(badge);

    el.queueList.appendChild(li);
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
  renderQueue();

  const xhr = new XMLHttpRequest();
  xhr.open("POST", "/api/upload");
  xhr.setRequestHeader("X-File-Name", encodeURIComponent(item.file.name));
  xhr.setRequestHeader("X-Last-Modified", String(item.file.lastModified || ""));
  xhr.setRequestHeader("X-File-Size", String(item.file.size));
  const pin = el.mobilePinInput.value.trim() || sessionStorage.getItem("gallery_pin") || "";
  if (pin) {
    sessionStorage.setItem("gallery_pin", pin);
    xhr.setRequestHeader("X-Auth-Pin", pin);
  }

  xhr.upload.onprogress = (evt) => {
    if (evt.lengthComputable) {
      item.loaded = evt.loaded;
      renderQueue();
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
          item.message = "Duplicate skipped";
        } else if (typeof data.bytes === "number" && data.bytes !== item.file.size) {
          item.status = "error";
          item.message = `Size mismatch (${data.bytes} of ${item.file.size} bytes)`;
        } else {
          item.status = "saved";
          item.message = "Original quality stored";
        }
      } catch {
        item.status = "saved";
        item.loaded = item.file.size;
      }
      fetchInfo();
    } else {
      item.status = "error";
      try {
        const err = JSON.parse(xhr.responseText);
        item.message = err.detail || `HTTP ${xhr.status}`;
      } catch {
        item.message = `HTTP ${xhr.status}`;
      }
    }
    renderQueue();
    pumpQueue();
  };

  xhr.onerror = () => {
    state.activeUploads -= 1;
    item.status = "error";
    item.message = "Network error — check Wi-Fi";
    renderQueue();
    pumpQueue();
  };

  xhr.send(item.file);
}

function enqueueFiles(fileList) {
  const files = Array.from(fileList || []);
  if (files.length === 0) return;

  for (const file of files) {
    const thumbUrl = file.type.startsWith("image/") ? URL.createObjectURL(file) : null;
    state.queue.push({
      id: crypto.randomUUID ? crypto.randomUUID() : String(Math.random()),
      file,
      thumbUrl,
      loaded: 0,
      status: "queued",
      message: "",
      savedName: null,
    });
  }
  renderQueue();
  pumpQueue();
}

el.tabMobile.addEventListener("click", () => setTab("mobile"));
el.tabLaptop.addEventListener("click", () => setTab("laptop"));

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

el.retryFailedBtn.addEventListener("click", () => {
  for (const item of state.queue) {
    if (item.status === "error") {
      item.status = "queued";
      item.loaded = 0;
      item.message = "";
    }
  }
  renderQueue();
  pumpQueue();
});

el.clearDoneBtn.addEventListener("click", () => {
  state.queue = state.queue.filter((item) => {
    const keep = item.status === "queued" || item.status === "uploading" || item.status === "error";
    if (!keep && item.thumbUrl) {
      URL.revokeObjectURL(item.thumbUrl);
    }
    return keep;
  });
  renderQueue();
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

el.saveDirInput.addEventListener("input", () => { state.configDirty = true; });
el.organizeByDateInput.addEventListener("change", () => { state.configDirty = true; });

el.configForm.addEventListener("submit", async (e) => {
  e.preventDefault();
  try {
    const res = await fetch("/api/config", {
      method: "POST",
      headers: { "Content-Type": "application/json" },
      body: JSON.stringify({
        save_dir: el.saveDirInput.value.trim(),
        organize_by_date: el.organizeByDateInput.checked,
        pin: el.pinConfigInput.value.trim(),
      }),
    });
    const data = await res.json();
    if (!res.ok) {
      showAlert(el.configAlert, data.detail || "Failed to save folder path", true);
      return;
    }
    state.configDirty = false;
    showAlert(el.configAlert, `Saved! Photos will now go directly into: ${data.save_dir}`);
    await fetchInfo();
  } catch {
    showAlert(el.configAlert, "Could not reach laptop server.", true);
  }
});

el.openFolderBtn.addEventListener("click", async () => {
  try {
    const res = await fetch("/api/open-folder", { method: "POST" });
    if (!res.ok) {
      const err = await res.json();
      showAlert(el.configAlert, err.detail || "Could not open folder", true);
    }
  } catch {
    showAlert(el.configAlert, "Could not reach laptop server.", true);
  }
});

const savedPin = sessionStorage.getItem("gallery_pin");
if (savedPin) {
  el.mobilePinInput.value = savedPin;
}

let deferredInstallPrompt = null;
window.addEventListener("beforeinstallprompt", (event) => {
  event.preventDefault();
  deferredInstallPrompt = event;
  el.installAppBtn.classList.remove("hidden");
});

el.installAppBtn.addEventListener("click", async () => {
  if (!deferredInstallPrompt) return;
  deferredInstallPrompt.prompt();
  await deferredInstallPrompt.userChoice;
  deferredInstallPrompt = null;
  el.installAppBtn.classList.add("hidden");
});

el.tunnelToggleBtn.addEventListener("click", async () => {
  el.tunnelAlert.classList.add("hidden");
  const isRunning = Boolean(state.info && state.info.tunnel_running);
  const endpoint = isRunning ? "/api/tunnel/stop" : "/api/tunnel/start";
  el.tunnelToggleBtn.disabled = true;
  el.tunnelToggleBtn.textContent = isRunning ? "Stopping..." : "Starting...";
  try {
    const res = await fetch(endpoint, { method: "POST" });
    const data = await res.json();
    if (!res.ok) {
      showAlert(el.tunnelAlert, data.detail || "Tunnel action failed", true);
    } else if (data.live_url) {
      state.selectedUrl = data.live_url;
      showAlert(el.tunnelAlert, "Live HTTPS tunnel active! Scan the updated QR code on your phone.");
    }
  } catch {
    showAlert(el.tunnelAlert, "Could not toggle tunnel.", true);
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
      setTab("mobile");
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

fetchInfo().then(() => consumeSharedFiles());
state.pollTimer = setInterval(() => {
  if (state.activeTab === "laptop") {
    fetchInfo();
  }
}, 2500);

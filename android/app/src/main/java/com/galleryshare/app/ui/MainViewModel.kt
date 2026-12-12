package com.galleryshare.app.ui

import android.app.Application
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.galleryshare.app.core.discovery.DiscoveryDiagnostics
import com.galleryshare.app.core.discovery.NetworkDiscoveryManager
import com.galleryshare.app.core.network.HttpSyncClient
import com.galleryshare.app.core.security.SecurityStore
import com.galleryshare.app.core.storage.LocalFileStore
import com.galleryshare.app.core.transfer.ChunkTransferEngine
import com.galleryshare.app.model.AppSettings
import com.galleryshare.app.model.ClipboardSnippet
import com.galleryshare.app.model.ConnectionMode
import com.galleryshare.app.model.InboxRemoteFile
import com.galleryshare.app.model.LocalStoredFile
import com.galleryshare.app.model.PairedDevice
import com.galleryshare.app.model.PeerDevice
import com.galleryshare.app.model.PendingUriItem
import com.galleryshare.app.model.TransferRecord
import com.galleryshare.app.model.TransferState
import com.galleryshare.app.service.TransferForegroundService
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import org.json.JSONObject
import java.net.URI
import java.net.URLDecoder
import java.util.UUID

class MainViewModel(application: Application) : AndroidViewModel(application) {
    private val securityStore = SecurityStore(application)
    val fileStore = LocalFileStore(application)
    private val httpClient = HttpSyncClient()
    private val transferEngine = ChunkTransferEngine(application.contentResolver, httpClient)
    val discoveryManager = NetworkDiscoveryManager(application)

    private val _settings = MutableStateFlow(securityStore.loadSettings())
    val settings: StateFlow<AppSettings> = _settings.asStateFlow()

    private val _pairedDevices = MutableStateFlow(securityStore.loadPairedDevices())
    val pairedDevices: StateFlow<List<PairedDevice>> = _pairedDevices.asStateFlow()

    val nearbyPeers: StateFlow<List<PeerDevice>> = discoveryManager.peers
    val diagnostics: StateFlow<DiscoveryDiagnostics> = discoveryManager.diagnostics

    private val _pendingSendItems = MutableStateFlow<List<PendingUriItem>>(emptyList())
    val pendingSendItems: StateFlow<List<PendingUriItem>> = _pendingSendItems.asStateFlow()

    private val _transfers = MutableStateFlow<List<TransferRecord>>(emptyList())
    val transfers: StateFlow<List<TransferRecord>> = _transfers.asStateFlow()

    private val _inboxFiles = MutableStateFlow<List<InboxRemoteFile>>(emptyList())
    val inboxFiles: StateFlow<List<InboxRemoteFile>> = _inboxFiles.asStateFlow()

    private val _localFiles = MutableStateFlow<List<LocalStoredFile>>(emptyList())
    val localFiles: StateFlow<List<LocalStoredFile>> = _localFiles.asStateFlow()

    private val _clipboard = MutableStateFlow<List<ClipboardSnippet>>(emptyList())
    val clipboard: StateFlow<List<ClipboardSnippet>> = _clipboard.asStateFlow()

    private val _connectionHealthy = MutableStateFlow(false)
    val connectionHealthy: StateFlow<Boolean> = _connectionHealthy.asStateFlow()

    private val _statusMessage = MutableStateFlow<String?>(null)
    val statusMessage: StateFlow<String?> = _statusMessage.asStateFlow()

    private val _selectedTargetUrl = MutableStateFlow(_settings.value.serverUrl)
    val selectedTargetUrl: StateFlow<String> = _selectedTargetUrl.asStateFlow()

    init {
        discoveryManager.startDiscovery()
        refreshLocalFiles()
        if (_selectedTargetUrl.value.isNotBlank()) {
            refreshRemoteState()
        }
    }

    override fun onCleared() {
        super.onCleared()
        discoveryManager.stopDiscovery()
    }

    fun clearMessage() {
        _statusMessage.value = null
    }

    fun postMessage(msg: String) {
        _statusMessage.value = msg
    }

    fun updateSettings(transform: (AppSettings) -> AppSettings) {
        val next = transform(_settings.value)
        _settings.value = next
        securityStore.saveSettings(next)
        if (next.serverUrl.isNotBlank()) {
            _selectedTargetUrl.value = next.serverUrl
        }
    }

    fun selectPeer(peer: PeerDevice) {
        val url = peer.httpBaseUrl
        if (!NetworkDiscoveryManager.isUrlPermittedForMode(url, _settings.value.connectionMode)) {
            postMessage("Blocked $url while Offline Direct mode is active.")
            return
        }
        _selectedTargetUrl.value = url
        updateSettings { it.copy(serverUrl = url, tcpPort = peer.tcpPort) }
        refreshRemoteState()
    }

    fun selectPairedDevice(device: PairedDevice) {
        if (!NetworkDiscoveryManager.isUrlPermittedForMode(device.hostUrl, _settings.value.connectionMode)) {
            postMessage("Blocked remote URL while Offline Direct mode is active.")
            return
        }
        _selectedTargetUrl.value = device.hostUrl
        updateSettings { it.copy(serverUrl = device.hostUrl, tcpPort = device.tcpPort) }
        refreshRemoteState()
    }

    fun refreshLocalFiles() {
        _localFiles.value = fileStore.listReceivedFiles(_settings.value.downloadTreeUri)
    }

    fun refreshRemoteState() {
        val url = _selectedTargetUrl.value.ifBlank { _settings.value.serverUrl }
        if (url.isBlank()) {
            _connectionHealthy.value = false
            return
        }
        if (!NetworkDiscoveryManager.isUrlPermittedForMode(url, _settings.value.connectionMode)) {
            _connectionHealthy.value = false
            postMessage("Offline Direct mode blocks remote URLs.")
            return
        }
        val token = tokenForUrl(url)
        val pin = _settings.value.pin
        viewModelScope.launch {
            runCatching {
                httpClient.fetchInfo(url, token, pin)
                _inboxFiles.value = httpClient.fetchOutbox(url, token, pin)
                _clipboard.value = httpClient.fetchClipboard(url, token, pin)
                _connectionHealthy.value = true
            }.onFailure { err ->
                _connectionHealthy.value = false
                postMessage(err.message ?: "Unable to connect to $url")
            }
        }
    }

    fun addSelectedUris(uris: List<Uri>) {
        if (uris.isEmpty()) return
        val added = uris.map { fileStore.inspectUri(it) }
        _pendingSendItems.value = _pendingSendItems.value + added
    }

    fun addSelectedFolder(treeUri: Uri) {
        viewModelScope.launch {
            val items = fileStore.collectFolderTree(treeUri)
            if (items.isEmpty()) {
                postMessage("No files found inside selected folder.")
            } else {
                _pendingSendItems.value = _pendingSendItems.value + items
                postMessage("Added ${items.size} file(s) from folder.")
            }
        }
    }

    fun removePendingItem(item: PendingUriItem) {
        _pendingSendItems.value = _pendingSendItems.value.filterNot { it.uri == item.uri }
    }

    fun clearPendingItems() {
        _pendingSendItems.value = emptyList()
    }

    fun startSendingPending(preferTcp: Boolean = true) {
        val items = _pendingSendItems.value
        val targetUrl = _selectedTargetUrl.value.ifBlank { _settings.value.serverUrl }
        if (items.isEmpty()) {
            postMessage("Select at least one file first.")
            return
        }
        if (targetUrl.isBlank()) {
            postMessage("Connect or select a target device first.")
            return
        }
        if (!NetworkDiscoveryManager.isUrlPermittedForMode(targetUrl, _settings.value.connectionMode)) {
            postMessage("Offline Direct mode only allows local hotspot/LAN IP addresses.")
            return
        }

        val curSettings = _settings.value
        val chunkBytes = curSettings.chunkSizeMb * 1024 * 1024
        val newRecords = items.map { item ->
            TransferRecord(
                localId = UUID.randomUUID().toString(),
                filename = item.filename,
                sizeBytes = item.sizeBytes,
                mimeType = item.mimeType,
                direction = "outgoing",
                targetName = targetUrl,
                chunkSizeBytes = chunkBytes,
                sourceUri = item.uri,
                relativeSubdir = item.relativeSubdir,
                state = TransferState.QUEUED,
            )
        }
        _transfers.value = newRecords + _transfers.value
        _pendingSendItems.value = emptyList()

        viewModelScope.launch {
            val token = tokenForUrl(targetUrl)
            val parsedHost = runCatching { URI(targetUrl).host }.getOrNull()
            val canTcp = preferTcp && !targetUrl.startsWith("https://", ignoreCase = true) && !parsedHost.isNullOrBlank()

            for (initial in newRecords) {
                if (currentRecordState(initial.localId) == TransferState.CANCELLED) continue
                runCatching {
                    TransferForegroundService.update(
                        getApplication(),
                        "Sending ${initial.filename}",
                        "Verifying SHA-256 & streaming...",
                        0,
                    )
                    val result = if (canTcp && parsedHost != null) {
                        val tcpAttempt = runCatching {
                            transferEngine.uploadOverTcp(
                                host = parsedHost,
                                port = curSettings.tcpPort,
                                httpBaseUrl = targetUrl,
                                token = token,
                                pin = curSettings.pin,
                                deviceId = curSettings.deviceId,
                                deviceName = curSettings.deviceName,
                                record = initial,
                                encrypt = true,
                                isPausedOrCancelled = { currentRecordState(initial.localId) },
                                onProgress = { updated ->
                                    upsertTransfer(updated)
                                    val pct = (updated.progressFraction * 100).toInt()
                                    if (curSettings.notificationsEnabled) {
                                        TransferForegroundService.update(
                                            getApplication(),
                                            "Sending ${updated.filename}",
                                            "$pct% · ${updated.transportUsed}",
                                            pct,
                                        )
                                    }
                                },
                            )
                        }
                        tcpAttempt.getOrElse { err ->
                            val msg = err.message.orEmpty()
                            val blockedByDecision = currentRecordState(initial.localId) in setOf(
                                TransferState.PAUSED,
                                TransferState.CANCELLED,
                            ) || msg.contains("rejected", ignoreCase = true) ||
                                msg.contains("cancelled", ignoreCase = true) ||
                                msg.contains("Authentication", ignoreCase = true)
                            if (blockedByDecision) throw err
                            transferEngine.uploadChunkedOverHttp(
                                baseUrl = targetUrl,
                                token = token,
                                pin = curSettings.pin,
                                deviceId = curSettings.deviceId,
                                deviceName = curSettings.deviceName,
                                record = initial,
                                isPausedOrCancelled = { currentRecordState(initial.localId) },
                                onProgress = { updated -> upsertTransfer(updated) },
                            )
                        }
                    } else {
                        transferEngine.uploadChunkedOverHttp(
                            baseUrl = targetUrl,
                            token = token,
                            pin = curSettings.pin,
                            deviceId = curSettings.deviceId,
                            deviceName = curSettings.deviceName,
                            record = initial,
                            isPausedOrCancelled = { currentRecordState(initial.localId) },
                            onProgress = { updated -> upsertTransfer(updated) },
                        )
                    }
                    upsertTransfer(result)
                    if (curSettings.notificationsEnabled && result.state == TransferState.COMPLETED) {
                        TransferForegroundService.notifyCompletion(
                            getApplication(),
                            "Sent ${result.filename}",
                            "SHA-256 verified · ${result.transportUsed}",
                        )
                    }
                }.onFailure { err ->
                    val existing = _transfers.value.firstOrNull { it.localId == initial.localId } ?: initial
                    upsertTransfer(
                        existing.copy(
                            state = TransferState.FAILED,
                            errorMessage = err.message ?: "Transfer failed",
                        )
                    )
                }
            }
            TransferForegroundService.stop(getApplication())
            refreshRemoteState()
        }
    }

    fun downloadInboxFile(item: InboxRemoteFile) {
        val url = _selectedTargetUrl.value.ifBlank { _settings.value.serverUrl }
        if (url.isBlank()) return
        val token = tokenForUrl(url)
        val pin = _settings.value.pin
        val recId = UUID.randomUUID().toString()
        val initial = TransferRecord(
            localId = recId,
            remoteTransferId = item.id,
            filename = item.name,
            sizeBytes = item.sizeBytes,
            mimeType = LocalFileStore.guessMime(item.name),
            direction = "incoming",
            targetName = item.senderName,
            state = TransferState.ACTIVE,
            transportUsed = "HTTP",
        )
        _transfers.value = listOf(initial) + _transfers.value

        viewModelScope.launch {
            runCatching {
                TransferForegroundService.update(getApplication(), "Receiving ${item.name}", "Downloading...", 0)
                val stored = httpClient.streamDownloadOutbox(url, item.id, token, pin) { stream, _ ->
                    kotlinx.coroutines.runBlocking {
                        fileStore.saveDownloadedStream(item.name, _settings.value.downloadTreeUri, stream)
                    }
                }
                upsertTransfer(
                    initial.copy(
                        bytesTransferred = stored.sizeBytes,
                        verifiedSha256 = stored.sha256,
                        state = TransferState.COMPLETED,
                    )
                )
                if (_settings.value.notificationsEnabled) {
                    TransferForegroundService.notifyCompletion(
                        getApplication(),
                        "Received ${stored.name}",
                        "Saved to ${stored.category} · SHA-256 verified",
                    )
                }
                refreshLocalFiles()
                postMessage("Saved ${stored.name} (${stored.category})")
            }.onFailure { err ->
                upsertTransfer(initial.copy(state = TransferState.FAILED, errorMessage = err.message ?: "Download failed"))
                postMessage(err.message ?: "Download failed")
            }
            TransferForegroundService.stop(getApplication())
        }
    }

    fun pauseTransfer(localId: String) {
        updateTransferState(localId, TransferState.PAUSED)
    }

    fun cancelTransfer(localId: String) {
        updateTransferState(localId, TransferState.CANCELLED)
    }

    fun resumeOrRetryTransfer(record: TransferRecord) {
        val url = _selectedTargetUrl.value.ifBlank { _settings.value.serverUrl }
        if (url.isBlank() || record.sourceUri == null) return
        val active = record.copy(state = TransferState.QUEUED, errorMessage = "")
        upsertTransfer(active)
        viewModelScope.launch {
            val token = tokenForUrl(url)
            runCatching {
                val res = transferEngine.uploadChunkedOverHttp(
                    baseUrl = url,
                    token = token,
                    pin = _settings.value.pin,
                    deviceId = _settings.value.deviceId,
                    deviceName = _settings.value.deviceName,
                    record = active,
                    isPausedOrCancelled = { currentRecordState(active.localId) },
                    onProgress = { upsertTransfer(it) },
                )
                upsertTransfer(res)
            }.onFailure { err ->
                upsertTransfer(active.copy(state = TransferState.FAILED, errorMessage = err.message ?: "Resume failed"))
            }
        }
    }

    fun requestDirectPairWithUrl(targetUrlInput: String, labelHint: String = "") {
        val url = targetUrlInput.trim()
        if (url.isBlank()) {
            postMessage("Select or connect a laptop first.")
            return
        }
        if (!NetworkDiscoveryManager.isUrlPermittedForMode(url, _settings.value.connectionMode)) {
            postMessage("Blocked remote URL while Offline Direct mode is active.")
            return
        }
        viewModelScope.launch {
            runCatching {
                val res = httpClient.requestDirectPairing(
                    baseUrl = url,
                    deviceId = _settings.value.deviceId,
                    displayName = _settings.value.deviceName,
                )
                awaitPairingApproval(
                    baseUrl = url,
                    pairId = res.getString("pair_id"),
                    secret = res.getString("pair_secret"),
                    hostId = res.optString("host_device_id", res.getString("pair_id")),
                    hostName = res.optString("host_device_name", labelHint.ifBlank { "Laptop" }),
                    tcpPort = res.optInt("tcp_port", _settings.value.tcpPort),
                    confirmCode = res.optString("confirm_code", ""),
                )
            }.onFailure { err ->
                postMessage("Pairing error: ${err.message}")
            }
        }
    }

    fun pairWithCode(targetUrlInput: String, code: String) {
        val url = targetUrlInput.trim()
        val digits = code.filter { it.isDigit() }
        if (url.isBlank()) {
            postMessage("Connect or select a laptop first.")
            return
        }
        if (digits.length != 6) {
            postMessage("Enter the 6-digit pairing code shown on your laptop.")
            return
        }
        viewModelScope.launch {
            runCatching {
                val res = httpClient.claimPairingByCode(
                    baseUrl = url,
                    confirmCode = digits,
                    deviceId = _settings.value.deviceId,
                    displayName = _settings.value.deviceName,
                )
                awaitPairingApproval(
                    baseUrl = url,
                    pairId = res.getString("pair_id"),
                    secret = res.getString("pair_secret"),
                    hostId = res.optString("host_device_id", res.getString("pair_id")),
                    hostName = res.optString("host_device_name", "Laptop"),
                    tcpPort = res.optInt("tcp_port", _settings.value.tcpPort),
                    confirmCode = digits,
                )
            }.onFailure { err ->
                postMessage("Pairing error: ${err.message}")
            }
        }
    }

    private suspend fun awaitPairingApproval(
        baseUrl: String,
        pairId: String,
        secret: String,
        hostId: String,
        hostName: String,
        tcpPort: Int,
        confirmCode: String,
    ) {
        postMessage("Approve pairing code $confirmCode on $hostName...")
        repeat(35) {
            delay(1500)
            val st = httpClient.pollPairingStatus(baseUrl, pairId, secret)
            when (st.optString("status")) {
                "approved" -> {
                    val token = st.optString("device_token", "")
                    val tcpHost = runCatching { URI(baseUrl).host ?: "" }.getOrDefault("")
                    val paired = PairedDevice(
                        deviceId = hostId,
                        displayName = hostName,
                        platform = "windows",
                        hostUrl = baseUrl,
                        tcpHost = tcpHost,
                        tcpPort = tcpPort,
                        token = token,
                        trusted = true,
                    )
                    val updated = _pairedDevices.value.filterNot { it.deviceId == hostId } + paired
                    _pairedDevices.value = updated
                    securityStore.savePairedDevices(updated)
                    _selectedTargetUrl.value = baseUrl
                    updateSettings { it.copy(serverUrl = baseUrl, tcpPort = tcpPort) }
                    postMessage("Paired with $hostName")
                    refreshRemoteState()
                    return
                }
                "rejected", "expired" -> {
                    postMessage("Pairing ${st.optString("status")} by $hostName.")
                    return
                }
            }
        }
        postMessage("Pairing timed out waiting for approval on $hostName.")
    }

    fun pairWithQrUri(qrUriOrJson: String) {
        viewModelScope.launch {
            runCatching {
                val rawJson = if (qrUriOrJson.startsWith("gallerysync://")) {
                    val dataParam = qrUriOrJson.substringAfter("data=", "")
                    URLDecoder.decode(dataParam, "UTF-8")
                } else {
                    qrUriOrJson.trim()
                }
                val obj = JSONObject(rawJson)
                val pairId = obj.getString("pair_id")
                val secret = obj.getString("secret")
                val hostId = obj.optString("device_id", pairId)
                val hostName = obj.optString("device_name", "Windows Laptop")
                val tcpPort = obj.optInt("tcp_port", 8766)
                val urlsArr = obj.optJSONArray("urls")
                val candidateUrls = buildList {
                    if (urlsArr != null) {
                        for (i in 0 until urlsArr.length()) add(urlsArr.getString(i))
                    }
                }.filter { NetworkDiscoveryManager.isUrlPermittedForMode(it, _settings.value.connectionMode) }

                val reachableUrl = candidateUrls.firstOrNull { u ->
                    runCatching { httpClient.fetchInfo(u) }.isSuccess
                } ?: candidateUrls.firstOrNull()
                    ?: throw IllegalStateException("No reachable URL in pairing QR for current mode")

                httpClient.claimPairing(
                    baseUrl = reachableUrl,
                    pairId = pairId,
                    pairSecret = secret,
                    deviceId = _settings.value.deviceId,
                    displayName = _settings.value.deviceName,
                )
                postMessage("Confirm pairing code ${obj.optString("code")} on $hostName...")

                // Poll briefly for user approval on laptop.
                repeat(30) {
                    delay(1500)
                    val st = httpClient.pollPairingStatus(reachableUrl, pairId, secret)
                    when (st.optString("status")) {
                        "approved" -> {
                            val token = st.optString("device_token", "")
                            val tcpHost = runCatching { URI(reachableUrl).host ?: "" }.getOrDefault("")
                            val paired = PairedDevice(
                                deviceId = hostId,
                                displayName = hostName,
                                platform = "windows",
                                hostUrl = reachableUrl,
                                tcpHost = tcpHost,
                                tcpPort = tcpPort,
                                token = token,
                                trusted = true,
                            )
                            val updated = _pairedDevices.value.filterNot { it.deviceId == hostId } + paired
                            _pairedDevices.value = updated
                            securityStore.savePairedDevices(updated)
                            _selectedTargetUrl.value = reachableUrl
                            updateSettings { it.copy(serverUrl = reachableUrl, tcpPort = tcpPort) }
                            postMessage("Paired with $hostName")
                            refreshRemoteState()
                            return@launch
                        }
                        "rejected", "expired" -> {
                            postMessage("Pairing ${st.optString("status")} by host.")
                            return@launch
                        }
                    }
                }
                postMessage("Pairing timed out waiting for host confirmation.")
            }.onFailure { err ->
                postMessage("Pairing error: ${err.message}")
            }
        }
    }

    fun renamePairedDevice(deviceId: String, name: String) {
        val updated = _pairedDevices.value.map {
            if (it.deviceId == deviceId) it.copy(displayName = name.trim().ifBlank { it.displayName }) else it
        }
        _pairedDevices.value = updated
        securityStore.savePairedDevices(updated)
    }

    fun removePairedDevice(deviceId: String) {
        val updated = _pairedDevices.value.filterNot { it.deviceId == deviceId }
        _pairedDevices.value = updated
        securityStore.savePairedDevices(updated)
    }

    fun sendClipboardSnippet(text: String) {
        val url = _selectedTargetUrl.value.ifBlank { _settings.value.serverUrl }
        if (url.isBlank() || text.isBlank()) return
        viewModelScope.launch {
            runCatching {
                httpClient.sendClipboard(url, text, _settings.value.deviceName, tokenForUrl(url), _settings.value.pin)
                _clipboard.value = httpClient.fetchClipboard(url, tokenForUrl(url), _settings.value.pin)
                postMessage("Shared snippet to $url")
            }.onFailure { err ->
                postMessage(err.message ?: "Failed to share snippet")
            }
        }
    }

    private fun tokenForUrl(url: String): String {
        val host = runCatching { URI(url).host }.getOrNull()
        return _pairedDevices.value.firstOrNull {
            it.trusted && (it.hostUrl == url || (!host.isNullOrBlank() && it.tcpHost == host))
        }?.token ?: ""
    }

    private fun currentRecordState(localId: String): TransferState? =
        _transfers.value.firstOrNull { it.localId == localId }?.state

    private fun updateTransferState(localId: String, state: TransferState) {
        val existing = _transfers.value.firstOrNull { it.localId == localId } ?: return
        upsertTransfer(existing.copy(state = state))
    }

    private fun upsertTransfer(record: TransferRecord) {
        _transfers.value = _transfers.value.let { list ->
            val idx = list.indexOfFirst { it.localId == record.localId }
            if (idx >= 0) list.toMutableList().apply { set(idx, record) } else listOf(record) + list
        }
    }
}

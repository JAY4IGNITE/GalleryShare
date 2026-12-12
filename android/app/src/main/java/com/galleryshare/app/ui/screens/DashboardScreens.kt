package com.galleryshare.app.ui.screens

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ArrowDownward
import androidx.compose.material.icons.rounded.ArrowUpward
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.Devices
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.InsertDriveFile
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Wifi
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.galleryshare.app.core.discovery.DiscoveryDiagnostics
import com.galleryshare.app.model.AppSettings
import com.galleryshare.app.model.ClipboardSnippet
import com.galleryshare.app.model.InboxRemoteFile
import com.galleryshare.app.model.LocalStoredFile
import com.galleryshare.app.model.PairedDevice
import com.galleryshare.app.model.PeerDevice
import com.galleryshare.app.model.PendingUriItem
import com.galleryshare.app.model.TransferRecord
import com.galleryshare.app.model.TransferState

fun formatByteCount(bytes: Long): String {
    if (bytes <= 0L) return "0 B"
    val units = listOf("B", "KB", "MB", "GB")
    var idx = 0
    var value = bytes.toDouble()
    while (value >= 1024.0 && idx < units.lastIndex) {
        value /= 1024.0
        idx++
    }
    return if (idx == 0) "${value.toLong()} B" else "%.1f %s".format(value, units[idx])
}

@Composable
fun HomeScreen(
    settings: AppSettings,
    connected: Boolean,
    nearbyPeers: List<PeerDevice>,
    transfers: List<TransferRecord>,
    localFiles: List<LocalStoredFile>,
    clipboard: List<ClipboardSnippet>,
    onNavigateSend: () -> Unit,
    onNavigateReceive: () -> Unit,
    onNavigateNearby: () -> Unit,
    onRefreshConnection: () -> Unit,
    onSendClipboard: (String) -> Unit,
) {
    val context = LocalContext.current
    var clipInput by remember { mutableStateOf("") }
    val activeCount = transfers.count { it.state == TransferState.ACTIVE || it.state == TransferState.VERIFYING }
    val totalStoredBytes = localFiles.sumOf { it.sizeBytes }

    LazyColumn(
        modifier = Modifier.fillMaxSize().padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        item {
            Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
                Column(modifier = Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column {
                            Text(settings.deviceName, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold)
                            Text(
                                "${settings.connectionMode.label} · ${if (connected) "Connected" else "Waiting for host"}",
                                style = MaterialTheme.typography.bodyMedium,
                                color = if (connected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        IconButton(onClick = onRefreshConnection) {
                            Icon(Icons.Rounded.Refresh, contentDescription = "Refresh status")
                        }
                    }

                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Button(onClick = onNavigateSend, modifier = Modifier.weight(1f)) {
                            Icon(Icons.Rounded.ArrowUpward, contentDescription = null)
                            Spacer(Modifier.padding(horizontal = 4.dp))
                            Text("Send")
                        }
                        OutlinedButton(onClick = onNavigateReceive, modifier = Modifier.weight(1f)) {
                            Icon(Icons.Rounded.ArrowDownward, contentDescription = null)
                            Spacer(Modifier.padding(horizontal = 4.dp))
                            Text("Receive")
                        }
                    }
                }
            }
        }

        item {
            Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
                Column(modifier = Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text("Ecosystem Overview", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                        OutlinedButton(onClick = onNavigateNearby) { Text("Nearby (${nearbyPeers.size})") }
                    }
                    Text("Active transfers: $activeCount · Total history: ${transfers.size}", style = MaterialTheme.typography.bodyMedium)
                    Text("Local received files: ${localFiles.size} (${formatByteCount(totalStoredBytes)})", style = MaterialTheme.typography.bodyMedium)
                    if (settings.serverUrl.isNotBlank()) {
                        Text("Target: ${settings.serverUrl}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
        }

        item {
            Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
                Column(modifier = Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("Manual Clipboard Share", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(
                            value = clipInput,
                            onValueChange = { clipInput = it },
                            modifier = Modifier.weight(1f),
                            placeholder = { Text("Share URL or text snippet") },
                            singleLine = true,
                        )
                        Button(
                            onClick = {
                                onSendClipboard(clipInput)
                                clipInput = ""
                            },
                            enabled = clipInput.isNotBlank(),
                        ) { Text("Send") }
                    }
                    clipboard.take(3).forEach { entry ->
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                "${entry.sourceDeviceName}: ${entry.text}",
                                modifier = Modifier.weight(1f),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                style = MaterialTheme.typography.bodySmall,
                            )
                            IconButton(
                                onClick = {
                                    val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                                    cm.setPrimaryClip(ClipData.newPlainText("GalleryShare", entry.text))
                                }
                            ) {
                                Icon(Icons.Rounded.ContentCopy, contentDescription = "Copy text")
                            }
                        }
                    }
                }
            }
        }

        if (transfers.isNotEmpty()) {
            item {
                Text("Recent Transfers", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
            }
            items(transfers.take(5), key = { it.localId }) { tr ->
                TransferRowCard(tr)
            }
        }
    }
}

@Composable
fun SendScreen(
    pendingItems: List<PendingUriItem>,
    targetUrl: String,
    nearbyPeers: List<PeerDevice>,
    pairedDevices: List<PairedDevice>,
    chunkSizeMb: Int,
    onPickFiles: () -> Unit,
    onPickFolder: () -> Unit,
    onSelectTargetUrl: (String) -> Unit,
    onRemoveItem: (PendingUriItem) -> Unit,
    onClearItems: () -> Unit,
    onStartSend: () -> Unit,
) {
    var customUrl by remember(targetUrl) { mutableStateOf(targetUrl) }

    LazyColumn(
        modifier = Modifier.fillMaxSize().padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item {
            Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
                Column(modifier = Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("Send Original Files", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold)
                    Text(
                        "Lossless binary transfer (${chunkSizeMb} MB chunks + SHA-256 verified). Supports PDFs, docs, archives, photos, and videos.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )

                    OutlinedTextField(
                        value = customUrl,
                        onValueChange = {
                            customUrl = it
                            onSelectTargetUrl(it)
                        },
                        label = { Text("Destination URL") },
                        placeholder = { Text("http://192.168.100.10:8765") },
                        modifier = Modifier.fillMaxWidth(),
                        singleLine = true,
                    )

                    if (nearbyPeers.isNotEmpty() || pairedDevices.isNotEmpty()) {
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            nearbyPeers.take(2).forEach { peer ->
                                FilterChip(
                                    selected = customUrl == peer.httpBaseUrl,
                                    onClick = {
                                        customUrl = peer.httpBaseUrl
                                        onSelectTargetUrl(peer.httpBaseUrl)
                                    },
                                    label = { Text("${peer.displayName} (${peer.connectionMethod})") },
                                )
                            }
                            pairedDevices.take(2).forEach { dev ->
                                FilterChip(
                                    selected = customUrl == dev.hostUrl,
                                    onClick = {
                                        customUrl = dev.hostUrl
                                        onSelectTargetUrl(dev.hostUrl)
                                    },
                                    label = { Text(dev.displayName) },
                                )
                            }
                        }
                    }

                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                        OutlinedButton(onClick = onPickFiles, modifier = Modifier.weight(1f)) {
                            Icon(Icons.Rounded.InsertDriveFile, contentDescription = null)
                            Spacer(Modifier.padding(4.dp))
                            Text("Pick Files")
                        }
                        OutlinedButton(onClick = onPickFolder, modifier = Modifier.weight(1f)) {
                            Icon(Icons.Rounded.FolderOpen, contentDescription = null)
                            Spacer(Modifier.padding(4.dp))
                            Text("Pick Folder")
                        }
                    }

                    Button(
                        onClick = onStartSend,
                        enabled = pendingItems.isNotEmpty() && customUrl.isNotBlank(),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text("Send ${pendingItems.size} File(s) Losslessly")
                    }
                    if (pendingItems.isNotEmpty()) {
                        OutlinedButton(onClick = onClearItems, modifier = Modifier.fillMaxWidth()) {
                            Text("Clear Selection")
                        }
                    }
                }
            }
        }

        items(pendingItems, key = { it.uri.toString() }) { item ->
            Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(14.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(item.filename, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(
                            "${formatByteCount(item.sizeBytes)} · ${item.relativeSubdir.ifBlank { item.mimeType }}",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    OutlinedButton(onClick = { onRemoveItem(item) }) { Text("Remove") }
                }
            }
        }
    }
}

@Composable
fun ReceiveScreen(
    inboxFiles: List<InboxRemoteFile>,
    downloadTreeUri: String,
    onChooseFolder: () -> Unit,
    onRefresh: () -> Unit,
    onDownloadFile: (InboxRemoteFile) -> Unit,
) {
    LazyColumn(
        modifier = Modifier.fillMaxSize().padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item {
            Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
                Column(modifier = Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text("Receive Files", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold)
                        OutlinedButton(onClick = onRefresh) { Text("Refresh") }
                    }
                    Text(
                        if (downloadTreeUri.isBlank()) "Save location: App storage (or choose Downloads/custom folder via SAF)"
                        else "Save location: Custom SAF folder configured",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    OutlinedButton(onClick = onChooseFolder) {
                        Icon(Icons.Rounded.FolderOpen, contentDescription = null)
                        Spacer(Modifier.padding(4.dp))
                        Text("Choose Receive Folder")
                    }
                }
            }
        }

        if (inboxFiles.isEmpty()) {
            item {
                Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
                    Column(
                        modifier = Modifier.fillMaxWidth().padding(24.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        Text("No files shared from laptop yet", fontWeight = FontWeight.Medium)
                        Text(
                            "Share PDFs or files on your laptop's Send to phone panel, then tap Refresh.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        } else {
            items(inboxFiles, key = { it.id }) { file ->
                Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(14.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(file.name, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(
                                "${file.kind} · ${formatByteCount(file.sizeBytes)} · From ${file.senderName}",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        Button(onClick = { onDownloadFile(file) }) { Text("Accept") }
                    }
                }
            }
        }
    }
}

@Composable
fun NearbyScreen(
    peers: List<PeerDevice>,
    diagnostics: DiscoveryDiagnostics,
    onRefreshDiscovery: () -> Unit,
    onSelectPeer: (PeerDevice) -> Unit,
) {
    LazyColumn(
        modifier = Modifier.fillMaxSize().padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item {
            Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
                Column(modifier = Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text("Nearby Discovery", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold)
                        OutlinedButton(onClick = onRefreshDiscovery) { Text("Scan") }
                    }
                    Text("mDNS Active: ${diagnostics.mDnsActive} · Wi-Fi: ${diagnostics.wifiConnected}", style = MaterialTheme.typography.bodySmall)
                    Text(
                        "Hotspot: ${if (diagnostics.hotspotLikelyActive) "Detected (${diagnostics.hotspotGatewayHint})" else "Use Mobile Hotspot for offline direct links"}",
                        style = MaterialTheme.typography.bodySmall,
                    )
                    Text(
                        "Wi-Fi Direct hardware API: ${diagnostics.wifiDirectSupported}. ${diagnostics.wifiDirectNote}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }

        if (peers.isEmpty()) {
            item {
                Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
                    Column(modifier = Modifier.fillMaxWidth().padding(22.dp)) {
                        Text("No mDNS devices discovered yet", fontWeight = FontWeight.Medium)
                        Text(
                            "Ensure both devices are on the same Wi-Fi or Hotspot, or pair via QR on the Devices screen.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        } else {
            items(peers, key = { it.deviceId }) { peer ->
                Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(14.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.weight(1f)) {
                            Icon(Icons.Rounded.Devices, contentDescription = null)
                            Column {
                                Text(peer.displayName, fontWeight = FontWeight.SemiBold)
                                Text(
                                    "${peer.platform} · ${peer.connectionMethod} · ${peer.host}:${peer.httpPort}",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                        Button(onClick = { onSelectPeer(peer) }) { Text("Connect") }
                    }
                }
            }
        }
    }
}

@Composable
fun TransferRowCard(
    tr: TransferRecord,
    onPause: (() -> Unit)? = null,
    onResume: (() -> Unit)? = null,
    onCancel: (() -> Unit)? = null,
) {
    Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text(tr.filename, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                Text(tr.state.name, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
            }
            LinearProgressIndicator(progress = { tr.progressFraction }, modifier = Modifier.fillMaxWidth())
            val speedText = if (tr.speedBps > 0) " · ${formatByteCount(tr.speedBps.toLong())}/s" else ""
            val etaText = tr.etaSeconds?.let { " · ETA ${it.toInt()}s" } ?: ""
            Text(
                "${formatByteCount(tr.bytesTransferred)} / ${formatByteCount(tr.sizeBytes)}$speedText$etaText · ${tr.transportUsed}",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            if (tr.verifiedSha256.isNotBlank()) {
                Text(
                    "SHA-256 verified: ${tr.verifiedSha256.take(16)}...",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.primary,
                )
            }
            if (tr.errorMessage.isNotBlank()) {
                Text(tr.errorMessage, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
            }
            if (onPause != null || onResume != null || onCancel != null) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (tr.state == TransferState.ACTIVE && onPause != null) {
                        OutlinedButton(onClick = onPause) { Text("Pause") }
                    }
                    if ((tr.state == TransferState.PAUSED || tr.state == TransferState.FAILED) && onResume != null) {
                        Button(onClick = onResume) { Text("Resume") }
                    }
                    if (tr.state != TransferState.COMPLETED && tr.state != TransferState.CANCELLED && onCancel != null) {
                        OutlinedButton(onClick = onCancel) { Text("Cancel") }
                    }
                }
            }
        }
    }
}

package com.galleryshare.app.ui.screens

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.InsertDriveFile
import androidx.compose.material.icons.rounded.ArrowDownward
import androidx.compose.material.icons.rounded.ArrowUpward
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.Devices
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.StrokeCap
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
import com.galleryshare.app.ui.components.ActionPillButton
import com.galleryshare.app.ui.components.FileTypeChip
import com.galleryshare.app.ui.components.HeroBezelCard
import com.galleryshare.app.ui.components.MetricTile
import com.galleryshare.app.ui.components.RecessedField
import com.galleryshare.app.ui.components.SectionOverline
import com.galleryshare.app.ui.components.StaggeredEntrance
import com.galleryshare.app.ui.components.StatusPill
import com.galleryshare.app.ui.components.StudioEase
import com.galleryshare.app.ui.components.SurfacePanel
import com.galleryshare.app.ui.theme.LocalAppPalette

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
    val palette = LocalAppPalette.current
    val context = LocalContext.current
    var clipInput by remember { mutableStateOf("") }
    val activeCount = transfers.count { it.state == TransferState.ACTIVE || it.state == TransferState.VERIFYING }
    val totalStoredBytes = localFiles.sumOf { it.sizeBytes }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 104.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        item {
            StaggeredEntrance(index = 0) {
                HeroBezelCard(highlighted = connected) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.Top,
                    ) {
                        Column(
                            modifier = Modifier.weight(1f),
                            verticalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            SectionOverline(text = if (connected) "Direct Link Active" else "Local Node Ready")
                            Text(
                                text = settings.deviceName,
                                style = MaterialTheme.typography.headlineSmall,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Text(
                                text = settings.serverUrl.ifBlank { "No target selected — tap Nearby or enter host URL" },
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }

                        IconButton(
                            onClick = onRefreshConnection,
                            modifier = Modifier
                                .size(38.dp)
                                .clip(CircleShape)
                                .background(palette.surfaceRecessed)
                                .border(0.75.dp, palette.hairline, CircleShape),
                        ) {
                            Icon(
                                Icons.Rounded.Refresh,
                                contentDescription = "Refresh status",
                                modifier = Modifier.size(17.dp),
                            )
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        MetricTile(
                            label = "Active / Queue",
                            value = "$activeCount / ${transfers.size}",
                            modifier = Modifier.weight(1f),
                        )
                        MetricTile(
                            label = "Vault Stored",
                            value = "${localFiles.size} · ${formatByteCount(totalStoredBytes)}",
                            modifier = Modifier.weight(1.25f),
                        )
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        ActionPillButton(
                            label = "Send Files",
                            icon = Icons.Rounded.ArrowUpward,
                            onClick = onNavigateSend,
                            modifier = Modifier.weight(1.1f),
                            primary = true,
                        )
                        ActionPillButton(
                            label = "Receive",
                            icon = Icons.Rounded.ArrowDownward,
                            onClick = onNavigateReceive,
                            modifier = Modifier.weight(1f),
                            primary = false,
                        )
                    }
                }
            }
        }

        item {
            StaggeredEntrance(index = 1) {
                SurfacePanel {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(
                            modifier = Modifier.weight(1f),
                            verticalArrangement = Arrangement.spacedBy(2.dp),
                        ) {
                            SectionOverline(text = "Discovery · mDNS / Hotspot")
                            Text(
                                text = if (nearbyPeers.isEmpty()) "Listening on local network" else "${nearbyPeers.size} peer device(s) found",
                                style = MaterialTheme.typography.titleMedium,
                            )
                            Text(
                                text = "Bit-exact binary streams · SHA-256 verified",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        Spacer(Modifier.width(10.dp))
                        OutlinedButton(onClick = onNavigateNearby, shape = CircleShape) {
                            Text("Nearby (${nearbyPeers.size})")
                        }
                    }
                }
            }
        }

        item {
            StaggeredEntrance(index = 2) {
                SurfacePanel {
                    SectionOverline(text = "Manual Clipboard")
                    Text("Share snippets & links", style = MaterialTheme.typography.titleMedium)

                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        RecessedField(
                            value = clipInput,
                            onValueChange = { clipInput = it },
                            placeholder = "Paste URL or snippet",
                            modifier = Modifier.weight(1f),
                        )
                        ActionPillButton(
                            label = "Push",
                            onClick = {
                                onSendClipboard(clipInput)
                                clipInput = ""
                            },
                            enabled = clipInput.isNotBlank(),
                            modifier = Modifier.width(84.dp),
                            height = 44.dp,
                        )
                    }

                    clipboard.take(3).forEach { entry ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(12.dp))
                                .background(palette.surfaceRecessed)
                                .border(0.5.dp, palette.hairline, RoundedCornerShape(12.dp))
                                .padding(start = 12.dp, end = 4.dp, top = 6.dp, bottom = 6.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = entry.sourceDeviceName,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.primary,
                                )
                                Text(
                                    text = entry.text,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    style = MaterialTheme.typography.bodySmall,
                                )
                            }
                            IconButton(
                                onClick = {
                                    val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                                    cm.setPrimaryClip(ClipData.newPlainText("GallerySync", entry.text))
                                },
                            ) {
                                Icon(
                                    Icons.Rounded.ContentCopy,
                                    contentDescription = "Copy text",
                                    modifier = Modifier.size(17.dp),
                                )
                            }
                        }
                    }
                }
            }
        }

        if (transfers.isNotEmpty()) {
            item {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 4.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    SectionOverline(text = "Recent Transfers")
                    Text(
                        "${transfers.size} total",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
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
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 104.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        item {
            StaggeredEntrance(index = 0) {
                HeroBezelCard(highlighted = pendingItems.isNotEmpty()) {
                    Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                        SectionOverline(text = "Lossless Binary · ${chunkSizeMb} MB Chunks")
                        Text("Send Original Files", style = MaterialTheme.typography.headlineSmall)
                        Text(
                            "Transfers byte-for-byte with SHA-256 verification and automatic duplicate skipping.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }

                    RecessedField(
                        value = customUrl,
                        onValueChange = {
                            customUrl = it
                            onSelectTargetUrl(it)
                        },
                        label = "Destination URL",
                        placeholder = "http://192.168.100.10:8765",
                    )

                    if (nearbyPeers.isNotEmpty() || pairedDevices.isNotEmpty()) {
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            items(nearbyPeers.take(4)) { peer ->
                                FilterChip(
                                    selected = customUrl == peer.httpBaseUrl,
                                    onClick = {
                                        customUrl = peer.httpBaseUrl
                                        onSelectTargetUrl(peer.httpBaseUrl)
                                    },
                                    label = { Text("${peer.displayName} · ${peer.connectionMethod}") },
                                )
                            }
                            items(pairedDevices.take(4)) { dev ->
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
                        ActionPillButton(
                            label = "Files",
                            icon = Icons.AutoMirrored.Rounded.InsertDriveFile,
                            onClick = onPickFiles,
                            modifier = Modifier.weight(1f),
                            primary = false,
                        )
                        ActionPillButton(
                            label = "Folder",
                            icon = Icons.Rounded.FolderOpen,
                            onClick = onPickFolder,
                            modifier = Modifier.weight(1f),
                            primary = false,
                        )
                    }

                    ActionPillButton(
                        label = "Send ${pendingItems.size} File(s) Losslessly",
                        icon = Icons.Rounded.ArrowUpward,
                        onClick = onStartSend,
                        enabled = pendingItems.isNotEmpty() && customUrl.isNotBlank(),
                        modifier = Modifier.fillMaxWidth(),
                        primary = true,
                    )

                    if (pendingItems.isNotEmpty()) {
                        OutlinedButton(
                            onClick = onClearItems,
                            modifier = Modifier.fillMaxWidth(),
                            shape = CircleShape,
                        ) {
                            Text("Clear Selection")
                        }
                    }
                }
            }
        }

        items(pendingItems, key = { it.uri.toString() }) { item ->
            SurfacePanel(radius = 16.dp, padding = PaddingValues(14.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    FileTypeChip(extOrCategory = item.filename)
                    Spacer(Modifier.width(12.dp))
                    Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(item.filename, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(
                            "${formatByteCount(item.sizeBytes)} · ${item.relativeSubdir.ifBlank { item.mimeType }}",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Spacer(Modifier.width(8.dp))
                    OutlinedButton(onClick = { onRemoveItem(item) }, shape = CircleShape) { Text("Remove") }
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
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 104.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        item {
            StaggeredEntrance(index = 0) {
                SurfacePanel {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                            SectionOverline(text = "Incoming Outbox")
                            Text("Receive Files", style = MaterialTheme.typography.headlineSmall)
                        }
                        OutlinedButton(onClick = onRefresh, shape = CircleShape) { Text("Refresh") }
                    }
                    Text(
                        if (downloadTreeUri.isBlank()) "Destination: Downloads/GallerySync (or pick a custom SAF folder)"
                        else "Destination: Custom SAF folder configured",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    ActionPillButton(
                        label = "Choose Receive Folder",
                        icon = Icons.Rounded.FolderOpen,
                        onClick = onChooseFolder,
                        modifier = Modifier.fillMaxWidth(),
                        primary = false,
                    )
                }
            }
        }

        if (inboxFiles.isEmpty()) {
            item {
                StaggeredEntrance(index = 1) {
                    SurfacePanel {
                        Column(
                            modifier = Modifier.fillMaxWidth().padding(vertical = 10.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            Text("Inbox clear", style = MaterialTheme.typography.titleMedium)
                            Text(
                                "Drop files on your laptop's Send to phone panel, then tap Refresh.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
            }
        } else {
            items(inboxFiles, key = { it.id }) { file ->
                SurfacePanel(radius = 16.dp, padding = PaddingValues(14.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        FileTypeChip(extOrCategory = file.name)
                        Spacer(Modifier.width(12.dp))
                        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text(file.name, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(
                                "${file.kind} · ${formatByteCount(file.sizeBytes)} · From ${file.senderName}",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        Spacer(Modifier.width(8.dp))
                        ActionPillButton(
                            label = "Accept",
                            onClick = { onDownloadFile(file) },
                            modifier = Modifier.width(96.dp),
                            height = 40.dp,
                        )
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
    val palette = LocalAppPalette.current
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 104.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        item {
            StaggeredEntrance(index = 0) {
                SurfacePanel {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                            SectionOverline(
                                text = if (diagnostics.mDnsActive) "mDNS Active · UDP 5353" else "Discovery Standby",
                            )
                            Text("Nearby Radar", style = MaterialTheme.typography.headlineSmall)
                        }
                        OutlinedButton(onClick = onRefreshDiscovery, shape = CircleShape) { Text("Scan") }
                    }

                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                        MetricTile(
                            label = "Wi-Fi",
                            value = if (diagnostics.wifiConnected) "Linked" else "Offline",
                            modifier = Modifier.weight(1f),
                        )
                        MetricTile(
                            label = "Hotspot",
                            value = if (diagnostics.hotspotLikelyActive) "Active" else "Standby",
                            modifier = Modifier.weight(1f),
                        )
                    }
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
                StaggeredEntrance(index = 1) {
                    SurfacePanel {
                        Text("No mDNS devices discovered yet", style = MaterialTheme.typography.titleMedium)
                        Text(
                            "Connect both devices to the same Wi-Fi, Hotspot, or USB cable (http://127.0.0.1:8765), or pair via QR on Devices.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        } else {
            items(peers, key = { it.deviceId }) { peer ->
                SurfacePanel(radius = 16.dp, padding = PaddingValues(14.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                            modifier = Modifier.weight(1f),
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(40.dp)
                                    .clip(CircleShape)
                                    .background(palette.accentSoft),
                                contentAlignment = Alignment.Center,
                            ) {
                                Icon(
                                    Icons.Rounded.Devices,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(19.dp),
                                )
                            }
                            Column {
                                Text(peer.displayName, fontWeight = FontWeight.SemiBold)
                                Text(
                                    "${peer.platform} · ${peer.host}:${peer.httpPort}",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                        Spacer(Modifier.width(8.dp))
                        ActionPillButton(
                            label = "Connect",
                            onClick = { onSelectPeer(peer) },
                            modifier = Modifier.width(102.dp),
                            height = 40.dp,
                        )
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
    val palette = LocalAppPalette.current
    val animatedProgress by animateFloatAsState(
        targetValue = tr.progressFraction.coerceIn(0f, 1f),
        animationSpec = tween(durationMillis = 220, easing = StudioEase),
        label = "transferProgress",
    )
    val (badgeColor, badgeBg) = when (tr.state) {
        TransferState.COMPLETED -> palette.positive to palette.positiveBg
        TransferState.FAILED, TransferState.CANCELLED -> MaterialTheme.colorScheme.error to MaterialTheme.colorScheme.error.copy(alpha = 0.14f)
        TransferState.PAUSED, TransferState.PENDING_APPROVAL -> palette.warning to palette.warningBg
        else -> MaterialTheme.colorScheme.primary to palette.accentSoft
    }

    SurfacePanel(radius = 18.dp, padding = PaddingValues(15.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            FileTypeChip(extOrCategory = tr.filename)
            Spacer(Modifier.width(10.dp))
            Text(
                tr.filename,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            Spacer(Modifier.width(8.dp))
            StatusPill(text = tr.state.name, color = badgeColor, backgroundColor = badgeBg)
        }

        LinearProgressIndicator(
            progress = { animatedProgress },
            modifier = Modifier.fillMaxWidth().height(5.dp).clip(CircleShape),
            strokeCap = StrokeCap.Round,
            trackColor = palette.surfaceRecessed,
        )

        val speedText = if (tr.speedBps > 0) " · ${formatByteCount(tr.speedBps.toLong())}/s" else ""
        val etaText = tr.etaSeconds?.let { " · ${it.toInt()}s" } ?: ""
        Text(
            "${formatByteCount(tr.bytesTransferred)} / ${formatByteCount(tr.sizeBytes)}$speedText$etaText · ${tr.transportUsed}",
            style = MaterialTheme.typography.bodySmall.copy(fontFeatureSettings = "tnum"),
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )

        if (tr.verifiedSha256.isNotBlank()) {
            Text(
                "SHA-256 ${tr.verifiedSha256.take(16)}...",
                style = MaterialTheme.typography.labelSmall,
                color = palette.positive,
            )
        }
        if (tr.errorMessage.isNotBlank()) {
            Text(tr.errorMessage, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
        }
        if (onPause != null || onResume != null || onCancel != null) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (tr.state == TransferState.ACTIVE && onPause != null) {
                    OutlinedButton(onClick = onPause, shape = CircleShape) { Text("Pause") }
                }
                if ((tr.state == TransferState.PAUSED || tr.state == TransferState.FAILED) && onResume != null) {
                    ActionPillButton(
                        label = "Resume",
                        onClick = onResume,
                        modifier = Modifier.width(102.dp),
                        height = 38.dp,
                    )
                }
                if (tr.state != TransferState.COMPLETED && tr.state != TransferState.CANCELLED && onCancel != null) {
                    OutlinedButton(onClick = onCancel, shape = CircleShape) { Text("Cancel") }
                }
            }
        }
    }
}

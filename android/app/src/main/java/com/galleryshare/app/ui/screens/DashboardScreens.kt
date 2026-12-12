package com.galleryshare.app.ui.screens

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import androidx.annotation.DrawableRes
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.galleryshare.app.R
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
import com.galleryshare.app.ui.components.CompactTonalPill
import com.galleryshare.app.ui.components.GroupDivider
import com.galleryshare.app.ui.components.GroupedContainer
import com.galleryshare.app.ui.components.NavigationTitle
import com.galleryshare.app.ui.components.PillButton
import com.galleryshare.app.ui.components.SmoothEase
import com.galleryshare.app.ui.components.StatusBadge
import com.galleryshare.app.ui.components.TonalFileGlyph
import com.galleryshare.app.ui.components.TonalFilterPill
import com.galleryshare.app.ui.components.TonalInputField
import com.galleryshare.app.ui.components.TranslucentCard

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

@DrawableRes
fun fileIconResFor(filename: String): Int {
    val ext = filename.substringAfterLast('.', "").lowercase()
    return when (ext) {
        "pdf" -> R.drawable.ic_file_pdf
        "jpg", "jpeg", "png", "heic", "webp", "gif", "dng", "raw" -> R.drawable.ic_file_image
        "mp4", "mov", "mkv", "avi", "webm" -> R.drawable.ic_file_video
        else -> R.drawable.ic_file_generic
    }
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
    onNavigateQueue: () -> Unit,
    onNavigateFiles: () -> Unit,
    onRefreshConnection: () -> Unit,
    onSendClipboard: (String) -> Unit,
) {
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
            TranslucentCard {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(
                            text = settings.deviceName,
                            style = MaterialTheme.typography.headlineMedium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            text = if (settings.serverUrl.isNotBlank()) {
                                "${if (connected) "Connected to" else "Saved target"} ${settings.serverUrl}"
                            } else {
                                "Select a target on Nearby or Settings"
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    IconButton(
                        onClick = onRefreshConnection,
                        modifier = Modifier
                            .size(40.dp)
                            .clip(CircleShape)
                            .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f)),
                    ) {
                        Icon(
                            painter = painterResource(R.drawable.ic_action_refresh),
                            contentDescription = "Refresh status",
                            modifier = Modifier.size(18.dp),
                        )
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    PillButton(
                        label = "Send files",
                        icon = painterResource(R.drawable.ic_action_send),
                        onClick = onNavigateSend,
                        modifier = Modifier.weight(1f),
                        primary = true,
                    )
                    PillButton(
                        label = "Receive",
                        icon = painterResource(R.drawable.ic_action_receive),
                        onClick = onNavigateReceive,
                        modifier = Modifier.weight(1f),
                        primary = false,
                    )
                }
            }
        }

        // Clean iOS-style grouped stats list matching Echo Music PreferenceGroup layout
        item {
            GroupedContainer {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { onNavigateNearby() }
                        .padding(horizontal = 18.dp, vertical = 15.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column {
                        Text("Nearby devices", style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
                        Text(
                            if (nearbyPeers.isEmpty()) "Listening over Wi-Fi & Hotspot" else "${nearbyPeers.size} peer(s) ready",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            text = "${nearbyPeers.size}",
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.primary,
                        )
                        Icon(
                            painter = painterResource(R.drawable.ic_chevron_right),
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(18.dp),
                        )
                    }
                }

                GroupDivider()

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { onNavigateQueue() }
                        .padding(horizontal = 18.dp, vertical = 14.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text("Active transfers", style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(
                            "$activeCount / ${transfers.size}",
                            style = MaterialTheme.typography.bodyMedium.copy(fontFeatureSettings = "tnum"),
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Icon(
                            painter = painterResource(R.drawable.ic_chevron_right),
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(18.dp),
                        )
                    }
                }

                GroupDivider()

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { onNavigateFiles() }
                        .padding(horizontal = 18.dp, vertical = 14.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text("Local vault", style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(
                            "${localFiles.size} files · ${formatByteCount(totalStoredBytes)}",
                            style = MaterialTheme.typography.bodyMedium.copy(fontFeatureSettings = "tnum"),
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Icon(
                            painter = painterResource(R.drawable.ic_chevron_right),
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(18.dp),
                        )
                    }
                }
            }
        }

        item {
            TranslucentCard {
                Text("Clipboard", style = MaterialTheme.typography.titleMedium)

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    TonalInputField(
                        value = clipInput,
                        onValueChange = { clipInput = it },
                        placeholder = "Share a URL or text snippet",
                        modifier = Modifier.weight(1f),
                    )
                    PillButton(
                        label = "Send",
                        onClick = {
                            onSendClipboard(clipInput)
                            clipInput = ""
                        },
                        enabled = clipInput.isNotBlank(),
                        modifier = Modifier.width(82.dp),
                        height = 46.dp,
                    )
                }

                clipboard.take(3).forEach { entry ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(14.dp))
                            .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.28f))
                            .padding(start = 14.dp, end = 4.dp, top = 6.dp, bottom = 6.dp),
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
                                painter = painterResource(R.drawable.ic_action_copy),
                                contentDescription = "Copy text",
                                modifier = Modifier.size(18.dp),
                            )
                        }
                    }
                }
            }
        }

        if (transfers.isNotEmpty()) {
            item {
                NavigationTitle(title = "Recent transfers")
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
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 28.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        item {
            NavigationTitle(
                title = "Send files",
                subtitle = "Original quality · $chunkSizeMb MB chunks · SHA-256 verified",
            )
        }

        item {
            TranslucentCard {
                TonalInputField(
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
                            TonalFilterPill(
                                label = peer.displayName,
                                selected = customUrl == peer.httpBaseUrl,
                                onClick = {
                                    customUrl = peer.httpBaseUrl
                                    onSelectTargetUrl(peer.httpBaseUrl)
                                },
                            )
                        }
                        items(pairedDevices.take(4)) { dev ->
                            TonalFilterPill(
                                label = dev.displayName,
                                selected = customUrl == dev.hostUrl,
                                onClick = {
                                    customUrl = dev.hostUrl
                                    onSelectTargetUrl(dev.hostUrl)
                                },
                            )
                        }
                    }
                }

                Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                    PillButton(
                        label = "Pick files",
                        icon = painterResource(R.drawable.ic_file_generic),
                        onClick = onPickFiles,
                        modifier = Modifier.weight(1f),
                        primary = false,
                    )
                    PillButton(
                        label = "Pick folder",
                        icon = painterResource(R.drawable.ic_action_folder),
                        onClick = onPickFolder,
                        modifier = Modifier.weight(1f),
                        primary = false,
                    )
                }

                PillButton(
                    label = "Send ${pendingItems.size} file(s)",
                    icon = painterResource(R.drawable.ic_action_send),
                    onClick = onStartSend,
                    enabled = pendingItems.isNotEmpty() && customUrl.isNotBlank(),
                    modifier = Modifier.fillMaxWidth(),
                    primary = true,
                )

                if (pendingItems.isNotEmpty()) {
                    PillButton(
                        label = "Clear selection",
                        onClick = onClearItems,
                        modifier = Modifier.fillMaxWidth(),
                        primary = false,
                        height = 44.dp,
                    )
                }
            }
        }

        items(pendingItems, key = { it.uri.toString() }) { item ->
            TranslucentCard(radius = 20.dp, padding = PaddingValues(14.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    TonalFileGlyph(painter = painterResource(fileIconResFor(item.filename)))
                    Spacer(Modifier.width(12.dp))
                    Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(item.filename, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(
                            "${formatByteCount(item.sizeBytes)} · ${item.relativeSubdir.ifBlank { item.mimeType }}",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Spacer(Modifier.width(8.dp))
                    CompactTonalPill(label = "Remove", onClick = { onRemoveItem(item) })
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
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 28.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                NavigationTitle(title = "Receive files")
                CompactTonalPill(
                    label = "Refresh",
                    icon = painterResource(R.drawable.ic_action_refresh),
                    onClick = onRefresh,
                )
            }
        }

        item {
            TranslucentCard {
                Text(
                    if (downloadTreeUri.isBlank()) "Saving to Downloads/GallerySync"
                    else "Saving to custom selected folder",
                    style = MaterialTheme.typography.bodyMedium,
                )
                PillButton(
                    label = "Choose receive folder",
                    icon = painterResource(R.drawable.ic_action_folder),
                    onClick = onChooseFolder,
                    modifier = Modifier.fillMaxWidth(),
                    primary = false,
                )
            }
        }

        if (inboxFiles.isEmpty()) {
            item {
                TranslucentCard {
                    Column(
                        modifier = Modifier.fillMaxWidth().padding(vertical = 10.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        TonalFileGlyph(painter = painterResource(R.drawable.ic_action_receive))
                        Text("No incoming files", style = MaterialTheme.typography.titleMedium)
                        Text(
                            "Share files from your laptop dashboard, then tap Refresh.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        } else {
            items(inboxFiles, key = { it.id }) { file ->
                TranslucentCard(radius = 20.dp, padding = PaddingValues(14.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        TonalFileGlyph(painter = painterResource(fileIconResFor(file.name)))
                        Spacer(Modifier.width(12.dp))
                        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text(file.name, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(
                                "${file.kind} · ${formatByteCount(file.sizeBytes)} · ${file.senderName}",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        Spacer(Modifier.width(8.dp))
                        PillButton(
                            label = "Accept",
                            onClick = { onDownloadFile(file) },
                            modifier = Modifier.width(92.dp),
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
    pairedDevices: List<PairedDevice>,
    diagnostics: DiscoveryDiagnostics,
    onRefreshDiscovery: () -> Unit,
    onSelectPeer: (PeerDevice) -> Unit,
    onPairPeer: (PeerDevice) -> Unit,
) {
    val statusSubtitle = when {
        diagnostics.hotspotLikelyActive -> "Hotspot active · ${peers.size} device(s) found"
        diagnostics.wifiConnected -> "Wi-Fi connected · ${peers.size} device(s) found"
        else -> "Not on Wi-Fi · Connect to the same network or hotspot"
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 104.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                NavigationTitle(
                    title = "Nearby devices",
                    subtitle = statusSubtitle,
                    modifier = Modifier.weight(1f),
                )
                Spacer(Modifier.width(12.dp))
                CompactTonalPill(
                    label = "Scan",
                    icon = painterResource(R.drawable.ic_action_refresh),
                    onClick = onRefreshDiscovery,
                )
            }
        }

        if (peers.isEmpty()) {
            item {
                TranslucentCard {
                    Column(
                        modifier = Modifier.fillMaxWidth().padding(vertical = 10.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        TonalFileGlyph(painter = painterResource(R.drawable.ic_nav_nearby))
                        Text("No laptops found nearby", style = MaterialTheme.typography.titleMedium)
                        Text(
                            "Ensure GallerySync is open on your laptop on the same Wi-Fi or Hotspot, or enter its URL in Settings.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        } else {
            items(peers, key = { it.deviceId }) { peer ->
                val isPaired = pairedDevices.any {
                    it.trusted && (it.deviceId == peer.deviceId || it.hostUrl == peer.httpBaseUrl)
                }
                TranslucentCard(radius = 20.dp, padding = PaddingValues(14.dp)) {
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
                            TonalFileGlyph(painter = painterResource(R.drawable.ic_nav_devices_outline))
                            val platformName = peer.platform.ifBlank { "Device" }
                                .replaceFirstChar { it.uppercase() }
                            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                Text(
                                    peer.displayName,
                                    fontWeight = FontWeight.SemiBold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Text(
                                    "$platformName · ${peer.host}:${peer.httpPort}",
                                    style = MaterialTheme.typography.bodySmall.copy(fontFeatureSettings = "tnum"),
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        if (isPaired) {
                            StatusBadge(
                                text = "Trusted",
                                containerColor = MaterialTheme.colorScheme.secondaryContainer,
                                contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                            )
                        } else {
                            CompactTonalPill(
                                label = "Pair",
                                onClick = { onPairPeer(peer) },
                            )
                        }
                        CompactTonalPill(
                            label = "Connect",
                            onClick = { onSelectPeer(peer) },
                            primary = true,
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
    val animatedProgress by animateFloatAsState(
        targetValue = tr.progressFraction.coerceIn(0f, 1f),
        animationSpec = tween(durationMillis = 220, easing = SmoothEase),
        label = "transferProgress",
    )
    val (bg, fg) = when (tr.state) {
        TransferState.COMPLETED -> MaterialTheme.colorScheme.primaryContainer to MaterialTheme.colorScheme.onPrimaryContainer
        TransferState.FAILED, TransferState.CANCELLED -> MaterialTheme.colorScheme.errorContainer to MaterialTheme.colorScheme.onErrorContainer
        else -> MaterialTheme.colorScheme.secondaryContainer to MaterialTheme.colorScheme.onSecondaryContainer
    }

    TranslucentCard(radius = 20.dp, padding = PaddingValues(16.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            TonalFileGlyph(painter = painterResource(fileIconResFor(tr.filename)))
            Spacer(Modifier.width(12.dp))
            Text(
                tr.filename,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            Spacer(Modifier.width(8.dp))
            StatusBadge(text = tr.state.name, containerColor = bg, contentColor = fg)
        }

        LinearProgressIndicator(
            progress = { animatedProgress },
            modifier = Modifier.fillMaxWidth().height(4.dp).clip(CircleShape),
            strokeCap = StrokeCap.Round,
            trackColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f),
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
                "Verified SHA-256 · ${tr.verifiedSha256.take(16)}...",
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
                    CompactTonalPill(label = "Pause", onClick = onPause)
                }
                if ((tr.state == TransferState.PAUSED || tr.state == TransferState.FAILED) && onResume != null) {
                    CompactTonalPill(
                        label = "Resume",
                        onClick = onResume,
                        primary = true,
                    )
                }
                if (tr.state != TransferState.COMPLETED && tr.state != TransferState.CANCELLED && onCancel != null) {
                    CompactTonalPill(label = "Cancel", onClick = onCancel, destructive = true)
                }
            }
        }
    }
}

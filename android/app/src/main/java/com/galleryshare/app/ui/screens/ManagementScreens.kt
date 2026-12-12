package com.galleryshare.app.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.galleryshare.app.core.discovery.DiscoveryDiagnostics
import com.galleryshare.app.model.AppSettings
import com.galleryshare.app.model.ConnectionMode
import com.galleryshare.app.model.LocalStoredFile
import com.galleryshare.app.model.PairedDevice
import com.galleryshare.app.model.ThemePreference
import com.galleryshare.app.model.TransferRecord
import com.galleryshare.app.ui.components.GroupDivider
import com.galleryshare.app.ui.components.GroupedContainer
import com.galleryshare.app.ui.components.NavigationTitle
import com.galleryshare.app.ui.components.PillButton
import com.galleryshare.app.ui.components.SegmentedPillRow
import com.galleryshare.app.ui.components.TonalFileGlyph
import com.galleryshare.app.ui.components.TonalInputField
import com.galleryshare.app.ui.components.TranslucentCard

@Composable
fun TransfersScreen(
    transfers: List<TransferRecord>,
    onPause: (String) -> Unit,
    onResume: (TransferRecord) -> Unit,
    onCancel: (String) -> Unit,
) {
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 104.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item {
            NavigationTitle(title = "Transfer queue")
        }
        if (transfers.isEmpty()) {
            item {
                TranslucentCard {
                    Text("No transfers recorded", style = MaterialTheme.typography.titleMedium)
                    Text(
                        "Send or accept files to monitor chunk throughput, ETA, and SHA-256 verification.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        } else {
            items(transfers, key = { it.localId }) { tr ->
                TransferRowCard(
                    tr = tr,
                    onPause = { onPause(tr.localId) },
                    onResume = { onResume(tr) },
                    onCancel = { onCancel(tr.localId) },
                )
            }
        }
    }
}

@Composable
fun FilesScreen(
    files: List<LocalStoredFile>,
    onRefresh: () -> Unit,
    onPreviewFile: (LocalStoredFile) -> Unit,
) {
    var query by remember { mutableStateOf("") }
    var selectedCategory by remember { mutableStateOf("All") }
    val categories = remember(files) { listOf("All") + files.map { it.category }.distinct().sorted() }
    val filtered = files.filter { file ->
        (selectedCategory == "All" || file.category == selectedCategory) &&
            (query.isBlank() || file.name.contains(query, ignoreCase = true))
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 104.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                NavigationTitle(title = "Files (${files.size})")
                OutlinedButton(onClick = onRefresh, shape = CircleShape) { Text("Refresh") }
            }
        }
        item {
            TonalInputField(
                value = query,
                onValueChange = { query = it },
                placeholder = "Search received files",
            )
        }
        item {
            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                items(categories) { cat ->
                    FilterChip(
                        selected = selectedCategory == cat,
                        onClick = { selectedCategory = cat },
                        label = { Text(cat) },
                    )
                }
            }
        }
        if (filtered.isEmpty()) {
            item {
                TranslucentCard {
                    Text("No matching files", style = MaterialTheme.typography.titleMedium)
                    Text(
                        "Files received from your laptop appear here unmodified.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        } else {
            items(filtered, key = { it.uri.toString() }) { file ->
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
                                "${file.category} · ${formatByteCount(file.sizeBytes)}",
                                style = MaterialTheme.typography.bodySmall.copy(fontFeatureSettings = "tnum"),
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        Spacer(Modifier.width(8.dp))
                        OutlinedButton(onClick = { onPreviewFile(file) }, shape = CircleShape) { Text("Open") }
                    }
                }
            }
        }
    }
}

@Composable
fun DevicesScreen(
    pairedDevices: List<PairedDevice>,
    onPairWithQrPayload: (String) -> Unit,
    onSelectDevice: (PairedDevice) -> Unit,
    onRenameDevice: (String, String) -> Unit,
    onRemoveDevice: (String) -> Unit,
) {
    var qrInput by remember { mutableStateOf("") }
    var renameTargetId by remember { mutableStateOf<String?>(null) }
    var renameText by remember { mutableStateOf("") }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 104.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        item {
            NavigationTitle(title = "Paired devices")
        }
        item {
            TranslucentCard {
                Text("Add trusted laptop", style = MaterialTheme.typography.titleMedium)
                Text(
                    "Paste the gallerysync://pair URI or JSON payload from your Windows dashboard.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                TonalInputField(
                    value = qrInput,
                    onValueChange = { qrInput = it },
                    placeholder = "gallerysync://pair?data=...",
                    singleLine = false,
                )
                PillButton(
                    label = "Pair device",
                    onClick = {
                        onPairWithQrPayload(qrInput)
                        qrInput = ""
                    },
                    enabled = qrInput.isNotBlank(),
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }

        items(pairedDevices, key = { it.deviceId }) { dev ->
            TranslucentCard(radius = 20.dp, padding = PaddingValues(16.dp)) {
                Text(dev.displayName, style = MaterialTheme.typography.titleMedium)
                Text(
                    "${dev.platform} · ${dev.hostUrl} · TCP ${dev.tcpPort}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                if (renameTargetId == dev.deviceId) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                        TonalInputField(
                            value = renameText,
                            onValueChange = { renameText = it },
                            placeholder = "Device name",
                            modifier = Modifier.weight(1f),
                        )
                        PillButton(
                            label = "Save",
                            onClick = {
                                onRenameDevice(dev.deviceId, renameText)
                                renameTargetId = null
                            },
                            modifier = Modifier.width(86.dp),
                            height = 42.dp,
                        )
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    PillButton(
                        label = "Use",
                        onClick = { onSelectDevice(dev) },
                        modifier = Modifier.width(80.dp),
                        height = 38.dp,
                    )
                    OutlinedButton(
                        onClick = {
                            renameTargetId = dev.deviceId
                            renameText = dev.displayName
                        },
                        shape = CircleShape,
                    ) { Text("Rename") }
                    OutlinedButton(
                        onClick = { onRemoveDevice(dev.deviceId) },
                        shape = CircleShape,
                    ) { Text("Revoke") }
                }
            }
        }
    }
}

@Composable
fun SettingsScreen(
    settings: AppSettings,
    diagnostics: DiscoveryDiagnostics,
    onUpdateSettings: ((AppSettings) -> AppSettings) -> Unit,
    onPickDownloadFolder: () -> Unit,
) {
    var nameInput by remember(settings.deviceName) { mutableStateOf(settings.deviceName) }
    var urlInput by remember(settings.serverUrl) { mutableStateOf(settings.serverUrl) }
    var pinInput by remember(settings.pin) { mutableStateOf(settings.pin) }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 104.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        item {
            NavigationTitle(title = "Settings")
        }

        item {
            TranslucentCard {
                Text("Device & host", style = MaterialTheme.typography.titleMedium)
                TonalInputField(
                    value = nameInput,
                    onValueChange = { nameInput = it },
                    label = "Device name",
                    placeholder = "Android Phone",
                )
                TonalInputField(
                    value = urlInput,
                    onValueChange = { urlInput = it },
                    label = "Default host URL",
                    placeholder = "http://192.168.100.10:8765",
                )
                TonalInputField(
                    value = pinInput,
                    onValueChange = { pinInput = it },
                    label = "Access PIN",
                    placeholder = "Optional",
                )
                PillButton(
                    label = "Save connection",
                    onClick = {
                        onUpdateSettings {
                            it.copy(
                                deviceName = nameInput.trim().ifBlank { it.deviceName },
                                serverUrl = urlInput.trim(),
                                pin = pinInput.trim(),
                            )
                        }
                    },
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }

        item {
            TranslucentCard {
                Text("Connection mode", style = MaterialTheme.typography.titleMedium)
                SegmentedPillRow(
                    options = ConnectionMode.entries,
                    selected = settings.connectionMode,
                    labelFor = {
                        when (it) {
                            ConnectionMode.OFFLINE_DIRECT -> "Offline"
                            ConnectionMode.LOCAL_NETWORK -> "Local Wi-Fi"
                            ConnectionMode.REMOTE_TUNNEL -> "Tunnel"
                        }
                    },
                    onSelect = { mode -> onUpdateSettings { it.copy(connectionMode = mode) } },
                )

                Text("Chunk size", style = MaterialTheme.typography.titleMedium)
                SegmentedPillRow(
                    options = listOf(1, 2, 4),
                    selected = settings.chunkSizeMb,
                    labelFor = { "$it MB" },
                    onSelect = { mb -> onUpdateSettings { it.copy(chunkSizeMb = mb) } },
                )

                Text("Appearance", style = MaterialTheme.typography.titleMedium)
                SegmentedPillRow(
                    options = ThemePreference.entries,
                    selected = settings.theme,
                    labelFor = { it.name.lowercase().replaceFirstChar { ch -> ch.uppercase() } },
                    onSelect = { theme -> onUpdateSettings { it.copy(theme = theme) } },
                )
            }
        }

        item {
            GroupedContainer {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 18.dp, vertical = 10.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text("Transfer notifications", style = MaterialTheme.typography.bodyMedium)
                    Switch(
                        checked = settings.notificationsEnabled,
                        onCheckedChange = { enabled -> onUpdateSettings { it.copy(notificationsEnabled = enabled) } },
                    )
                }
                GroupDivider()
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 18.dp, vertical = 10.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text("Auto-accept trusted offers", style = MaterialTheme.typography.bodyMedium)
                    Switch(
                        checked = settings.autoAcceptTrusted,
                        onCheckedChange = { enabled -> onUpdateSettings { it.copy(autoAcceptTrusted = enabled) } },
                    )
                }
                GroupDivider()
                Column(modifier = Modifier.fillMaxWidth().padding(16.dp)) {
                    OutlinedButton(
                        onClick = onPickDownloadFolder,
                        modifier = Modifier.fillMaxWidth(),
                        shape = CircleShape,
                    ) {
                        Text(if (settings.downloadTreeUri.isBlank()) "Select download folder" else "Change SAF download folder")
                    }
                }
            }
        }

        item {
            GroupedContainer {
                Column(
                    modifier = Modifier.fillMaxWidth().padding(18.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Text("Diagnostics", style = MaterialTheme.typography.titleMedium)
                    Text("Device ID: ${settings.deviceId}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Text("Wi-Fi: ${diagnostics.wifiConnected} · mDNS: ${diagnostics.mDnsActive}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Text("Wi-Fi Direct API: ${diagnostics.wifiDirectSupported}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Text("GallerySync v2.0.0 · Lossless GSYNC1 + SHA-256", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
    }
}

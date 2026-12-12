package com.galleryshare.app.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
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
import androidx.compose.ui.draw.clip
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
import com.galleryshare.app.ui.components.ActionPillButton
import com.galleryshare.app.ui.components.FileTypeChip
import com.galleryshare.app.ui.components.RecessedField
import com.galleryshare.app.ui.components.SectionOverline
import com.galleryshare.app.ui.components.SlidingSegmentedControl
import com.galleryshare.app.ui.components.StaggeredEntrance
import com.galleryshare.app.ui.components.SurfacePanel
import com.galleryshare.app.ui.theme.LocalAppPalette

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
            StaggeredEntrance(index = 0) {
                Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    SectionOverline(text = "Real-Time Telemetry")
                    Text("Transfer Queue", style = MaterialTheme.typography.headlineSmall)
                }
            }
        }
        if (transfers.isEmpty()) {
            item {
                StaggeredEntrance(index = 1) {
                    SurfacePanel {
                        Text("No transfers recorded", style = MaterialTheme.typography.titleMedium)
                        Text(
                            "Send or accept files to monitor chunk throughput, ETA, and SHA-256 verification.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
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
            StaggeredEntrance(index = 0) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                        SectionOverline(text = "Original Quality")
                        Text("Vault (${files.size})", style = MaterialTheme.typography.headlineSmall)
                    }
                    OutlinedButton(onClick = onRefresh, shape = CircleShape) { Text("Refresh") }
                }
            }
        }
        item {
            StaggeredEntrance(index = 1) {
                RecessedField(
                    value = query,
                    onValueChange = { query = it },
                    placeholder = "Search received files",
                )
            }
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
                SurfacePanel {
                    Text("No matching local files", style = MaterialTheme.typography.titleMedium)
                    Text(
                        "Files received from your laptop appear here sorted cleanly by category without compression.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        } else {
            items(filtered, key = { it.uri.toString() }) { file ->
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
            StaggeredEntrance(index = 0) {
                SurfacePanel {
                    SectionOverline(text = "QR Trust Pairing")
                    Text("Pair Trusted Device", style = MaterialTheme.typography.headlineSmall)
                    Text(
                        "Paste the gallerysync://pair URI or JSON payload generated on your Windows laptop.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    RecessedField(
                        value = qrInput,
                        onValueChange = { qrInput = it },
                        label = "Pairing Payload",
                        placeholder = "gallerysync://pair?data=...",
                        singleLine = false,
                    )
                    ActionPillButton(
                        label = "Pair Device",
                        onClick = {
                            onPairWithQrPayload(qrInput)
                            qrInput = ""
                        },
                        enabled = qrInput.isNotBlank(),
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            }
        }

        items(pairedDevices, key = { it.deviceId }) { dev ->
            SurfacePanel(radius = 18.dp, padding = PaddingValues(15.dp)) {
                Text(dev.displayName, style = MaterialTheme.typography.titleMedium)
                Text(
                    "${dev.platform} · ${dev.hostUrl} · TCP ${dev.tcpPort}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                if (renameTargetId == dev.deviceId) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                        RecessedField(
                            value = renameText,
                            onValueChange = { renameText = it },
                            placeholder = "Device name",
                            modifier = Modifier.weight(1f),
                        )
                        ActionPillButton(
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
                    ActionPillButton(
                        label = "Use",
                        onClick = { onSelectDevice(dev) },
                        modifier = Modifier.width(84.dp),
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
    val palette = LocalAppPalette.current
    var nameInput by remember(settings.deviceName) { mutableStateOf(settings.deviceName) }
    var urlInput by remember(settings.serverUrl) { mutableStateOf(settings.serverUrl) }
    var pinInput by remember(settings.pin) { mutableStateOf(settings.pin) }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 104.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        item {
            StaggeredEntrance(index = 0) {
                Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    SectionOverline(text = "Preferences & Security")
                    Text("Settings", style = MaterialTheme.typography.headlineSmall)
                }
            }
        }
        item {
            StaggeredEntrance(index = 1) {
                SurfacePanel {
                    Text("Identity & Host Target", style = MaterialTheme.typography.titleMedium)
                    RecessedField(
                        value = nameInput,
                        onValueChange = { nameInput = it },
                        label = "Device Name",
                        placeholder = "Android Phone",
                    )
                    RecessedField(
                        value = urlInput,
                        onValueChange = { urlInput = it },
                        label = "Default Host URL",
                        placeholder = "http://192.168.100.10:8765",
                    )
                    RecessedField(
                        value = pinInput,
                        onValueChange = { pinInput = it },
                        label = "Access PIN",
                        placeholder = "Optional",
                    )
                    ActionPillButton(
                        label = "Save Identity & Connection",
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
        }

        item {
            StaggeredEntrance(index = 2) {
                SurfacePanel {
                    Text("Connection Mode", style = MaterialTheme.typography.titleMedium)
                    SlidingSegmentedControl(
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

                    Text("Chunk Size", style = MaterialTheme.typography.titleMedium)
                    SlidingSegmentedControl(
                        options = listOf(1, 2, 4),
                        selected = settings.chunkSizeMb,
                        labelFor = { "$it MB" },
                        onSelect = { mb -> onUpdateSettings { it.copy(chunkSizeMb = mb) } },
                    )

                    Text("Appearance", style = MaterialTheme.typography.titleMedium)
                    SlidingSegmentedControl(
                        options = ThemePreference.entries,
                        selected = settings.theme,
                        labelFor = { it.name.lowercase().replaceFirstChar { ch -> ch.uppercase() } },
                        onSelect = { theme -> onUpdateSettings { it.copy(theme = theme) } },
                    )

                    OutlinedButton(
                        onClick = onPickDownloadFolder,
                        modifier = Modifier.fillMaxWidth(),
                        shape = CircleShape,
                    ) {
                        Text(if (settings.downloadTreeUri.isBlank()) "Select Default Download Folder" else "Change SAF Download Folder")
                    }

                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(13.dp))
                            .background(palette.surfaceRecessed)
                            .border(0.5.dp, palette.hairline, RoundedCornerShape(13.dp))
                            .padding(horizontal = 14.dp, vertical = 6.dp),
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text("Transfer notifications", style = MaterialTheme.typography.bodyMedium)
                            Switch(
                                checked = settings.notificationsEnabled,
                                onCheckedChange = { enabled -> onUpdateSettings { it.copy(notificationsEnabled = enabled) } },
                            )
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text("Auto-accept trusted offers", style = MaterialTheme.typography.bodyMedium)
                            Switch(
                                checked = settings.autoAcceptTrusted,
                                onCheckedChange = { enabled -> onUpdateSettings { it.copy(autoAcceptTrusted = enabled) } },
                            )
                        }
                    }
                }
            }
        }

        item {
            StaggeredEntrance(index = 3) {
                SurfacePanel {
                    SectionOverline(text = "Diagnostics")
                    Text("Device ID: ${settings.deviceId}", style = MaterialTheme.typography.labelSmall)
                    Text("Wi-Fi: ${diagnostics.wifiConnected} · mDNS: ${diagnostics.mDnsActive}", style = MaterialTheme.typography.bodySmall)
                    Text("Wi-Fi Direct API: ${diagnostics.wifiDirectSupported}", style = MaterialTheme.typography.bodySmall)
                    Spacer(Modifier.height(2.dp))
                    Text(
                        "GallerySync v2.0.0 · Lossless GSYNC1 + HTTP/SHA-256",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
    }
}

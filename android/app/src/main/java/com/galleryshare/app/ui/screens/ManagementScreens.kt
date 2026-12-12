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
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.MaterialTheme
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
import com.galleryshare.app.R
import com.galleryshare.app.model.AppSettings
import com.galleryshare.app.model.ConnectionMode
import com.galleryshare.app.model.LocalStoredFile
import com.galleryshare.app.model.PairedDevice
import com.galleryshare.app.model.ThemePreference
import com.galleryshare.app.model.TransferRecord
import com.galleryshare.app.ui.components.CompactTonalPill
import com.galleryshare.app.ui.components.GroupDivider
import com.galleryshare.app.ui.components.GroupedContainer
import com.galleryshare.app.ui.components.NavigationTitle
import com.galleryshare.app.ui.components.PillButton
import com.galleryshare.app.ui.components.SegmentedPillRow
import com.galleryshare.app.ui.components.TonalFileGlyph
import com.galleryshare.app.ui.components.TonalFilterPill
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
                    Column(
                        modifier = Modifier.fillMaxWidth().padding(vertical = 10.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        TonalFileGlyph(painter = painterResource(R.drawable.ic_nav_queue))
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
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                NavigationTitle(title = "Files (${files.size})")
                CompactTonalPill(
                    label = "Refresh",
                    icon = painterResource(R.drawable.ic_action_refresh),
                    onClick = onRefresh,
                )
            }
        }
        item {
            TonalInputField(
                value = query,
                onValueChange = { query = it },
                placeholder = "Search received files",
                leadingIcon = painterResource(R.drawable.ic_search),
            )
        }
        if (categories.size > 1) {
            item {
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(categories) { cat ->
                        TonalFilterPill(
                            label = cat,
                            selected = selectedCategory == cat,
                            onClick = { selectedCategory = cat },
                        )
                    }
                }
            }
        }
        if (filtered.isEmpty()) {
            item {
                TranslucentCard {
                    Column(
                        modifier = Modifier.fillMaxWidth().padding(vertical = 10.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        TonalFileGlyph(painter = painterResource(R.drawable.ic_nav_files_outline))
                        Text(
                            if (files.isEmpty()) "No received files yet" else "No matching files",
                            style = MaterialTheme.typography.titleMedium,
                        )
                        Text(
                            "Files received from your laptop appear here unmodified.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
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
                        CompactTonalPill(label = "Open", onClick = { onPreviewFile(file) })
                    }
                }
            }
        }
    }
}

@Composable
fun DevicesScreen(
    pairedDevices: List<PairedDevice>,
    activeTargetUrl: String,
    onRequestDirectPair: (String) -> Unit,
    onPairWithCode: (String, String) -> Unit,
    onPairWithQrPayload: (String) -> Unit,
    onSelectDevice: (PairedDevice) -> Unit,
    onRenameDevice: (String, String) -> Unit,
    onRemoveDevice: (String) -> Unit,
) {
    var codeInput by remember { mutableStateOf("") }
    var hostInput by remember(activeTargetUrl) { mutableStateOf(activeTargetUrl) }
    var showQrPaste by remember { mutableStateOf(false) }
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
                Text("Pair a laptop", style = MaterialTheme.typography.titleMedium)
                Text(
                    "Send a 1-tap pairing request to your laptop or enter the 6-digit code shown on its screen.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                TonalInputField(
                    value = hostInput,
                    onValueChange = { hostInput = it },
                    label = "Laptop URL",
                    placeholder = "http://192.168.100.10:8765",
                )
                PillButton(
                    label = "Send 1-Tap Pair Request",
                    onClick = { onRequestDirectPair(hostInput) },
                    enabled = hostInput.isNotBlank(),
                    modifier = Modifier.fillMaxWidth(),
                )
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    TonalInputField(
                        value = codeInput,
                        onValueChange = { codeInput = it.filter { ch -> ch.isDigit() }.take(6) },
                        placeholder = "6-digit code",
                        modifier = Modifier.weight(1f),
                    )
                    CompactTonalPill(
                        label = "Pair Code",
                        onClick = {
                            onPairWithCode(hostInput, codeInput)
                            codeInput = ""
                        },
                        primary = codeInput.length == 6 && hostInput.isNotBlank(),
                    )
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.End,
                ) {
                    CompactTonalPill(
                        label = if (showQrPaste) "Hide QR paste" else "Paste QR payload",
                        onClick = { showQrPaste = !showQrPaste },
                    )
                }
                if (showQrPaste) {
                    TonalInputField(
                        value = qrInput,
                        onValueChange = { qrInput = it },
                        placeholder = "gallerysync://pair?data=...",
                        singleLine = false,
                    )
                    PillButton(
                        label = "Pair with QR payload",
                        onClick = {
                            onPairWithQrPayload(qrInput)
                            qrInput = ""
                            showQrPaste = false
                        },
                        enabled = qrInput.isNotBlank(),
                        primary = false,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            }
        }

        if (pairedDevices.isEmpty()) {
            item {
                TranslucentCard {
                    Column(
                        modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        TonalFileGlyph(painter = painterResource(R.drawable.ic_nav_devices_outline))
                        Text("No paired devices", style = MaterialTheme.typography.titleMedium)
                        Text(
                            "Scan or paste a pairing QR payload from your laptop to enable direct encrypted transfers.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        }

        items(pairedDevices, key = { it.deviceId }) { dev ->
            TranslucentCard(radius = 20.dp, padding = PaddingValues(16.dp)) {
                Text(dev.displayName, style = MaterialTheme.typography.titleMedium)
                Text(
                    "${dev.platform.replaceFirstChar { it.uppercase() }} · ${dev.hostUrl} · TCP ${dev.tcpPort}",
                    style = MaterialTheme.typography.bodySmall.copy(fontFeatureSettings = "tnum"),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (renameTargetId == dev.deviceId) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                        TonalInputField(
                            value = renameText,
                            onValueChange = { renameText = it },
                            placeholder = "Device name",
                            modifier = Modifier.weight(1f),
                        )
                        CompactTonalPill(
                            label = "Save",
                            onClick = {
                                onRenameDevice(dev.deviceId, renameText)
                                renameTargetId = null
                            },
                            primary = true,
                        )
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    CompactTonalPill(
                        label = "Use",
                        onClick = { onSelectDevice(dev) },
                        primary = true,
                    )
                    CompactTonalPill(
                        label = "Rename",
                        onClick = {
                            renameTargetId = dev.deviceId
                            renameText = dev.displayName
                        },
                    )
                    CompactTonalPill(
                        label = "Revoke",
                        onClick = { onRemoveDevice(dev.deviceId) },
                        destructive = true,
                    )
                }
            }
        }
    }
}

@Composable
fun SettingsScreen(
    settings: AppSettings,
    onUpdateSettings: ((AppSettings) -> AppSettings) -> Unit,
    onPickDownloadFolder: () -> Unit,
) {
    var nameInput by remember(settings.deviceName) { mutableStateOf(settings.deviceName) }
    var urlInput by remember(settings.serverUrl) { mutableStateOf(settings.serverUrl) }
    var pinInput by remember(settings.pin) { mutableStateOf(settings.pin) }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 32.dp),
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
                Column(modifier = Modifier.fillMaxWidth().padding(16.dp)) {
                    PillButton(
                        label = if (settings.downloadTreeUri.isBlank()) "Select download folder" else "Change SAF download folder",
                        icon = painterResource(R.drawable.ic_action_folder),
                        onClick = onPickDownloadFolder,
                        modifier = Modifier.fillMaxWidth(),
                        primary = false,
                        height = 44.dp,
                    )
                }
            }
        }

        item {
            Text(
                text = "GallerySync v2.0.0 · Lossless SHA-256 verified",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 6.dp),
            )
        }
    }
}

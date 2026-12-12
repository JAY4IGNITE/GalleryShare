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
import androidx.compose.material3.OutlinedTextField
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
import com.galleryshare.app.ui.components.TokitoBezelCard
import com.galleryshare.app.ui.components.TokitoEyebrow
import com.galleryshare.app.ui.components.TokitoPillButton
import com.galleryshare.app.ui.theme.LocalTokitoColors

@Composable
fun TransfersScreen(
    transfers: List<TransferRecord>,
    onPause: (String) -> Unit,
    onResume: (TransferRecord) -> Unit,
    onCancel: (String) -> Unit,
) {
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 104.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        item {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                TokitoEyebrow(text = "Queue · Real-Time Telemetry")
                Text("Transfer Manager", style = MaterialTheme.typography.headlineSmall)
            }
        }
        if (transfers.isEmpty()) {
            item {
                TokitoBezelCard {
                    Text("No transfers recorded", style = MaterialTheme.typography.titleMedium)
                    Text(
                        "Send or accept files to inspect real-time chunk speed, ETA, and SHA-256 verification.",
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
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 104.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    TokitoEyebrow(text = "Vault · Original Quality")
                    Text("Files (${files.size})", style = MaterialTheme.typography.headlineSmall)
                }
                OutlinedButton(onClick = onRefresh, shape = CircleShape) { Text("Refresh") }
            }
        }
        item {
            OutlinedTextField(
                value = query,
                onValueChange = { query = it },
                label = { Text("Search received files") },
                modifier = Modifier.fillMaxWidth(),
                singleLine = true,
                shape = RoundedCornerShape(14.dp),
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
                TokitoBezelCard {
                    Text("No matching local files", style = MaterialTheme.typography.titleMedium)
                    Text(
                        "Received files from your laptop appear here sorted cleanly by category without compression.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        } else {
            items(filtered, key = { it.uri.toString() }) { file ->
                TokitoBezelCard(outerRadius = 18.dp, shellPadding = 3.dp, innerPadding = PaddingValues(14.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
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
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 104.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        item {
            TokitoBezelCard {
                TokitoEyebrow(text = "Trust · QR Pairing")
                Text("Pair Trusted Device", style = MaterialTheme.typography.headlineSmall)
                Text(
                    "Paste the gallerysync://pair URI or JSON pairing payload generated on your Windows laptop.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                OutlinedTextField(
                    value = qrInput,
                    onValueChange = { qrInput = it },
                    label = { Text("Pairing URI / Payload") },
                    modifier = Modifier.fillMaxWidth(),
                    maxLines = 3,
                    shape = RoundedCornerShape(14.dp),
                )
                TokitoPillButton(
                    label = "Pair Device",
                    onClick = {
                        onPairWithQrPayload(qrInput)
                        qrInput = ""
                    },
                    enabled = qrInput.isNotBlank(),
                    modifier = Modifier.fillMaxWidth(),
                    primary = true,
                )
            }
        }

        items(pairedDevices, key = { it.deviceId }) { dev ->
            TokitoBezelCard(outerRadius = 20.dp, shellPadding = 3.dp, innerPadding = PaddingValues(16.dp)) {
                Text(dev.displayName, style = MaterialTheme.typography.titleMedium)
                Text(
                    "${dev.platform} · ${dev.hostUrl} · TCP ${dev.tcpPort}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                if (renameTargetId == dev.deviceId) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                        OutlinedTextField(
                            value = renameText,
                            onValueChange = { renameText = it },
                            modifier = Modifier.weight(1f),
                            singleLine = true,
                            shape = RoundedCornerShape(12.dp),
                        )
                        TokitoPillButton(
                            label = "Save",
                            onClick = {
                                onRenameDevice(dev.deviceId, renameText)
                                renameTargetId = null
                            },
                            modifier = Modifier.width(88.dp),
                        )
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    TokitoPillButton(
                        label = "Use",
                        onClick = { onSelectDevice(dev) },
                        modifier = Modifier.width(88.dp),
                        primary = true,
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
    val tk = LocalTokitoColors.current
    var nameInput by remember(settings.deviceName) { mutableStateOf(settings.deviceName) }
    var urlInput by remember(settings.serverUrl) { mutableStateOf(settings.serverUrl) }
    var pinInput by remember(settings.pin) { mutableStateOf(settings.pin) }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 104.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        item {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                TokitoEyebrow(text = "Preferences · Security")
                Text("Settings", style = MaterialTheme.typography.headlineSmall)
            }
        }
        item {
            TokitoBezelCard {
                Text("Identity & Host Target", style = MaterialTheme.typography.titleMedium)
                OutlinedTextField(
                    value = nameInput,
                    onValueChange = { nameInput = it },
                    label = { Text("Device Name") },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true,
                    shape = RoundedCornerShape(14.dp),
                )
                OutlinedTextField(
                    value = urlInput,
                    onValueChange = { urlInput = it },
                    label = { Text("Default Host URL") },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true,
                    shape = RoundedCornerShape(14.dp),
                )
                OutlinedTextField(
                    value = pinInput,
                    onValueChange = { pinInput = it },
                    label = { Text("Access PIN") },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true,
                    shape = RoundedCornerShape(14.dp),
                )
                TokitoPillButton(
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

        item {
            TokitoBezelCard {
                Text("Connection Mode", style = MaterialTheme.typography.titleMedium)
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(ConnectionMode.entries) { mode ->
                        FilterChip(
                            selected = settings.connectionMode == mode,
                            onClick = { onUpdateSettings { it.copy(connectionMode = mode) } },
                            label = { Text(mode.label) },
                        )
                    }
                }

                Text("Chunk Size", style = MaterialTheme.typography.titleMedium)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf(1, 2, 4).forEach { mb ->
                        FilterChip(
                            selected = settings.chunkSizeMb == mb,
                            onClick = { onUpdateSettings { it.copy(chunkSizeMb = mb) } },
                            label = { Text("$mb MB") },
                        )
                    }
                }

                Text("Appearance", style = MaterialTheme.typography.titleMedium)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    ThemePreference.entries.forEach { theme ->
                        FilterChip(
                            selected = settings.theme == theme,
                            onClick = { onUpdateSettings { it.copy(theme = theme) } },
                            label = { Text(theme.name.lowercase().replaceFirstChar { it.uppercase() }) },
                        )
                    }
                }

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
                        .clip(RoundedCornerShape(14.dp))
                        .background(tk.insetWell)
                        .border(0.5.dp, tk.shellBorder, RoundedCornerShape(14.dp))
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

        item {
            TokitoBezelCard(innerPadding = PaddingValues(16.dp)) {
                TokitoEyebrow(text = "Diagnostics · Node Info")
                Text("Device ID: ${settings.deviceId}", style = MaterialTheme.typography.labelSmall)
                Text("Wi-Fi connected: ${diagnostics.wifiConnected} · mDNS: ${diagnostics.mDnsActive}", style = MaterialTheme.typography.bodySmall)
                Text("Wi-Fi Direct API: ${diagnostics.wifiDirectSupported}", style = MaterialTheme.typography.bodySmall)
                Spacer(Modifier.height(2.dp))
                Text(
                    "GalleryShare v2.0.0 · Lossless GSYNC1 + HTTP/SHA-256",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

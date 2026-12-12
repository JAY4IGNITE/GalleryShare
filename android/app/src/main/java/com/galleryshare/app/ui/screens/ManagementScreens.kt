package com.galleryshare.app.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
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

@Composable
fun TransfersScreen(
    transfers: List<TransferRecord>,
    onPause: (String) -> Unit,
    onResume: (TransferRecord) -> Unit,
    onCancel: (String) -> Unit,
) {
    LazyColumn(
        modifier = Modifier.fillMaxSize().padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item {
            Text("Transfer Manager", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold)
        }
        if (transfers.isEmpty()) {
            item {
                Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
                    Column(modifier = Modifier.fillMaxWidth().padding(22.dp)) {
                        Text("No transfers recorded", fontWeight = FontWeight.Medium)
                        Text(
                            "Send or accept files to monitor real-time chunk progress, speed, and SHA-256 verification.",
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
        modifier = Modifier.fillMaxSize().padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text("Files (${files.size})", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold)
                OutlinedButton(onClick = onRefresh) { Text("Refresh") }
            }
        }
        item {
            OutlinedTextField(
                value = query,
                onValueChange = { query = it },
                label = { Text("Search received files") },
                modifier = Modifier.fillMaxWidth(),
                singleLine = true,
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
                Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
                    Column(modifier = Modifier.fillMaxWidth().padding(22.dp)) {
                        Text("No matching local files", fontWeight = FontWeight.Medium)
                    }
                }
            }
        } else {
            items(filtered, key = { it.uri.toString() }) { file ->
                Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(14.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(file.name, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(
                                "${file.category} · ${formatByteCount(file.sizeBytes)}",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        OutlinedButton(onClick = { onPreviewFile(file) }) { Text("Open") }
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
        modifier = Modifier.fillMaxSize().padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item {
            Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
                Column(modifier = Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("Pair Trusted Device", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold)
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
                    )
                    Button(
                        onClick = {
                            onPairWithQrPayload(qrInput)
                            qrInput = ""
                        },
                        enabled = qrInput.isNotBlank(),
                        modifier = Modifier.fillMaxWidth(),
                    ) { Text("Pair Device") }
                }
            }
        }

        items(pairedDevices, key = { it.deviceId }) { dev ->
            Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(dev.displayName, fontWeight = FontWeight.SemiBold)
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
                            )
                            Button(onClick = {
                                onRenameDevice(dev.deviceId, renameText)
                                renameTargetId = null
                            }) { Text("Save") }
                        }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(onClick = { onSelectDevice(dev) }) { Text("Use") }
                        OutlinedButton(onClick = {
                            renameTargetId = dev.deviceId
                            renameText = dev.displayName
                        }) { Text("Rename") }
                        OutlinedButton(onClick = { onRemoveDevice(dev.deviceId) }) { Text("Revoke") }
                    }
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
        modifier = Modifier.fillMaxSize().padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item {
            Text("Settings", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold)
        }
        item {
            Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedTextField(
                        value = nameInput,
                        onValueChange = { nameInput = it },
                        label = { Text("Device Name") },
                        modifier = Modifier.fillMaxWidth(),
                        singleLine = true,
                    )
                    OutlinedTextField(
                        value = urlInput,
                        onValueChange = { urlInput = it },
                        label = { Text("Default Host URL") },
                        modifier = Modifier.fillMaxWidth(),
                        singleLine = true,
                    )
                    OutlinedTextField(
                        value = pinInput,
                        onValueChange = { pinInput = it },
                        label = { Text("Access PIN") },
                        modifier = Modifier.fillMaxWidth(),
                        singleLine = true,
                    )
                    Button(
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
                    ) { Text("Save Identity & Connection") }
                }
            }
        }

        item {
            Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("Connection Mode", fontWeight = FontWeight.SemiBold)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        ConnectionMode.entries.forEach { mode ->
                            FilterChip(
                                selected = settings.connectionMode == mode,
                                onClick = { onUpdateSettings { it.copy(connectionMode = mode) } },
                                label = { Text(mode.label) },
                            )
                        }
                    }

                    Text("Chunk Size", fontWeight = FontWeight.SemiBold)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf(1, 2, 4).forEach { mb ->
                            FilterChip(
                                selected = settings.chunkSizeMb == mb,
                                onClick = { onUpdateSettings { it.copy(chunkSizeMb = mb) } },
                                label = { Text("$mb MB") },
                            )
                        }
                    }

                    Text("Theme", fontWeight = FontWeight.SemiBold)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        ThemePreference.entries.forEach { theme ->
                            FilterChip(
                                selected = settings.theme == theme,
                                onClick = { onUpdateSettings { it.copy(theme = theme) } },
                                label = { Text(theme.name.lowercase().replaceFirstChar { it.uppercase() }) },
                            )
                        }
                    }

                    OutlinedButton(onClick = onPickDownloadFolder, modifier = Modifier.fillMaxWidth()) {
                        Text(if (settings.downloadTreeUri.isBlank()) "Select Default Download Folder" else "Change SAF Download Folder")
                    }

                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        Text("Transfer notifications")
                        Switch(
                            checked = settings.notificationsEnabled,
                            onCheckedChange = { enabled -> onUpdateSettings { it.copy(notificationsEnabled = enabled) } },
                        )
                    }
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        Text("Auto-accept trusted offers")
                        Switch(
                            checked = settings.autoAcceptTrusted,
                            onCheckedChange = { enabled -> onUpdateSettings { it.copy(autoAcceptTrusted = enabled) } },
                        )
                    }
                }
            }
        }

        item {
            Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text("About & Diagnostics", fontWeight = FontWeight.SemiBold)
                    Text("Device ID: ${settings.deviceId}", style = MaterialTheme.typography.bodySmall)
                    Text("Wi-Fi connected: ${diagnostics.wifiConnected} · mDNS: ${diagnostics.mDnsActive}", style = MaterialTheme.typography.bodySmall)
                    Text("Wi-Fi Direct API available: ${diagnostics.wifiDirectSupported}", style = MaterialTheme.typography.bodySmall)
                    Spacer(Modifier.height(2.dp))
                    Text("GalleryShare v2.0.0 · Lossless GSYNC1 + HTTP/SHA-256", style = MaterialTheme.typography.labelSmall)
                }
            }
        }
    }
}

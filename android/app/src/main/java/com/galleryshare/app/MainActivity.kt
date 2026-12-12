package com.galleryshare.app

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Devices
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.SwapHoriz
import androidx.compose.material.icons.rounded.Wifi
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.ContextCompat
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import com.galleryshare.app.ui.MainViewModel
import com.galleryshare.app.ui.screens.DevicesScreen
import com.galleryshare.app.ui.screens.FilesScreen
import com.galleryshare.app.ui.screens.HomeScreen
import com.galleryshare.app.ui.screens.NearbyScreen
import com.galleryshare.app.ui.screens.ReceiveScreen
import com.galleryshare.app.ui.screens.SendScreen
import com.galleryshare.app.ui.screens.SettingsScreen
import com.galleryshare.app.ui.screens.TransfersScreen
import com.galleryshare.app.ui.theme.GalleryShareTheme

class MainActivity : ComponentActivity() {
    private val viewModel: MainViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        handleShareIntent(intent)

        setContent {
            val settings by viewModel.settings.collectAsState()
            val context = LocalContext.current

            val permLauncher = rememberLauncherForActivityResult(
                ActivityResultContracts.RequestMultiplePermissions()
            ) { }

            LaunchedEffect(Unit) {
                val needed = buildList {
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                        if (ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS)
                            != PackageManager.PERMISSION_GRANTED
                        ) {
                            add(Manifest.permission.POST_NOTIFICATIONS)
                        }
                        if (ContextCompat.checkSelfPermission(context, Manifest.permission.NEARBY_WIFI_DEVICES)
                            != PackageManager.PERMISSION_GRANTED
                        ) {
                            add(Manifest.permission.NEARBY_WIFI_DEVICES)
                        }
                    }
                }
                if (needed.isNotEmpty()) {
                    permLauncher.launch(needed.toTypedArray())
                }
            }

            GalleryShareTheme(preference = settings.theme) {
                GalleryShareApp(viewModel = viewModel)
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleShareIntent(intent)
    }

    private fun handleShareIntent(intent: Intent?) {
        if (intent == null) return
        val uris = mutableListOf<Uri>()
        when (intent.action) {
            Intent.ACTION_SEND -> {
                @Suppress("DEPRECATION")
                val single = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    intent.getParcelableExtra(Intent.EXTRA_STREAM, Uri::class.java)
                } else {
                    intent.getParcelableExtra(Intent.EXTRA_STREAM)
                }
                if (single != null) uris.add(single)
            }
            Intent.ACTION_SEND_MULTIPLE -> {
                @Suppress("DEPRECATION")
                val many = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    intent.getParcelableArrayListExtra(Intent.EXTRA_STREAM, Uri::class.java)
                } else {
                    intent.getParcelableArrayListExtra(Intent.EXTRA_STREAM)
                }
                if (many != null) uris.addAll(many)
            }
        }
        if (uris.isNotEmpty()) {
            viewModel.addSelectedUris(uris)
        }
    }
}

@Composable
private fun GalleryShareApp(viewModel: MainViewModel) {
    val navController = rememberNavController()
    val snackbarHostState = remember { SnackbarHostState() }
    val context = LocalContext.current

    val settings by viewModel.settings.collectAsState()
    val connected by viewModel.connectionHealthy.collectAsState()
    val nearbyPeers by viewModel.nearbyPeers.collectAsState()
    val pairedDevices by viewModel.pairedDevices.collectAsState()
    val diagnostics by viewModel.diagnostics.collectAsState()
    val pendingItems by viewModel.pendingSendItems.collectAsState()
    val transfers by viewModel.transfers.collectAsState()
    val inboxFiles by viewModel.inboxFiles.collectAsState()
    val localFiles by viewModel.localFiles.collectAsState()
    val clipboard by viewModel.clipboard.collectAsState()
    val targetUrl by viewModel.selectedTargetUrl.collectAsState()
    val statusMsg by viewModel.statusMessage.collectAsState()

    val pickFilesLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenMultipleDocuments()
    ) { uris -> viewModel.addSelectedUris(uris) }

    val pickSendFolderLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocumentTree()
    ) { treeUri -> if (treeUri != null) viewModel.addSelectedFolder(treeUri) }

    val pickDownloadFolderLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocumentTree()
    ) { treeUri ->
        if (treeUri != null) {
            runCatching {
                context.contentResolver.takePersistableUriPermission(
                    treeUri,
                    Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION,
                )
            }
            viewModel.updateSettings { it.copy(downloadTreeUri = treeUri.toString()) }
            viewModel.refreshLocalFiles()
        }
    }

    LaunchedEffect(statusMsg) {
        statusMsg?.let { msg ->
            snackbarHostState.showSnackbar(msg)
            viewModel.clearMessage()
        }
    }

    LaunchedEffect(pendingItems.size) {
        if (pendingItems.isNotEmpty()) {
            navController.navigate("send") { launchSingleTop = true }
        }
    }

    val navBackStack by navController.currentBackStackEntryAsState()
    val currentRoute = navBackStack?.destination?.route ?: "home"

    Scaffold(
        snackbarHost = { SnackbarHost(snackbarHostState) },
        bottomBar = {
            NavigationBar {
                NavigationBarItem(
                    selected = currentRoute == "home",
                    onClick = { navController.navigate("home") { launchSingleTop = true } },
                    icon = { Icon(Icons.Rounded.Home, contentDescription = null) },
                    label = { Text("Home") },
                )
                NavigationBarItem(
                    selected = currentRoute == "transfers",
                    onClick = { navController.navigate("transfers") { launchSingleTop = true } },
                    icon = { Icon(Icons.Rounded.SwapHoriz, contentDescription = null) },
                    label = { Text("Transfers") },
                )
                NavigationBarItem(
                    selected = currentRoute == "nearby",
                    onClick = { navController.navigate("nearby") { launchSingleTop = true } },
                    icon = { Icon(Icons.Rounded.Wifi, contentDescription = null) },
                    label = { Text("Nearby") },
                )
                NavigationBarItem(
                    selected = currentRoute == "files",
                    onClick = { navController.navigate("files") { launchSingleTop = true } },
                    icon = { Icon(Icons.Rounded.Folder, contentDescription = null) },
                    label = { Text("Files") },
                )
                NavigationBarItem(
                    selected = currentRoute == "devices",
                    onClick = { navController.navigate("devices") { launchSingleTop = true } },
                    icon = { Icon(Icons.Rounded.Devices, contentDescription = null) },
                    label = { Text("Devices") },
                )
                NavigationBarItem(
                    selected = currentRoute == "settings",
                    onClick = { navController.navigate("settings") { launchSingleTop = true } },
                    icon = { Icon(Icons.Rounded.Settings, contentDescription = null) },
                    label = { Text("Settings") },
                )
            }
        },
    ) { padding ->
        NavHost(
            navController = navController,
            startDestination = "home",
            modifier = Modifier.padding(padding),
        ) {
            composable("home") {
                HomeScreen(
                    settings = settings,
                    connected = connected,
                    nearbyPeers = nearbyPeers,
                    transfers = transfers,
                    localFiles = localFiles,
                    clipboard = clipboard,
                    onNavigateSend = { navController.navigate("send") },
                    onNavigateReceive = { navController.navigate("receive") },
                    onNavigateNearby = { navController.navigate("nearby") },
                    onRefreshConnection = { viewModel.refreshRemoteState() },
                    onSendClipboard = { viewModel.sendClipboardSnippet(it) },
                )
            }
            composable("send") {
                SendScreen(
                    pendingItems = pendingItems,
                    targetUrl = targetUrl,
                    nearbyPeers = nearbyPeers,
                    pairedDevices = pairedDevices,
                    chunkSizeMb = settings.chunkSizeMb,
                    onPickFiles = { pickFilesLauncher.launch(arrayOf("*/*")) },
                    onPickFolder = { pickSendFolderLauncher.launch(null) },
                    onSelectTargetUrl = { viewModel.updateSettings { s -> s.copy(serverUrl = it) } },
                    onRemoveItem = { viewModel.removePendingItem(it) },
                    onClearItems = { viewModel.clearPendingItems() },
                    onStartSend = { viewModel.startSendingPending() },
                )
            }
            composable("receive") {
                ReceiveScreen(
                    inboxFiles = inboxFiles,
                    downloadTreeUri = settings.downloadTreeUri,
                    onChooseFolder = { pickDownloadFolderLauncher.launch(null) },
                    onRefresh = { viewModel.refreshRemoteState() },
                    onDownloadFile = { viewModel.downloadInboxFile(it) },
                )
            }
            composable("nearby") {
                NearbyScreen(
                    peers = nearbyPeers,
                    diagnostics = diagnostics,
                    onRefreshDiscovery = { viewModel.discoveryManager.startDiscovery() },
                    onSelectPeer = { peer ->
                        viewModel.selectPeer(peer)
                        navController.navigate("home") { launchSingleTop = true }
                    },
                )
            }
            composable("transfers") {
                TransfersScreen(
                    transfers = transfers,
                    onPause = { viewModel.pauseTransfer(it) },
                    onResume = { viewModel.resumeOrRetryTransfer(it) },
                    onCancel = { viewModel.cancelTransfer(it) },
                )
            }
            composable("files") {
                FilesScreen(
                    files = localFiles,
                    onRefresh = { viewModel.refreshLocalFiles() },
                    onPreviewFile = { file ->
                        runCatching {
                            context.startActivity(viewModel.fileStore.buildOpenPreviewIntent(file))
                        }.onFailure {
                            viewModel.postMessage("No viewer app installed for ${file.name}")
                        }
                    },
                )
            }
            composable("devices") {
                DevicesScreen(
                    pairedDevices = pairedDevices,
                    onPairWithQrPayload = { viewModel.pairWithQrUri(it) },
                    onSelectDevice = {
                        viewModel.selectPairedDevice(it)
                        navController.navigate("home") { launchSingleTop = true }
                    },
                    onRenameDevice = { id, name -> viewModel.renamePairedDevice(id, name) },
                    onRemoveDevice = { viewModel.removePairedDevice(it) },
                )
            }
            composable("settings") {
                SettingsScreen(
                    settings = settings,
                    diagnostics = diagnostics,
                    onUpdateSettings = { viewModel.updateSettings(it) },
                    onPickDownloadFolder = { pickDownloadFolderLauncher.launch(null) },
                )
            }
        }
    }
}

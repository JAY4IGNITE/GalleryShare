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
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Devices
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.SwapHoriz
import androidx.compose.material.icons.rounded.Wifi
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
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
import com.galleryshare.app.ui.theme.LocalTokitoColors

class MainActivity : ComponentActivity() {
    private val viewModel: MainViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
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

private data class DockTab(
    val route: String,
    val label: String,
    val icon: ImageVector,
)

private val DockTabs = listOf(
    DockTab("home", "Home", Icons.Rounded.Home),
    DockTab("transfers", "Queue", Icons.Rounded.SwapHoriz),
    DockTab("nearby", "Nearby", Icons.Rounded.Wifi),
    DockTab("files", "Vault", Icons.Rounded.Folder),
    DockTab("devices", "Devices", Icons.Rounded.Devices),
)

@Composable
private fun GalleryShareApp(viewModel: MainViewModel) {
    val navController = rememberNavController()
    val snackbarHostState = remember { SnackbarHostState() }
    val context = LocalContext.current
    val tk = LocalTokitoColors.current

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
    val isSubRoute = currentRoute in setOf("send", "receive", "settings")

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(
                Brush.verticalGradient(
                    colors = listOf(
                        MaterialTheme.colorScheme.primary.copy(alpha = if (tk.isDark) 0.11f else 0.08f),
                        MaterialTheme.colorScheme.background,
                        MaterialTheme.colorScheme.background,
                    ),
                ),
            ),
    ) {
        Scaffold(
            containerColor = Color.Transparent,
            snackbarHost = { SnackbarHost(snackbarHostState) },
            topBar = {
                TokitoTopHeader(
                    currentRoute = currentRoute,
                    isSubRoute = isSubRoute,
                    connected = connected,
                    onBack = { navController.popBackStack() },
                    onOpenSettings = { navController.navigate("settings") { launchSingleTop = true } },
                )
            },
        ) { padding ->
            NavHost(
                navController = navController,
                startDestination = "home",
                modifier = Modifier.padding(padding),
                enterTransition = { fadeIn() },
                exitTransition = { fadeOut() },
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

        // Detached Tokito Floating Pill Dock
        TokitoFloatingDock(
            currentRoute = currentRoute,
            onNavigate = { route ->
                navController.navigate(route) {
                    launchSingleTop = true
                    popUpTo("home") { saveState = true }
                    restoreState = true
                }
            },
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .windowInsetsPadding(WindowInsets.navigationBars)
                .padding(horizontal = 16.dp, vertical = 12.dp),
        )
    }
}

@Composable
private fun TokitoTopHeader(
    currentRoute: String,
    isSubRoute: Boolean,
    connected: Boolean,
    onBack: () -> Unit,
    onOpenSettings: () -> Unit,
) {
    val tk = LocalTokitoColors.current
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .statusBarsPadding()
            .padding(horizontal = 16.dp, vertical = 10.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            if (isSubRoute) {
                IconButton(
                    onClick = onBack,
                    modifier = Modifier
                        .size(40.dp)
                        .clip(CircleShape)
                        .background(tk.coreSurface)
                        .border(1.dp, tk.shellBorder, CircleShape),
                ) {
                    Icon(
                        Icons.AutoMirrored.Rounded.ArrowBack,
                        contentDescription = "Back",
                        modifier = Modifier.size(18.dp),
                    )
                }
            }
            Column {
                Text(
                    text = "GallerySync",
                    fontSize = 18.sp,
                    fontWeight = FontWeight.SemiBold,
                    letterSpacing = (-0.4).sp,
                )
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp),
                ) {
                    Box(
                        modifier = Modifier
                            .size(6.dp)
                            .clip(CircleShape)
                            .background(if (connected) tk.verifiedGreen else MaterialTheme.colorScheme.onSurfaceVariant),
                    )
                    Text(
                        text = if (connected) "Tokito Link · Ready" else "Tokito Link · Local Standby",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }

        val inSettings = currentRoute == "settings"
        IconButton(
            onClick = onOpenSettings,
            modifier = Modifier
                .size(42.dp)
                .clip(CircleShape)
                .background(if (inSettings) tk.accentSoft else tk.coreSurface)
                .border(1.dp, if (inSettings) MaterialTheme.colorScheme.primary.copy(alpha = 0.4f) else tk.shellBorder, CircleShape),
        ) {
            Icon(
                Icons.Rounded.Settings,
                contentDescription = "Settings",
                tint = if (inSettings) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.size(19.dp),
            )
        }
    }
}

@Composable
private fun TokitoFloatingDock(
    currentRoute: String,
    onNavigate: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val tk = LocalTokitoColors.current
    Box(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(30.dp))
            .background(tk.shell)
            .border(1.dp, tk.shellBorder, RoundedCornerShape(30.dp))
            .padding(4.dp),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(26.dp))
                .background(tk.coreSurface.copy(alpha = 0.96f))
                .border(0.5.dp, tk.shellBorder, RoundedCornerShape(26.dp))
                .padding(horizontal = 6.dp, vertical = 6.dp),
            horizontalArrangement = Arrangement.SpaceEvenly,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            DockTabs.forEach { tab ->
                val selected = currentRoute == tab.route
                val interactionSource = remember { MutableInteractionSource() }
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(20.dp))
                        .background(if (selected) tk.accentSoft else Color.Transparent)
                        .clickable(
                            interactionSource = interactionSource,
                            indication = null,
                            onClick = { onNavigate(tab.route) },
                        )
                        .padding(vertical = 7.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    Icon(
                        imageVector = tab.icon,
                        contentDescription = tab.label,
                        tint = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(20.dp),
                    )
                    Text(
                        text = tab.label,
                        fontSize = 11.sp,
                        fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                        color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                    )
                }
            }
        }
    }
}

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
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Bolt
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
import androidx.compose.material3.Surface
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
import androidx.compose.ui.graphics.graphicsLayer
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
import com.galleryshare.app.ui.components.LiveStatusDot
import com.galleryshare.app.ui.components.StudioEase
import com.galleryshare.app.ui.screens.DevicesScreen
import com.galleryshare.app.ui.screens.FilesScreen
import com.galleryshare.app.ui.screens.HomeScreen
import com.galleryshare.app.ui.screens.NearbyScreen
import com.galleryshare.app.ui.screens.ReceiveScreen
import com.galleryshare.app.ui.screens.SendScreen
import com.galleryshare.app.ui.screens.SettingsScreen
import com.galleryshare.app.ui.screens.TransfersScreen
import com.galleryshare.app.ui.theme.GalleryShareTheme
import com.galleryshare.app.ui.theme.LocalAppPalette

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

private fun dockIndex(route: String?): Int = DockTabs.indexOfFirst { it.route == route }

@Composable
private fun GalleryShareApp(viewModel: MainViewModel) {
    val navController = rememberNavController()
    val snackbarHostState = remember { SnackbarHostState() }
    val context = LocalContext.current
    val palette = LocalAppPalette.current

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
                        MaterialTheme.colorScheme.primary.copy(alpha = if (palette.isDark) 0.10f else 0.07f),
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
                AppTopHeader(
                    currentRoute = currentRoute,
                    isSubRoute = isSubRoute,
                    connected = connected,
                    modeLabel = settings.connectionMode.label,
                    onBack = { navController.popBackStack() },
                    onOpenSettings = { navController.navigate("settings") { launchSingleTop = true } },
                )
            },
        ) { padding ->
            NavHost(
                navController = navController,
                startDestination = "home",
                modifier = Modifier.padding(padding),
                enterTransition = {
                    val fromIdx = dockIndex(initialState.destination.route)
                    val toIdx = dockIndex(targetState.destination.route)
                    when {
                        toIdx < 0 -> slideInVertically(tween(260, easing = StudioEase)) { it / 16 } +
                            fadeIn(tween(220, easing = StudioEase))
                        fromIdx < 0 -> fadeIn(tween(200, easing = StudioEase))
                        toIdx >= fromIdx -> slideInHorizontally(tween(240, easing = StudioEase)) { it / 12 } +
                            fadeIn(tween(220, easing = StudioEase))
                        else -> slideInHorizontally(tween(240, easing = StudioEase)) { -it / 12 } +
                            fadeIn(tween(220, easing = StudioEase))
                    }
                },
                exitTransition = {
                    val fromIdx = dockIndex(initialState.destination.route)
                    val toIdx = dockIndex(targetState.destination.route)
                    when {
                        toIdx < 0 -> fadeOut(tween(160, easing = StudioEase))
                        fromIdx < 0 -> slideOutVertically(tween(220, easing = StudioEase)) { it / 18 } +
                            fadeOut(tween(180, easing = StudioEase))
                        toIdx >= fromIdx -> slideOutHorizontally(tween(200, easing = StudioEase)) { -it / 14 } +
                            fadeOut(tween(160, easing = StudioEase))
                        else -> slideOutHorizontally(tween(200, easing = StudioEase)) { it / 14 } +
                            fadeOut(tween(160, easing = StudioEase))
                    }
                },
                popEnterTransition = { fadeIn(tween(220, easing = StudioEase)) },
                popExitTransition = {
                    slideOutVertically(tween(220, easing = StudioEase)) { it / 16 } +
                        fadeOut(tween(180, easing = StudioEase))
                },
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

        FloatingDock(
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
private fun AppTopHeader(
    currentRoute: String,
    isSubRoute: Boolean,
    connected: Boolean,
    modeLabel: String,
    onBack: () -> Unit,
    onOpenSettings: () -> Unit,
) {
    val palette = LocalAppPalette.current
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .statusBarsPadding()
            .padding(horizontal = 18.dp, vertical = 12.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            if (isSubRoute) {
                IconButton(
                    onClick = onBack,
                    modifier = Modifier
                        .size(40.dp)
                        .clip(CircleShape)
                        .background(palette.surfaceElevated)
                        .border(0.75.dp, palette.hairline, CircleShape),
                ) {
                    Icon(
                        Icons.AutoMirrored.Rounded.ArrowBack,
                        contentDescription = "Back",
                        modifier = Modifier.size(18.dp),
                    )
                }
            } else {
                Box(
                    modifier = Modifier
                        .size(38.dp)
                        .clip(RoundedCornerShape(11.dp))
                        .background(Brush.linearGradient(listOf(palette.ctaStart, palette.ctaEnd))),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Bolt,
                        contentDescription = null,
                        tint = Color.White,
                        modifier = Modifier.size(21.dp),
                    )
                }
            }
            Column(verticalArrangement = Arrangement.spacedBy(1.dp)) {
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
                    LiveStatusDot(active = connected)
                    Text(
                        text = if (connected) "$modeLabel · Online" else "$modeLabel · Standby",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }

        val inSettings = currentRoute == "settings"
        val settingsBg by animateColorAsState(
            targetValue = if (inSettings) palette.accentSoft else palette.surfaceElevated,
            animationSpec = tween(200, easing = StudioEase),
            label = "settingsBg",
        )
        val settingsTint by animateColorAsState(
            targetValue = if (inSettings) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
            animationSpec = tween(200, easing = StudioEase),
            label = "settingsTint",
        )
        IconButton(
            onClick = onOpenSettings,
            modifier = Modifier
                .size(42.dp)
                .clip(CircleShape)
                .background(settingsBg)
                .border(
                    width = 0.75.dp,
                    color = if (inSettings) MaterialTheme.colorScheme.primary.copy(alpha = 0.4f) else palette.hairline,
                    shape = CircleShape,
                ),
        ) {
            Icon(
                Icons.Rounded.Settings,
                contentDescription = "Settings",
                tint = settingsTint,
                modifier = Modifier.size(19.dp),
            )
        }
    }
}

@Composable
private fun FloatingDock(
    currentRoute: String,
    onNavigate: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val palette = LocalAppPalette.current
    val activeIdx = dockIndex(currentRoute)

    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(26.dp),
        color = palette.surfaceElevated.copy(alpha = 0.98f),
        shadowElevation = if (palette.isDark) 12.dp else 8.dp,
    ) {
        BoxWithConstraints(
            modifier = Modifier
                .fillMaxWidth()
                .height(58.dp)
                .border(0.75.dp, palette.hairlineStrong, RoundedCornerShape(26.dp))
                .padding(4.dp),
        ) {
            val tabWidth = maxWidth / DockTabs.size
            if (activeIdx >= 0) {
                val pillOffset by animateDpAsState(
                    targetValue = tabWidth * activeIdx,
                    animationSpec = spring(dampingRatio = 0.8f, stiffness = Spring.StiffnessMedium),
                    label = "dockSlider",
                )
                Box(
                    modifier = Modifier
                        .offset(x = pillOffset)
                        .width(tabWidth)
                        .fillMaxHeight()
                        .clip(RoundedCornerShape(22.dp))
                        .background(palette.accentSoft),
                )
            }

            Row(modifier = Modifier.fillMaxWidth().fillMaxHeight()) {
                DockTabs.forEach { tab ->
                    val selected = currentRoute == tab.route
                    val contentColor by animateColorAsState(
                        targetValue = if (selected) palette.accentText else MaterialTheme.colorScheme.onSurfaceVariant,
                        animationSpec = tween(200, easing = StudioEase),
                        label = "tabColor",
                    )
                    val iconScale by animateFloatAsState(
                        targetValue = if (selected) 1.07f else 1f,
                        animationSpec = spring(dampingRatio = 0.72f, stiffness = Spring.StiffnessMedium),
                        label = "tabScale",
                    )

                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxHeight()
                            .clip(RoundedCornerShape(20.dp))
                            .clickable(
                                interactionSource = remember { MutableInteractionSource() },
                                indication = null,
                                onClick = { onNavigate(tab.route) },
                            ),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.Center,
                    ) {
                        Icon(
                            imageVector = tab.icon,
                            contentDescription = tab.label,
                            tint = contentColor,
                            modifier = Modifier
                                .size(19.dp)
                                .graphicsLayer(scaleX = iconScale, scaleY = iconScale),
                        )
                        Text(
                            text = tab.label,
                            fontSize = 10.5.sp,
                            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                            color = contentColor,
                            maxLines = 1,
                        )
                    }
                }
            }
        }
    }
}

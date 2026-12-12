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
import androidx.annotation.DrawableRes
import androidx.compose.animation.AnimatedVisibility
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import com.galleryshare.app.ui.MainViewModel
import com.galleryshare.app.ui.components.SmoothEase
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

private data class NavTab(
    val route: String,
    val label: String,
    @DrawableRes val activeIconRes: Int,
    @DrawableRes val inactiveIconRes: Int,
)

private val TopTabs = listOf(
    NavTab("home", "Home", R.drawable.ic_nav_home_filled, R.drawable.ic_nav_home_outline),
    NavTab("transfers", "Queue", R.drawable.ic_nav_queue, R.drawable.ic_nav_queue),
    NavTab("nearby", "Nearby", R.drawable.ic_nav_nearby, R.drawable.ic_nav_nearby),
    NavTab("files", "Files", R.drawable.ic_nav_files_filled, R.drawable.ic_nav_files_outline),
    NavTab("devices", "Devices", R.drawable.ic_nav_devices_filled, R.drawable.ic_nav_devices_outline),
)

private fun tabIndex(route: String?): Int = TopTabs.indexOfFirst { it.route == route }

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
    val isSubRoute = currentRoute in setOf("send", "receive", "settings")

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background),
    ) {
        Scaffold(
            containerColor = MaterialTheme.colorScheme.background,
            snackbarHost = {
                SnackbarHost(
                    hostState = snackbarHostState,
                    modifier = Modifier.padding(bottom = if (isSubRoute) 8.dp else 86.dp),
                )
            },
            topBar = {
                AppTopBar(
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
                    val fromIdx = tabIndex(initialState.destination.route)
                    val toIdx = tabIndex(targetState.destination.route)
                    when {
                        toIdx < 0 -> slideInVertically(tween(240, easing = SmoothEase)) { it / 16 } +
                            fadeIn(tween(200, easing = SmoothEase))
                        fromIdx < 0 -> fadeIn(tween(200, easing = SmoothEase))
                        toIdx >= fromIdx -> slideInHorizontally(tween(220, easing = SmoothEase)) { it / 12 } +
                            fadeIn(tween(200, easing = SmoothEase))
                        else -> slideInHorizontally(tween(220, easing = SmoothEase)) { -it / 12 } +
                            fadeIn(tween(200, easing = SmoothEase))
                    }
                },
                exitTransition = {
                    val fromIdx = tabIndex(initialState.destination.route)
                    val toIdx = tabIndex(targetState.destination.route)
                    when {
                        toIdx < 0 -> fadeOut(tween(150, easing = SmoothEase))
                        fromIdx < 0 -> slideOutVertically(tween(200, easing = SmoothEase)) { it / 18 } +
                            fadeOut(tween(160, easing = SmoothEase))
                        toIdx >= fromIdx -> slideOutHorizontally(tween(180, easing = SmoothEase)) { -it / 14 } +
                            fadeOut(tween(150, easing = SmoothEase))
                        else -> slideOutHorizontally(tween(180, easing = SmoothEase)) { it / 14 } +
                            fadeOut(tween(150, easing = SmoothEase))
                    }
                },
                popEnterTransition = { fadeIn(tween(200, easing = SmoothEase)) },
                popExitTransition = {
                    slideOutVertically(tween(200, easing = SmoothEase)) { it / 16 } +
                        fadeOut(tween(160, easing = SmoothEase))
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
                        onNavigateQueue = { navController.navigate("transfers") },
                        onNavigateFiles = { navController.navigate("files") },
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
                        pairedDevices = pairedDevices,
                        diagnostics = diagnostics,
                        onRefreshDiscovery = { viewModel.discoveryManager.startDiscovery() },
                        onSelectPeer = { peer ->
                            viewModel.selectPeer(peer)
                            navController.navigate("home") { launchSingleTop = true }
                        },
                        onPairPeer = { peer ->
                            viewModel.requestDirectPairWithUrl(peer.httpBaseUrl, peer.displayName)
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
                        activeTargetUrl = targetUrl,
                        onRequestDirectPair = { url -> viewModel.requestDirectPairWithUrl(url) },
                        onPairWithCode = { url, code -> viewModel.pairWithCode(url, code) },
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
                        onUpdateSettings = { viewModel.updateSettings(it) },
                        onPickDownloadFolder = { pickDownloadFolderLauncher.launch(null) },
                    )
                }
            }
        }

        AnimatedVisibility(
            visible = !isSubRoute,
            enter = fadeIn(tween(180)) + slideInVertically(tween(220, easing = SmoothEase)) { it / 2 },
            exit = fadeOut(tween(140)) + slideOutVertically(tween(180, easing = SmoothEase)) { it / 2 },
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .windowInsetsPadding(WindowInsets.navigationBars)
                .padding(horizontal = 16.dp, vertical = 12.dp),
        ) {
            TranslucentNavPill(
                currentRoute = currentRoute,
                onNavigate = { route ->
                    navController.navigate(route) {
                        launchSingleTop = true
                        popUpTo("home") { saveState = true }
                        restoreState = true
                    }
                },
            )
        }
    }
}

@Composable
private fun AppTopBar(
    currentRoute: String,
    isSubRoute: Boolean,
    connected: Boolean,
    modeLabel: String,
    onBack: () -> Unit,
    onOpenSettings: () -> Unit,
) {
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
                        .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f)),
                ) {
                    Icon(
                        painter = painterResource(R.drawable.ic_arrow_back),
                        contentDescription = "Back",
                        modifier = Modifier.size(19.dp),
                    )
                }
            }
            Column(verticalArrangement = Arrangement.spacedBy(1.dp)) {
                Text(
                    text = "GallerySync",
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onBackground,
                )
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Box(
                        modifier = Modifier
                            .size(7.dp)
                            .clip(CircleShape)
                            .background(
                                if (connected) MaterialTheme.colorScheme.primary
                                else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.45f),
                            ),
                    )
                    Text(
                        text = if (connected) "$modeLabel · Connected" else "$modeLabel · Standby",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }

        if (!isSubRoute) {
            IconButton(
                onClick = onOpenSettings,
                modifier = Modifier
                    .size(40.dp)
                    .clip(CircleShape)
                    .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f)),
            ) {
                Icon(
                    painter = painterResource(R.drawable.ic_nav_settings),
                    contentDescription = "Settings",
                    tint = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.size(19.dp),
                )
            }
        }
    }
}

/**
 * Clean translucent pill navigation bar with zero drop shadow (flat integration)
 * and smooth sliding Material 3 secondaryContainer indicator.
 */
@Composable
private fun TranslucentNavPill(
    currentRoute: String,
    onNavigate: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val activeIdx = tabIndex(currentRoute)
    val haptics = LocalHapticFeedback.current

    BoxWithConstraints(
        modifier = modifier
            .fillMaxWidth()
            .height(62.dp)
            .clip(RoundedCornerShape(31.dp))
            .background(MaterialTheme.colorScheme.surfaceContainer.copy(alpha = 0.94f))
            .padding(5.dp),
    ) {
        val tabWidth = maxWidth / TopTabs.size
        if (activeIdx >= 0) {
            val pillOffset by animateDpAsState(
                targetValue = tabWidth * activeIdx,
                animationSpec = spring(dampingRatio = 0.84f, stiffness = Spring.StiffnessMedium),
                label = "navPill",
            )
            Box(
                modifier = Modifier
                    .offset(x = pillOffset)
                    .width(tabWidth)
                    .fillMaxHeight()
                    .clip(RoundedCornerShape(26.dp))
                    .background(MaterialTheme.colorScheme.secondaryContainer),
            )
        }

        Row(modifier = Modifier.fillMaxWidth().fillMaxHeight()) {
            TopTabs.forEach { tab ->
                val selected = currentRoute == tab.route
                val contentColor by animateColorAsState(
                    targetValue = if (selected) MaterialTheme.colorScheme.onSecondaryContainer else MaterialTheme.colorScheme.onSurfaceVariant,
                    animationSpec = tween(180, easing = SmoothEase),
                    label = "tabInk",
                )
                val iconScale by animateFloatAsState(
                    targetValue = if (selected) 1.06f else 1f,
                    animationSpec = spring(dampingRatio = 0.76f, stiffness = Spring.StiffnessMedium),
                    label = "tabScale",
                )

                Column(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight()
                        .clip(RoundedCornerShape(26.dp))
                        .clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null,
                        ) {
                            haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            onNavigate(tab.route)
                        },
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center,
                ) {
                    Icon(
                        painter = painterResource(if (selected) tab.activeIconRes else tab.inactiveIconRes),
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

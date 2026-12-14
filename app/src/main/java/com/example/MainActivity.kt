package com.example

import android.Manifest
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.DarkMode
import androidx.compose.material.icons.filled.Dns
import androidx.compose.material.icons.filled.Hub
import androidx.compose.material.icons.filled.LightMode
import androidx.compose.material.icons.filled.Router
import androidx.compose.material.icons.filled.Security
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.outlined.Dns
import androidx.compose.material.icons.outlined.Hub
import androidx.compose.material.icons.outlined.Security
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.CenterAlignedTopAppBar
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.example.gateway.GatewayMode
import com.example.gateway.GatewayStatus
import com.example.ui.GatewayViewModel
import com.example.ui.screens.ClientsScreen
import com.example.ui.screens.DashboardScreen
import com.example.ui.screens.ProvidersScreen
import com.example.ui.screens.QrDialogRequest
import com.example.ui.screens.QrPairingDialog
import com.example.ui.screens.SettingsScreen
import com.example.ui.theme.EdgeGatewayTheme
import com.example.ui.theme.JetBrainsMonoFamily
import kotlinx.coroutines.launch

private enum class GatewayTab(
    val route: String,
    val labelRes: Int,
    val selectedIcon: ImageVector,
    val unselectedIcon: ImageVector
) {
    Dashboard(
        route = "dashboard",
        labelRes = R.string.nav_dashboard,
        selectedIcon = Icons.Filled.Hub,
        unselectedIcon = Icons.Outlined.Hub
    ),
    Clients(
        route = "clients",
        labelRes = R.string.nav_clients,
        selectedIcon = Icons.Filled.Security,
        unselectedIcon = Icons.Outlined.Security
    ),
    Providers(
        route = "providers",
        labelRes = R.string.nav_providers,
        selectedIcon = Icons.Filled.Dns,
        unselectedIcon = Icons.Outlined.Dns
    ),
    Settings(
        route = "settings",
        labelRes = R.string.nav_settings,
        selectedIcon = Icons.Filled.Tune,
        unselectedIcon = Icons.Outlined.Tune
    )
}

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            val viewModel: GatewayViewModel = viewModel()
            val uiState by viewModel.uiState.collectAsStateWithLifecycle()

            EdgeGatewayTheme(darkTheme = uiState.darkMode) {
                EdgeGatewayApp(viewModel = viewModel)
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun EdgeGatewayApp(viewModel: GatewayViewModel) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val snackbarHostState = remember { SnackbarHostState() }
    val coroutineScope = rememberCoroutineScope()

    var currentTab by rememberSaveable { mutableStateOf(GatewayTab.Dashboard) }
    var activeQrRequest by remember { mutableStateOf<QrDialogRequest?>(null) }
    var lastAutoShownAttemptId by remember { mutableStateOf<String?>(null) }

    // Automatically open QR pairing dialog when a new unauthorized HTTP 401 attempt arrives
    val latestPending = uiState.pendingPairingAttempts.firstOrNull()
    LaunchedEffect(latestPending?.id) {
        if (latestPending != null &&
            latestPending.id != lastAutoShownAttemptId &&
            activeQrRequest == null
        ) {
            lastAutoShownAttemptId = latestPending.id
            activeQrRequest = QrDialogRequest(
                initialDeviceName = latestPending.deviceName,
                initialIpAddress = latestPending.ipAddress,
                token = latestPending.tempToken,
                pendingAttemptId = latestPending.id
            )
        }
    }

    // Handle back button on secondary tabs
    BackHandler(enabled = currentTab != GatewayTab.Dashboard) {
        currentTab = GatewayTab.Dashboard
    }

    // Android 13+ notification permission check
    var hasNotificationPermission by remember {
        mutableStateOf(
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                ContextCompat.checkSelfPermission(
                    context,
                    Manifest.permission.POST_NOTIFICATIONS
                ) == PackageManager.PERMISSION_GRANTED
            } else {
                true
            }
        )
    }

    val notificationPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        hasNotificationPermission = granted
    }

    fun showMessage(message: String) {
        coroutineScope.launch {
            snackbarHostState.currentSnackbarData?.dismiss()
            snackbarHostState.showSnackbar(message)
        }
    }

    fun copyToClipboard(label: String, text: String) {
        val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
        clipboard?.setPrimaryClip(ClipData.newPlainText(label, text))
        showMessage(context.getString(R.string.action_copied))
    }

    val pendingCount = uiState.pendingPairingAttempts.size

    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val useNavigationRail = maxWidth >= 840.dp

        Scaffold(
            modifier = Modifier.fillMaxSize(),
            contentWindowInsets = WindowInsets(0, 0, 0, 0),
            containerColor = MaterialTheme.colorScheme.background,
            snackbarHost = { SnackbarHost(hostState = snackbarHostState) },
            topBar = {
                CenterAlignedTopAppBar(
                    colors = TopAppBarDefaults.centerAlignedTopAppBarColors(
                        containerColor = MaterialTheme.colorScheme.surface,
                        titleContentColor = MaterialTheme.colorScheme.onSurface
                    ),
                    navigationIcon = {
                        Surface(
                            shape = RoundedCornerShape(10.dp),
                            color = MaterialTheme.colorScheme.primaryContainer,
                            modifier = Modifier.padding(start = 14.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Filled.Router,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier
                                    .padding(7.dp)
                                    .size(20.dp)
                            )
                        }
                    },
                    title = {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Text(
                                text = stringResource(R.string.app_name),
                                style = MaterialTheme.typography.titleLarge
                            )
                            Surface(
                                shape = RoundedCornerShape(6.dp),
                                color = when (val st = uiState.status) {
                                    is GatewayStatus.Running -> if (st.forcedLocal) {
                                        MaterialTheme.colorScheme.primaryContainer
                                    } else {
                                        MaterialTheme.colorScheme.tertiaryContainer
                                    }
                                    is GatewayStatus.StandbyMasterOnline -> MaterialTheme.colorScheme.primaryContainer
                                    else -> MaterialTheme.colorScheme.surfaceContainerHigh
                                },
                                border = BorderStroke(
                                    1.dp,
                                    when (val st = uiState.status) {
                                        is GatewayStatus.Running -> if (st.forcedLocal) {
                                            MaterialTheme.colorScheme.primary.copy(alpha = 0.45f)
                                        } else {
                                            MaterialTheme.colorScheme.tertiary.copy(alpha = 0.45f)
                                        }
                                        is GatewayStatus.StandbyMasterOnline -> MaterialTheme.colorScheme.primary.copy(alpha = 0.45f)
                                        else -> MaterialTheme.colorScheme.outlineVariant
                                    }
                                )
                            ) {
                                Text(
                                    text = when (uiState.status) {
                                        is GatewayStatus.StandbyMasterOnline -> "STANDBY"
                                        is GatewayStatus.PassiveSleep -> "OFF"
                                        else -> ":${uiState.activePort}"
                                    },
                                    fontFamily = JetBrainsMonoFamily,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = when (val st = uiState.status) {
                                        is GatewayStatus.Running -> if (st.forcedLocal) {
                                            MaterialTheme.colorScheme.primary
                                        } else {
                                            MaterialTheme.colorScheme.tertiary
                                        }
                                        is GatewayStatus.StandbyMasterOnline -> MaterialTheme.colorScheme.primary
                                        else -> MaterialTheme.colorScheme.onSurfaceVariant
                                    },
                                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                                )
                            }
                        }
                    },
                    actions = {
                        IconButton(
                            onClick = { viewModel.toggleDarkMode() },
                            modifier = Modifier.testTag("toggle_theme_button")
                        ) {
                            Icon(
                                imageVector = if (uiState.darkMode) Icons.Filled.LightMode else Icons.Filled.DarkMode,
                                contentDescription = if (uiState.darkMode) "Светлая тема" else "Тёмная тема"
                            )
                        }
                    }
                )
            },
            bottomBar = {
                if (!useNavigationRail) {
                    NavigationBar(
                        containerColor = MaterialTheme.colorScheme.surface
                    ) {
                        GatewayTab.entries.forEach { tab ->
                            val selected = currentTab == tab
                            NavigationBarItem(
                                selected = selected,
                                onClick = { currentTab = tab },
                                icon = {
                                    TabIconWithBadge(
                                        tab = tab,
                                        selected = selected,
                                        pendingCount = if (tab == GatewayTab.Clients) pendingCount else 0
                                    )
                                },
                                label = { Text(text = stringResource(tab.labelRes)) },
                                modifier = Modifier.testTag("nav_${tab.route}")
                            )
                        }
                    }
                }
            }
        ) { innerPadding ->
            Row(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
            ) {
                if (useNavigationRail) {
                    NavigationRail(
                        containerColor = MaterialTheme.colorScheme.surface
                    ) {
                        GatewayTab.entries.forEach { tab ->
                            val selected = currentTab == tab
                            NavigationRailItem(
                                selected = selected,
                                onClick = { currentTab = tab },
                                icon = {
                                    TabIconWithBadge(
                                        tab = tab,
                                        selected = selected,
                                        pendingCount = if (tab == GatewayTab.Clients) pendingCount else 0
                                    )
                                },
                                label = { Text(text = stringResource(tab.labelRes)) },
                                modifier = Modifier.testTag("rail_${tab.route}")
                            )
                        }
                    }
                }

                when (currentTab) {
                    GatewayTab.Dashboard -> DashboardScreen(
                        uiState = uiState,
                        showNotificationPermissionBanner = Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                            !hasNotificationPermission,
                        onRequestNotificationPermission = {
                            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                                notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                            }
                        },
                        onStartGateway = {
                            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && !hasNotificationPermission) {
                                notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                            }
                            viewModel.startGateway()
                        },
                        onStopGateway = { viewModel.stopGateway() },
                        onRestartGateway = { viewModel.restartGateway() },
                        onForceLocalReserve = {
                            viewModel.forceLocalReserve()
                            showMessage("Режим: Всегда запущен (ALWAYS_LOCAL)")
                        },
                        onRecheckMaster = { viewModel.recheckMasterPc() },
                        onSelectGatewayMode = { mode ->
                            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                                !hasNotificationPermission &&
                                mode != GatewayMode.STANDBY_ONLY
                            ) {
                                notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                            }
                            viewModel.setGatewayMode(mode)
                            val modeName = when (mode) {
                                GatewayMode.AUTO -> "Авто (Failover)"
                                GatewayMode.ALWAYS_LOCAL -> "Всегда запущен (Локальный)"
                                GatewayMode.STANDBY_ONLY -> "Выключен (Пассивный сон)"
                            }
                            showMessage("Режим применён: $modeName")
                        },
                        onOpenQrDialog = { req -> activeQrRequest = req },
                        onCopyUrl = { url -> copyToClipboard("Gateway URL", url) },
                        onTestEndpoint = { path -> viewModel.testLocalEndpoint(path) },
                        onClearLogs = { viewModel.clearLogs() },
                        modifier = Modifier.weight(1f)
                    )

                    GatewayTab.Clients -> ClientsScreen(
                        trustedClients = uiState.config.approvedClients,
                        pendingAttempts = uiState.pendingPairingAttempts,
                        onOpenQrGenerator = { req -> activeQrRequest = req },
                        onApprovePending = { attempt ->
                            viewModel.approveClient(
                                deviceName = attempt.deviceName,
                                ipAddress = attempt.ipAddress,
                                token = attempt.tempToken,
                                pendingAttemptId = attempt.id
                            )
                            showMessage("Доступ одобрен: ${attempt.deviceName}")
                        },
                        onRejectPending = { attemptId ->
                            viewModel.dismissPendingAttempt(attemptId)
                            showMessage("Запрос отклонён")
                        },
                        onRevokeClient = { deviceId ->
                            viewModel.revokeClient(deviceId)
                            showMessage("Доступ клиента отозван")
                        },
                        onCopyToken = { token -> copyToClipboard("Bearer Token", token) },
                        modifier = Modifier.weight(1f)
                    )

                    GatewayTab.Providers -> ProvidersScreen(
                        providers = uiState.config.providers,
                        onUpsertProvider = { provider ->
                            viewModel.upsertProvider(provider)
                            showMessage("Провайдер «${provider.name}» сохранён")
                        },
                        onDeleteProvider = { id ->
                            viewModel.deleteProvider(id)
                            showMessage("Провайдер удалён")
                        },
                        onToggleEnabled = { id, enabled ->
                            viewModel.toggleProviderEnabled(id, enabled)
                        },
                        onMoveProvider = { id, delta ->
                            viewModel.moveProvider(id, delta)
                        },
                        modifier = Modifier.weight(1f)
                    )

                    GatewayTab.Settings -> SettingsScreen(
                        uiState = uiState,
                        onSelectGatewayMode = { mode ->
                            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                                !hasNotificationPermission &&
                                mode != GatewayMode.STANDBY_ONLY
                            ) {
                                notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                            }
                            viewModel.setGatewayMode(mode)
                            val modeName = when (mode) {
                                GatewayMode.AUTO -> "Авто (Failover)"
                                GatewayMode.ALWAYS_LOCAL -> "Всегда запущен (Локальный)"
                                GatewayMode.STANDBY_ONLY -> "Выключен (Пассивный сон)"
                            }
                            showMessage("Режим применён: $modeName")
                        },
                        onSavePort = { port ->
                            val wasRunning = uiState.status is GatewayStatus.Running
                            viewModel.savePort(port, restartIfRunning = true)
                            showMessage(
                                if (wasRunning) {
                                    "Порт $port сохранён, шлюз перезапускается…"
                                } else {
                                    "Порт $port сохранён"
                                }
                            )
                        },
                        onSaveMasterHealthUrl = { url ->
                            viewModel.saveMasterHealthUrl(url)
                            showMessage("Адрес главного ПК сохранён")
                        },
                        onUpdateServiceFlags = { autoBoot, wifi, wake ->
                            viewModel.updateServiceFlags(
                                autoStartOnBoot = autoBoot,
                                keepWifiLock = wifi,
                                keepWakeLock = wake
                            )
                        },
                        onCopyCurl = { curl -> copyToClipboard("Gateway cURL", curl) },
                        modifier = Modifier.weight(1f)
                    )
                }
            }
        }
    }

    activeQrRequest?.let { qrRequest ->
        QrPairingDialog(
            request = qrRequest,
            gatewayEndpointUrl = uiState.openAiBaseUrl,
            onDismiss = { activeQrRequest = null },
            onCopyText = { label, value -> copyToClipboard(label, value) },
            onConfirmApprove = { deviceName, ipAddress, token, pendingId ->
                viewModel.approveClient(
                    deviceName = deviceName,
                    ipAddress = ipAddress,
                    token = token,
                    pendingAttemptId = pendingId
                )
                activeQrRequest = null
                showMessage("Клиент «$deviceName» добавлен в доверенные")
            }
        )
    }
}

@Composable
private fun TabIconWithBadge(
    tab: GatewayTab,
    selected: Boolean,
    pendingCount: Int
) {
    val icon = if (selected) tab.selectedIcon else tab.unselectedIcon
    if (pendingCount > 0) {
        BadgedBox(
            badge = {
                Badge {
                    Text(text = pendingCount.coerceAtMost(99).toString())
                }
            }
        ) {
            Icon(
                imageVector = icon,
                contentDescription = stringResource(tab.labelRes)
            )
        }
    } else {
        Icon(
            imageVector = icon,
            contentDescription = stringResource(tab.labelRes)
        )
    }
}

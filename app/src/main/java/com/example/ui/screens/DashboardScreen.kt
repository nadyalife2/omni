package com.example.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.BatteryChargingFull
import androidx.compose.material.icons.filled.BatteryStd
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.DeleteSweep
import androidx.compose.material.icons.filled.DesktopWindows
import androidx.compose.material.icons.filled.Memory
import androidx.compose.material.icons.filled.NotificationsActive
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.QrCode2
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Router
import androidx.compose.material.icons.filled.Security
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.filled.SwapHoriz
import androidx.compose.material.icons.filled.Terminal
import androidx.compose.material.icons.filled.WarningAmber
import androidx.compose.material.icons.filled.Wifi
import androidx.compose.material.icons.outlined.Bolt
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.R
import com.example.gateway.GatewayMode
import com.example.gateway.GatewayRequestLog
import com.example.gateway.GatewayService
import com.example.gateway.GatewayStatus
import com.example.gateway.PendingPairingAttempt
import com.example.ui.EndpointTestResult
import com.example.ui.GatewayUiState
import com.example.ui.components.GatewayModeSelectorCard
import com.example.ui.theme.JetBrainsMonoFamily
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun DashboardScreen(
    uiState: GatewayUiState,
    showNotificationPermissionBanner: Boolean,
    onRequestNotificationPermission: () -> Unit,
    onStartGateway: () -> Unit,
    onStopGateway: () -> Unit,
    onRestartGateway: () -> Unit,
    onForceLocalReserve: () -> Unit,
    onRecheckMaster: () -> Unit,
    onSelectGatewayMode: (GatewayMode) -> Unit,
    onOpenQrDialog: (QrDialogRequest) -> Unit,
    onCopyUrl: (String) -> Unit,
    onTestEndpoint: (String) -> Unit,
    onClearLogs: () -> Unit,
    modifier: Modifier = Modifier
) {
    Box(
        modifier = modifier.fillMaxSize(),
        contentAlignment = Alignment.TopCenter
    ) {
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .widthIn(max = 680.dp),
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            if (uiState.pendingPairingAttempts.isNotEmpty()) {
                item(key = "zero_trust_alert") {
                    ZeroTrustPendingBanner(
                        latest = uiState.pendingPairingAttempts.first(),
                        totalPending = uiState.pendingPairingAttempts.size,
                        onOpenQr = { attempt ->
                            onOpenQrDialog(
                                QrDialogRequest(
                                    initialDeviceName = attempt.deviceName,
                                    initialIpAddress = attempt.ipAddress,
                                    token = attempt.tempToken,
                                    pendingAttemptId = attempt.id
                                )
                            )
                        }
                    )
                }
            }

            if (showNotificationPermissionBanner) {
                item(key = "notif_banner") {
                    NotificationPermissionCard(onGrant = onRequestNotificationPermission)
                }
            }

            item(key = "hero_status") {
                HeroGatewayCard(
                    uiState = uiState,
                    onStart = onStartGateway,
                    onStop = onStopGateway,
                    onRestart = onRestartGateway,
                    onForceLocalReserve = onForceLocalReserve,
                    onRecheckMaster = onRecheckMaster,
                    onOpenQr = { onOpenQrDialog(QrDialogRequest()) },
                    onCopyUrl = { onCopyUrl(uiState.openAiBaseUrl) }
                )
            }

            item(key = "gateway_mode_selector") {
                GatewayModeSelectorCard(
                    selectedMode = uiState.config.gatewayMode,
                    onSelectMode = onSelectGatewayMode
                )
            }

            if (uiState.hasPendingConfigChanges) {
                item(key = "pending_config") {
                    PendingConfigBanner(onRestart = onRestartGateway)
                }
            }

            item(key = "telemetry_grid") {
                TelemetryStrip(uiState = uiState)
            }

            item(key = "endpoints_card") {
                EndpointsTesterCard(
                    isRunning = uiState.status is GatewayStatus.Running,
                    testResults = uiState.testResults,
                    onTestEndpoint = onTestEndpoint
                )
            }

            item(key = "logs_header") {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Terminal,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.secondary,
                            modifier = Modifier.size(18.dp)
                        )
                        Text(
                            text = stringResource(R.string.logs_title),
                            style = MaterialTheme.typography.titleLarge,
                            color = MaterialTheme.colorScheme.onBackground
                        )
                    }
                    if (uiState.logs.isNotEmpty()) {
                        TextButton(
                            onClick = onClearLogs,
                            modifier = Modifier.testTag("clear_logs_button")
                        ) {
                            Icon(
                                imageVector = Icons.Filled.DeleteSweep,
                                contentDescription = stringResource(R.string.logs_clear),
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(Modifier.width(4.dp))
                            Text(text = stringResource(R.string.logs_clear))
                        }
                    }
                }
            }

            if (uiState.logs.isEmpty()) {
                item(key = "logs_empty") {
                    EmptyLogsCard()
                }
            } else {
                items(items = uiState.logs.take(30), key = { it.id }) { entry ->
                    RequestLogItem(entry = entry)
                }
            }

            item(key = "bottom_spacer") {
                Spacer(Modifier.height(12.dp))
            }
        }
    }
}

@Composable
private fun ZeroTrustPendingBanner(
    latest: PendingPairingAttempt,
    totalPending: Int,
    onOpenQr: (PendingPairingAttempt) -> Unit
) {
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("zero_trust_pending_banner"),
        shape = MaterialTheme.shapes.medium,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.tertiaryContainer),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.tertiary.copy(alpha = 0.6f))
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Icon(
                imageVector = Icons.Filled.WarningAmber,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.tertiary,
                modifier = Modifier.size(24.dp)
            )
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = if (totalPending > 1) {
                        "Новые запросы доступа ($totalPending)"
                    } else {
                        "Неавторизованный клиент (401)"
                    },
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.onTertiaryContainer
                )
                Text(
                    text = "${latest.deviceName} • ${latest.ipAddress}",
                    fontFamily = JetBrainsMonoFamily,
                    fontSize = 11.sp,
                    color = MaterialTheme.colorScheme.onTertiaryContainer.copy(alpha = 0.85f)
                )
            }
            Button(
                onClick = { onOpenQr(latest) },
                modifier = Modifier.testTag("banner_open_qr_button")
            ) {
                Icon(
                    imageVector = Icons.Filled.QrCode2,
                    contentDescription = null,
                    modifier = Modifier.size(16.dp)
                )
                Spacer(Modifier.width(6.dp))
                Text("QR")
            }
        }
    }
}

@Composable
private fun HeroGatewayCard(
    uiState: GatewayUiState,
    onStart: () -> Unit,
    onStop: () -> Unit,
    onRestart: () -> Unit,
    onForceLocalReserve: () -> Unit,
    onRecheckMaster: () -> Unit,
    onOpenQr: () -> Unit,
    onCopyUrl: () -> Unit
) {
    val runningStatus = uiState.status as? GatewayStatus.Running
    val isRunning = runningStatus != null
    val isAlwaysLocal = runningStatus?.forcedLocal == true
    val isStandby = uiState.status is GatewayStatus.StandbyMasterOnline
    val isPassiveSleep = uiState.status is GatewayStatus.PassiveSleep
    val isBusy = uiState.status is GatewayStatus.Starting || uiState.status is GatewayStatus.CheckingMaster
    val isError = uiState.status is GatewayStatus.Error

    val glowColor = when {
        isStandby || isAlwaysLocal -> MaterialTheme.colorScheme.primary
        isRunning -> MaterialTheme.colorScheme.tertiary
        isError -> MaterialTheme.colorScheme.error
        isBusy -> MaterialTheme.colorScheme.secondary
        isPassiveSleep -> MaterialTheme.colorScheme.onSurfaceVariant
        else -> MaterialTheme.colorScheme.secondary
    }

    val pulseTransition = rememberInfiniteTransition(label = "status_pulse")
    val pulseAlpha by pulseTransition.animateFloat(
        initialValue = 0.35f,
        targetValue = 1.0f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 1000),
            repeatMode = RepeatMode.Reverse
        ),
        label = "pulse_alpha"
    )

    Card(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("hero_gateway_card"),
        shape = MaterialTheme.shapes.large,
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainer
        ),
        border = BorderStroke(
            width = 1.dp,
            color = when {
                isRunning -> MaterialTheme.colorScheme.tertiary.copy(alpha = 0.55f)
                isStandby -> MaterialTheme.colorScheme.primary.copy(alpha = 0.50f)
                isError -> MaterialTheme.colorScheme.error.copy(alpha = 0.45f)
                else -> MaterialTheme.colorScheme.outlineVariant
            }
        )
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .drawBehind {
                    drawRect(
                        brush = Brush.radialGradient(
                            colors = listOf(
                                glowColor.copy(alpha = if (isRunning || isStandby) 0.20f else 0.10f),
                                Color.Transparent
                            ),
                            center = Offset(size.width * 0.85f, size.height * 0.15f),
                            radius = size.maxDimension * 0.85f
                        )
                    )
                }
                .padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            // Status Pill + Trusted Clients Count
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Surface(
                    shape = RoundedCornerShape(50),
                    color = glowColor.copy(alpha = 0.14f),
                    border = BorderStroke(1.dp, glowColor.copy(alpha = 0.35f))
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(8.dp)
                                .clip(CircleShape)
                                .background(
                                    glowColor.copy(
                                        alpha = if (isRunning || isStandby || isBusy) pulseAlpha else 0.9f
                                    )
                                )
                        )
                        Text(
                            text = when (val st = uiState.status) {
                                is GatewayStatus.Running -> if (st.forcedLocal) {
                                    stringResource(R.string.status_always_local)
                                } else {
                                    stringResource(R.string.status_running)
                                }
                                is GatewayStatus.StandbyMasterOnline -> stringResource(R.string.status_master_online)
                                is GatewayStatus.PassiveSleep -> stringResource(R.string.status_passive_sleep)
                                is GatewayStatus.CheckingMaster -> stringResource(R.string.status_checking_master)
                                is GatewayStatus.Starting -> stringResource(R.string.status_starting)
                                is GatewayStatus.Stopped -> stringResource(R.string.status_stopped)
                                is GatewayStatus.Error -> stringResource(R.string.status_error)
                            },
                            style = MaterialTheme.typography.labelMedium,
                            color = glowColor
                        )
                    }
                }

                Text(
                    text = "Клиентов: ${uiState.config.approvedClients.size}",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            // Standby Master PC Online Details OR Local Reserve Endpoint Display
            if (uiState.status is GatewayStatus.StandbyMasterOnline) {
                Surface(
                    shape = MaterialTheme.shapes.small,
                    color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.65f),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.35f))
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Filled.DesktopWindows,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(18.dp)
                            )
                            Text(
                                text = GatewayService.NOTIF_MASTER_ONLINE,
                                style = MaterialTheme.typography.titleSmall,
                                color = MaterialTheme.colorScheme.onPrimaryContainer
                            )
                        }
                        Text(
                            text = "Мониторинг: ${uiState.status.masterHealthUrl}",
                            fontFamily = JetBrainsMonoFamily,
                            fontSize = 11.sp,
                            color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.85f)
                        )
                        Text(
                            text = "Локальный Ktor не запущен. При отключении ПК резерв на порту :${uiState.config.port} включится автоматически.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.8f)
                        )
                    }
                }
            } else {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(
                        text = when {
                            isAlwaysLocal -> GatewayService.NOTIF_ALWAYS_LOCAL
                            isRunning -> GatewayService.NOTIF_RESERVE_ACTIVE
                            isPassiveSleep -> GatewayService.NOTIF_STANDBY_ONLY
                            else -> "OPENAI RESERVE BASE URL"
                        },
                        style = MaterialTheme.typography.labelSmall,
                        color = when {
                            isAlwaysLocal -> MaterialTheme.colorScheme.primary
                            isRunning -> MaterialTheme.colorScheme.tertiary
                            else -> MaterialTheme.colorScheme.onSurfaceVariant
                        }
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            text = uiState.openAiBaseUrl,
                            fontFamily = JetBrainsMonoFamily,
                            fontWeight = FontWeight.SemiBold,
                            fontSize = 18.sp,
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f)
                        )
                        IconButton(
                            onClick = onCopyUrl,
                            modifier = Modifier.testTag("copy_base_url_button")
                        ) {
                            Icon(
                                imageVector = Icons.Filled.ContentCopy,
                                contentDescription = stringResource(R.string.action_copy_url),
                                tint = MaterialTheme.colorScheme.secondary
                            )
                        }
                    }
                }
            }

            if (uiState.status is GatewayStatus.Error) {
                Surface(
                    shape = MaterialTheme.shapes.small,
                    color = MaterialTheme.colorScheme.errorContainer
                ) {
                    Text(
                        text = uiState.status.message,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onErrorContainer,
                        modifier = Modifier.padding(12.dp)
                    )
                }
            }

            // Primary Controls Row
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                if (isRunning || isStandby) {
                    Button(
                        onClick = onStop,
                        modifier = Modifier
                            .weight(1f)
                            .height(50.dp)
                            .testTag("stop_gateway_button"),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = MaterialTheme.colorScheme.error,
                            contentColor = MaterialTheme.colorScheme.onError
                        ),
                        shape = MaterialTheme.shapes.medium
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Stop,
                            contentDescription = null,
                            modifier = Modifier.size(20.dp)
                        )
                        Spacer(Modifier.width(8.dp))
                        Text(
                            text = stringResource(R.string.action_stop),
                            style = MaterialTheme.typography.labelLarge
                        )
                    }

                    FilledTonalButton(
                        onClick = onOpenQr,
                        modifier = Modifier
                            .height(50.dp)
                            .testTag("hero_qr_button"),
                        shape = MaterialTheme.shapes.medium
                    ) {
                        Icon(
                            imageVector = Icons.Filled.QrCode2,
                            contentDescription = stringResource(R.string.clients_generate_qr),
                            modifier = Modifier.size(20.dp)
                        )
                    }

                    FilledTonalButton(
                        onClick = if (isStandby) onRecheckMaster else onRestart,
                        modifier = Modifier
                            .height(50.dp)
                            .testTag("restart_gateway_button"),
                        shape = MaterialTheme.shapes.medium
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Refresh,
                            contentDescription = stringResource(R.string.action_restart),
                            modifier = Modifier.size(20.dp)
                        )
                    }
                } else {
                    Button(
                        onClick = onStart,
                        enabled = !isBusy,
                        modifier = Modifier
                            .weight(1f)
                            .height(50.dp)
                            .testTag("start_gateway_button"),
                        shape = MaterialTheme.shapes.medium
                    ) {
                        if (isBusy) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(18.dp),
                                strokeWidth = 2.dp,
                                color = MaterialTheme.colorScheme.onPrimary
                            )
                        } else {
                            Icon(
                                imageVector = Icons.Filled.PlayArrow,
                                contentDescription = null,
                                modifier = Modifier.size(20.dp)
                            )
                        }
                        Spacer(Modifier.width(8.dp))
                        Text(
                            text = stringResource(R.string.action_start),
                            style = MaterialTheme.typography.labelLarge
                        )
                    }

                    FilledTonalButton(
                        onClick = onOpenQr,
                        modifier = Modifier
                            .height(50.dp)
                            .testTag("hero_qr_button"),
                        shape = MaterialTheme.shapes.medium
                    ) {
                        Icon(
                            imageVector = Icons.Filled.QrCode2,
                            contentDescription = stringResource(R.string.clients_generate_qr),
                            modifier = Modifier.size(20.dp)
                        )
                    }
                }
            }

            // Secondary action when in Standby: allow forcing local reserve server for testing
            if (isStandby) {
                OutlinedButton(
                    onClick = onForceLocalReserve,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(48.dp)
                        .testTag("force_local_reserve_button"),
                    shape = MaterialTheme.shapes.medium
                ) {
                    Text(stringResource(R.string.action_force_local))
                }
            }
        }
    }
}

@Composable
private fun PendingConfigBanner(onRestart: () -> Unit) {
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("pending_config_banner"),
        shape = MaterialTheme.shapes.medium,
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.tertiaryContainer
        ),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.tertiary.copy(alpha = 0.45f))
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text(
                text = stringResource(R.string.config_changed_banner),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onTertiaryContainer,
                modifier = Modifier.weight(1f)
            )
            FilledTonalButton(
                onClick = onRestart,
                modifier = Modifier.testTag("apply_restart_button")
            ) {
                Text(text = stringResource(R.string.action_restart))
            }
        }
    }
}

@Composable
private fun NotificationPermissionCard(onGrant: () -> Unit) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.medium,
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.secondaryContainer
        )
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Icon(
                imageVector = Icons.Filled.NotificationsActive,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.secondary
            )
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = stringResource(R.string.notif_permission_title),
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.onSecondaryContainer
                )
                Text(
                    text = stringResource(R.string.notif_permission_body),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSecondaryContainer.copy(alpha = 0.85f)
                )
            }
            TextButton(
                onClick = onGrant,
                modifier = Modifier.testTag("grant_notification_button")
            ) {
                Text(text = stringResource(R.string.notif_permission_grant))
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun TelemetryStrip(uiState: GatewayUiState) {
    FlowRow(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        TelemetryChip(
            icon = Icons.Filled.Security,
            label = "Zero Trust: ${uiState.config.approvedClients.size}",
            active = uiState.config.approvedClients.isNotEmpty()
        )
        TelemetryChip(
            icon = Icons.Filled.Wifi,
            label = if (uiState.wifiLockHeld) "WifiLock ON" else "WifiLock OFF",
            active = uiState.wifiLockHeld
        )
        TelemetryChip(
            icon = Icons.Filled.Memory,
            label = if (uiState.wakeLockHeld) "WakeLock ON" else "WakeLock OFF",
            active = uiState.wakeLockHeld
        )
        val batteryLabel = if (uiState.battery.percent >= 0) {
            "${uiState.battery.percent}%" + if (uiState.battery.isCharging) " • Зарядка" else ""
        } else {
            "Батарея N/A"
        }
        TelemetryChip(
            icon = if (uiState.battery.isCharging) Icons.Filled.BatteryChargingFull else Icons.Filled.BatteryStd,
            label = batteryLabel,
            active = uiState.battery.isCharging || uiState.battery.percent >= 30
        )
        TelemetryChip(
            icon = Icons.Filled.SwapHoriz,
            label = "Запросов: ${uiState.totalRequests}",
            active = uiState.totalRequests > 0
        )
        if (uiState.unauthorizedCount > 0) {
            TelemetryChip(
                icon = Icons.Filled.WarningAmber,
                label = "401 Блок: ${uiState.unauthorizedCount}",
                active = true,
                accentColor = MaterialTheme.colorScheme.error
            )
        }
        if (uiState.failoverCount > 0) {
            TelemetryChip(
                icon = Icons.Outlined.Bolt,
                label = "Фоллбэков: ${uiState.failoverCount}",
                active = true,
                accentColor = MaterialTheme.colorScheme.tertiary
            )
        }
    }
}

@Composable
private fun TelemetryChip(
    icon: ImageVector,
    label: String,
    active: Boolean,
    accentColor: Color = MaterialTheme.colorScheme.primary
) {
    Surface(
        shape = RoundedCornerShape(10.dp),
        color = if (active) accentColor.copy(alpha = 0.13f) else MaterialTheme.colorScheme.surfaceContainer,
        border = BorderStroke(
            1.dp,
            if (active) accentColor.copy(alpha = 0.35f) else MaterialTheme.colorScheme.outlineVariant
        )
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                modifier = Modifier.size(15.dp),
                tint = if (active) accentColor else MaterialTheme.colorScheme.onSurfaceVariant
            )
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                color = if (active) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
private fun EndpointsTesterCard(
    isRunning: Boolean,
    testResults: Map<String, EndpointTestResult>,
    onTestEndpoint: (String) -> Unit
) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.medium,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Icon(
                    imageVector = Icons.Filled.Router,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(18.dp)
                )
                Text(
                    text = stringResource(R.string.endpoints_title),
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurface
                )
            }

            EndpointRow(
                method = "GET",
                path = "/health",
                description = "Статус резервного узла (galaxy-a02-reserve)",
                canTest = true,
                isRunning = isRunning,
                result = testResults["/health"],
                onTest = { onTestEndpoint("/health") }
            )
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            EndpointRow(
                method = "GET",
                path = "/battery",
                description = "Заряд и статус питания (Home Assistant)",
                canTest = true,
                isRunning = isRunning,
                result = testResults["/battery"],
                onTest = { onTestEndpoint("/battery") }
            )
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            EndpointRow(
                method = "GET",
                path = "/v1/models",
                description = "Список моделей всех активных провайдеров",
                canTest = true,
                isRunning = isRunning,
                result = testResults["/v1/models"],
                onTest = { onTestEndpoint("/v1/models") }
            )
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            EndpointRow(
                method = "POST",
                path = "/v1/chat/completions",
                description = "Zero Trust Bearer + SSE-стриминг и failover",
                canTest = false,
                isRunning = isRunning,
                result = null,
                onTest = {}
            )
        }
    }
}

@Composable
private fun EndpointRow(
    method: String,
    path: String,
    description: String,
    canTest: Boolean,
    isRunning: Boolean,
    result: EndpointTestResult?,
    onTest: () -> Unit
) {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Surface(
                shape = RoundedCornerShape(6.dp),
                color = if (method == "POST") {
                    MaterialTheme.colorScheme.secondaryContainer
                } else {
                    MaterialTheme.colorScheme.primaryContainer
                }
            ) {
                Text(
                    text = method,
                    style = MaterialTheme.typography.labelSmall,
                    color = if (method == "POST") {
                        MaterialTheme.colorScheme.onSecondaryContainer
                    } else {
                        MaterialTheme.colorScheme.onPrimaryContainer
                    },
                    modifier = Modifier.padding(horizontal = 7.dp, vertical = 3.dp)
                )
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = path,
                    fontFamily = JetBrainsMonoFamily,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Text(
                    text = description,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            if (canTest) {
                OutlinedButton(
                    onClick = onTest,
                    enabled = isRunning && result?.isLoading != true,
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                    modifier = Modifier.testTag("test_endpoint_${path.trimStart('/').replace('/', '_')}")
                ) {
                    if (result?.isLoading == true) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(14.dp),
                            strokeWidth = 2.dp
                        )
                    } else {
                        Text(
                            text = stringResource(R.string.endpoint_test),
                            style = MaterialTheme.typography.labelMedium
                        )
                    }
                }
            }
        }

        AnimatedVisibility(visible = result != null && !result.isLoading) {
            result?.let { res ->
                Surface(
                    shape = RoundedCornerShape(8.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerLowest,
                    border = BorderStroke(
                        1.dp,
                        if (res.error != null) {
                            MaterialTheme.colorScheme.error.copy(alpha = 0.4f)
                        } else {
                            MaterialTheme.colorScheme.primary.copy(alpha = 0.3f)
                        }
                    )
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(10.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Icon(
                                imageVector = if (res.error == null) Icons.Outlined.CheckCircle else Icons.Outlined.ErrorOutline,
                                contentDescription = null,
                                modifier = Modifier.size(14.dp),
                                tint = if (res.error == null) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error
                            )
                            Text(
                                text = if (res.error == null) {
                                    "HTTP ${res.statusCode} • ${res.durationMs} мс"
                                } else {
                                    res.error
                                },
                                style = MaterialTheme.typography.labelSmall,
                                color = if (res.error == null) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error
                            )
                        }
                        if (!res.body.isNullOrBlank()) {
                            Text(
                                text = res.body,
                                fontFamily = JetBrainsMonoFamily,
                                fontSize = 11.sp,
                                lineHeight = 15.sp,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 4,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun EmptyLogsCard() {
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.medium,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Icon(
                imageVector = Icons.Filled.Terminal,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f),
                modifier = Modifier.size(32.dp)
            )
            Text(
                text = stringResource(R.string.logs_empty),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
private fun RequestLogItem(entry: GatewayRequestLog) {
    val timeFormatter = SimpleDateFormat("HH:mm:ss", Locale.getDefault())
    val statusColor = when {
        entry.statusCode in 200..299 -> MaterialTheme.colorScheme.primary
        entry.statusCode == 401 -> MaterialTheme.colorScheme.tertiary
        entry.statusCode in 400..499 -> MaterialTheme.colorScheme.tertiary
        else -> MaterialTheme.colorScheme.error
    }

    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.small,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        text = "${entry.method} ${entry.path}",
                        fontFamily = JetBrainsMonoFamily,
                        fontWeight = FontWeight.SemiBold,
                        fontSize = 12.sp,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    if (entry.isStream) {
                        Surface(
                            shape = RoundedCornerShape(4.dp),
                            color = MaterialTheme.colorScheme.secondaryContainer
                        ) {
                            Text(
                                text = "SSE",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSecondaryContainer,
                                modifier = Modifier.padding(horizontal = 5.dp, vertical = 1.dp)
                            )
                        }
                    }
                }
                Text(
                    text = "${entry.statusCode} • ${entry.durationMs}ms",
                    fontFamily = JetBrainsMonoFamily,
                    fontWeight = FontWeight.SemiBold,
                    fontSize = 12.sp,
                    color = statusColor
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                val metaText = buildString {
                    if (!entry.clientLabel.isNullOrBlank()) append(entry.clientLabel)
                    if (!entry.model.isNullOrBlank()) {
                        if (isNotEmpty()) append(" • ")
                        append("model: ${entry.model}")
                    }
                    if (!entry.providerName.isNullOrBlank()) {
                        if (isNotEmpty()) append(" → ")
                        append(entry.providerName)
                    }
                    if (entry.failoverAttempts > 0) {
                        if (isNotEmpty()) append(" • ")
                        append("failover ×${entry.failoverAttempts}")
                    }
                }
                Text(
                    text = metaText.ifBlank { "Локальный эндпоинт" },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                Spacer(Modifier.width(8.dp))
                Text(
                    text = timeFormatter.format(Date(entry.timestampMs)),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            if (!entry.errorMessage.isNullOrBlank()) {
                Text(
                    text = entry.errorMessage,
                    fontFamily = JetBrainsMonoFamily,
                    fontSize = 11.sp,
                    color = if (entry.statusCode == 401) {
                        MaterialTheme.colorScheme.tertiary
                    } else {
                        MaterialTheme.colorScheme.error
                    },
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

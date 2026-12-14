package com.example.ui.screens

import android.content.Intent
import android.os.Build
import android.provider.Settings
import androidx.compose.foundation.BorderStroke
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.BatteryAlert
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Code
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.DesktopWindows
import androidx.compose.material.icons.filled.Lan
import androidx.compose.material.icons.filled.Memory
import androidx.compose.material.icons.filled.PowerSettingsNew
import androidx.compose.material.icons.filled.WifiLock
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.R
import com.example.gateway.GatewayConfig
import com.example.gateway.GatewayConfigRepository
import com.example.gateway.GatewayMode
import com.example.ui.GatewayUiState
import com.example.ui.components.GatewayModeSelectorCard
import com.example.ui.theme.JetBrainsMonoFamily

private val QUICK_PORTS = listOf(20129, 8080, 11434, 3000)

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SettingsScreen(
    uiState: GatewayUiState,
    onSelectGatewayMode: (GatewayMode) -> Unit,
    onSavePort: (Int) -> Unit,
    onSaveMasterHealthUrl: (String) -> Unit,
    onUpdateServiceFlags: (autoStartOnBoot: Boolean, keepWifiLock: Boolean, keepWakeLock: Boolean) -> Unit,
    onCopyCurl: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    var portInput by remember { mutableStateOf(uiState.config.port.toString()) }
    var masterUrlInput by remember { mutableStateOf(uiState.config.masterHostUrl) }

    LaunchedEffect(uiState.config.port) {
        portInput = uiState.config.port.toString()
    }
    LaunchedEffect(uiState.config.masterHostUrl) {
        masterUrlInput = uiState.config.masterHostUrl
    }

    val validatedPort = GatewayConfigRepository.validatePort(portInput)
    val isPortChanged = validatedPort != null && validatedPort != uiState.config.port

    val isMasterUrlValid = GatewayConfigRepository.isValidHttpUrl(masterUrlInput)
    val isMasterUrlChanged = isMasterUrlValid && masterUrlInput.trim() != uiState.config.masterHostUrl

    val sampleModel = uiState.config.providers
        .firstOrNull { it.enabled && it.models.isNotEmpty() }
        ?.models
        ?.firstOrNull()
        ?: "auto/best-fast"

    val sampleToken = uiState.config.approvedClients.firstOrNull()?.token ?: "YOUR_ZERO_TRUST_TOKEN"

    val curlCommand = """curl -N http://${uiState.localIp}:${uiState.config.port}/v1/chat/completions \
  -H "Content-Type: application/json" \
  -H "Authorization: Bearer $sampleToken" \
  -H "X-Device-Name: Main-PC" \
  -d '{"model":"$sampleModel","stream":true,"messages":[{"role":"user","content":"Привет!"}]}'"""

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
            item(key = "settings_header") {
                Text(
                    text = stringResource(R.string.settings_title),
                    style = MaterialTheme.typography.headlineSmall,
                    color = MaterialTheme.colorScheme.onBackground
                )
            }

            item(key = "settings_gateway_mode") {
                GatewayModeSelectorCard(
                    selectedMode = uiState.config.gatewayMode,
                    onSelectMode = onSelectGatewayMode
                )
            }

            // 1. Master PC Health Check Endpoint Card
            item(key = "master_pc_card") {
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
                                imageVector = Icons.Filled.DesktopWindows,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.secondary,
                                modifier = Modifier.size(20.dp)
                            )
                            Text(
                                text = "Главный ПК (авто-резервирование)",
                                style = MaterialTheme.typography.titleMedium,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                        }

                        OutlinedTextField(
                            value = masterUrlInput,
                            onValueChange = { masterUrlInput = it },
                            label = { Text(stringResource(R.string.settings_master_url_label)) },
                            singleLine = true,
                            isError = masterUrlInput.isNotEmpty() && !isMasterUrlValid,
                            supportingText = {
                                if (masterUrlInput.isNotEmpty() && !isMasterUrlValid) {
                                    Text(stringResource(R.string.settings_master_url_error))
                                } else {
                                    Text("Если отвечает HTTP 200 — телефон ждёт в режиме standby; иначе поднимает резерв.")
                                }
                            },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("master_health_url_input")
                        )

                        Button(
                            onClick = { onSaveMasterHealthUrl(masterUrlInput.trim()) },
                            enabled = isMasterUrlChanged,
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(48.dp)
                                .testTag("save_master_url_button"),
                            shape = MaterialTheme.shapes.medium
                        ) {
                            Icon(
                                imageVector = Icons.Filled.Check,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(Modifier.width(8.dp))
                            Text(stringResource(R.string.settings_apply_master_url))
                        }
                    }
                }
            }

            // 2. Dynamic Port Configuration Card
            item(key = "port_card") {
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
                                imageVector = Icons.Filled.Lan,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(20.dp)
                            )
                            Text(
                                text = "Сетевой порт Ktor CIO",
                                style = MaterialTheme.typography.titleMedium,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                        }

                        OutlinedTextField(
                            value = portInput,
                            onValueChange = { raw ->
                                if (raw.length <= 5 && raw.all { it.isDigit() }) {
                                    portInput = raw
                                }
                            },
                            label = { Text(stringResource(R.string.settings_port_label)) },
                            singleLine = true,
                            isError = portInput.isNotEmpty() && validatedPort == null,
                            supportingText = {
                                if (portInput.isNotEmpty() && validatedPort == null) {
                                    Text(stringResource(R.string.settings_port_error))
                                } else {
                                    Text("Адрес привязки: 0.0.0.0:${validatedPort ?: GatewayConfig.DEFAULT_PORT}")
                                }
                            },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("server_port_input")
                        )

                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            QUICK_PORTS.forEach { presetPort ->
                                FilterChip(
                                    selected = validatedPort == presetPort,
                                    onClick = { portInput = presetPort.toString() },
                                    label = {
                                        Text(
                                            text = ":$presetPort",
                                            fontFamily = JetBrainsMonoFamily
                                        )
                                    }
                                )
                            }
                        }

                        Button(
                            onClick = {
                                validatedPort?.let { onSavePort(it) }
                            },
                            enabled = isPortChanged,
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(48.dp)
                                .testTag("save_port_button"),
                            shape = MaterialTheme.shapes.medium
                        ) {
                            Icon(
                                imageVector = Icons.Filled.Check,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(Modifier.width(8.dp))
                            Text(stringResource(R.string.settings_apply_port))
                        }
                    }
                }
            }

            // 3. 24/7 Service & Locks Card
            item(key = "service_flags_card") {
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
                        Text(
                            text = stringResource(R.string.settings_service_section),
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.onSurface
                        )

                        ServiceToggleRow(
                            icon = Icons.Filled.PowerSettingsNew,
                            title = stringResource(R.string.settings_autostart_title),
                            description = stringResource(R.string.settings_autostart_desc),
                            checked = uiState.config.autoStartOnBoot,
                            testTag = "toggle_autostart_boot",
                            onCheckedChange = { checked ->
                                onUpdateServiceFlags(
                                    checked,
                                    uiState.config.keepWifiLock,
                                    uiState.config.keepWakeLock
                                )
                            }
                        )

                        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

                        ServiceToggleRow(
                            icon = Icons.Filled.WifiLock,
                            title = stringResource(R.string.settings_wifilock_title),
                            description = stringResource(R.string.settings_wifilock_desc),
                            checked = uiState.config.keepWifiLock,
                            testTag = "toggle_wifi_lock",
                            onCheckedChange = { checked ->
                                onUpdateServiceFlags(
                                    uiState.config.autoStartOnBoot,
                                    checked,
                                    uiState.config.keepWakeLock
                                )
                            }
                        )

                        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

                        ServiceToggleRow(
                            icon = Icons.Filled.Memory,
                            title = stringResource(R.string.settings_wakelock_title),
                            description = stringResource(R.string.settings_wakelock_desc),
                            checked = uiState.config.keepWakeLock,
                            testTag = "toggle_wake_lock",
                            onCheckedChange = { checked ->
                                onUpdateServiceFlags(
                                    uiState.config.autoStartOnBoot,
                                    uiState.config.keepWifiLock,
                                    checked
                                )
                            }
                        )
                    }
                }
            }

            // 4. Battery Optimization Shortcut Card
            item(key = "battery_opt_card") {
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
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Filled.BatteryAlert,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.tertiary,
                                modifier = Modifier.size(20.dp)
                            )
                            Text(
                                text = stringResource(R.string.settings_battery_opt_title),
                                style = MaterialTheme.typography.titleMedium,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                        }
                        Text(
                            text = stringResource(R.string.settings_battery_opt_desc),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        OutlinedButton(
                            onClick = {
                                val intent = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                                    Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS)
                                } else {
                                    Intent(Settings.ACTION_SETTINGS)
                                }
                                intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                                runCatching { context.startActivity(intent) }
                            },
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(48.dp)
                                .testTag("battery_optimization_button")
                        ) {
                            Text(stringResource(R.string.settings_battery_opt_action))
                        }
                    }
                }
            }

            // 5. cURL Quick Integration Card (with Zero Trust Bearer Header)
            item(key = "curl_card") {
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
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Filled.Code,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.secondary,
                                modifier = Modifier.size(20.dp)
                            )
                            Text(
                                text = stringResource(R.string.settings_curl_title),
                                style = MaterialTheme.typography.titleMedium,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                        }

                        Surface(
                            shape = RoundedCornerShape(10.dp),
                            color = MaterialTheme.colorScheme.surfaceContainerLowest,
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
                        ) {
                            Text(
                                text = curlCommand,
                                fontFamily = JetBrainsMonoFamily,
                                fontSize = 11.sp,
                                lineHeight = 16.sp,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(12.dp)
                            )
                        }

                        OutlinedButton(
                            onClick = { onCopyCurl(curlCommand) },
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(48.dp)
                                .testTag("copy_curl_button")
                        ) {
                            Icon(
                                imageVector = Icons.Filled.ContentCopy,
                                contentDescription = null,
                                modifier = Modifier.size(16.dp)
                            )
                            Spacer(Modifier.width(8.dp))
                            Text(stringResource(R.string.settings_curl_copy))
                        }
                    }
                }
            }

            item(key = "settings_bottom_spacer") {
                Spacer(Modifier.height(12.dp))
            }
        }
    }
}

@Composable
private fun ServiceToggleRow(
    icon: ImageVector,
    title: String,
    description: String,
    checked: Boolean,
    testTag: String,
    onCheckedChange: (Boolean) -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = if (checked) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.size(22.dp)
        )
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.onSurface
            )
            Text(
                text = description,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            modifier = Modifier.testTag(testTag)
        )
    }
}

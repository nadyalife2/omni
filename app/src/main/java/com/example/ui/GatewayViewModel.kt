package com.example.ui

import android.app.Application
import android.os.SystemClock
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.gateway.BatteryTelemetry
import com.example.gateway.ConnectedClient
import com.example.gateway.GatewayConfig
import com.example.gateway.GatewayConfigRepository
import com.example.gateway.GatewayMode
import com.example.gateway.GatewayRequestLog
import com.example.gateway.GatewayRuntimeState
import com.example.gateway.GatewayService
import com.example.gateway.GatewayStatus
import com.example.gateway.PendingPairingAttempt
import com.example.gateway.ProviderEndpoint
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import okhttp3.OkHttpClient
import okhttp3.Request
import java.util.UUID
import java.util.concurrent.TimeUnit

data class EndpointTestResult(
    val path: String,
    val isLoading: Boolean = false,
    val statusCode: Int? = null,
    val body: String? = null,
    val durationMs: Long? = null,
    val error: String? = null
)

data class GatewayUiState(
    val config: GatewayConfig = GatewayConfig(),
    val status: GatewayStatus = GatewayStatus.Stopped,
    val logs: List<GatewayRequestLog> = emptyList(),
    val pendingPairingAttempts: List<PendingPairingAttempt> = emptyList(),
    val totalRequests: Int = 0,
    val failoverCount: Int = 0,
    val unauthorizedCount: Int = 0,
    val wifiLockHeld: Boolean = false,
    val wakeLockHeld: Boolean = false,
    val localIp: String = "127.0.0.1",
    val battery: BatteryTelemetry = BatteryTelemetry(-1, false),
    val hasPendingConfigChanges: Boolean = false,
    val testResults: Map<String, EndpointTestResult> = emptyMap(),
    val darkMode: Boolean = true
) {
    val activePort: Int
        get() = (status as? GatewayStatus.Running)?.port ?: config.port

    val openAiBaseUrl: String
        get() = "http://$localIp:$activePort/v1"

    val isServiceActive: Boolean
        get() = status is GatewayStatus.Running ||
            status is GatewayStatus.StandbyMasterOnline ||
            status is GatewayStatus.CheckingMaster ||
            status is GatewayStatus.Starting
}

private data class LocalTelemetry(
    val localIp: String = "127.0.0.1",
    val battery: BatteryTelemetry = BatteryTelemetry(-1, false),
    val testResults: Map<String, EndpointTestResult> = emptyMap(),
    val darkMode: Boolean = true
)

private data class SecurityRuntimeSnapshot(
    val pendingAttempts: List<PendingPairingAttempt>,
    val unauthorizedCount: Int,
    val wifiHeld: Boolean,
    val wakeHeld: Boolean
)

class GatewayViewModel(application: Application) : AndroidViewModel(application) {

    private val repo = GatewayConfigRepository(application)
    private val testHttpClient = OkHttpClient.Builder()
        .connectTimeout(5, TimeUnit.SECONDS)
        .readTimeout(10, TimeUnit.SECONDS)
        .build()

    private val _config = MutableStateFlow(repo.loadConfig().also {
        GatewayRuntimeState.syncApprovedClients(it.approvedClients)
    })

    private val _localTelemetry = MutableStateFlow(
        LocalTelemetry(
            localIp = GatewayRuntimeState.getLocalIpAddress(),
            battery = GatewayRuntimeState.readBatteryTelemetry(application)
        )
    )

    private val runtimeCombined = combine(
        GatewayRuntimeState.status,
        GatewayRuntimeState.logs,
        GatewayRuntimeState.totalRequests,
        GatewayRuntimeState.failoverCount,
        GatewayRuntimeState.runningConfigFingerprint
    ) { status, logs, total, failovers, fingerprint ->
        RuntimeSnapshot(status, logs, total, failovers, fingerprint)
    }

    private val securityCombined = combine(
        GatewayRuntimeState.pendingPairingAttempts,
        GatewayRuntimeState.unauthorizedCount,
        GatewayRuntimeState.wifiLockHeld,
        GatewayRuntimeState.wakeLockHeld
    ) { pending, unauthorized, wifi, wake ->
        SecurityRuntimeSnapshot(pending, unauthorized, wifi, wake)
    }

    val uiState: StateFlow<GatewayUiState> = combine(
        _config,
        runtimeCombined,
        securityCombined,
        _localTelemetry
    ) { config, runtime, security, local ->
        val pendingChanges = runtime.status is GatewayStatus.Running &&
            runtime.fingerprint != null &&
            runtime.fingerprint != config.runtimeFingerprint()

        GatewayUiState(
            config = config,
            status = runtime.status,
            logs = runtime.logs,
            pendingPairingAttempts = security.pendingAttempts,
            totalRequests = runtime.totalRequests,
            failoverCount = runtime.failoverCount,
            unauthorizedCount = security.unauthorizedCount,
            wifiLockHeld = security.wifiHeld,
            wakeLockHeld = security.wakeHeld,
            localIp = local.localIp,
            battery = local.battery,
            hasPendingConfigChanges = pendingChanges,
            testResults = local.testResults,
            darkMode = local.darkMode
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5000),
        initialValue = GatewayUiState(
            config = _config.value,
            localIp = _localTelemetry.value.localIp,
            battery = _localTelemetry.value.battery
        )
    )

    init {
        viewModelScope.launch(Dispatchers.IO) {
            while (isActive) {
                refreshTelemetry()
                delay(10_000)
            }
        }
    }

    fun refreshTelemetry() {
        val ctx = getApplication<Application>()
        val ip = GatewayRuntimeState.getLocalIpAddress()
        val battery = GatewayRuntimeState.readBatteryTelemetry(ctx)
        _localTelemetry.update { it.copy(localIp = ip, battery = battery) }
    }

    fun toggleDarkMode() {
        _localTelemetry.update { it.copy(darkMode = !it.darkMode) }
    }

    fun startGateway() {
        refreshTelemetry()
        GatewayService.start(getApplication())
    }

    fun stopGateway() {
        GatewayService.stop(getApplication())
    }

    fun restartGateway() {
        refreshTelemetry()
        GatewayService.restart(getApplication())
    }

    fun setGatewayMode(mode: GatewayMode) {
        repo.saveGatewayMode(mode)
        _config.value = repo.loadConfig()
        refreshTelemetry()
        if (mode == GatewayMode.STANDBY_ONLY) {
            GatewayService.restart(getApplication())
        } else {
            GatewayService.restart(getApplication())
        }
    }

    fun forceLocalReserve() {
        setGatewayMode(GatewayMode.ALWAYS_LOCAL)
    }

    fun recheckMasterPc() {
        refreshTelemetry()
        GatewayService.recheckMaster(getApplication())
    }

    fun savePort(port: Int, restartIfRunning: Boolean = true) {
        repo.savePort(port)
        _config.value = repo.loadConfig()
        if (restartIfRunning && GatewayRuntimeState.status.value is GatewayStatus.Running) {
            GatewayService.restart(getApplication())
        }
    }

    fun saveMasterHealthUrl(url: String) {
        repo.saveMasterHealthUrl(url)
        _config.value = repo.loadConfig()
    }

    fun upsertProvider(provider: ProviderEndpoint) {
        val current = _config.value.providers.toMutableList()
        val existingIdx = current.indexOfFirst { it.id == provider.id }
        if (existingIdx >= 0) {
            current[existingIdx] = provider
        } else {
            current.add(provider)
        }
        repo.saveProviders(current)
        _config.value = repo.loadConfig()
    }

    fun deleteProvider(providerId: String) {
        val updated = _config.value.providers.filterNot { it.id == providerId }
        repo.saveProviders(updated)
        _config.value = repo.loadConfig()
    }

    fun toggleProviderEnabled(providerId: String, enabled: Boolean) {
        val updated = _config.value.providers.map {
            if (it.id == providerId) it.copy(enabled = enabled) else it
        }
        repo.saveProviders(updated)
        _config.value = repo.loadConfig()
    }

    fun moveProvider(providerId: String, delta: Int) {
        val list = _config.value.providers.toMutableList()
        val idx = list.indexOfFirst { it.id == providerId }
        if (idx < 0) return
        val targetIdx = (idx + delta).coerceIn(0, list.lastIndex)
        if (targetIdx == idx) return
        val item = list.removeAt(idx)
        list.add(targetIdx, item)
        repo.saveProviders(list)
        _config.value = repo.loadConfig()
    }

    // Zero Trust Client Access Control
    fun approveClient(
        deviceName: String,
        ipAddress: String,
        token: String,
        pendingAttemptId: String? = null
    ): ConnectedClient {
        val cleanName = deviceName.trim().ifBlank { "Trusted PC" }
        val cleanIp = ipAddress.trim().ifBlank { "any" }
        val cleanToken = token.trim()

        val newClient = ConnectedClient(
            deviceId = UUID.randomUUID().toString(),
            deviceName = cleanName,
            ipAddress = cleanIp,
            token = cleanToken,
            connectedAt = System.currentTimeMillis()
        )

        val updated = listOf(newClient) + _config.value.approvedClients.filterNot {
            it.token == cleanToken
        }
        repo.saveApprovedClients(updated)
        GatewayRuntimeState.syncApprovedClients(updated)
        _config.value = repo.loadConfig()

        if (pendingAttemptId != null) {
            GatewayRuntimeState.dismissPendingAttempt(pendingAttemptId)
        }
        return newClient
    }

    fun revokeClient(deviceId: String) {
        val updated = _config.value.approvedClients.filterNot { it.deviceId == deviceId }
        repo.saveApprovedClients(updated)
        GatewayRuntimeState.syncApprovedClients(updated)
        _config.value = repo.loadConfig()
    }

    fun dismissPendingAttempt(attemptId: String) {
        GatewayRuntimeState.dismissPendingAttempt(attemptId)
    }

    fun updateServiceFlags(
        autoStartOnBoot: Boolean = _config.value.autoStartOnBoot,
        keepWifiLock: Boolean = _config.value.keepWifiLock,
        keepWakeLock: Boolean = _config.value.keepWakeLock
    ) {
        repo.saveServiceFlags(
            autoStartOnBoot = autoStartOnBoot,
            keepWifiLock = keepWifiLock,
            keepWakeLock = keepWakeLock
        )
        _config.value = repo.loadConfig()
    }

    fun clearLogs() {
        GatewayRuntimeState.clearLogs()
    }

    fun testLocalEndpoint(path: String) {
        val currentStatus = GatewayRuntimeState.status.value
        val targetPort = (currentStatus as? GatewayStatus.Running)?.port
        if (targetPort == null) {
            _localTelemetry.update { state ->
                state.copy(
                    testResults = state.testResults + (
                        path to EndpointTestResult(
                            path = path,
                            error = "Локальный сервер не запущен"
                        )
                        )
                )
            }
            return
        }

        _localTelemetry.update { state ->
            state.copy(
                testResults = state.testResults + (
                    path to EndpointTestResult(path = path, isLoading = true)
                    )
            )
        }

        viewModelScope.launch(Dispatchers.IO) {
            val startMs = SystemClock.elapsedRealtime()
            try {
                val request = Request.Builder()
                    .url("http://127.0.0.1:$targetPort$path")
                    .get()
                    .build()
                testHttpClient.newCall(request).execute().use { resp ->
                    val bodyStr = resp.body?.string().orEmpty()
                    val elapsed = SystemClock.elapsedRealtime() - startMs
                    _localTelemetry.update { state ->
                        state.copy(
                            testResults = state.testResults + (
                                path to EndpointTestResult(
                                    path = path,
                                    isLoading = false,
                                    statusCode = resp.code,
                                    body = bodyStr.take(600),
                                    durationMs = elapsed
                                )
                                )
                        )
                    }
                }
            } catch (e: Exception) {
                val elapsed = SystemClock.elapsedRealtime() - startMs
                _localTelemetry.update { state ->
                    state.copy(
                        testResults = state.testResults + (
                            path to EndpointTestResult(
                                path = path,
                                isLoading = false,
                                durationMs = elapsed,
                                error = e.message ?: "Ошибка подключения"
                            )
                            )
                    )
                }
            }
        }
    }

    private data class RuntimeSnapshot(
        val status: GatewayStatus,
        val logs: List<GatewayRequestLog>,
        val totalRequests: Int,
        val failoverCount: Int,
        val fingerprint: Int?
    )
}

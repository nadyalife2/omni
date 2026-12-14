package com.example.gateway

import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.BatteryManager
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import java.net.Inet4Address
import java.net.NetworkInterface

object GatewayRuntimeState {

    private const val MAX_LOG_ENTRIES = 100

    private val _status = MutableStateFlow<GatewayStatus>(GatewayStatus.Stopped)
    val status: StateFlow<GatewayStatus> = _status.asStateFlow()

    private val _logs = MutableStateFlow<List<GatewayRequestLog>>(emptyList())
    val logs: StateFlow<List<GatewayRequestLog>> = _logs.asStateFlow()

    private val _runningConfigFingerprint = MutableStateFlow<Int?>(null)
    val runningConfigFingerprint: StateFlow<Int?> = _runningConfigFingerprint.asStateFlow()

    private val _totalRequests = MutableStateFlow(0)
    val totalRequests: StateFlow<Int> = _totalRequests.asStateFlow()

    private val _failoverCount = MutableStateFlow(0)
    val failoverCount: StateFlow<Int> = _failoverCount.asStateFlow()

    private val _wifiLockHeld = MutableStateFlow(false)
    val wifiLockHeld: StateFlow<Boolean> = _wifiLockHeld.asStateFlow()

    private val _wakeLockHeld = MutableStateFlow(false)
    val wakeLockHeld: StateFlow<Boolean> = _wakeLockHeld.asStateFlow()

    fun setStatus(newStatus: GatewayStatus, configFingerprint: Int? = null) {
        _status.value = newStatus
        if (newStatus is GatewayStatus.Running) {
            _runningConfigFingerprint.value = configFingerprint
        } else if (newStatus is GatewayStatus.Stopped || newStatus is GatewayStatus.Error) {
            _runningConfigFingerprint.value = null
        }
    }

    fun setLocksState(wifiHeld: Boolean, wakeHeld: Boolean) {
        _wifiLockHeld.value = wifiHeld
        _wakeLockHeld.value = wakeHeld
    }

    fun recordRequest(entry: GatewayRequestLog) {
        _totalRequests.update { it + 1 }
        if (entry.failoverAttempts > 0) {
            _failoverCount.update { it + entry.failoverAttempts }
        }
        _logs.update { current ->
            (listOf(entry) + current).take(MAX_LOG_ENTRIES)
        }
    }

    fun clearLogs() {
        _logs.value = emptyList()
    }

    fun getLocalIpAddress(): String {
        return try {
            val interfaces = NetworkInterface.getNetworkInterfaces()?.toList().orEmpty()
            var fallbackIp: String? = null
            for (ni in interfaces) {
                if (!ni.isUp || ni.isLoopback) continue
                val addrs = ni.inetAddresses.toList()
                for (addr in addrs) {
                    if (addr is Inet4Address && !addr.isLoopbackAddress) {
                        val host = addr.hostAddress ?: continue
                        if (ni.name.startsWith("wlan", ignoreCase = true) ||
                            ni.name.startsWith("eth", ignoreCase = true)
                        ) {
                            return host
                        }
                        if (addr.isSiteLocalAddress && fallbackIp == null) {
                            fallbackIp = host
                        }
                    }
                }
            }
            fallbackIp ?: "127.0.0.1"
        } catch (_: Exception) {
            "127.0.0.1"
        }
    }

    fun readBatteryTelemetry(context: Context): BatteryTelemetry {
        val intent = context.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        val level = intent?.getIntExtra(BatteryManager.EXTRA_LEVEL, -1) ?: -1
        val scale = intent?.getIntExtra(BatteryManager.EXTRA_SCALE, 100) ?: 100
        val status = intent?.getIntExtra(BatteryManager.EXTRA_STATUS, -1) ?: -1
        val pct = if (level >= 0 && scale > 0) (level * 100) / scale else -1
        val charging = status == BatteryManager.BATTERY_STATUS_CHARGING ||
            status == BatteryManager.BATTERY_STATUS_FULL
        return BatteryTelemetry(percent = pct, isCharging = charging)
    }
}

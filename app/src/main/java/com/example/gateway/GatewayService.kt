package com.example.gateway

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.net.wifi.WifiManager
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import com.example.MainActivity
import com.example.R
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

class GatewayService : Service() {

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val lifecycleMutex = Mutex()

    private var wakeLock: PowerManager.WakeLock? = null
    private var wifiLock: WifiManager.WifiLock? = null
    private var gatewayServer: AiGatewayServer? = null

    companion object {
        const val ACTION_START = "com.example.gateway.START_GATEWAY"
        const val ACTION_STOP = "com.example.gateway.STOP_GATEWAY"
        const val ACTION_RESTART = "com.example.gateway.RESTART_GATEWAY"

        private const val NOTIF_ID = 1001
        private const val CHANNEL_ID = "EdgeGatewayServiceChannel"

        fun start(context: Context) {
            val intent = Intent(context, GatewayService::class.java).apply {
                action = ACTION_START
            }
            ContextCompat.startForegroundService(context, intent)
        }

        fun restart(context: Context) {
            val intent = Intent(context, GatewayService::class.java).apply {
                action = ACTION_RESTART
            }
            ContextCompat.startForegroundService(context, intent)
        }

        fun stop(context: Context) {
            val intent = Intent(context, GatewayService::class.java).apply {
                action = ACTION_STOP
            }
            context.startService(intent)
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        createNotificationChannel()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP -> {
                serviceScope.launch {
                    lifecycleMutex.withLock {
                        stopGatewayInternal()
                    }
                    stopForeground(STOP_FOREGROUND_REMOVE)
                    stopSelf()
                }
                return START_NOT_STICKY
            }

            ACTION_RESTART -> {
                promoteToForeground(getString(R.string.status_starting))
                serviceScope.launch {
                    lifecycleMutex.withLock {
                        stopGatewayInternal()
                        startGatewayInternal()
                    }
                }
                return START_STICKY
            }

            else -> {
                promoteToForeground(getString(R.string.status_starting))
                serviceScope.launch {
                    lifecycleMutex.withLock {
                        startGatewayInternal()
                    }
                }
                return START_STICKY
            }
        }
    }

    private fun promoteToForeground(statusText: String) {
        val notification = createNotification(statusText)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            ServiceCompat.startForeground(
                this,
                NOTIF_ID,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC
            )
        } else {
            startForeground(NOTIF_ID, notification)
        }
    }

    private fun updateNotification(statusText: String) {
        val manager = getSystemService(NotificationManager::class.java)
        manager?.notify(NOTIF_ID, createNotification(statusText))
    }

    private fun startGatewayInternal() {
        if (gatewayServer != null) return

        GatewayRuntimeState.setStatus(GatewayStatus.Starting)

        val repo = GatewayConfigRepository(applicationContext)
        val config = repo.loadConfig()

        try {
            // 1. Acquire CPU WakeLock if enabled
            if (config.keepWakeLock) {
                val powerManager = getSystemService(Context.POWER_SERVICE) as PowerManager
                wakeLock = powerManager.newWakeLock(
                    PowerManager.PARTIAL_WAKE_LOCK,
                    "EdgeGateway::CpuWakeLock"
                ).apply {
                    setReferenceCounted(false)
                    acquire()
                }
            }

            // 2. Acquire WifiLock (WIFI_MODE_FULL_HIGH_PERF) so Wi-Fi stays active with screen off
            if (config.keepWifiLock) {
                val wifiManager =
                    applicationContext.getSystemService(Context.WIFI_SERVICE) as WifiManager
                @Suppress("DEPRECATION")
                wifiLock = wifiManager.createWifiLock(
                    WifiManager.WIFI_MODE_FULL_HIGH_PERF,
                    "EdgeGateway::WifiLock"
                ).apply {
                    setReferenceCounted(false)
                    acquire()
                }
            }

            GatewayRuntimeState.setLocksState(
                wifiHeld = wifiLock?.isHeld == true,
                wakeHeld = wakeLock?.isHeld == true
            )

            // 3. Start Ktor CIO server on configured port with configured providers
            val server = AiGatewayServer(
                context = applicationContext,
                port = config.port,
                providers = config.providers,
                onRequestLogged = { entry -> GatewayRuntimeState.recordRequest(entry) }
            )
            server.start()
            gatewayServer = server

            val activeCount = config.providers.count { it.enabled && it.normalizedBaseUrl().isNotBlank() }
            val localIp = GatewayRuntimeState.getLocalIpAddress()
            GatewayRuntimeState.setStatus(
                GatewayStatus.Running(
                    port = config.port,
                    activeProvidersCount = activeCount,
                    startedAtMs = System.currentTimeMillis()
                ),
                configFingerprint = config.runtimeFingerprint()
            )
            updateNotification("http://$localIp:${config.port} • Провайдеров: $activeCount")
        } catch (e: Exception) {
            stopGatewayInternal()
            val errorMsg = e.message ?: "Не удалось запустить сервер на порту ${config.port}"
            GatewayRuntimeState.setStatus(GatewayStatus.Error(errorMsg))
            updateNotification("Ошибка: $errorMsg")
        }
    }

    private fun stopGatewayInternal() {
        gatewayServer?.stop()
        gatewayServer = null

        try {
            wifiLock?.let { if (it.isHeld) it.release() }
        } catch (_: Exception) {
        }
        wifiLock = null

        try {
            wakeLock?.let { if (it.isHeld) it.release() }
        } catch (_: Exception) {
        }
        wakeLock = null

        GatewayRuntimeState.setLocksState(wifiHeld = false, wakeHeld = false)
        if (GatewayRuntimeState.status.value !is GatewayStatus.Error) {
            GatewayRuntimeState.setStatus(GatewayStatus.Stopped)
        }
    }

    override fun onDestroy() {
        stopGatewayInternal()
        serviceScope.cancel()
        super.onDestroy()
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                getString(R.string.notif_channel_name),
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = getString(R.string.notif_channel_desc)
            }
            val manager = getSystemService(NotificationManager::class.java)
            manager?.createNotificationChannel(channel)
        }
    }

    private fun createNotification(text: String): Notification {
        val openIntent = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val openPendingIntent = PendingIntent.getActivity(
            this,
            0,
            openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val stopIntent = Intent(this, GatewayService::class.java).apply {
            action = ACTION_STOP
        }
        val stopPendingIntent = PendingIntent.getService(
            this,
            1,
            stopIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setContentTitle(getString(R.string.notif_title))
            .setContentText(text)
            .setSmallIcon(android.R.drawable.stat_sys_data_bluetooth)
            .setOngoing(true)
            .setContentIntent(openPendingIntent)
            .addAction(
                android.R.drawable.ic_media_pause,
                getString(R.string.action_stop),
                stopPendingIntent
            )
            .build()
    }
}

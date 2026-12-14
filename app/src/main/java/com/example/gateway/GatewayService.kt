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
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import okhttp3.OkHttpClient
import okhttp3.Request
import java.util.concurrent.TimeUnit

class GatewayService : Service() {

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val lifecycleMutex = Mutex()

    private var wakeLock: PowerManager.WakeLock? = null
    private var wifiLock: WifiManager.WifiLock? = null
    private var gatewayServer: AiGatewayServer? = null
    private var masterWatchdogJob: Job? = null

    private val healthCheckClient = OkHttpClient.Builder()
        .connectTimeout(2, TimeUnit.SECONDS)
        .readTimeout(2, TimeUnit.SECONDS)
        .writeTimeout(2, TimeUnit.SECONDS)
        .build()

    companion object {
        const val ACTION_START = "com.example.gateway.START_GATEWAY"
        const val ACTION_STOP = "com.example.gateway.STOP_GATEWAY"
        const val ACTION_RESTART = "com.example.gateway.RESTART_GATEWAY"
        const val ACTION_FORCE_LOCAL = "com.example.gateway.FORCE_LOCAL_GATEWAY"
        const val ACTION_RECHECK_MASTER = "com.example.gateway.RECHECK_MASTER"

        const val NOTIF_MASTER_ONLINE =
            "🟢 OmniRoute уже запущен на основном ПК (192.168.31.123). Резерв в ожидании."
        const val NOTIF_RESERVE_ACTIVE =
            "🟡 ПК недоступен. Резервный OmniRoute активирован на Galaxy A02!"
        const val NOTIF_ALWAYS_LOCAL =
            "🟢 Локальный OmniRoute принудительно запущен на Galaxy A02"
        const val NOTIF_STANDBY_ONLY =
            "💤 Шлюз в пассивном режиме (сервер отключён)"

        private const val NOTIF_ID = 1001
        private const val PAIRING_NOTIF_ID = 1002
        private const val CHANNEL_ID = "EdgeGatewayServiceChannel"
        private const val PAIRING_CHANNEL_ID = "EdgeGatewayPairingChannel"
        private const val WATCHDOG_INTERVAL_MS = 30_000L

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

        fun forceLocal(context: Context) {
            val intent = Intent(context, GatewayService::class.java).apply {
                action = ACTION_FORCE_LOCAL
            }
            ContextCompat.startForegroundService(context, intent)
        }

        fun recheckMaster(context: Context) {
            val intent = Intent(context, GatewayService::class.java).apply {
                action = ACTION_RECHECK_MASTER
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
        createNotificationChannels()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP -> {
                serviceScope.launch {
                    lifecycleMutex.withLock {
                        stopGatewayInternal(resetStatus = true)
                    }
                    stopForeground(STOP_FOREGROUND_REMOVE)
                    stopSelf()
                }
                return START_NOT_STICKY
            }

            ACTION_FORCE_LOCAL -> {
                promoteToForeground(getString(R.string.status_starting))
                serviceScope.launch {
                    val shouldStopSelf = lifecycleMutex.withLock {
                        stopGatewayInternal(resetStatus = false)
                        startWithMode(forceLocalOverride = true)
                    }
                    if (shouldStopSelf) {
                        stopForeground(STOP_FOREGROUND_REMOVE)
                        stopSelf()
                    }
                }
                return START_STICKY
            }

            ACTION_RESTART, ACTION_RECHECK_MASTER -> {
                promoteToForeground(getString(R.string.status_checking_master))
                serviceScope.launch {
                    val shouldStopSelf = lifecycleMutex.withLock {
                        stopGatewayInternal(resetStatus = false)
                        startWithMode(forceLocalOverride = false)
                    }
                    if (shouldStopSelf) {
                        stopForeground(STOP_FOREGROUND_REMOVE)
                        stopSelf()
                    }
                }
                return START_STICKY
            }

            else -> {
                promoteToForeground(getString(R.string.status_checking_master))
                serviceScope.launch {
                    val shouldStopSelf = lifecycleMutex.withLock {
                        if (gatewayServer != null) return@withLock false
                        startWithMode(forceLocalOverride = false)
                    }
                    if (shouldStopSelf) {
                        stopForeground(STOP_FOREGROUND_REMOVE)
                        stopSelf()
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

    private fun postPairingAlertNotification(clientName: String, clientIp: String) {
        val openIntent = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val pendingIntent = PendingIntent.getActivity(
            this,
            2,
            openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val notification = NotificationCompat.Builder(this, PAIRING_CHANNEL_ID)
            .setContentTitle("Запрос доступа Zero Trust")
            .setContentText("⚠️ Запрос доступа от $clientName ($clientIp). Требуется подтверждение!")
            .setSmallIcon(android.R.drawable.ic_lock_idle_lock)
            .setAutoCancel(true)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setContentIntent(pendingIntent)
            .build()

        val manager = getSystemService(NotificationManager::class.java)
        manager?.notify(PAIRING_NOTIF_ID, notification)
    }

    private fun acquireSystemLocks(config: GatewayConfig) {
        // 1. CPU WakeLock (PARTIAL_WAKE_LOCK)
        if (config.keepWakeLock && wakeLock?.isHeld != true) {
            val powerManager = getSystemService(Context.POWER_SERVICE) as PowerManager
            wakeLock = powerManager.newWakeLock(
                PowerManager.PARTIAL_WAKE_LOCK,
                "EdgeGateway::CpuWakeLock"
            ).apply {
                setReferenceCounted(false)
                acquire()
            }
        }

        // 2. WifiLock (WIFI_MODE_FULL_HIGH_PERF) to prevent One UI Core Wi-Fi sleep
        if (config.keepWifiLock && wifiLock?.isHeld != true) {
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
    }

    private fun checkMasterPcHealthy(masterHealthUrl: String): Boolean {
        if (!GatewayConfigRepository.isValidHttpUrl(masterHealthUrl)) return false
        return try {
            val req = Request.Builder()
                .url(masterHealthUrl)
                .get()
                .build()
            healthCheckClient.newCall(req).execute().use { resp ->
                resp.code == 200
            }
        } catch (_: Exception) {
            false
        }
    }

    /**
     * Returns true if the service should enter passive sleep (STANDBY_ONLY) and stopSelf().
     */
    private fun startWithMode(forceLocalOverride: Boolean): Boolean {
        val repo = GatewayConfigRepository(applicationContext)
        val config = repo.loadConfig()

        GatewayRuntimeState.syncApprovedClients(config.approvedClients)

        val effectiveMode = if (forceLocalOverride) GatewayMode.ALWAYS_LOCAL else config.gatewayMode

        when (effectiveMode) {
            GatewayMode.STANDBY_ONLY -> {
                // Passive sleep: never start local server, release locks, and stop foreground service
                stopGatewayInternal(resetStatus = false)
                GatewayRuntimeState.setStatus(GatewayStatus.PassiveSleep)
                return true
            }

            GatewayMode.ALWAYS_LOCAL -> {
                // Ignore Master PC status and always start local Ktor server on configured port
                acquireSystemLocks(config)
                startLocalReserveServer(
                    config = config,
                    forcedLocal = true,
                    activeNotificationText = NOTIF_ALWAYS_LOCAL
                )
                return false
            }

            GatewayMode.AUTO -> {
                acquireSystemLocks(config)
                GatewayRuntimeState.setStatus(GatewayStatus.CheckingMaster)
                val masterAlive = checkMasterPcHealthy(config.masterHostUrl)
                if (masterAlive) {
                    // Master PC is reachable (HTTP 200) -> stay in standby, do NOT start local server
                    GatewayRuntimeState.setStatus(
                        GatewayStatus.StandbyMasterOnline(
                            masterHealthUrl = config.masterHostUrl,
                            checkedAtMs = System.currentTimeMillis()
                        )
                    )
                    updateNotification(NOTIF_MASTER_ONLINE)
                    startMasterWatchdog(config.masterHostUrl)
                    return false
                }

                // Master PC unavailable -> launch local Ktor CIO AiGatewayServer as reserve
                startLocalReserveServer(
                    config = config,
                    forcedLocal = false,
                    activeNotificationText = NOTIF_RESERVE_ACTIVE
                )
                return false
            }
        }
    }

    private fun startMasterWatchdog(masterHealthUrl: String) {
        masterWatchdogJob?.cancel()
        masterWatchdogJob = serviceScope.launch {
            while (isActive) {
                delay(WATCHDOG_INTERVAL_MS)
                val stillAlive = checkMasterPcHealthy(masterHealthUrl)
                if (!stillAlive) {
                    lifecycleMutex.withLock {
                        if (gatewayServer == null &&
                            GatewayRuntimeState.status.value is GatewayStatus.StandbyMasterOnline
                        ) {
                            val latestConfig = GatewayConfigRepository(applicationContext).loadConfig()
                            if (latestConfig.gatewayMode == GatewayMode.AUTO) {
                                GatewayRuntimeState.syncApprovedClients(latestConfig.approvedClients)
                                startLocalReserveServer(
                                    config = latestConfig,
                                    forcedLocal = false,
                                    activeNotificationText = NOTIF_RESERVE_ACTIVE
                                )
                            }
                        }
                    }
                    break
                } else {
                    GatewayRuntimeState.setStatus(
                        GatewayStatus.StandbyMasterOnline(
                            masterHealthUrl = masterHealthUrl,
                            checkedAtMs = System.currentTimeMillis()
                        )
                    )
                }
            }
        }
    }

    private fun startLocalReserveServer(
        config: GatewayConfig,
        forcedLocal: Boolean,
        activeNotificationText: String
    ) {
        masterWatchdogJob?.cancel()
        masterWatchdogJob = null

        if (gatewayServer != null) return
        GatewayRuntimeState.setStatus(GatewayStatus.Starting)

        try {
            val server = AiGatewayServer(
                context = applicationContext,
                port = config.port,
                masterHostUrl = config.masterHostUrl,
                providers = config.providers,
                approvedClients = GatewayRuntimeState.liveApprovedClients,
                onNewUnpairedAttempt = { ip, deviceName, tempToken ->
                    GatewayRuntimeState.recordUnpairedAttempt(ip, deviceName, tempToken)
                    postPairingAlertNotification(deviceName, ip)
                },
                onRequestLogged = { entry -> GatewayRuntimeState.recordRequest(entry) }
            )
            server.start()
            gatewayServer = server

            val activeCount = config.providers.count { it.enabled && it.normalizedBaseUrl().isNotBlank() }
            GatewayRuntimeState.setStatus(
                GatewayStatus.Running(
                    port = config.port,
                    activeProvidersCount = activeCount,
                    startedAtMs = System.currentTimeMillis(),
                    forcedLocal = forcedLocal
                ),
                configFingerprint = config.runtimeFingerprint()
            )
            updateNotification(activeNotificationText)
        } catch (e: Exception) {
            stopGatewayInternal(resetStatus = false)
            val errorMsg = e.message ?: "Не удалось запустить сервер на порту ${config.port}"
            GatewayRuntimeState.setStatus(GatewayStatus.Error(errorMsg))
            updateNotification("Ошибка: $errorMsg")
        }
    }

    private fun stopGatewayInternal(resetStatus: Boolean) {
        masterWatchdogJob?.cancel()
        masterWatchdogJob = null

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
        if (resetStatus) {
            GatewayRuntimeState.setStatus(GatewayStatus.Stopped)
        }
    }

    override fun onDestroy() {
        val preserveSleep = GatewayRuntimeState.status.value is GatewayStatus.PassiveSleep
        stopGatewayInternal(resetStatus = !preserveSleep)
        serviceScope.cancel()
        super.onDestroy()
    }

    private fun createNotificationChannels() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val manager = getSystemService(NotificationManager::class.java) ?: return

            val serviceChannel = NotificationChannel(
                CHANNEL_ID,
                getString(R.string.notif_channel_name),
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = getString(R.string.notif_channel_desc)
            }
            manager.createNotificationChannel(serviceChannel)

            val pairingChannel = NotificationChannel(
                PAIRING_CHANNEL_ID,
                "Запросы Zero Trust QR",
                NotificationManager.IMPORTANCE_HIGH
            ).apply {
                description = "Уведомления о новых неавторизованных клиентах для подтверждения по QR"
            }
            manager.createNotificationChannel(pairingChannel)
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

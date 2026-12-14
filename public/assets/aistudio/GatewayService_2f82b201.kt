package com.example.a02gateway

import android.app.*
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.net.wifi.WifiManager
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import androidx.core.app.NotificationCompat

class GatewayService : Service() {

    private var wakeLock: PowerManager.WakeLock? = null
    private var wifiLock: WifiManager.WifiLock? = null
    private var gatewayServer: AiGatewayServer? = null

    companion object {
        const val ACTION_START = "com.example.a02gateway.START_GATEWAY"
        const val ACTION_STOP = "com.example.a02gateway.STOP_GATEWAY"
        private const val NOTIF_ID = 1001
        private const val CHANNEL_ID = "A02GatewayChannel"
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        createNotificationChannel()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val action = intent?.action
        if (action == ACTION_STOP) {
            stopGateway()
            stopSelf()
            return START_NOT_STICKY
        }

        startForeground(NOTIF_ID, createNotification("A02 Edge Gateway работает"))
        startGateway()

        return START_STICKY
    }

    private fun startGateway() {
        if (gatewayServer != null) return

        // 1. CPU WakeLock
        val powerManager = getSystemService(Context.POWER_SERVICE) as PowerManager
        wakeLock = powerManager.newWakeLock(
            PowerManager.PARTIAL_WAKE_LOCK,
            "A02::GatewayCpuWakeLock"
        ).apply { acquire() }

        // 2. WifiLock (чтобы One UI не глушил Wi-Fi при выключенном экране)
        val wifiManager = applicationContext.getSystemService(Context.WIFI_SERVICE) as WifiManager
        @Suppress("DEPRECATION")
        wifiLock = wifiManager.createWifiLock(
            WifiManager.WIFI_MODE_FULL_HIGH_PERF,
            "A02::GatewayWifiLock"
        ).apply {
            setReferenceCounted(false)
            acquire()
        }

        // 3. Загружаем настройки портов и провайдеров из SharedPreferences
        val prefs = getSharedPreferences("GatewayPrefs", Context.MODE_PRIVATE)
        val port = prefs.getInt("server_port", 20129)
        
        // Пример загрузки провайдеров (в реальном приложении парсится из JSON или полей настроек)
        val providers = loadProvidersFromPrefs(prefs)

        // 4. Запускаем Ktor сервер
        gatewayServer = AiGatewayServer(applicationContext, port, providers).apply {
            start()
        }
    }

    private fun loadProvidersFromPrefs(prefs: android.content.SharedPreferences): List<ProviderEndpoint> {
        val url = prefs.getString("provider_url", "http://192.168.31.123:20128/v1") ?: "http://192.168.31.123:20128/v1"
        val key = prefs.getString("provider_key", "omniroute-local") ?: "omniroute-local"
        val modelsStr = prefs.getString("provider_models", "") ?: ""
        val models = if (modelsStr.isNotBlank()) modelsStr.split(",").map { it.trim() } else emptyList()

        return listOf(ProviderEndpoint(url, key, models))
    }

    private fun stopGateway() {
        gatewayServer?.stop()
        gatewayServer = null

        wifiLock?.let { if (it.isHeld) it.release() }
        wifiLock = null

        wakeLock?.let { if (it.isHeld) it.release() }
        wakeLock = null
    }

    override fun onDestroy() {
        stopGateway()
        super.onDestroy()
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                "A02 AI Gateway Service",
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = "Круглосуточный фоновый ИИ-шлюз"
            }
            val manager = getSystemService(NotificationManager::class.java)
            manager?.createNotificationChannel(channel)
        }
    }

    private fun createNotification(text: String): Notification {
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setContentTitle("A02 Edge Gateway")
            .setContentText(text)
            .setSmallIcon(android.R.drawable.ic_menu_compass)
            .setOngoing(true)
            .build()
    }
}

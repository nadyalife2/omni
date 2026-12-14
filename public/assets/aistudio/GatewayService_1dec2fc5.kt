package com.example.a02gateway

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import android.net.wifi.WifiManager
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import androidx.core.app.NotificationCompat
import java.net.HttpURLConnection
import java.net.URL
import kotlin.concurrent.thread

class GatewayService : android.app.Service() {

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

        startForeground(NOTIF_ID, createNotification("Проверка доступности главного ПК..."))
        checkMasterAndStartGateway()

        return START_STICKY
    }

    private fun checkMasterAndStartGateway() {
        // Проверяем основной ПК по эндпоинту /v1/models (реальный эндпоинт OmniRoute)
        val masterUrl = "http://192.168.31.123:20128/v1/models"

        thread {
            val isMasterOnline = try {
                val url = URL(masterUrl)
                val connection = url.openConnection() as HttpURLConnection
                connection.connectTimeout = 2000
                connection.readTimeout = 2000
                connection.requestMethod = "GET"
                connection.responseCode == 200
            } catch (e: Exception) {
                false
            }

            if (isMasterOnline) {
                // Сценарий А: Главный ПК активен -> телефон ждет в режиме резерва
                updateNotification("🟢 OmniRoute уже запущен на основном ПК (192.168.31.123). Резерв в ожидании.")
            } else {
                // Сценарий Б: Главный ПК выключен -> активируем локальный сервер на смартфоне
                updateNotification("🟡 ПК недоступен. Резервный OmniRoute активирован на Galaxy A02!")
                startLocalServer()
            }
        }
    }

    private fun startLocalServer() {
        if (gatewayServer != null) return

        // 1. Удержание процессора (WakeLock)
        val powerManager = getSystemService(Context.POWER_SERVICE) as PowerManager
        wakeLock = powerManager.newWakeLock(
            PowerManager.PARTIAL_WAKE_LOCK,
            "A02::GatewayCpuWakeLock"
        ).apply { acquire() }

        // 2. Удержание Wi-Fi (WifiLock против засыпания One UI Core)
        val wifiManager = applicationContext.getSystemService(Context.WIFI_SERVICE) as WifiManager
        @Suppress("DEPRECATION")
        wifiLock = wifiManager.createWifiLock(
            WifiManager.WIFI_MODE_FULL_HIGH_PERF,
            "A02::GatewayWifiLock"
        ).apply {
            setReferenceCounted(false)
            acquire()
        }

        // 3. Загружаем настройки
        val prefs = getSharedPreferences("GatewayPrefs", Context.MODE_PRIVATE)
        val port = prefs.getInt("server_port", 20129)
        val providerUrl = prefs.getString("provider_url", "http://192.168.31.123:20128/v1") ?: "http://192.168.31.123:20128/v1"
        val providerKey = prefs.getString("provider_key", "omniroute-local") ?: "omniroute-local"
        val modelsStr = prefs.getString("provider_models", "") ?: ""
        val models = if (modelsStr.isNotBlank()) modelsStr.split(",").map { it.trim() } else emptyList()

        val providers = listOf(ProviderEndpoint(providerUrl, providerKey, models))

        // Список доверенных устройств (Zero Trust / пары по токенам)
        val approvedClients = mutableListOf<ConnectedClient>()

        // 4. Запускаем Ktor сервер
        gatewayServer = AiGatewayServer(
            context = applicationContext,
            port = port,
            masterHostUrl = "http://192.168.31.123:20128/v1",
            providers = providers,
            approvedClients = approvedClients,
            onNewUnpairedAttempt = { ip, name, tempToken ->
                // Обработка попытки подключения нового неавторизованного устройства
                updateNotification("⚠️ Запрос доступа от $name ($ip). Требуется подтверждение!")
            }
        ).apply {
            start()
        }
    }

    private fun updateNotification(text: String) {
        val manager = getSystemService(NotificationManager::class.java)
        manager?.notify(NOTIF_ID, createNotification(text))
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
                description = "Круглосуточный фоновый ИИ-шлюз с Failover и Zero Trust"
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

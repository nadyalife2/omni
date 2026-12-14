package com.example.gateway

import android.content.Context
import android.content.SharedPreferences
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

class GatewayConfigRepository(context: Context) {

    private val prefs: SharedPreferences =
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    fun loadConfig(): GatewayConfig {
        val rawPort = prefs.getInt(KEY_SERVER_PORT, GatewayConfig.DEFAULT_PORT)
        val validPort = if (rawPort in GatewayConfig.MIN_PORT..GatewayConfig.MAX_PORT) {
            rawPort
        } else {
            GatewayConfig.DEFAULT_PORT
        }

        val storedMasterUrl = prefs.getString(KEY_MASTER_HEALTH_URL, null)?.trim()
        val masterUrl = when {
            storedMasterUrl == null || storedMasterUrl == "http://192.168.31.123:20128/health" ->
                GatewayConfig.DEFAULT_MASTER_HEALTH_URL
            isValidHttpUrl(storedMasterUrl) -> storedMasterUrl
            else -> GatewayConfig.DEFAULT_MASTER_HEALTH_URL
        }

        val gatewayMode = GatewayMode.fromPref(prefs.getString(KEY_GATEWAY_MODE, GatewayMode.AUTO.prefValue))
        val providers = loadProviders()
        val approvedClients = loadApprovedClients()
        val autoStart = prefs.getBoolean(KEY_AUTO_START_ON_BOOT, true)
        val wifiLock = prefs.getBoolean(KEY_KEEP_WIFI_LOCK, true)
        val wakeLock = prefs.getBoolean(KEY_KEEP_WAKE_LOCK, true)

        return GatewayConfig(
            port = validPort,
            masterHostUrl = masterUrl,
            gatewayMode = gatewayMode,
            providers = providers,
            approvedClients = approvedClients,
            autoStartOnBoot = autoStart,
            keepWifiLock = wifiLock,
            keepWakeLock = wakeLock
        )
    }

    fun savePort(port: Int) {
        require(port in GatewayConfig.MIN_PORT..GatewayConfig.MAX_PORT) {
            "Port must be between ${GatewayConfig.MIN_PORT} and ${GatewayConfig.MAX_PORT}"
        }
        prefs.edit().putInt(KEY_SERVER_PORT, port).apply()
    }

    fun saveMasterHealthUrl(url: String) {
        val clean = url.trim()
        require(isValidHttpUrl(clean)) { "Master health URL must start with http:// or https://" }
        prefs.edit().putString(KEY_MASTER_HEALTH_URL, clean).apply()
    }

    fun saveGatewayMode(mode: GatewayMode) {
        prefs.edit().putString(KEY_GATEWAY_MODE, mode.prefValue).apply()
    }

    fun saveProviders(providers: List<ProviderEndpoint>) {
        val arr = JSONArray()
        providers.forEach { provider ->
            val obj = JSONObject().apply {
                put("id", provider.id)
                put("name", provider.name.trim())
                put("baseUrl", provider.normalizedBaseUrl())
                put("apiKey", provider.apiKey.trim())
                put("enabled", provider.enabled)
                val modelsArr = JSONArray()
                provider.models.map { it.trim() }.filter { it.isNotEmpty() }.distinct().forEach {
                    modelsArr.put(it)
                }
                put("models", modelsArr)
            }
            arr.put(obj)
        }
        prefs.edit().putString(KEY_PROVIDERS_JSON, arr.toString()).apply()
    }

    fun saveApprovedClients(clients: List<ConnectedClient>) {
        val arr = JSONArray()
        clients.forEach { client ->
            val obj = JSONObject().apply {
                put("deviceId", client.deviceId)
                put("deviceName", client.deviceName.trim())
                put("ipAddress", client.ipAddress.trim())
                put("token", client.token.trim())
                put("connectedAt", client.connectedAt)
            }
            arr.put(obj)
        }
        prefs.edit().putString(KEY_APPROVED_CLIENTS_JSON, arr.toString()).apply()
    }

    fun saveServiceFlags(
        autoStartOnBoot: Boolean,
        keepWifiLock: Boolean,
        keepWakeLock: Boolean
    ) {
        prefs.edit()
            .putBoolean(KEY_AUTO_START_ON_BOOT, autoStartOnBoot)
            .putBoolean(KEY_KEEP_WIFI_LOCK, keepWifiLock)
            .putBoolean(KEY_KEEP_WAKE_LOCK, keepWakeLock)
            .apply()
    }

    private fun loadApprovedClients(): List<ConnectedClient> {
        val jsonStr = prefs.getString(KEY_APPROVED_CLIENTS_JSON, null) ?: return emptyList()
        return try {
            val arr = JSONArray(jsonStr)
            buildList {
                for (i in 0 until arr.length()) {
                    val obj = arr.optJSONObject(i) ?: continue
                    val token = obj.optString("token", "").trim()
                    if (token.isEmpty()) continue
                    add(
                        ConnectedClient(
                            deviceId = obj.optString("deviceId", "").ifBlank { UUID.randomUUID().toString() },
                            deviceName = obj.optString("deviceName", "Trusted Device").ifBlank { "Trusted Device" },
                            ipAddress = obj.optString("ipAddress", "").trim(),
                            token = token,
                            connectedAt = obj.optLong("connectedAt", System.currentTimeMillis())
                        )
                    )
                }
            }
        } catch (_: Exception) {
            emptyList()
        }
    }

    private fun loadProviders(): List<ProviderEndpoint> {
        val jsonStr = prefs.getString(KEY_PROVIDERS_JSON, null)
        if (jsonStr != null) {
            return parseProvidersJson(jsonStr)
        }

        val legacyUrl = prefs.getString(KEY_LEGACY_PROVIDER_URL, null)
        val legacyKey = prefs.getString(KEY_LEGACY_PROVIDER_KEY, null)
        val legacyModels = prefs.getString(KEY_LEGACY_PROVIDER_MODELS, null)
        if (legacyUrl != null || legacyKey != null || legacyModels != null) {
            val migrated = listOf(
                ProviderEndpoint(
                    id = "legacy-default",
                    name = "OmniRoute PC",
                    baseUrl = (legacyUrl ?: DEFAULT_PROVIDER_URL).trim().trimEnd('/'),
                    apiKey = (legacyKey ?: DEFAULT_PROVIDER_KEY).trim(),
                    models = parseModelsCsv(legacyModels.orEmpty()),
                    enabled = true
                )
            )
            saveProviders(migrated)
            return migrated
        }

        val initial = listOf(
            ProviderEndpoint(
                id = "default-omniroute",
                name = "OmniRoute PC",
                baseUrl = DEFAULT_PROVIDER_URL,
                apiKey = DEFAULT_PROVIDER_KEY,
                models = emptyList(),
                enabled = true
            )
        )
        saveProviders(initial)
        return initial
    }

    private fun parseProvidersJson(jsonStr: String): List<ProviderEndpoint> {
        return try {
            val arr = JSONArray(jsonStr)
            buildList {
                for (i in 0 until arr.length()) {
                    val obj = arr.optJSONObject(i) ?: continue
                    val modelsArr = obj.optJSONArray("models")
                    val models = buildList {
                        if (modelsArr != null) {
                            for (j in 0 until modelsArr.length()) {
                                val m = modelsArr.optString(j, "").trim()
                                if (m.isNotEmpty()) add(m)
                            }
                        }
                    }
                    add(
                        ProviderEndpoint(
                            id = obj.optString("id", "").ifBlank { UUID.randomUUID().toString() },
                            name = obj.optString("name", "Provider ${i + 1}").ifBlank { "Provider ${i + 1}" },
                            baseUrl = obj.optString("baseUrl", "").trim().trimEnd('/'),
                            apiKey = obj.optString("apiKey", "").trim(),
                            models = models,
                            enabled = obj.optBoolean("enabled", true)
                        )
                    )
                }
            }
        } catch (_: Exception) {
            emptyList()
        }
    }

    companion object {
        const val PREFS_NAME = "GatewayPrefs"
        const val KEY_SERVER_PORT = "server_port"
        const val KEY_MASTER_HEALTH_URL = "master_health_url"
        const val KEY_GATEWAY_MODE = "gateway_mode"
        const val KEY_PROVIDERS_JSON = "providers_json"
        const val KEY_APPROVED_CLIENTS_JSON = "approved_clients_json"
        const val KEY_AUTO_START_ON_BOOT = "auto_start_on_boot"
        const val KEY_KEEP_WIFI_LOCK = "keep_wifi_lock"
        const val KEY_KEEP_WAKE_LOCK = "keep_wake_lock"

        private const val KEY_LEGACY_PROVIDER_URL = "provider_url"
        private const val KEY_LEGACY_PROVIDER_KEY = "provider_key"
        private const val KEY_LEGACY_PROVIDER_MODELS = "provider_models"

        private const val DEFAULT_PROVIDER_URL = "http://192.168.31.123:20128/v1"
        private const val DEFAULT_PROVIDER_KEY = "omniroute-local"

        fun validatePort(raw: String): Int? {
            val parsed = raw.trim().toIntOrNull() ?: return null
            return if (parsed in GatewayConfig.MIN_PORT..GatewayConfig.MAX_PORT) parsed else null
        }

        fun parseModelsCsv(csv: String): List<String> {
            if (csv.isBlank()) return emptyList()
            return csv.split(",", "\n", ";")
                .map { it.trim() }
                .filter { it.isNotEmpty() }
                .distinct()
        }

        fun isValidHttpUrl(url: String): Boolean {
            val trimmed = url.trim()
            return (trimmed.startsWith("http://", ignoreCase = true) ||
                trimmed.startsWith("https://", ignoreCase = true)) &&
                trimmed.length > 10 &&
                !trimmed.contains(" ")
        }
    }
}

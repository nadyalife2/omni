package com.example.gateway

import java.util.UUID

data class ProviderEndpoint(
    val id: String = UUID.randomUUID().toString(),
    val name: String,
    val baseUrl: String,
    val apiKey: String,
    val models: List<String> = emptyList(),
    val enabled: Boolean = true
) {
    val isUniversalFallback: Boolean
        get() = models.isEmpty()

    fun normalizedBaseUrl(): String = baseUrl.trim().trimEnd('/')

    fun maskedApiKey(): String {
        val trimmed = apiKey.trim()
        if (trimmed.isEmpty()) return ""
        return when {
            trimmed.length <= 6 -> "••••••"
            trimmed.length <= 12 -> "${trimmed.take(2)}••••${trimmed.takeLast(2)}"
            else -> "${trimmed.take(4)}••••${trimmed.takeLast(4)}"
        }
    }
}

data class GatewayConfig(
    val port: Int = DEFAULT_PORT,
    val providers: List<ProviderEndpoint> = emptyList(),
    val autoStartOnBoot: Boolean = true,
    val keepWifiLock: Boolean = true,
    val keepWakeLock: Boolean = true
) {
    fun runtimeFingerprint(): Int {
        val activeProviders = providers.filter { it.enabled }.map {
            listOf(it.normalizedBaseUrl(), it.apiKey.trim(), it.models, it.name)
        }
        return listOf(port, activeProviders, keepWifiLock, keepWakeLock).hashCode()
    }

    companion object {
        const val DEFAULT_PORT = 20129
        const val MIN_PORT = 1024
        const val MAX_PORT = 65535
    }
}

sealed interface GatewayStatus {
    data object Stopped : GatewayStatus
    data object Starting : GatewayStatus
    data class Running(
        val port: Int,
        val activeProvidersCount: Int,
        val startedAtMs: Long
    ) : GatewayStatus
    data class Error(val message: String) : GatewayStatus
}

data class GatewayRequestLog(
    val id: String = UUID.randomUUID().toString(),
    val timestampMs: Long = System.currentTimeMillis(),
    val method: String,
    val path: String,
    val model: String? = null,
    val providerName: String? = null,
    val statusCode: Int,
    val durationMs: Long,
    val isStream: Boolean = false,
    val failoverAttempts: Int = 0,
    val errorMessage: String? = null
)

data class BatteryTelemetry(
    val percent: Int,
    val isCharging: Boolean
)

/**
 * Selects ordered candidate providers for a requested model:
 * 1. Enabled providers explicitly declaring the model (exact or prefix match, case-insensitive).
 * 2. Enabled universal fallback providers (empty model list).
 * 3. If neither matched, falls back to all enabled providers so requests can still be attempted.
 */
fun selectCandidateProviders(
    providers: List<ProviderEndpoint>,
    requestedModel: String
): List<ProviderEndpoint> {
    val active = providers.filter { it.enabled && it.normalizedBaseUrl().isNotBlank() }
    if (active.isEmpty()) return emptyList()

    val trimmedModel = requestedModel.trim()
    val ordered = buildList {
        if (trimmedModel.isNotEmpty()) {
            addAll(active.filter { provider ->
                provider.models.any { configured ->
                    val clean = configured.trim()
                    clean.isNotEmpty() && (
                        clean.equals(trimmedModel, ignoreCase = true) ||
                            trimmedModel.startsWith(clean, ignoreCase = true)
                        )
                }
            })
        }
        addAll(active.filter { it.models.isEmpty() })
    }.distinctBy { it.id }

    return ordered.ifEmpty { active }
}

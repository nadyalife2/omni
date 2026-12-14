package com.example.gateway

import java.security.MessageDigest
import java.security.SecureRandom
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

    fun maskedApiKey(): String = maskSecretToken(apiKey)
}

data class ConnectedClient(
    val deviceId: String = UUID.randomUUID().toString(),
    val deviceName: String,
    val ipAddress: String,
    val token: String,
    val connectedAt: Long = System.currentTimeMillis()
) {
    fun maskedToken(): String = maskSecretToken(token)
}

data class PendingPairingAttempt(
    val id: String = UUID.randomUUID().toString(),
    val ipAddress: String,
    val deviceName: String,
    val tempToken: String,
    val attemptedAt: Long = System.currentTimeMillis()
)

enum class GatewayMode(val prefValue: String) {
    AUTO("AUTO"),
    ALWAYS_LOCAL("ALWAYS_LOCAL"),
    STANDBY_ONLY("STANDBY_ONLY");

    companion object {
        fun fromPref(raw: String?): GatewayMode =
            entries.firstOrNull { it.prefValue.equals(raw?.trim(), ignoreCase = true) } ?: AUTO
    }
}

data class GatewayConfig(
    val port: Int = DEFAULT_PORT,
    val masterHostUrl: String = DEFAULT_MASTER_HEALTH_URL,
    val gatewayMode: GatewayMode = GatewayMode.AUTO,
    val providers: List<ProviderEndpoint> = emptyList(),
    val approvedClients: List<ConnectedClient> = emptyList(),
    val autoStartOnBoot: Boolean = true,
    val keepWifiLock: Boolean = true,
    val keepWakeLock: Boolean = true
) {
    fun runtimeFingerprint(): Int {
        val activeProviders = providers.filter { it.enabled }.map {
            listOf(it.normalizedBaseUrl(), it.apiKey.trim(), it.models, it.name)
        }
        return listOf(port, masterHostUrl.trim(), gatewayMode, activeProviders, keepWifiLock, keepWakeLock).hashCode()
    }

    companion object {
        const val DEFAULT_PORT = 20129
        const val MIN_PORT = 1024
        const val MAX_PORT = 65535
        const val DEFAULT_MASTER_HEALTH_URL = "http://192.168.31.123:20128/v1/models"
    }
}

sealed interface GatewayStatus {
    data object Stopped : GatewayStatus
    data object PassiveSleep : GatewayStatus
    data object CheckingMaster : GatewayStatus
    data object Starting : GatewayStatus
    data class StandbyMasterOnline(
        val masterHealthUrl: String,
        val checkedAtMs: Long
    ) : GatewayStatus
    data class Running(
        val port: Int,
        val activeProvidersCount: Int,
        val startedAtMs: Long,
        val forcedLocal: Boolean = false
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
    val clientLabel: String? = null,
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

private val secureRandom = SecureRandom()

fun generateSecureToken(prefix: String = "omni_tok_"): String {
    val bytes = ByteArray(18)
    secureRandom.nextBytes(bytes)
    val hex = bytes.joinToString(separator = "") { b -> "%02x".format(b) }
    return prefix + hex
}

fun constantTimeTokenEquals(expected: String, provided: String): Boolean {
    val a = expected.trim()
    val b = provided.trim()
    if (a.isEmpty() || b.isEmpty()) return false
    return MessageDigest.isEqual(a.toByteArray(Charsets.UTF_8), b.toByteArray(Charsets.UTF_8))
}

fun maskSecretToken(raw: String): String {
    val trimmed = raw.trim()
    if (trimmed.isEmpty()) return ""
    return when {
        trimmed.length <= 6 -> "••••••"
        trimmed.length <= 12 -> "${trimmed.take(3)}••••${trimmed.takeLast(2)}"
        else -> "${trimmed.take(6)}••••${trimmed.takeLast(4)}"
    }
}

fun sanitizeHeaderLabel(raw: String?, fallback: String, maxLen: Int = 64): String {
    val cleaned = raw.orEmpty()
        .replace(Regex("[\\p{Cntrl}]"), "")
        .trim()
        .take(maxLen)
    return cleaned.ifEmpty { fallback }
}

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

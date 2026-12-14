package com.example.gateway

import android.content.Context
import android.os.SystemClock
import io.ktor.http.CacheControl
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.server.application.call
import io.ktor.server.cio.CIO
import io.ktor.server.engine.ApplicationEngine
import io.ktor.server.engine.embeddedServer
import io.ktor.server.plugins.origin
import io.ktor.server.request.header
import io.ktor.server.request.receiveText
import io.ktor.server.response.cacheControl
import io.ktor.server.response.header
import io.ktor.server.response.respondBytesWriter
import io.ktor.server.response.respondText
import io.ktor.server.routing.get
import io.ktor.server.routing.post
import io.ktor.server.routing.routing
import io.ktor.utils.io.writeFully
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.TimeUnit

class AiGatewayServer(
    private val context: Context,
    private val port: Int,
    private val masterHostUrl: String,
    private val providers: List<ProviderEndpoint>,
    private val approvedClients: MutableList<ConnectedClient>,
    private val onNewUnpairedAttempt: (ip: String, deviceName: String, tempToken: String) -> Unit,
    private val onRequestLogged: ((GatewayRequestLog) -> Unit)? = null
) {
    private var server: ApplicationEngine? = null

    private val httpClient = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(0, TimeUnit.SECONDS)
        .writeTimeout(30, TimeUnit.SECONDS)
        .build()

    fun start() {
        if (server != null) return
        val activeProviders = providers.filter { it.enabled && it.normalizedBaseUrl().isNotBlank() }

        val engine = embeddedServer(CIO, port = port, host = "0.0.0.0") {
            routing {
                get("/health") {
                    val startMs = SystemClock.elapsedRealtime()
                    call.respondText(
                        """{"status":"ok","node":"galaxy-a02-reserve"}""",
                        ContentType.Application.Json
                    )
                    onRequestLogged?.invoke(
                        GatewayRequestLog(
                            method = "GET",
                            path = "/health",
                            statusCode = 200,
                            durationMs = SystemClock.elapsedRealtime() - startMs
                        )
                    )
                }

                get("/battery") {
                    val startMs = SystemClock.elapsedRealtime()
                    val battery = GatewayRuntimeState.readBatteryTelemetry(this@AiGatewayServer.context)
                    call.respondText(
                        """{"percent":${battery.percent},"charging":${battery.isCharging}}""",
                        ContentType.Application.Json
                    )
                    onRequestLogged?.invoke(
                        GatewayRequestLog(
                            method = "GET",
                            path = "/battery",
                            statusCode = 200,
                            durationMs = SystemClock.elapsedRealtime() - startMs
                        )
                    )
                }

                get("/v1/models") {
                    val startMs = SystemClock.elapsedRealtime()
                    val modelToOwner = linkedMapOf<String, String>()
                    activeProviders.forEach { provider ->
                        val owner = provider.name.ifBlank { "omniroute-a02-secure" }
                        provider.models.forEach { modelId ->
                            val clean = modelId.trim()
                            if (clean.isNotEmpty() && !modelToOwner.containsKey(clean)) {
                                modelToOwner[clean] = owner
                            }
                        }
                    }

                    val dataArr = JSONArray()
                    if (modelToOwner.isEmpty()) {
                        dataArr.put(
                            JSONObject().apply {
                                put("id", "default")
                                put("object", "model")
                                put("owned_by", "omniroute-a02-secure")
                            }
                        )
                    } else {
                        modelToOwner.forEach { (id, owner) ->
                            dataArr.put(
                                JSONObject().apply {
                                    put("id", id)
                                    put("object", "model")
                                    put("owned_by", owner)
                                }
                            )
                        }
                    }

                    val resp = JSONObject().apply {
                        put("object", "list")
                        put("data", dataArr)
                    }
                    call.respondText(resp.toString(), ContentType.Application.Json)
                    onRequestLogged?.invoke(
                        GatewayRequestLog(
                            method = "GET",
                            path = "/v1/models",
                            statusCode = 200,
                            durationMs = SystemClock.elapsedRealtime() - startMs
                        )
                    )
                }

                post("/v1/chat/completions") {
                    val startMs = SystemClock.elapsedRealtime()

                    // Zero Trust Bearer token verification
                    val authHeader = call.request.header(HttpHeaders.Authorization).orEmpty().trim()
                    val token = if (authHeader.startsWith("Bearer ", ignoreCase = true)) {
                        authHeader.substring(7).trim()
                    } else {
                        ""
                    }

                    val clientIp = sanitizeHeaderLabel(call.request.origin.remoteHost, "unknown")
                    val clientName = sanitizeHeaderLabel(call.request.header("X-Device-Name"), "Unknown PC")

                    val matchedClient = synchronized(approvedClients) {
                        approvedClients.firstOrNull { client ->
                            constantTimeTokenEquals(client.token, token)
                        }
                    }

                    if (matchedClient == null) {
                        val tempToken = generateSecureToken("omni_pend_")
                        onNewUnpairedAttempt(clientIp, clientName, tempToken)

                        val unauthorizedJson = JSONObject().apply {
                            put(
                                "error",
                                "Unauthorized device. Scan QR code on Samsung Galaxy A02 to approve access."
                            )
                            put("temp_token", tempToken)
                            put("master_hint", masterHostUrl)
                        }.toString()

                        call.respondText(
                            unauthorizedJson,
                            ContentType.Application.Json,
                            HttpStatusCode.Unauthorized
                        )
                        onRequestLogged?.invoke(
                            GatewayRequestLog(
                                method = "POST",
                                path = "/v1/chat/completions",
                                clientLabel = "$clientName ($clientIp)",
                                statusCode = 401,
                                durationMs = SystemClock.elapsedRealtime() - startMs,
                                errorMessage = "Zero Trust: ожидает QR-подтверждения"
                            )
                        )
                        return@post
                    }

                    // Authorized request -> Smart proxy with SSE streaming & failover chain
                    val rawBody = call.receiveText()
                    val jsonReq = try {
                        JSONObject(rawBody)
                    } catch (_: Exception) {
                        JSONObject()
                    }
                    val isStream = jsonReq.optBoolean("stream", false)
                    val requestedModel = jsonReq.optString("model", "").trim()

                    val candidates = selectCandidateProviders(activeProviders, requestedModel)
                    var lastError = "No active providers configured"
                    var failedAttempts = 0

                    for (provider in candidates) {
                        val endpointUrl = "${provider.normalizedBaseUrl()}/chat/completions"
                        val reqBuilder = Request.Builder()
                            .url(endpointUrl)
                            .post(rawBody.toRequestBody("application/json".toMediaType()))

                        val apiKey = provider.apiKey.trim()
                        if (apiKey.isNotEmpty()) {
                            reqBuilder.addHeader("Authorization", "Bearer $apiKey")
                        }
                        if (isStream) {
                            reqBuilder.addHeader("Accept", "text/event-stream")
                        }

                        try {
                            val response = withContext(Dispatchers.IO) {
                                httpClient.newCall(reqBuilder.build()).execute()
                            }
                            response.use { resp ->
                                if (!resp.isSuccessful) {
                                    val errBody = withContext(Dispatchers.IO) {
                                        resp.body?.string().orEmpty().take(300)
                                    }
                                    lastError = "[${provider.name}] HTTP ${resp.code}: $errBody"
                                    failedAttempts++
                                    return@use
                                }

                                val isSse = isStream || resp.header("Content-Type").orEmpty()
                                    .contains("text/event-stream", ignoreCase = true)

                                if (isSse) {
                                    call.response.cacheControl(CacheControl.NoCache(null))
                                    call.response.header(HttpHeaders.Connection, "keep-alive")
                                    call.response.header("X-Accel-Buffering", "no")
                                    call.respondBytesWriter(contentType = ContentType.Text.EventStream) {
                                        withContext(Dispatchers.IO) {
                                            val input = resp.body?.byteStream() ?: return@withContext
                                            val buffer = ByteArray(1024)
                                            while (true) {
                                                val read = input.read(buffer)
                                                if (read == -1) break
                                                writeFully(buffer, 0, read)
                                                flush()
                                            }
                                        }
                                    }
                                } else {
                                    val text = withContext(Dispatchers.IO) {
                                        resp.body?.string().orEmpty()
                                    }
                                    call.respondText(text, ContentType.Application.Json)
                                }

                                onRequestLogged?.invoke(
                                    GatewayRequestLog(
                                        method = "POST",
                                        path = "/v1/chat/completions",
                                        model = requestedModel.ifEmpty { null },
                                        providerName = provider.name,
                                        clientLabel = matchedClient.deviceName,
                                        statusCode = resp.code,
                                        durationMs = SystemClock.elapsedRealtime() - startMs,
                                        isStream = isSse,
                                        failoverAttempts = failedAttempts
                                    )
                                )
                                return@post
                            }
                        } catch (e: Exception) {
                            if (call.response.isCommitted) {
                                onRequestLogged?.invoke(
                                    GatewayRequestLog(
                                        method = "POST",
                                        path = "/v1/chat/completions",
                                        model = requestedModel.ifEmpty { null },
                                        providerName = provider.name,
                                        clientLabel = matchedClient.deviceName,
                                        statusCode = 200,
                                        durationMs = SystemClock.elapsedRealtime() - startMs,
                                        isStream = isStream,
                                        failoverAttempts = failedAttempts,
                                        errorMessage = e.message
                                    )
                                )
                                return@post
                            }
                            lastError = "[${provider.name}] ${e.message ?: "Network error"}"
                            failedAttempts++
                        }
                    }

                    val errorPayload = JSONObject().apply {
                        put("error", JSONObject().apply {
                            put("message", "All providers failed: $lastError")
                            put("type", "gateway_error")
                        })
                    }.toString()

                    call.respondText(
                        errorPayload,
                        ContentType.Application.Json,
                        HttpStatusCode.BadGateway
                    )
                    onRequestLogged?.invoke(
                        GatewayRequestLog(
                            method = "POST",
                            path = "/v1/chat/completions",
                            model = requestedModel.ifEmpty { null },
                            providerName = null,
                            clientLabel = matchedClient.deviceName,
                            statusCode = 502,
                            durationMs = SystemClock.elapsedRealtime() - startMs,
                            isStream = isStream,
                            failoverAttempts = failedAttempts,
                            errorMessage = lastError
                        )
                    )
                }
            }
        }

        engine.start(wait = false)
        server = engine
    }

    fun stop() {
        try {
            server?.stop(gracePeriodMillis = 400, timeoutMillis = 1500)
        } catch (_: Exception) {
            // Ignore shutdown errors
        } finally {
            server = null
        }
    }
}

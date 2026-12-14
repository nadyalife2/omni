package com.example.a02gateway

import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.net.wifi.WifiManager
import android.os.BatteryManager
import io.ktor.http.*
import io.ktor.server.application.*
import io.ktor.server.cio.*
import io.ktor.server.engine.*
import io.ktor.server.request.*
import io.ktor.server.response.*
import io.ktor.server.routing.*
import io.ktor.utils.io.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.TimeUnit

data class ProviderEndpoint(
    val baseUrl: String,
    val apiKey: String,
    val models: List<String> = emptyList()
)

data class ConnectedClient(
    val deviceId: String,
    val deviceName: String,
    val ipAddress: String,
    val token: String,
    val connectedAt: Long
)

class AiGatewayServer(
    private val context: Context,
    private val port: Int,
    private val masterHostUrl: String,
    private val providers: List<ProviderEndpoint>,
    private val approvedClients: MutableList<ConnectedClient>,
    private val onNewUnpairedAttempt: (String, String, String) -> Unit // ip, deviceName, tempToken
) {
    private var server: ApplicationEngine? = null

    private val httpClient = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(0, TimeUnit.SECONDS)
        .writeTimeout(30, TimeUnit.SECONDS)
        .build()

    fun start() {
        if (server != null) return
        server = embeddedServer(CIO, port = port, host = "0.0.0.0") {
            routing {
                get("/health") {
                    call.respondText("""{"status":"ok","node":"galaxy-a02-reserve"}""", ContentType.Application.Json)
                }

                get("/battery") {
                    val intent = context.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
                    val level = intent?.getIntExtra(BatteryManager.EXTRA_LEVEL, -1) ?: -1
                    val scale = intent?.getIntExtra(BatteryManager.EXTRA_SCALE, 100) ?: 100
                    val status = intent?.getIntExtra(BatteryManager.EXTRA_STATUS, -1) ?: -1
                    val pct = if (level >= 0 && scale > 0) (level * 100) / scale else -1
                    val charging = status == BatteryManager.BATTERY_STATUS_CHARGING ||
                                   status == BatteryManager.BATTERY_STATUS_FULL
                    call.respondText(
                        """{"percent":$pct,"charging":$charging}""",
                        ContentType.Application.Json
                    )
                }

                get("/v1/models") {
                    val allModels = providers.flatMap { it.models }.distinct()
                    val dataArr = JSONArray()
                    (allModels.ifEmpty { listOf("default") }).forEach { id ->
                        dataArr.put(JSONObject().apply {
                            put("id", id)
                            put("object", "model")
                            put("owned_by", "omniroute-a02-secure")
                        })
                    }
                    val resp = JSONObject().apply {
                        put("object", "list")
                        put("data", dataArr)
                    }
                    call.respondText(resp.toString(), ContentType.Application.Json)
                }

                post("/v1/chat/completions") {
                    // Проверка Zero Trust авторизации по токену устройства
                    val authHeader = call.request.header(HttpHeaders.Authorization).orEmpty()
                    val token = authHeader.removePrefix("Bearer ").trim()
                    
                    val clientIp = call.request.origin.remoteHost
                    val clientName = call.request.header("X-Device-Name") ?: "Unknown PC"

                    val isAuthorized = synchronized(approvedClients) {
                        approvedClients.any { it.token == token }
                    }

                    if (!isAuthorized) {
                        val tempToken = "omni_pend_" + System.currentTimeMillis()
                        onNewUnpairedAttempt(clientIp, clientName, tempToken)
                        call.respondText(
                            """{"error":"Unauthorized device. Scan QR code on Samsung Galaxy A02 to approve access.","temp_token":"$tempToken"}""",
                            ContentType.Application.Json,
                            HttpStatusCode.Unauthorized
                        )
                        return@post
                    }

                    // Обработка запроса (Smart Proxy к провайдерам)
                    val rawBody = call.receiveText()
                    val jsonReq = try { JSONObject(rawBody) } catch (_: Exception) { JSONObject() }
                    val isStream = jsonReq.optBoolean("stream", false)
                    val requestedModel = jsonReq.optString("model", "").trim()

                    val candidates = buildList {
                        if (requestedModel.isNotEmpty()) {
                            addAll(providers.filter { p ->
                                p.models.any { m -> m.equals(requestedModel, ignoreCase = true) || requestedModel.startsWith(m, ignoreCase = true) }
                            })
                        }
                        addAll(providers.filter { it.models.isEmpty() })
                    }.ifEmpty { providers }

                    var lastError = "No providers configured"

                    for (provider in candidates) {
                        val req = Request.Builder()
                            .url("${provider.baseUrl}/chat/completions")
                            .addHeader("Authorization", "Bearer ${provider.apiKey}")
                            .apply { if (isStream) addHeader("Accept", "text/event-stream") }
                            .post(rawBody.toRequestBody("application/json".toMediaType()))
                            .build()

                        try {
                            val response = withContext(Dispatchers.IO) {
                                httpClient.newCall(req).execute()
                            }
                            response.use { resp ->
                                if (!resp.isSuccessful) {
                                    lastError = "HTTP ${resp.code}: ${resp.body?.string().orEmpty()}"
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
                                    return@post
                                } else {
                                    val text = withContext(Dispatchers.IO) { resp.body?.string().orEmpty() }
                                    call.respondText(text, ContentType.Application.Json)
                                    return@post
                                }
                            }
                        } catch (e: Exception) {
                            if (call.response.isCommitted) return@post
                            lastError = e.message ?: "Network error"
                        }
                    }

                    call.respondText(
                        """{"error":"All providers failed: $lastError"}""",
                        ContentType.Application.Json,
                        HttpStatusCode.BadGateway
                    )
                }
            }
        }.start(wait = false)
    }

    fun stop() {
        server?.stop(500, 1500)
        server = null
    }
}

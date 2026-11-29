package com.bridge.callcontrol.network

import com.bridge.callcontrol.model.HandshakeResult
import com.bridge.callcontrol.model.WebsiteProfile
import com.bridge.callcontrol.security.CryptoKeyManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.net.URI
import java.util.concurrent.TimeUnit

data class BridgeCommand(
    val id: String,
    val type: String, // "CALL" or "SMS"
    val phone: String,
    val message: String,
    val simSlot: Int,
    val voicePreset: String? = null
)

sealed class PollResponse {
    data class Success(val commands: List<BridgeCommand>, val latencyMs: Long) : PollResponse()
    data class AuthError(val message: String) : PollResponse()
    data class EndpointError(val message: String) : PollResponse()
    data class NetworkError(val message: String) : PollResponse()
}

object WebsiteBridgeClient {
    private val jsonMediaType = "application/json; charset=utf-8".toMediaType()

    private val client: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(15, TimeUnit.SECONDS)
        .writeTimeout(10, TimeUnit.SECONDS)
        .retryOnConnectionFailure(true)
        .build()

    private fun extractPath(fullUrl: String): String {
        return try {
            val uri = URI(fullUrl)
            val path = uri.rawPath.ifBlank { "/" }
            if (uri.rawQuery != null) "$path?${uri.rawQuery}" else path
        } catch (e: Exception) {
            "/"
        }
    }

    private fun buildSignedRequest(
        profile: WebsiteProfile,
        endpointPath: String,
        method: String,
        jsonBody: String? = null
    ): Request {
        val baseUrl = profile.websiteUrl.trim().trimEnd('/')
        val fullUrl = "$baseUrl$endpointPath"
        val timestamp = System.currentTimeMillis().toString()
        val bodyStr = jsonBody ?: ""
        val signPath = extractPath(fullUrl)
        val signature = CryptoKeyManager.signRequest(
            secret = profile.apiSecret,
            timestamp = timestamp,
            method = method,
            path = signPath,
            body = bodyStr
        )

        val builder = Request.Builder()
            .url(fullUrl)
            .header("Accept", "application/json")
            .header("X-API-KEY", profile.apiKey)
            .header("X-TIMESTAMP", timestamp)
            .header("X-SIGNATURE", signature)

        if (method.uppercase() == "POST") {
            builder.post(bodyStr.toRequestBody(jsonMediaType))
        } else {
            builder.get()
        }

        return builder.build()
    }

    suspend fun testHandshake(profile: WebsiteProfile): HandshakeResult = withContext(Dispatchers.IO) {
        val start = System.currentTimeMillis()
        try {
            val body = JSONObject().apply {
                put("client", "BridgeServerAndroid")
                put("version", "2.4.0")
            }.toString()

            val request = buildSignedRequest(profile, "/api/bridge/connect", "POST", body)
            client.newCall(request).execute().use { response ->
                val latency = System.currentTimeMillis() - start
                val rawResp = response.body?.string().orEmpty()

                when {
                    response.isSuccessful -> {
                        val parsedMsg = try {
                            JSONObject(rawResp).optString("message", "Verified & Connected")
                        } catch (e: Exception) {
                            "Verified & Connected"
                        }
                        HandshakeResult(true, latency, parsedMsg)
                    }
                    response.code == 401 || response.code == 403 -> {
                        HandshakeResult(false, latency, "Invalid API Key or Secret (${response.code})")
                    }
                    response.code == 404 -> {
                        HandshakeResult(false, latency, "Route /api/bridge/connect not found (404)")
                    }
                    else -> {
                        HandshakeResult(false, latency, "Server returned HTTP ${response.code}")
                    }
                }
            }
        } catch (e: Exception) {
            val latency = System.currentTimeMillis() - start
            HandshakeResult(false, latency, e.localizedMessage ?: "Network unreachable")
        }
    }

    suspend fun pollCommands(profile: WebsiteProfile): PollResponse = withContext(Dispatchers.IO) {
        val start = System.currentTimeMillis()
        try {
            val request = buildSignedRequest(profile, "/api/bridge/poll", "GET", null)
            client.newCall(request).execute().use { response ->
                val latency = System.currentTimeMillis() - start
                val rawBody = response.body?.string().orEmpty()

                when {
                    response.isSuccessful -> {
                        val commands = parseCommands(rawBody)
                        PollResponse.Success(commands, latency)
                    }
                    response.code == 401 || response.code == 403 -> {
                        PollResponse.AuthError("Invalid API Key / Secret")
                    }
                    response.code == 404 -> {
                        PollResponse.EndpointError("Missing /api/bridge/poll")
                    }
                    else -> {
                        PollResponse.NetworkError("HTTP ${response.code}")
                    }
                }
            }
        } catch (e: Exception) {
            PollResponse.NetworkError(e.localizedMessage ?: "Network offline")
        }
    }

    suspend fun reportStatus(
        profile: WebsiteProfile,
        commandId: String,
        type: String,
        phone: String,
        status: String,
        simSlot: Int? = null,
        audioRoute: String? = null,
        voicePreset: String? = null,
        error: String? = null
    ) = withContext(Dispatchers.IO) {
        try {
            val payload = JSONObject().apply {
                put("commandId", commandId)
                put("type", type)
                put("phone", phone)
                put("status", status)
                if (simSlot != null) put("simSlot", simSlot)
                if (audioRoute != null) put("audioRoute", audioRoute)
                if (voicePreset != null) put("voicePreset", voicePreset)
                if (error != null) put("error", error)
            }.toString()

            for (attempt in 1..2) {
                try {
                    val request = buildSignedRequest(profile, "/api/bridge/status", "POST", payload)
                    client.newCall(request).execute().use { response ->
                        if (response.isSuccessful || response.code in 400..499) {
                            return@withContext
                        }
                    }
                } catch (_: Exception) {
                }
                if (attempt == 1) delay(800L)
            }
        } catch (_: Exception) {
        }
    }

    private fun parseCommands(rawJson: String): List<BridgeCommand> {
        if (rawJson.isBlank()) return emptyList()
        return try {
            val root = JSONObject(rawJson)
            val arr: JSONArray = root.optJSONArray("commands") ?: return emptyList()
            (0 until arr.length()).mapNotNull { i ->
                val item = arr.optJSONObject(i) ?: return@mapNotNull null
                val id = item.optString("id").ifBlank { return@mapNotNull null }
                val type = item.optString("type").uppercase()
                val phone = item.optString("phone").trim()
                val message = item.optString("message", "")
                val simSlot = item.optInt("simSlot", 0)
                val voicePreset = item.optString("voicePreset").ifBlank { null }
                if (type == "HANGUP") {
                    BridgeCommand(id, type, phone, message, simSlot, voicePreset)
                } else if (phone.isBlank() || (type != "CALL" && type != "SMS")) {
                    null
                } else {
                    BridgeCommand(id, type, phone, message, simSlot, voicePreset)
                }
            }
        } catch (e: Exception) {
            emptyList()
        }
    }
}

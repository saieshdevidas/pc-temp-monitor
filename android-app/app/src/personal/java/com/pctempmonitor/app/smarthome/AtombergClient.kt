package com.pctempmonitor.app.smarthome

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import java.util.concurrent.TimeUnit

object AtombergClient {
    private const val BASE = "https://api.developer.atomberg-iot.com/v1"
    const val DEFAULT_FAN_DEVICE_ID = "3c842793c388"
    private val JSON_TYPE = "application/json; charset=utf-8".toMediaType()

    private val client = OkHttpClient.Builder()
        .connectTimeout(8, TimeUnit.SECONDS)
        .readTimeout(10, TimeUnit.SECONDS)
        .build()

    @Volatile
    private var cachedAccessToken: String? = null

    private fun fetchAccessToken(apiKey: String, refreshToken: String): String {
        val req = Request.Builder()
            .url("$BASE/get_access_token")
            .header("x-api-key", apiKey)
            .header("Authorization", "Bearer $refreshToken")
            .get()
            .build()
        client.newCall(req).execute().use { resp ->
            val body = resp.body?.string().orEmpty()
            if (!resp.isSuccessful) {
                throw IllegalStateException("Token error HTTP ${resp.code}")
            }
            val token = JSONObject(body).getJSONObject("message").getString("access_token")
            cachedAccessToken = token
            return token
        }
    }

    suspend fun setFanSpeed(
        apiKey: String,
        refreshToken: String,
        deviceId: String,
        speed: Int
    ): Result<String> = withContext(Dispatchers.IO) {
        runCatching {
            val clamped = speed.coerceIn(0, 6)
            var accessToken = cachedAccessToken ?: fetchAccessToken(apiKey, refreshToken)
            val cmd = if (clamped == 0) {
                JSONObject().put("power", false)
            } else {
                JSONObject().put("power", true).put("speed", clamped)
            }
            val payload = JSONObject()
                .put("device_id", deviceId)
                .put("command", cmd)
                .toString()

            repeat(2) { attempt ->
                val req = Request.Builder()
                    .url("$BASE/send_command")
                    .header("x-api-key", apiKey)
                    .header("Authorization", "Bearer $accessToken")
                    .post(payload.toRequestBody(JSON_TYPE))
                    .build()
                client.newCall(req).execute().use { resp ->
                    if (resp.code == 401 && attempt == 0) {
                        accessToken = fetchAccessToken(apiKey, refreshToken)
                        return@repeat
                    }
                    if (!resp.isSuccessful) {
                        throw IllegalStateException("Atomberg HTTP ${resp.code}")
                    }
                    return@runCatching "Gaming Room Fan -> Speed $clamped (OK)"
                }
            }
            throw IllegalStateException("Atomberg auth failed after retry")
        }
    }
}

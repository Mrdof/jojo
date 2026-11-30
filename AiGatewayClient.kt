package com.jojo.security

import android.util.Base64
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.TimeUnit

class AiGatewayClient(
    private val geminiApiKey: String
) {
    private val http = OkHttpClient.Builder()
        .connectTimeout(30, TimeUnit.SECONDS)
        .readTimeout(60, TimeUnit.SECONDS)
        .build()

    private val jsonMedia = "application/json; charset=utf-8".toMediaType()

    suspend fun askGemini(
        prompt: String,
        imageBytes: ByteArray? = null,
        mimeType: String = "image/jpeg"
    ): Result<String> = withContext(Dispatchers.IO) {
        if (geminiApiKey.isBlank()) {
            return@withContext Result.failure(IllegalStateException("GEMINI_API_KEY belum diatur"))
        }
        runCatching {
            val parts = JSONArray().apply {
                if (imageBytes != null && imageBytes.isNotEmpty()) {
                    put(JSONObject().apply {
                        put("inline_data", JSONObject().apply {
                            put("mime_type", mimeType)
                            put("data", Base64.encodeToString(imageBytes, Base64.NO_WRAP))
                        })
                    })
                }
                put(JSONObject().put("text", prompt))
            }

            val payload = JSONObject().put(
                "contents",
                JSONArray().put(JSONObject().put("parts", parts))
            )

            val url = "https://generativelanguage.googleapis.com/v1beta/models/gemini-2.5-flash:generateContent?key=$geminiApiKey"
            val req = Request.Builder()
                .url(url)
                .post(payload.toString().toRequestBody(jsonMedia))
                .build()

            http.newCall(req).execute().use { resp ->
                val body = resp.body?.string().orEmpty()
                if (!resp.isSuccessful) error("Gemini HTTP ${resp.code}: $body")
                val json = JSONObject(body)
                val candidates = json.optJSONArray("candidates") ?: JSONArray()
                val first = candidates.optJSONObject(0)
                val contentParts = first?.optJSONObject("content")?.optJSONArray("parts")
                contentParts?.optJSONObject(0)?.optString("text")
                    ?: error("Respons Gemini kosong")
            }
        }
    }
}

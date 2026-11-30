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

class ClaudeClient(
    private val apiKey: String,
    private val defaultModel: String = "claude-sonnet-4-5"
) {
    private val http = OkHttpClient.Builder()
        .connectTimeout(30, TimeUnit.SECONDS)
        .readTimeout(90, TimeUnit.SECONDS)
        .build()

    private val jsonMedia = "application/json; charset=utf-8".toMediaType()

    suspend fun sendMessage(
        prompt: String,
        imageBytes: ByteArray? = null,
        imageMediaType: String = "image/jpeg",
        systemPrompt: String = DEFAULT_SYSTEM_PROMPT,
        model: String = defaultModel,
        maxTokens: Int = 1200
    ): Result<String> = withContext(Dispatchers.IO) {
        if (apiKey.isBlank()) {
            return@withContext Result.failure(IllegalStateException("CLAUDE_API_KEY belum diisi"))
        }

        runCatching {
            val contentArray = JSONArray()

            if (imageBytes != null && imageBytes.isNotEmpty()) {
                contentArray.put(
                    JSONObject().apply {
                        put("type", "image")
                        put(
                            "source",
                            JSONObject().apply {
                                put("type", "base64")
                                put("media_type", imageMediaType)
                                put("data", Base64.encodeToString(imageBytes, Base64.NO_WRAP))
                            }
                        )
                    }
                )
            }

            contentArray.put(
                JSONObject()
                    .put("type", "text")
                    .put("text", prompt)
            )

            val payload = JSONObject().apply {
                put("model", model)
                put("max_tokens", maxTokens)
                put("system", systemPrompt)
                put(
                    "messages",
                    JSONArray().put(
                        JSONObject()
                            .put("role", "user")
                            .put("content", contentArray)
                    )
                )
            }

            val request = Request.Builder()
                .url("https://api.anthropic.com/v1/messages")
                .addHeader("x-api-key", apiKey)
                .addHeader("anthropic-version", "2023-06-01")
                .addHeader("content-type", "application/json")
                .post(payload.toString().toRequestBody(jsonMedia))
                .build()

            http.newCall(request).execute().use { response ->
                val rawBody = response.body?.string().orEmpty()
                if (!response.isSuccessful) {
                    val errMsg = extractApiError(rawBody) ?: "HTTP ${response.code}"
                    error("Claude gagal ($errMsg)")
                }

                val json = JSONObject(rawBody)
                val blocks = json.optJSONArray("content") ?: JSONArray()
                val textOut = buildString {
                    for (i in 0 until blocks.length()) {
                        val block = blocks.optJSONObject(i)
                        if (block?.optString("type") == "text") {
                            append(block.optString("text"))
                        }
                    }
                }.trim()

                if (textOut.isBlank()) error("Respons teks dari Claude kosong")
                textOut
            }
        }
    }

    private fun extractApiError(rawBody: String): String? {
        return runCatching {
            val obj = JSONObject(rawBody)
            obj.optJSONObject("error")?.optString("message")?.takeIf { it.isNotBlank() }
        }.getOrNull()
    }

    companion object {
        const val DEFAULT_SYSTEM_PROMPT =
            "Kamu adalah Jojo Security Assistant di perangkat Android. " +
            "Berikan analisis teknis, observasi visual/keamanan, dan langkah verifikasi yang jelas, ringkas, dan terstruktur dalam bahasa Indonesia."
    }
}

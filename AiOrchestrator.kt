package com.jojo.security

class AiOrchestrator(
    private val geminiClient: AiGatewayClient,
    private val claudeClient: ClaudeClient
) {
    suspend fun runAnalysis(
        mode: AiMode,
        prompt: String,
        imageBytes: ByteArray? = null,
        mimeType: String = "image/jpeg"
    ): Result<String> {
        return when (mode) {
            AiMode.GEMINI_PLUS_CLAUDE -> {
                val geminiObs = geminiClient.askGemini(
                    prompt = "Observasi detail dan elemen penting dari input berikut:\n$prompt",
                    imageBytes = imageBytes,
                    mimeType = mimeType
                ).getOrElse { return Result.failure(it) }

                val claudeEval = claudeClient.sendMessage(
                    prompt = """
                        Berdasarkan observasi awal berikut, berikan:
                        1. Ringkasan Temuan Utama
                        2. Evaluasi Risiko / Catatan Penting
                        3. Langkah Verifikasi & Tindakan Aman

                        Instruksi pengguna: $prompt
                        Observasi awal:
                        $geminiObs
                    """.trimIndent()
                ).getOrElse { err ->
                    return Result.success(
                        "[Fallback Gemini Saja - Claude gagal: ${err.message}]\n\n=== GEMINI ===\n$geminiObs"
                    )
                }

                Result.success(
                    "=== GEMINI (Observasi) ===\n$geminiObs\n\n=== CLAUDE (Evaluasi & Aksi) ===\n$claudeEval"
                )
            }

            AiMode.CLAUDE_PLUS_GEMINI -> {
                val claudeDraft = claudeClient.sendMessage(
                    prompt = """
                        Susun kerangka analisis dan hipotesis teknis untuk permintaan berikut:
                        $prompt
                    """.trimIndent()
                ).getOrElse { return Result.failure(it) }

                val geminiCheck = geminiClient.askGemini(
                    prompt = """
                        Tinjau kerangka analisis berikut dan periksa detail visual/konteks tambahan:
                        $claudeDraft

                        Permintaan asli: $prompt
                    """.trimIndent(),
                    imageBytes = imageBytes,
                    mimeType = mimeType
                ).getOrElse { err ->
                    return Result.success(
                        "[Fallback Claude Saja - Gemini gagal: ${err.message}]\n\n=== CLAUDE ===\n$claudeDraft"
                    )
                }

                Result.success(
                    "=== CLAUDE (Kerangka Analisis) ===\n$claudeDraft\n\n=== GEMINI (Verifikasi & Detail) ===\n$geminiCheck"
                )
            }

            AiMode.CLAUDE_ONLY -> {
                claudeClient.sendMessage(
                    prompt = prompt,
                    imageBytes = imageBytes,
                    imageMediaType = mimeType
                )
            }

            AiMode.GEMINI_ONLY -> {
                geminiClient.askGemini(
                    prompt = prompt,
                    imageBytes = imageBytes,
                    mimeType = mimeType
                )
            }

            AiMode.SECURITY_AUDIT -> {
                val auditPrompt = """
                    Lakukan audit keamanan ringkas dan terstruktur untuk kasus berikut:
                    $prompt

                    Sertakan poin:
                    - Indikator / elemen mencurigakan atau rawan (jika ada)
                    - Tingkat keparahan (Rendah / Sedang / Tinggi) + alasan
                    - Langkah mitigasi / pemeriksaan aman yang direkomendasikan
                """.trimIndent()

                val visualContext = if (imageBytes != null) {
                    geminiClient.askGemini(
                        prompt = "Sebutkan fakta visual, teks, URL, atau elemen teknis yang tampak pada gambar ini secara objektif.",
                        imageBytes = imageBytes,
                        mimeType = mimeType
                    ).getOrElse { "" }
                } else {
                    ""
                }

                val combinedInput = if (visualContext.isNotBlank()) {
                    "$auditPrompt\n\nKonteks Visual:\n$visualContext"
                } else {
                    auditPrompt
                }

                claudeClient.sendMessage(
                    prompt = combinedInput,
                    systemPrompt = "Kamu adalah analis keamanan defensif yang teliti, jelas, dan fokus pada mitigasi risiko yang aman."
                )
            }
        }
    }
}

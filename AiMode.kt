package com.jojo.security

enum class AiMode(
    val label: String,
    val description: String
) {
    GEMINI_PLUS_CLAUDE(
        label = "Gemini + Claude",
        description = "Gemini observasi awal/visual, Claude evaluasi & rencana aksi"
    ),
    CLAUDE_PLUS_GEMINI(
        label = "Claude + Gemini",
        description = "Claude susun kerangka analisis, Gemini periksa konteks & detail tambahan"
    ),
    CLAUDE_ONLY(
        label = "Claude Saja",
        description = "Analisis mendalam, terstruktur, dan evaluasi risiko oleh Claude"
    ),
    GEMINI_ONLY(
        label = "Gemini Saja",
        description = "Respons cepat dan observasi visual/multimodal oleh Gemini"
    ),
    SECURITY_AUDIT(
        label = "Audit Keamanan",
        description = "Fokus deteksi anomali, permukaan risiko, dan langkah mitigasi aman"
    )
}

fun parseAiMode(input: String, current: AiMode): AiMode {
    val q = input.lowercase()
    return when {
        "audit" in q || "keamanan" in q -> AiMode.SECURITY_AUDIT
        "claude dan gemini" in q || "claude + gemini" in q -> AiMode.CLAUDE_PLUS_GEMINI
        ("gemini" in q && "claude" in q) || "keduanya" in q || "gabungan" in q -> AiMode.GEMINI_PLUS_CLAUDE
        "claude" in q -> AiMode.CLAUDE_ONLY
        "gemini" in q -> AiMode.GEMINI_ONLY
        else -> current
    }
}

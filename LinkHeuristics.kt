package com.jojo.security

data class LinkVerdict(val urls: List<String>, val score: Int, val reasons: List<String>) {
    val level: String
        get() = when {
            score >= 60 -> "BERISIKO TINGGI"
            score >= 30 -> "MENCURIGAKAN"
            else -> "TAMPAK AMAN"
        }
    val risky: Boolean get() = score >= 30
}

object LinkHeuristics {

    private val urlRegex = Regex(
        """(?i)(?:https?://|www\.)[^\s<>"']+|\b(?:bit\.ly|tinyurl\.com|t\.co|goo\.gl|is\.gd|cutt\.ly|rb\.gy|s\.id)/[^\s<>"']+"""
    )
    private val shorteners = setOf("bit.ly", "tinyurl.com", "t.co", "goo.gl", "is.gd", "cutt.ly", "rb.gy", "s.id", "shorturl.at")
    private val badTlds = setOf("zip", "top", "xyz", "click", "tk", "gq", "ml", "ga", "cf", "work", "country", "mov")
    private val baitWords = listOf(
        "login", "verify", "verifikasi", "otp", "password", "sandi", "akun", "bayar",
        "hadiah", "klaim", "undian", "paket", "update", "segera", "blokir"
    )
    private val ipv4 = Regex("""^\d{1,3}(\.\d{1,3}){3}$""")

    fun analyze(text: String): LinkVerdict {
        val urls = urlRegex.findAll(text).map { it.value.trimEnd('.', ',', ')', ';') }.distinct().toList()
        var bestScore = 0
        var bestReasons: List<String> = emptyList()
        for (u in urls) {
            val (score, reasons) = scoreUrl(u)
            if (score >= bestScore) {
                bestScore = score
                bestReasons = reasons
            }
        }
        return LinkVerdict(urls, bestScore.coerceAtMost(100), bestReasons)
    }

    private fun scoreUrl(raw: String): Pair<Int, List<String>> {
        val lower = raw.lowercase()
        val reasons = mutableListOf<String>()
        var score = 0

        if (lower.startsWith("http://")) {
            score += 15; reasons += "Tidak memakai HTTPS"
        }
        val noScheme = lower.removePrefix("https://").removePrefix("http://")
        val authority = noScheme.substringBefore('/').substringBefore('?').substringBefore('#')
        if (authority.contains('@')) {
            score += 30; reasons += "Mengandung '@' yang menyembunyikan tujuan asli"
        }
        val host = authority.substringAfter('@').substringBefore(':')

        if (ipv4.matches(host)) {
            score += 35; reasons += "Memakai alamat IP, bukan nama domain"
        }
        if (host.contains("xn--")) {
            score += 30; reasons += "Domain punycode (bisa menyamar sebagai domain lain)"
        }
        if (host in shorteners) {
            score += 25; reasons += "Tautan dipendekkan, tujuan asli tersembunyi"
        }
        val tld = host.substringAfterLast('.', "")
        if (tld in badTlds) {
            score += 20; reasons += "Ekstensi domain .$tld sering disalahgunakan"
        }
        if (host.split('.').size >= 5) {
            score += 15; reasons += "Terlalu banyak subdomain"
        }
        if (host.count { it == '-' } >= 3) {
            score += 10; reasons += "Banyak tanda hubung pada domain"
        }
        val hits = baitWords.filter { lower.contains(it) }
        if (hits.isNotEmpty()) {
            score += (hits.size * 8).coerceAtMost(24)
            reasons += "Kata pemancing: ${hits.take(4).joinToString(", ")}"
        }
        return score to reasons
    }
}

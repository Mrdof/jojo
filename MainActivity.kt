package com.jojo.security

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Bundle
import android.speech.RecognizerIntent
import android.speech.tts.TextToSpeech
import android.view.View
import android.widget.AdapterView
import android.widget.ArrayAdapter
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.Spinner
import android.widget.TextView
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.util.Locale

class MainActivity : AppCompatActivity(), TextToSpeech.OnInitListener {

    private lateinit var tts: TextToSpeech
    private var ttsReady = false

    // Tab Screens
    private lateinit var screenDashboard: View
    private lateinit var screenRadar: View
    private lateinit var screenScanner: View

    // Nav Tabs
    private lateinit var navHome: LinearLayout
    private lateinit var navRadar: LinearLayout
    private lateinit var navScanCenter: View
    private lateinit var navLinkCheck: LinearLayout
    private lateinit var navVoice: LinearLayout

    // Dashboard Widgets
    private lateinit var tvSecurityScore: TextView
    private lateinit var tvShieldStatus: TextView
    private lateinit var tvThreatsCount: TextView
    private lateinit var tvAlertsCount: TextView
    private lateinit var tvRiskyCount: TextView
    private lateinit var tvDashboardSummary: TextView
    private lateinit var tvStatus: TextView
    private lateinit var tvModeDesc: TextView
    private lateinit var spinnerAiMode: Spinner

    // Radar Widgets
    private lateinit var tvRadarMetric: TextView
    private lateinit var tvRadarEngineBadge: TextView
    private lateinit var tvFeed1Sub: TextView
    private lateinit var tvFeed2Sub: TextView

    // Scanner / Link & AI Command Widgets
    private lateinit var etPrompt: EditText
    private lateinit var tvOutput: TextView
    private lateinit var tvWarnTitle: TextView
    private lateinit var tvWarnDetails: TextView
    private lateinit var btnAnalyzeAi: Button

    private var selectedMediaUri: Uri? = null
    private var selectedMediaIsVideo: Boolean = false
    private var currentAiMode: AiMode = AiMode.GEMINI_PLUS_CLAUDE

    private var mapsAutoEnabled = true
    private var autoTermuxOnOpenEnabled = true
    private var autoTermuxSentForSession = false
    private var autoScanExecutedForSession = false

    private var latestGeo: LiveGeoSnapshot? = null
    private var alertCounter = 14
    private var threatCounter = 0
    private var lastLocalReport: String = ""

    private val aiModes = AiMode.entries.toList()

    private val orchestrator by lazy {
        val gemini = AiGatewayClient(geminiApiKey = BuildConfig.GEMINI_API_KEY)
        val claude = ClaudeClient(apiKey = BuildConfig.CLAUDE_API_KEY)
        AiOrchestrator(geminiClient = gemini, claudeClient = claude)
    }

    private val mapsTracker by lazy {
        MapsLiveTracker(
            context = this,
            onLocationChanged = { snap ->
                val isFirstFix = latestGeo == null
                latestGeo = snap
                val latLon = String.format(Locale.US, "%.5f, %.5f", snap.latitude, snap.longitude)
                tvFeed2Sub.text = "Koordinat Live: $latLon (±${snap.accuracyMeters.toInt()}m)"
                refreshStatusBar()

                // Begitu koordinat pertama didapat dan aplikasi dibuka, kirim konteks lokasi ke Termux otomatis
                if (isFirstFix) {
                    runAutoStartupSuite(triggerTermuxGeo = true)
                }
            },
            onStatusChange = { msg ->
                tvFeed2Sub.text = msg
                updateOutput("> [AUTO-MAPS] $msg")
            }
        )
    }

    private val locationPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { perms ->
        val fineOk = perms[Manifest.permission.ACCESS_FINE_LOCATION] == true
        val coarseOk = perms[Manifest.permission.ACCESS_COARSE_LOCATION] == true
        if (fineOk || coarseOk) {
            mapsAutoEnabled = true
            mapsTracker.startLiveTracking()
        } else {
            mapsAutoEnabled = false
            tvFeed2Sub.text = "Izin lokasi belum diberikan"
        }
        // Tetap jalankan pemindaian otomatis & Termux startup meski lokasi belum diizinkan
        runAutoStartupSuite(triggerTermuxGeo = false)
    }

    private val micPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) startVoiceInput()
        else updateOutput("> Izin mikrofon ditolak.")
    }

    private val voiceLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        if (result.resultCode == RESULT_OK) {
            val spoken = result.data
                ?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)
                ?.firstOrNull()
                .orEmpty()
            if (spoken.isNotBlank()) {
                etPrompt.setText(spoken)
                handleVoiceOrTextCommand(spoken)
            }
        }
    }

    private val pickMediaLauncher = registerForActivityResult(
        ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        if (uri != null) {
            selectedMediaUri = uri
            val mime = contentResolver.getType(uri).orEmpty()
            selectedMediaIsVideo = mime.startsWith("video/")
            val label = if (selectedMediaIsVideo) "Video" else "Foto"
            refreshStatusBar()
            speak("$label berhasil dipilih.")
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        window.statusBarColor = Color.parseColor("#0A0D0C")
        window.navigationBarColor = Color.parseColor("#0A0D0C")

        tts = TextToSpeech(this, this)

        bindViews()
        setupModeSpinner()
        setupNavigation()
        setupActions()

        // Tetap berada di Dashboard Utama (tab 0) tanpa berpindah layar sendiri
        switchTab(0)
        refreshStatusBar()

        // Aktifkan Maps Live otomatis saat aplikasi dibuka
        activateMapsAuto()

        // Jalankan pemindaian awal & sinkronisasi otomatis saat dibuka
        runAutoStartupSuite(triggerTermuxGeo = false)
    }

    override fun onResume() {
        super.onResume()
        if (mapsAutoEnabled) {
            mapsTracker.startLiveTracking()
        }
        refreshStatusBar()
    }

    private fun runAutoStartupSuite(triggerTermuxGeo: Boolean) {
        if (!autoScanExecutedForSession) {
            autoScanExecutedForSession = true
            runQuickSecurityScan(silentVoice = true)
        }

        if (autoTermuxOnOpenEnabled && !autoTermuxSentForSession) {
            val args = if (triggerTermuxGeo && latestGeo != null) {
                autoTermuxSentForSession = true
                arrayOf(
                    "geo",
                    String.format(Locale.US, "%.6f", latestGeo!!.latitude),
                    String.format(Locale.US, "%.6f", latestGeo!!.longitude)
                )
            } else if (!triggerTermuxGeo) {
                autoTermuxSentForSession = true
                arrayOf("status")
            } else {
                return
            }
            triggerTermux(args, silentVoice = true)
        }
    }

    private fun bindViews() {
        screenDashboard = findViewById(R.id.screenDashboard)
        screenRadar = findViewById(R.id.screenRadar)
        screenScanner = findViewById(R.id.screenScanner)

        navHome = findViewById(R.id.navHome)
        navRadar = findViewById(R.id.navRadar)
        navScanCenter = findViewById(R.id.navScanCenter)
        navLinkCheck = findViewById(R.id.navLinkCheck)
        navVoice = findViewById(R.id.navVoice)

        tvSecurityScore = findViewById(R.id.tvSecurityScore)
        tvShieldStatus = findViewById(R.id.tvShieldStatus)
        tvThreatsCount = findViewById(R.id.tvThreatsCount)
        tvAlertsCount = findViewById(R.id.tvAlertsCount)
        tvRiskyCount = findViewById(R.id.tvRiskyCount)
        tvDashboardSummary = findViewById(R.id.tvDashboardSummary)
        tvStatus = findViewById(R.id.tvStatus)
        tvModeDesc = findViewById(R.id.tvModeDesc)
        spinnerAiMode = findViewById(R.id.spinnerAiMode)

        tvRadarMetric = findViewById(R.id.tvRadarMetric)
        tvRadarEngineBadge = findViewById(R.id.tvRadarEngineBadge)
        tvFeed1Sub = findViewById(R.id.tvFeed1Sub)
        tvFeed2Sub = findViewById(R.id.tvFeed2Sub)

        etPrompt = findViewById(R.id.etPrompt)
        tvOutput = findViewById(R.id.tvOutput)
        tvWarnTitle = findViewById(R.id.tvWarnTitle)
        tvWarnDetails = findViewById(R.id.tvWarnDetails)
        btnAnalyzeAi = findViewById(R.id.btnAnalyzeAi)
    }

    private fun setupNavigation() {
        navHome.setOnClickListener { switchTab(0) }
        navRadar.setOnClickListener { switchTab(1) }
        navLinkCheck.setOnClickListener { switchTab(2) }
        navVoice.setOnClickListener { ensureMicAndListen() }

        navScanCenter.setOnClickListener {
            switchTab(1)
            runQuickSecurityScan(silentVoice = false)
        }

        findViewById<Button>(R.id.btnTopScanBanner).setOnClickListener {
            switchTab(1)
            runQuickSecurityScan(silentVoice = false)
        }

        findViewById<View>(R.id.btnRadarBack).setOnClickListener { switchTab(0) }
        findViewById<View>(R.id.btnScannerBack).setOnClickListener { switchTab(0) }
    }

    private fun switchTab(index: Int) {
        screenDashboard.visibility = if (index == 0) View.VISIBLE else View.GONE
        screenRadar.visibility = if (index == 1) View.VISIBLE else View.GONE
        screenScanner.visibility = if (index == 2) View.VISIBLE else View.GONE

        navHome.alpha = if (index == 0) 1.0f else 0.55f
        navRadar.alpha = if (index == 1) 1.0f else 0.55f
        navLinkCheck.alpha = if (index == 2) 1.0f else 0.55f
    }

    private fun setupActions() {
        btnAnalyzeAi.setOnClickListener {
            val rawInput = etPrompt.text.toString().trim()
            val detectedMode = parseAiMode(rawInput, currentAiMode)
            if (detectedMode != currentAiMode) selectSpinnerMode(detectedMode)
            val instruction = rawInput.ifBlank {
                "Periksa keamanan tautan, pesan, atau konteks media yang dilampirkan."
            }
            val local = LinkHeuristics.analyze(rawInput)
            lastLocalReport = ""
            val toAi = if (local.urls.isNotEmpty()) {
                val lines = local.reasons.joinToString("\n") { "• $it" }
                    .ifBlank { "• Tidak ada indikator mencurigakan" }
                lastLocalReport = "Pemeriksaan lokal: ${local.level} (${local.score}/100)\n$lines"
                tvWarnTitle.text = "Pemeriksaan lokal: ${local.level}"
                tvWarnDetails.text = lines
                addRecentScan(
                    local.urls.first(),
                    "${local.level} • pemeriksaan lokal",
                    Color.parseColor(if (local.risky) "#FF5A5F" else "#2EE69D")
                )
                instruction + "\n\n[Hasil heuristik lokal]\n" + lastLocalReport
            } else {
                instruction
            }
            runSelectedAiAnalysis(toAi)
        }

        findViewById<Button>(R.id.btnPickMedia).setOnClickListener {
            pickMediaLauncher.launch(
                PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageAndVideo)
            )
        }

        findViewById<Button>(R.id.btnRunTermux).setOnClickListener {
            val geoArgs = latestGeo?.let {
                arrayOf("geo", String.format(Locale.US, "%.6f", it.latitude), String.format(Locale.US, "%.6f", it.longitude))
            } ?: arrayOf("status")
            triggerTermux(geoArgs, silentVoice = false)
        }

        findViewById<Button>(R.id.btnOpenMaps).setOnClickListener {
            openInGoogleMaps()
        }

        findViewById<Button>(R.id.btnViewFullAnalytics).setOnClickListener {
            etPrompt.requestFocus()
        }

        findViewById<Button>(R.id.btnBlockOrReset).setOnClickListener {
            selectedMediaUri = null
            selectedMediaIsVideo = false
            etPrompt.setText("")
            tvWarnTitle.text = "Status Perlindungan Aktif"
            tvWarnDetails.text = "• Tidak ada ancaman tertunda\n• Input dan media telah dibersihkan\n• Siap memindai target baru"
            refreshStatusBar()
            speak("Input dibersihkan.")
        }
    }

    private fun runQuickSecurityScan(silentVoice: Boolean) {
        if (!silentVoice) speak("Memulai pemindaian real-time Jojo.")

        val report = DeviceAuditor.run(this)
        val termuxReady = TermuxBridge.isTermuxInstalled(this)
        val geoReady = latestGeo != null
        alertCounter = report.alerts
        threatCounter = report.threats

        tvSecurityScore.text = report.score.toString()
        tvThreatsCount.text = String.format(Locale.US, "%02d", report.threats)
        tvAlertsCount.text = String.format(Locale.US, "%02d", report.alerts)
        tvRiskyCount.text = String.format(Locale.US, "%02d", report.riskyApps.size)
        tvRadarMetric.text = "${report.passed}/${report.total}"
        findViewById<RadarView>(R.id.radarView).progress =
            if (report.total == 0) 0f else report.passed.toFloat() / report.total

        tvShieldStatus.text = when {
            report.threats > 0 -> "Waspada"
            report.alerts > 0 -> "Perlu dicek"
            else -> "Aman"
        }
        findViewById<TextView>(R.id.tvWelcomeSub).text = when {
            report.threats > 0 -> "${report.threats} masalah penting ditemukan di perangkat"
            report.alerts > 0 -> "${report.alerts} pengaturan perlu diperbaiki"
            else -> "Perangkat Anda lolos semua pemeriksaan"
        }
        findViewById<TextView>(R.id.tvNodeApps).text = "Aplikasi berisiko: ${report.riskyApps.size}"
        findViewById<TextView>(R.id.tvNodeSettings).text = "Pengaturan lemah: ${report.threats + report.alerts}"
        findViewById<TextView>(R.id.tvNodeNet).text = "Jaringan: ${report.networkLabel}"

        val firstIssue = report.failed.firstOrNull()
        tvFeed1Sub.text = firstIssue?.let { "Temuan: ${it.label}" }
            ?: "Semua pemeriksaan lolos • Termux: ${if (termuxReady) "Siap" else "N/A"}"
        tvDashboardSummary.text =
            "Skor ${report.score}/100 (${report.passed} dari ${report.total} pemeriksaan lolos). " +
                "Engine ${currentAiMode.label} siap, Maps Live ${if (geoReady) "aktif" else "menunggu izin"}."

        val log = report.checks.joinToString("\n") {
            val mark = if (it.passed) "[OK]  " else "[GAGAL]"
            val d = if (it.detail.isNotBlank()) " (${it.detail})" else ""
            "$mark ${it.label}$d"
        }
        val riskyLine = if (report.riskyApps.isEmpty()) "" else "\n\nAplikasi berizin sensitif: ${report.riskyApps.take(8).joinToString(", ")}"
        updateOutput("> Audit perangkat nyata\n$log$riskyLine")
    }

    private fun setupModeSpinner() {
        val adapter = ArrayAdapter(
            this,
            R.layout.item_spinner_selected,
            aiModes.map { it.label }
        ).apply {
            setDropDownViewResource(R.layout.item_spinner_dropdown)
        }
        spinnerAiMode.adapter = adapter

        spinnerAiMode.onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
            override fun onItemSelected(parent: AdapterView<*>?, view: View?, position: Int, id: Long) {
                currentAiMode = aiModes[position]
                tvModeDesc.text = currentAiMode.description
                tvRadarEngineBadge.text = "${currentAiMode.label}\nTermux Bridge"
                refreshStatusBar()
            }

            override fun onNothingSelected(parent: AdapterView<*>?) = Unit
        }
    }

    private fun selectSpinnerMode(mode: AiMode) {
        val index = aiModes.indexOf(mode)
        if (index >= 0) {
            currentAiMode = mode
            spinnerAiMode.setSelection(index)
            tvModeDesc.text = mode.description
        }
    }

    private fun refreshStatusBar() {
        val termuxState = if (TermuxBridge.isTermuxInstalled(this)) "Termux OK" else "Termux N/A"
        val mediaNote = when {
            selectedMediaUri == null -> "No Media"
            selectedMediaIsVideo -> "Video Ready"
            else -> "Photo Ready"
        }
        val geoNote = latestGeo?.let {
            "GPS ${String.format(Locale.US, "%.4f,%.4f", it.latitude, it.longitude)}"
        } ?: "GPS Wait"

        tvStatus.text = "AUTO-ON | ${currentAiMode.label} | $termuxState | $mediaNote | $geoNote"
    }

    private fun activateMapsAuto() {
        mapsAutoEnabled = true
        val fineGranted = ContextCompat.checkSelfPermission(
            this, Manifest.permission.ACCESS_FINE_LOCATION
        ) == PackageManager.PERMISSION_GRANTED
        val coarseGranted = ContextCompat.checkSelfPermission(
            this, Manifest.permission.ACCESS_COARSE_LOCATION
        ) == PackageManager.PERMISSION_GRANTED

        if (fineGranted || coarseGranted) {
            mapsTracker.startLiveTracking()
        } else {
            locationPermissionLauncher.launch(
                arrayOf(
                    Manifest.permission.ACCESS_FINE_LOCATION,
                    Manifest.permission.ACCESS_COARSE_LOCATION
                )
            )
        }
    }

    private fun openInGoogleMaps() {
        val snap = latestGeo
        if (snap == null) {
            activateMapsAuto()
            return
        }
        val uri = Uri.parse(
            "geo:${snap.latitude},${snap.longitude}?q=${snap.latitude},${snap.longitude}(Jojo+Live+Pin)"
        )
        val intent = Intent(Intent.ACTION_VIEW, uri)
        runCatching { startActivity(intent) }
            .onFailure { updateOutput("> [MAPS] Tidak ada aplikasi peta terpasang.") }
    }

    override fun onInit(status: Int) {
        if (status == TextToSpeech.SUCCESS) {
            val res = tts.setLanguage(Locale("id", "ID"))
            ttsReady = res != TextToSpeech.LANG_MISSING_DATA && res != TextToSpeech.LANG_NOT_SUPPORTED
        }
    }

    private fun speak(text: String) {
        if (ttsReady) {
            tts.speak(text.take(300), TextToSpeech.QUEUE_FLUSH, null, "jojo_tts")
        }
    }

    private fun updateOutput(text: String) {
        tvOutput.text = text
    }

    private fun ensureMicAndListen() {
        val granted = ContextCompat.checkSelfPermission(
            this, Manifest.permission.RECORD_AUDIO
        ) == PackageManager.PERMISSION_GRANTED

        if (granted) startVoiceInput()
        else micPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
    }

    private fun startVoiceInput() {
        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, "id-ID")
            putExtra(RecognizerIntent.EXTRA_PROMPT, "Katakan perintah untuk Jojo...")
        }
        voiceLauncher.launch(intent)
    }

    private fun handleVoiceOrTextCommand(command: String) {
        val lower = command.lowercase(Locale.ROOT)
        val detectedMode = parseAiMode(lower, currentAiMode)
        if (detectedMode != currentAiMode) selectSpinnerMode(detectedMode)

        when {
            "radar" in lower || "scan" in lower || "pindai" in lower -> {
                switchTab(1)
                runQuickSecurityScan(silentVoice = false)
            }
            "buka maps" in lower || "peta" in lower -> openInGoogleMaps()
            "maps" in lower || "lokasi" in lower -> activateMapsAuto()
            "termux" in lower -> {
                val args = if ("jaringan" in lower || "network" in lower) arrayOf("netcheck") else arrayOf("status")
                triggerTermux(args, silentVoice = false)
            }
            "pilih" in lower && ("foto" in lower || "video" in lower || "gambar" in lower) -> {
                switchTab(2)
                pickMediaLauncher.launch(
                    PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageAndVideo)
                )
            }
            else -> {
                switchTab(2)
                runSelectedAiAnalysis(command)
            }
        }
    }

    private fun runSelectedAiAnalysis(instruction: String) {
        if (mapsAutoEnabled && latestGeo == null) activateMapsAuto()

        val enrichedInstruction = if (mapsAutoEnabled && latestGeo != null) {
            "$instruction\n\n[Data Lokasi Langsung]\n${latestGeo!!.toPromptContext()}"
        } else {
            instruction
        }

        btnAnalyzeAi.isEnabled = false
        tvWarnTitle.text = "Menganalisis dengan ${currentAiMode.label}..."
        updateOutput("> Menjalankan ${currentAiMode.label}...")
        speak("Memproses dengan mode ${currentAiMode.label}.")

        lifecycleScope.launch {
            try {
                val imageBytes = selectedMediaUri?.let { uri ->
                    extractImageBytesForAi(uri, selectedMediaIsVideo)
                }

                val result = orchestrator.runAnalysis(
                    mode = currentAiMode,
                    prompt = enrichedInstruction,
                    imageBytes = imageBytes,
                    mimeType = "image/jpeg"
                )

                result.onSuccess { report ->
                    tvWarnTitle.text = "Hasil Analisis (${currentAiMode.label})"
                    val previewLines = report.lines().filter { it.isNotBlank() }.take(3).joinToString("\n• ", prefix = "• ")
                    tvWarnDetails.text = previewLines.ifBlank { "• Analisis selesai tanpa anomali kritis" }
                    tvDashboardSummary.text = report.take(180)
                    updateOutput(report)
                    val lower = report.lowercase()
                    val risky = listOf("phishing", "berbahaya", "bahaya", "mencurigakan", "malware")
                        .any { lower.contains(it) }
                    addRecentScan(
                        instruction,
                        if (risky) "Terdeteksi berisiko • ${currentAiMode.label}" else "Tidak ada ancaman • ${currentAiMode.label}",
                        Color.parseColor(if (risky) "#FF5A5F" else "#2EE69D")
                    )
                    speak("Analisis ${currentAiMode.label} selesai.")
                }.onFailure { err ->
                    tvWarnTitle.text = "Pemeriksaan Perlu Perhatian"
                    tvWarnDetails.text = "• ${err.message ?: "Gagal menghubungi layanan AI"}" +
                        (if (lastLocalReport.isNotBlank()) "\n\n$lastLocalReport" else "")
                    updateOutput("> Gagal (${currentAiMode.label}): ${err.message}")
                    addRecentScan(instruction, "Gagal diperiksa • ${currentAiMode.label}", Color.parseColor("#F5C451"))
                    speak("Terjadi kesalahan saat analisis.")
                }
            } finally {
                btnAnalyzeAi.isEnabled = true
            }
        }
    }


    private fun addRecentScan(title: String, subtitle: String, dotColor: Int) {
        val container = findViewById<LinearLayout>(R.id.recentScansContainer)
        findViewById<TextView>(R.id.tvRecentEmpty)?.visibility = View.GONE
        val density = resources.displayMetrics.density
        fun dp(v: Int) = (v * density).toInt()

        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = android.view.Gravity.CENTER_VERTICAL
            setPadding(dp(12), dp(10), dp(12), dp(10))
            background = ContextCompat.getDrawable(this@MainActivity, R.drawable.bg_cyber_card)
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = dp(8) }
        }
        val dot = View(this).apply {
            setBackgroundColor(dotColor)
            layoutParams = LinearLayout.LayoutParams(dp(8), dp(8)).apply { marginEnd = dp(10) }
        }
        val texts = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        texts.addView(TextView(this).apply {
            text = title.lineSequence().firstOrNull().orEmpty().take(48).ifBlank { "Pemindaian media" }
            setTextColor(Color.parseColor("#F4F8F6"))
            textSize = 12f
        })
        texts.addView(TextView(this).apply {
            text = subtitle
            setTextColor(Color.parseColor("#9AA8A3"))
            textSize = 11f
        })
        row.addView(dot)
        row.addView(texts)
        container.addView(row, 0)
        while (container.childCount > 6) container.removeViewAt(container.childCount - 1)
    }

    private suspend fun extractImageBytesForAi(uri: Uri, isVideo: Boolean): ByteArray? =
        withContext(Dispatchers.IO) {
            runCatching {
                val bitmap: Bitmap? = if (isVideo) {
                    val retriever = MediaMetadataRetriever()
                    try {
                        retriever.setDataSource(this@MainActivity, uri)
                        retriever.getFrameAtTime(1_000_000L, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
                    } finally {
                        retriever.release()
                    }
                } else {
                    contentResolver.openInputStream(uri)?.use { stream ->
                        BitmapFactory.decodeStream(stream)
                    }
                }

                bitmap?.let { bmp ->
                    val scaled = scaleDownIfNeeded(bmp, maxSide = 1280)
                    val out = ByteArrayOutputStream()
                    scaled.compress(Bitmap.CompressFormat.JPEG, 82, out)
                    out.toByteArray()
                }
            }.getOrNull()
        }

    private fun scaleDownIfNeeded(bitmap: Bitmap, maxSide: Int): Bitmap {
        val w = bitmap.width
        val h = bitmap.height
        if (w <= maxSide && h <= maxSide) return bitmap
        val ratio = maxSide.toFloat() / maxOf(w, h)
        return Bitmap.createScaledBitmap(
            bitmap,
            (w * ratio).toInt().coerceAtLeast(1),
            (h * ratio).toInt().coerceAtLeast(1),
            true
        )
    }

    private fun triggerTermux(args: Array<String>, silentVoice: Boolean = false) {
        val res = TermuxBridge.runScript(context = this, args = args)
        res.onSuccess { msg ->
            tvFeed1Sub.text = "Termux Auto: ${args.joinToString(" ")} terkirim"
            updateOutput("> $msg")
            if (!silentVoice) speak("Perintah dikirim ke Termux.")
        }.onFailure { err ->
            updateOutput("> Termux gagal: ${err.message}")
            if (!silentVoice) speak("Termux belum siap atau belum terpasang.")
        }
    }

    override fun onDestroy() {
        mapsTracker.stopLiveTracking()
        if (::tts.isInitialized) {
            tts.stop()
            tts.shutdown()
        }
        super.onDestroy()
    }
}

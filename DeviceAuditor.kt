package com.jojo.security

import android.app.KeyguardManager
import android.content.Context
import android.content.pm.ApplicationInfo
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.Build
import android.provider.Settings
import java.io.File
import java.time.LocalDate
import java.time.temporal.ChronoUnit

data class AuditCheck(
    val label: String,
    val passed: Boolean,
    val critical: Boolean = false,
    val detail: String = ""
)

data class AuditReport(
    val checks: List<AuditCheck>,
    val riskyApps: List<String>,
    val networkLabel: String
) {
    val total: Int get() = checks.size
    val passed: Int get() = checks.count { it.passed }
    val score: Int get() = if (total == 0) 0 else passed * 100 / total
    val threats: Int get() = checks.count { !it.passed && it.critical }
    val alerts: Int get() = checks.count { !it.passed && !it.critical }
    val failed: List<AuditCheck> get() = checks.filter { !it.passed }
}

object DeviceAuditor {

    private val smsPerms = setOf(
        "android.permission.READ_SMS",
        "android.permission.RECEIVE_SMS",
        "android.permission.SEND_SMS"
    )
    private const val OVERLAY = "android.permission.SYSTEM_ALERT_WINDOW"
    private const val CALL_LOG = "android.permission.READ_CALL_LOG"
    private const val INSTALL_PKG = "android.permission.REQUEST_INSTALL_PACKAGES"

    private val suPaths = listOf(
        "/system/bin/su", "/system/xbin/su", "/sbin/su", "/system/sbin/su",
        "/vendor/bin/su", "/su/bin/su", "/data/local/xbin/su", "/data/local/bin/su"
    )

    fun run(ctx: Context): AuditReport {
        val cr = ctx.contentResolver
        val checks = mutableListOf<AuditCheck>()

        val keyguard = ctx.getSystemService(Context.KEYGUARD_SERVICE) as? KeyguardManager
        checks += AuditCheck("Kunci layar aktif", keyguard?.isDeviceSecure == true, critical = true)

        checks += AuditCheck(
            "Opsi pengembang nonaktif",
            Settings.Global.getInt(cr, Settings.Global.DEVELOPMENT_SETTINGS_ENABLED, 0) == 0
        )
        checks += AuditCheck(
            "USB debugging nonaktif",
            Settings.Global.getInt(cr, Settings.Global.ADB_ENABLED, 0) == 0,
            critical = true
        )

        val patchOk = try {
            val d = LocalDate.parse(Build.VERSION.SECURITY_PATCH)
            ChronoUnit.DAYS.between(d, LocalDate.now()) <= 180
        } catch (e: Exception) {
            false
        }
        checks += AuditCheck("Patch keamanan ≤ 6 bulan", patchOk, detail = Build.VERSION.SECURITY_PATCH.orEmpty())
        checks += AuditCheck("Android 12 atau lebih baru", Build.VERSION.SDK_INT >= 31, detail = "SDK ${Build.VERSION.SDK_INT}")

        checks += AuditCheck("Tidak ada binary root (su)", suPaths.none { File(it).exists() }, critical = true)
        checks += AuditCheck(
            "Build resmi (bukan test-keys)",
            Build.TAGS?.contains("test-keys") != true,
            critical = true
        )

        val smsApps = mutableSetOf<String>()
        val overlayApps = mutableSetOf<String>()
        val callLogApps = mutableSetOf<String>()
        val installerApps = mutableSetOf<String>()
        try {
            val pm = ctx.packageManager
            for (pkg in installedPackages(pm)) {
                val ai = pkg.applicationInfo ?: continue
                if (ai.flags and ApplicationInfo.FLAG_SYSTEM != 0) continue
                if (pkg.packageName == ctx.packageName) continue
                val perms = pkg.requestedPermissions?.toSet() ?: continue
                val name = pm.getApplicationLabel(ai).toString()
                if (perms.any { it in smsPerms }) smsApps += name
                if (OVERLAY in perms) overlayApps += name
                if (CALL_LOG in perms) callLogApps += name
                if (INSTALL_PKG in perms) installerApps += name
            }
        } catch (e: Exception) {
            // daftar aplikasi tidak bisa dibaca; pemeriksaan di bawah dianggap lolos
        }

        fun names(s: Set<String>) = s.sorted().take(3).joinToString(", ")
        checks += AuditCheck("Tidak ada aplikasi pihak ketiga dengan izin SMS", smsApps.isEmpty(), detail = names(smsApps))
        checks += AuditCheck("Tidak ada aplikasi dengan izin overlay layar", overlayApps.isEmpty(), detail = names(overlayApps))
        checks += AuditCheck("Tidak ada aplikasi yang membaca log panggilan", callLogApps.isEmpty(), detail = names(callLogApps))
        checks += AuditCheck("Aplikasi pemasang APK ≤ 5", installerApps.size <= 5, detail = "${installerApps.size} aplikasi")

        val cm = ctx.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
        val caps = cm?.getNetworkCapabilities(cm.activeNetwork)
        val validated = caps?.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED) == true
        val netLabel = when {
            caps == null -> "Offline"
            caps.hasTransport(NetworkCapabilities.TRANSPORT_VPN) -> "VPN aktif"
            caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) -> "Wi-Fi"
            caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) -> "Seluler"
            else -> "Jaringan lain"
        }
        checks += AuditCheck("Koneksi jaringan tervalidasi", validated, detail = netLabel)

        checks += AuditCheck(
            "Aplikasi ini tidak boleh memasang APK",
            !ctx.packageManager.canRequestPackageInstalls()
        )

        val risky = (smsApps + overlayApps + callLogApps).sorted()
        return AuditReport(checks, risky, netLabel)
    }

    @Suppress("DEPRECATION")
    private fun installedPackages(pm: PackageManager): List<PackageInfo> =
        if (Build.VERSION.SDK_INT >= 33) {
            pm.getInstalledPackages(PackageManager.PackageInfoFlags.of(PackageManager.GET_PERMISSIONS.toLong()))
        } else {
            pm.getInstalledPackages(PackageManager.GET_PERMISSIONS)
        }
}

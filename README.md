# Jojo Security Toolkit v0.6 (Auto-Run On Open)

Aplikasi langsung menjalankan inisialisasi otomatis saat dibuka tanpa memaksa keluar-masuk aplikasi atau berpindah tab secara tiba-tiba:
1. **Maps Live Auto-Start**: Memulai pelacakan lokasi GPS/Network otomatis saat `onCreate()` dan `onResume()`.
2. **Quick Security Scan Otomatis**: Menghitung skor keamanan & status sensor awal begitu dibuka.
3. **Termux Auto-Sync via `RunCommandService`**: Mengirim perintah latar belakang ke Termux (`jojo_runner.sh`) tanpa harus membuka jendela terminal Termux secara manual.

## v0.6
- Audit perangkat nyata (13 pemeriksaan): kunci layar, USB debugging, patch keamanan, root, izin SMS/overlay/log panggilan, jaringan, dll. Skor, radar, dan hitungan dashboard kini dihitung dari hasil ini.
- Pemeriksa tautan offline (heuristik) yang bekerja tanpa API key.
- Daftar Recent Scans dan tombol SCAN segitiga.

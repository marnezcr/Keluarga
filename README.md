# Jaga Keluarga

Satu APK, dua mode: **Orang Tua** dan **Anak**.

## Fitur
- Lokasi anak realtime di peta, jejak 24 jam, buka di Google Maps
- Kunci / buka kunci HP dari jauh, jam tidur otomatis
- Beberapa zona bernama (Rumah, Sekolah, dst., maks. 8) dengan peringatan "tiba" dan "berangkat"
- Alarm cari HP, kirim pesan
- Baterai, status online, lama pemakaian aplikasi
- Tombol **Saya sudah sampai** dan **SOS** di HP anak
- **Minta tambahan waktu**: anak menekan tombol (juga ada di layar kunci), orang tua memilih +15 menit, +30 menit, atau Tolak
- Peringatan: baterai lemah, admin dimatikan, GPS dimatikan, dan **HP tidak aktif lebih dari 30 menit** (diperiksa dari HP orang tua)

Tidak membaca chat, SMS, foto, mikrofon, atau kamera. HP anak selalu menampilkan notifikasi.

## Alur
- **Supabase**: akun, pemasangan, status kunci, perintah, riwayat, peringatan. Tabel tertutup; akses hanya lewat fungsi yang memeriksa pemilik.
- **HiveMQ**: jalur cepat. Lokasi live dan "sinyal bangunkan", dienkripsi AES-256-GCM dengan kunci unik per anak.
- Perintah kunci tidak dibawa MQTT, jadi tidak bisa dipalsukan lewat broker. Bila MQTT mati, aplikasi tetap sinkron lewat Supabase tiap ~20 detik.

## 1. Supabase
1. Buat project di supabase.com.
2. **SQL Editor** > tempel seluruh `supabase/schema.sql` > Run.
3. **Authentication** > pengaturan Sign In / Providers:
   - aktifkan **Allow anonymous sign-ins** (untuk HP anak)
   - provider Email: matikan **Confirm email**
4. Salin **Project URL** dan **anon / publishable key** (Project Settings > API). Jangan pakai service_role / secret key.

## 2. HiveMQ Cloud
1. Buat cluster gratis di console.hivemq.cloud.
2. **Access Management**: buat username + password dengan izin Publish and Subscribe.
3. Salin host cluster, contoh `abc123.s1.eu.hivemq.cloud` (tanpa `ssl://` dan tanpa port).

## 3. GitHub
1. Buat repository **Private**, upload **isi** ZIP ini (termasuk folder tersembunyi `.github`).
2. **Settings > Secrets and variables > Actions > New repository secret**:

| Nama | Isi |
|---|---|
| `SUPABASE_URL` | https://xxxx.supabase.co |
| `SUPABASE_ANON_KEY` | anon / publishable key |
| `MQTT_HOST` | t0ce5901.ala.asia-southeast1.emqxsl.com |
| `MQTT_USER` | keluarga |
| `MQTT_PASS` | 12345678 |

3. Tab **Actions** > **Build APK** > **Run workflow**.
4. Setelah hijau, unduh artifact **JagaKeluarga-apk**, ekstrak, instal di kedua HP.
   (Run pertama saat upload akan gagal bila secrets belum diisi; jalankan ulang.)

## 4. Pemakaian
1. HP orang tua: **Saya Orang Tua** > Daftar > **Hubungkan HP anak** (muncul kode, berlaku 10 menit).
2. HP anak: **Ini HP Anak** > baca persetujuan > isi nama dan kode.
3. HP anak: aktifkan izin nomor 1 sampai 6 sampai semua ✅.
4. Orang tua: buka nama anak; atur zona di 📍, jam tidur dan nomor telepon di ⚙️. Zona dibuat di posisi anak saat ini, jadi tambahkan saat anak sedang berada di rumah atau sekolah.

Android 13+ bisa memblokir izin untuk APK di luar Play Store ("Setelan dibatasi"):
Pengaturan > Aplikasi > Jaga Keluarga > menu ⋮ > **Izinkan setelan terbatas**.

Xiaomi / Oppo / Vivo / Realme: aktifkan juga **Mulai otomatis (Autostart)** dan baterai "Tanpa batasan".
Di Xiaomi, izinkan juga "Tampilkan jendela pop-up saat berjalan di latar belakang".

## Memperbarui dari versi 1.0
Jalankan ulang seluruh `supabase/schema.sql` (aman; kolom zona lama diganti daftar zona, jadi atur ulang zonanya), lalu build dan instal APK baru. Tanda tangan sama, jadi instal biasa menimpa yang lama.

## Batasan
- Peringatan "HP tidak aktif" hanya muncul bila HP orang tua menyala, online, dan aplikasinya berjalan.
- Kunci memakai kunci layar Android ditambah layar penutup. Anak yang paham pengaturan masih bisa mengakalinya
  (paksa berhenti, mematikan admin, safe mode). Admin dimatikan akan memicu peringatan; paksa berhenti hanya terlihat sebagai "Offline".
- Selama layar penutup tampil, tombol telepon memberi jeda 45 detik; penutup juga disembunyikan saat ada panggilan.
- Layanan menahan CPU agar responsif, jadi baterai HP anak lebih boros.
- Peringatan ke orang tua diperiksa tiap ~30 detik (bukan push FCM) dan bisa tertunda saat HP orang tua tidur.
- Data internet harus aktif; perintah menunggu sampai HP anak online.
- `signing.keystore` adalah kunci tanda tangan agar APK baru bisa menimpa yang lama. Karena itu repo harus Private.
- Pakai hanya untuk anak di bawah pengasuhan Anda, dengan sepengetahuannya.

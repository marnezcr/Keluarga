# NESTLY

Satu APK, dua mode: **Orang Tua** dan **Anak**.

## Fitur
- Lokasi anak hampir realtime di peta, jejak 24 jam, buka di Google Maps
- Kunci / buka kunci HP dari jauh, jam tidur otomatis
- Beberapa zona bernama (Rumah, Sekolah, dst., maks. 8) dengan peringatan "tiba" dan "berangkat"
- Alarm cari HP, kirim pesan
- Baterai, status online, lama pemakaian aplikasi
- Tombol **Saya sudah sampai** dan **SOS** di HP anak
- **Minta tambahan waktu**: anak menekan tombol (juga ada di layar kunci), orang tua memilih +15 menit, +30 menit, atau Tolak
- Peringatan: baterai lemah, admin dimatikan, GPS dimatikan, dan **HP tidak aktif lebih dari 30 menit** (diperiksa dari HP orang tua)

Tidak membaca chat, SMS, foto, mikrofon, atau kamera. HP anak selalu menampilkan notifikasi.

## Alur (hanya Supabase)
- **Supabase** mengurus semuanya: akun, pemasangan, keluarga, lokasi, status kunci, perintah, riwayat, dan peringatan. Tabel tertutup; akses hanya lewat fungsi yang memeriksa pemilik/keluarga.
- **HP orang tua** mengambil data tiap ~4 detik selama layar anak dibuka (fungsi `watch_device`). Setiap pengambilan juga menandai "sedang dilihat" selama 20 detik.
- **HP anak** melapor tiap ~20 detik. Begitu membaca penanda "sedang dilihat", ia melapor tiap ~5 detik dan GPS dirapatkan; kembali ke ~20 detik sekitar 30 detik setelah orang tua menutup layar.
- **Keluarga**: banyak orang tua bisa tergabung di satu keluarga (undang lewat QR/kode); banyak keluarga bisa memakai satu project Supabase dengan data terpisah. Keluarga lain cukup memasang APK dan mendaftar.
- Tidak ada broker MQTT/EMQX, JWT khusus, hook token, maupun kunci enkripsi per anak. Lalu lintas ke Supabase memakai HTTPS.

## 1. Supabase
1. Buat project di supabase.com.
2. **SQL Editor** > tempel seluruh `supabase/schema.sql` > Run (sejak v1.10 ini juga membuat bucket Storage privat **media** untuk foto/rekaman suara).
3. **Authentication** > pengaturan Sign In / Providers:
   - aktifkan **Allow anonymous sign-ins** (untuk HP anak; bila mati, HP anak menampilkan "Gagal menyiapkan kode ... Anonymous sign-ins are disabled")
   - provider Email: biarkan **Confirm email** menyala (aktivasi lewat kode di email)
4. **Email untuk kode aktivasi** (wajib, kalau tidak pendaftar tidak menerima email):
   - Email bawaan Supabase hanya 2 email per jam dan hanya ke anggota tim, jadi pasang **SMTP kustom**: **Authentication > Emails > SMTP Settings** (mis. Resend, Brevo, atau SMTP Gmail dengan sandi aplikasi).
   - Setelah itu naikkan batas di **Authentication > Rate Limits > Rate limit for sending emails** (mis. 100 per jam).
   - **Authentication > Emails > Templates > Confirm sign up**: ubah isi agar memuat kode, bukan tautan, misalnya:
     - Subject: `Kode aktivasi NESTLY`
     - Body: `<p>Kode aktivasi Anda:</p><h2>{{ .Token }}</h2><p>Berlaku 1 jam. Abaikan email ini bila Anda tidak mendaftar.</p>`
   - Kode berupa 6 digit angka (bawaan Supabase; ini yang terpendek).
5. Salin **Project URL** dan **anon / publishable key** (Project Settings > API). Jangan pakai service_role / secret key.

Selesai. Tidak perlu hook, EMQX, atau pengaturan lain. Bila Confirm email dimatikan, aplikasi tetap jalan: pendaftar langsung masuk tanpa kode (tidak disarankan, siapa saja bisa memakai email milik orang lain).

## 2. GitHub
1. Buat repository **Private**, upload **isi** ZIP ini (termasuk folder tersembunyi `.github`).
2. **Settings > Secrets and variables > Actions > New repository secret**:

| Nama | Isi |
|---|---|
| `SUPABASE_URL` | https://xxxx.supabase.co |
| `SUPABASE_ANON_KEY` | anon / publishable key |

3. Tab **Actions** > **Build APK** > **Run workflow**.
4. Setelah hijau, unduh artifact **NESTLY-apk**, ekstrak, instal di kedua HP.
   (Run pertama saat upload akan gagal bila secrets belum diisi; jalankan ulang.)

## 3. Keluarga lain memakai layanan ini
Bagikan APK yang sama. Mereka cukup memasang, memilih **Saya Orang Tua**, lalu **Daftar**. Datanya terpisah dari keluarga lain, dan tidak ada yang perlu mereka atur di Supabase.

## 4. Pemakaian
1. HP orang tua: **Saya Orang Tua** > Daftar. Kode 6 digit dikirim ke email; masukkan di layar **Aktivasi akun**, lalu akun aktif dan langsung masuk. (Sudah punya akun: Masuk.) Orang tua lain (ayah/ibu) memasang APK yang sama, daftar, lalu **Keluarga > Gabung ke keluarga lain** (scan QR / kode dari **Keluarga > Undang orang tua lain**). Semua anggota melihat anak yang sama.
2. HP anak: **Ini HP Anak** > baca persetujuan > centang. **QR dan kode 8 karakter langsung tampil** (berlaku 10 menit, diperbarui otomatis).
3. HP orang tua: **+ Tambah anak** > **Scan QR dari HP anak** (atau **Masukkan kode**) > isi nama anak > Tambah.
   HP anak otomatis berpindah ke layar izin begitu terhubung.
4. HP anak: aktifkan izin nomor 1 sampai 6 sampai semua ✅.
5. Orang tua: buka nama anak; atur zona di 📍, jam tidur di ⚙️. Zona dibuat di posisi anak saat ini, jadi tambahkan saat anak sedang berada di rumah atau sekolah.

Scan QR memakai pemindai Google (Google Play Services), tanpa izin kamera. Bila HP orang tua tidak punya Play Services, pakai **Masukkan kode**.

Android 13+ bisa memblokir izin untuk APK di luar Play Store ("Setelan dibatasi"):
Pengaturan > Aplikasi > NESTLY > menu ⋮ > **Izinkan setelan terbatas**.

Xiaomi / Oppo / Vivo / Realme: aktifkan juga **Mulai otomatis (Autostart)** dan baterai "Tanpa batasan".
Di Xiaomi, izinkan juga "Tampilkan jendela pop-up saat berjalan di latar belakang".

## 5. Kunci permanen HP anak (Device Owner lewat QR)
Agar aplikasi tidak bisa dihentikan paksa, dicopot, atau di-reset dari Pengaturan. Hanya bisa dipasang saat setup awal HP (setelah reset pabrik), Android 9+.
1. Unggah APK ke alamat https yang bisa diunduh tanpa login (mis. signed URL Supabase Storage; sebaiknya tautan sementara, lalu hapus).
2. HP orang tua: tombol **Kunci permanen HP anak** > isi alamat APK dan Wi-Fi > **Buat QR**.
3. HP anak (baru / sudah di-reset): di layar pertama setup ketuk layar 6 kali, lalu pindai QR.
4. Selesai setup, pasang akun Google, buka NESTLY > Ini HP Anak > scan/kode seperti biasa.
5. Melepas: **Hapus perangkat ini** di aplikasi orang tua. HP anak melepas semua perlindungan sendiri (butuh internet). Setelah itu HP anak otomatis meminta aplikasi dihapus (lihat "Menghapus anak").
Pemeriksaan: SHA-256 sertifikat `signing.keystore` = `AA:B0:2F:6B:3D:B6:0D:03:D6:40:40:2D:5B:99:94:DE:08:45:0E:0A:0C:C3:5F:F0:2C:93:ED:5B:68:D8:12:03`.

## Memperbarui ke 1.10 dari versi 1.5-1.9
Jalankan ulang seluruh `supabase/schema.sql` (aman diulang; menambah bucket Storage **media** dan kolom foto/suara). Build dan instal APK 1.10, lalu aktifkan langkah 7 (Kamera & mikrofon) di HP anak bila ingin memakai fitur ini.

## Memperbarui ke 1.5 dari 1.4
Skema SQL tidak berubah. Pasang SMTP kustom dan ubah template email (bagian 1 langkah 3 dan 4), nyalakan Confirm email, lalu build dan instal APK 1.5. Akun yang sudah ada tetap bisa masuk.

## Memperbarui dari versi 1.0 / 1.1 / 1.2 / 1.3
1. **Dari 1.3**: di Supabase buka **Authentication > Hooks > Customize Access Token (JWT) Claims** dan **matikan** hook `custom_access_token_hook`. Fungsi itu jangan dihapus selagi hook masih aktif, kalau tidak login akan gagal.
2. Jalankan ulang seluruh `supabase/schema.sql` (aman diulang). Skema 1.4 menghapus kolom kunci per anak dan menambah fungsi `watch_device`; keluarga dan data lama tetap. Kolom zona lama (1.0) diganti daftar zona, jadi atur ulang zonanya.
3. (Opsional) setelah hook dimatikan, hapus fungsinya: `drop function if exists public.custom_access_token_hook(jsonb);`
4. Build dan instal APK 1.5 di **semua** HP. Tanda tangan sama, jadi instal biasa menimpa yang lama. APK 1.3 tidak kompatibel dengan skema ini, jadi perbarui orang tua dan anak bersamaan.
5. Setelah semua HP diperbarui, EMQX, secret `MQTT_HOST` dan `MQTT_PORT` di GitHub tidak dipakai lagi dan boleh dihapus.

## Menghapus anak (aplikasi ikut dihapus dari HP anak)
Orang tua: buka nama anak > **Hapus perangkat ini**. Saat HP anak online (paling lama ~20 detik, atau ~5 detik bila HP anak sedang aktif), aplikasi di HP anak otomatis:
1. mematikan lokasi, layar kunci, alarm, dan layanan latar belakang,
2. menghapus semua data aplikasi dan sesi akun,
3. melepas Device Owner dan admin perangkat (bila ada), termasuk semua pemblokiran (paksa berhenti, hapus, reset pabrik, safe mode),
4. membuka layar konfirmasi **Hapus aplikasi** bawaan Android dan menampilkan notifikasi "Ketuk untuk menghapus aplikasi".

Android tidak mengizinkan aplikasi menghapus dirinya sendiri secara diam-diam, jadi langkah terakhir butuh satu ketukan **OK** di HP anak. Selama belum diketuk, aplikasi sudah tidak aktif sama sekali (tanpa layanan, lokasi, atau kontrol), dan bila dibuka hanya menampilkan layar "Hapus aplikasi ini". Bila HP anak sedang offline, pelepasan baru terjadi saat HP kembali online.

## Layar kunci dan tombol telepon
Saat HP dikunci, layar kunci hanya dibuka untuk aplikasi telepon ketika ada **panggilan masuk atau yang sedang berlangsung** (mis. orang tua menelepon anak). Tombol "Telepon orang tua" sudah dihapus sejak v1.19 karena membuka celah ke aplikasi lain; anak menghubungi orang tua lewat tombol pesan, ruang keluarga, atau SOS di layar kunci. Tombol panggilan darurat 112 juga sudah dihapus dari layar kunci. Begitu anak berpindah ke aplikasi lain, misalnya lewat Recents, layar kunci dipasang lagi dalam ~2 sampai 4 detik. Ini memakai izin **Akses data pemakaian** (langkah 5 di HP anak); tanpa izin itu kunci hanya dilepas selama ada panggilan telepon sungguhan.

## Foto & rekam suara jarak jauh (menemukan HP yang tertinggal)
Di layar anak (HP orang tua) ada tiga tombol baru: **Ambil foto (kamera belakang)**, **Ambil foto (kamera depan)**, **Rekam suara 15 detik**. Hasilnya tampil otomatis di HP orang tua begitu HP anak online (±4 detik).

Ini sengaja **tidak dibuat diam-diam**:
- Sejak Android 12, muncul titik hijau/oranye di status bar HP anak setiap kamera/mikrofon dipakai aplikasi mana pun, termasuk ini. Tidak ada cara bagi aplikasi untuk menyembunyikannya.
- Di semua versi Android, notifikasi "📷 Kamera dipakai orang tua" atau "🎤 Mikrofon dipakai orang tua" muncul di HP anak selama proses berlangsung.
- HP anak perlu mengaktifkan langkah 7 (Kamera & mikrofon) di layar izin.

Cocok untuk menemukan HP yang tertinggal (lihat sekeliling lewat kamera, atau dengar suara sekitar), bukan untuk memantau diam-diam.

### Kode buka kunci offline (v1.25)
Orang tua: layar anak > **🔑 Kode buka kunci (saat HP anak offline)** menampilkan kode 6 angka, berganti tiap 30 menit, dapat dibaca tanpa internet (rahasia disimpan di HP orang tua setelah pernah memuat layar anak). Anak: di layar kunci saat HP offline (tidak tersambung >1 menit) muncul **🔑 Punya kode dari orang tua?**; kode yang benar membuka HP selama 30 menit (mengalahkan kunci orang tua, jam tidur, maupun kunci otomatis offline); begitu tersambung lagi, pengaturan dari orang tua berlaku kembali.
- Keamanan: kode HOTP (HMAC-SHA1) dari rahasia 128-bit per HP anak (`devices.unlock_secret`); satu kode hanya sekali pakai (penghitung harus naik, jadi mengubah jam HP tidak membantu); 5 kali salah dijeda 5, 10, 20, 40, lalu 60 menit. HP anak yang di-root dapat membaca rahasianya; untuk perlindungan penuh pakai Device Owner.
- Jalankan ulang `supabase/schema.sql` (kolom `unlock_secret`); HP anak perlu tersambung sekali setelah pembaruan agar menerima rahasianya.

### Kunci otomatis bila HP anak offline (v1.24)
Celah: saat HP tidak terkunci, anak mematikan data seluler/Wi-Fi/mode pesawat sehingga perintah kunci dari orang tua tidak sampai. Kini orang tua dapat memilih di layar anak: **📴 Kunci otomatis bila HP anak offline** (Mati / 10 menit / 30 menit / 1 jam / 2 jam). Bila HP anak tidak berhasil terhubung ke server selama itu, HP **terkunci sendiri** (jam tidur juga sudah berjalan offline) dan terbuka otomatis begitu tersambung lagi, kecuali sedang dikunci orang tua.
- Layar kunci offline punya tombol **📶 Nyalakan internet** yang membuka panel Wi-Fi/data kecil selama 25 detik (tanpa membuka Pengaturan penuh), agar anak tidak terkunci selamanya. Bila anak berpindah ke layar lain dari panel, kunci langsung kembali. Perlu Aksesibilitas (langkah 8).
- Bila perangkat dipasang sebagai **Device Owner** (QR setup), saat fitur ini aktif anak juga tidak bisa mematikan data seluler dan mode pesawat dari Pengaturan/Pengaturan Cepat.
- Pertimbangkan: tempat tanpa sinyal (lift, bawah tanah, pesawat) atau gangguan server juga memicu kunci setelah batas waktu; pilih batas yang wajar. Hitungan dimulai dari terakhir kali berhasil terhubung dan tidak bisa dicurangi dengan mengubah jam HP.
- Jalankan ulang `supabase/schema.sql` (kolom `offline_lock_min`, fungsi `set_offline_lock`).

### Langkah 8 (Aksesibilitas) tidak tercentang (v1.23)
Penjaga Pengaturan sengaja menutup layar Aksesibilitas begitu aktif (layar itu menampilkan nama "NESTLY"), sehingga membuka langkah 8 setelah aktif terlihat seperti aplikasi crash dan langsung kembali ke layar utama. Kini langkah 8 tercentang ✅ bila layanannya sedang berjalan atau terdaftar di Aksesibilitas (dibaca per komponen, tidak lagi sekadar mencari teks), dan mengetuknya setelah aktif hanya menampilkan pesan "Sudah aktif" tanpa membuka Aksesibilitas. Untuk mematikan: lepas perangkat dari aplikasi orang tua.

### Kunci langsung kembali di Android 15 (v1.22)
Laporan: setelah masuk WhatsApp, anak bisa menekan Recents/Home dan memakai HP seperti tidak terkunci. Penyebab yang dicurigai: deteksi aplikasi yang tampil lewat "Akses data pemakaian" terlambat atau basi di Android 15. Kini, bila **Penjaga Pengaturan (langkah 8, Aksesibilitas)** aktif, aplikasi yang tampil dibaca langsung dari Aksesibilitas: begitu anak pindah ke aplikasi yang tidak diizinkan (Home, Recents, aplikasi lain), layar kunci dipasang seketika; panel notifikasi, keyboard, menu berbagi, dan dialog izin tidak dihitung sebagai pindah. Tanpa Aksesibilitas aplikasi memakai cara lama (Akses data pemakaian). **Aktifkan langkah 8 di HP anak** agar fitur aplikasi-diizinkan aman.

### Kunci kembali lebih cepat dari aplikasi yang diizinkan (v1.21)
Selama anak berada di aplikasi yang diizinkan, pemeriksaan dilakukan tiap 0,5 detik (sebelumnya 2 detik), sehingga layar kunci langsung kembali begitu anak menekan Home/Recents atau pindah ke aplikasi lain. Aplikasi juga dibuka lebih dulu sebelum layar kunci disembunyikan.

### Aplikasi yang boleh dibuka saat terkunci (v1.20)
Di layar anak (HP orang tua) ada tombol **📱 Aplikasi yang boleh dibuka saat terkunci**: daftar semua aplikasi di HP anak (dikirim HP anak tiap ±5 menit atau saat berubah), dengan kotak cari. Yang dicentang muncul sebagai tombol di layar kunci; setelah diketuk aplikasinya terbuka dan layar kunci menyingkir selama anak berada di aplikasi itu. Begitu anak pindah ke aplikasi lain (atau Home/Recents), layar kunci terpasang lagi dalam ±2 detik. Layar sistem seperti menu berbagi, dialog izin, dan pemilih file tidak dianggap pindah. Musik/video dari aplikasi lain tetap dibisukan saat terkunci.
- Syarat di HP anak: izin **Akses data pemakaian** (langkah 5), karena itu cara layar kunci tahu aplikasi mana yang tampil. Tanpa izin itu, tombol aplikasi tidak muncul dan kunci tetap total.
- Maksimal 60 aplikasi. Jalankan ulang `supabase/schema.sql` (kolom `allowed_apps`, tabel `device_apps`, fungsi `report_apps`, `get_apps`, `set_allowed_apps`).

### Tombol telepon layar kunci dihapus (v1.19)
Tombol **📞 Telepon orang tua** di layar kunci HP anak dihapus beserta jeda 45 detiknya, karena membuka aplikasi telepon bisa dipakai anak untuk berpindah ke aplikasi lain. Kolom nomor telepon di aturan orang tua juga dihapus. Panggilan masuk (mis. dari orang tua) tetap bisa dijawab.

### Perbaikan unggah foto/rekaman (v1.18)
Error "Foto gagal: ... 403 ... permission denied for table devices": kebijakan Storage membaca tabel `devices` langsung padahal tabel itu ditutup untuk akun biasa. Kini pemeriksaan lewat fungsi `media_can_write` / `media_can_read`. Cukup jalankan ulang `supabase/schema.sql` (atau hanya `perbaikan-storage.sql`); APK tidak perlu diganti.

### Tampilan chat lebih rapi (v1.17)
Ruang keluarga memakai gelembung pesan: pesan Anda di kanan (hijau), pesan anggota lain di kiri dengan nama dan perannya, jam di tiap gelembung, pesan 🚨 PENTING berlatar merah muda. Baris ketik berbentuk kapsul dengan tombol bulat 🚨 dan ➤. Layar kunci memakai gelembung yang sama. Tampilan menggulir ke pesan terbaru hanya bila Anda sedang di bagian bawah, sehingga tidak mengganggu saat membaca pesan lama.

### Ruang keluarga di layar kunci (v1.16)
Layar "HP dikunci" kini punya tombol **👨‍👩‍👧 Ruang keluarga (chat)**: membuka riwayat 30 pesan terakhir, kolom ketik, **Kirim** dan **🚨 PENTING**, diperbarui tiap 4 detik selagi terbuka. Layar kunci dibungkus ScrollView supaya semua tombol tetap terjangkau di HP kecil atau saat papan ketik terbuka.

### Ruang keluarga (v1.15)
Tombol **💬 Ruang keluarga (chat bersama)** ada di layar utama orang tua dan di HP anak (termasuk saat menu izin disembunyikan). Semua orang tua di keluarga yang sama dan semua anak yang terpasang di keluarga itu bisa saling berkirim pesan; kakak/adik bisa memberi tahu orang tua atau saudara bila HP orang tua tidak aktif. Tombol **🚨 Kirim PENTING** menandai pesan dengan 🚨 dan judul notifikasi "PENTING". Pesan tersimpan 30 hari di Supabase (tabel `family_chat`), dibaca semua anggota keluarga (orang tua dan anak) dan terlihat oleh admin Supabase. Notifikasi pesan baru: HP orang tua ±30 detik, HP anak ±15-20 detik. **Jalankan ulang `supabase/schema.sql`** (tabel `family_chat`, fungsi `chat_send`, `chat_fetch`).

### Percakapan dua arah & menu izin tersembunyi (v1.14)
- **Percakapan**: tombol **✉️ Pesan / percakapan** (orang tua) dan **💬 Kirim pesan ke orang tua** (anak) membuka jendela dengan riwayat dan kolom ketik. Riwayat disimpan di tiap HP (maks. 100 pesan per anak). Balasan masuk lewat jalur yang sama (HP anak ±5-20 detik, HP orang tua ±30 detik).
- **Menu izin**: di HP anak ada **💾 Simpan & sembunyikan menu izin**. Setelah itu daftar izin hilang, hanya tombol sampai/waktu/pesan/SOS yang tersisa. Orang tua menampilkannya lagi lewat tombol **👁️ Tampilkan menu izin di HP anak** di layar anak. **Wajib menjalankan ulang `supabase/schema.sql`** (kolom `perms_hidden`, fungsi `set_perms_hidden`, `get_alerts` memuat `device_id`).

### Pesan dari anak (v1.13)
Tombol **💬 Kirim pesan ke orang tua** ada di layar izin HP anak dan di layar kunci. Pesan (maks. 150 karakter, jeda 5 detik antar pesan) tiba sebagai notifikasi di HP orang tua, sama seperti peringatan lain. Tidak perlu mengubah skema Supabase.

### Perbaikan v1.12 (foto/rekaman tidak muncul di HP orang tua)
- Android 11+ melarang kamera/mikrofon dari layanan latar belakang, sehingga sebelumnya gagal tanpa pesan. Kini HP anak membuka layar tembus sesaat (`CaptureActivity`) untuk mengambil foto/rekaman; tetap ada ikon privasi dan notifikasi di HP anak.
- Foto memakai pratinjau ±1,2 detik dulu (tidak lagi gelap) dan orientasi benar.
- Unggahan tidak lagi memakai `x-upsert` (membutuhkan kebijakan UPDATE yang tidak ada).
- Setiap kegagalan (izin belum diberikan, kamera sibuk, unggah gagal) kini dikirim ke orang tua sebagai peringatan "Foto gagal: ..." / "Rekaman gagal: ...".
- Syarat: HP anak harus punya izin langkah 4 (Tampil di atas aplikasi lain) dan langkah 7 (Kamera & mikrofon). Jalankan ulang `schema.sql` bila belum pernah sejak v1.10.

## Pengaturan HP dan Pengaturan Cepat
- **Penjaga Pengaturan (langkah 8, Aksesibilitas)**: bila anak membuka Pengaturan atau pemasang aplikasi, ia langsung dikembalikan ke layar utama. Saat HP dikunci semua layar Pengaturan ditolak; saat tidak dikunci hanya layar yang menampilkan nama "NESTLY" (info aplikasi, Admin perangkat, daftar aplikasi). Layanan ini tidak menyimpan atau mengirim isi layar. Di Android 13+ untuk APK di luar Play Store, buka dulu Info aplikasi NESTLY > menu titik tiga > **Izinkan setelan terbatas**, baru aktifkan di Aksesibilitas.
- **Device Owner**: selama HP dikunci, status bar dimatikan total (panel notifikasi dan Pengaturan Cepat tidak bisa ditarik), lalu dihidupkan lagi saat dibuka. Tanpa Device Owner Android tidak mengizinkan aplikasi mematikan Pengaturan Cepat; penjaga di atas yang menutup jalan ke Pengaturan.
- Saat orang tua menghapus perangkat, penjaga ikut nonaktif agar layar "Hapus aplikasi" bisa dipakai.

## Suara saat dikunci
Saat HP dikunci, suara yang masih berjalan di latar belakang (YouTube, musik, video) dihentikan: aplikasi mengambil fokus audio, mengirim tombol jeda ke pemutar aktif, dan membisukan suara media bila pemutar mengabaikan jeda. Saat kunci dibuka, volume media dikembalikan seperti semula. Alarm "bunyikan HP" dan panggilan telepon tidak terpengaruh.

## Batasan
- Tanpa push/broker, HP anak baru tahu orang tua sedang melihat pada laporan berikutnya (sampai ~20 detik setelah layar dibuka). Setelah itu pembaruan tiap ~5 detik. Lokasi di peta tertinggal sekitar 5 sampai 9 detik dari posisi sebenarnya.
- Selama layar anak dibuka, HP anak dan HP orang tua memakai lebih banyak data dan baterai.
- Peringatan "HP tidak aktif" hanya muncul bila HP orang tua menyala, online, dan aplikasinya berjalan.
- Kunci memakai kunci layar Android ditambah layar penutup. Anak yang paham pengaturan masih bisa mengakalinya
  (paksa berhenti, mematikan admin, safe mode). Admin dimatikan akan memicu peringatan; paksa berhenti hanya terlihat sebagai "Offline".
- Layar penutup disembunyikan hanya saat ada panggilan telepon.
- Layanan menahan CPU agar responsif, jadi baterai HP anak lebih boros.
- Peringatan ke orang tua diperiksa tiap ~30 detik (bukan push FCM) dan bisa tertunda saat HP orang tua tidur.
- Admin Supabase bisa membaca data semua keluarga di project-nya; beri tahu pengguna lain bila Anda menyediakan layanan ini untuk mereka.
- Data internet harus aktif; perintah menunggu sampai HP anak online.
- `signing.keystore` adalah kunci tanda tangan agar APK baru bisa menimpa yang lama. Karena itu repo harus Private.
- Pakai hanya untuk anak di bawah pengasuhan Anda, dengan sepengetahuannya.

## Hemat baterai (v1.26)
- HP anak: GPS hanya saat bergerak; diam >5 menit = lokasi jaringan saja dan lapor tiap 60 detik; pemeriksaan kunci berhenti saat layar mati dan HP tidak terkunci.
- Tidak ada wake lock permanen: CPU dibangunkan alarm tiap siklus dan wake lock hanya selama sinkronisasi. Bila perintah orang tua terasa telat, ubah `KEEP_AWAKE = true` di `ChildService.java`.
- Satu panggilan `child_sync` menggantikan 3 panggilan (jalankan ulang `supabase/schema.sql`; tanpa itu aplikasi otomatis memakai 3 panggilan lama).
- Koneksi HTTPS dipakai ulang (tanpa `disconnect()`), chat keluarga dicek tiap 60 detik, HP orang tua mengecek status offline tiap 5 menit.

### Tangkap layar HP anak (v1.26)
Di layar anak (HP orang tua), kartu **Cek Kamera, Suara & Layar** punya tombol **📸 Tangkap layar HP anak**. Hasilnya tampil di HP orang tua dalam ±4 detik, dalam jendela yang bisa digulir.
- Memakai layanan **Penjaga (langkah 8, Aksesibilitas)** di HP anak, jadi tanpa dialog rekam layar. Perlu **Android 11+** di HP anak.
- **Tidak diam-diam**: begitu layar ditangkap, HP anak menampilkan notifikasi "📸 Layar dilihat orang tua". Notifikasi muncul sesudah pengambilan agar tidak ikut tertangkap.
- **Setelah memperbarui dari versi lama**: matikan lalu nyalakan lagi Penjaga di Aksesibilitas HP anak (izin tangkap layar baru ada di versi ini), dan jalankan ulang `supabase/schema.sql`.
- Aplikasi yang melarang tangkapan layar (mis. aplikasi perbankan) tampil hitam atau ditolak sistem; orang tua diberi tahu alasannya lewat peringatan.
- Hasil dikecilkan (sisi terpanjang 1280 px, JPEG) agar hemat kuota.

### Simpan media ke HP orang tua (v1.26)
Jendela foto, tangkapan layar, dan rekaman suara di HP orang tua punya tombol **💾 Simpan** (rekaman juga bisa **▶ Putar ulang**).
- Foto dan tangkapan layar masuk ke **Galeri > NESTLY** (`Pictures/NESTLY`), rekaman ke **Musik > NESTLY** (`Music/NESTLY`). Di Android 9 ke bawah berkas disimpan di folder data aplikasi.
- Setelah berhasil tersimpan, salinan di cloud (Supabase Storage) **dihapus otomatis**. Bila gagal menyimpan, cloud tidak disentuh.
- Media yang tidak disimpan dibersihkan otomatis dari cloud (lihat bagian berikutnya). Perlu menjalankan ulang `supabase/schema.sql` (ada kebijakan hapus baru); tanpa itu penghapusan cloud gagal dan Anda diberi tahu.
- Dalam satu keluarga, bila orang tua pertama menyimpan, media itu hilang dari cloud sehingga orang tua kedua tidak bisa mengunduhnya lagi.

### Pembersih cloud otomatis (v1.26)
Media (foto, tangkapan layar, rekaman) yang tidak pernah disimpan tidak menumpuk di Supabase Storage: tiap HP anak hanya menyimpan **maks. 3 hari** dan **maks. 30 berkas** terbaru di cloud; yang lebih lama atau berlebih dihapus.
- Pembersihan berjalan sendiri: (1) HP anak sesudah setiap unggahan, (2) HP orang tua saat layar anak dibuka, (3) layanan latar HP orang tua tiap 6 jam.
- Mengubah batas: konstanta `MEDIA_KEEP_DAYS` dan `MEDIA_KEEP_MAX` di `Api.java`.
- Memakai kebijakan hapus di `schema.sql` (jalankan ulang). Berkas dihapus lewat API Storage, bukan SQL, sehingga ruang penyimpanan benar-benar kembali.

### Simpan atau hapus saat media diterima (v1.26)
Saat foto, tangkapan layar, atau rekaman suara diterima, jendelanya punya dua pilihan: **💾 Simpan** (disimpan ke HP, lalu salinan cloud dihapus otomatis) dan **🗑 Hapus**.
- **Hapus**, tombol **kembali**, atau mengetuk di luar jendela dianggap sama: muncul peringatan "Hapus media ini?". **Hapus** menghapus salinan cloud permanen; **Batal** menampilkan media lagi.
- Jadi setiap media yang diterima berakhir dengan salah satu: tersimpan di HP orang tua + cloud dihapus, atau cloud dihapus. Tidak ada yang menumpuk.
- Bila penyimpanan ke HP gagal, cloud tidak dihapus supaya media tidak hilang; pembersih otomatis (3 hari / 30 berkas) tetap berlaku sebagai cadangan, termasuk bila aplikasi ditutup paksa atau layar anak ditinggalkan saat jendela masih terbuka.

### Izin aksi jarak jauh di HP anak (v1.26)
Di menu izin HP anak (kartu **Izin aplikasi**, di bawah langkah 8) ada empat kotak centang: **🔔 Izin alarm**, **📷 Izin ambil foto**, **📸 Izin tangkapan layar**, **🎤 Izin rekam suara**. Bawaan: semuanya dicentang.
- **Tidak dicentang = benar-benar berhenti.** HP anak tidak menjalankan aksi itu (alarm yang sedang berbunyi ikut dihentikan), dan server juga menolak perintahnya (`send_command`).
- **Orang tua diberi tahu.** Saat tombol Foto/Kamera/Rekam suara/Tangkap layar/Alarm ditekan padahal tidak diizinkan, aksi tidak dikirim dan muncul **notifikasi di HP orang tua** ("🚫 ... tidak diizinkan di HP anak"). Bila anak mencabut atau memberi izin, orang tua juga mendapat peringatan.
- Di layar anak (HP orang tua), kartu **Cek Kamera, Suara & Layar** menampilkan status izin: ✅ diizinkan, 🚫 tidak.
- **Disembunyikan/ditampilkan orang tua**: kotak centang ini bagian dari menu izin, jadi tombol **🙈 Sembunyikan / 👁️ Tampilkan menu izin di HP anak** di aplikasi orang tua mengaturnya sekaligus. Saat disembunyikan, pilihan terakhir tetap berlaku.
- Jalankan ulang `supabase/schema.sql` (kolom `allow_*`, fungsi `set_remote_allow`, dan `send_command` yang baru).

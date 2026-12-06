package id.keluarga.jaga;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.InputType;
import android.view.ViewGroup;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.ImageView;
import android.graphics.BitmapFactory;
import android.media.MediaPlayer;
import java.io.File;
import java.io.FileOutputStream;
import org.json.JSONArray;
import org.json.JSONObject;
import java.text.SimpleDateFormat;
import java.time.OffsetDateTime;
import java.util.Date;
import java.util.Locale;
import java.util.concurrent.atomic.AtomicBoolean;

/** Peta realtime dan tombol kontrol untuk satu anak. */
public class DeviceActivity extends Activity {
    private final Handler ui = new Handler(Looper.getMainLooper());
    private String id;
    private JSONObject dev;
    private android.widget.Button permBtn;
    private long lastMediaAt;
    private boolean mediaSeeded;
    private boolean mediaBusy;
    private WebView map;
    private TextView status, usage, warn, bOnline, bBat, bLock;
    private Ui.Header header;
    private boolean mapReady, visible;
    private double lat = Double.NaN, lon = Double.NaN;
    private long fixAt;
    private final AtomicBoolean busy = new AtomicBoolean();
    private volatile int fails;

    /** Selama layar ini terbuka: ambil data tiap 4 detik. Tiap panggilan juga memberi tahu HP anak agar melapor lebih cepat. */
    private final Runnable poll = new Runnable() {
        @Override public void run() {
            if (!visible) return;
            refresh();
            ui.postDelayed(this, 4000);
        }
    };

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        id = getIntent().getStringExtra("id");
        final String cleanId = id;
        Ui.IO.execute(() -> Api.cleanupMedia(getApplicationContext(), cleanId, Api.MEDIA_KEEP_DAYS, Api.MEDIA_KEEP_MAX));
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(Ui.BG);
        root.setFitsSystemWindows(true);

        header = Ui.header(this, "Perangkat anak", "Memuat…", this::finish);
        root.addView(header.view, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        map = new WebView(this);
        map.getSettings().setJavaScriptEnabled(true);
        map.getSettings().setUserAgentString(map.getSettings().getUserAgentString() + " JagaKeluarga/1.0");
        map.setWebViewClient(new WebViewClient() {
            @Override public void onPageFinished(WebView v, String url) { mapReady = true; drawAll(); }
        });
        map.loadDataWithBaseURL("https://jagakeluarga.app/", MAP, "text/html", "utf-8", null);
        int h = getResources().getDisplayMetrics().heightPixels * 3 / 10;
        root.addView(map, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, h));

        LinearLayout l = Ui.column(this);

        // Status
        LinearLayout st = Ui.card(l);
        LinearLayout badges = Ui.row(this);
        bOnline = Ui.addBadge(badges, Ui.badge(this, "● …", Ui.TEXT2, Ui.MUTED_BG));
        bBat = Ui.addBadge(badges, Ui.badge(this, "🔋 ?", Ui.TEXT2, Ui.MUTED_BG));
        bLock = Ui.addBadge(badges, Ui.badge(this, "🔓 …", Ui.TEXT2, Ui.MUTED_BG));
        Ui.add(st, badges);
        status = Ui.tv(this, "Memuat…", 13, Ui.TEXT2, false);
        status.setPadding(0, Ui.dp(this, 10), 0, 0);
        Ui.add(st, status);
        warn = Ui.warnNotice(st, "");
        warn.setVisibility(android.view.View.GONE);

        // Aksi cepat (grid 2 kolom)
        LinearLayout quick = Ui.card(l);
        Ui.cardTitle(quick, "Aksi Cepat");
        Ui.gridRow(quick,
                Ui.danger(this, "🔒 Kunci HP", () -> lock(true)),
                Ui.primary(this, "🔓 Buka kunci", () -> lock(false)));
        Ui.gridRow(quick,
                Ui.secondary(this, "🔔 Bunyikan alarm", () -> command("ring", "")),
                Ui.secondary(this, "✉️ Pesan anak", this::message));

        // Cek kamera / suara (grid 3 kolom)
        LinearLayout cam = Ui.card(l);
        Ui.cardTitle(cam, "Cek Kamera, Suara & Layar");
        Ui.gridRow(cam,
                Ui.secondary(this, "📷\nFoto belakang", () -> command("photo", "back")),
                Ui.secondary(this, "🤳\nFoto depan", () -> command("photo", "front")),
                Ui.secondary(this, "🎤\nRekam 15 dtk", () -> command("audio", "")));
        Ui.gridRow(cam, Ui.secondary(this, "📸\nTangkap layar HP anak", () -> command("screenshot", "")));
        allowNote = Ui.caption(cam, "Izin dari HP anak: memuat\u2026");
        Ui.caption(cam, "Ikon kamera/mikrofon dan notifikasi selalu tampil di HP anak saat dipakai. Setelah layar ditangkap, HP anak menampilkan notifikasi. Perlu Android 11+ dan Penjaga (langkah 8) aktif di HP anak. Anak bisa mematikan izin ini di menu izinnya; bila dimatikan, aksinya tidak dijalankan dan Anda diberi notifikasi.");

        // Lokasi & aturan
        LinearLayout loc = Ui.card(l);
        Ui.cardTitle(loc, "Lokasi & Aturan");
        Ui.gridRow(loc,
                Ui.secondary(this, "🕘 Jejak 24 jam", this::history),
                Ui.secondary(this, "🗺️ Google Maps", () -> {
                    if (Double.isNaN(lat)) return;
                    try {
                        startActivity(new Intent(Intent.ACTION_VIEW,
                                Uri.parse("https://www.google.com/maps/search/?api=1&query=" + lat + "," + lon)));
                    } catch (Exception e) { Ui.toast(this, "Tidak ada aplikasi peta/browser"); }
                }));
        Ui.gridRow(loc,
                Ui.secondary(this, "📍 Zona", this::zonesDialog),
                Ui.secondary(this, "⚙️ Jam tidur", this::rules));

        // Keamanan & sistem
        LinearLayout sec = Ui.card(l);
        Ui.cardTitle(sec, "Keamanan & Sistem");
        Ui.secondaryButton(sec, "📱 Aplikasi yang boleh dibuka saat terkunci", () -> startActivity(new Intent(this, AppsActivity.class).putExtra("id", id)));
        Ui.secondaryButton(sec, "📴 Kunci otomatis bila HP anak offline", this::offlineLock);
        Ui.secondaryButton(sec, "🔑 Kode buka kunci (saat HP anak offline)", this::offlineCode);
        permBtn = Ui.secondaryButton(sec, "🙈 Sembunyikan menu izin di HP anak", this::togglePerms);

        // Pemakaian aplikasi
        LinearLayout use = Ui.card(l);
        Ui.cardTitle(use, "Pemakaian aplikasi hari ini (perkiraan)");
        usage = Ui.tv(this, "Memuat…", 14, Ui.TEXT2, false);
        Ui.add(use, usage);

        Ui.dangerButton(l, "Hapus perangkat ini", this::remove);

        android.widget.ScrollView s = new android.widget.ScrollView(this);
        s.setVerticalScrollBarEnabled(false);
        s.addView(l);
        root.addView(s, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
        setContentView(root);
    }

    @Override protected void onResume() { super.onResume(); visible = true; ui.post(poll); }

    @Override protected void onPause() { super.onPause(); visible = false; ui.removeCallbacks(poll); }

    @Override protected void onDestroy() {
        map.destroy();
        super.onDestroy();
    }

    private void refresh() {
        if (!busy.compareAndSet(false, true)) return; // permintaan sebelumnya belum selesai
        Ui.IO.execute(() -> {
            try {
                Object o = Api.rpc(this, "watch_device", Api.args("p_id", id));
                fails = 0;
                if (o instanceof JSONObject) { JSONObject d = (JSONObject) o; runOnUiThread(() -> show(d)); }
                else if (o == JSONObject.NULL) runOnUiThread(this::finish); // perangkat sudah dihapus / bukan lagi keluarga Anda
            } catch (Exception e) {
                if (++fails == 3) Ui.toast(this, "Koneksi bermasalah, mencoba lagi…");
            } finally { busy.set(false); }
        });
    }

    private void show(JSONObject d) {
        if (isDestroyed()) return;
        dev = d;
        if (!d.optString("unlock_secret").isEmpty()) Store.p(this).edit().putString("usec_" + id, d.optString("unlock_secret")).apply(); // agar kode bisa dibaca tanpa internet
        if (permBtn != null) permBtn.setText(d.optBoolean("perms_hidden", false)
                ? "👁️ Tampilkan menu izin di HP anak" : "🙈 Sembunyikan menu izin di HP anak");
        checkMedia(d);
        if (allowNote != null) allowNote.setText(allowText());
        setTitle(d.optString("name"));
        header.title.setText(d.optString("name"));
        if (!d.isNull("lat") && !d.isNull("loc_at")) {
            long t = parse(d.optString("loc_at"));
            if (t >= fixAt) { fixAt = t; lat = d.optDouble("lat"); lon = d.optDouble("lon"); drawPoint(d.optDouble("acc", 0)); }
        }
        drawZone();
        describe();
        StringBuilder u = new StringBuilder();
        JSONArray a = d.optJSONArray("usage");
        if (a == null || a.length() == 0) u.append("Belum ada data / izin akses pemakaian belum diberikan");
        else for (int i = 0; i < a.length(); i++) {
            JSONObject x = a.optJSONObject(i);
            if (u.length() > 0) u.append('\n');
            u.append("• ").append(x.optString("app")).append(": ").append(x.optInt("min")).append(" menit");
        }
        usage.setText(u.toString());
    }

    private void describe() {
        if (dev == null) return;
        SimpleDateFormat f = new SimpleDateFormat("d MMM HH:mm:ss", new Locale("id", "ID"));
        long seen = dev.isNull("last_seen") ? 0 : parse(dev.optString("last_seen"));
        boolean online = System.currentTimeMillis() - seen < 90000;
        Ui.setBadge(bOnline, online ? "● Online" : "● Offline", online ? Ui.OK_TEXT : Ui.TEXT2, online ? Ui.OK_BG : Ui.MUTED_BG);
        header.setSubtitle(online ? "Online" : "Offline" + (seen > 0 ? " • terakhir " + f.format(new Date(seen)) : ""));
        if (dev.isNull("battery")) Ui.setBadge(bBat, "🔋 ?", Ui.TEXT2, Ui.MUTED_BG);
        else {
            int bat = dev.optInt("battery");
            Ui.setBadge(bBat, "🔋 " + bat + "%" + (dev.optBoolean("charging") ? " ⚡" : ""),
                    bat <= 20 ? Ui.DANGER : bat <= 40 ? Ui.WARN_TEXT : Ui.TEXT2,
                    bat <= 20 ? Ui.DANGER_BG : bat <= 40 ? Ui.WARN_BG : Ui.MUTED_BG);
        }
        boolean locked = dev.optBoolean("locked");
        Ui.setBadge(bLock, locked ? "🔒 TERKUNCI" : "🔓 Terbuka", locked ? Ui.DANGER : Ui.OK_TEXT, locked ? Ui.DANGER_BG : Ui.OK_BG);
        status.setText((online || seen == 0 ? "" : "Terakhir online: " + f.format(new Date(seen)) + "\n")
                + "Lokasi: " + (fixAt > 0 ? f.format(new Date(fixAt)) : "belum ada")
                + (dev.optBoolean("charging") ? "\nBaterai sedang mengisi daya" : "")
                + "\nPerintah kunci: " + (locked ? "TERKUNCI" : "terbuka"));
        StringBuilder w = new StringBuilder();
        if (!dev.isNull("admin_ok") && !dev.optBoolean("admin_ok")) w.append("⚠️ Admin perangkat belum aktif di HP anak");
        if (!dev.isNull("overlay_ok") && !dev.optBoolean("overlay_ok")) {
            if (w.length() > 0) w.append('\n');
            w.append("⚠️ Izin layar kunci belum aktif di HP anak");
        }
        warn.setText(w.toString());
        warn.setVisibility(w.length() == 0 ? android.view.View.GONE : android.view.View.VISIBLE);
    }

    private static long parse(String iso) {
        try { return OffsetDateTime.parse(iso).toInstant().toEpochMilli(); }
        catch (Exception e) { return 0; }
    }

    private void js(String code) { if (mapReady) map.evaluateJavascript(code, null); }

    private void drawPoint(double acc) {
        if (!Double.isNaN(lat)) js("upd(" + lat + "," + lon + "," + (Double.isNaN(acc) ? 0 : acc) + ")");
    }

    private void drawZone() {
        if (dev == null) return;
        JSONArray z = dev.optJSONArray("zones");
        js("zones(" + (z == null ? "[]" : z.toString()) + ")");
    }

    private void drawAll() { drawPoint(0); drawZone(); }

    private void done(String msg) {
        Ui.toast(this, msg);
        refresh();
    }

    private void lock(boolean on) {
        Ui.run(this, () -> {
            Api.rpc(this, "set_lock", Api.args("p_id", id, "p_locked", on));
            done(on ? "Perintah kunci dikirim" : "Perintah buka kunci dikirim");
        });
    }

    private void command(String type, String body) {
        if (!allowed(type)) { blocked(type, body); return; }
        String label = type.equals("photo") ? "📷 Mengambil foto\u2026 (ikon kamera akan tampil di HP anak)"
                : type.equals("audio") ? "🎤 Merekam 15 detik\u2026 (ikon mikrofon akan tampil di HP anak)"
                : type.equals("screenshot") ? "📸 Menangkap layar HP anak\u2026"
                : "Perintah dikirim";
        Ui.run(this, () -> {
            try {
                Api.rpc(this, "send_command", Api.args("p_id", id, "p_type", type, "p_body", body));
            } catch (Exception e) {
                if (String.valueOf(e.getMessage()).contains("tidak diizinkan")) { runOnUiThread(() -> { blocked(type, body); refresh(); }); return; }
                throw e;
            }
            if (type.equals("photo") || type.equals("audio") || type.equals("screenshot")) { mediaBusy = true; Ui.toast(this, label); }
            else done(label);
        });
    }

    /** Media baru (foto/suara) dari HP anak: unduh dan tampilkan/putar. */
    private void checkMedia(JSONObject d) {
        long at = d.isNull("last_media_at") ? 0 : parse(d.optString("last_media_at"));
        String path = d.optString("last_media_path");
        String kind = d.optString("last_media_kind");
        if (!mediaSeeded) { mediaSeeded = true; lastMediaAt = at; return; } // media lama tidak diputar ulang saat layar dibuka
        if (at == 0 || at <= lastMediaAt || path.isEmpty()) return;
        lastMediaAt = at;
        mediaBusy = false;
        Ui.IO.execute(() -> {
            try {
                byte[] data = Api.downloadMedia(this, path);
                runOnUiThread(() -> { if (!isDestroyed()) showMedia(kind, data, path); });
            } catch (Exception e) {
                runOnUiThread(() -> Ui.toast(this, "Gagal mengambil media: " + e.getMessage()));
            }
        });
    }

    private MediaPlayer player;
    private TextView allowNote;

    /** Izin dari HP anak (centang di menu izin anak). Bawaan: diizinkan. */
    private boolean allowed(String type) { return dev == null || dev.optBoolean("allow_" + type, true); }

    private String allowText() {
        return "Izin dari HP anak: 🔔 Alarm " + (allowed("ring") ? "✅" : "🚫") + " · 📷 Foto " + (allowed("photo") ? "✅" : "🚫")
                + " · 📸 Layar " + (allowed("screenshot") ? "✅" : "🚫") + " · 🎤 Suara " + (allowed("audio") ? "✅" : "🚫");
    }

    /** Aksi ditolak anak: tidak dikirim, dan orang tua mendapat notifikasi di HP ini. */
    private void blocked(String type, String body) {
        String what = ChildActions.label(type, body);
        String msg = "🚫 " + what + " tidak diizinkan di HP anak";
        try {
            Ui.notify(this, 700 + Math.abs((type + body).hashCode() % 200),
                    dev == null ? "HP anak" : dev.optString("name"), msg, ParentActivity.class);
        } catch (Exception ignored) { }
        Ui.toast(this, msg);
    }

    private void stopPlayer() {
        try { if (player != null) { player.release(); } } catch (Exception ignored) { }
        player = null;
    }

    /**
     * Media baru diterima: orang tua memilih 💾 Simpan (lalu salinan cloud dihapus otomatis) atau 🗑 Hapus.
     * Menutup jendela (tombol kembali / ketuk di luar) SAMA DENGAN Hapus, jadi selalu ada peringatan dulu.
     * Apa pun pilihannya, salinan di cloud tidak dibiarkan menumpuk.
     */
    private void showMedia(String kind, byte[] data, String path) {
        AlertDialog.Builder b = new AlertDialog.Builder(this);
        File tmp = null;
        if ("photo".equals(kind) || "screenshot".equals(kind)) {
            boolean shot = "screenshot".equals(kind);
            android.graphics.Bitmap bmp = BitmapFactory.decodeByteArray(data, 0, data.length);
            if (bmp == null) {
                Ui.toast(this, (shot ? "Tangkapan layar" : "Foto") + " diterima tetapi tidak bisa dibaca");
                Ui.IO.execute(() -> { try { Api.deleteMedia(this, path); } catch (Exception ignored) { } });
                return;
            }
            ImageView iv = new ImageView(this);
            iv.setImageBitmap(bmp);
            iv.setAdjustViewBounds(true);
            android.view.View body = iv;
            if (shot) { android.widget.ScrollView sv = new android.widget.ScrollView(this); sv.addView(iv); body = sv; }
            b.setTitle(shot ? "Layar HP anak" : "Foto dari HP anak").setView(body);
        } else if ("audio".equals(kind)) {
            try {
                tmp = File.createTempFile("jaga_play", ".m4a", getCacheDir());
                try (FileOutputStream o = new FileOutputStream(tmp)) { o.write(data); }
                playFile(tmp);
            } catch (Exception e) { Ui.toast(this, "Gagal memutar: " + e.getMessage()); }
            b.setTitle("🎤 Rekaman suara HP anak").setMessage("Rekaman 15 detik sedang diputar.")
                    .setNeutralButton("▶ Putar ulang", null);
        } else return;
        final File play = tmp;
        b.setPositiveButton("💾 Simpan", (d, w) -> saveMedia(kind, data, path))
         .setNegativeButton("🗑 Hapus", (d, w) -> confirmDelete(kind, data, path))
         .setOnCancelListener(d -> confirmDelete(kind, data, path)); // kembali / ketuk di luar = hapus
        AlertDialog dlg = b.create();
        dlg.setOnDismissListener(d -> { stopPlayer(); if (play != null) play.delete(); });
        dlg.show();
        if (play != null) dlg.getButton(AlertDialog.BUTTON_NEUTRAL).setOnClickListener(v -> playFile(play)); // tidak menutup dialog
    }

    /** Peringatan sebelum menghapus. Batal (atau kembali) menampilkan lagi media agar tidak hilang tanpa sengaja. */
    private void confirmDelete(String kind, byte[] data, String path) {
        if (isDestroyed() || isFinishing()) { deleteCloud(path); return; }
        new AlertDialog.Builder(this).setTitle("Hapus media ini?")
                .setMessage("Media belum disimpan di HP ini. Jika dihapus, salinannya di cloud hilang permanen dan tidak bisa dilihat lagi.")
                .setPositiveButton("Hapus", (d, w) -> deleteCloud(path))
                .setNegativeButton("Batal", (d, w) -> showMedia(kind, data, path))
                .setOnCancelListener(d -> showMedia(kind, data, path))
                .show();
    }

    private void deleteCloud(String path) {
        Ui.IO.execute(() -> {
            try {
                Api.deleteMedia(this, path);
                runOnUiThread(() -> Ui.toast(this, "🗑 Media dihapus dari cloud"));
            } catch (Exception e) {
                runOnUiThread(() -> Ui.toast(this, "Salinan cloud belum terhapus (jalankan ulang schema.sql); akan dibersihkan otomatis nanti"));
            }
        });
    }

    private void playFile(File f) {
        try {
            stopPlayer();
            MediaPlayer mp = new MediaPlayer();
            mp.setDataSource(f.getAbsolutePath());
            mp.setOnCompletionListener(m -> { if (player == m) stopPlayer(); else m.release(); });
            mp.prepare();
            mp.start();
            player = mp;
            Ui.toast(this, "🔊 Memutar rekaman suara\u2026");
        } catch (Exception e) { Ui.toast(this, "Gagal memutar: " + e.getMessage()); }
    }

    /**
     * Simpan media ke HP orang tua (Galeri/Pictures/NESTLY atau Musik/NESTLY), lalu hapus salinannya di cloud (Supabase Storage).
     * Salinan cloud baru dihapus SETELAH berkas tersimpan; bila gagal menyimpan, cloud tidak disentuh.
     */
    private void saveMedia(String kind, byte[] data, String path) {
        final boolean audio = "audio".equals(kind);
        Ui.IO.execute(() -> {
            String where;
            try {
                String stamp = new SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(new Date());
                String name = "NESTLY_" + (audio ? "suara" : "screenshot".equals(kind) ? "layar" : "foto") + "_" + stamp + (audio ? ".m4a" : ".jpg");
                String mime = audio ? "audio/mp4" : "image/jpeg";
                if (android.os.Build.VERSION.SDK_INT >= 29) {
                    android.content.ContentValues v = new android.content.ContentValues();
                    v.put(android.provider.MediaStore.MediaColumns.DISPLAY_NAME, name);
                    v.put(android.provider.MediaStore.MediaColumns.MIME_TYPE, mime);
                    v.put(android.provider.MediaStore.MediaColumns.RELATIVE_PATH,
                            (audio ? android.os.Environment.DIRECTORY_MUSIC : android.os.Environment.DIRECTORY_PICTURES) + "/NESTLY");
                    v.put(android.provider.MediaStore.MediaColumns.IS_PENDING, 1);
                    Uri col = audio ? android.provider.MediaStore.Audio.Media.EXTERNAL_CONTENT_URI
                            : android.provider.MediaStore.Images.Media.EXTERNAL_CONTENT_URI;
                    Uri u = getContentResolver().insert(col, v);
                    if (u == null) throw new java.io.IOException("tidak bisa membuat berkas");
                    try (java.io.OutputStream o = getContentResolver().openOutputStream(u)) { o.write(data); }
                    v.clear();
                    v.put(android.provider.MediaStore.MediaColumns.IS_PENDING, 0);
                    getContentResolver().update(u, v, null, null);
                    where = (audio ? "Musik" : "Galeri") + " > NESTLY";
                } else {
                    File dir = getExternalFilesDir(audio ? android.os.Environment.DIRECTORY_MUSIC : android.os.Environment.DIRECTORY_PICTURES);
                    if (dir == null) dir = getFilesDir();
                    dir.mkdirs();
                    File f = new File(dir, name);
                    try (FileOutputStream o = new FileOutputStream(f)) { o.write(data); }
                    where = f.getAbsolutePath();
                }
            } catch (Exception e) {
                runOnUiThread(() -> Ui.toast(this, "Gagal menyimpan: " + e.getMessage() + " (salinan cloud tidak dihapus)"));
                return;
            }
            final String loc = where;
            try {
                Api.deleteMedia(this, path);
                runOnUiThread(() -> Ui.toast(this, "💾 Tersimpan di " + loc + ". Salinan di cloud sudah dihapus."));
            } catch (Exception e) {
                runOnUiThread(() -> Ui.toast(this, "💾 Tersimpan di " + loc + ", tetapi salinan cloud belum terhapus. Jalankan ulang schema.sql di Supabase."));
            }
        });
    }

    private void message() {
        ChatDialog.show(this, id, "Percakapan dengan anak", "Anda", "Anak", (text, ok) -> Ui.run(this, () -> {
            Api.rpc(this, "send_command", Api.args("p_id", id, "p_type", "message", "p_body", text));
            Chat.add(this, id, true, text);
            ok.run();
        }));
    }

    private void offlineCode() {
        String sec = dev == null ? "" : dev.optString("unlock_secret");
        if (sec.isEmpty()) sec = Store.get(this, "usec_" + id);
        if (sec.isEmpty()) { Ui.toast(this, "Kode belum tersedia. Jalankan ulang schema.sql di Supabase lalu muat ulang."); return; }
        long ctr = System.currentTimeMillis() / OfflineCode.STEP;
        String c = OfflineCode.code(sec, ctr);
        String shown = c.length() == 6 ? c.substring(0, 3) + " " + c.substring(3) : c;
        String until = new java.text.SimpleDateFormat("HH:mm", java.util.Locale.getDefault()).format(new java.util.Date((ctr + 1) * OfflineCode.STEP));
        TextView t = new TextView(this);
        t.setText(shown);
        t.setTextSize(40);
        t.setGravity(android.view.Gravity.CENTER);
        t.setPadding(0, Ui.dp(this, 16), 0, Ui.dp(this, 8));
        t.setTextIsSelectable(true);
        new android.app.AlertDialog.Builder(this).setTitle("🔑 Kode buka kunci offline").setView(t)
                .setMessage("Berikan kode ini ke anak (lewat telepon/WA ke orang lain). Berganti pukul " + until
                        + ", sekali pakai, hanya bisa dimasukkan saat HP anak offline, lalu HP terbuka 30 menit.")
                .setPositiveButton("Tutup", null).show();
    }

    private void offlineLock() {
        final String[] names = {"Mati", "10 menit", "30 menit", "1 jam", "2 jam"};
        final int[] vals = {0, 10, 30, 60, 120};
        int cur = dev == null ? 0 : dev.optInt("offline_lock_min", 0), sel = 0;
        for (int i = 0; i < vals.length; i++) if (vals[i] == cur) sel = i;
        new android.app.AlertDialog.Builder(this).setTitle("Kunci otomatis bila HP anak offline")
                .setSingleChoiceItems(names, sel, (d, w) -> {
                    d.dismiss();
                    Ui.run(this, () -> {
                        Api.rpc(this, "set_offline_lock", Api.args("p_id", id, "p_min", vals[w]));
                        done(vals[w] == 0 ? "Kunci otomatis offline dimatikan"
                                : "HP anak terkunci otomatis bila offline lebih dari " + names[w]
                                + " dan terbuka lagi saat tersambung (bila tidak sedang dikunci). Wi-Fi/data mati, mode pesawat, atau gangguan sinyal ikut dihitung.");
                    });
                }).setNegativeButton("Batal", null).show();
    }

    private void togglePerms() {
        if (dev == null) return;
        boolean hide = !dev.optBoolean("perms_hidden", false);
        Ui.run(this, () -> {
            Api.rpc(this, "set_perms_hidden", Api.args("p_id", id, "p_hidden", hide));
            done(hide ? "Menu izin disembunyikan di HP anak" : "Menu izin akan tampil lagi di HP anak");
        });
    }

    private void history() {
        Ui.run(this, () -> {
            JSONArray a = (JSONArray) Api.rpc(this, "get_history", Api.args("p_id", id, "p_hours", 24));
            runOnUiThread(() -> {
                js("trail(" + a.toString() + ")");
                Ui.toast(this, a.length() + " titik jejak");
            });
        });
    }

    private void saveRules(String start, String end, JSONArray zones, String phone, String okMsg) {
        Object[] v = {"p_id", id, "p_sleep_start", start, "p_sleep_end", end, "p_zones", zones, "p_phone", phone};
        Ui.run(this, () -> { Api.rpc(this, "set_rules", Api.args(v)); done(okMsg); });
    }

    private void rules() {
        if (dev == null) return;
        LinearLayout l = Ui.column(this);
        Ui.text(l, "Jam tidur (HP terkunci otomatis). Kosongkan untuk mematikan.", 14);
        EditText from = Ui.input(l, "Mulai, contoh 21:00", InputType.TYPE_CLASS_DATETIME);
        EditText to = Ui.input(l, "Selesai, contoh 05:00", InputType.TYPE_CLASS_DATETIME);
        from.setText(dev.optString("sleep_start"));
        to.setText(dev.optString("sleep_end"));
        new AlertDialog.Builder(this).setTitle("Aturan").setView(l).setNegativeButton("Batal", null)
                .setPositiveButton("Simpan", (d, w) -> {
                    String a = from.getText().toString().trim(), b = to.getText().toString().trim();
                    String re = "([01]\\d|2[0-3]):[0-5]\\d";
                    if (!(a.isEmpty() && b.isEmpty()) && !(a.matches(re) && b.matches(re))) {
                        Ui.toast(this, "Format jam harus JJ:MM, contoh 05:00. Aturan tidak disimpan.");
                        return;
                    }
                    JSONArray z = dev.optJSONArray("zones");
                    saveRules(a, b, z == null ? new JSONArray() : z, dev.optString("parent_phone"), "Aturan disimpan");
                }).show();
    }

    private void zonesDialog() {
        if (dev == null) return;
        final JSONArray z;
        try { z = new JSONArray(dev.optJSONArray("zones") == null ? "[]" : dev.optJSONArray("zones").toString()); }
        catch (Exception e) { return; }
        LinearLayout box = Ui.column(this);
        LinearLayout items = new LinearLayout(this);
        items.setOrientation(LinearLayout.VERTICAL);
        Ui.add(box, items);
        Runnable[] redraw = new Runnable[1];
        redraw[0] = () -> {
            items.removeAllViews();
            if (z.length() == 0) Ui.text(items, "Belum ada zona.", 14);
            for (int i = 0; i < z.length(); i++) {
                JSONObject o = z.optJSONObject(i);
                int idx = i;
                Ui.dangerButton(items, "🗑 " + o.optString("n") + " (" + o.optInt("r") + " m)", () -> { z.remove(idx); redraw[0].run(); });
            }
        };
        redraw[0].run();
        Ui.text(box, "Tambah zona di posisi anak sekarang:", 14);
        EditText name = Ui.input(box, "Nama, contoh Rumah / Sekolah", InputType.TYPE_CLASS_TEXT);
        EditText radius = Ui.input(box, "Radius meter, contoh 150", InputType.TYPE_CLASS_NUMBER);
        Ui.primaryButton(box, "+ Tambah", () -> {
            int r;
            try { r = Integer.parseInt(radius.getText().toString().trim()); } catch (Exception e) { r = 0; }
            String n = name.getText().toString().trim();
            if (Double.isNaN(lat)) { Ui.toast(this, "Posisi anak belum diketahui"); return; }
            if (n.isEmpty() || r < 50 || r > 5000) { Ui.toast(this, "Isi nama dan radius 50 sampai 5000 meter"); return; }
            if (z.length() >= 8) { Ui.toast(this, "Maksimal 8 zona"); return; }
            try { z.put(new JSONObject().put("n", n.length() > 20 ? n.substring(0, 20) : n).put("lat", lat).put("lon", lon).put("r", r)); }
            catch (Exception e) { return; }
            name.setText("");
            redraw[0].run();
        });
        android.widget.ScrollView s = new android.widget.ScrollView(this);
        s.addView(box);
        new AlertDialog.Builder(this).setTitle("Zona").setView(s).setNegativeButton("Batal", null)
                .setPositiveButton("Simpan", (d, w) -> saveRules(dev.optString("sleep_start"), dev.optString("sleep_end"),
                        z, dev.optString("parent_phone"), "Zona disimpan")).show();
    }

    private void remove() {
        new AlertDialog.Builder(this).setTitle("Hapus perangkat?")
                .setMessage("Pemantauan di HP anak berhenti, semua kontrol dan perlindungan dilepas, dan riwayatnya dihapus. "
                        + "HP anak perlu online. Lalu HP anak diminta menghapus aplikasinya: anak perlu menekan OK pada layar konfirmasi Android.")
                .setNegativeButton("Batal", null)
                .setPositiveButton("Hapus", (d, w) -> Ui.run(this, () -> {
                    Api.rpc(this, "remove_device", Api.args("p_id", id));
                    runOnUiThread(this::finish);
                })).show();
    }

    private static final String MAP = "<!doctype html><meta name='viewport' content='width=device-width,initial-scale=1'>"
            + "<link rel='stylesheet' href='https://unpkg.com/leaflet@1.9.4/dist/leaflet.css'>"
            + "<script src='https://unpkg.com/leaflet@1.9.4/dist/leaflet.js'></script>"
            + "<style>html,body,#m{height:100%;margin:0}</style><div id='m'></div><script>"
            + "var m=L.map('m').setView([-2.5,118],4),p,c,zs=[],t,first=true;"
            + "L.tileLayer('https://tile.openstreetmap.org/{z}/{x}/{y}.png',{maxZoom:19,attribution:'© OpenStreetMap'}).addTo(m);"
            + "function upd(a,o,r){var x=[a,o];if(!p){p=L.circleMarker(x,{radius:9,color:'#fff',fillColor:'#0f766e',fillOpacity:1}).addTo(m);"
            + "c=L.circle(x,{radius:r,weight:1}).addTo(m)}p.setLatLng(x);c.setLatLng(x);c.setRadius(r);"
            + "if(first){m.setView(x,16);first=false}else m.panTo(x)}"
            + "function zones(a){zs.forEach(function(x){m.removeLayer(x)});zs=[];a.forEach(function(q){var c=L.circle([q.lat,q.lon],{radius:q.r,color:'#16a34a'}).addTo(m);"
            + "var e=document.createElement('div');e.textContent=q.n;c.bindTooltip(e,{permanent:true});zs.push(c)})}"
            + "function trail(q){if(t)m.removeLayer(t);t=L.polyline(q,{color:'#ea580c'}).addTo(m);if(q.length>1)m.fitBounds(t.getBounds())}"
            + "</script>";
}

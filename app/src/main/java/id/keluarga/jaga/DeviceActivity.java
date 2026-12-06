package id.keluarga.jaga;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.graphics.BitmapFactory;
import android.graphics.Color;
import android.graphics.Typeface;
import android.media.MediaPlayer;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.InputType;
import android.view.Gravity;
import android.view.ViewGroup;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import org.json.JSONArray;
import org.json.JSONObject;
import java.io.File;
import java.io.FileOutputStream;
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
    private TextView headerTitle, statusBadge, status, usage;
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
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setFitsSystemWindows(true);
        root.setBackgroundColor(Ui.BG_MAIN);

        // Header Teal dengan tombol kembali dan badge status langsung
        LinearLayout bar = new LinearLayout(this);
        bar.setOrientation(LinearLayout.HORIZONTAL);
        bar.setGravity(Gravity.CENTER_VERTICAL);
        bar.setBackgroundColor(Ui.PRIMARY);
        bar.setPadding(Ui.dp(this, 8), Ui.dp(this, 12), Ui.dp(this, 16), Ui.dp(this, 12));
        TextView back = new TextView(this);
        back.setText("←");
        back.setTextSize(20);
        back.setTextColor(Color.WHITE);
        back.setTypeface(Typeface.DEFAULT_BOLD);
        back.setPadding(Ui.dp(this, 10), Ui.dp(this, 4), Ui.dp(this, 12), Ui.dp(this, 4));
        back.setOnClickListener(v -> finish());
        bar.addView(back);

        headerTitle = new TextView(this);
        headerTitle.setText("Perangkat Anak");
        headerTitle.setTextSize(19);
        headerTitle.setTextColor(Color.WHITE);
        headerTitle.setTypeface(Typeface.DEFAULT_BOLD);
        bar.addView(headerTitle, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        statusBadge = Ui.badge(this, "Memuat…", Ui.PRIMARY_TINT, Ui.PRIMARY);
        bar.addView(statusBadge);
        root.addView(bar, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        // Peta Leaflet
        map = new WebView(this);
        map.getSettings().setJavaScriptEnabled(true);
        map.getSettings().setUserAgentString(map.getSettings().getUserAgentString() + " JagaKeluarga/1.0");
        map.setWebViewClient(new WebViewClient() {
            @Override public void onPageFinished(WebView v, String url) { mapReady = true; drawAll(); }
        });
        map.loadDataWithBaseURL("https://jagakeluarga.app/", MAP, "text/html", "utf-8", null);
        int h = getResources().getDisplayMetrics().heightPixels * 36 / 100;
        root.addView(map, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, h));

        LinearLayout l = Ui.column(this);

        // Kartu 1: Status Perangkat
        LinearLayout statusCard = Ui.addCard(l);
        Ui.sectionTitle(statusCard, "STATUS PERANGKAT");
        status = Ui.text(statusCard, "Memuat data perangkat…", 14);

        // Kartu 2: Aksi Cepat (Grid 2x2)
        LinearLayout quickCard = Ui.addCard(l);
        Ui.sectionTitle(quickCard, "AKSI CEPAT");
        LinearLayout row1 = Ui.gridRow(quickCard);
        Ui.gridCell(row1, "🔒 Kunci HP", Ui.PRIMARY, 0, Color.WHITE, false, () -> lock(true));
        Ui.gridCell(row1, "🔓 Buka Kunci", Ui.PRIMARY_SOFT, Ui.PRIMARY_BORDER, Ui.PRIMARY, true, () -> lock(false));
        LinearLayout row2 = Ui.gridRow(quickCard);
        Ui.gridCell(row2, "🔔 Bunyikan Alarm", Ui.BG_CARD, Ui.BORDER_INPUT, Ui.TEXT_MAIN, false, () -> command("ring", ""));
        Ui.gridCell(row2, "✉️ Chat Anak", Ui.BG_CARD, Ui.BORDER_INPUT, Ui.TEXT_MAIN, true, this::message);

        // Kartu 3: Cek Sekitar (Grid 3 kolom)
        LinearLayout mediaCard = Ui.addCard(l);
        Ui.sectionTitle(mediaCard, "CEK SEKITAR (CARI HP)");
        LinearLayout mediaRow = Ui.gridRow(mediaCard);
        Ui.gridCell(mediaRow, "📷 Belakang", Ui.BG_CARD, Ui.BORDER_INPUT, Ui.TEXT_MAIN, false, () -> command("photo", "back"));
        Ui.gridCell(mediaRow, "🤳 Depan", Ui.BG_CARD, Ui.BORDER_INPUT, Ui.TEXT_MAIN, false, () -> command("photo", "front"));
        Ui.gridCell(mediaRow, "🎤 Suara 15d", Ui.BG_CARD, Ui.BORDER_INPUT, Ui.TEXT_MAIN, true, () -> command("audio", ""));

        // Kartu 4: Lokasi & Jadwal
        LinearLayout rulesCard = Ui.addCard(l);
        Ui.sectionTitle(rulesCard, "LOKASI & ATURAN");
        LinearLayout mapRow = Ui.gridRow(rulesCard);
        Ui.gridCell(mapRow, "🕘 Jejak 24 Jam", Ui.PRIMARY_SOFT, Ui.PRIMARY_BORDER, Ui.PRIMARY, false, this::history);
        Ui.gridCell(mapRow, "🗺️ Google Maps", Ui.BG_CARD, Ui.BORDER_INPUT, Ui.TEXT_MAIN, true, () -> {
            if (Double.isNaN(lat)) return;
            try {
                startActivity(new Intent(Intent.ACTION_VIEW,
                        Uri.parse("https://www.google.com/maps/search/?api=1&query=" + lat + "," + lon)));
            } catch (Exception e) { Ui.toast(this, "Tidak ada aplikasi peta/browser"); }
        });
        Ui.secondaryButton(rulesCard, "📍 Zona (Rumah, Sekolah, dll.)", this::zonesDialog);
        Ui.secondaryButton(rulesCard, "⚙️ Jam tidur otomatis", this::rules);
        Ui.secondaryButton(rulesCard, "📱 Aplikasi yang boleh dibuka saat terkunci", () -> startActivity(new Intent(this, AppsActivity.class).putExtra("id", id)));

        // Kartu 5: Pemakaian Aplikasi
        LinearLayout usageCard = Ui.addCard(l);
        Ui.sectionTitle(usageCard, "PEMAKAIAN APLIKASI HARI INI");
        usage = Ui.mutedText(usageCard, "Memuat perkiraan pemakaian…", 14);

        // Kartu 6: Keamanan & Sistem
        LinearLayout sysCard = Ui.addCard(l);
        Ui.sectionTitle(sysCard, "KEAMANAN & SISTEM");
        Ui.secondaryButton(sysCard, "📴 Kunci otomatis bila HP anak offline", this::offlineLock);
        Ui.secondaryButton(sysCard, "🔑 Kode buka kunci (saat HP anak offline)", this::offlineCode);
        permBtn = Ui.secondaryButton(sysCard, "🙈 Sembunyikan menu izin di HP anak", this::togglePerms);

        Ui.dangerButton(l, "🗑 Hapus perangkat ini", this::remove);

        ScrollView s = new ScrollView(this);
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
        if (!busy.compareAndSet(false, true)) return;
        Ui.IO.execute(() -> {
            try {
                Object o = Api.rpc(this, "watch_device", Api.args("p_id", id));
                fails = 0;
                if (o instanceof JSONObject) { JSONObject d = (JSONObject) o; runOnUiThread(() -> show(d)); }
                else if (o == JSONObject.NULL) runOnUiThread(this::finish);
            } catch (Exception e) {
                if (++fails == 3) Ui.toast(this, "Koneksi bermasalah, mencoba lagi…");
            } finally { busy.set(false); }
        });
    }

    private void show(JSONObject d) {
        if (isDestroyed()) return;
        dev = d;
        if (!d.optString("unlock_secret").isEmpty()) Store.p(this).edit().putString("usec_" + id, d.optString("unlock_secret")).apply();
        if (permBtn != null) permBtn.setText(d.optBoolean("perms_hidden", false)
                ? "👁️ Tampilkan menu izin di HP anak" : "🙈 Sembunyikan menu izin di HP anak");
        checkMedia(d);
        String name = d.optString("name");
        setTitle(name);
        if (headerTitle != null) headerTitle.setText(name);
        if (!d.isNull("lat") && !d.isNull("loc_at")) {
            long t = parse(d.optString("loc_at"));
            if (t >= fixAt) { fixAt = t; lat = d.optDouble("lat"); lon = d.optDouble("lon"); drawPoint(d.optDouble("acc", 0)); }
        }
        drawZone();
        describe();
        StringBuilder u = new StringBuilder();
        JSONArray a = d.optJSONArray("usage");
        if (a == null || a.length() == 0) u.append("Belum ada data / izin akses pemakaian belum diberikan.");
        else for (int i = 0; i < a.length(); i++) {
            JSONObject x = a.optJSONObject(i);
            u.append("• ").append(x.optString("app")).append(": ").append(x.optInt("min")).append(" menit");
            if (i < a.length() - 1) u.append("
");
        }
        usage.setText(u.toString());
    }

    private void describe() {
        if (dev == null) return;
        SimpleDateFormat f = new SimpleDateFormat("d MMM HH:mm:ss", new Locale("id", "ID"));
        long seen = dev.isNull("last_seen") ? 0 : parse(dev.optString("last_seen"));
        boolean online = System.currentTimeMillis() - seen < 90000;
        boolean locked = dev.optBoolean("locked");
        if (statusBadge != null) {
            statusBadge.setText(online ? "● Online" : "● Offline");
            statusBadge.setBackground(Ui.roundBg(online ? Ui.SUCCESS_SOFT : Ui.DANGER_SOFT, 0, 0, Ui.dp(this, 99)));
            statusBadge.setTextColor(online ? Ui.PRIMARY : Ui.DANGER);
        }
        String s = (online ? "🟢 Online" : "🔴 Offline" + (seen > 0 ? " (terakhir " + f.format(new Date(seen)) + ")" : ""))
                + "
📍 Lokasi: " + (fixAt > 0 ? f.format(new Date(fixAt)) : "belum ada")
                + "
🔋 Baterai: " + (dev.isNull("battery") ? "?" : dev.optInt("battery") + "%")
                + (dev.optBoolean("charging") ? " (mengisi daya)" : "")
                + "
🔒 Status kunci: " + (locked ? "TERKUNCI" : "Terbuka");
        if (!dev.isNull("admin_ok") && !dev.optBoolean("admin_ok")) s += "
⚠️ Admin perangkat belum aktif di HP anak";
        if (!dev.isNull("overlay_ok") && !dev.optBoolean("overlay_ok")) s += "
⚠️ Izin layar kunci belum aktif di HP anak";
        status.setText(s);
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
        String label = type.equals("photo") ? "📷 Mengambil foto… (ikon kamera akan tampil di HP anak)"
                : type.equals("audio") ? "🎤 Merekam 15 detik… (ikon mikrofon akan tampil di HP anak)"
                : "Perintah dikirim";
        Ui.run(this, () -> {
            Api.rpc(this, "send_command", Api.args("p_id", id, "p_type", type, "p_body", body));
            if (type.equals("photo") || type.equals("audio")) { mediaBusy = true; Ui.toast(this, label); }
            else done(label);
        });
    }

    /** Media baru (foto/suara) dari HP anak: unduh dan tampilkan/putar. */
    private void checkMedia(JSONObject d) {
        long at = d.isNull("last_media_at") ? 0 : parse(d.optString("last_media_at"));
        String path = d.optString("last_media_path");
        String kind = d.optString("last_media_kind");
        if (!mediaSeeded) { mediaSeeded = true; lastMediaAt = at; return; }
        if (at == 0 || at <= lastMediaAt || path.isEmpty()) return;
        lastMediaAt = at;
        mediaBusy = false;
        Ui.IO.execute(() -> {
            try {
                byte[] data = Api.downloadMedia(this, path);
                runOnUiThread(() -> { if (!isDestroyed()) showMedia(kind, data); });
            } catch (Exception e) {
                runOnUiThread(() -> Ui.toast(this, "Gagal mengambil media: " + e.getMessage()));
            }
        });
    }

    private void showMedia(String kind, byte[] data) {
        if ("photo".equals(kind)) {
            ImageView iv = new ImageView(this);
            android.graphics.Bitmap bmp = BitmapFactory.decodeByteArray(data, 0, data.length);
            if (bmp == null) { Ui.toast(this, "Foto diterima tetapi tidak bisa dibaca"); return; }
            iv.setImageBitmap(bmp);
            iv.setAdjustViewBounds(true);
            new AlertDialog.Builder(this).setTitle("Foto dari HP anak").setView(iv)
                    .setPositiveButton("Tutup", null).show();
        } else if ("audio".equals(kind)) {
            try {
                File f = File.createTempFile("jaga_play", ".m4a", getCacheDir());
                try (FileOutputStream o = new FileOutputStream(f)) { o.write(data); }
                MediaPlayer mp = new MediaPlayer();
                mp.setDataSource(f.getAbsolutePath());
                mp.setOnCompletionListener(MediaPlayer::release);
                mp.prepare();
                mp.start();
                Ui.toast(this, "🔊 Memutar rekaman suara…");
            } catch (Exception e) { Ui.toast(this, "Gagal memutar: " + e.getMessage()); }
        }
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
        t.setTextColor(Ui.PRIMARY);
        t.setTypeface(Typeface.MONOSPACE, Typeface.BOLD);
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
        Ui.mutedText(l, "Jam tidur (HP terkunci otomatis). Kosongkan untuk mematikan.", 14);
        EditText from = Ui.input(l, "Mulai, contoh 21:00", InputType.TYPE_CLASS_DATETIME);
        EditText to = Ui.input(l, "Selesai, contoh 05:00", InputType.TYPE_CLASS_DATETIME);
        from.setText(dev.optString("sleep_start"));
        to.setText(dev.optString("sleep_end"));
        new AlertDialog.Builder(this).setTitle("Aturan Jam Tidur").setView(l).setNegativeButton("Batal", null)
                .setPositiveButton("Simpan", (d, w) -> {
                    String a = from.getText().toString().trim(), b = to.getText().toString().trim();
                    String re = "([01]\d|2[0-3]):[0-5]\d";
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
            if (z.length() == 0) Ui.mutedText(items, "Belum ada zona.", 14);
            for (int i = 0; i < z.length(); i++) {
                JSONObject o = z.optJSONObject(i);
                int idx = i;
                Ui.dangerButton(items, "🗑 " + o.optString("n") + " (" + o.optInt("r") + " m)", () -> { z.remove(idx); redraw[0].run(); });
            }
        };
        redraw[0].run();
        Ui.mutedText(box, "Tambah zona di posisi anak sekarang:", 14);
        EditText name = Ui.input(box, "Nama, contoh Rumah / Sekolah", InputType.TYPE_CLASS_TEXT);
        EditText radius = Ui.input(box, "Radius meter, contoh 150", InputType.TYPE_CLASS_NUMBER);
        Ui.softButton(box, "+ Tambah zona", () -> {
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

package id.keluarga.jaga;

import android.Manifest;
import android.app.Activity;
import android.app.AppOpsManager;
import android.app.admin.DevicePolicyManager;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.Bitmap;
import android.graphics.Typeface;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.PowerManager;
import android.os.Process;
import android.provider.Settings;
import android.view.Gravity;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import org.json.JSONObject;

/** Persetujuan, pemasangan (QR + kode), izin, dan tombol SOS di HP anak. */
public class ChildActivity extends Activity {
    private boolean formShown;
    private CheckBox consentBox;
    private LinearLayout pairBox;
    /** Naik setiap kali pemeriksaan kode dibatalkan atau dimulai ulang. */
    private volatile int pollGen;

    @Override protected void onCreate(Bundle b) { super.onCreate(b); }

    @Override protected void onResume() {
        super.onResume();
        if (!Store.get(this, "device").isEmpty()) { pollGen++; home(); return; }
        if (!formShown) consent();
        else if (consentBox != null && consentBox.isChecked()) beginPairing();
    }

    @Override protected void onPause() { super.onPause(); pollGen++; }

    @Override public void onRequestPermissionsResult(int code, String[] p, int[] r) { onResume(); }

    private void consent() {
        formShown = true;
        LinearLayout l = Ui.column(this);
        LinearLayout info = Ui.card(l);
        Ui.cardTitle(info, "Setelah dipasang, orang tuamu dapat:");
        for (String line : new String[]{"📍 melihat lokasi HP ini dan riwayat 7 hari",
                "🔒 mengunci layar dan mengatur jam tidur",
                "🔔 membunyikan alarm dan mengirim pesan",
                "🔋 melihat baterai dan lama pemakaian aplikasi"})
            Ui.body(info, line);
        Ui.notice(info, "Aplikasi ini TIDAK membaca chat, SMS, foto, mikrofon, atau kamera. "
                + "Selama aktif, selalu ada notifikasi di HP.", Ui.OK_TEXT, Ui.OK_BG, Ui.OK_BG);

        LinearLayout agree = Ui.card(l);
        consentBox = new CheckBox(this);
        consentBox.setText("Saya sudah membaca dan HP ini dipantau dengan sepengetahuan saya");
        consentBox.setTextColor(Ui.TEXT);
        consentBox.setTextSize(14);
        Ui.add(agree, consentBox);
        Ui.caption(agree, "Centang di atas, lalu QR dan kode pemasangan akan muncul.");
        pairBox = new LinearLayout(this);
        pairBox.setOrientation(LinearLayout.VERTICAL);
        Ui.add(agree, pairBox);
        consentBox.setOnCheckedChangeListener((v, on) -> {
            if (on) beginPairing();
            else { pollGen++; pairBox.removeAllViews(); }
        });
        Ui.screen(this, "Pemasangan HP Anak", "NESTLY", null, l);
    }

    /** Minta kode baru ke server, tampilkan QR + kode, lalu tunggu orang tua memindai. */
    private void beginPairing() {
        if (pairBox == null) return;
        final int gen = ++pollGen;
        pairBox.removeAllViews();
        Ui.caption(pairBox, "Menyiapkan kode…");
        new Thread(() -> {
            try {
                String code = newCode();
                Bitmap bmp = Qr.make("JAGA:" + code, 640);
                if (gen != pollGen) return;
                runOnUiThread(() -> { if (gen == pollGen) showCode(code, bmp); });
                poll(code, gen);
            } catch (Exception e) {
                if (gen != pollGen) return;
                String m = String.valueOf(e.getMessage());
                if (m.toLowerCase(java.util.Locale.ROOT).contains("anonymous sign-ins are disabled"))
                    m = "Login anonim belum diaktifkan di Supabase. Aktifkan \"Allow anonymous sign-ins\" di Authentication > Sign In / Providers, lalu tekan Coba lagi.";
                final String shown = m;
                runOnUiThread(() -> {
                    pairBox.removeAllViews();
                    Ui.warnNotice(pairBox, "Gagal menyiapkan kode: " + shown);
                    Ui.primaryButton(pairBox, "Coba lagi", this::beginPairing);
                });
            }
        }).start();
    }

    /** Pakai sesi anonim yang ada; bila gagal (sesi lama/rusak), buat sesi baru lalu coba sekali lagi. */
    private String newCode() throws Exception {
        try {
            if (Store.get(this, "access").isEmpty()) Api.signInAnonymous(this);
            return String.valueOf(Api.rpc(this, "child_start_pair", null));
        } catch (Exception first) {
            Store.put(this, "access", "");
            Store.put(this, "refresh", "");
            Api.signInAnonymous(this);
            return String.valueOf(Api.rpc(this, "child_start_pair", null));
        }
    }

    private void showCode(String code, Bitmap bmp) {
        pairBox.removeAllViews();
        Ui.body(pairBox, "Di HP orang tua: Tambah anak, lalu scan QR ini atau ketik kodenya.");
        ImageView iv = new ImageView(this);
        iv.setImageBitmap(bmp);
        iv.setAdjustViewBounds(true);
        iv.setBackground(Ui.shape(this, Ui.SURFACE, Ui.BORDER, 16));
        iv.setPadding(Ui.dp(this, 12), Ui.dp(this, 12), Ui.dp(this, 12), Ui.dp(this, 12));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(Ui.dp(this, 260), Ui.dp(this, 260));
        lp.gravity = Gravity.CENTER_HORIZONTAL;
        lp.topMargin = Ui.dp(this, 8);
        pairBox.addView(iv, lp);
        TextView t = Ui.tv(this, code.substring(0, 4) + " " + code.substring(4), 32, Ui.TEAL, true);
        t.setGravity(Gravity.CENTER);
        t.setTypeface(Typeface.MONOSPACE, Typeface.BOLD);
        t.setBackground(Ui.shape(this, Ui.TEAL_SOFT, 0, 12));
        t.setPadding(0, Ui.dp(this, 10), 0, Ui.dp(this, 10));
        pairBox.addView(t, Ui.margins(this, android.view.ViewGroup.LayoutParams.MATCH_PARENT, android.view.ViewGroup.LayoutParams.WRAP_CONTENT, 0, 12, 0, 4));
        Ui.caption(pairBox, "Menunggu orang tua… Kode berlaku 10 menit dan diperbarui otomatis.");
    }

    /** Dijalankan di thread terpisah: tanya server tiap 2 detik sampai kode dipakai. */
    private void poll(String code, int gen) {
        while (gen == pollGen) {
            try {
                JSONObject s = (JSONObject) Api.rpc(this, "child_pair_status", Api.args("p_code", code));
                String state = s.optString("state");
                if (state.equals("done")) {
                    // simpan walau layar sedang ditutup: perangkat sudah terdaftar di server
                    Store.put(this, "device", s.getString("id"));
                    Store.put(this, "role", "child");
                    if (gen == pollGen) runOnUiThread(this::home);
                    return;
                }
                if (state.equals("expired") || state.equals("none")) {
                    if (gen == pollGen) runOnUiThread(this::beginPairing);
                    return;
                }
            } catch (Exception ignored) { /* jaringan putus sebentar: coba lagi */ }
            try { Thread.sleep(2000); } catch (InterruptedException e) { return; }
        }
    }

    private boolean has(String perm) { return checkSelfPermission(perm) == PackageManager.PERMISSION_GRANTED; }

    private boolean usageAllowed() {
        AppOpsManager ops = (AppOpsManager) getSystemService(Context.APP_OPS_SERVICE);
        return ops.checkOpNoThrow(AppOpsManager.OPSTR_GET_USAGE_STATS, Process.myUid(), getPackageName()) == AppOpsManager.MODE_ALLOWED;
    }

    /** Penjaga Pengaturan aktif? Layanan yang sedang berjalan dianggap aktif; selain itu baca daftar Aksesibilitas yang menyala. */
    private boolean guardOn() {
        if (GuardService.connected) return true;
        String s = Settings.Secure.getString(getContentResolver(), Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES);
        if (s == null) return false;
        for (String part : s.split(":")) {
            android.content.ComponentName cn = android.content.ComponentName.unflattenFromString(part.trim());
            if (cn != null && cn.getPackageName().equals(getPackageName()) && cn.getClassName().endsWith("GuardService")) return true;
        }
        return false;
    }

    private void step(LinearLayout l, boolean done, String label, String hint, Runnable action) {
        Ui.checkRow(l, done, label, hint, () -> {
            try { action.run(); } catch (Exception e) { Ui.toast(this, "Buka lewat Pengaturan HP: " + label); }
        });
    }

    private void askMessage() {
        ChatDialog.show(this, "child", "Pesan dengan orang tua", "Saya", "Orang tua",
                (text, ok) -> ChildActions.message(this, text, ok));
    }

    private void allowRow(LinearLayout l, String type, String label) {
        Ui.checkRow(l, ChildActions.allowed(this, type), label, null, () -> toggleAllow(type, label));
    }

    private void toggleAllow(String type, String label) {
        boolean now = !ChildActions.allowed(this, type);
        Store.p(this).edit().putBoolean("allow_" + type, now).apply();
        if (!now && type.equals("ring") && ChildService.inst != null) ChildService.inst.stopRing(); // alarm yang sedang bunyi ikut berhenti
        home();
        Ui.IO.execute(() -> {
            try {
                ChildActions.pushAllow(this);
                Api.rpc(this, "add_alert", Api.args("p_id", Store.get(this, "device"), "p_kind", "izin",
                        "p_body", (now ? "✅ Anak mengizinkan: " : "🚫 Anak mematikan izin: ") + label.substring(3)));
            } catch (Exception ignored) { } // offline: disinkronkan lagi saat menu izin dibuka
        });
    }

    private void hidePerms() {
        new android.app.AlertDialog.Builder(this).setTitle("Sembunyikan menu izin?")
                .setMessage("Menu izin akan hilang dari layar ini. Hanya orang tua yang bisa menampilkannya lagi dari aplikasi mereka.")
                .setPositiveButton("Simpan & sembunyikan", (d, w) -> Ui.IO.execute(() -> {
                    try {
                        Api.rpc(this, "set_perms_hidden", Api.args("p_id", Store.get(this, "device"), "p_hidden", true));
                        Store.p(this).edit().putBoolean("perms_hidden", true).apply();
                        runOnUiThread(this::home);
                    } catch (Exception e) { Ui.toast(this, "Gagal, cek internet: " + e.getMessage()); }
                }))
                .setNegativeButton("Batal", null).show();
    }

    /** Samakan dengan pilihan orang tua (mereka bisa menampilkan/menyembunyikan menu dari HP mereka). */
    private void syncPerms() {
        Ui.IO.execute(() -> {
            try {
                Object o = Api.rpc(this, "get_device", Api.args("p_id", Store.get(this, "device")));
                if (!(o instanceof org.json.JSONObject)) return;
                org.json.JSONObject dj = (org.json.JSONObject) o;
                boolean push = false;
                for (String t : ChildActions.REMOTE) {
                    String k = "allow_" + t;
                    boolean sv = dj.optBoolean(k, true);
                    if (!Store.p(this).contains(k)) Store.p(this).edit().putBoolean(k, sv).apply();
                    else if (Store.p(this).getBoolean(k, true) != sv) push = true;
                }
                if (push) { try { ChildActions.pushAllow(this); } catch (Exception ignored) { } }
                boolean srv = dj.optBoolean("perms_hidden", false);
                if (srv != Store.p(this).getBoolean("perms_hidden", false)) {
                    Store.p(this).edit().putBoolean("perms_hidden", srv).apply();
                    runOnUiThread(() -> { if (!isDestroyed()) home(); });
                }
            } catch (Exception ignored) { }
        });
    }

    /** Tombol chat mengambang di kanan: 💬 orang tua (teal), 👨‍👩‍👧 ruang keluarga (kuning). */
    private void addChatFabs() {
        Ui.addFabs(this,
                Ui.fab(this, "👨‍👩‍👧", Ui.WARN, () -> startActivity(new Intent(this, FamilyChatActivity.class))),
                Ui.fab(this, "💬", Ui.TEAL, this::askMessage));
    }

    private void home() {
        LinearLayout l = Ui.column(this);
        l.setPadding(l.getPaddingLeft(), l.getPaddingTop(), l.getPaddingRight(), Ui.dp(this, 150)); // ruang untuk tombol mengambang

        // Aksi anak
        LinearLayout acts = Ui.card(l);
        Ui.cardTitle(acts, "Aksi cepat");
        Ui.gridRow(acts,
                Ui.primary(this, "✅ Saya sudah sampai", () -> ChildActions.arrived(this)),
                Ui.secondary(this, "⏰ Minta tambahan waktu", () -> ChildActions.requestTime(this)));
        Ui.caption(acts, "Chat: ketuk 💬 (orang tua) atau 👨‍👩‍👧 (ruang keluarga) di kanan bawah.");

        // SOS merah lembut
        Button sos = Ui.dangerButton(l, "🆘 SOS — minta bantuan orang tua", () -> ChildActions.sos(this));
        sos.setMinHeight(Ui.dp(this, 56));
        sos.setMinimumHeight(Ui.dp(this, 56));
        sos.setTextSize(16);
        ((LinearLayout.LayoutParams) sos.getLayoutParams()).bottomMargin = Ui.dp(this, 12);
        ((LinearLayout.LayoutParams) sos.getLayoutParams()).topMargin = Ui.dp(this, 4);

        final boolean hidden = Store.p(this).getBoolean("perms_hidden", false);
        if (hidden) {
            LinearLayout card = Ui.card(l);
            Ui.cardTitle(card, "🔒 Menu izin disembunyikan");
            Ui.caption(card, "Orang tua dapat menampilkannya lagi dari aplikasi mereka.");
            Ui.caption(card, "Untuk berhenti dipantau, minta orang tua menghapus perangkat ini dari aplikasinya.");
            Ui.screen(this, "HP Anak", "Terhubung dengan orang tua", null, l);
            addChatFabs();
            boolean fine0 = has(Manifest.permission.ACCESS_FINE_LOCATION);
            if (fine0) {
                try { startForegroundService(new Intent(this, ChildService.class)); }
                catch (Exception e) { Ui.toast(this, "Layanan gagal dimulai: " + e.getMessage()); }
            }
            syncPerms();
            return;
        }

        boolean fine = has(Manifest.permission.ACCESS_FINE_LOCATION);
        boolean notif = Build.VERSION.SDK_INT < 33 || has(Manifest.permission.POST_NOTIFICATIONS);
        boolean background = Build.VERSION.SDK_INT < 29 || has(Manifest.permission.ACCESS_BACKGROUND_LOCATION);
        DevicePolicyManager dpm = getSystemService(DevicePolicyManager.class);
        ComponentName admin = new ComponentName(this, AdminReceiver.class);
        boolean adminOn = dpm.isAdminActive(admin);
        boolean overlay = Settings.canDrawOverlays(this);
        boolean usage = usageAllowed();
        boolean battery = getSystemService(PowerManager.class).isIgnoringBatteryOptimizations(getPackageName());
        boolean camMic = has(Manifest.permission.CAMERA) && has(Manifest.permission.RECORD_AUDIO);
        boolean guard = guardOn();
        boolean[] states = {fine && notif, background, adminOn, overlay, usage, battery, camMic, guard};
        int active = 0;
        for (boolean ok : states) if (ok) active++;

        // Checklist izin + ringkasan jumlah izin aktif
        LinearLayout perms = Ui.card(l);
        Ui.cardTitle(perms, "Izin aplikasi");
        LinearLayout sum = Ui.row(this);
        TextView cnt = Ui.tv(this, active + " dari " + states.length + " izin aktif", 14, Ui.TEXT, true);
        sum.addView(cnt, new LinearLayout.LayoutParams(0, android.view.ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        boolean all = active == states.length;
        sum.addView(Ui.badge(this, all ? "Lengkap" : "Belum lengkap", all ? Ui.OK_TEXT : Ui.WARN_TEXT, all ? Ui.OK_BG : Ui.WARN_BG));
        Ui.add(perms, sum);
        Ui.progress(perms, active, states.length);
        Ui.caption(perms, "Aktifkan semua izin, urut dari atas.");

        step(perms, states[0], "1. Lokasi akurat & notifikasi", null, () -> requestPermissions(Build.VERSION.SDK_INT >= 33
                ? new String[]{Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION, Manifest.permission.POST_NOTIFICATIONS}
                : new String[]{Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION}, 1));

        step(perms, states[1], "2. Lokasi: Izinkan sepanjang waktu", null, () -> {
            if (Build.VERSION.SDK_INT >= 29) requestPermissions(new String[]{Manifest.permission.ACCESS_BACKGROUND_LOCATION}, 2);
        });

        step(perms, states[2], "3. Admin perangkat (untuk mengunci)", null, () -> startActivity(
                new Intent(DevicePolicyManager.ACTION_ADD_DEVICE_ADMIN)
                        .putExtra(DevicePolicyManager.EXTRA_DEVICE_ADMIN, admin)
                        .putExtra(DevicePolicyManager.EXTRA_ADD_EXPLANATION, "Agar orang tua dapat mengunci layar HP ini.")));

        Uri pkg = Uri.parse("package:" + getPackageName());
        step(perms, states[3], "4. Tampil di atas aplikasi lain (layar kunci)", null,
                () -> startActivity(new Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, pkg)));
        step(perms, states[4], "5. Akses data pemakaian", null,
                () -> startActivity(new Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS)));
        step(perms, states[5], "6. Jangan batasi baterai", null, () -> startActivity(
                        new Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, pkg)));

        step(perms, states[6], "7. Kamera & mikrofon",
                "Hanya dipakai bila HP ini tertinggal dan orang tua perlu menemukannya; "
                        + "selalu tampil ikon kamera/mikrofon dan notifikasi saat dipakai",
                () -> requestPermissions(new String[]{Manifest.permission.CAMERA, Manifest.permission.RECORD_AUDIO}, 7));

        step(perms, states[7], "8. Penjaga Pengaturan (Aksesibilitas)",
                "Mencegah Pengaturan HP dipakai untuk mencopot aplikasi ini",
                () -> {
                    if (guardOn()) { // layar Aksesibilitas sengaja ditutup penjaga ini agar anak tidak bisa mematikannya
                        Ui.toast(this, "Sudah aktif ✅. Layar Aksesibilitas memang langsung ditutup oleh penjaga; untuk mematikannya, orang tua melepas perangkat ini dari aplikasi orang tua.");
                    } else startActivity(new Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS));
                });

        // Izin untuk orang tua: dicentang = boleh; tidak dicentang = aksi itu benar-benar berhenti di HP ini
        Ui.caption(perms, "Izinkan orang tua melakukan ini dari jauh. Bila tidak dicentang, aksinya tidak dijalankan di HP ini dan orang tua diberi tahu.");
        allowRow(perms, "ring", "🔔 Izin alarm");
        allowRow(perms, "photo", "📷 Izin ambil foto");
        allowRow(perms, "screenshot", "📸 Izin tangkapan layar");
        allowRow(perms, "audio", "🎤 Izin rekam suara");

        Ui.primaryButton(perms, "💾 Simpan & sembunyikan menu izin", this::hidePerms);
        Ui.caption(l, "Untuk berhenti dipantau, minta orang tua menghapus perangkat ini dari aplikasinya.");
        Ui.screen(this, "HP Anak", "Terhubung dengan orang tua", null, l);
        addChatFabs();
        syncPerms();

        if (fine) {
            try { startForegroundService(new Intent(this, ChildService.class)); }
            catch (Exception e) { Ui.toast(this, "Layanan gagal dimulai: " + e.getMessage()); }
        }
    }
}

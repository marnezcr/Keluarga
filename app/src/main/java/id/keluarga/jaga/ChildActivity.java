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
import android.graphics.Color;
import android.graphics.Typeface;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.PowerManager;
import android.os.Process;
import android.provider.Settings;
import android.view.Gravity;
import android.view.ViewGroup;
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

        LinearLayout infoCard = Ui.addCard(l);
        Ui.sectionTitle(infoCard, "TRANSPARANSI & PERSETUJUAN");
        Ui.text(infoCard, "Setelah dipasang, orang tuamu dapat:
• melihat lokasi HP ini dan riwayat 7 hari
"
                + "• mengunci layar dan mengatur jam tidur
• membunyikan alarm dan mengirim pesan
"
                + "• melihat baterai dan lama pemakaian aplikasi

"
                + "Aplikasi ini TIDAK membaca chat, SMS, foto, mikrofon, atau kamera. "
                + "Selama aktif, selalu ada notifikasi di HP.", 14);

        LinearLayout agreeBox = new LinearLayout(this);
        agreeBox.setOrientation(LinearLayout.VERTICAL);
        agreeBox.setBackground(Ui.roundBg(Ui.PRIMARY_SOFT, Ui.PRIMARY_BORDER, Ui.dp(this, 1), Ui.dp(this, 12)));
        agreeBox.setPadding(Ui.dp(this, 12), Ui.dp(this, 10), Ui.dp(this, 12), Ui.dp(this, 10));
        consentBox = new CheckBox(this);
        consentBox.setText("Saya sudah membaca dan HP ini dipantau dengan sepengetahuan saya");
        consentBox.setTextColor(Ui.TEXT_MAIN);
        consentBox.setTextSize(14);
        agreeBox.addView(consentBox);
        infoCard.addView(agreeBox);

        Ui.mutedText(infoCard, "Centang kotak di atas, lalu QR dan kode pemasangan akan muncul.", 13);

        pairBox = new LinearLayout(this);
        pairBox.setOrientation(LinearLayout.VERTICAL);
        Ui.add(l, pairBox);

        consentBox.setOnCheckedChangeListener((v, on) -> {
            if (on) beginPairing();
            else { pollGen++; pairBox.removeAllViews(); }
        });
        Ui.pageWithHeader(this, "Pemasangan HP Anak", "Hubungkan ke akun orang tua", false, l);
    }

    /** Minta kode baru ke server, tampilkan QR + kode, lalu tunggu orang tua memindai. */
    private void beginPairing() {
        if (pairBox == null) return;
        final int gen = ++pollGen;
        pairBox.removeAllViews();
        LinearLayout card = Ui.addCard(pairBox);
        Ui.mutedText(card, "Menyiapkan kode pemasangan…", 15);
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
                    m = "Login anonim belum diaktifkan di Supabase. Aktifkan "Allow anonymous sign-ins" di Authentication > Sign In / Providers, lalu tekan Coba lagi.";
                final String shown = m;
                runOnUiThread(() -> {
                    pairBox.removeAllViews();
                    LinearLayout errCard = Ui.addCard(pairBox);
                    Ui.text(errCard, "Gagal menyiapkan kode: " + shown, 14);
                    Ui.primaryButton(errCard, "Coba lagi", this::beginPairing);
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
        LinearLayout qrCard = Ui.addCard(pairBox);
        Ui.sectionTitle(qrCard, "PINDAI QR ATAU KETIK KODE");
        Ui.mutedText(qrCard, "Di HP orang tua: pilih Tambah anak, lalu scan QR ini atau ketik kodenya.", 14);
        ImageView iv = new ImageView(this);
        iv.setImageBitmap(bmp);
        iv.setAdjustViewBounds(true);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(Ui.dp(this, 240), Ui.dp(this, 240));
        lp.gravity = Gravity.CENTER_HORIZONTAL;
        lp.setMargins(0, Ui.dp(this, 8), 0, Ui.dp(this, 8));
        qrCard.addView(iv, lp);
        TextView t = Ui.text(qrCard, code.substring(0, 4) + " " + code.substring(4), 32);
        t.setGravity(Gravity.CENTER);
        t.setTextColor(Ui.PRIMARY);
        t.setTypeface(Typeface.MONOSPACE, Typeface.BOLD);
        Ui.mutedText(qrCard, "Menunggu orang tua… Kode berlaku 10 menit dan diperbarui otomatis.", 13);
    }

    /** Dijalankan di thread terpisah: tanya server tiap 2 detik sampai kode dipakai. */
    private void poll(String code, int gen) {
        while (gen == pollGen) {
            try {
                JSONObject s = (JSONObject) Api.rpc(this, "child_pair_status", Api.args("p_code", code));
                String state = s.optString("state");
                if (state.equals("done")) {
                    Store.put(this, "device", s.getString("id"));
                    Store.put(this, "role", "child");
                    if (gen == pollGen) runOnUiThread(this::home);
                    return;
                }
                if (state.equals("expired") || state.equals("none")) {
                    if (gen == pollGen) runOnUiThread(this::beginPairing);
                    return;
                }
            } catch (Exception ignored) { }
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

    private void step(LinearLayout l, boolean done, String label, Runnable action) {
        Button b = Ui.button(l, (done ? "✅ " : "⬜ ") + label, () -> {
            try { action.run(); } catch (Exception e) { Ui.toast(this, "Buka lewat Pengaturan HP: " + label); }
        });
        b.setGravity(Gravity.START | Gravity.CENTER_VERTICAL);
        b.setTextAlignment(android.view.View.TEXT_ALIGNMENT_VIEW_START);
        b.setBackground(Ui.roundBg(
                done ? Ui.SUCCESS_SOFT : Ui.BG_CARD,
                done ? Ui.PRIMARY_BORDER : Ui.BORDER_INPUT,
                Ui.dp(this, 1),
                Ui.dp(this, 12)));
        b.setTextColor(done ? Ui.PRIMARY : Ui.TEXT_MAIN);
    }

    private void askMessage() {
        ChatDialog.show(this, "child", "Pesan dengan orang tua", "Saya", "Orang tua",
                (text, ok) -> ChildActions.message(this, text, ok));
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
                boolean srv = ((org.json.JSONObject) o).optBoolean("perms_hidden", false);
                if (srv != Store.p(this).getBoolean("perms_hidden", false)) {
                    Store.p(this).edit().putBoolean("perms_hidden", srv).apply();
                    runOnUiThread(() -> { if (!isDestroyed()) home(); });
                }
            } catch (Exception ignored) { }
        });
    }

    private void home() {
        LinearLayout l = Ui.column(this);

        // Kartu Aksi Cepat (Grid 2x2)
        LinearLayout actionCard = Ui.addCard(l);
        Ui.sectionTitle(actionCard, "AKSI CEPAT");
        LinearLayout r1 = Ui.gridRow(actionCard);
        Ui.gridCell(r1, "✅ Sudah Sampai", Ui.PRIMARY_SOFT, Ui.PRIMARY_BORDER, Ui.PRIMARY, false, () -> ChildActions.arrived(this));
        Ui.gridCell(r1, "⏰ Minta Waktu", Ui.BG_CARD, Ui.BORDER_INPUT, Ui.TEXT_MAIN, true, () -> ChildActions.requestTime(this));
        LinearLayout r2 = Ui.gridRow(actionCard);
        Ui.gridCell(r2, "💬 Chat Orang Tua", Ui.BG_CARD, Ui.BORDER_INPUT, Ui.TEXT_MAIN, false, this::askMessage);
        Ui.gridCell(r2, "👨‍👩‍👧 Ruang Keluarga", Ui.BG_CARD, Ui.BORDER_INPUT, Ui.TEXT_MAIN, true, () -> startActivity(new Intent(this, FamilyChatActivity.class)));

        Ui.dangerSolidButton(l, "🆘 SOS — Minta Bantuan Orang Tua", () -> ChildActions.sos(this));

        final boolean hidden = Store.p(this).getBoolean("perms_hidden", false);
        if (hidden) {
            LinearLayout lockCard = Ui.addCard(l);
            Ui.text(lockCard, "🔒 Menu izin disembunyikan", 16);
            Ui.mutedText(lockCard, "Orang tua dapat menampilkannya lagi dari aplikasi mereka. Untuk berhenti dipantau, minta orang tua menghapus perangkat ini dari aplikasinya.", 14);
            Ui.pageWithHeader(this, "HP Anak Terhubung", "Dipantau dengan sepengetahuanmu", false, l);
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
        boolean step1 = fine && notif;
        boolean background = Build.VERSION.SDK_INT < 29 || has(Manifest.permission.ACCESS_BACKGROUND_LOCATION);
        DevicePolicyManager dpm = getSystemService(DevicePolicyManager.class);
        ComponentName admin = new ComponentName(this, AdminReceiver.class);
        boolean step3 = dpm.isAdminActive(admin);
        Uri pkg = Uri.parse("package:" + getPackageName());
        boolean step4 = Settings.canDrawOverlays(this);
        boolean step5 = usageAllowed();
        boolean step6 = getSystemService(PowerManager.class).isIgnoringBatteryOptimizations(getPackageName());
        boolean step7 = has(Manifest.permission.CAMERA) && has(Manifest.permission.RECORD_AUDIO);
        boolean step8 = guardOn();

        int activeCount = (step1 ? 1 : 0) + (background ? 1 : 0) + (step3 ? 1 : 0) + (step4 ? 1 : 0)
                + (step5 ? 1 : 0) + (step6 ? 1 : 0) + (step7 ? 1 : 0) + (step8 ? 1 : 0);

        LinearLayout permCard = Ui.addCard(l);
        LinearLayout permHead = new LinearLayout(this);
        permHead.setOrientation(LinearLayout.HORIZONTAL);
        permHead.setGravity(Gravity.CENTER_VERTICAL);
        permHead.setPadding(0, 0, 0, Ui.dp(this, 8));
        TextView pt = new TextView(this);
        pt.setText("IZIN PERANGKAT");
        pt.setTextSize(13);
        pt.setTextColor(Ui.PRIMARY);
        pt.setTypeface(Typeface.DEFAULT_BOLD);
        permHead.addView(pt, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        permHead.addView(Ui.badge(this, activeCount + "/8 Aktif",
                activeCount == 8 ? Ui.SUCCESS_SOFT : Ui.WARN_SOFT,
                activeCount == 8 ? Ui.PRIMARY : Ui.WARN));
        permCard.addView(permHead);
        Ui.mutedText(permCard, "Aktifkan semua izin (urut dari atas):", 13);

        step(permCard, step1, "1. Lokasi akurat & notifikasi", () -> requestPermissions(Build.VERSION.SDK_INT >= 33
                ? new String[]{Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION, Manifest.permission.POST_NOTIFICATIONS}
                : new String[]{Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION}, 1));

        step(permCard, background, "2. Lokasi: Izinkan sepanjang waktu", () -> {
            if (Build.VERSION.SDK_INT >= 29) requestPermissions(new String[]{Manifest.permission.ACCESS_BACKGROUND_LOCATION}, 2);
        });

        step(permCard, step3, "3. Admin perangkat (untuk mengunci)", () -> startActivity(
                new Intent(DevicePolicyManager.ACTION_ADD_DEVICE_ADMIN)
                        .putExtra(DevicePolicyManager.EXTRA_DEVICE_ADMIN, admin)
                        .putExtra(DevicePolicyManager.EXTRA_ADD_EXPLANATION, "Agar orang tua dapat mengunci layar HP ini.")));

        step(permCard, step4, "4. Tampil di atas aplikasi lain (layar kunci)",
                () -> startActivity(new Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, pkg)));
        step(permCard, step5, "5. Akses data pemakaian",
                () -> startActivity(new Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS)));
        step(permCard, step6, "6. Jangan batasi baterai", () -> startActivity(
                new Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, pkg)));

        step(permCard, step7,
                "7. Kamera & mikrofon (hanya dipakai bila HP ini tertinggal dan orang tua perlu menemukannya; "
                        + "selalu tampil ikon kamera/mikrofon dan notifikasi saat dipakai)",
                () -> requestPermissions(new String[]{Manifest.permission.CAMERA, Manifest.permission.RECORD_AUDIO}, 7));

        step(permCard, step8, "8. Penjaga Pengaturan (Aksesibilitas): mencegah Pengaturan HP dipakai untuk mencopot aplikasi ini",
                () -> {
                    if (guardOn()) {
                        Ui.toast(this, "Sudah aktif ✅. Layar Aksesibilitas memang langsung ditutup oleh penjaga; untuk mematikannya, orang tua melepas perangkat ini dari aplikasi orang tua.");
                    } else startActivity(new Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS));
                });

        Ui.softButton(permCard, "💾 Simpan & sembunyikan menu izin", this::hidePerms);
        Ui.mutedText(l, "Untuk berhenti dipantau, minta orang tua menghapus perangkat ini dari aplikasinya.", 13);
        Ui.pageWithHeader(this, "HP Anak Terhubung", "Dipantau dengan sepengetahuanmu", false, l);
        syncPerms();

        if (fine) {
            try { startForegroundService(new Intent(this, ChildService.class)); }
            catch (Exception e) { Ui.toast(this, "Layanan gagal dimulai: " + e.getMessage()); }
        }
    }
}

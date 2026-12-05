package id.keluarga.jaga;

import android.Manifest;
import android.app.Activity;
import android.app.AppOpsManager;
import android.app.admin.DevicePolicyManager;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.PowerManager;
import android.os.Process;
import android.provider.Settings;
import android.text.InputType;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.LinearLayout;
import org.json.JSONObject;

/** Persetujuan, pemasangan, izin, dan tombol SOS di HP anak. */
public class ChildActivity extends Activity {
    private boolean formShown;

    @Override protected void onCreate(Bundle b) { super.onCreate(b); }

    @Override protected void onResume() {
        super.onResume();
        if (Store.get(this, "device").isEmpty()) consent(); else home();
    }

    @Override public void onRequestPermissionsResult(int code, String[] p, int[] r) { onResume(); }

    private void consent() {
        if (formShown) return; // jangan hapus isian saat kembali ke layar
        formShown = true;
        LinearLayout l = Ui.column(this);
        Ui.text(l, "Pemasangan HP Anak", 24);
        Ui.text(l, "Setelah dipasang, orang tuamu dapat:\n• melihat lokasi HP ini dan riwayat 7 hari\n"
                + "• mengunci layar dan mengatur jam tidur\n• membunyikan alarm dan mengirim pesan\n"
                + "• melihat baterai dan lama pemakaian aplikasi\n\n"
                + "Aplikasi ini TIDAK membaca chat, SMS, foto, mikrofon, atau kamera. "
                + "Selama aktif, selalu ada notifikasi di HP.", 15);
        CheckBox ok = new CheckBox(this);
        ok.setText("Saya sudah membaca dan HP ini dipantau dengan sepengetahuan saya");
        Ui.add(l, ok);
        EditText name = Ui.input(l, "Nama anak", InputType.TYPE_CLASS_TEXT);
        EditText code = Ui.input(l, "Kode dari HP orang tua", InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_CHARACTERS);
        Ui.button(l, "Hubungkan", () -> {
            if (!ok.isChecked()) { Ui.toast(this, "Centang persetujuan dahulu"); return; }
            String n = name.getText().toString(), k = code.getText().toString().trim();
            Ui.run(this, () -> {
                if (Store.get(this, "access").isEmpty()) Api.signInAnonymous(this);
                JSONObject d = (JSONObject) Api.rpc(this, "pair_device", Api.args("p_code", k, "p_name", n));
                Store.put(this, "secret", d.getString("secret"));
                Store.put(this, "device", d.getString("id"));
                Store.put(this, "role", "child");
                runOnUiThread(this::home);
            });
        });
        Ui.page(this, l);
    }

    private boolean has(String perm) { return checkSelfPermission(perm) == PackageManager.PERMISSION_GRANTED; }

    private boolean usageAllowed() {
        AppOpsManager ops = (AppOpsManager) getSystemService(Context.APP_OPS_SERVICE);
        return ops.checkOpNoThrow(AppOpsManager.OPSTR_GET_USAGE_STATS, Process.myUid(), getPackageName()) == AppOpsManager.MODE_ALLOWED;
    }

    private void step(LinearLayout l, boolean done, String label, Runnable action) {
        Ui.button(l, (done ? "✅ " : "⬜ ") + label, () -> {
            try { action.run(); } catch (Exception e) { Ui.toast(this, "Buka lewat Pengaturan HP: " + label); }
        });
    }

    private void home() {
        LinearLayout l = Ui.column(this);
        Ui.text(l, "HP ini terhubung dengan orang tua", 22);
        Ui.button(l, "✅ Saya sudah sampai", () -> ChildActions.arrived(this));
        Ui.button(l, "⏰ Minta tambahan waktu", () -> ChildActions.requestTime(this));
        Ui.button(l, "🆘 SOS — minta bantuan orang tua", () -> ChildActions.sos(this));
        Ui.text(l, "Aktifkan semua izin (urut dari atas):", 16);

        boolean fine = has(Manifest.permission.ACCESS_FINE_LOCATION);
        boolean notif = Build.VERSION.SDK_INT < 33 || has(Manifest.permission.POST_NOTIFICATIONS);
        step(l, fine && notif, "1. Lokasi akurat & notifikasi", () -> requestPermissions(Build.VERSION.SDK_INT >= 33
                ? new String[]{Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION, Manifest.permission.POST_NOTIFICATIONS}
                : new String[]{Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION}, 1));

        boolean background = Build.VERSION.SDK_INT < 29 || has(Manifest.permission.ACCESS_BACKGROUND_LOCATION);
        step(l, background, "2. Lokasi: Izinkan sepanjang waktu", () -> {
            if (Build.VERSION.SDK_INT >= 29) requestPermissions(new String[]{Manifest.permission.ACCESS_BACKGROUND_LOCATION}, 2);
        });

        DevicePolicyManager dpm = getSystemService(DevicePolicyManager.class);
        ComponentName admin = new ComponentName(this, AdminReceiver.class);
        step(l, dpm.isAdminActive(admin), "3. Admin perangkat (untuk mengunci)", () -> startActivity(
                new Intent(DevicePolicyManager.ACTION_ADD_DEVICE_ADMIN)
                        .putExtra(DevicePolicyManager.EXTRA_DEVICE_ADMIN, admin)
                        .putExtra(DevicePolicyManager.EXTRA_ADD_EXPLANATION, "Agar orang tua dapat mengunci layar HP ini.")));

        Uri pkg = Uri.parse("package:" + getPackageName());
        step(l, Settings.canDrawOverlays(this), "4. Tampil di atas aplikasi lain (layar kunci)",
                () -> startActivity(new Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, pkg)));
        step(l, usageAllowed(), "5. Akses data pemakaian",
                () -> startActivity(new Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS)));
        step(l, getSystemService(PowerManager.class).isIgnoringBatteryOptimizations(getPackageName()),
                "6. Jangan batasi baterai", () -> startActivity(
                        new Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, pkg)));

        Ui.text(l, "Untuk berhenti dipantau, minta orang tua menghapus perangkat ini dari aplikasinya.", 13);
        Ui.page(this, l);

        if (fine) {
            try { startForegroundService(new Intent(this, ChildService.class)); }
            catch (Exception e) { Ui.toast(this, "Layanan gagal dimulai: " + e.getMessage()); }
        }
    }
}

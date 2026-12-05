package id.keluarga.jaga;

import android.app.Activity;
import android.app.NotificationManager;
import android.content.Intent;
import android.os.Bundle;
import android.text.InputType;
import android.widget.EditText;
import android.widget.LinearLayout;

public class MainActivity extends Activity {
    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        String role = Store.get(this, "role");
        if (role.equals("parent")) { go(ParentActivity.class); return; }
        if (role.equals("child")) { go(ChildActivity.class); return; }
        if (Store.get(this, "released").equals("1")) { released(); return; }
        chooseRole();
    }

    /** HP ini sudah dilepas orang tua: ajak menghapus aplikasi. */
    private void released() {
        getSystemService(NotificationManager.class).cancel(3);
        LinearLayout l = Ui.column(this);
        Ui.text(l, "Pemantauan dihentikan", 24);
        Ui.text(l, "Orang tua sudah melepas HP ini. Lokasi, kunci layar, dan izin admin sudah dimatikan. "
                + "Hapus aplikasi ini: ketuk tombol di bawah, lalu pilih OK pada layar konfirmasi Android.", 16);
        Ui.button(l, "🗑 Hapus aplikasi ini", () -> Uninstall.prompt(this));
        Ui.button(l, "Pakai lagi (pasang ke orang tua)", () -> { Store.p(this).edit().remove("released").apply(); chooseRole(); });
        Ui.page(this, l);
        Uninstall.prompt(this);
    }

    private void go(Class<?> c) { startActivity(new Intent(this, c)); finish(); }

    private void chooseRole() {
        LinearLayout l = Ui.column(this);
        Ui.text(l, "Jaga Keluarga", 28);
        if (BuildConfig.SUPABASE_URL.isEmpty() || BuildConfig.SUPABASE_ANON_KEY.isEmpty()) {
            Ui.text(l, "APK ini dibuat tanpa konfigurasi. Isi GitHub Secrets lalu build ulang (lihat README).", 16);
            Ui.page(this, l);
            return;
        }
        Ui.text(l, "HP ini dipakai oleh siapa?", 16);
        Ui.button(l, "Saya Orang Tua", this::login);
        Ui.button(l, "Ini HP Anak", () -> go(ChildActivity.class));
        Ui.page(this, l);
    }

    private void login() {
        LinearLayout l = Ui.column(this);
        Ui.text(l, "Akun Orang Tua", 24);
        EditText email = Ui.input(l, "Email", InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS);
        EditText pass = Ui.input(l, "Kata sandi (min. 8 karakter)", InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);
        Ui.button(l, "Masuk", () -> auth(email, pass, false));
        Ui.button(l, "Daftar akun baru", () -> auth(email, pass, true));
        Ui.button(l, "Kembali", this::chooseRole);
        Ui.page(this, l);
    }

    private void auth(EditText email, EditText pass, boolean signUp) {
        String e = email.getText().toString().trim(), p = pass.getText().toString();
        if (e.isEmpty() || p.length() < 8) { Ui.toast(this, "Isi email dan kata sandi minimal 8 karakter"); return; }
        Ui.IO.execute(() -> {
            try {
                if (signUp) {
                    if (Api.signUp(this, e, p)) { runOnUiThread(() -> verify(e, false)); return; }
                } else {
                    Api.signIn(this, e, p);
                }
                Store.put(this, "role", "parent");
                runOnUiThread(() -> go(ParentActivity.class));
            } catch (Api.HttpError ex) {
                // akun sudah dibuat tetapi belum diaktifkan: kirim kode baru lalu minta kodenya
                if (!signUp && String.valueOf(ex.getMessage()).toLowerCase(java.util.Locale.ROOT).contains("not confirmed")) {
                    try { Api.resendSignup(e); } catch (Exception ignored) { }
                    runOnUiThread(() -> verify(e, true));
                } else Ui.toast(this, "Gagal: " + ex.getMessage());
            } catch (Exception ex) {
                Ui.toast(this, "Gagal: " + ex.getMessage());
            }
        });
    }

    /** Layar memasukkan kode aktivasi yang dikirim ke email. */
    private void verify(String email, boolean resent) {
        LinearLayout l = Ui.column(this);
        Ui.text(l, "Aktivasi akun", 24);
        Ui.text(l, "Kode aktivasi dikirim ke " + email + ". Cek juga folder spam. Kode berlaku 1 jam.", 16);
        EditText code = Ui.input(l, "Kode dari email", InputType.TYPE_CLASS_NUMBER);
        Ui.button(l, "Aktifkan", () -> {
            String c = code.getText().toString().replaceAll("[^0-9]", "");
            if (c.length() < 6) { Ui.toast(this, "Masukkan kode angka dari email"); return; }
            Ui.run(this, () -> {
                Api.verifySignup(this, email, c);
                Store.put(this, "role", "parent");
                runOnUiThread(() -> go(ParentActivity.class));
            });
        });
        Ui.button(l, "Kirim ulang kode", () -> Ui.run(this, () -> {
            Api.resendSignup(email);
            Ui.toast(this, "Kode baru dikirim");
        }));
        Ui.text(l, "Tidak ada email? Bila alamat ini sudah pernah terdaftar dan aktif, kembali lalu pilih Masuk.", 13);
        Ui.button(l, "Kembali", this::login);
        Ui.page(this, l);
    }
}

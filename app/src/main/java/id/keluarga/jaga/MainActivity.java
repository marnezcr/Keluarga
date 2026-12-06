package id.keluarga.jaga;

import android.app.Activity;
import android.app.NotificationManager;
import android.content.Intent;
import android.os.Bundle;
import android.text.InputType;
import android.view.Gravity;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;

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
        LinearLayout card = Ui.card(l);
        TextView ic = Ui.iconCircle(this, "✋", 64, Ui.DANGER_BG);
        card.addView(ic, Ui.margins(this, Ui.dp(this, 64), Ui.dp(this, 64), 0, 0, 0, 12));
        ((LinearLayout.LayoutParams) ic.getLayoutParams()).gravity = Gravity.CENTER_HORIZONTAL;
        Ui.cardTitle(card, "Orang tua sudah melepas HP ini");
        Ui.body(card, "Lokasi, kunci layar, dan izin admin sudah dimatikan. "
                + "Hapus aplikasi ini: ketuk tombol di bawah, lalu pilih OK pada layar konfirmasi Android.");
        Ui.dangerButton(card, "🗑 Hapus aplikasi ini", () -> Uninstall.prompt(this));
        Ui.secondaryButton(card, "Pakai lagi (pasang ke orang tua)", () -> { Store.p(this).edit().remove("released").apply(); chooseRole(); });
        Ui.screen(this, "Pemantauan dihentikan", "Jaga Keluarga", null, l);
        Uninstall.prompt(this);
    }

    private void go(Class<?> c) { startActivity(new Intent(this, c)); finish(); }

    private void chooseRole() {
        LinearLayout l = Ui.column(this);
        if (BuildConfig.SUPABASE_URL.isEmpty() || BuildConfig.SUPABASE_ANON_KEY.isEmpty()) {
            LinearLayout card = Ui.tintCard(l, Ui.WARN_BG, Ui.WARN_BORDER);
            Ui.cardTitle(card, "⚠️ Belum dikonfigurasi");
            TextView m = Ui.body(card, "APK ini dibuat tanpa konfigurasi. Isi GitHub Secrets lalu build ulang (lihat README).");
            m.setTextColor(Ui.WARN_TEXT);
            Ui.screen(this, "Jaga Keluarga", "Lindungi dan temani keluarga", null, l);
            return;
        }
        TextView hero = Ui.iconCircle(this, "🛡️", 72, Ui.TEAL_SOFT);
        l.addView(hero, Ui.margins(this, Ui.dp(this, 72), Ui.dp(this, 72), 0, 8, 0, 12));
        ((LinearLayout.LayoutParams) hero.getLayoutParams()).gravity = Gravity.CENTER_HORIZONTAL;
        TextView q = Ui.tv(this, "HP ini dipakai oleh siapa?", 18, Ui.TEXT, true);
        q.setGravity(Gravity.CENTER);
        q.setPadding(0, 0, 0, Ui.dp(this, 16));
        Ui.add(l, q);
        Ui.actionCard(l, "👨‍👩‍👧", "Saya Orang Tua", "Pantau lokasi, kunci HP, dan kelola anak", this::login);
        Ui.actionCard(l, "📱", "Ini HP Anak", "Pasangkan HP ini ke HP orang tua", () -> go(ChildActivity.class));
        Ui.screen(this, "Jaga Keluarga", "Lindungi dan temani keluarga", null, l);
    }

    private void login() {
        LinearLayout l = Ui.column(this);
        LinearLayout card = Ui.card(l);
        Ui.cardTitle(card, "Masuk atau daftar");
        EditText email = Ui.input(card, "Email", InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS);
        EditText pass = Ui.input(card, "Kata sandi (min. 8 karakter)", InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);
        Ui.primaryButton(card, "Masuk", () -> auth(email, pass, false));
        Ui.secondaryButton(card, "Daftar akun baru", () -> auth(email, pass, true));
        Ui.caption(l, "Satu akun untuk semua orang tua di keluarga Anda.");
        Ui.screen(this, "Akun Orang Tua", "Jaga Keluarga", this::chooseRole, l);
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
        LinearLayout card = Ui.card(l);
        Ui.cardTitle(card, "Masukkan kode aktivasi");
        Ui.caption(card, "Kode aktivasi dikirim ke " + email + ". Cek juga folder spam. Kode berlaku 1 jam.");
        EditText code = Ui.input(card, "Kode dari email", InputType.TYPE_CLASS_NUMBER);
        Ui.primaryButton(card, "Aktifkan", () -> {
            String c = code.getText().toString().replaceAll("[^0-9]", "");
            if (c.length() < 6) { Ui.toast(this, "Masukkan kode angka dari email"); return; }
            Ui.run(this, () -> {
                Api.verifySignup(this, email, c);
                Store.put(this, "role", "parent");
                runOnUiThread(() -> go(ParentActivity.class));
            });
        });
        Ui.secondaryButton(card, "Kirim ulang kode", () -> Ui.run(this, () -> {
            Api.resendSignup(email);
            Ui.toast(this, "Kode baru dikirim");
        }));
        Ui.caption(l, "Tidak ada email? Bila alamat ini sudah pernah terdaftar dan aktif, kembali lalu pilih Masuk.");
        Ui.screen(this, "Aktivasi akun", "Jaga Keluarga", this::login, l);
    }
}

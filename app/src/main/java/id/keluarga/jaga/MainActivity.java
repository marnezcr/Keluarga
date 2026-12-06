package id.keluarga.jaga;

import android.app.Activity;
import android.app.NotificationManager;
import android.content.Intent;
import android.graphics.Typeface;
import android.os.Bundle;
import android.text.InputType;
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
        LinearLayout card = Ui.addCard(l);
        Ui.text(card, "Pemantauan dihentikan", 20);
        Ui.mutedText(card, "Orang tua sudah melepas HP ini. Lokasi, kunci layar, dan izin admin sudah dimatikan. "
                + "Hapus aplikasi ini: ketuk tombol di bawah, lalu pilih OK pada layar konfirmasi Android.", 15);
        Ui.dangerSolidButton(l, "🗑 Hapus aplikasi ini", () -> Uninstall.prompt(this));
        Ui.secondaryButton(l, "Pakai lagi (pasang ke orang tua)", () -> { Store.p(this).edit().remove("released").apply(); chooseRole(); });
        Ui.pageWithHeader(this, "Jaga Keluarga", "Status perangkat", false, l);
        Uninstall.prompt(this);
    }

    private void go(Class<?> c) { startActivity(new Intent(this, c)); finish(); }

    private void chooseRole() {
        LinearLayout l = Ui.column(this);
        if (BuildConfig.SUPABASE_URL.isEmpty() || BuildConfig.SUPABASE_ANON_KEY.isEmpty()) {
            LinearLayout warn = Ui.addCard(l);
            warn.setBackground(Ui.roundBg(Ui.WARN_SOFT, Ui.WARN_BORDER, Ui.dp(this, 1), Ui.dp(this, 16)));
            Ui.text(warn, "Konfigurasi belum diisi", 17);
            Ui.mutedText(warn, "APK ini dibuat tanpa konfigurasi. Isi GitHub Secrets lalu build ulang (lihat README).", 14);
            Ui.pageWithHeader(this, "Jaga Keluarga", "Kendali & keamanan keluarga", false, l);
            return;
        }
        Ui.mutedText(l, "Pilih peran perangkat ini untuk memulai:", 14);

        // Kartu Orang Tua
        LinearLayout parentCard = Ui.addCard(l);
        parentCard.setBackground(Ui.roundBg(Ui.BG_CARD, Ui.PRIMARY, Ui.dp(this, 2), Ui.dp(this, 16)));
        TextView pt = new TextView(this);
        pt.setText("👨‍👩‍👧 Saya Orang Tua");
        pt.setTextSize(18);
        pt.setTextColor(Ui.PRIMARY);
        pt.setTypeface(Typeface.DEFAULT_BOLD);
        parentCard.addView(pt);
        Ui.mutedText(parentCard, "Pantau lokasi anak, atur jam tidur, kunci perangkat, dan kelola keluarga.", 14);
        parentCard.setOnClickListener(v -> login());

        // Kartu HP Anak
        LinearLayout childCard = Ui.addCard(l);
        TextView ct = new TextView(this);
        ct.setText("📱 Ini HP Anak");
        ct.setTextSize(18);
        ct.setTextColor(Ui.TEXT_MAIN);
        ct.setTypeface(Typeface.DEFAULT_BOLD);
        childCard.addView(ct);
        Ui.mutedText(childCard, "Hubungkan perangkat ini ke akun orang tua menggunakan QR atau kode 8 digit.", 14);
        childCard.setOnClickListener(v -> go(ChildActivity.class));

        Ui.pageWithHeader(this, "Jaga Keluarga", "Kendali & keamanan keluarga", false, l);
    }

    private void login() {
        LinearLayout l = Ui.column(this);
        LinearLayout card = Ui.addCard(l);
        Ui.sectionTitle(card, "MASUK ATAU DAFTAR");
        Ui.mutedText(card, "Gunakan email aktif untuk mengelola perangkat anak dalam satu keluarga.", 14);
        EditText email = Ui.input(card, "Email", InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS);
        EditText pass = Ui.input(card, "Kata sandi (min. 8 karakter)", InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);
        Ui.primaryButton(card, "Masuk", () -> auth(email, pass, false));
        Ui.softButton(card, "Daftar akun baru", () -> auth(email, pass, true));
        Ui.secondaryButton(l, "← Kembali ke pilihan peran", this::chooseRole);
        Ui.pageWithHeader(this, "Akun Orang Tua", "Kelola perangkat keluarga", false, l);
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
        LinearLayout card = Ui.addCard(l);
        Ui.sectionTitle(card, "VERIFIKASI EMAIL");
        Ui.mutedText(card, "Kode aktivasi dikirim ke " + email + ". Cek juga folder spam. Kode berlaku 1 jam.", 14);
        EditText code = Ui.input(card, "Kode 6 digit dari email", InputType.TYPE_CLASS_NUMBER);
        Ui.primaryButton(card, "Aktifkan Akun", () -> {
            String c = code.getText().toString().replaceAll("[^0-9]", "");
            if (c.length() < 6) { Ui.toast(this, "Masukkan kode angka dari email"); return; }
            Ui.run(this, () -> {
                Api.verifySignup(this, email, c);
                Store.put(this, "role", "parent");
                runOnUiThread(() -> go(ParentActivity.class));
            });
        });
        Ui.softButton(card, "Kirim ulang kode", () -> Ui.run(this, () -> {
            Api.resendSignup(email);
            Ui.toast(this, "Kode baru dikirim");
        }));
        Ui.mutedText(card, "Tidak ada email? Bila alamat ini sudah pernah terdaftar dan aktif, kembali lalu pilih Masuk.", 13);
        Ui.secondaryButton(l, "← Kembali ke Masuk", this::login);
        Ui.pageWithHeader(this, "Aktivasi Akun", "Konfirmasi pendaftaran", false, l);
    }
}

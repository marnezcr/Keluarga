package id.keluarga.jaga;

import android.app.Activity;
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
        chooseRole();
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
        Ui.run(this, () -> {
            if (signUp) Api.signUp(this, e, p); else Api.signIn(this, e, p);
            Store.put(this, "role", "parent");
            runOnUiThread(() -> go(ParentActivity.class));
        });
    }
}

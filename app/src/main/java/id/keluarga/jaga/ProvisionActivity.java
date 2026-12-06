package id.keluarga.jaga;

import android.app.Activity;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.content.pm.Signature;
import android.graphics.Bitmap;
import android.os.Build;
import android.os.Bundle;
import android.text.InputType;
import android.util.Base64;
import android.view.Gravity;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import org.json.JSONObject;
import java.security.MessageDigest;

/** HP orang tua: buat QR untuk memasang aplikasi sebagai Device Owner di HP anak (saat setup awal). */
public class ProvisionActivity extends Activity {
    private LinearLayout out;

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        LinearLayout l = Ui.column(this);
        LinearLayout steps = Ui.card(l);
        Ui.cardTitle(steps, "Langkah pemasangan");
        Ui.caption(steps, "Dengan cara ini aplikasi tidak bisa dihentikan paksa, dicopot, atau di-reset dari Pengaturan.");
        stepRow(steps, "1", "Reset pabrik HP anak (atau pakai HP baru). Cadangkan datanya dulu.");
        stepRow(steps, "2", "Di layar pertama setup (Selamat datang / pilih bahasa), ketuk layar 6 kali sampai pemindai QR muncul.");
        stepRow(steps, "3", "Pindai QR di bawah. HP mengunduh dan memasang aplikasi ini sendiri.");
        stepRow(steps, "4", "Selesaikan setup, pasang akun Google seperti biasa, buka Jaga Keluarga > Ini HP Anak.");
        Ui.notice(steps, "Untuk melepas: hapus perangkat itu dari daftar anak di aplikasi ini.", Ui.TEAL, Ui.TEAL_SOFT, Ui.TEAL_SOFT);

        LinearLayout form = Ui.card(l);
        Ui.cardTitle(form, "Data QR");
        EditText url = Ui.input(form, "Alamat unduh APK (https://...)", InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_URI);
        url.setText(Store.get(this, "prov_url"));
        EditText ssid = Ui.input(form, "Nama Wi-Fi (agar HP anak bisa mengunduh)", InputType.TYPE_CLASS_TEXT);
        ssid.setText(Store.get(this, "prov_ssid"));
        EditText pass = Ui.input(form, "Kata sandi Wi-Fi (kosongkan bila tanpa sandi)", InputType.TYPE_CLASS_TEXT);
        Ui.primaryButton(form, "Buat QR", () -> {
            String u = url.getText().toString().trim(), s = ssid.getText().toString().trim(), p = pass.getText().toString();
            if (!u.startsWith("https://") && !u.startsWith("http://")) { Ui.toast(this, "Isi alamat unduh APK dahulu"); return; }
            Store.put(this, "prov_url", u);
            Store.put(this, "prov_ssid", s);
            make(u, s, p);
        });
        out = Ui.card(l);
        out.setVisibility(android.view.View.GONE);
        Ui.screen(this, "Kunci permanen HP anak", "QR setup Device Owner", this::finish, l);
    }

    private void stepRow(LinearLayout parent, String n, String text) {
        LinearLayout r = new LinearLayout(this);
        r.setOrientation(LinearLayout.HORIZONTAL);
        TextView num = Ui.iconCircle(this, n, 26, Ui.TEAL_SOFT);
        num.setTextSize(12);
        num.setTextColor(Ui.TEAL);
        num.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
        r.addView(num, Ui.margins(this, Ui.dp(this, 26), Ui.dp(this, 26), 0, 2, 12, 0));
        r.addView(Ui.tv(this, text, 14, Ui.TEXT, false), new LinearLayout.LayoutParams(0, android.view.ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(android.view.ViewGroup.LayoutParams.MATCH_PARENT, android.view.ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = Ui.dp(this, 10);
        parent.addView(r, lp);
    }

    private void make(String url, String ssid, String pass) {
        try {
            JSONObject j = new JSONObject();
            j.put("android.app.extra.PROVISIONING_DEVICE_ADMIN_COMPONENT_NAME",
                    getPackageName() + "/" + AdminReceiver.class.getName());
            j.put("android.app.extra.PROVISIONING_DEVICE_ADMIN_PACKAGE_DOWNLOAD_LOCATION", url);
            j.put("android.app.extra.PROVISIONING_DEVICE_ADMIN_SIGNATURE_CHECKSUM", certChecksum());
            j.put("android.app.extra.PROVISIONING_LEAVE_ALL_SYSTEM_APPS_ENABLED", true);
            if (!ssid.isEmpty()) {
                j.put("android.app.extra.PROVISIONING_WIFI_SSID", ssid);
                j.put("android.app.extra.PROVISIONING_WIFI_SECURITY_TYPE", pass.isEmpty() ? "NONE" : "WPA");
                if (!pass.isEmpty()) j.put("android.app.extra.PROVISIONING_WIFI_PASSWORD", pass);
            }
            Bitmap bmp = Qr.make(j.toString(), 900);
            out.removeAllViews();
            out.setVisibility(android.view.View.VISIBLE);
            Ui.cardTitle(out, "QR siap dipindai");
            ImageView iv = new ImageView(this);
            iv.setImageBitmap(bmp);
            iv.setAdjustViewBounds(true);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(Ui.dp(this, 320), Ui.dp(this, 320));
            lp.gravity = Gravity.CENTER_HORIZONTAL;
            out.addView(iv, lp);
            Ui.warnNotice(out, "Pindai QR ini dari layar setup HP anak. Jangan bagikan QR ini: isinya memuat sandi Wi-Fi.");
        } catch (Exception e) {
            Ui.toast(this, "Gagal membuat QR: " + e.getMessage());
        }
    }

    /** SHA-256 sertifikat penanda tangan APK ini, base64 URL-safe (format yang diminta Android). */
    @SuppressWarnings("deprecation")
    private String certChecksum() throws Exception {
        PackageManager pm = getPackageManager();
        byte[] cert;
        if (Build.VERSION.SDK_INT >= 28) {
            PackageInfo pi = pm.getPackageInfo(getPackageName(), PackageManager.GET_SIGNING_CERTIFICATES);
            cert = pi.signingInfo.getApkContentsSigners()[0].toByteArray();
        } else {
            PackageInfo pi = pm.getPackageInfo(getPackageName(), PackageManager.GET_SIGNATURES);
            Signature[] s = pi.signatures;
            cert = s[0].toByteArray();
        }
        byte[] sha = MessageDigest.getInstance("SHA-256").digest(cert);
        return Base64.encodeToString(sha, Base64.URL_SAFE | Base64.NO_PADDING | Base64.NO_WRAP);
    }
}

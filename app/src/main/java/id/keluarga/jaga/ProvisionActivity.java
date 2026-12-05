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
import org.json.JSONObject;
import java.security.MessageDigest;

/** HP orang tua: buat QR untuk memasang aplikasi sebagai Device Owner di HP anak (saat setup awal). */
public class ProvisionActivity extends Activity {
    private LinearLayout out;

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        LinearLayout l = Ui.column(this);
        Ui.text(l, "Kunci permanen HP anak", 24);
        Ui.text(l, "Dengan cara ini aplikasi tidak bisa dihentikan paksa, dicopot, atau di-reset dari Pengaturan.\n\n"
                + "1. Reset pabrik HP anak (atau pakai HP baru). Cadangkan datanya dulu.\n"
                + "2. Di layar pertama setup (Selamat datang / pilih bahasa), ketuk layar 6 kali sampai pemindai QR muncul.\n"
                + "3. Pindai QR di bawah. HP mengunduh dan memasang aplikasi ini sendiri.\n"
                + "4. Selesaikan setup, pasang akun Google seperti biasa, buka Jaga Keluarga > Ini HP Anak.\n\n"
                + "Untuk melepas: hapus perangkat itu dari daftar anak di aplikasi ini.", 14);
        EditText url = Ui.input(l, "Alamat unduh APK (https://...)", InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_URI);
        url.setText(Store.get(this, "prov_url"));
        EditText ssid = Ui.input(l, "Nama Wi-Fi (agar HP anak bisa mengunduh)", InputType.TYPE_CLASS_TEXT);
        ssid.setText(Store.get(this, "prov_ssid"));
        EditText pass = Ui.input(l, "Kata sandi Wi-Fi (kosongkan bila tanpa sandi)", InputType.TYPE_CLASS_TEXT);
        Ui.button(l, "Buat QR", () -> {
            String u = url.getText().toString().trim(), s = ssid.getText().toString().trim(), p = pass.getText().toString();
            if (!u.startsWith("https://") && !u.startsWith("http://")) { Ui.toast(this, "Isi alamat unduh APK dahulu"); return; }
            Store.put(this, "prov_url", u);
            Store.put(this, "prov_ssid", s);
            make(u, s, p);
        });
        out = new LinearLayout(this);
        out.setOrientation(LinearLayout.VERTICAL);
        Ui.add(l, out);
        Ui.page(this, l);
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
            ImageView iv = new ImageView(this);
            iv.setImageBitmap(bmp);
            iv.setAdjustViewBounds(true);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(Ui.dp(this, 320), Ui.dp(this, 320));
            lp.gravity = Gravity.CENTER_HORIZONTAL;
            out.addView(iv, lp);
            Ui.text(out, "Pindai QR ini dari layar setup HP anak. Jangan bagikan QR ini: isinya memuat sandi Wi-Fi.", 14);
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

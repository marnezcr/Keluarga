package id.keluarga.jaga;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.os.Build;
import android.os.Bundle;
import android.text.InputType;
import android.widget.EditText;
import android.widget.LinearLayout;
import org.json.JSONArray;
import com.google.mlkit.vision.barcode.common.Barcode;
import com.google.mlkit.vision.codescanner.GmsBarcodeScanner;
import com.google.mlkit.vision.codescanner.GmsBarcodeScannerOptions;
import com.google.mlkit.vision.codescanner.GmsBarcodeScanning;
import org.json.JSONObject;
import java.util.Locale;

/** Daftar perangkat anak. */
public class ParentActivity extends Activity {
    private LinearLayout list, reqs;

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        LinearLayout l = Ui.column(this);
        Ui.text(l, "Perangkat Anak", 24);
        list = new LinearLayout(this);
        list.setOrientation(LinearLayout.VERTICAL);
        Ui.add(l, list);
        reqs = new LinearLayout(this);
        reqs.setOrientation(LinearLayout.VERTICAL);
        Ui.add(l, reqs);
        Ui.button(l, "+ Tambah anak", this::addChild);
        Ui.button(l, "Muat ulang", this::load);
        Ui.button(l, "👨‍👩‍👧 Keluarga (undang orang tua lain)", () -> startActivity(new Intent(this, FamilyActivity.class)));
        Ui.button(l, "🔒 Kunci permanen HP anak (QR setup)", () -> startActivity(new Intent(this, ProvisionActivity.class)));
        Ui.button(l, "Keluar akun", () -> {
            stopService(new Intent(this, ParentService.class));
            Store.clear(this);
            startActivity(new Intent(this, MainActivity.class));
            finish();
        });
        Ui.page(this, l);
        if (Build.VERSION.SDK_INT >= 33
                && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED)
            requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS}, 1);
        startForegroundService(new Intent(this, ParentService.class));
    }

    @Override protected void onResume() { super.onResume(); load(); }

    private void load() {
        Ui.run(this, () -> {
            JSONArray a = (JSONArray) Api.rpc(this, "list_devices", null);
            JSONArray r = (JSONArray) Api.rpc(this, "get_requests", null);
            runOnUiThread(() -> {
                reqs.removeAllViews();
                for (int i = 0; i < r.length(); i++) {
                    JSONObject q = r.optJSONObject(i);
                    long rid = q.optLong("id");
                    Ui.text(reqs, "⏰ " + q.optString("name") + " meminta tambahan waktu", 16);
                    LinearLayout row = new LinearLayout(this);
                    Ui.add(reqs, row);
                    for (int m : new int[]{15, 30, 0}) {
                        android.widget.Button bt = new android.widget.Button(this);
                        bt.setText(m == 0 ? "Tolak" : "+" + m + " mnt");
                        bt.setAllCaps(false);
                        bt.setOnClickListener(v -> Ui.run(this, () -> {
                            Api.rpc(this, "answer_time", Api.args("p_req", rid, "p_minutes", m));
                            load();
                        }));
                        row.addView(bt);
                    }
                }
                list.removeAllViews();
                if (a.length() == 0) Ui.text(list, "Belum ada perangkat. Tekan \"+ Tambah anak\" di bawah.", 15);
                for (int i = 0; i < a.length(); i++) {
                    JSONObject d = a.optJSONObject(i);
                    String id = d.optString("id");
                    int bat = d.optInt("battery", -1);
                    Ui.button(list, d.optString("name") + (bat >= 0 ? "  •  baterai " + bat + "%" : "")
                            + (d.optBoolean("locked") ? "  •  TERKUNCI" : ""),
                            () -> startActivity(new Intent(this, DeviceActivity.class).putExtra("id", id)));
                }
            });
        });
    }

    /** Pilih cara menambah anak: scan QR atau ketik kode yang tampil di HP anak. */
    private void addChild() {
        new AlertDialog.Builder(this)
                .setTitle("Tambah anak")
                .setMessage("Di HP anak pilih \"Ini HP Anak\"; QR dan kode akan muncul di sana.")
                .setItems(new String[]{"Scan QR dari HP anak", "Masukkan kode"}, (d, w) -> {
                    if (w == 0) scan(); else typeCode();
                })
                .setNegativeButton("Batal", null)
                .show();
    }

    private void scan() {
        GmsBarcodeScannerOptions o = new GmsBarcodeScannerOptions.Builder()
                .setBarcodeFormats(Barcode.FORMAT_QR_CODE).build();
        GmsBarcodeScanner scanner = GmsBarcodeScanning.getClient(this, o);
        scanner.startScan()
                .addOnSuccessListener(b -> {
                    String raw = b.getRawValue();
                    if (raw != null && raw.startsWith("JAGAF:")) { Ui.toast(this, "Ini QR undangan keluarga. Pakai menu Keluarga."); return; }
                    String c = cleanCode(raw);
                    if (c.length() != 8) Ui.toast(this, "QR ini bukan dari Jaga Keluarga");
                    else askName(c);
                })
                .addOnFailureListener(e -> Ui.toast(this,
                        "Scanner tidak bisa dibuka. Pakai \"Masukkan kode\". (" + e.getMessage() + ")"));
    }

    private void askName(String code) {
        LinearLayout box = Ui.column(this);
        EditText name = Ui.input(box, "Nama anak", InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_WORDS);
        new AlertDialog.Builder(this)
                .setTitle("QR terbaca")
                .setView(box)
                .setPositiveButton("Tambah", (d, w) -> claim(code, name.getText().toString()))
                .setNegativeButton("Batal", null)
                .show();
    }

    private void typeCode() {
        LinearLayout box = Ui.column(this);
        EditText code = Ui.input(box, "Kode di HP anak",
                InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_CHARACTERS | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        EditText name = Ui.input(box, "Nama anak", InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_WORDS);
        new AlertDialog.Builder(this)
                .setTitle("Masukkan kode")
                .setView(box)
                .setPositiveButton("Tambah", (d, w) -> {
                    String c = cleanCode(code.getText().toString());
                    if (c.length() != 8) { Ui.toast(this, "Kode harus 8 karakter"); return; }
                    claim(c, name.getText().toString());
                })
                .setNegativeButton("Batal", null)
                .show();
    }

    /** Buang awalan "JAGA:", spasi, dan tanda baca; huruf jadi kapital. */
    private static String cleanCode(String raw) {
        if (raw == null) return "";
        return raw.toUpperCase(Locale.ROOT).replace("JAGA:", "").replaceAll("[^A-Z0-9]", "");
    }

    private void claim(String code, String name) {
        Ui.run(this, () -> {
            JSONObject d = (JSONObject) Api.rpc(this, "claim_child", Api.args("p_code", code, "p_name", name));
            Ui.toast(this, d.optString("name") + " berhasil ditambahkan");
            load();
        });
    }
}

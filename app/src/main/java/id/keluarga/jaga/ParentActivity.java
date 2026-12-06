package id.keluarga.jaga;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.graphics.Typeface;
import android.os.Build;
import android.os.Bundle;
import android.text.InputType;
import android.view.Gravity;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;
import com.google.mlkit.vision.barcode.common.Barcode;
import com.google.mlkit.vision.codescanner.GmsBarcodeScanner;
import com.google.mlkit.vision.codescanner.GmsBarcodeScannerOptions;
import com.google.mlkit.vision.codescanner.GmsBarcodeScanning;
import org.json.JSONArray;
import org.json.JSONObject;
import java.util.Locale;

/** Daftar perangkat anak. */
public class ParentActivity extends Activity {
    private LinearLayout list, reqs;

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        LinearLayout l = Ui.column(this);

        reqs = new LinearLayout(this);
        reqs.setOrientation(LinearLayout.VERTICAL);
        Ui.add(l, reqs);

        Ui.sectionTitle(l, "PERANGKAT ANAK");
        list = new LinearLayout(this);
        list.setOrientation(LinearLayout.VERTICAL);
        Ui.add(l, list);

        Ui.primaryButton(l, "+ Tambah anak", this::addChild);

        LinearLayout menuCard = Ui.addCard(l);
        Ui.sectionTitle(menuCard, "KELUARGA & PENGATURAN");
        Ui.softButton(menuCard, "💬 Ruang keluarga (chat bersama)", () -> startActivity(new Intent(this, FamilyChatActivity.class)));
        Ui.secondaryButton(menuCard, "👨‍👩‍👧 Keluarga (undang orang tua lain)", () -> startActivity(new Intent(this, FamilyActivity.class)));
        Ui.secondaryButton(menuCard, "🔒 Kunci permanen HP anak (QR setup)", () -> startActivity(new Intent(this, ProvisionActivity.class)));
        Ui.secondaryButton(menuCard, "🔄 Muat ulang daftar", this::load);

        Ui.dangerButton(l, "Keluar akun", () -> {
            stopService(new Intent(this, ParentService.class));
            Store.clear(this);
            startActivity(new Intent(this, MainActivity.class));
            finish();
        });

        Ui.pageWithHeader(this, "Jaga Keluarga", "Dasbor Orang Tua", false, l);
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
                    LinearLayout reqCard = Ui.addCard(reqs);
                    reqCard.setBackground(Ui.roundBg(Ui.WARN_SOFT, Ui.WARN_BORDER, Ui.dp(this, 1), Ui.dp(this, 16)));
                    TextView qt = new TextView(this);
                    qt.setText("⏰ " + q.optString("name") + " meminta tambahan waktu");
                    qt.setTextSize(15);
                    qt.setTextColor(Ui.TEXT_MAIN);
                    qt.setTypeface(Typeface.DEFAULT_BOLD);
                    qt.setPadding(0, 0, 0, Ui.dp(this, 10));
                    reqCard.addView(qt);

                    LinearLayout row = Ui.gridRow(reqCard);
                    int[] mins = {15, 30, 0};
                    for (int idx = 0; idx < mins.length; idx++) {
                        final int m = mins[idx];
                        boolean isReject = m == 0;
                        Ui.gridCell(row, isReject ? "Tolak" : "+" + m + " mnt",
                                isReject ? Ui.DANGER_SOFT : Ui.PRIMARY,
                                isReject ? Ui.DANGER_BORDER : 0,
                                isReject ? Ui.DANGER : Color.WHITE,
                                idx == mins.length - 1,
                                () -> Ui.run(this, () -> {
                                    Api.rpc(this, "answer_time", Api.args("p_req", rid, "p_minutes", m));
                                    load();
                                }));
                    }
                }

                list.removeAllViews();
                if (a.length() == 0) {
                    LinearLayout emptyCard = Ui.addCard(list);
                    Ui.text(emptyCard, "Belum ada perangkat anak", 16);
                    Ui.mutedText(emptyCard, "Tekan tombol "+ Tambah anak" di bawah untuk menghubungkan HP anak via QR atau kode.", 14);
                }
                for (int i = 0; i < a.length(); i++) {
                    JSONObject d = a.optJSONObject(i);
                    String id = d.optString("id");
                    int bat = d.optInt("battery", -1);
                    boolean locked = d.optBoolean("locked");

                    LinearLayout devCard = Ui.addCard(list);
                    LinearLayout topRow = new LinearLayout(this);
                    topRow.setOrientation(LinearLayout.HORIZONTAL);
                    topRow.setGravity(Gravity.CENTER_VERTICAL);

                    TextView nameTv = new TextView(this);
                    nameTv.setText(d.optString("name"));
                    nameTv.setTextSize(17);
                    nameTv.setTextColor(Ui.TEXT_MAIN);
                    nameTv.setTypeface(Typeface.DEFAULT_BOLD);
                    topRow.addView(nameTv, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

                    topRow.addView(Ui.badge(this,
                            locked ? "TERKUNCI" : "AKTIF",
                            locked ? Ui.DANGER_SOFT : Ui.SUCCESS_SOFT,
                            locked ? Ui.DANGER : Ui.PRIMARY));
                    devCard.addView(topRow);

                    LinearLayout subRow = new LinearLayout(this);
                    subRow.setOrientation(LinearLayout.HORIZONTAL);
                    subRow.setPadding(0, Ui.dp(this, 8), 0, 0);
                    TextView batTv = new TextView(this);
                    batTv.setText(bat >= 0 ? "🔋 Baterai " + bat + "%" : "🔋 Baterai -");
                    batTv.setTextSize(13);
                    batTv.setTextColor(Ui.TEXT_MUTED);
                    subRow.addView(batTv, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

                    TextView openTv = new TextView(this);
                    openTv.setText("Buka kontrol →");
                    openTv.setTextSize(13);
                    openTv.setTextColor(Ui.PRIMARY);
                    openTv.setTypeface(Typeface.DEFAULT_BOLD);
                    subRow.addView(openTv);
                    devCard.addView(subRow);

                    devCard.setOnClickListener(v -> startActivity(new Intent(this, DeviceActivity.class).putExtra("id", id)));
                }
            });
        });
    }

    /** Pilih cara menambah anak: scan QR atau ketik kode yang tampil di HP anak. */
    private void addChild() {
        Ui.choose(this, "Tambah anak", "Di HP anak pilih "Ini HP Anak"; QR dan kode akan muncul di sana.",
                new String[]{"📷 Scan QR dari HP anak", "⌨️ Masukkan kode 8 digit"}, w -> { if (w == 0) scan(); else typeCode(); });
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
                        "Scanner tidak bisa dibuka. Pakai "Masukkan kode". (" + e.getMessage() + ")"));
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

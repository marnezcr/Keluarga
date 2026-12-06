package id.keluarga.jaga;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.os.Build;
import android.os.Bundle;
import android.text.InputType;
import android.view.Gravity;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;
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
    private Ui.Header header;

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        LinearLayout l = Ui.column(this);
        // permintaan waktu dari anak (di atas)
        reqs = new LinearLayout(this);
        reqs.setOrientation(LinearLayout.VERTICAL);
        Ui.add(l, reqs);
        // kartu perangkat anak
        list = new LinearLayout(this);
        list.setOrientation(LinearLayout.VERTICAL);
        Ui.add(l, list);
        Ui.primaryButton(l, "+ Tambah anak", this::addChild);

        // menu di bawah daftar
        Ui.section(l, "MENU");
        LinearLayout menu = Ui.card(l);
        Ui.gridRow(menu,
                Ui.secondary(this, "💬 Ruang keluarga", () -> startActivity(new Intent(this, FamilyChatActivity.class))),
                Ui.secondary(this, "👨‍👩‍👧 Keluarga", () -> startActivity(new Intent(this, FamilyActivity.class))));
        Ui.secondaryButton(menu, "🔒 Kunci permanen HP anak (QR setup)", () -> startActivity(new Intent(this, ProvisionActivity.class)));
        Ui.gridRow(menu,
                Ui.secondary(this, "↻ Muat ulang", this::load),
                Ui.danger(this, "Keluar akun", () -> {
                    stopService(new Intent(this, ParentService.class));
                    Store.clear(this);
                    startActivity(new Intent(this, MainActivity.class));
                    finish();
                }));
        header = Ui.screen(this, "Perangkat Anak", "Jaga Keluarga", null, l);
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
                    LinearLayout card = Ui.tintCard(reqs, Ui.WARN_BG, Ui.WARN_BORDER);
                    LinearLayout head = Ui.row(this);
                    head.addView(Ui.iconCircle(this, "⏰", 40, Ui.WARN_BORDER), new LinearLayout.LayoutParams(Ui.dp(this, 40), Ui.dp(this, 40)));
                    TextView msg = Ui.tv(this, q.optString("name") + " meminta tambahan waktu", 15, Ui.TEXT, true);
                    head.addView(msg, Ui.margins(this, 0, android.view.ViewGroup.LayoutParams.WRAP_CONTENT, 12, 0, 0, 0));
                    ((LinearLayout.LayoutParams) msg.getLayoutParams()).weight = 1f;
                    Ui.add(card, head);
                    Button[] bs = new Button[3];
                    int k = 0;
                    for (int m : new int[]{15, 30, 0}) {
                        Runnable go = () -> Ui.run(this, () -> {
                            Api.rpc(this, "answer_time", Api.args("p_req", rid, "p_minutes", m));
                            load();
                        });
                        String label = m == 0 ? "Tolak" : "+" + m + " mnt";
                        bs[k++] = m == 0 ? Ui.danger(this, label, go) : m == 15 ? Ui.primary(this, label, go) : Ui.secondary(this, label, go);
                    }
                    Ui.gridRow(card, bs);
                    ((LinearLayout.LayoutParams) card.getChildAt(card.getChildCount() - 1).getLayoutParams()).topMargin = Ui.dp(this, 12);
                }
                list.removeAllViews();
                int online = 0;
                if (a.length() == 0) {
                    LinearLayout empty = Ui.card(list);
                    TextView ic = Ui.iconCircle(this, "👶", 56, Ui.TEAL_SOFT);
                    empty.addView(ic, Ui.margins(this, Ui.dp(this, 56), Ui.dp(this, 56), 0, 4, 0, 10));
                    ((LinearLayout.LayoutParams) ic.getLayoutParams()).gravity = Gravity.CENTER_HORIZONTAL;
                    TextView t1 = Ui.tv(this, "Belum ada perangkat", 16, Ui.TEXT, true);
                    t1.setGravity(Gravity.CENTER);
                    Ui.add(empty, t1);
                    TextView t2 = Ui.tv(this, "Tekan \"+ Tambah anak\" di bawah.", 13, Ui.TEXT2, false);
                    t2.setGravity(Gravity.CENTER);
                    Ui.add(empty, t2);
                }
                for (int i = 0; i < a.length(); i++) {
                    JSONObject d = a.optJSONObject(i);
                    if (deviceCard(d)) online++;
                }
                header.setSubtitle(a.length() == 0 ? "Jaga Keluarga" : a.length() + " perangkat • " + online + " online");
            });
        });
    }

    /** Kartu satu anak: inisial, nama, badge Online/Offline, baterai, TERKUNCI. @return true bila online */
    private boolean deviceCard(JSONObject d) {
        String id = d.optString("id");
        String name = d.optString("name");
        int bat = d.isNull("battery") ? -1 : d.optInt("battery", -1);
        long seen = d.isNull("last_seen") ? 0 : Ui.parseIso(d.optString("last_seen"));
        boolean online = seen > 0 && System.currentTimeMillis() - seen < 90000;

        LinearLayout card = Ui.card(list);
        Ui.pressable(card, Ui.SURFACE, Ui.BORDER, 16, () -> startActivity(new Intent(this, DeviceActivity.class).putExtra("id", id)));
        LinearLayout row = Ui.row(this);
        String initial = name.trim().isEmpty() ? "?" : name.trim().substring(0, 1).toUpperCase(Locale.getDefault());
        TextView av = Ui.iconCircle(this, initial, 48, Ui.TEAL_SOFT);
        av.setTextColor(Ui.TEAL);
        av.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
        row.addView(av, new LinearLayout.LayoutParams(Ui.dp(this, 48), Ui.dp(this, 48)));

        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        TextView n = Ui.tv(this, name.isEmpty() ? "(tanpa nama)" : name, 17, Ui.TEXT, true);
        n.setSingleLine(true);
        n.setEllipsize(android.text.TextUtils.TruncateAt.END);
        col.addView(n);
        LinearLayout badges = Ui.row(this);
        badges.setPadding(0, Ui.dp(this, 6), 0, 0);
        Ui.addBadge(badges, online ? Ui.badge(this, "● Online", Ui.OK_TEXT, Ui.OK_BG)
                                   : Ui.badge(this, "● Offline", Ui.TEXT2, Ui.MUTED_BG));
        if (bat >= 0) {
            int fg = bat <= 20 ? Ui.DANGER : bat <= 40 ? Ui.WARN_TEXT : Ui.TEXT2;
            int bg = bat <= 20 ? Ui.DANGER_BG : bat <= 40 ? Ui.WARN_BG : Ui.MUTED_BG;
            Ui.addBadge(badges, Ui.badge(this, "🔋 " + bat + "%", fg, bg));
        }
        if (d.optBoolean("locked")) Ui.addBadge(badges, Ui.badge(this, "🔒 TERKUNCI", Ui.DANGER, Ui.DANGER_BG));
        col.addView(badges);
        row.addView(col, Ui.margins(this, 0, android.view.ViewGroup.LayoutParams.WRAP_CONTENT, 14, 0, 8, 0));
        ((LinearLayout.LayoutParams) col.getLayoutParams()).weight = 1f;
        row.addView(Ui.tv(this, "›", 26, Ui.HINT, false));
        Ui.add(card, row);
        return online;
    }

    /** Pilih cara menambah anak: scan QR atau ketik kode yang tampil di HP anak. */
    private void addChild() {
        Ui.choose(this, "Tambah anak", "Di HP anak pilih \"Ini HP Anak\"; QR dan kode akan muncul di sana.",
                new String[]{"Scan QR dari HP anak", "Masukkan kode"}, w -> { if (w == 0) scan(); else typeCode(); });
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

package id.keluarga.jaga;

import android.app.Activity;
import android.app.AlertDialog;
import android.graphics.Bitmap;
import android.graphics.Typeface;
import android.os.Bundle;
import android.text.InputType;
import android.view.Gravity;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import com.google.mlkit.vision.barcode.common.Barcode;
import com.google.mlkit.vision.codescanner.GmsBarcodeScannerOptions;
import com.google.mlkit.vision.codescanner.GmsBarcodeScanning;
import org.json.JSONArray;
import org.json.JSONObject;
import java.util.Locale;

/** Keluarga: lihat anggota, undang orang tua lain (QR + kode), gabung ke keluarga lain, keluar. */
public class FamilyActivity extends Activity {
    private LinearLayout members;

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        LinearLayout l = Ui.column(this);
        LinearLayout card = Ui.card(l);
        Ui.cardTitle(card, "Anggota keluarga");
        Ui.caption(card, "Semua orang tua di satu keluarga melihat dan mengelola anak yang sama.");
        members = new LinearLayout(this);
        members.setOrientation(LinearLayout.VERTICAL);
        Ui.add(card, members);
        Ui.primaryButton(l, "Undang orang tua lain", this::invite);
        Ui.secondaryButton(l, "Gabung ke keluarga lain", this::joinMenu);
        Ui.dangerButton(l, "Keluar dari keluarga", this::leave);
        Ui.screen(this, "Keluarga", "Undang dan kelola orang tua", this::finish, l);
    }

    @Override protected void onResume() { super.onResume(); load(); }

    private void load() {
        Ui.run(this, () -> {
            JSONObject f = (JSONObject) Api.rpc(this, "family_info", null);
            JSONArray m = f.getJSONArray("members");
            runOnUiThread(() -> {
                members.removeAllViews();
                for (int i = 0; i < m.length(); i++) {
                    JSONObject x = m.optJSONObject(i);
                    String email = x.optString("email", "(tanpa email)");
                    LinearLayout r = Ui.row(this);
                    r.setPadding(0, Ui.dp(this, 8), 0, Ui.dp(this, 8));
                    String ini = email.isEmpty() || email.startsWith("(") ? "?" : email.substring(0, 1).toUpperCase(Locale.getDefault());
                    TextView av = Ui.iconCircle(this, ini, 40, Ui.TEAL_SOFT);
                    av.setTextColor(Ui.TEAL);
                    av.setTypeface(Typeface.DEFAULT_BOLD);
                    r.addView(av, new LinearLayout.LayoutParams(Ui.dp(this, 40), Ui.dp(this, 40)));
                    TextView em = Ui.tv(this, email, 14, Ui.TEXT, false);
                    em.setSingleLine(true);
                    em.setEllipsize(android.text.TextUtils.TruncateAt.END);
                    r.addView(em, Ui.margins(this, 0, android.view.ViewGroup.LayoutParams.WRAP_CONTENT, 12, 0, 8, 0));
                    ((LinearLayout.LayoutParams) em.getLayoutParams()).weight = 1f;
                    if (x.optBoolean("me")) r.addView(Ui.badge(this, "Anda", Ui.TEAL, Ui.TEAL_SOFT));
                    Ui.add(members, r);
                }
            });
        });
    }

    private void invite() {
        Ui.run(this, () -> {
            String code = String.valueOf(Api.rpc(this, "create_family_invite", null));
            Bitmap bmp = Qr.make("JAGAF:" + code, 640);
            runOnUiThread(() -> {
                LinearLayout box = Ui.column(this);
                Ui.caption(box, "Di HP orang tua lain: menu Keluarga > Gabung ke keluarga lain > scan QR ini atau ketik kodenya. Berlaku 10 menit, sekali pakai.");
                ImageView iv = new ImageView(this);
                iv.setImageBitmap(bmp);
                iv.setAdjustViewBounds(true);
                LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(Ui.dp(this, 240), Ui.dp(this, 240));
                lp.gravity = Gravity.CENTER_HORIZONTAL;
                box.addView(iv, lp);
                TextView t = Ui.tv(this, code.substring(0, 4) + " " + code.substring(4), 30, Ui.TEAL, true);
                t.setGravity(Gravity.CENTER);
                t.setTypeface(Typeface.MONOSPACE, Typeface.BOLD);
                t.setBackground(Ui.shape(this, Ui.TEAL_SOFT, 0, 12));
                t.setPadding(0, Ui.dp(this, 10), 0, Ui.dp(this, 10));
                box.addView(t, Ui.margins(this, android.view.ViewGroup.LayoutParams.MATCH_PARENT, android.view.ViewGroup.LayoutParams.WRAP_CONTENT, 0, 12, 0, 0));
                new AlertDialog.Builder(this).setTitle("Undang orang tua lain").setView(box)
                        .setPositiveButton("Selesai", null).show();
            });
        });
    }

    private void joinMenu() {
        Ui.choose(this, "Gabung ke keluarga lain", "Anak yang sudah Anda tambahkan akan ikut pindah ke keluarga tersebut.",
                new String[]{"Scan QR undangan", "Masukkan kode"}, w -> { if (w == 0) scan(); else type(); });
    }

    private void scan() {
        GmsBarcodeScannerOptions o = new GmsBarcodeScannerOptions.Builder()
                .setBarcodeFormats(Barcode.FORMAT_QR_CODE).build();
        GmsBarcodeScanning.getClient(this, o).startScan()
                .addOnSuccessListener(b -> {
                    String raw = b.getRawValue();
                    if (raw == null || !raw.startsWith("JAGAF:")) { Ui.toast(this, "QR ini bukan undangan keluarga"); return; }
                    join(clean(raw));
                })
                .addOnFailureListener(e -> Ui.toast(this,
                        "Scanner tidak bisa dibuka. Pakai \"Masukkan kode\". (" + e.getMessage() + ")"));
    }

    private void type() {
        LinearLayout box = Ui.column(this);
        EditText code = Ui.input(box, "Kode undangan",
                InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_CHARACTERS | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        new AlertDialog.Builder(this).setTitle("Masukkan kode").setView(box)
                .setPositiveButton("Gabung", (d, w) -> {
                    String c = clean(code.getText().toString());
                    if (c.length() != 8) { Ui.toast(this, "Kode harus 8 karakter"); return; }
                    join(c);
                })
                .setNegativeButton("Batal", null).show();
    }

    private static String clean(String raw) {
        return raw.toUpperCase(Locale.ROOT).replace("JAGAF:", "").replaceAll("[^A-Z0-9]", "");
    }

    private void join(String code) {
        Ui.run(this, () -> {
            Api.rpc(this, "join_family", Api.args("p_code", code));
            Ui.toast(this, "Berhasil bergabung ke keluarga");
            load();
        });
    }

    private void leave() {
        new AlertDialog.Builder(this).setTitle("Keluar dari keluarga?")
                .setMessage("Anda tidak lagi melihat anak di keluarga ini. Tidak bisa dilakukan bila Anda satu-satunya anggota.")
                .setNegativeButton("Batal", null)
                .setPositiveButton("Keluar", (d, w) -> Ui.run(this, () -> {
                    Api.rpc(this, "leave_family", null);
                    Ui.toast(this, "Anda sudah keluar dari keluarga");
                    load();
                })).show();
    }
}

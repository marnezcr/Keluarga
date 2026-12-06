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

        LinearLayout memberCard = Ui.addCard(l);
        Ui.sectionTitle(memberCard, "ANGGOTA KELUARGA");
        Ui.mutedText(memberCard, "Semua orang tua di satu keluarga melihat dan mengelola anak yang sama.", 13);
        members = new LinearLayout(this);
        members.setOrientation(LinearLayout.VERTICAL);
        Ui.add(memberCard, members);

        LinearLayout actionCard = Ui.addCard(l);
        Ui.sectionTitle(actionCard, "KELOLA KELUARGA");
        Ui.primaryButton(actionCard, "📲 Undang orang tua lain", this::invite);
        Ui.secondaryButton(actionCard, "🔗 Gabung ke keluarga lain", this::joinMenu);
        Ui.dangerButton(l, "Keluar dari keluarga", this::leave);

        Ui.pageWithHeader(this, "Keluarga", "Berbagi akses orang tua", true, l);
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
                    boolean me = x.optBoolean("me");
                    TextView row = Ui.text(members, "• " + x.optString("email", "(tanpa email)") + (me ? "  (Anda)" : ""), 15);
                    if (me) {
                        row.setTextColor(Ui.PRIMARY);
                        row.setTypeface(Typeface.DEFAULT_BOLD);
                    }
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
                Ui.mutedText(box, "Di HP orang tua lain: menu Keluarga > Gabung ke keluarga lain > scan QR ini atau ketik kodenya. Berlaku 10 menit, sekali pakai.", 14);
                ImageView iv = new ImageView(this);
                iv.setImageBitmap(bmp);
                iv.setAdjustViewBounds(true);
                LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(Ui.dp(this, 240), Ui.dp(this, 240));
                lp.gravity = Gravity.CENTER_HORIZONTAL;
                box.addView(iv, lp);
                TextView t = Ui.text(box, code.substring(0, 4) + " " + code.substring(4), 30);
                t.setGravity(Gravity.CENTER);
                t.setTextColor(Ui.PRIMARY);
                t.setTypeface(Typeface.MONOSPACE, Typeface.BOLD);
                new AlertDialog.Builder(this).setTitle("Undang orang tua lain").setView(box)
                        .setPositiveButton("Selesai", null).show();
            });
        });
    }

    private void joinMenu() {
        Ui.choose(this, "Gabung ke keluarga lain", "Anak yang sudah Anda tambahkan akan ikut pindah ke keluarga tersebut.",
                new String[]{"📷 Scan QR undangan", "⌨️ Masukkan kode"}, w -> { if (w == 0) scan(); else type(); });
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
                        "Scanner tidak bisa dibuka. Pakai "Masukkan kode". (" + e.getMessage() + ")"));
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

package id.keluarga.jaga;

import android.app.Activity;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.InputFilter;
import android.view.Gravity;
import android.view.ViewGroup;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import org.json.JSONArray;
import org.json.JSONObject;
import java.util.concurrent.atomic.AtomicBoolean;

/** Ruang keluarga: orang tua dan semua anak dalam satu keluarga saling berkirim pesan. Dipakai di HP orang tua dan HP anak. */
public class FamilyChatActivity extends Activity {
    static volatile boolean visible;

    private static final int TEAL = Ui.TEAL;
    private final Handler ui = new Handler(Looper.getMainLooper());
    private final AtomicBoolean busy = new AtomicBoolean();
    private long lastId;
    private int shown;
    private LinearLayout list;
    private TextView empty;
    private ScrollView sv;
    private EditText input;

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(Ui.BG);
        root.setFitsSystemWindows(true);

        // Kepala
        LinearLayout head = new LinearLayout(this);
        head.setOrientation(LinearLayout.HORIZONTAL);
        head.setGravity(Gravity.CENTER_VERTICAL);
        GradientDrawable hbg = new GradientDrawable();
        hbg.setColor(TEAL);
        float hr = Ui.dp(this, 20);
        hbg.setCornerRadii(new float[]{0, 0, 0, 0, hr, hr, hr, hr});
        head.setBackground(hbg);
        int p = Ui.dp(this, 16);
        head.setPadding(p, Ui.dp(this, 14), p, Ui.dp(this, 18));
        // Logo NESTLY (latar transparan, menyatu dengan header)
        android.widget.ImageView logo = new android.widget.ImageView(this);
        logo.setImageResource(R.drawable.logo_header);
        logo.setScaleType(android.widget.ImageView.ScaleType.FIT_CENTER);
        logo.setAdjustViewBounds(true);
        logo.setContentDescription("NESTLY");
        LinearLayout.LayoutParams llp = new LinearLayout.LayoutParams(Ui.dp(this, 36), Ui.dp(this, 42));
        llp.setMargins(0, 0, Ui.dp(this, 12), 0);
        head.addView(logo, llp);
        LinearLayout hcol = new LinearLayout(this);
        hcol.setOrientation(LinearLayout.VERTICAL);
        TextView t = new TextView(this);
        t.setText("👨‍👩‍👧 Ruang keluarga");
        t.setTextSize(20);
        t.setTextColor(Color.WHITE);
        t.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
        hcol.addView(t);
        TextView note = new TextView(this);
        note.setText("Dibaca semua anggota keluarga (orang tua & anak). Pakai 🚨 untuk hal penting.");
        note.setTextSize(12);
        note.setTextColor(Color.rgb(204, 251, 241));
        hcol.addView(note);
        head.addView(hcol, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        root.addView(head, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        // Daftar pesan
        list = new LinearLayout(this);
        list.setOrientation(LinearLayout.VERTICAL);
        list.setPadding(Ui.dp(this, 10), Ui.dp(this, 8), Ui.dp(this, 10), Ui.dp(this, 8));
        empty = new TextView(this);
        empty.setText("Memuat…");
        empty.setGravity(Gravity.CENTER);
        empty.setTextColor(Color.GRAY);
        empty.setPadding(0, Ui.dp(this, 40), 0, 0);
        list.addView(empty);
        sv = new ScrollView(this);
        sv.addView(list);
        root.addView(sv, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        // Baris ketik: [kolom ketik] [🚨] [➤]
        LinearLayout bar = new LinearLayout(this);
        bar.setOrientation(LinearLayout.HORIZONTAL);
        bar.setGravity(Gravity.CENTER_VERTICAL);
        bar.setBackgroundColor(Color.WHITE);
        bar.setPadding(Ui.dp(this, 8), Ui.dp(this, 6), Ui.dp(this, 8), Ui.dp(this, 6));
        input = new EditText(this);
        input.setHint("Tulis pesan");
        input.setMaxLines(4);
        input.setFilters(new InputFilter[]{new InputFilter.LengthFilter(300)});
        GradientDrawable box = new GradientDrawable();
        box.setColor(Ui.BG);
        box.setStroke(Ui.dp(this, 1), Ui.BORDER_STRONG);
        box.setCornerRadius(Ui.dp(this, 22));
        input.setBackground(box);
        input.setPadding(Ui.dp(this, 14), Ui.dp(this, 8), Ui.dp(this, 14), Ui.dp(this, 8));
        bar.addView(input, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        int s = Ui.dp(this, 44);
        TextView urgent = ChatUi.roundButton(this, "🚨", Ui.DANGER);
        urgent.setOnClickListener(v -> send(true));
        LinearLayout.LayoutParams ulp = new LinearLayout.LayoutParams(s, s);
        ulp.setMargins(Ui.dp(this, 8), 0, 0, 0);
        bar.addView(urgent, ulp);
        TextView send = ChatUi.roundButton(this, "➤", TEAL);
        send.setOnClickListener(v -> send(false));
        LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(s, s);
        slp.setMargins(Ui.dp(this, 8), 0, 0, 0);
        bar.addView(send, slp);
        root.addView(bar, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        setContentView(root);
        getWindow().setSoftInputMode(android.view.WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);
    }

    private final Runnable poll = new Runnable() {
        @Override public void run() {
            refresh();
            ui.postDelayed(this, 3000);
        }
    };

    @Override protected void onResume() { super.onResume(); visible = true; ui.post(poll); }
    @Override protected void onPause() { super.onPause(); visible = false; ui.removeCallbacks(poll); }

    private void refresh() {
        if (!busy.compareAndSet(false, true)) return;
        Ui.IO.execute(() -> {
            try {
                JSONArray a = (JSONArray) Api.rpc(this, "chat_fetch", Api.args("p_after", lastId));
                runOnUiThread(() -> add(a));
            } catch (Exception e) {
                runOnUiThread(() -> { if (shown == 0) empty.setText("Tidak bisa memuat.\nCek internet, atau jalankan ulang schema.sql di Supabase."); });
            } finally { busy.set(false); }
        });
    }

    private void add(JSONArray a) {
        if (isDestroyed()) return;
        boolean first = lastId == 0;
        boolean atBottom = sv.getChildAt(0) == null || sv.getScrollY() + sv.getHeight() >= sv.getChildAt(0).getBottom() - Ui.dp(this, 80);
        boolean added = false;
        try {
            for (int i = 0; i < a.length(); i++) {
                JSONObject x = a.getJSONObject(i);
                if (x.getLong("id") <= lastId) continue;
                if (shown == 0) list.removeView(empty);
                list.addView(ChatUi.bubble(this, x, false));
                shown++;
                added = true;
                lastId = Math.max(lastId, x.getLong("id"));
                if (shown > 200) { list.removeViewAt(0); shown--; }
            }
        } catch (Exception ignored) { }
        if (shown == 0) empty.setText("Belum ada pesan.\nMulai percakapan dengan keluarga!");
        if (!added) return;
        Store.p(this).edit().putLong("fchat_last", Math.max(Store.p(this).getLong("fchat_last", 0), lastId)).apply();
        final boolean scroll = first || atBottom;
        if (scroll) sv.post(() -> sv.fullScroll(ScrollView.FOCUS_DOWN));
    }

    private void send(boolean urgent) {
        String t = input.getText().toString().trim();
        if (t.isEmpty()) return;
        input.setText("");
        Ui.IO.execute(() -> {
            try {
                Api.rpc(this, "chat_send", Api.args("p_body", t, "p_urgent", urgent));
                runOnUiThread(() -> sv.post(() -> sv.fullScroll(ScrollView.FOCUS_DOWN)));
                refresh();
            } catch (Exception e) {
                runOnUiThread(() -> { input.setText(t); Ui.toast(this, "Gagal mengirim: " + e.getMessage()); });
            }
        });
    }
}

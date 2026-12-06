package id.keluarga.jaga;

import android.content.Context;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.os.Handler;
import android.os.Looper;
import android.text.InputFilter;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import org.json.JSONArray;
import org.json.JSONObject;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

/**
 * Tampilan percakapan orang tua - anak bergaya chat keluarga: gelembung, kolom ketik bulat, tombol kirim bulat.
 * Pembeda: pesan ORANG TUA berwarna teal, pesan ANAK berwarna kuning. Pesan saya selalu di kanan.
 */
final class ChatPanel {
    private static final int CHILD_BG = 0xFFFEF3C7, CHILD_FG = 0xFF78350F, CHILD_SUB = 0xFFB45309;

    private final Context c;
    private final String key;
    private final boolean childViewer;
    private final ChatDialog.Sender sender;
    private final Handler h = new Handler(Looper.getMainLooper());
    private final LinearLayout list;
    private final ScrollView sv;
    private final EditText et;
    private int shown = -1;
    private boolean running;
    private Runnable tick;
    final LinearLayout view;

    /** @param childViewer true bila yang membaca adalah anak (key "child") */
    ChatPanel(Context c, String key, boolean childViewer, ChatDialog.Sender sender) {
        this.c = c;
        this.key = key;
        this.childViewer = childViewer;
        this.sender = sender;
        view = new LinearLayout(c);
        view.setOrientation(LinearLayout.VERTICAL);

        // Keterangan warna
        LinearLayout legend = Ui.row(c);
        legend.setPadding(Ui.dp(c, 12), Ui.dp(c, 10), Ui.dp(c, 12), Ui.dp(c, 6));
        Ui.addBadge(legend, Ui.badge(c, "● Orang tua", Ui.TEAL, Ui.TEAL_SOFT));
        Ui.addBadge(legend, Ui.badge(c, "● Anak", CHILD_SUB, CHILD_BG));
        view.addView(legend, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        // Daftar pesan
        list = new LinearLayout(c);
        list.setOrientation(LinearLayout.VERTICAL);
        list.setPadding(Ui.dp(c, 10), Ui.dp(c, 6), Ui.dp(c, 10), Ui.dp(c, 8));
        sv = new ScrollView(c);
        sv.setVerticalScrollBarEnabled(false);
        sv.addView(list);
        view.addView(sv, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        // Baris ketik: [kolom ketik] [kirim]
        LinearLayout bar = Ui.row(c);
        bar.setBackgroundColor(Color.WHITE);
        bar.setPadding(Ui.dp(c, 8), Ui.dp(c, 6), Ui.dp(c, 8), Ui.dp(c, 6));
        et = new EditText(c);
        et.setHint("Tulis pesan");
        et.setMaxLines(4);
        et.setTextSize(15);
        et.setTextColor(Ui.TEXT);
        et.setHintTextColor(Ui.HINT);
        et.setInputType(android.text.InputType.TYPE_CLASS_TEXT | android.text.InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
                | android.text.InputType.TYPE_TEXT_FLAG_MULTI_LINE);
        et.setFilters(new InputFilter[]{new InputFilter.LengthFilter(150)});
        GradientDrawable box = new GradientDrawable();
        box.setColor(Ui.BG);
        box.setStroke(Ui.dp(c, 1), Ui.BORDER_STRONG);
        box.setCornerRadius(Ui.dp(c, 22));
        et.setBackground(box);
        et.setPadding(Ui.dp(c, 14), Ui.dp(c, 8), Ui.dp(c, 14), Ui.dp(c, 8));
        bar.addView(et, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        int s = Ui.dp(c, 44);
        TextView send = ChatUi.roundButton(c, "➤", childViewer ? Ui.WARN : Ui.TEAL);
        send.setOnClickListener(v -> submit());
        LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(s, s);
        slp.setMargins(Ui.dp(c, 8), 0, 0, 0);
        bar.addView(send, slp);
        view.addView(bar, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
    }

    private void submit() {
        String t = et.getText().toString().trim();
        if (t.isEmpty()) return;
        sender.send(t, () -> h.post(() -> { et.setText(""); refresh(); }));
    }

    /** Mulai menyegarkan tiap 2,5 detik selagi tampil. */
    void start() {
        if (running) return;
        running = true;
        shown = -1;
        tick = new Runnable() {
            @Override public void run() {
                if (!running) return;
                refresh();
                h.postDelayed(this, 2500);
            }
        };
        h.post(tick);
    }

    void stop() {
        running = false;
        if (tick != null) h.removeCallbacks(tick);
    }

    void refresh() {
        int n = Chat.count(c, key);
        if (n == shown) return;
        shown = n;
        list.removeAllViews();
        JSONArray a = Chat.items(c, key);
        if (a.length() == 0) {
            TextView empty = Ui.tv(c, "Belum ada pesan.\nMulai percakapan!", 14, Ui.TEXT2, false);
            empty.setGravity(Gravity.CENTER);
            empty.setPadding(0, Ui.dp(c, 40), 0, 0);
            list.addView(empty, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        }
        for (int i = 0; i < a.length(); i++) {
            JSONObject o = a.optJSONObject(i);
            if (o != null) list.addView(bubble(o));
        }
        sv.post(() -> sv.fullScroll(View.FOCUS_DOWN));
    }

    private static String when(long ms) {
        long day = 24L * 3600 * 1000;
        boolean today = System.currentTimeMillis() / day == ms / day;
        return new SimpleDateFormat(today ? "HH:mm" : "dd/MM HH:mm", Locale.getDefault()).format(new Date(ms));
    }

    private View bubble(JSONObject o) {
        boolean mine = o.optBoolean("m");
        boolean parentRole = childViewer ? !mine : mine;
        int bg = parentRole ? Ui.TEAL : CHILD_BG;
        int fg = parentRole ? Color.WHITE : CHILD_FG;
        int sub = parentRole ? Ui.TEAL_SOFT : CHILD_SUB;
        int big = Ui.dp(c, 16), small = Ui.dp(c, 4);
        GradientDrawable g = new GradientDrawable();
        g.setColor(bg);
        g.setCornerRadii(mine ? new float[]{big, big, big, big, small, small, big, big}
                              : new float[]{big, big, big, big, big, big, small, small});
        LinearLayout b = new LinearLayout(c);
        b.setOrientation(LinearLayout.VERTICAL);
        b.setBackground(g);
        b.setPadding(Ui.dp(c, 12), Ui.dp(c, 7), Ui.dp(c, 12), Ui.dp(c, 6));
        int maxW = Math.round(c.getResources().getDisplayMetrics().widthPixels * 0.76f);
        TextView who = Ui.tv(c, parentRole ? "Orang tua" : "Anak", 11, sub, true);
        who.setMaxWidth(maxW);
        b.addView(who);
        TextView body = Ui.tv(c, o.optString("t"), 15, fg, false);
        body.setMaxWidth(maxW);
        b.addView(body);
        TextView time = Ui.tv(c, when(o.optLong("at")), 10, sub, false);
        time.setGravity(Gravity.END);
        b.addView(time, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        LinearLayout row = new LinearLayout(c);
        row.setGravity(mine ? Gravity.END : Gravity.START);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.setMargins(0, Ui.dp(c, 3), 0, Ui.dp(c, 3));
        row.setLayoutParams(lp);
        row.addView(b);
        return row;
    }
}

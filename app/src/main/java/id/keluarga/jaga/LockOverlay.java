package id.keluarga.jaga;

import android.content.Context;
import android.content.Intent;
import android.graphics.Color;
import android.graphics.PixelFormat;
import android.net.Uri;
import android.os.SystemClock;
import android.provider.Settings;
import android.view.Gravity;
import android.view.WindowManager;
import android.widget.LinearLayout;

/** Layar "HP dikunci". Hanya telepon ke orang tua yang tersedia. */
final class LockOverlay {
    private final Context c;
    private android.view.View view;
    private final android.os.Handler hd = new android.os.Handler(android.os.Looper.getMainLooper());
    private long chatLast;
    private int chatShown;
    private Runnable chatTick;
    private LinearLayout chatList;
    private android.widget.TextView chatEmpty;
    private android.widget.ScrollView chatScroll;
    private long dialUntil, graceUntil;

    LockOverlay(Context c) { this.c = c; }

    void show(boolean wanted, String phone) {
        WindowManager wm = c.getSystemService(WindowManager.class);
        boolean show = wanted && Settings.canDrawOverlays(c);
        if (!show) {
            if (view != null) { chatStop(); try { wm.removeView(view); } catch (Exception ignored) { } view = null; }
            return;
        }
        if (view != null) return;
        LinearLayout l = Ui.column(c);
        l.setGravity(Gravity.CENTER);
        l.setBackgroundColor(Color.rgb(15, 118, 110));
        android.widget.TextView t = Ui.text(l, "🔒\nHP dikunci oleh orang tua", 24);
        t.setTextColor(Color.WHITE);
        t.setGravity(Gravity.CENTER);
        if (!phone.isEmpty()) Ui.button(l, "📞 Telepon orang tua", () -> dial(phone));
        Ui.button(l, "⏰ Minta tambahan waktu", () -> ChildActions.requestTime(c));
        android.widget.EditText et = new android.widget.EditText(c);
        et.setHint("Tulis pesan untuk orang tua");
        et.setHintTextColor(Color.rgb(200, 230, 225));
        et.setTextColor(Color.WHITE);
        et.setFilters(new android.text.InputFilter[]{new android.text.InputFilter.LengthFilter(150)});
        et.setVisibility(android.view.View.GONE);
        Ui.add(l, et);
        android.widget.Button send = Ui.button(l, "Kirim pesan", () -> ChildActions.message(c, et.getText().toString(), () -> {
            et.setText("");
            et.setVisibility(android.view.View.GONE);
            ((android.view.inputmethod.InputMethodManager) c.getSystemService(Context.INPUT_METHOD_SERVICE))
                    .hideSoftInputFromWindow(et.getWindowToken(), 0);
        }));
        send.setVisibility(android.view.View.GONE);
        Ui.button(l, "💬 Kirim pesan ke orang tua", () -> {
            boolean open = et.getVisibility() == android.view.View.VISIBLE;
            et.setVisibility(open ? android.view.View.GONE : android.view.View.VISIBLE);
            send.setVisibility(open ? android.view.View.GONE : android.view.View.VISIBLE);
            if (!open) et.requestFocus();
        });
        // Ruang keluarga: kakak/adik/orang tua lain bisa dihubungi dari layar kunci
        android.widget.LinearLayout panel = new android.widget.LinearLayout(c);
        panel.setOrientation(LinearLayout.VERTICAL);
        panel.setVisibility(android.view.View.GONE);
        chatShown = 0;
        chatLast = 0; // panel baru: muat ulang riwayat
        chatList = new LinearLayout(c);
        chatList.setOrientation(LinearLayout.VERTICAL);
        chatEmpty = new android.widget.TextView(c);
        chatEmpty.setTextColor(Color.rgb(204, 251, 241));
        chatEmpty.setGravity(Gravity.CENTER);
        chatEmpty.setText("Memuat…");
        chatList.addView(chatEmpty);
        chatScroll = new android.widget.ScrollView(c);
        chatScroll.addView(chatList);
        android.graphics.drawable.GradientDrawable pbg = new android.graphics.drawable.GradientDrawable();
        pbg.setColor(Color.argb(60, 0, 0, 0));
        pbg.setCornerRadius(Ui.dp(c, 14));
        chatScroll.setBackground(pbg);
        chatScroll.setPadding(Ui.dp(c, 8), Ui.dp(c, 6), Ui.dp(c, 8), Ui.dp(c, 6));
        panel.addView(chatScroll, new LinearLayout.LayoutParams(android.view.ViewGroup.LayoutParams.MATCH_PARENT, Ui.dp(c, 200)));
        android.widget.LinearLayout fr = new android.widget.LinearLayout(c);
        fr.setOrientation(LinearLayout.HORIZONTAL);
        fr.setGravity(Gravity.CENTER_VERTICAL);
        android.widget.EditText fi = new android.widget.EditText(c);
        fi.setHint("Tulis pesan");
        fi.setHintTextColor(Color.rgb(150, 190, 185));
        fi.setTextColor(Color.rgb(30, 41, 59));
        fi.setMaxLines(3);
        fi.setFilters(new android.text.InputFilter[]{new android.text.InputFilter.LengthFilter(300)});
        android.graphics.drawable.GradientDrawable ibg = new android.graphics.drawable.GradientDrawable();
        ibg.setColor(Color.rgb(236, 253, 250));
        ibg.setCornerRadius(Ui.dp(c, 22));
        fi.setBackground(ibg);
        fi.setPadding(Ui.dp(c, 14), Ui.dp(c, 8), Ui.dp(c, 14), Ui.dp(c, 8));
        fr.addView(fi, new LinearLayout.LayoutParams(0, android.view.ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        int sz = Ui.dp(c, 44);
        android.widget.TextView fu = ChatUi.roundButton(c, "🚨", Color.rgb(220, 38, 38));
        fu.setOnClickListener(v -> chatSend(fi, true));
        LinearLayout.LayoutParams ulp = new LinearLayout.LayoutParams(sz, sz);
        ulp.setMargins(Ui.dp(c, 8), 0, 0, 0);
        fr.addView(fu, ulp);
        android.widget.TextView fs = ChatUi.roundButton(c, "➤", Color.rgb(8, 70, 65));
        fs.setOnClickListener(v -> chatSend(fi, false));
        LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(sz, sz);
        slp.setMargins(Ui.dp(c, 8), 0, 0, 0);
        fr.addView(fs, slp);
        LinearLayout.LayoutParams frlp = new LinearLayout.LayoutParams(android.view.ViewGroup.LayoutParams.MATCH_PARENT, android.view.ViewGroup.LayoutParams.WRAP_CONTENT);
        frlp.setMargins(0, Ui.dp(c, 8), 0, 0);
        panel.addView(fr, frlp);
        Ui.button(l, "👨‍👩‍👧 Ruang keluarga (chat)", () -> {
            boolean open = panel.getVisibility() == android.view.View.VISIBLE;
            panel.setVisibility(open ? android.view.View.GONE : android.view.View.VISIBLE);
            if (open) chatStop(); else { chatStart(); fi.requestFocus(); }
        });
        Ui.add(l, panel);
        Ui.button(l, "🆘 Kirim SOS", () -> ChildActions.sos(c));
        try {
            WindowManager.LayoutParams lp = new WindowManager.LayoutParams(WindowManager.LayoutParams.MATCH_PARENT,
                    WindowManager.LayoutParams.MATCH_PARENT, WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
                    WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN, PixelFormat.OPAQUE);
            lp.softInputMode = WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE; // agar papan ketik tidak menutupi kolom pesan
            // dibungkus ScrollView agar semua tombol dan ruang chat tetap terjangkau di layar kecil / saat papan ketik terbuka
            android.widget.ScrollView root = new android.widget.ScrollView(c);
            root.setFillViewport(true);
            root.setBackgroundColor(Color.rgb(15, 118, 110));
            root.addView(l, new android.view.ViewGroup.LayoutParams(android.view.ViewGroup.LayoutParams.MATCH_PARENT,
                    android.view.ViewGroup.LayoutParams.WRAP_CONTENT));
            wm.addView(root, lp);
            view = root;
        } catch (Exception ignored) { }
    }

    private void chatSend(android.widget.EditText fi, boolean urgent) {
        String t = fi.getText().toString().trim();
        if (t.isEmpty()) return;
        Ui.IO.execute(() -> {
            try {
                Api.rpc(c, "chat_send", Api.args("p_body", t, "p_urgent", urgent));
                hd.post(() -> fi.setText(""));
                chatRefresh();
            } catch (Exception e) {
                hd.post(() -> android.widget.Toast.makeText(c, "Gagal mengirim, cek internet", android.widget.Toast.LENGTH_LONG).show());
            }
        });
    }

    private void chatRefresh() {
        Ui.IO.execute(() -> {
            try {
                org.json.JSONArray a = (org.json.JSONArray) Api.rpc(c, "chat_fetch", Api.args("p_after", chatLast));
                hd.post(() -> {
                    boolean added = false;
                    try {
                        for (int i = 0; i < a.length(); i++) {
                            org.json.JSONObject x = a.getJSONObject(i);
                            if (x.getLong("id") <= chatLast || chatList == null) continue;
                            if (chatShown == 0) chatList.removeView(chatEmpty);
                            chatList.addView(ChatUi.bubble(c, x, true));
                            chatShown++;
                            added = true;
                            chatLast = x.getLong("id");
                            if (chatShown > 30) { chatList.removeViewAt(0); chatShown--; }
                        }
                    } catch (Exception ignored) { }
                    if (chatShown == 0 && chatEmpty != null) chatEmpty.setText("Belum ada pesan.");
                    if (!added) return;
                    Store.p(c).edit().putLong("fchat_last", Math.max(Store.p(c).getLong("fchat_last", 0), chatLast)).apply();
                    if (chatScroll != null) chatScroll.post(() -> chatScroll.fullScroll(android.view.View.FOCUS_DOWN));
                });
            } catch (Exception ignored) { }
        });
    }

    private void chatStart() {
        if (chatTick != null) return;
        chatTick = new Runnable() {
            @Override public void run() { chatRefresh(); hd.postDelayed(this, 4000); }
        };
        hd.post(chatTick);
    }

    private void chatStop() {
        if (chatTick != null) { hd.removeCallbacks(chatTick); chatTick = null; }
    }

    /** Tombol telepon baru ditekan (45 detik terakhir)? */
    boolean dialing() { return SystemClock.elapsedRealtime() < dialUntil; }

    /** 3 detik pertama: beri waktu aplikasi telepon muncul. */
    boolean grace() { return SystemClock.elapsedRealtime() < graceUntil; }

    private void dial(String number) {
        long now = SystemClock.elapsedRealtime();
        dialUntil = now + 45000;
        graceUntil = now + 3000;
        show(false, ""); // layar kunci dibuka hanya untuk aplikasi telepon; ChildService memasangnya lagi bila aplikasi lain yang tampil
        try {
            c.startActivity(new Intent(Intent.ACTION_DIAL, Uri.parse("tel:" + Uri.encode(number)))
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        } catch (Exception ignored) { }
    }
}

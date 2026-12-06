package id.keluarga.jaga;

import android.content.Context;
import android.content.Intent;
import android.graphics.Color;
import android.graphics.PixelFormat;
import android.graphics.Typeface;
import android.net.Uri;
import android.os.SystemClock;
import android.provider.Settings;
import android.view.Gravity;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.TextView;

/** Layar "HP dikunci". Tidak ada jalan keluar ke aplikasi lain (tombol telepon dihapus sejak v1.19). */
final class LockOverlay {
    private final Context c;
    static volatile boolean offline;      // terkunci otomatis karena offline
    static volatile long panelStart, panelUntil;
    static volatile boolean canEnterCode;            // HP sedang offline: kolom kode orang tua ditampilkan
    static volatile long offlineUnlockUntil, codeBlockUntil; // elapsedRealtime
    private android.view.View view;
    private String builtSig = "";
    private long graceUntil;
    private final android.os.Handler hd = new android.os.Handler(android.os.Looper.getMainLooper());
    private long chatLast;
    private int chatShown;
    private Runnable chatTick;
    private LinearLayout chatList;
    private android.widget.TextView chatEmpty;
    private android.widget.ScrollView chatScroll;

    LockOverlay(Context c) { this.c = c; }

    private Button lockBtn(LinearLayout l, String label, int fill, int stroke, int textColor, Runnable onClick) {
        Button b = new Button(c);
        b.setText(label);
        b.setAllCaps(false);
        b.setTextSize(14);
        b.setTextColor(textColor);
        b.setTypeface(Typeface.DEFAULT_BOLD);
        b.setStateListAnimator(null);
        b.setMinimumHeight(Ui.dp(c, 46));
        b.setPadding(Ui.dp(c, 16), Ui.dp(c, 11), Ui.dp(c, 16), Ui.dp(c, 11));
        b.setBackground(Ui.roundBg(fill, stroke, stroke == 0 ? 0 : Ui.dp(c, 1), Ui.dp(c, 14)));
        b.setOnClickListener(v -> onClick.run());
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                android.view.ViewGroup.LayoutParams.MATCH_PARENT, android.view.ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.setMargins(0, 0, 0, Ui.dp(c, 10));
        l.addView(b, lp);
        return b;
    }

    void show(boolean wanted) {
        WindowManager wm = c.getSystemService(WindowManager.class);
        boolean show = wanted && Settings.canDrawOverlays(c);
        if (!show) {
            if (view != null) { chatStop(); try { wm.removeView(view); } catch (Exception ignored) { } view = null; }
            return;
        }
        String sig = Store.get(c, "allowed_apps") + "|" + (offline ? "1" : "0") + (canEnterCode ? "c" : "");
        if (view != null) {
            if (sig.equals(builtSig)) return;
            chatStop();
            try { wm.removeView(view); } catch (Exception ignored) { }
            view = null;
        }
        builtSig = sig;
        LinearLayout l = Ui.column(c);
        l.setGravity(Gravity.CENTER);
        l.setBackgroundColor(Ui.PRIMARY);

        TextView icon = new TextView(c);
        icon.setText("🔒");
        icon.setTextSize(42);
        icon.setGravity(Gravity.CENTER);
        icon.setPadding(0, 0, 0, Ui.dp(c, 6));
        l.addView(icon);

        TextView t = new TextView(c);
        t.setText(offline ? "HP Dikunci Otomatis" : "HP Dikunci Orang Tua");
        t.setTextSize(23);
        t.setTextColor(Color.WHITE);
        t.setTypeface(Typeface.DEFAULT_BOLD);
        t.setGravity(Gravity.CENTER);
        l.addView(t);

        TextView sub = new TextView(c);
        sub.setText(offline ? "Tidak ada koneksi internet ke HP orang tua" : "Istirahat sejenak, kamu tetap bisa menghubungi keluarga");
        sub.setTextSize(14);
        sub.setTextColor(Ui.PRIMARY_TINT);
        sub.setGravity(Gravity.CENTER);
        sub.setPadding(0, Ui.dp(c, 4), 0, Ui.dp(c, 18));
        l.addView(sub);

        int glassFill = Color.argb(38, 255, 255, 255);
        int glassStroke = Color.argb(90, 255, 255, 255);

        if (offline) lockBtn(l, "📶 Nyalakan internet", Color.WHITE, 0, Ui.PRIMARY, this::openNet);
        if (canEnterCode) {
            android.widget.LinearLayout box = new android.widget.LinearLayout(c);
            box.setOrientation(LinearLayout.VERTICAL);
            box.setBackground(Ui.roundBg(Color.argb(55, 0, 0, 0), glassStroke, Ui.dp(c, 1), Ui.dp(c, 14)));
            box.setPadding(Ui.dp(c, 12), Ui.dp(c, 12), Ui.dp(c, 12), Ui.dp(c, 4));
            box.setVisibility(android.view.View.GONE);
            android.widget.EditText ce = new android.widget.EditText(c);
            ce.setHint("Kode dari orang tua (6 angka)");
            ce.setHintTextColor(Ui.PRIMARY_TINT);
            ce.setTextColor(Color.WHITE);
            ce.setGravity(Gravity.CENTER);
            ce.setTextSize(18);
            ce.setInputType(android.text.InputType.TYPE_CLASS_NUMBER);
            ce.setFilters(new android.text.InputFilter[]{new android.text.InputFilter.LengthFilter(7)});
            ce.setBackground(Ui.roundBg(Color.argb(40, 255, 255, 255), glassStroke, Ui.dp(c, 1), Ui.dp(c, 10)));
            ce.setPadding(Ui.dp(c, 12), Ui.dp(c, 10), Ui.dp(c, 12), Ui.dp(c, 10));
            LinearLayout.LayoutParams celp = new LinearLayout.LayoutParams(
                    android.view.ViewGroup.LayoutParams.MATCH_PARENT, android.view.ViewGroup.LayoutParams.WRAP_CONTENT);
            celp.setMargins(0, 0, 0, Ui.dp(c, 10));
            box.addView(ce, celp);
            lockBtn(box, "Buka kunci sekarang", Color.WHITE, 0, Ui.PRIMARY, () -> {
                String err = OfflineCode.tryUnlock(c, ce.getText().toString());
                android.widget.Toast.makeText(c, err == null ? "Terbuka selama 30 menit" : err, android.widget.Toast.LENGTH_LONG).show();
                if (err == null) {
                    ce.setText("");
                    ChildService svc = ChildService.inst;
                    if (svc != null) svc.kickGuard();
                }
            });
            lockBtn(l, "🔑 Punya kode dari orang tua?", glassFill, glassStroke, Color.WHITE, () ->
                    box.setVisibility(box.getVisibility() == android.view.View.VISIBLE ? android.view.View.GONE : android.view.View.VISIBLE));
            LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(
                    android.view.ViewGroup.LayoutParams.MATCH_PARENT, android.view.ViewGroup.LayoutParams.WRAP_CONTENT);
            blp.setMargins(0, 0, 0, Ui.dp(c, 10));
            l.addView(box, blp);
        }
        addAllowedApps(l);
        lockBtn(l, "⏰ Minta tambahan waktu", glassFill, glassStroke, Color.WHITE, () -> ChildActions.requestTime(c));

        android.widget.EditText et = new android.widget.EditText(c);
        et.setHint("Tulis pesan untuk orang tua");
        et.setHintTextColor(Ui.PRIMARY_TINT);
        et.setTextColor(Color.WHITE);
        et.setFilters(new android.text.InputFilter[]{new android.text.InputFilter.LengthFilter(150)});
        et.setBackground(Ui.roundBg(Color.argb(40, 255, 255, 255), glassStroke, Ui.dp(c, 1), Ui.dp(c, 12)));
        et.setPadding(Ui.dp(c, 14), Ui.dp(c, 10), Ui.dp(c, 14), Ui.dp(c, 10));
        et.setVisibility(android.view.View.GONE);
        LinearLayout.LayoutParams etlp = new LinearLayout.LayoutParams(
                android.view.ViewGroup.LayoutParams.MATCH_PARENT, android.view.ViewGroup.LayoutParams.WRAP_CONTENT);
        etlp.setMargins(0, 0, 0, Ui.dp(c, 8));
        l.addView(et, etlp);

        Button send = lockBtn(l, "Kirim pesan", Color.WHITE, 0, Ui.PRIMARY, () -> ChildActions.message(c, et.getText().toString(), () -> {
            et.setText("");
            et.setVisibility(android.view.View.GONE);
            ((android.view.inputmethod.InputMethodManager) c.getSystemService(Context.INPUT_METHOD_SERVICE))
                    .hideSoftInputFromWindow(et.getWindowToken(), 0);
        }));
        send.setVisibility(android.view.View.GONE);

        lockBtn(l, "💬 Kirim pesan ke orang tua", glassFill, glassStroke, Color.WHITE, () -> {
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
        chatLast = 0;
        chatList = new LinearLayout(c);
        chatList.setOrientation(LinearLayout.VERTICAL);
        chatEmpty = new android.widget.TextView(c);
        chatEmpty.setTextColor(Ui.PRIMARY_TINT);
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
        frlp.setMargins(0, Ui.dp(c, 8), 0, Ui.dp(c, 10));
        panel.addView(fr, frlp);
        lockBtn(l, "👨‍👩‍👧 Ruang keluarga (chat)", glassFill, glassStroke, Color.WHITE, () -> {
            boolean open = panel.getVisibility() == android.view.View.VISIBLE;
            panel.setVisibility(open ? android.view.View.GONE : android.view.View.VISIBLE);
            if (open) chatStop(); else { chatStart(); fi.requestFocus(); }
        });
        Ui.add(l, panel);
        lockBtn(l, "🆘 Kirim SOS", Ui.DANGER_SOFT, Ui.DANGER_BORDER, Ui.DANGER, () -> ChildActions.sos(c));
        try {
            WindowManager.LayoutParams lp = new WindowManager.LayoutParams(WindowManager.LayoutParams.MATCH_PARENT,
                    WindowManager.LayoutParams.MATCH_PARENT, WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
                    WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN, PixelFormat.OPAQUE);
            lp.softInputMode = WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE;
            android.widget.ScrollView root = new android.widget.ScrollView(c);
            root.setFillViewport(true);
            root.setBackgroundColor(Ui.PRIMARY);
            root.addView(l, new android.view.ViewGroup.LayoutParams(android.view.ViewGroup.LayoutParams.MATCH_PARENT,
                    android.view.ViewGroup.LayoutParams.WRAP_CONTENT));
            wm.addView(root, lp);
            view = root;
        } catch (Exception ignored) { }
    }

    /** Aplikasi pilihan orang tua yang boleh dibuka saat terkunci (tombol peluncur). */
    private void addAllowedApps(LinearLayout l) {
        if (!GuardService.connected && !new Foreground(c).available()) return;
        try {
            String raw = Store.get(c, "allowed_apps");
            org.json.JSONArray a = new org.json.JSONArray(raw.isEmpty() ? "[]" : raw);
            android.content.pm.PackageManager pm = c.getPackageManager();
            LinearLayout box = null;
            for (int i = 0; i < a.length(); i++) {
                String pkg = a.optString(i);
                Intent it = pm.getLaunchIntentForPackage(pkg);
                if (it == null) continue;
                if (box == null) {
                    box = new LinearLayout(c);
                    box.setOrientation(LinearLayout.VERTICAL);
                    box.setBackground(Ui.roundBg(Color.argb(30, 255, 255, 255), Color.argb(70, 255, 255, 255), Ui.dp(c, 1), Ui.dp(c, 16)));
                    box.setPadding(Ui.dp(c, 12), Ui.dp(c, 12), Ui.dp(c, 12), Ui.dp(c, 2));
                    TextView h2 = new TextView(c);
                    h2.setText("Aplikasi yang diizinkan orang tua");
                    h2.setTextSize(13);
                    h2.setTextColor(Ui.PRIMARY_TINT);
                    h2.setTypeface(Typeface.DEFAULT_BOLD);
                    h2.setGravity(Gravity.CENTER);
                    h2.setPadding(0, 0, 0, Ui.dp(c, 8));
                    box.addView(h2);
                }
                String label;
                try { label = String.valueOf(pm.getApplicationLabel(pm.getApplicationInfo(pkg, 0))); } catch (Exception e) { label = pkg; }
                lockBtn(box, "📱 " + label, Color.WHITE, 0, Ui.PRIMARY, () -> launch(pkg));
            }
            if (box != null) {
                LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                        android.view.ViewGroup.LayoutParams.MATCH_PARENT, android.view.ViewGroup.LayoutParams.WRAP_CONTENT);
                lp.setMargins(0, 0, 0, Ui.dp(c, 12));
                l.addView(box, lp);
            }
        } catch (Exception ignored) { }
    }

    private void launch(String pkg) {
        graceUntil = SystemClock.elapsedRealtime() + 4000;
        GuardService.graceUntil = graceUntil;
        try {
            Intent it = c.getPackageManager().getLaunchIntentForPackage(pkg);
            if (it != null) c.startActivity(it.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        } catch (Exception ignored) { }
        show(false);
    }

    /** Buka panel internet (Wi-Fi / data seluler) selama 25 detik agar HP bisa online lagi walau terkunci otomatis. */
    private void openNet() {
        long now = SystemClock.elapsedRealtime();
        panelStart = now;
        panelUntil = now + 25000;
        try { c.startActivity(new Intent(Settings.Panel.ACTION_INTERNET_CONNECTIVITY).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)); }
        catch (Exception e) { panelUntil = 0; return; }
        show(false);
    }

    /** 4 detik setelah anak menekan tombol aplikasi. */
    boolean grace() { return SystemClock.elapsedRealtime() < graceUntil; }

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
}

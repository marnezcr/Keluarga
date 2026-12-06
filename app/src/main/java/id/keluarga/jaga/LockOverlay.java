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
    private ChatPanel pchat;
    private android.widget.TextView chatEmpty;
    private android.widget.ScrollView chatScroll;

    LockOverlay(Context c) { this.c = c; }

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
            chatStop(); // pilihan aplikasi berubah: bangun ulang layar kunci
            try { wm.removeView(view); } catch (Exception ignored) { }
            view = null;
        }
        builtSig = sig;
        LinearLayout l = Ui.column(c);
        l.setGravity(Gravity.CENTER);
        l.setPadding(l.getPaddingLeft(), l.getPaddingTop(), l.getPaddingRight(), Ui.dp(c, 150)); // ruang untuk tombol mengambang
        l.setBackgroundColor(Ui.TEAL);
        android.widget.TextView lockIcon = Ui.iconCircle(c, "🔒", 88, Color.argb(46, 255, 255, 255));
        LinearLayout.LayoutParams ilp = Ui.margins(c, Ui.dp(c, 88), Ui.dp(c, 88), 0, 8, 0, 14);
        ilp.gravity = Gravity.CENTER_HORIZONTAL;
        l.addView(lockIcon, ilp);
        android.widget.TextView t = Ui.tv(c, offline ? "HP dikunci otomatis" : "HP dikunci oleh orang tua", 24, Color.WHITE, true);
        t.setGravity(Gravity.CENTER);
        Ui.add(l, t);
        if (offline) {
            android.widget.TextView sub = Ui.tv(c, "Tidak ada internet ke HP orang tua", 15, Ui.TEAL_SOFT, false);
            sub.setGravity(Gravity.CENTER);
            sub.setPadding(0, Ui.dp(c, 4), 0, Ui.dp(c, 8));
            Ui.add(l, sub);
            Ui.whiteCapsule(l, "📶 Nyalakan internet", this::openNet);
        }
        final int panelAt = l.getChildCount(); // panel chat disisipkan tepat di bawah judul agar langsung terlihat
        if (canEnterCode) {
            android.widget.LinearLayout box = new android.widget.LinearLayout(c);
            box.setOrientation(LinearLayout.VERTICAL);
            box.setVisibility(android.view.View.GONE);
            android.widget.EditText ce = new android.widget.EditText(c);
            ce.setHint("Kode dari orang tua (6 angka)");
            Ui.styleInputDark(ce);
            ce.setInputType(android.text.InputType.TYPE_CLASS_NUMBER);
            ce.setFilters(new android.text.InputFilter[]{new android.text.InputFilter.LengthFilter(7)});
            box.addView(ce, Ui.margins(c, android.view.ViewGroup.LayoutParams.MATCH_PARENT, android.view.ViewGroup.LayoutParams.WRAP_CONTENT, 0, 10, 0, 0));
            Ui.whiteCapsule(box, "Buka", () -> {
                String err = OfflineCode.tryUnlock(c, ce.getText().toString());
                android.widget.Toast.makeText(c, err == null ? "Terbuka selama 30 menit" : err, android.widget.Toast.LENGTH_LONG).show();
                if (err == null) {
                    ce.setText("");
                    ChildService svc = ChildService.inst;
                    if (svc != null) svc.kickGuard();
                }
            });
            Ui.ghostCapsule(l, "🔑 Punya kode dari orang tua?", () ->
                    box.setVisibility(box.getVisibility() == android.view.View.VISIBLE ? android.view.View.GONE : android.view.View.VISIBLE));
            Ui.add(l, box);
        }
        addAllowedApps(l);
        Ui.whiteCapsule(l, "⏰ Minta tambahan waktu", () -> ChildActions.requestTime(c));
        // Chat dengan orang tua: panel lebar bergaya chat keluarga, dibuka lewat tombol mengambang 💬
        pchat = new ChatPanel(c, "child", true, (text, ok) -> ChildActions.message(c, text, ok));
        final LinearLayout pcard = new LinearLayout(c);
        pcard.setOrientation(LinearLayout.VERTICAL);
        pcard.setBackground(Ui.shape(c, Ui.BG, 0, 16));
        pcard.setClipToOutline(true);
        pcard.setVisibility(android.view.View.GONE);
        pcard.addView(pchat.view, new LinearLayout.LayoutParams(android.view.ViewGroup.LayoutParams.MATCH_PARENT, android.view.ViewGroup.LayoutParams.MATCH_PARENT));
        l.addView(pcard, panelAt, Ui.margins(c, android.view.ViewGroup.LayoutParams.MATCH_PARENT, Ui.dp(c, 400), 0, 4, 0, 10));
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
        pbg.setCornerRadius(Ui.dp(c, 16));
        chatScroll.setBackground(pbg);
        chatScroll.setPadding(Ui.dp(c, 8), Ui.dp(c, 6), Ui.dp(c, 8), Ui.dp(c, 6));
        panel.addView(chatScroll, new LinearLayout.LayoutParams(android.view.ViewGroup.LayoutParams.MATCH_PARENT, Ui.dp(c, 320)));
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
        l.addView(panel, panelAt, Ui.margins(c, android.view.ViewGroup.LayoutParams.MATCH_PARENT, android.view.ViewGroup.LayoutParams.WRAP_CONTENT, 0, 4, 0, 10));
        // tombol mengambang di kanan: membuka satu panel dan menutup yang lain
        Runnable toggleParent = () -> {
            boolean open = pcard.getVisibility() == android.view.View.VISIBLE;
            chatStop();
            panel.setVisibility(android.view.View.GONE);
            pcard.setVisibility(open ? android.view.View.GONE : android.view.View.VISIBLE);
            if (!open) pchat.start();
        };
        Runnable toggleFamily = () -> {
            boolean open = panel.getVisibility() == android.view.View.VISIBLE;
            chatStop();
            pcard.setVisibility(android.view.View.GONE);
            panel.setVisibility(open ? android.view.View.GONE : android.view.View.VISIBLE);
            if (!open) { chatStart(); fi.requestFocus(); }
        };
        Ui.sosCapsule(l, "🆘 Kirim SOS", () -> ChildActions.sos(c));
        try {
            WindowManager.LayoutParams lp = new WindowManager.LayoutParams(WindowManager.LayoutParams.MATCH_PARENT,
                    WindowManager.LayoutParams.MATCH_PARENT, WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
                    WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN, PixelFormat.OPAQUE);
            lp.softInputMode = WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE; // agar papan ketik tidak menutupi kolom pesan
            // dibungkus ScrollView agar semua tombol dan ruang chat tetap terjangkau di layar kecil / saat papan ketik terbuka
            android.widget.ScrollView root = new android.widget.ScrollView(c);
            root.setFillViewport(true);
            root.setBackgroundColor(Ui.TEAL);
            root.addView(l, new android.view.ViewGroup.LayoutParams(android.view.ViewGroup.LayoutParams.MATCH_PARENT,
                    android.view.ViewGroup.LayoutParams.WRAP_CONTENT));
            android.widget.FrameLayout frame = new android.widget.FrameLayout(c);
            frame.setBackgroundColor(Ui.TEAL);
            frame.addView(root, new android.widget.FrameLayout.LayoutParams(android.view.ViewGroup.LayoutParams.MATCH_PARENT,
                    android.view.ViewGroup.LayoutParams.MATCH_PARENT));
            android.widget.FrameLayout.LayoutParams flp = new android.widget.FrameLayout.LayoutParams(
                    android.view.ViewGroup.LayoutParams.WRAP_CONTENT, android.view.ViewGroup.LayoutParams.WRAP_CONTENT,
                    Gravity.END | Gravity.BOTTOM);
            flp.setMargins(0, 0, Ui.dp(c, 16), Ui.dp(c, 20));
            frame.addView(Ui.fabColumn(c,
                    Ui.fab(c, "👨‍👩‍👧", Ui.WARN, toggleFamily),
                    Ui.fab(c, "💬", Color.WHITE, toggleParent)), flp);
            wm.addView(frame, lp);
            view = frame;
        } catch (Exception ignored) { }
    }

    /** Aplikasi pilihan orang tua yang boleh dibuka saat terkunci (tombol peluncur). */
    private void addAllowedApps(LinearLayout l) {
        if (!GuardService.connected && !new Foreground(c).available()) return; // tanpa Aksesibilitas / Akses data pemakaian, tidak bisa tahu kapan anak keluar dari aplikasi
        try {
            String raw = Store.get(c, "allowed_apps");
            org.json.JSONArray a = new org.json.JSONArray(raw.isEmpty() ? "[]" : raw);
            android.content.pm.PackageManager pm = c.getPackageManager();
            boolean header = false;
            for (int i = 0; i < a.length(); i++) {
                String pkg = a.optString(i);
                Intent it = pm.getLaunchIntentForPackage(pkg);
                if (it == null) continue;
                if (!header) {
                    android.widget.TextView h2 = Ui.text(l, "Aplikasi yang diizinkan orang tua:", 14);
                    h2.setTextColor(Color.rgb(204, 251, 241));
                    h2.setGravity(Gravity.CENTER);
                    h2.setPadding(0, Ui.dp(c, 14), 0, Ui.dp(c, 2));
                    header = true;
                }
                String label;
                try { label = String.valueOf(pm.getApplicationLabel(pm.getApplicationInfo(pkg, 0))); } catch (Exception e) { label = pkg; }
                Ui.ghostCapsule(l, "📱 " + label, () -> launch(pkg));
            }
        } catch (Exception ignored) { }
    }

    private void launch(String pkg) {
        graceUntil = SystemClock.elapsedRealtime() + 4000; // beri waktu aplikasi tampil sebelum diperiksa
        GuardService.graceUntil = graceUntil;
        try { // buka dulu selagi penutup masih tampil (izin "tampil di atas aplikasi lain" masih berlaku), baru sembunyikan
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
        if (pchat != null) pchat.stop();
        if (chatTick != null) { hd.removeCallbacks(chatTick); chatTick = null; }
    }
}

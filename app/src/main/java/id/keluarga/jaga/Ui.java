package id.keluarga.jaga;

import android.app.Activity;
import android.app.AlertDialog;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** Pembuat tampilan modern (Soft Teal & Card Minimalist) dan notifikasi. */
final class Ui {
    static final ExecutorService IO = Executors.newFixedThreadPool(3);

    static final int BG_MAIN = Color.rgb(248, 250, 252);       // #F8FAFC
    static final int BG_CARD = Color.WHITE;                    // #FFFFFF
    static final int BORDER_SOFT = Color.rgb(226, 232, 240);   // #E2E8F0
    static final int BORDER_INPUT = Color.rgb(203, 213, 225);  // #CBD5E1
    static final int PRIMARY = Color.rgb(15, 118, 110);        // #0F766E
    static final int PRIMARY_SOFT = Color.rgb(240, 253, 250);  // #F0FDFA
    static final int PRIMARY_TINT = Color.rgb(204, 251, 241);  // #CCFBF1
    static final int PRIMARY_BORDER = Color.rgb(153, 246, 228);// #99F6E4
    static final int SUCCESS = Color.rgb(16, 185, 129);        // #10B981
    static final int SUCCESS_SOFT = Color.rgb(236, 253, 245);  // #ECFDF5
    static final int WARN = Color.rgb(217, 119, 6);            // #D97706
    static final int WARN_SOFT = Color.rgb(255, 251, 235);     // #FFFBEB
    static final int WARN_BORDER = Color.rgb(253, 230, 138);   // #FDE68A
    static final int DANGER = Color.rgb(220, 38, 38);          // #DC2626
    static final int DANGER_SOFT = Color.rgb(254, 242, 242);   // #FEF2F2
    static final int DANGER_BORDER = Color.rgb(254, 202, 202); // #FECACA
    static final int TEXT_MAIN = Color.rgb(15, 23, 42);        // #0F172A
    static final int TEXT_MUTED = Color.rgb(100, 116, 139);    // #64748B

    interface Job { void run() throws Exception; }

    static int dp(Context c, int v) { return Math.round(v * c.getResources().getDisplayMetrics().density); }

    static GradientDrawable roundBg(int fill, int strokeColor, int strokePx, int radiusPx) {
        GradientDrawable g = new GradientDrawable();
        g.setColor(fill);
        g.setCornerRadius(radiusPx);
        if (strokePx > 0) g.setStroke(strokePx, strokeColor);
        return g;
    }

    static LinearLayout column(Context c) {
        LinearLayout l = new LinearLayout(c);
        l.setOrientation(LinearLayout.VERTICAL);
        int p = dp(c, 16);
        l.setPadding(p, p, p, p);
        return l;
    }

    static void page(Activity a, LinearLayout content) {
        ScrollView s = new ScrollView(a);
        s.setFitsSystemWindows(true);
        s.setBackgroundColor(BG_MAIN);
        s.setFillViewport(true);
        s.addView(content);
        a.setContentView(s);
    }

    /** Header Teal bersih dengan judul, subjudul, dan tombol kembali opsional. */
    static TextView header(Activity a, LinearLayout parent, String title, String subtitle, boolean showBack) {
        LinearLayout bar = new LinearLayout(a);
        bar.setOrientation(LinearLayout.HORIZONTAL);
        bar.setGravity(Gravity.CENTER_VERTICAL);
        bar.setBackgroundColor(PRIMARY);
        bar.setPadding(dp(a, showBack ? 8 : 16), dp(a, 14), dp(a, 16), dp(a, 14));
        if (showBack) {
            TextView back = new TextView(a);
            back.setText("←");
            back.setTextSize(20);
            back.setTextColor(Color.WHITE);
            back.setTypeface(Typeface.DEFAULT_BOLD);
            back.setGravity(Gravity.CENTER);
            back.setPadding(dp(a, 10), dp(a, 4), dp(a, 12), dp(a, 4));
            back.setOnClickListener(v -> a.finish());
            bar.addView(back);
        }
        LinearLayout col = new LinearLayout(a);
        col.setOrientation(LinearLayout.VERTICAL);
        TextView t = new TextView(a);
        t.setText(title);
        t.setTextSize(19);
        t.setTextColor(Color.WHITE);
        t.setTypeface(Typeface.DEFAULT_BOLD);
        col.addView(t);
        if (subtitle != null && !subtitle.isEmpty()) {
            TextView sub = new TextView(a);
            sub.setText(subtitle);
            sub.setTextSize(12);
            sub.setTextColor(PRIMARY_TINT);
            sub.setPadding(0, dp(a, 2), 0, 0);
            col.addView(sub);
        }
        bar.addView(col, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        parent.addView(bar, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        return t;
    }

    /** Halaman lengkap dengan header Teal di atas dan area gulir #F8FAFC di bawahnya. */
    static TextView pageWithHeader(Activity a, String title, String subtitle, boolean showBack, LinearLayout content) {
        LinearLayout root = new LinearLayout(a);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setFitsSystemWindows(true);
        root.setBackgroundColor(BG_MAIN);
        TextView titleView = header(a, root, title, subtitle, showBack);
        ScrollView s = new ScrollView(a);
        s.setFillViewport(true);
        s.addView(content);
        root.addView(s, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
        a.setContentView(root);
        return titleView;
    }

    /** Kartu putih membulat (16dp) dengan garis tepi halus. */
    static LinearLayout card(Context c) {
        LinearLayout box = new LinearLayout(c);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setBackground(roundBg(BG_CARD, BORDER_SOFT, dp(c, 1), dp(c, 16)));
        int p = dp(c, 16);
        box.setPadding(p, p, p, p);
        box.setElevation(dp(c, 1));
        return box;
    }

    static LinearLayout addCard(LinearLayout parent) {
        LinearLayout box = card(parent.getContext());
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.setMargins(0, 0, 0, dp(parent.getContext(), 12));
        parent.addView(box, lp);
        return box;
    }

    static TextView sectionTitle(LinearLayout l, String title) {
        Context c = l.getContext();
        TextView t = new TextView(c);
        t.setText(title);
        t.setTextSize(13);
        t.setTextColor(PRIMARY);
        t.setTypeface(Typeface.DEFAULT_BOLD);
        t.setPadding(0, 0, 0, dp(c, 8));
        return add(l, t);
    }

    static TextView badge(Context c, String label, int bg, int fg) {
        TextView t = new TextView(c);
        t.setText(label);
        t.setTextSize(11);
        t.setTextColor(fg);
        t.setTypeface(Typeface.DEFAULT_BOLD);
        t.setBackground(roundBg(bg, 0, 0, dp(c, 99)));
        t.setPadding(dp(c, 10), dp(c, 4), dp(c, 10), dp(c, 4));
        return t;
    }

    static <T extends View> T add(LinearLayout l, T v) {
        l.addView(v, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        return v;
    }

    static TextView text(LinearLayout l, String s, int sp) {
        Context c = l.getContext();
        TextView t = new TextView(c);
        t.setText(s);
        t.setTextSize(sp);
        t.setTextColor(sp >= 18 ? TEXT_MAIN : (sp <= 14 ? TEXT_MUTED : TEXT_MAIN));
        if (sp >= 20) t.setTypeface(Typeface.DEFAULT_BOLD);
        t.setLineSpacing(dp(c, 2), 1.0f);
        t.setPadding(0, dp(c, 4), 0, dp(c, 6));
        return add(l, t);
    }

    static TextView mutedText(LinearLayout l, String s, int sp) {
        TextView t = text(l, s, sp);
        t.setTextColor(TEXT_MUTED);
        return t;
    }

    private static Button styledButton(LinearLayout l, String s, int fill, int stroke, int textColor, Runnable onClick) {
        Context c = l.getContext();
        Button b = new Button(c);
        b.setText(s);
        b.setAllCaps(false);
        b.setTextSize(14);
        b.setTextColor(textColor);
        b.setTypeface(Typeface.DEFAULT_BOLD);
        b.setStateListAnimator(null);
        b.setMinimumHeight(dp(c, 44));
        b.setPadding(dp(c, 14), dp(c, 10), dp(c, 14), dp(c, 10));
        b.setBackground(roundBg(fill, stroke, stroke == 0 ? 0 : dp(c, 1), dp(c, 12)));
        b.setOnClickListener(v -> onClick.run());
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.setMargins(0, 0, 0, dp(c, 8));
        l.addView(b, lp);
        return b;
    }

    static Button primaryButton(LinearLayout l, String s, Runnable onClick) {
        return styledButton(l, s, PRIMARY, 0, Color.WHITE, onClick);
    }

    static Button softButton(LinearLayout l, String s, Runnable onClick) {
        return styledButton(l, s, PRIMARY_SOFT, PRIMARY_BORDER, PRIMARY, onClick);
    }

    static Button secondaryButton(LinearLayout l, String s, Runnable onClick) {
        return styledButton(l, s, BG_CARD, BORDER_INPUT, TEXT_MAIN, onClick);
    }

    static Button dangerButton(LinearLayout l, String s, Runnable onClick) {
        return styledButton(l, s, DANGER_SOFT, DANGER_BORDER, DANGER, onClick);
    }

    static Button dangerSolidButton(LinearLayout l, String s, Runnable onClick) {
        return styledButton(l, s, DANGER, 0, Color.WHITE, onClick);
    }

    static Button button(LinearLayout l, String s, Runnable onClick) {
        return secondaryButton(l, s, onClick);
    }

    /** Baris grid sejajar untuk 2-3 tombol aksi. */
    static LinearLayout gridRow(LinearLayout parent) {
        Context c = parent.getContext();
        LinearLayout row = new LinearLayout(c);
        row.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.setMargins(0, 0, 0, dp(c, 8));
        parent.addView(row, lp);
        return row;
    }

    static Button gridCell(LinearLayout row, String label, int fill, int stroke, int textColor, boolean last, Runnable onClick) {
        Context c = row.getContext();
        Button b = new Button(c);
        b.setText(label);
        b.setAllCaps(false);
        b.setTextSize(13);
        b.setTextColor(textColor);
        b.setTypeface(Typeface.DEFAULT_BOLD);
        b.setStateListAnimator(null);
        b.setGravity(Gravity.CENTER);
        b.setMinimumHeight(dp(c, 46));
        b.setPadding(dp(c, 8), dp(c, 10), dp(c, 8), dp(c, 10));
        b.setBackground(roundBg(fill, stroke, stroke == 0 ? 0 : dp(c, 1), dp(c, 12)));
        b.setOnClickListener(v -> onClick.run());
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f);
        if (!last) lp.setMargins(0, 0, dp(c, 8), 0);
        row.addView(b, lp);
        return b;
    }

    static EditText input(LinearLayout l, String hint, int type) {
        Context c = l.getContext();
        EditText e = new EditText(c);
        e.setHint(hint);
        e.setHintTextColor(Color.rgb(148, 163, 184));
        e.setTextColor(TEXT_MAIN);
        e.setTextSize(15);
        e.setInputType(type);
        e.setBackground(roundBg(BG_CARD, BORDER_INPUT, dp(c, 1), dp(c, 12)));
        e.setPadding(dp(c, 14), dp(c, 12), dp(c, 14), dp(c, 12));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.setMargins(0, 0, 0, dp(c, 10));
        l.addView(e, lp);
        return e;
    }

    /** Dialog pilihan: pesan di atas, tombol pilihan di bawahnya. */
    static void choose(Activity a, String title, String message, String[] labels, java.util.function.IntConsumer onPick) {
        LinearLayout box = column(a);
        mutedText(box, message, 14);
        final AlertDialog[] dlg = new AlertDialog[1];
        for (int i = 0; i < labels.length; i++) {
            final int idx = i;
            softButton(box, labels[i], () -> { dlg[0].dismiss(); onPick.accept(idx); });
        }
        dlg[0] = new AlertDialog.Builder(a).setTitle(title).setView(box).setNegativeButton("Batal", null).create();
        dlg[0].show();
    }

    static void cancelNotify(Context c, int id) {
        c.getSystemService(android.app.NotificationManager.class).cancel(id);
    }

    static void toast(Activity a, String s) {
        a.runOnUiThread(() -> Toast.makeText(a, s, Toast.LENGTH_LONG).show());
    }

    /** Jalankan pekerjaan jaringan; tampilkan pesan bila gagal. */
    static void run(Activity a, Job job) {
        IO.execute(() -> {
            try { job.run(); }
            catch (Exception e) { toast(a, "Gagal: " + e.getMessage()); }
        });
    }

    static Notification notification(Context c, String channel, String title, String body, boolean important, Class<?> open) {
        NotificationManager nm = c.getSystemService(NotificationManager.class);
        nm.createNotificationChannel(new NotificationChannel(channel, channel,
                important ? NotificationManager.IMPORTANCE_HIGH : NotificationManager.IMPORTANCE_LOW));
        PendingIntent pi = PendingIntent.getActivity(c, 0, new Intent(c, open), PendingIntent.FLAG_IMMUTABLE);
        return new Notification.Builder(c, channel)
                .setSmallIcon(R.drawable.ic_stat)
                .setContentTitle(title)
                .setContentText(body)
                .setStyle(new Notification.BigTextStyle().bigText(body))
                .setContentIntent(pi)
                .build();
    }

    static void notify(Context c, int id, String title, String body, Class<?> open) {
        c.getSystemService(NotificationManager.class).notify(id, notification(c, "Peringatan", title, body, true, open));
    }
}

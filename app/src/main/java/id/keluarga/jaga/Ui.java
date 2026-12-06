package id.keluarga.jaga;

import android.app.Activity;
import android.app.AlertDialog;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.graphics.drawable.StateListDrawable;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Pembuat tampilan dan notifikasi. Gaya "Soft Teal & Card Minimalist": semua komponen digambar
 * dengan GradientDrawable dari kode Java (tanpa XML layout, tanpa library tambahan).
 */
final class Ui {
    static final ExecutorService IO = Executors.newFixedThreadPool(3);

    // ---- Palet warna ----
    static final int BG = 0xFFF8FAFC;            // latar halaman
    static final int SURFACE = 0xFFFFFFFF;       // permukaan kartu
    static final int BORDER = 0xFFE2E8F0;        // border kartu
    static final int BORDER_STRONG = 0xFFCBD5E1; // border tombol / input
    static final int TEAL = 0xFF0F766E;          // warna utama
    static final int TEAL_SOFT = 0xFFCCFBF1;     // aksen lembut
    static final int OK = 0xFF10B981;            // aman / online
    static final int OK_TEXT = 0xFF047857;       // teks hijau (kontras di atas putih)
    static final int OK_BG = 0xFFD1FAE5;
    static final int WARN = 0xFFF59E0B;          // peringatan
    static final int WARN_TEXT = 0xFFB45309;
    static final int WARN_BG = 0xFFFFFBEB;
    static final int WARN_BORDER = 0xFFFDE68A;
    static final int DANGER = 0xFFDC2626;        // bahaya / terkunci / SOS
    static final int DANGER_BG = 0xFFFEF2F2;
    static final int DANGER_BORDER = 0xFFFECACA;
    static final int TEXT = 0xFF0F172A;          // teks utama
    static final int TEXT2 = 0xFF64748B;         // teks sekunder
    static final int HINT = 0xFF94A3B8;
    static final int MUTED_BG = 0xFFF1F5F9;

    private static final int MATCH = ViewGroup.LayoutParams.MATCH_PARENT;
    private static final int WRAP = ViewGroup.LayoutParams.WRAP_CONTENT;

    interface Job { void run() throws Exception; }

    /** Kepala layar: bilah teal dengan judul dan (opsional) tombol kembali. */
    static final class Header {
        final LinearLayout view;
        final TextView title, subtitle;
        Header(LinearLayout view, TextView title, TextView subtitle) {
            this.view = view;
            this.title = title;
            this.subtitle = subtitle;
        }
        void setSubtitle(String s) {
            subtitle.setText(s);
            subtitle.setVisibility(s == null || s.isEmpty() ? View.GONE : View.VISIBLE);
        }
    }

    // ---- Dasar ----

    static int dp(Context c, int v) { return Math.round(v * c.getResources().getDisplayMetrics().density); }

    static LinearLayout column(Context c) {
        LinearLayout l = new LinearLayout(c);
        l.setOrientation(LinearLayout.VERTICAL);
        int p = dp(c, 16);
        l.setPadding(p, p, p, p);
        return l;
    }

    /** Baris horizontal, anak-anaknya sejajar di tengah secara vertikal. */
    static LinearLayout row(Context c) {
        LinearLayout r = new LinearLayout(c);
        r.setOrientation(LinearLayout.HORIZONTAL);
        r.setGravity(Gravity.CENTER_VERTICAL);
        return r;
    }

    static <T extends View> T add(LinearLayout l, T v) {
        l.addView(v, new LinearLayout.LayoutParams(MATCH, WRAP));
        return v;
    }

    /** Jarak ke elemen sebelumnya: 8dp bila sudah ada isi, 0 bila ini yang pertama. */
    private static int gap(LinearLayout l) { return l.getChildCount() > 0 ? dp(l.getContext(), 8) : 0; }

    private static LinearLayout.LayoutParams topGap(LinearLayout l) {
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(MATCH, WRAP);
        p.topMargin = gap(l);
        return p;
    }

    static LinearLayout.LayoutParams margins(Context c, int w, int h, int l, int t, int r, int b) {
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(w, h);
        p.setMargins(dp(c, l), dp(c, t), dp(c, r), dp(c, b));
        return p;
    }

    static long parseIso(String iso) {
        try { return java.time.OffsetDateTime.parse(iso).toInstant().toEpochMilli(); }
        catch (Exception e) { return 0; }
    }

    // ---- Bentuk ----

    static GradientDrawable shape(Context c, int fill, int stroke, int radiusDp) { return shape(c, fill, stroke, radiusDp, 1); }

    /** @param stroke 0 = tanpa border */
    static GradientDrawable shape(Context c, int fill, int stroke, int radiusDp, int strokeDp) {
        GradientDrawable g = new GradientDrawable();
        g.setColor(fill);
        g.setCornerRadius(dp(c, radiusDp));
        if (stroke != 0) g.setStroke(dp(c, strokeDp), stroke);
        return g;
    }

    static RippleDrawable ripple(Context c, int fill, int stroke, int radiusDp, int rippleColor) {
        return new RippleDrawable(ColorStateList.valueOf(rippleColor),
                shape(c, fill, stroke, radiusDp), shape(c, Color.WHITE, 0, radiusDp));
    }

    /** Jadikan view apa pun bisa diketuk dengan efek riak, tetap berbentuk kartu. */
    static void pressable(View v, int fill, int stroke, int radiusDp, Runnable onClick) {
        v.setBackground(ripple(v.getContext(), fill, stroke, radiusDp, 0x220F766E));
        v.setClickable(true);
        v.setOnClickListener(x -> onClick.run());
    }

    static TextView iconCircle(Context c, String emoji, int sizeDp, int bg) {
        TextView t = new TextView(c);
        t.setText(emoji);
        t.setTextSize(sizeDp * 0.42f);
        t.setGravity(Gravity.CENTER);
        GradientDrawable g = new GradientDrawable();
        g.setShape(GradientDrawable.OVAL);
        g.setColor(bg);
        t.setBackground(g);
        return t;
    }

    // ---- Teks ----

    static TextView tv(Context c, String s, int sp, int color, boolean bold) {
        TextView t = new TextView(c);
        t.setText(s);
        t.setTextSize(sp);
        t.setTextColor(color);
        t.setLineSpacing(0, 1.12f);
        if (bold) t.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        return t;
    }

    /** Teks umum. Ukuran >= 20 jadi judul tebal, <= 14 jadi teks sekunder. */
    static TextView text(LinearLayout l, String s, int sp) {
        Context c = l.getContext();
        TextView t = tv(c, s, sp, sp <= 14 ? TEXT2 : TEXT, sp >= 20);
        t.setPadding(0, dp(c, 4), 0, dp(c, 4));
        return add(l, t);
    }

    static TextView title(LinearLayout l, String s) { return text(l, s, 22); }

    static TextView body(LinearLayout l, String s) {
        TextView t = tv(l.getContext(), s, 15, TEXT, false);
        t.setPadding(0, dp(l.getContext(), 4), 0, dp(l.getContext(), 4));
        return add(l, t);
    }

    static TextView caption(LinearLayout l, String s) {
        TextView t = tv(l.getContext(), s, 13, TEXT2, false);
        t.setPadding(0, dp(l.getContext(), 4), 0, dp(l.getContext(), 4));
        return add(l, t);
    }

    /** Judul kecil di dalam kartu. */
    static TextView cardTitle(LinearLayout card, String s) {
        TextView t = tv(card.getContext(), s, 15, TEXT, true);
        t.setPadding(0, 0, 0, dp(card.getContext(), 8));
        return add(card, t);
    }

    /** Label bagian di halaman (di luar kartu). */
    static TextView section(LinearLayout l, String s) {
        TextView t = tv(l.getContext(), s, 13, TEXT2, true);
        t.setPadding(dp(l.getContext(), 4), dp(l.getContext(), 8), 0, dp(l.getContext(), 8));
        return add(l, t);
    }

    // ---- Kartu ----

    /** Kartu putih membulat 16dp dengan border halus 1dp (belum dipasang ke induk). */
    static LinearLayout card(Context c) {
        LinearLayout l = new LinearLayout(c);
        l.setOrientation(LinearLayout.VERTICAL);
        l.setBackground(shape(c, SURFACE, BORDER, 16));
        int p = dp(c, 16);
        l.setPadding(p, p, p, p);
        return l;
    }

    /** Kartu yang langsung dipasang ke induk dengan jarak bawah 12dp. */
    static LinearLayout card(LinearLayout parent) {
        LinearLayout c = card(parent.getContext());
        parent.addView(c, margins(parent.getContext(), MATCH, WRAP, 0, 0, 0, 12));
        return c;
    }

    /** Kartu berwarna (mis. kuning untuk permintaan, merah untuk peringatan). */
    static LinearLayout tintCard(LinearLayout parent, int fill, int stroke) {
        LinearLayout c = card(parent);
        c.setBackground(shape(parent.getContext(), fill, stroke, 16));
        return c;
    }

    /** Kotak pemberitahuan kecil di dalam kartu. */
    static TextView notice(LinearLayout parent, String s, int fg, int bg, int stroke) {
        Context c = parent.getContext();
        TextView t = tv(c, s, 13, fg, false);
        t.setBackground(shape(c, bg, stroke, 12));
        t.setPadding(dp(c, 12), dp(c, 10), dp(c, 12), dp(c, 10));
        LinearLayout.LayoutParams p = topGap(parent);
        parent.addView(t, p);
        return t;
    }

    static TextView warnNotice(LinearLayout parent, String s) { return notice(parent, s, WARN_TEXT, WARN_BG, WARN_BORDER); }

    /** Kartu yang bisa diketuk: ikon bulat, judul, keterangan, tanda panah. */
    static LinearLayout actionCard(LinearLayout parent, String icon, String title, String desc, Runnable onClick) {
        Context c = parent.getContext();
        LinearLayout card = card(parent);
        pressable(card, SURFACE, BORDER, 16, onClick);
        LinearLayout r = row(c);
        r.addView(iconCircle(c, icon, 48, TEAL_SOFT), new LinearLayout.LayoutParams(dp(c, 48), dp(c, 48)));
        LinearLayout col = new LinearLayout(c);
        col.setOrientation(LinearLayout.VERTICAL);
        col.addView(tv(c, title, 16, TEXT, true));
        TextView d = tv(c, desc, 13, TEXT2, false);
        d.setPadding(0, dp(c, 2), 0, 0);
        col.addView(d);
        r.addView(col, margins(c, 0, WRAP, 14, 0, 8, 0));
        ((LinearLayout.LayoutParams) col.getLayoutParams()).weight = 1f;
        r.addView(tv(c, "›", 24, HINT, false));
        card.addView(r, new LinearLayout.LayoutParams(MATCH, WRAP));
        return card;
    }

    // ---- Lencana ----

    static TextView badge(Context c, String s, int fg, int bg) {
        TextView t = tv(c, s, 12, fg, true);
        t.setSingleLine(true);
        t.setBackground(shape(c, bg, 0, 20));
        t.setPadding(dp(c, 10), dp(c, 4), dp(c, 10), dp(c, 4));
        return t;
    }

    static TextView addBadge(LinearLayout row, TextView b) {
        row.addView(b, margins(row.getContext(), WRAP, WRAP, 0, 0, 6, 0));
        return b;
    }

    static void setBadge(TextView b, String s, int fg, int bg) {
        b.setText(s);
        b.setTextColor(fg);
        b.setBackground(shape(b.getContext(), bg, 0, 20));
    }

    /** Batang kemajuan tipis: done dari total. */
    static LinearLayout progress(LinearLayout parent, int done, int total) {
        Context c = parent.getContext();
        LinearLayout track = new LinearLayout(c);
        track.setOrientation(LinearLayout.HORIZONTAL);
        track.setBackground(shape(c, BORDER, 0, 4));
        int t = Math.max(1, total), d = Math.max(0, Math.min(done, t));
        track.setWeightSum(t);
        View fill = new View(c);
        fill.setBackground(shape(c, d == t ? OK : TEAL, 0, 4));
        track.addView(fill, new LinearLayout.LayoutParams(0, MATCH, d));
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(MATCH, dp(c, 8));
        p.topMargin = dp(c, 4);
        p.bottomMargin = dp(c, 4);
        parent.addView(track, p);
        return track;
    }

    /** Satu baris daftar periksa: bulatan status, judul, keterangan, dan "Atur ›" / "Aktif". */
    static void checkRow(LinearLayout parent, boolean done, String label, String hint, Runnable onClick) {
        Context c = parent.getContext();
        if (parent.getChildCount() > 0) {
            View div = new View(c);
            div.setBackgroundColor(BORDER);
            parent.addView(div, new LinearLayout.LayoutParams(MATCH, Math.max(1, dp(c, 1))));
        }
        LinearLayout r = row(c);
        r.setPadding(0, dp(c, 12), 0, dp(c, 12));
        r.setBackground(new RippleDrawable(ColorStateList.valueOf(0x220F766E), null, new ColorDrawable(Color.WHITE)));
        r.setClickable(true);
        r.setOnClickListener(v -> onClick.run());

        TextView mark = tv(c, done ? "✓" : "", 14, Color.WHITE, true);
        mark.setGravity(Gravity.CENTER);
        GradientDrawable g = new GradientDrawable();
        g.setShape(GradientDrawable.OVAL);
        g.setColor(done ? OK : Color.WHITE);
        if (!done) g.setStroke(dp(c, 2), BORDER_STRONG);
        mark.setBackground(g);
        r.addView(mark, margins(c, dp(c, 26), dp(c, 26), 0, 0, 12, 0));

        LinearLayout col = new LinearLayout(c);
        col.setOrientation(LinearLayout.VERTICAL);
        col.addView(tv(c, label, 14, TEXT, true));
        if (hint != null && !hint.isEmpty()) {
            TextView h = tv(c, hint, 12, TEXT2, false);
            h.setPadding(0, dp(c, 2), 0, 0);
            col.addView(h);
        }
        LinearLayout.LayoutParams cp = new LinearLayout.LayoutParams(0, WRAP, 1f);
        r.addView(col, cp);
        r.addView(tv(c, done ? "Aktif" : "Atur ›", 12, done ? OK_TEXT : TEAL, true), margins(c, WRAP, WRAP, 8, 0, 0, 0));
        parent.addView(r, new LinearLayout.LayoutParams(MATCH, WRAP));
    }

    // ---- Tombol ----

    private static Button make(Context c, String label, int fill, int stroke, int fg, int rippleColor,
                               int radiusDp, int minHeightDp, Runnable onClick) {
        Button b = new Button(c);
        b.setText(label);
        b.setAllCaps(false);
        b.setTextColor(fg);
        b.setTextSize(15);
        b.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        b.setStateListAnimator(null);
        b.setMinWidth(0);
        b.setMinimumWidth(0);
        b.setMinHeight(dp(c, minHeightDp));
        b.setMinimumHeight(dp(c, minHeightDp));
        b.setGravity(Gravity.CENTER);
        b.setLineSpacing(0, 1.05f);
        b.setPadding(dp(c, 14), dp(c, 10), dp(c, 14), dp(c, 10));
        b.setBackground(ripple(c, fill, stroke, radiusDp, rippleColor));
        b.setOnClickListener(v -> onClick.run());
        return b;
    }

    /** Isi teal, teks putih. */
    static Button primary(Context c, String label, Runnable onClick) {
        return make(c, label, TEAL, 0, Color.WHITE, 0x44FFFFFF, 12, 48, onClick);
    }

    /** Isi putih, border abu, teks gelap. */
    static Button secondary(Context c, String label, Runnable onClick) {
        return make(c, label, SURFACE, BORDER_STRONG, TEXT, 0x220F172A, 12, 48, onClick);
    }

    /** Isi merah muda, border merah muda, teks merah. */
    static Button danger(Context c, String label, Runnable onClick) {
        return make(c, label, DANGER_BG, DANGER_BORDER, DANGER, 0x22DC2626, 12, 48, onClick);
    }

    /** Aksen lembut: isi teal muda, teks teal. */
    static Button soft(Context c, String label, Runnable onClick) {
        return make(c, label, TEAL_SOFT, 0, TEAL, 0x330F766E, 12, 48, onClick);
    }

    private static Button put(LinearLayout l, Button b) {
        l.addView(b, topGap(l));
        return b;
    }

    static Button primaryButton(LinearLayout l, String s, Runnable onClick) { return put(l, primary(l.getContext(), s, onClick)); }
    static Button secondaryButton(LinearLayout l, String s, Runnable onClick) { return put(l, secondary(l.getContext(), s, onClick)); }
    static Button dangerButton(LinearLayout l, String s, Runnable onClick) { return put(l, danger(l.getContext(), s, onClick)); }
    static Button softButton(LinearLayout l, String s, Runnable onClick) { return put(l, soft(l.getContext(), s, onClick)); }

    /** Tombol bawaan (kompatibel dengan kode lama): gaya sekunder. */
    static Button button(LinearLayout l, String s, Runnable onClick) { return secondaryButton(l, s, onClick); }

    /** Susun 2-3 tombol sejajar dengan lebar sama. */
    static LinearLayout gridRow(LinearLayout parent, Button... buttons) {
        Context c = parent.getContext();
        LinearLayout r = new LinearLayout(c);
        r.setOrientation(LinearLayout.HORIZONTAL);
        r.setBaselineAligned(false);
        boolean tight = buttons.length >= 3;
        for (int i = 0; i < buttons.length; i++) {
            Button b = buttons[i];
            if (tight) {
                b.setTextSize(12);
                b.setPadding(dp(c, 4), dp(c, 10), dp(c, 4), dp(c, 10));
            }
            b.setMinHeight(dp(c, 52));
            b.setMinimumHeight(dp(c, 52));
            LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(0, WRAP, 1f);
            if (i > 0) p.leftMargin = dp(c, 8);
            r.addView(b, p);
        }
        parent.addView(r, topGap(parent));
        return r;
    }

    // ---- Tombol kapsul (di atas latar teal gelap, mis. layar kunci) ----

    static Button capsule(Context c, String label, int fill, int stroke, int fg, Runnable onClick) {
        return make(c, label, fill, stroke, fg, 0x330F766E, 28, 52, onClick);
    }

    private static Button putCapsule(LinearLayout l, Button b) {
        l.addView(b, margins(l.getContext(), MATCH, WRAP, 0, 10, 0, 0));
        return b;
    }

    /** Kapsul putih, teks teal: aksi utama di atas latar teal. */
    static Button whiteCapsule(LinearLayout l, String s, Runnable onClick) {
        return putCapsule(l, capsule(l.getContext(), s, Color.WHITE, 0, TEAL, onClick));
    }

    /** Kapsul semi-transparan, teks putih: aksi pendukung di atas latar teal. */
    static Button ghostCapsule(LinearLayout l, String s, Runnable onClick) {
        return putCapsule(l, capsule(l.getContext(), s, Color.argb(46, 255, 255, 255), Color.argb(115, 255, 255, 255), Color.WHITE, onClick));
    }

    /** Kapsul SOS merah lembut. */
    static Button sosCapsule(LinearLayout l, String s, Runnable onClick) {
        return putCapsule(l, capsule(l.getContext(), s, DANGER_BG, DANGER_BORDER, DANGER, onClick));
    }

    // ---- Tombol mengambang (FAB) ----

    /** Tombol bulat 56dp dengan bayangan lembut. */
    static TextView fab(Context c, String emoji, int color, Runnable onClick) {
        TextView t = iconCircle(c, emoji, 56, color);
        t.setTextSize(22);
        t.setElevation(dp(c, 6));
        t.setClickable(true);
        t.setOnClickListener(v -> onClick.run());
        return t;
    }

    /** Kolom tombol mengambang di kanan bawah. */
    static LinearLayout fabColumn(Context c, View... fabs) {
        LinearLayout col = new LinearLayout(c);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setGravity(Gravity.END);
        for (int i = 0; i < fabs.length; i++) {
            LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(dp(c, 56), dp(c, 56));
            if (i > 0) p.topMargin = dp(c, 12);
            col.addView(fabs[i], p);
        }
        return col;
    }

    /** Pasang tombol mengambang di kanan bawah layar Activity (setelah setContentView/screen). */
    static void addFabs(Activity a, View... fabs) {
        ViewGroup content = a.findViewById(android.R.id.content);
        android.widget.FrameLayout.LayoutParams p = new android.widget.FrameLayout.LayoutParams(WRAP, WRAP,
                Gravity.END | Gravity.BOTTOM);
        p.setMargins(0, 0, dp(a, 16), dp(a, 20));
        content.addView(fabColumn(a, fabs), p);
    }

    // ---- Input ----

    /** Beri gaya kotak membulat 12dp, border #CBD5E1, padding nyaman; border teal saat fokus. */
    static void styleInput(EditText e) {
        Context c = e.getContext();
        StateListDrawable sl = new StateListDrawable();
        sl.addState(new int[]{android.R.attr.state_focused}, shape(c, SURFACE, TEAL, 12, 2));
        sl.addState(new int[]{}, shape(c, SURFACE, BORDER_STRONG, 12, 1));
        e.setBackground(sl);
        e.setPadding(dp(c, 14), dp(c, 12), dp(c, 14), dp(c, 12));
        e.setMinHeight(dp(c, 48));
        e.setTextSize(15);
        e.setTextColor(TEXT);
        e.setHintTextColor(HINT);
    }

    /** Gaya input untuk latar teal gelap (layar kunci). */
    static void styleInputDark(EditText e) {
        Context c = e.getContext();
        e.setBackground(shape(c, Color.argb(46, 255, 255, 255), Color.argb(115, 255, 255, 255), 12));
        e.setPadding(dp(c, 14), dp(c, 12), dp(c, 14), dp(c, 12));
        e.setMinHeight(dp(c, 48));
        e.setTextSize(15);
        e.setTextColor(Color.WHITE);
        e.setHintTextColor(Color.rgb(200, 230, 225));
    }

    static EditText input(LinearLayout l, String hint, int type) {
        EditText e = new EditText(l.getContext());
        e.setHint(hint);
        e.setInputType(type);
        styleInput(e);
        l.addView(e, topGap(l));
        return e;
    }

    // ---- Layar ----

    /** Kepala bersih berwarna teal (menyatu dengan status bar). Selalu menampilkan logo; onBack != null: logo bisa diketuk untuk kembali. */
    static Header header(Context c, String title, String subtitle, Runnable onBack) {
        LinearLayout h = new LinearLayout(c);
        h.setOrientation(LinearLayout.HORIZONTAL);
        h.setGravity(Gravity.CENTER_VERTICAL);
        h.setBackground(headerShape(c));
        h.setPadding(dp(c, 16), dp(c, 12), dp(c, 16), dp(c, 18));
        // Logo NESTLY (latar transparan, menyatu dengan header). Bila ada onBack, mengetuk logo = kembali.
        ImageView logo = new ImageView(c);
        logo.setImageResource(R.drawable.logo_header);
        logo.setScaleType(ImageView.ScaleType.FIT_CENTER);
        logo.setAdjustViewBounds(true);
        logo.setContentDescription(onBack != null ? "Kembali" : "NESTLY");
        if (onBack != null) {
            logo.setClickable(true);
            logo.setOnClickListener(v -> onBack.run());
        }
        h.addView(logo, margins(c, dp(c, 36), dp(c, 42), 0, 0, 12, 0));
        LinearLayout col = new LinearLayout(c);
        col.setOrientation(LinearLayout.VERTICAL);
        TextView t = tv(c, title, 20, Color.WHITE, true);
        t.setSingleLine(true);
        t.setEllipsize(TextUtils.TruncateAt.END);
        col.addView(t);
        TextView s = tv(c, subtitle == null ? "" : subtitle, 13, TEAL_SOFT, false);
        s.setSingleLine(true);
        s.setEllipsize(TextUtils.TruncateAt.END);
        s.setVisibility(subtitle == null || subtitle.isEmpty() ? View.GONE : View.VISIBLE);
        col.addView(s);
        h.addView(col, new LinearLayout.LayoutParams(0, WRAP, 1f));
        return new Header(h, t, s);
    }

    private static GradientDrawable headerShape(Context c) {
        float r = dp(c, 20);
        GradientDrawable g = new GradientDrawable();
        g.setColor(TEAL);
        g.setCornerRadii(new float[]{0, 0, 0, 0, r, r, r, r});
        return g;
    }

    /** Halaman penuh: kepala teal di atas, isi bisa digulir di bawahnya. */
    static Header screen(Activity a, String title, String subtitle, Runnable onBack, LinearLayout content) {
        Header h = header(a, title, subtitle, onBack);
        LinearLayout root = new LinearLayout(a);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(BG);
        root.setFitsSystemWindows(true);
        root.addView(h.view, new LinearLayout.LayoutParams(MATCH, WRAP));
        ScrollView s = new ScrollView(a);
        s.setVerticalScrollBarEnabled(false);
        s.addView(content, new ViewGroup.LayoutParams(MATCH, WRAP));
        root.addView(s, new LinearLayout.LayoutParams(MATCH, 0, 1f));
        a.setContentView(root);
        return h;
    }

    /** Kompatibel dengan kode lama: halaman dengan kepala "NESTLY". */
    static void page(Activity a, LinearLayout content) { screen(a, "NESTLY", null, null, content); }

    /** Dialog pilihan: pesan di atas, tombol pilihan di bawahnya. (setMessage dan setItems tidak bisa dipakai bersamaan: daftar pilihan tidak tampil.) */
    static void choose(Activity a, String title, String message, String[] labels, java.util.function.IntConsumer onPick) {
        LinearLayout box = column(a);
        caption(box, message);
        final AlertDialog[] dlg = new AlertDialog[1];
        for (int i = 0; i < labels.length; i++) {
            final int idx = i;
            Button b = i == 0 ? primaryButton(box, labels[i], () -> { dlg[0].dismiss(); onPick.accept(idx); })
                    : secondaryButton(box, labels[i], () -> { dlg[0].dismiss(); onPick.accept(idx); });
            ((LinearLayout.LayoutParams) b.getLayoutParams()).topMargin = dp(a, 10);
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

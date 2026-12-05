package id.keluarga.jaga;

import android.content.Context;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.TextView;
import org.json.JSONObject;
import java.text.SimpleDateFormat;
import java.time.OffsetDateTime;
import java.util.Date;
import java.util.Locale;

/** Gelembung pesan untuk ruang keluarga (dipakai di layar chat dan di layar kunci). */
final class ChatUi {
    private ChatUi() { }

    private static String when(String iso) {
        try {
            long ms = OffsetDateTime.parse(iso).toInstant().toEpochMilli();
            long day = 24L * 3600 * 1000;
            boolean today = System.currentTimeMillis() / day == ms / day;
            return new SimpleDateFormat(today ? "HH:mm" : "dd/MM HH:mm", Locale.getDefault()).format(new Date(ms));
        } catch (Exception e) { return ""; }
    }

    private static TextView tv(Context c, String s, int sp, int color, boolean bold) {
        TextView t = new TextView(c);
        t.setText(s);
        t.setTextSize(sp);
        t.setTextColor(color);
        if (bold) t.setTypeface(Typeface.DEFAULT_BOLD);
        return t;
    }

    /** @param dark true bila latarnya hijau tua (layar kunci) */
    static View bubble(Context c, JSONObject x, boolean dark) {
        boolean mine = x.optBoolean("mine"), urgent = x.optBoolean("urgent");
        int bg, fg, sub;
        if (urgent) { bg = Color.rgb(254, 226, 226); fg = Color.rgb(127, 29, 29); sub = Color.rgb(185, 28, 28); }
        else if (mine) {
            if (dark) { bg = Color.rgb(236, 253, 250); fg = Color.rgb(19, 78, 74); sub = Color.rgb(55, 110, 105); }
            else { bg = Color.rgb(15, 118, 110); fg = Color.WHITE; sub = Color.rgb(204, 251, 241); }
        } else {
            if (dark) { bg = Color.rgb(10, 84, 78); fg = Color.WHITE; sub = Color.rgb(167, 243, 208); }
            else { bg = Color.rgb(236, 239, 241); fg = Color.rgb(30, 41, 59); sub = Color.rgb(100, 116, 139); }
        }
        int big = Ui.dp(c, 16), small = Ui.dp(c, 4);
        GradientDrawable g = new GradientDrawable();
        g.setColor(bg);
        g.setCornerRadii(mine ? new float[]{big, big, big, big, small, small, big, big}
                              : new float[]{big, big, big, big, big, big, small, small});
        LinearLayout b = new LinearLayout(c);
        b.setOrientation(LinearLayout.VERTICAL);
        b.setBackground(g);
        b.setPadding(Ui.dp(c, 12), Ui.dp(c, 7), Ui.dp(c, 12), Ui.dp(c, 6));
        int maxW = Math.round(c.getResources().getDisplayMetrics().widthPixels * 0.74f);
        if (urgent) b.addView(tv(c, "🚨 PENTING", 11, sub, true));
        if (!mine) {
            TextView n = tv(c, x.optString("name") + " • " + FamilyChat.role(x.optString("role")), 12, sub, true);
            n.setMaxWidth(maxW);
            b.addView(n);
        }
        TextView body = tv(c, x.optString("body"), 15, fg, false);
        body.setMaxWidth(maxW);
        b.addView(body);
        TextView time = tv(c, when(x.optString("at")), 10, sub, false);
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

    /** Tombol bulat kecil (ikon/emoji) untuk baris ketik. */
    static TextView roundButton(Context c, String label, int bgColor) {
        TextView t = tv(c, label, 18, Color.WHITE, true);
        t.setGravity(Gravity.CENTER);
        GradientDrawable g = new GradientDrawable();
        g.setShape(GradientDrawable.OVAL);
        g.setColor(bgColor);
        t.setBackground(g);
        t.setClickable(true);
        return t;
    }
}

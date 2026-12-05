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

/** Layar "HP dikunci". Telepon orang tua dan panggilan darurat tetap bisa dipakai. */
final class LockOverlay {
    private final Context c;
    private LinearLayout view;
    private long dialUntil, graceUntil;

    LockOverlay(Context c) { this.c = c; }

    void show(boolean wanted, String phone) {
        WindowManager wm = c.getSystemService(WindowManager.class);
        boolean show = wanted && Settings.canDrawOverlays(c);
        if (!show) {
            if (view != null) { try { wm.removeView(view); } catch (Exception ignored) { } view = null; }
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
        Ui.button(l, "Panggilan darurat 112", () -> dial("112"));
        Ui.button(l, "⏰ Minta tambahan waktu", () -> ChildActions.requestTime(c));
        Ui.button(l, "🆘 Kirim SOS", () -> ChildActions.sos(c));
        try {
            wm.addView(l, new WindowManager.LayoutParams(WindowManager.LayoutParams.MATCH_PARENT,
                    WindowManager.LayoutParams.MATCH_PARENT, WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
                    WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN, PixelFormat.OPAQUE));
            view = l;
        } catch (Exception ignored) { }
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

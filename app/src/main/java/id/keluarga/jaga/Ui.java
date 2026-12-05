package id.keluarga.jaga;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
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

/** Pembuat tampilan dan notifikasi sederhana. */
final class Ui {
    static final ExecutorService IO = Executors.newFixedThreadPool(3);

    interface Job { void run() throws Exception; }

    static int dp(Context c, int v) { return Math.round(v * c.getResources().getDisplayMetrics().density); }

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
        s.addView(content);
        a.setContentView(s);
    }

    static <T extends View> T add(LinearLayout l, T v) {
        l.addView(v, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        return v;
    }

    static TextView text(LinearLayout l, String s, int sp) {
        TextView t = new TextView(l.getContext());
        t.setText(s);
        t.setTextSize(sp);
        t.setPadding(0, dp(l.getContext(), 6), 0, dp(l.getContext(), 6));
        return add(l, t);
    }

    static Button button(LinearLayout l, String s, Runnable onClick) {
        Button b = new Button(l.getContext());
        b.setText(s);
        b.setAllCaps(false);
        b.setOnClickListener(v -> onClick.run());
        return add(l, b);
    }

    static EditText input(LinearLayout l, String hint, int type) {
        EditText e = new EditText(l.getContext());
        e.setHint(hint);
        e.setInputType(type);
        return add(l, e);
    }

    /** Dialog pilihan: pesan di atas, tombol pilihan di bawahnya. (setMessage dan setItems tidak bisa dipakai bersamaan: daftar pilihan tidak tampil.) */
    static void choose(Activity a, String title, String message, String[] labels, java.util.function.IntConsumer onPick) {
        LinearLayout box = column(a);
        text(box, message, 15);
        final AlertDialog[] dlg = new AlertDialog[1];
        for (int i = 0; i < labels.length; i++) {
            final int idx = i;
            button(box, labels[i], () -> { dlg[0].dismiss(); onPick.accept(idx); });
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

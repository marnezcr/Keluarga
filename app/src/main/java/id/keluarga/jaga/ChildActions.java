package id.keluarga.jaga;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import android.widget.Toast;

/** Aksi satu ketukan di HP anak. */
final class ChildActions {
    private static void say(Context c, String s) {
        new Handler(Looper.getMainLooper()).post(() -> Toast.makeText(c, s, Toast.LENGTH_LONG).show());
    }

    static void arrived(Context c) {
        long now = System.currentTimeMillis();
        if (now - Store.p(c).getLong("arrived_at", 0) < 60000) { say(c, "Sudah terkirim barusan"); return; }
        Ui.IO.execute(() -> {
            try {
                Api.rpc(c, "add_alert", Api.args("p_id", Store.get(c, "device"), "p_kind", "arrived",
                        "p_body", "✅ Anak menandai sudah sampai"));
                Store.p(c).edit().putLong("arrived_at", now).apply();
                say(c, "Orang tua sudah diberi tahu");
            } catch (Exception e) { say(c, "Gagal, cek internet"); }
        });
    }

    static void requestTime(Context c) {
        Ui.IO.execute(() -> {
            try {
                Api.rpc(c, "request_time", Api.args("p_id", Store.get(c, "device")));
                say(c, "Permintaan dikirim ke orang tua");
            } catch (Exception e) { say(c, "Gagal, cek internet"); }
        });
    }

    static void sos(Context c) {
        Ui.IO.execute(() -> {
            try {
                Api.rpc(c, "add_alert", Api.args("p_id", Store.get(c, "device"), "p_kind", "sos",
                        "p_body", "🆘 SOS! Anak meminta bantuan"));
                say(c, "SOS terkirim");
            } catch (Exception e) { say(c, "SOS gagal, cek internet"); }
        });
    }

    /** Pesan teks dari anak ke orang tua (tampil sebagai notifikasi di HP orang tua). */
    static void message(Context c, String text, Runnable onSent) {
        String t = text == null ? "" : text.trim();
        if (t.isEmpty()) { say(c, "Tulis pesan dulu"); return; }
        long now = System.currentTimeMillis();
        if (now - Store.p(c).getLong("msg_at", 0) < 5000) { say(c, "Tunggu sebentar sebelum mengirim lagi"); return; }
        if (t.length() > 150) t = t.substring(0, 150);
        final String body = "💬 " + t;
        Ui.IO.execute(() -> {
            try {
                Api.rpc(c, "add_alert", Api.args("p_id", Store.get(c, "device"), "p_kind", "child_msg", "p_body", body));
                Store.p(c).edit().putLong("msg_at", now).apply();
                Chat.add(c, "child", true, body.substring(3));
                say(c, "Pesan terkirim ke orang tua");
                if (onSent != null) new Handler(Looper.getMainLooper()).post(onSent);
            } catch (Exception e) { say(c, "Gagal mengirim, cek internet"); }
        });
    }
}

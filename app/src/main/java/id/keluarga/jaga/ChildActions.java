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

    /** Tipe aksi jarak jauh yang bisa dimatikan anak di menu izin: ring, photo, screenshot, audio. */
    static final String[] REMOTE = {"ring", "photo", "screenshot", "audio"};

    /** Apakah anak mengizinkan aksi ini (centang di menu izin HP anak). Bawaan: diizinkan. */
    static boolean allowed(Context c, String type) {
        for (String t : REMOTE) if (t.equals(type)) return Store.p(c).getBoolean("allow_" + type, true);
        return true;
    }

    static String label(String type, String body) {
        switch (type) {
            case "ring": return "Bunyikan alarm";
            case "photo": return "front".equals(body) ? "Ambil foto (kamera depan)" : "Ambil foto (kamera belakang)";
            case "screenshot": return "Tangkap layar";
            case "audio": return "Rekam suara";
            default: return type;
        }
    }

    /** Aksi ditolak karena tidak dicentang: tidak dijalankan sama sekali, orang tua diberi tahu. */
    static void denied(Context c, String type, String body) {
        Ui.IO.execute(() -> {
            try {
                Api.rpc(c, "add_alert", Api.args("p_id", Store.get(c, "device"), "p_kind", "ditolak",
                        "p_body", "🚫 " + label(type, body) + " ditolak: tidak diizinkan di HP anak"));
            } catch (Exception ignored) { }
        });
    }

    /** Kirim pilihan izin ke server agar orang tua langsung tahu (send_command juga menolak di server). */
    static void pushAllow(Context c) throws Exception {
        Api.rpc(c, "set_remote_allow", Api.args("p_id", Store.get(c, "device"),
                "p_ring", allowed(c, "ring"), "p_photo", allowed(c, "photo"),
                "p_screenshot", allowed(c, "screenshot"), "p_audio", allowed(c, "audio")));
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

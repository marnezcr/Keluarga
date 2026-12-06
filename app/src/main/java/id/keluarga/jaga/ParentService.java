package id.keluarga.jaga;

import android.app.Service;
import android.content.Intent;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import org.json.JSONArray;
import org.json.JSONObject;

/** Memeriksa peringatan (SOS, keluar zona, dll.) selama orang tua masuk akun. */
public class ParentService extends Service {
    private final Handler h = new Handler(Looper.getMainLooper());

    private final Runnable tick = new Runnable() {
        @Override public void run() {
            Ui.IO.execute(ParentService.this::check);
            h.postDelayed(this, 30000);
        }
    };

    @Override public int onStartCommand(Intent i, int flags, int startId) {
        if (!Store.get(this, "role").equals("parent")) { stopSelf(); return START_NOT_STICKY; }
        try {
            startForeground(1, Ui.notification(this, "Status", "NESTLY aktif",
                    "Menunggu peringatan dari HP anak", false, ParentActivity.class));
        } catch (Exception e) { stopSelf(); return START_NOT_STICKY; }
        h.removeCallbacks(tick);
        h.post(tick);
        return START_STICKY;
    }

    private long lastChat, lastOffline, lastClean;
    private static final long CLEAN_EVERY_MS = 6 * 3600_000L; // bersihkan media lama di cloud tiap 6 jam
    private static final long CHAT_EVERY_MS = 60_000L;     // chat keluarga: cukup tiap 1 menit
    private static final long OFFLINE_EVERY_MS = 300_000L; // batas "tidak aktif" 30 menit, jadi cek tiap 5 menit sudah cukup

    private synchronized void check() {
        // peringatan (SOS, zona, pesan anak) tetap tiap siklus agar cepat tampil
        try {
            long after = Store.p(this).getLong("alert_id", 0);
            JSONArray a = (JSONArray) Api.rpc(this, "get_alerts", Api.args("p_after", after));
            for (int i = 0; i < a.length(); i++) {
                JSONObject x = a.getJSONObject(i);
                if ("child_msg".equals(x.optString("kind"))) {
                    String b = x.optString("body");
                    Chat.add(this, x.optString("device_id", x.optString("name")), false, b.startsWith("💬 ") ? b.substring(3) : b);
                }
                Ui.notify(this, 100 + (int) (x.getLong("id") % 1000), x.optString("name"), x.optString("body"), ParentActivity.class);
                after = Math.max(after, x.getLong("id"));
            }
            Store.p(this).edit().putLong("alert_id", after).apply();
        } catch (Exception ignored) { }
        long now = android.os.SystemClock.elapsedRealtime();
        if (lastChat == 0 || now - lastChat >= CHAT_EVERY_MS) {
            lastChat = now;
            try { FamilyChat.pollAndNotify(this); } catch (Exception ignored) { }
        }
        if (lastOffline == 0 || now - lastOffline >= OFFLINE_EVERY_MS) {
            lastOffline = now;
            checkOffline();
        }
        if (lastClean == 0 || now - lastClean >= CLEAN_EVERY_MS) {
            lastClean = now;
            try {
                JSONArray devs = (JSONArray) Api.rpc(this, "list_devices", null);
                for (int i = 0; i < devs.length(); i++)
                    Api.cleanupMedia(this, devs.getJSONObject(i).getString("id"), Api.MEDIA_KEEP_DAYS, Api.MEDIA_KEEP_MAX);
            } catch (Exception ignored) { }
        }
    }

    private static final long OFFLINE_MS = 30 * 60 * 1000L;

    /** Beri tahu bila HP anak tidak melapor lebih dari 30 menit, dan saat kembali. */
    private void checkOffline() {
        try {
            JSONArray a = (JSONArray) Api.rpc(this, "list_devices", null);
            for (int i = 0; i < a.length(); i++) {
                JSONObject d = a.getJSONObject(i);
                String key = "off_" + d.getString("id");
                boolean flagged = Store.p(this).getBoolean(key, false);
                long seen = d.isNull("last_seen") ? 0 : java.time.OffsetDateTime.parse(d.getString("last_seen")).toInstant().toEpochMilli();
                if (seen == 0) continue;
                boolean off = System.currentTimeMillis() - seen > OFFLINE_MS;
                int nid = 600 + Math.abs(d.getString("id").hashCode() % 300);
                if (off && !flagged) {
                    String at = new java.text.SimpleDateFormat("HH:mm", java.util.Locale.US).format(new java.util.Date(seen));
                    Ui.notify(this, nid, d.optString("name"), "📴 HP tidak aktif sejak " + at
                            + ". Mungkin mati, tanpa internet, atau aplikasi dihentikan.", ParentActivity.class);
                    Store.p(this).edit().putBoolean(key, true).apply();
                } else if (!off && flagged) {
                    Ui.notify(this, nid, d.optString("name"), "📶 HP kembali aktif", ParentActivity.class);
                    Store.p(this).edit().putBoolean(key, false).apply();
                }
            }
        } catch (Exception ignored) { }
    }

    @Override public void onDestroy() { h.removeCallbacks(tick); super.onDestroy(); }

    @Override public IBinder onBind(Intent i) { return null; }
}

package id.keluarga.jaga;

import android.Manifest;
import android.app.Service;
import android.app.admin.DevicePolicyManager;
import android.app.usage.UsageStats;
import android.app.usage.UsageStatsManager;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.pm.PackageManager;
import android.location.Location;
import android.location.LocationListener;
import android.location.LocationManager;
import android.media.AudioAttributes;
import android.media.AudioManager;
import android.media.Ringtone;
import android.media.RingtoneManager;
import android.os.BatteryManager;
import android.os.Bundle;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.PowerManager;
import android.os.SystemClock;
import android.provider.Settings;
import org.json.JSONArray;
import org.json.JSONObject;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;

/** Layanan di HP anak. Selalu menampilkan notifikasi. */
public class ChildService extends Service implements LocationListener {
    private final Handler h = new Handler(Looper.getMainLooper());
    private final ExecutorService io = Executors.newSingleThreadExecutor();
    private LocationManager lm;
    private LockOverlay overlay;
    private volatile Location last;
    private volatile boolean stopped;
    private boolean started, fast;
    /** Selama orang tua melihat layar anak: lapor tiap ~5 detik, GPS lebih rapat. */
    private long liveUntil;
    private long lastUsage;
    private final AtomicBoolean syncing = new AtomicBoolean();
    private Ringtone ringtone;
    private PowerManager.WakeLock wake;

    @Override public int onStartCommand(Intent i, int flags, int startId) {
        if (Store.get(this, "device").isEmpty()) { stopSelf(); return START_NOT_STICKY; }
        try {
            startForeground(2, Ui.notification(this, "Status", "HP ini dipantau orang tua",
                    "Lokasi dan kontrol orang tua aktif", false, ChildActivity.class));
        } catch (Exception e) { stopSelf(); return START_NOT_STICKY; }
        Owner.harden(this); // no-op bila bukan Device Owner
        if (!started) {
            started = true;
            // agar perintah tetap diterima saat layar mati
            wake = getSystemService(PowerManager.class).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "jaga:child");
            wake.acquire();
            lm = getSystemService(LocationManager.class);
            overlay = new LockOverlay(this);
            listen(false);
            h.post(tick);
            h.post(guard);
        }
        return START_STICKY;
    }

    private void listen(boolean quick) {
        if (checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) != PackageManager.PERMISSION_GRANTED) return;
        fast = quick;
        lm.removeUpdates(this);
        for (String p : new String[]{LocationManager.GPS_PROVIDER, LocationManager.NETWORK_PROVIDER}) {
            try { lm.requestLocationUpdates(p, quick ? 3000 : 30000, quick ? 0 : 15, this, Looper.getMainLooper()); }
            catch (Exception ignored) { }
        }
    }

    @Override public void onLocationChanged(Location l) {
        // abaikan fix yang jauh lebih kasar bila fix sebelumnya masih baru
        if (last != null && l.getAccuracy() > last.getAccuracy() * 3
                && l.getElapsedRealtimeNanos() - last.getElapsedRealtimeNanos() < 60_000_000_000L) return;
        last = l; // dikirim ke Supabase pada sync berikutnya
    }

    @Override public void onProviderEnabled(String p) { }
    @Override public void onProviderDisabled(String p) { }
    @Override public void onStatusChanged(String p, int s, Bundle b) { }

    /** Orang tua sedang membuka layar anak: percepat pelaporan (~5 detik) sampai penanda hilang. */
    private void watch() {
        if (stopped) return;
        long now = SystemClock.elapsedRealtime();
        boolean was = now < liveUntil;
        liveUntil = now + 30000;
        if (!fast) listen(true);
        if (!was) { h.removeCallbacks(tick); h.postDelayed(tick, 5000); }
    }

    private final Runnable tick = new Runnable() {
        @Override public void run() {
            if (stopped) return;
            long now = SystemClock.elapsedRealtime();
            if (fast && now > liveUntil) listen(false);
            sync();
            h.postDelayed(this, now < liveUntil ? 5000 : 20000);
        }
    };

    /** Menerapkan status kunci tiap 2 detik (tetap berjalan saat offline). */
    private final Runnable guard = new Runnable() {
        @Override public void run() {
            if (stopped) return;
            boolean bonus = System.currentTimeMillis() < Store.p(ChildService.this).getLong("bonus_until", 0);
            boolean lock = (Store.p(ChildService.this).getBoolean("locked", false) || isSleepTime()) && !bonus;
            boolean was = Store.p(ChildService.this).getBoolean("was_locked", false);
            if (lock != was) {
                Store.p(ChildService.this).edit().putBoolean("was_locked", lock).apply();
                if (lock) lockScreen();
            }
            AudioManager am = getSystemService(AudioManager.class);
            boolean inCall = am.getMode() != AudioManager.MODE_NORMAL;
            overlay.show(lock && !inCall, Store.get(ChildService.this, "phone"));
            h.postDelayed(this, 2000);
        }
    };

    private boolean isSleepTime() {
        String a = Store.get(this, "sleep_start"), b = Store.get(this, "sleep_end");
        if (a.length() != 5 || b.length() != 5 || a.equals(b)) return false;
        Calendar c = Calendar.getInstance();
        String now = String.format(java.util.Locale.US, "%02d:%02d", c.get(Calendar.HOUR_OF_DAY), c.get(Calendar.MINUTE));
        boolean afterStart = now.compareTo(a) >= 0, beforeEnd = now.compareTo(b) < 0;
        return a.compareTo(b) < 0 ? afterStart && beforeEnd : afterStart || beforeEnd;
    }

    private boolean adminActive() {
        return getSystemService(DevicePolicyManager.class).isAdminActive(new ComponentName(this, AdminReceiver.class));
    }

    private void lockScreen() {
        if (adminActive()) getSystemService(DevicePolicyManager.class).lockNow();
    }

    private void sync() {
        if (stopped || !syncing.compareAndSet(false, true)) return; // jangan menumpuk bila jaringan lambat
        final boolean withUsage = lastUsage == 0 || SystemClock.elapsedRealtime() - lastUsage > 300000;
        io.execute(() -> {
            try {
                String id = Store.get(this, "device");
                if (id.isEmpty()) return;
                Object o = Api.rpc(this, "get_device", Api.args("p_id", id));
                if (o == JSONObject.NULL) { h.post(this::unpair); return; }
                JSONObject d = (JSONObject) o;
                if (d.optBoolean("watching")) h.post(this::watch);
                Store.p(this).edit()
                        .putBoolean("locked", d.optBoolean("locked"))
                        .putString("sleep_start", d.optString("sleep_start"))
                        .putString("sleep_end", d.optString("sleep_end"))
                        .putString("phone", d.optString("parent_phone"))
                        .putLong("bonus_until", d.optInt("bonus_left") > 0
                                ? System.currentTimeMillis() + d.optInt("bonus_left") * 1000L : 0)
                        .apply();

                Intent bat = registerReceiver(null, new IntentFilter(Intent.ACTION_BATTERY_CHANGED));
                int level = bat == null ? 0 : bat.getIntExtra(BatteryManager.EXTRA_LEVEL, 0) * 100
                        / Math.max(1, bat.getIntExtra(BatteryManager.EXTRA_SCALE, 100));
                boolean charging = bat != null && bat.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0) != 0;
                Location l = last;
                Integer age = l == null ? null
                        : (int) ((SystemClock.elapsedRealtimeNanos() - l.getElapsedRealtimeNanos()) / 1_000_000_000L);
                Api.rpc(this, "report_state", Api.args("p_id", id,
                        "p_lat", l == null ? null : l.getLatitude(), "p_lon", l == null ? null : l.getLongitude(),
                        "p_acc", l == null ? null : (double) l.getAccuracy(), "p_loc_age", age,
                        "p_battery", level, "p_charging", charging, "p_admin", adminActive(),
                        "p_overlay", Settings.canDrawOverlays(this), "p_usage", withUsage ? usage() : null));
                if (withUsage) lastUsage = SystemClock.elapsedRealtime();

                checkZones(id, d.optJSONArray("zones"), l);
                boolean gps = lm.isProviderEnabled(LocationManager.GPS_PROVIDER)
                        || lm.isProviderEnabled(LocationManager.NETWORK_PROVIDER);
                boolean gpsWas = Store.p(this).getBoolean("gps_off_sent", false);
                if (!gps && !gpsWas) {
                    alert(id, "gps_off", "📵 Lokasi (GPS) dimatikan di HP anak");
                    Store.p(this).edit().putBoolean("gps_off_sent", true).apply();
                } else if (gps && gpsWas) {
                    alert(id, "gps_on", "📍 Lokasi (GPS) di HP anak aktif kembali");
                    Store.p(this).edit().putBoolean("gps_off_sent", false).apply();
                }
                if (level <= 15 && !charging) {
                    if (!Store.p(this).getBoolean("low_sent", false)) {
                        alert(id, "low_battery", "🔋 Baterai HP anak tinggal " + level + "%");
                        Store.p(this).edit().putBoolean("low_sent", true).apply();
                    }
                } else if (level > 25) Store.p(this).edit().putBoolean("low_sent", false).apply();

                JSONArray cmds = (JSONArray) Api.rpc(this, "fetch_commands", Api.args("p_id", id));
                for (int i = 0; i < cmds.length(); i++) {
                    JSONObject c = cmds.getJSONObject(i);
                    h.post(() -> execute(c.optString("type"), c.optString("body")));
                }
            } catch (Exception ignored) { // offline: dicoba lagi pada tick berikutnya
            } finally { syncing.set(false); }
        });
    }

    private void alert(String id, String kind, String body) throws Exception {
        Api.rpc(this, "add_alert", Api.args("p_id", id, "p_kind", kind, "p_body", body));
    }

    /** Peringatan tiba/berangkat untuk tiap zona. Evaluasi pertama hanya mencatat posisi awal. */
    private void checkZones(String id, JSONArray zones, Location l) throws Exception {
        if (zones == null || zones.length() == 0) { Store.p(this).edit().remove("zone_state").apply(); return; }
        if (l == null || l.getAccuracy() > 100) return;
        String prev = Store.p(this).getString("zone_state", null);
        List<String> was = new ArrayList<>();
        if (prev != null) for (String x : prev.split("\\|")) if (!x.isEmpty()) was.add(x);
        List<String> now = new ArrayList<>();
        for (int i = 0; i < zones.length(); i++) {
            JSONObject z = zones.getJSONObject(i);
            String key = z.optString("n").replace("|", "/") + "@" + z.optDouble("lat") + "," + z.optDouble("lon");
            float[] out = new float[1];
            Location.distanceBetween(l.getLatitude(), l.getLongitude(), z.optDouble("lat"), z.optDouble("lon"), out);
            boolean inside = was.contains(key) ? out[0] <= z.optInt("r") + 30 : out[0] <= z.optInt("r");
            if (inside) now.add(key);
            if (prev != null && inside != was.contains(key)) {
                String name = z.optString("n", "zona");
                alert(id, inside ? "zone_enter" : "zone_exit",
                        inside ? "📍 Anak tiba di " + name : "🚶 Anak berangkat dari " + name);
            }
        }
        Store.p(this).edit().putString("zone_state", String.join("|", now)).apply();
    }

    private JSONArray usage() throws Exception {
        Calendar c = Calendar.getInstance();
        c.set(Calendar.HOUR_OF_DAY, 0);
        c.set(Calendar.MINUTE, 0);
        c.set(Calendar.SECOND, 0);
        Map<String, UsageStats> m = getSystemService(UsageStatsManager.class)
                .queryAndAggregateUsageStats(c.getTimeInMillis(), System.currentTimeMillis());
        List<UsageStats> all = new ArrayList<>(m.values());
        all.sort((x, y) -> Long.compare(y.getTotalTimeInForeground(), x.getTotalTimeInForeground()));
        PackageManager pm = getPackageManager();
        JSONArray out = new JSONArray();
        for (UsageStats s : all) {
            long min = s.getTotalTimeInForeground() / 60000;
            if (min < 1 || out.length() >= 10) break;
            if (pm.getLaunchIntentForPackage(s.getPackageName()) == null) continue;
            String name = s.getPackageName();
            try { name = pm.getApplicationLabel(pm.getApplicationInfo(name, 0)).toString(); }
            catch (PackageManager.NameNotFoundException ignored) { }
            out.put(new JSONObject().put("app", name).put("min", min));
        }
        return out;
    }

    private void execute(String type, String body) {
        if (stopped) return;
        if (type.equals("message")) {
            Ui.notify(this, (int) (System.currentTimeMillis() % 100000) + 10, "Pesan dari orang tua", body, ChildActivity.class);
            android.widget.Toast.makeText(this, "Orang tua: " + body, android.widget.Toast.LENGTH_LONG).show();
        } else if (type.equals("ring")) {
            ring();
        }
    }

    private void ring() {
        try {
            if (ringtone != null) ringtone.stop();
            AudioManager am = getSystemService(AudioManager.class);
            final int before = am.getStreamVolume(AudioManager.STREAM_ALARM);
            am.setStreamVolume(AudioManager.STREAM_ALARM, am.getStreamMaxVolume(AudioManager.STREAM_ALARM), 0);
            ringtone = RingtoneManager.getRingtone(this, RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM));
            ringtone.setAudioAttributes(new AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ALARM).build());
            ringtone.play();
            final Ringtone r = ringtone;
            h.postDelayed(() -> { r.stop(); am.setStreamVolume(AudioManager.STREAM_ALARM, before, 0); }, 30000);
        } catch (Exception ignored) { }
    }

    /** Orang tua menghapus perangkat: lepas semua kontrol. */
    private void unpair() {
        if (stopped) return;
        stopped = true;
        Store.clear(this);
        Store.put(this, "released", "1"); // layar "hapus aplikasi" tampil saat aplikasi dibuka
        Owner.release(this); // lepas Device Owner lebih dulu bila ada
        try {
            if (adminActive()) getSystemService(DevicePolicyManager.class)
                    .removeActiveAdmin(new ComponentName(this, AdminReceiver.class));
        } catch (Exception ignored) { }
        if (overlay != null) overlay.show(false, "");
        Ui.notify(this, 3, "Pemantauan dihentikan", "Ketuk untuk menghapus aplikasi dari HP ini.", MainActivity.class);
        Uninstall.prompt(this); // langsung tampil bila Android mengizinkan; bila tidak, lewat notifikasi di atas
        stopSelf();
    }

    @Override public void onDestroy() {
        stopped = true;
        h.removeCallbacksAndMessages(null);
        if (lm != null) lm.removeUpdates(this);
        if (overlay != null) overlay.show(false, "");
        if (wake != null && wake.isHeld()) wake.release();
        if (ringtone != null) ringtone.stop();
        io.shutdown();
        super.onDestroy();
    }

    @Override public IBinder onBind(Intent i) { return null; }
}

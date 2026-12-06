package id.keluarga.jaga;

import android.Manifest;
import android.app.AlarmManager;
import android.app.PendingIntent;
import android.app.Service;
import android.app.admin.DevicePolicyManager;
import android.app.usage.UsageStats;
import android.app.usage.UsageStatsManager;
import android.content.BroadcastReceiver;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.pm.PackageManager;
import android.location.Location;
import android.location.LocationListener;
import android.location.LocationManager;
import android.media.AudioAttributes;
import android.media.AudioFocusRequest;
import android.media.AudioManager;
import android.media.Ringtone;
import android.media.RingtoneManager;
import android.os.BatteryManager;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.PowerManager;
import android.os.SystemClock;
import android.provider.Settings;
import android.view.KeyEvent;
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
    private Foreground fg;
    private boolean statusBarOff;
    private AudioFocusRequest focus;
    private long lastPause;
    private volatile Location last;
    private volatile boolean stopped;
    private boolean started, fast;
    // ---- Hemat baterai ----
    /** 0 = diam (jaringan saja, hemat), 1 = bergerak (GPS), 2 = live (GPS + jaringan rapat saat orang tua melihat). */
    private int mode = -1;
    private Location anchor;
    private long lastMoveAt = SystemClock.elapsedRealtime();
    private static final long STILL_AFTER_MS = 5 * 60_000L; // tanpa gerak selama ini = dianggap diam
    private static final long STILL_SYNC_MS = 60_000L;      // jarak laporan saat diam (perintah orang tua tetap masuk <= 1 menit)
    /** true selama pemeriksaan kunci dihentikan karena layar mati dan HP tidak terkunci. */
    private volatile boolean guardPaused;
    /**
     * false (hemat): CPU boleh tidur; dibangunkan alarm tiap siklus dan wake lock hanya selama sinkronisasi.
     * true: kembali ke wake lock permanen (boros, tetapi perintah orang tua pasti tepat waktu) bila perintah terasa telat.
     */
    private static final boolean KEEP_AWAKE = false;
    private static final String ACTION_TICK = "id.keluarga.jaga.TICK";
    /** false bila server belum punya fungsi child_sync (schema.sql lama): pakai 3 panggilan terpisah. */
    private volatile boolean combined = true;
    /** Selama orang tua melihat layar anak: lapor tiap ~5 detik, GPS lebih rapat. */
    private long liveUntil;
    private long lastUsage;
    private final AtomicBoolean syncing = new AtomicBoolean();
    private long lastChatPoll;
    private Ringtone ringtone;
    private PowerManager.WakeLock wake;

    @Override public int onStartCommand(Intent i, int flags, int startId) {
        if (Store.get(this, "device").isEmpty()) { stopSelf(); return START_NOT_STICKY; }
        try {
            startForeground(2, Ui.notification(this, "Status", "HP ini dipantau orang tua",
                    "Lokasi dan kontrol orang tua aktif", false, ChildActivity.class));
        } catch (Exception e) { stopSelf(); return START_NOT_STICKY; }
        Owner.harden(this); // no-op bila bukan Device Owner
        if (started && i != null && ACTION_TICK.equals(i.getAction())) { // dibangunkan alarm: jalankan siklus sekarang
            h.removeCallbacks(tick);
            tick.run();
            return START_STICKY;
        }
        if (!started) {
            started = true;
            // agar perintah tetap diterima saat layar mati
            wake = getSystemService(PowerManager.class).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "jaga:child");
            wake.setReferenceCounted(false);
            if (KEEP_AWAKE) wake.acquire();
            lm = getSystemService(LocationManager.class);
            overlay = new LockOverlay(this);
            fg = new Foreground(this);
            inst = this;
            registerReceiver(screenRx, new IntentFilter(Intent.ACTION_SCREEN_ON));
            listen(1);
            h.post(tick);
            h.post(guard);
        }
        return START_STICKY;
    }

    private void reg(String provider, long ms, float meters) {
        try { lm.requestLocationUpdates(provider, ms, meters, this, Looper.getMainLooper()); }
        catch (Exception ignored) { }
    }

    /** Atur pemakaian GPS sesuai mode: 0 diam = jaringan saja, 1 bergerak = GPS, 2 live = GPS + jaringan rapat. */
    private void listen(int m) {
        if (checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) != PackageManager.PERMISSION_GRANTED) return;
        mode = m;
        fast = m == 2;
        lm.removeUpdates(this);
        boolean gpsOn = lm.isProviderEnabled(LocationManager.GPS_PROVIDER);
        boolean netOn = lm.isProviderEnabled(LocationManager.NETWORK_PROVIDER);
        if (m == 2) {
            reg(LocationManager.GPS_PROVIDER, 3000, 0);
            reg(LocationManager.NETWORK_PROVIDER, 3000, 0);
        } else if (m == 1) {
            reg(LocationManager.GPS_PROVIDER, 30000, 15);
            if (!gpsOn) reg(LocationManager.NETWORK_PROVIDER, 30000, 15); // GPS dimatikan: pakai jaringan
        } else {
            reg(LocationManager.NETWORK_PROVIDER, 60000, 0);
            if (!netOn) reg(LocationManager.GPS_PROVIDER, 60000, 0);       // jaringan lokasi mati: pakai GPS
        }
    }

    /** Layar menyala: terapkan status kunci sekarang, dan bila HP sedang diam, segarkan status dari server. */
    private final BroadcastReceiver screenRx = new BroadcastReceiver() {
        @Override public void onReceive(Context c, Intent i) {
            if (stopped) return;
            kickGuard();
            if (mode == 0) { h.removeCallbacks(tick); h.post(tick); }
        }
    };

    @Override public void onLocationChanged(Location l) {
        // abaikan fix yang jauh lebih kasar bila fix sebelumnya masih baru
        if (last != null && l.getAccuracy() > last.getAccuracy() * 3
                && l.getElapsedRealtimeNanos() - last.getElapsedRealtimeNanos() < 60_000_000_000L) return;
        last = l; // dikirim ke Supabase pada sync berikutnya
        // deteksi gerak: pindah lebih dari batas dari titik acuan = bergerak
        float thr = Math.max(50f, l.getAccuracy() * 1.5f);
        if (anchor == null || l.distanceTo(anchor) > thr) {
            anchor = l;
            lastMoveAt = SystemClock.elapsedRealtime();
            if (mode == 0) listen(1); // mulai bergerak: nyalakan GPS lagi
        }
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
        if (mode != 2) listen(2);
        if (!was) { h.removeCallbacks(tick); h.postDelayed(tick, 5000); }
    }

    private final Runnable tick = new Runnable() {
        @Override public void run() {
            if (stopped) return;
            long now = SystemClock.elapsedRealtime();
            if (mode == 2 && now > liveUntil) listen(1);
            if (mode == 1 && now - lastMoveAt > STILL_AFTER_MS) listen(0); // diam > 5 menit: matikan GPS
            sync();
            long next = now < liveUntil ? 5000 : mode == 0 ? STILL_SYNC_MS : 20000;
            h.postDelayed(this, next);
            scheduleAlarm(next + 3000); // cadangan: bila CPU tertidur, alarm yang membangunkan; bila terjaga, tick berikutnya menggantikannya
        }
    };

    /** Menerapkan status kunci tiap 2 detik (tetap berjalan saat offline). */
    private final Runnable guard = new Runnable() {
        @Override public void run() {
            if (stopped) return;
            guardPaused = false;
            boolean bonus = System.currentTimeMillis() < Store.p(ChildService.this).getLong("bonus_until", 0);
            // Kunci otomatis bila tidak bisa terhubung ke server terlalu lama (anak mematikan data/Wi-Fi agar tak bisa dikunci jarak jauh)
            int offMin = Store.p(ChildService.this).getInt("offline_min", 0);
            boolean offlineLock = offMin > 0 && SystemClock.elapsedRealtime() - lastOk > offMin * 60000L;
            LockOverlay.offline = offlineLock;
            boolean codeOpen = SystemClock.elapsedRealtime() < LockOverlay.offlineUnlockUntil; // dibuka dengan kode orang tua (offline)
            LockOverlay.canEnterCode = SystemClock.elapsedRealtime() - lastOk > 60000; // kolom kode hanya tampil saat offline
            boolean lock = (Store.p(ChildService.this).getBoolean("locked", false) || isSleepTime() || offlineLock) && !bonus && !codeOpen;
            boolean was = Store.p(ChildService.this).getBoolean("was_locked", false);
            if (lock != was) {
                Store.p(ChildService.this).edit().putBoolean("was_locked", lock).apply();
                if (lock) lockScreen();
            }
            // Layar kunci hanya boleh terbuka untuk aplikasi telepon (menelepon orang tua / telepon masuk).
            // Dulu 45 detik setelah menekan tombol telepon, atau selama mode audio apa pun selain normal, kunci
            // lepas total sehingga anak bisa membuka aplikasi lain lewat Recents. Kini diperiksa aplikasi yang tampil.
            int mode = getSystemService(AudioManager.class).getMode();
            boolean tel = mode == AudioManager.MODE_IN_CALL || mode == AudioManager.MODE_RINGTONE; // bukan VoIP/aplikasi lain
            boolean exempt = false;
            if (lock && tel) { // hanya saat ada panggilan masuk/berlangsung (mis. orang tua menelepon)
                if (fg.available()) exempt = isDialer(fg.top());
                else exempt = true; // tanpa izin Akses data pemakaian: layar kunci dilepas selama panggilan
            }
            // Aplikasi pilihan orang tua (mis. WhatsApp) tetap bisa dibuka saat terkunci.
            // Aplikasi yang sedang tampil diketahui dari layanan Aksesibilitas (langsung, akurat di Android 15) bila aktif,
            // jika tidak dari Akses data pemakaian.
            boolean allowExempt = false;
            java.util.Set<String> ok = allowedApps();
            GuardService.allowedPkgs = ok;
            if (lock && !exempt && !ok.isEmpty() && (GuardService.connected || fg.available())) {
                if (overlay.grace()) allowExempt = true;
                else if (SystemClock.elapsedRealtime() >= forceLockUntil) {
                    String top = GuardService.connected && !GuardService.activePkg.isEmpty() ? GuardService.activePkg : fg.top();
                    allowExempt = ok.contains(top) || (lastAllowExempt && neutralPkg(getPackageName(), top));
                }
            }
            GuardService.allowMode = allowExempt;
            lastAllowExempt = allowExempt;
            boolean panelExempt = lock && SystemClock.elapsedRealtime() < LockOverlay.panelUntil; // panel internet singkat saat kunci offline
            overlay.show(lock && !exempt && !allowExempt && !panelExempt);
            quiet(lock && !allowExempt);
            GuardService.locked = lock;
            if (lock != statusBarOff) { statusBarOff = lock; Owner.statusBar(ChildService.this, lock); } // Device Owner: tanpa panel notifikasi/Pengaturan Cepat saat dikunci
            // Selama anak berada di aplikasi yang diizinkan, periksa lebih sering agar kunci langsung kembali begitu ia keluar
            // Layar mati dan HP tidak terkunci: tidak ada yang perlu ditegakkan, berhenti sampai layar menyala
            // atau perintah kunci datang (lihat screenRx dan sync). Layar mati tapi terkunci: cukup tiap 10 detik.
            boolean interactive = getSystemService(PowerManager.class).isInteractive();
            if (!interactive && !lock) { guardPaused = true; return; }
            h.postDelayed(this, !interactive ? 10000 : allowExempt ? 500 : 2000);
        }
    };

    /**
     * Saat HP dikunci, hentikan suara yang masih berjalan di latar belakang (YouTube, musik, video):
     * ambil fokus audio, kirim tombol "jeda" ke pemutar aktif, dan bisukan suara media bila masih berbunyi.
     * Saat kunci dibuka, fokus dilepas dan volume media dikembalikan seperti semula.
     */
    private void quiet(boolean on) {
        AudioManager am = getSystemService(AudioManager.class);
        try {
            if (on) {
                if (focus == null) focus = new AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN)
                        .setAudioAttributes(new AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA)
                                .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC).build())
                        .setOnAudioFocusChangeListener(f -> { }).build();
                am.requestAudioFocus(focus); // pemutar lain kehilangan fokus dan umumnya berhenti sendiri
                if (am.isMusicActive()) {
                    long now = SystemClock.elapsedRealtime();
                    if (now - lastPause > 2000) {
                        lastPause = now;
                        am.dispatchMediaKeyEvent(new KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_MEDIA_PAUSE));
                        am.dispatchMediaKeyEvent(new KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_MEDIA_PAUSE));
                    }
                    if (!Store.p(this).contains("vol_before")) // aplikasi mengabaikan jeda: bisukan
                        Store.p(this).edit().putInt("vol_before", am.getStreamVolume(AudioManager.STREAM_MUSIC)).apply();
                    am.setStreamVolume(AudioManager.STREAM_MUSIC, 0, 0);
                }
            } else {
                if (focus != null) { am.abandonAudioFocusRequest(focus); focus = null; }
                int v = Store.p(this).getInt("vol_before", -1);
                if (v >= 0) {
                    am.setStreamVolume(AudioManager.STREAM_MUSIC, v, 0);
                    Store.p(this).edit().remove("vol_before").apply();
                }
            }
        } catch (Exception ignored) { }
    }

    private boolean lastAllowExempt;
    private volatile long lastOk = SystemClock.elapsedRealtime(); // terakhir kali berhasil terhubung ke server
    private Boolean netRestricted;
    private String allowedRaw = "";
    private java.util.Set<String> allowedSet = new java.util.HashSet<>();

    /** Nama paket aplikasi yang boleh dibuka saat terkunci (dari pilihan orang tua). */
    private java.util.Set<String> allowedApps() {
        String raw = Store.get(this, "allowed_apps");
        if (!raw.equals(allowedRaw)) {
            allowedRaw = raw;
            java.util.Set<String> n = new java.util.HashSet<>();
            try { JSONArray a = new JSONArray(raw.isEmpty() ? "[]" : raw); for (int i = 0; i < a.length(); i++) n.add(a.optString(i)); }
            catch (Exception ignored) { }
            allowedSet = n;
        }
        return allowedSet;
    }

    static volatile ChildService inst;
    private volatile long forceLockUntil;

    /** Terapkan status kunci sekarang juga (mis. setelah kode orang tua benar). */
    void kickGuard() { h.removeCallbacks(guard); h.post(guard); }

    /** Dipanggil GuardService saat anak berpindah ke aplikasi yang tidak diizinkan: pasang kunci sekarang juga. */
    void relock() {
        forceLockUntil = SystemClock.elapsedRealtime() + 1500;
        h.removeCallbacks(guard);
        h.post(guard);
    }

    /** Layar sistem yang muncul di tengah pemakaian aplikasi (berbagi, izin, pemilih file, panel notifikasi): tidak mengubah status. */
    static boolean neutralPkg(String own, String pkg) {
        if (pkg == null || pkg.isEmpty()) return true;
        return pkg.equals(own) || pkg.equals("android") || pkg.equals("com.android.systemui")
                || pkg.contains("intentresolver") || pkg.contains("permissioncontroller") || pkg.contains("documentsui");
    }

    /** Kirim daftar aplikasi yang bisa dibuka (berikon peluncur) ke Supabase bila berubah atau tiap 6 jam. */
    private void reportApps(String id) {
        try {
            PackageManager pm = getPackageManager();
            java.util.List<android.content.pm.ResolveInfo> rs = pm.queryIntentActivities(
                    new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER), 0);
            java.util.TreeMap<String, String> m = new java.util.TreeMap<>();
            for (android.content.pm.ResolveInfo r : rs) {
                String pkg = r.activityInfo.packageName;
                if (pkg.equals(getPackageName())) continue;
                m.put(pkg, String.valueOf(r.loadLabel(pm)));
            }
            java.util.List<java.util.Map.Entry<String, String>> es = new java.util.ArrayList<>(m.entrySet());
            es.sort((x, y) -> x.getValue().compareToIgnoreCase(y.getValue()));
            JSONArray arr = new JSONArray();
            for (java.util.Map.Entry<String, String> e : es) arr.put(new JSONObject().put("p", e.getKey()).put("n", e.getValue()));
            String sig = Integer.toHexString(arr.toString().hashCode());
            long sentAt = Store.p(this).getLong("apps_sent_at", 0);
            if (sig.equals(Store.get(this, "apps_sig")) && System.currentTimeMillis() - sentAt < 6 * 3600 * 1000L) return;
            Api.rpc(this, "report_apps", Api.args("p_id", id, "p_apps", arr));
            Store.p(this).edit().putString("apps_sig", sig).putLong("apps_sent_at", System.currentTimeMillis()).apply();
        } catch (Exception ignored) { }
    }

    private boolean isDialer(String pkg) {
        if (pkg == null || pkg.isEmpty()) return false;
        try {
            if (pkg.equals(getSystemService(android.telecom.TelecomManager.class).getDefaultDialerPackage())) return true;
        } catch (Exception ignored) { }
        String p = pkg.toLowerCase(java.util.Locale.ROOT);
        return p.contains("incallui") || p.contains("dialer") || p.equals("com.android.server.telecom")
                || p.equals("com.android.phone") || p.equals("com.android.emergency");
    }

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

    private PendingIntent tickPi() {
        return PendingIntent.getService(this, 77, new Intent(this, ChildService.class).setAction(ACTION_TICK),
                PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
    }

    private void scheduleAlarm(long delayMs) {
        if (KEEP_AWAKE || stopped) return;
        try {
            AlarmManager am = getSystemService(AlarmManager.class);
            long at = SystemClock.elapsedRealtime() + delayMs;
            if (Build.VERSION.SDK_INT < 31 || am.canScheduleExactAlarms())
                am.setExactAndAllowWhileIdle(AlarmManager.ELAPSED_REALTIME_WAKEUP, at, tickPi());
            else am.setAndAllowWhileIdle(AlarmManager.ELAPSED_REALTIME_WAKEUP, at, tickPi());
        } catch (Exception ignored) { }
    }

    private void holdWake() { if (!KEEP_AWAKE && wake != null) wake.acquire(30_000); }

    private void dropWake() { if (!KEEP_AWAKE && wake != null && wake.isHeld()) wake.release(); }

    private JSONObject reportArgs(String id, Location l, Integer age, int level, boolean charging, JSONArray usage) {
        return Api.args("p_id", id,
                "p_lat", l == null ? null : l.getLatitude(), "p_lon", l == null ? null : l.getLongitude(),
                "p_acc", l == null ? null : (double) l.getAccuracy(), "p_loc_age", age,
                "p_battery", level, "p_charging", charging, "p_admin", adminActive(),
                "p_overlay", Settings.canDrawOverlays(this), "p_usage", usage);
    }

    private void sync() {
        if (stopped || !syncing.compareAndSet(false, true)) return; // jangan menumpuk bila jaringan lambat
        final boolean withUsage = lastUsage == 0 || SystemClock.elapsedRealtime() - lastUsage > 300000;
        holdWake(); // CPU tetap terjaga selama sinkronisasi saja
        io.execute(() -> {
            try {
                String id = Store.get(this, "device");
                if (id.isEmpty()) return;
                // data lokal yang dilaporkan
                Intent bat = registerReceiver(null, new IntentFilter(Intent.ACTION_BATTERY_CHANGED));
                int level = bat == null ? 0 : bat.getIntExtra(BatteryManager.EXTRA_LEVEL, 0) * 100
                        / Math.max(1, bat.getIntExtra(BatteryManager.EXTRA_SCALE, 100));
                boolean charging = bat != null && bat.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0) != 0;
                Location l = last;
                Integer age = l == null ? null
                        : (int) ((SystemClock.elapsedRealtimeNanos() - l.getElapsedRealtimeNanos()) / 1_000_000_000L);
                JSONArray usageArr = withUsage ? usage() : null;

                // satu panggilan: status perangkat + laporan + perintah (fungsi child_sync); cadangan: 3 panggilan terpisah
                JSONObject d = null;
                JSONArray cmds = null;
                if (combined) {
                    try {
                        JSONObject r = (JSONObject) Api.rpc(this, "child_sync", reportArgs(id, l, age, level, charging, usageArr));
                        if (r.isNull("device")) { h.post(this::unpair); return; }
                        d = r.getJSONObject("device");
                        cmds = r.optJSONArray("commands");
                    } catch (Api.HttpError e) {
                        if (e.code == 404 || String.valueOf(e.getMessage()).contains("child_sync")) combined = false; // schema.sql lama
                        else throw e;
                    }
                }
                if (d == null) {
                    Object o = Api.rpc(this, "get_device", Api.args("p_id", id));
                    if (o == JSONObject.NULL) { h.post(this::unpair); return; }
                    d = (JSONObject) o;
                    Api.rpc(this, "report_state", reportArgs(id, l, age, level, charging, usageArr));
                }
                lastOk = SystemClock.elapsedRealtime();
                LockOverlay.offlineUnlockUntil = 0; // sudah online: status dari orang tua yang berlaku lagi
                boolean netOn = d.optInt("offline_lock_min", 0) > 0;
                if (netRestricted == null || netRestricted != netOn) { netRestricted = netOn; Owner.netRestrict(this, netOn); }
                if (d.optBoolean("watching")) h.post(this::watch);
                boolean lockChanged = d.optBoolean("locked") != Store.p(this).getBoolean("locked", false);
                Store.p(this).edit()
                        .putInt("offline_min", d.optInt("offline_lock_min", 0))
                        .putString("usecret", d.optString("unlock_secret"))
                        .putBoolean("locked", d.optBoolean("locked"))
                        .putString("sleep_start", d.optString("sleep_start"))
                        .putString("sleep_end", d.optString("sleep_end"))
                        .putString("phone", d.optString("parent_phone"))
                        .putString("allowed_apps", d.optJSONArray("allowed_apps") == null ? "[]" : d.optJSONArray("allowed_apps").toString())
                        .putLong("bonus_until", d.optInt("bonus_left") > 0
                                ? System.currentTimeMillis() + d.optInt("bonus_left") * 1000L : 0)
                        .apply();
                if (lockChanged && guardPaused) kickGuard(); // perintah kunci/buka datang saat pemeriksaan dihentikan
                if (withUsage) { lastUsage = SystemClock.elapsedRealtime(); reportApps(id); }

                checkZones(id, d.optJSONArray("zones"), l);
                boolean gps = lm.isProviderEnabled(LocationManager.GPS_PROVIDER)
                        || lm.isProviderEnabled(LocationManager.NETWORK_PROVIDER);
                boolean gpsWas = Store.p(this).getBoolean("gps_off_sent", false);
                if (!gps && !gpsWas) {
                    alert(id, "gps_off", "瞳 Lokasi (GPS) dimatikan di HP anak");
                    Store.p(this).edit().putBoolean("gps_off_sent", true).apply();
                } else if (gps && gpsWas) {
                    alert(id, "gps_on", "桃 Lokasi (GPS) di HP anak aktif kembali");
                    Store.p(this).edit().putBoolean("gps_off_sent", false).apply();
                }
                if (level <= 15 && !charging) {
                    if (!Store.p(this).getBoolean("low_sent", false)) {
                        alert(id, "low_battery", "萩 Baterai HP anak tinggal " + level + "%");
                        Store.p(this).edit().putBoolean("low_sent", true).apply();
                    }
                } else if (level > 25) Store.p(this).edit().putBoolean("low_sent", false).apply();

                if (cmds == null) cmds = (JSONArray) Api.rpc(this, "fetch_commands", Api.args("p_id", id));
                for (int i = 0; i < cmds.length(); i++) {
                    JSONObject c = cmds.getJSONObject(i);
                    h.post(() -> execute(c.optString("type"), c.optString("body")));
                }
                long nowMs = System.currentTimeMillis();
                if (nowMs - lastChatPoll > 60000) { // ruang keluarga: periksa pesan baru tiap ±60 detik
                    lastChatPoll = nowMs;
                    try { FamilyChat.pollAndNotify(this); } catch (Exception ignored) { }
                }
            } catch (Exception ignored) { // offline: dicoba lagi pada tick berikutnya
            } finally { syncing.set(false); dropWake(); }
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
                        inside ? "桃 Anak tiba di " + name : "垳 Anak berangkat dari " + name);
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

    void stopRing() { try { if (ringtone != null) ringtone.stop(); } catch (Exception ignored) { } }

    private void execute(String type, String body) {
        if (stopped) return;
        // Anak tidak mencentang izin ini di menu izin: aksi benar-benar tidak dijalankan, orang tua diberi tahu
        if (!ChildActions.allowed(this, type)) { ChildActions.denied(this, type, body); return; }
        if (type.equals("message")) {
            Chat.add(this, "child", false, body);
            Ui.notify(this, (int) (System.currentTimeMillis() % 100000) + 10, "Pesan dari orang tua", body, ChildActivity.class);
            android.widget.Toast.makeText(this, "Orang tua: " + body, android.widget.Toast.LENGTH_LONG).show();
        } else if (type.equals("ring")) {
            ring();
        } else if (type.equals("photo") || type.equals("audio")) {
            startCapture(type, "front".equals(body));
        } else if (type.equals("screenshot")) {
            io.execute(() -> Capture.run(getApplicationContext(), "screenshot", false));
        }
    }

    /** Kamera/mikrofon hanya boleh dipakai saat aplikasi tampil di depan (Android 11+): buka CaptureActivity. */
    private void startCapture(String kind, boolean front) {
        final long t0 = System.currentTimeMillis();
        try {
            startActivity(new Intent(this, CaptureActivity.class).putExtra("kind", kind).putExtra("front", front)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_NO_ANIMATION
                            | Intent.FLAG_ACTIVITY_EXCLUDE_FROM_RECENTS));
        } catch (Exception ignored) { }
        // Bila layar tidak terbuka dalam 4 detik (diblokir sistem), coba langsung; kegagalan dilaporkan ke orang tua
        h.postDelayed(() -> {
            if (CaptureActivity.openedAt >= t0) return;
            io.execute(() -> Capture.run(getApplicationContext(), kind, front));
        }, 4000);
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
        if (overlay != null) overlay.show(false);
        Ui.notify(this, 3, "Pemantauan dihentikan", "Ketuk untuk menghapus aplikasi dari HP ini.", MainActivity.class);
        Uninstall.prompt(this); // langsung tampil bila Android mengizinkan; bila tidak, lewat notifikasi di atas
        stopSelf();
    }

    @Override public void onDestroy() {
        stopped = true;
        if (inst == this) inst = null;
        h.removeCallbacksAndMessages(null);
        if (lm != null) lm.removeUpdates(this);
        try { unregisterReceiver(screenRx); } catch (Exception ignored) { }
        try { getSystemService(AlarmManager.class).cancel(tickPi()); } catch (Exception ignored) { }
        if (overlay != null) overlay.show(false);
        if (wake != null && wake.isHeld()) wake.release();
        if (ringtone != null) ringtone.stop();
        io.shutdown();
        super.onDestroy();
    }

    @Override public IBinder onBind(Intent i) { return null; }
}

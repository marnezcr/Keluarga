package id.keluarga.jaga;

import android.accessibilityservice.AccessibilityService;
import android.os.SystemClock;
import android.view.accessibility.AccessibilityEvent;
import android.view.accessibility.AccessibilityNodeInfo;

/**
 * Penjaga Pengaturan (tanpa Device Owner): kembalikan ke layar utama bila anak membuka Pengaturan / pemasang
 * aplikasi (jalan pintas untuk mencopot aplikasi atau mematikan izin).
 *  - saat HP dikunci: semua layar Pengaturan dan pemasang aplikasi ditolak
 *  - saat tidak dikunci: ditolak hanya bila layar itu menampilkan nama aplikasi ini (info aplikasi, Admin perangkat, dll.)
 * Hanya memeriksa ada-tidaknya nama aplikasi di layar Pengaturan; tidak menyimpan atau mengirim isi layar.
 * Tidak aktif bila HP belum dipasangkan atau sudah dilepas orang tua (agar layar "Hapus aplikasi" tetap bisa dipakai).
 */
public class GuardService extends AccessibilityService {
    static volatile boolean locked;
    static volatile boolean connected, allowMode;
    static volatile String activePkg = "";
    static volatile java.util.Set<String> allowedPkgs = new java.util.HashSet<>();
    static volatile long graceUntil;
    static volatile GuardService inst;
    private long lastBounce;
    private String label = "NESTLY";

    @Override public boolean onUnbind(android.content.Intent i) { connected = false; if (inst == this) inst = null; return super.onUnbind(i); }

    @Override protected void onServiceConnected() {
        connected = true;
        inst = this;
        try { label = String.valueOf(getApplicationInfo().loadLabel(getPackageManager())); } catch (Exception ignored) { }
    }

    @Override public void onAccessibilityEvent(AccessibilityEvent e) {
        if (e == null || e.getPackageName() == null) return;
        if (Store.get(this, "device").isEmpty()) return;
        // Aplikasi yang sedang tampil: dasar untuk "aplikasi yang diizinkan" saat HP terkunci
        if (e.getEventType() == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) {
            String act = null;
            try {
                AccessibilityNodeInfo r = getRootInActiveWindow();
                if (r != null && r.getPackageName() != null) act = r.getPackageName().toString();
            } catch (Exception ignored) { }
            if (act != null) {
                activePkg = act;
                long nowMs = SystemClock.elapsedRealtime();
                // panel internet (kunci offline): bila anak keluar dari panel ke layar lain, kunci kembali seketika
                if (locked && nowMs < LockOverlay.panelUntil && nowMs >= LockOverlay.panelStart + 3000
                        && !act.contains("settings") && !ChildService.neutralPkg(getPackageName(), act)) {
                    LockOverlay.panelUntil = 0;
                    ChildService svc0 = ChildService.inst;
                    if (svc0 != null) svc0.relock();
                }
                if (locked && allowMode && SystemClock.elapsedRealtime() >= graceUntil
                        && !allowedPkgs.contains(act) && !ChildService.neutralPkg(getPackageName(), act)) {
                    ChildService svc = ChildService.inst;
                    if (svc != null) svc.relock(); // keluar dari aplikasi yang diizinkan: kunci kembali seketika
                }
            }
        }
        String pkg = e.getPackageName().toString();
        if (!(pkg.contains("settings") || pkg.contains("packageinstaller") || pkg.contains("permissioncontroller"))) return;
        // saat kunci offline: hanya panel internet kecil yang boleh dibuka dari Pengaturan, bukan layar Pengaturan penuh
        String cls = e.getClassName() == null ? "" : e.getClassName().toString().toLowerCase();
        if (locked && SystemClock.elapsedRealtime() < LockOverlay.panelUntil && cls.contains("panel")) return;
        boolean bounce = locked;
        if (!bounce) {
            try {
                AccessibilityNodeInfo root = getRootInActiveWindow();
                bounce = root != null && !root.findAccessibilityNodeInfosByText(label).isEmpty();
            } catch (Exception ignored) { }
        }
        long now = SystemClock.elapsedRealtime();
        if (bounce && now - lastBounce > 400) {
            lastBounce = now;
            performGlobalAction(GLOBAL_ACTION_HOME);
        }
    }

    /**
     * Tangkapan layar (Android 11+) atas permintaan orang tua, lewat layanan Aksesibilitas (tanpa dialog rekam layar).
     * Memblokir sampai selesai (maks. 8 detik): panggil dari thread latar.
     * @param err diisi alasan gagal bila hasilnya null
     * @return JPEG (sisi terpanjang maks. 1280 px) atau null
     */
    byte[] takeJpeg(String[] err) {
        if (android.os.Build.VERSION.SDK_INT < 30) { err[0] = "butuh Android 11 atau lebih baru di HP anak"; return null; }
        final java.util.concurrent.CountDownLatch done = new java.util.concurrent.CountDownLatch(1);
        final byte[][] out = new byte[1][];
        final java.util.concurrent.ExecutorService ex = java.util.concurrent.Executors.newSingleThreadExecutor();
        try {
            takeScreenshot(android.view.Display.DEFAULT_DISPLAY, ex, new AccessibilityService.TakeScreenshotCallback() {
                @Override public void onSuccess(AccessibilityService.ScreenshotResult r) {
                    android.hardware.HardwareBuffer hb = null;
                    try {
                        hb = r.getHardwareBuffer();
                        android.graphics.Bitmap hw = android.graphics.Bitmap.wrapHardwareBuffer(hb, r.getColorSpace());
                        if (hw == null) { err[0] = "gambar layar kosong"; return; }
                        android.graphics.Bitmap bmp = hw.copy(android.graphics.Bitmap.Config.ARGB_8888, false);
                        hw.recycle();
                        int mx = Math.max(bmp.getWidth(), bmp.getHeight());
                        if (mx > 1280) {
                            float k = 1280f / mx;
                            bmp = android.graphics.Bitmap.createScaledBitmap(bmp, Math.round(bmp.getWidth() * k), Math.round(bmp.getHeight() * k), true);
                        }
                        java.io.ByteArrayOutputStream bo = new java.io.ByteArrayOutputStream();
                        bmp.compress(android.graphics.Bitmap.CompressFormat.JPEG, 70, bo);
                        out[0] = bo.toByteArray();
                    } catch (Throwable t) {
                        err[0] = "olah gambar: " + t.getClass().getSimpleName() + " " + t.getMessage();
                    } finally {
                        try { if (hb != null) hb.close(); } catch (Throwable ignored) { }
                        done.countDown();
                    }
                }
                @Override public void onFailure(int code) {
                    switch (code) {
                        case 2: err[0] = "izin tangkap layar belum aktif: matikan lalu nyalakan lagi Penjaga (Aksesibilitas, langkah 8) di HP anak"; break;
                        case 3: err[0] = "terlalu sering, coba lagi sebentar"; break;
                        case 5: case 6: err[0] = "layar ini tidak bisa ditangkap (aplikasi terlindungi)"; break;
                        default: err[0] = "sistem menolak tangkapan layar (kode " + code + ")";
                    }
                    done.countDown();
                }
            });
            if (!done.await(8, java.util.concurrent.TimeUnit.SECONDS)) { err[0] = "waktu habis"; return null; }
            return out[0];
        } catch (Throwable t) {
            err[0] = t.getClass().getSimpleName() + ": " + t.getMessage();
            return null;
        } finally { ex.shutdown(); }
    }

    @Override public void onInterrupt() { }
}

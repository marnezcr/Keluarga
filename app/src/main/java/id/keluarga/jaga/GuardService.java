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
    private long lastBounce;
    private String label = "Jaga Keluarga";

    @Override public boolean onUnbind(android.content.Intent i) { connected = false; return super.onUnbind(i); }

    @Override protected void onServiceConnected() {
        connected = true;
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

    @Override public void onInterrupt() { }
}

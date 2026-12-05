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
    private long lastBounce;
    private String label = "Jaga Keluarga";

    @Override protected void onServiceConnected() {
        try { label = String.valueOf(getApplicationInfo().loadLabel(getPackageManager())); } catch (Exception ignored) { }
    }

    @Override public void onAccessibilityEvent(AccessibilityEvent e) {
        if (e == null || e.getPackageName() == null) return;
        if (Store.get(this, "device").isEmpty()) return;
        String pkg = e.getPackageName().toString();
        if (!(pkg.contains("settings") || pkg.contains("packageinstaller") || pkg.contains("permissioncontroller"))) return;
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

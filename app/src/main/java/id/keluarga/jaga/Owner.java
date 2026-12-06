package id.keluarga.jaga;

import android.app.admin.DevicePolicyManager;
import android.content.ComponentName;
import android.content.Context;
import android.os.Build;
import android.os.UserManager;
import java.util.Collections;

/** Perlindungan tambahan bila aplikasi dipasang sebagai Device Owner (lewat QR saat setup HP). */
final class Owner {
    private static final String[] BLOCKED = {UserManager.DISALLOW_SAFE_BOOT, UserManager.DISALLOW_FACTORY_RESET};

    static boolean isOwner(Context c) {
        return c.getSystemService(DevicePolicyManager.class).isDeviceOwnerApp(c.getPackageName());
    }

    /** Aman dipanggil berulang; tidak melakukan apa pun bila bukan Device Owner. */
    static void harden(Context c) {
        DevicePolicyManager d = c.getSystemService(DevicePolicyManager.class);
        String pkg = c.getPackageName();
        if (!d.isDeviceOwnerApp(pkg)) return;
        ComponentName a = new ComponentName(c, AdminReceiver.class);
        try { d.setUninstallBlocked(a, pkg, true); } catch (Exception ignored) { }
        if (Build.VERSION.SDK_INT >= 30) {
            // memblokir "Paksa berhenti" dan "Hapus data" untuk aplikasi ini
            try { d.setUserControlDisabledPackages(a, Collections.singletonList(pkg)); } catch (Exception ignored) { }
        }
        for (String r : BLOCKED) {
            try { d.addUserRestriction(a, r); } catch (Exception ignored) { }
        }
    }

    /**
     * Bila kunci otomatis offline aktif: cegah anak mematikan data seluler dan mode pesawat dari Pengaturan/Pengaturan Cepat.
     * Hanya berlaku bila Device Owner. Wi-Fi tetap bisa diatur (HP kembali online lewat Wi-Fi/data bila perlu).
     */
    static void netRestrict(Context c, boolean on) {
        DevicePolicyManager d = c.getSystemService(DevicePolicyManager.class);
        if (!d.isDeviceOwnerApp(c.getPackageName())) return;
        ComponentName a = new ComponentName(c, AdminReceiver.class);
        for (String r : netRestrictions()) {
            try { if (on) d.addUserRestriction(a, r); else d.clearUserRestriction(a, r); } catch (Exception ignored) { }
        }
    }

    private static java.util.List<String> netRestrictions() {
        java.util.List<String> l = new java.util.ArrayList<>();
        l.add(UserManager.DISALLOW_CONFIG_MOBILE_NETWORKS);
        if (Build.VERSION.SDK_INT >= 28) l.add(UserManager.DISALLOW_AIRPLANE_MODE);
        return l;
    }

    /** Matikan/hidupkan status bar (panel notifikasi dan Pengaturan Cepat). Hanya berlaku bila Device Owner. */
    static void statusBar(Context c, boolean disabled) {
        DevicePolicyManager d = c.getSystemService(DevicePolicyManager.class);
        if (!d.isDeviceOwnerApp(c.getPackageName())) return;
        try { d.setStatusBarDisabled(new ComponentName(c, AdminReceiver.class), disabled); } catch (Exception ignored) { }
    }

    /** Lepas semua perlindungan dan status Device Owner (dipanggil saat orang tua menghapus perangkat). */
    @SuppressWarnings("deprecation")
    static void release(Context c) {
        DevicePolicyManager d = c.getSystemService(DevicePolicyManager.class);
        String pkg = c.getPackageName();
        if (!d.isDeviceOwnerApp(pkg)) return;
        ComponentName a = new ComponentName(c, AdminReceiver.class);
        try { d.setStatusBarDisabled(a, false); } catch (Exception ignored) { }
        try { d.setUninstallBlocked(a, pkg, false); } catch (Exception ignored) { }
        if (Build.VERSION.SDK_INT >= 30) {
            try { d.setUserControlDisabledPackages(a, Collections.emptyList()); } catch (Exception ignored) { }
        }
        for (String r : BLOCKED) {
            try { d.clearUserRestriction(a, r); } catch (Exception ignored) { }
        }
        for (String r : netRestrictions()) {
            try { d.clearUserRestriction(a, r); } catch (Exception ignored) { }
        }
        try { d.clearDeviceOwnerApp(pkg); } catch (Exception ignored) { }
    }
}

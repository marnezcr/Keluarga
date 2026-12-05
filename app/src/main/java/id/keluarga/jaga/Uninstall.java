package id.keluarga.jaga;

import android.content.Context;
import android.content.Intent;
import android.net.Uri;

/** Membuka layar konfirmasi "Hapus aplikasi" bawaan Android untuk aplikasi ini. */
final class Uninstall {
    static void prompt(Context c) {
        try {
            c.startActivity(new Intent(Intent.ACTION_DELETE, Uri.parse("package:" + c.getPackageName()))
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        } catch (Exception ignored) { } // diblokir Android di latar belakang: pengguna tetap bisa lewat notifikasi / layar aplikasi
    }
}

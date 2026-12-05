package id.keluarga.jaga;

import android.app.Activity;
import android.os.Bundle;
import android.view.WindowManager;

/**
 * Layar tembus tanpa tampilan yang menjadi "tuan rumah" pengambilan foto/rekaman suara.
 * Android 11+ tidak mengizinkan kamera/mikrofon dari layanan latar belakang, jadi pekerjaannya dilakukan
 * saat aplikasi tampil di depan. Layar ini langsung tertutup begitu selesai. Notifikasi dan ikon privasi
 * Android tetap tampil di HP anak selama proses (lihat Capture).
 */
public class CaptureActivity extends Activity {
    static volatile long openedAt;

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        openedAt = System.currentTimeMillis();
        setShowWhenLocked(true);
        setTurnScreenOn(true);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        final String kind = getIntent().getStringExtra("kind");
        final boolean front = getIntent().getBooleanExtra("front", false);
        final android.content.Context app = getApplicationContext();
        new Thread(() -> {
            try { Capture.run(app, kind, front); }
            finally { runOnUiThread(this::finish); }
        }, "jaga-capture").start();
    }

    @Override public void onBackPressed() { /* abaikan sampai selesai */ }
}

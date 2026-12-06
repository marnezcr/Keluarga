package id.keluarga.jaga;

import android.Manifest;
import android.content.Context;
import android.content.pm.PackageManager;
import android.graphics.ImageFormat;
import android.graphics.SurfaceTexture;
import android.hardware.camera2.*;
import android.hardware.camera2.params.StreamConfigurationMap;
import android.media.Image;
import android.media.ImageReader;
import android.media.MediaRecorder;
import android.os.Handler;
import android.os.HandlerThread;
import android.util.Size;
import android.view.Surface;
import java.io.File;
import java.io.FileInputStream;
import java.util.Arrays;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

/**
 * Ambil satu foto atau rekam suara singkat lalu unggah ke Supabase, atas permintaan orang tua.
 * SENGAJA TIDAK DIAM-DIAM: kamera/mikrofon memicu ikon privasi bawaan Android (titik hijau/oranye di
 * status bar sejak Android 12, tak bisa disembunyikan aplikasi mana pun) dan notifikasi aplikasi ini
 * sendiri muncul selama proses berlangsung, di semua versi Android.
 *
 * v1.12: dijalankan dari CaptureActivity (tembus, tampil di depan) karena Android 11+ melarang kamera/mikrofon
 * dipakai dari layanan latar belakang. Setiap kegagalan sekarang dilaporkan ke orang tua sebagai peringatan,
 * tidak lagi ditelan diam-diam.
 */
final class Capture {
    private Capture() { }

    /** Titik masuk: kerjakan lalu laporkan hasilnya. Panggil dari thread latar (memblokir sampai 15 detik). */
    static void run(Context c, String kind, boolean front) {
        String dev = Store.get(c, "device");
        if (dev.isEmpty()) return;
        if (!ChildActions.allowed(c, kind)) { ChildActions.denied(c, kind, front ? "front" : "back"); return; }
        String err;
        try { err = "photo".equals(kind) ? photo(c, dev, front) : "screenshot".equals(kind) ? screenshot(c, dev) : audio(c, dev); }
        catch (Throwable t) { err = t.getClass().getSimpleName() + ": " + t.getMessage(); }
        if (err != null) {
            try { Api.rpc(c, "add_alert", Api.args("p_id", dev, "p_kind", "media_gagal",
                    "p_body", ("photo".equals(kind) ? "📷 Foto gagal: " : "screenshot".equals(kind) ? "📸 Tangkap layar gagal: " : "🎤 Rekaman gagal: ") + err)); }
            catch (Exception ignored) { }
        }
    }

    private static boolean has(Context c, String p) { return c.checkSelfPermission(p) == PackageManager.PERMISSION_GRANTED; }

    /** @return null bila berhasil, selain itu alasan gagal */
    static String photo(Context c, String deviceId, boolean front) {
        if (!has(c, Manifest.permission.CAMERA)) return "izin Kamera belum diberikan di HP anak (langkah 7)";
        Ui.notify(c, 7, "📷 Kamera dipakai orang tua", "Mengambil satu foto untuk menemukan HP ini.", ChildActivity.class);
        HandlerThread th = new HandlerThread("jaga-cam"); th.start();
        Handler h = new Handler(th.getLooper());
        CameraDevice[] camRef = new CameraDevice[1];
        ImageReader reader = null;
        SurfaceTexture tex = null;
        Surface preview = null;
        try {
            CameraManager cm = (CameraManager) c.getSystemService(Context.CAMERA_SERVICE);
            String id = null;
            for (String cid : cm.getCameraIdList()) {
                Integer facing = cm.getCameraCharacteristics(cid).get(CameraCharacteristics.LENS_FACING);
                if (facing != null && facing == (front ? CameraCharacteristics.LENS_FACING_FRONT : CameraCharacteristics.LENS_FACING_BACK)) { id = cid; break; }
            }
            if (id == null) {
                if (cm.getCameraIdList().length == 0) return "HP anak tidak punya kamera";
                id = cm.getCameraIdList()[0];
            }
            CameraCharacteristics ch = cm.getCameraCharacteristics(id);
            StreamConfigurationMap map = ch.get(CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP);
            Size[] sizes = map.getOutputSizes(ImageFormat.JPEG);
            Size size = sizes[0];
            for (Size s : sizes) if ((long) s.getWidth() * s.getHeight() <= 1600 * 1200
                    && (long) s.getWidth() * s.getHeight() > (long) size.getWidth() * size.getHeight()) size = s;
            Integer so = ch.get(CameraCharacteristics.SENSOR_ORIENTATION);
            final int orientation = so == null ? 90 : so;

            reader = ImageReader.newInstance(size.getWidth(), size.getHeight(), ImageFormat.JPEG, 2);
            tex = new SurfaceTexture(10);
            tex.setDefaultBufferSize(640, 480);
            preview = new Surface(tex);

            CountDownLatch got = new CountDownLatch(1);
            byte[][] jpeg = new byte[1][];
            String[] fail = new String[1];
            reader.setOnImageAvailableListener(r -> {
                try (Image img = r.acquireLatestImage()) {
                    if (img != null && jpeg[0] == null) {
                        java.nio.ByteBuffer buf = img.getPlanes()[0].getBuffer();
                        byte[] b = new byte[buf.remaining()]; buf.get(b); jpeg[0] = b;
                        got.countDown();
                    }
                } catch (Exception e) { fail[0] = "baca gambar: " + e.getMessage(); got.countDown(); }
            }, h);

            final Surface prev = preview;
            final ImageReader rd = reader;
            final CountDownLatch opened = new CountDownLatch(1);
            cm.openCamera(id, new CameraDevice.StateCallback() {
                @Override public void onOpened(CameraDevice dev) {
                    camRef[0] = dev;
                    try {
                        dev.createCaptureSession(Arrays.asList(prev, rd.getSurface()), new CameraCaptureSession.StateCallback() {
                            @Override public void onConfigured(CameraCaptureSession s) {
                                try {
                                    // pratinjau ~1,2 detik agar fokus & eksposur menyesuaikan (tanpa ini foto sering gelap/hitam)
                                    CaptureRequest.Builder pr = dev.createCaptureRequest(CameraDevice.TEMPLATE_PREVIEW);
                                    pr.addTarget(prev);
                                    pr.set(CaptureRequest.CONTROL_MODE, CaptureRequest.CONTROL_MODE_AUTO);
                                    s.setRepeatingRequest(pr.build(), null, h);
                                    h.postDelayed(() -> {
                                        try {
                                            CaptureRequest.Builder st = dev.createCaptureRequest(CameraDevice.TEMPLATE_STILL_CAPTURE);
                                            st.addTarget(rd.getSurface());
                                            st.set(CaptureRequest.CONTROL_AF_MODE, CaptureRequest.CONTROL_AF_MODE_CONTINUOUS_PICTURE);
                                            st.set(CaptureRequest.CONTROL_AE_MODE, CaptureRequest.CONTROL_AE_MODE_ON);
                                            st.set(CaptureRequest.JPEG_ORIENTATION, orientation);
                                            s.capture(st.build(), null, h);
                                        } catch (Exception e) { fail[0] = "ambil gambar: " + e.getMessage(); got.countDown(); }
                                    }, 1200);
                                } catch (Exception e) { fail[0] = "pratinjau: " + e.getMessage(); got.countDown(); }
                            }
                            @Override public void onConfigureFailed(CameraCaptureSession s) { fail[0] = "sesi kamera gagal"; got.countDown(); }
                        }, h);
                    } catch (Exception e) { fail[0] = "sesi: " + e.getMessage(); got.countDown(); }
                    opened.countDown();
                }
                @Override public void onDisconnected(CameraDevice dev) { dev.close(); fail[0] = "kamera terputus (dipakai aplikasi lain?)"; got.countDown(); opened.countDown(); }
                @Override public void onError(CameraDevice dev, int error) { dev.close(); fail[0] = "kamera error " + error; got.countDown(); opened.countDown(); }
            }, h);

            if (!got.await(12, TimeUnit.SECONDS)) return "waktu habis (kamera tidak merespons)";
            if (jpeg[0] == null) return fail[0] != null ? fail[0] : "tidak ada gambar";
            upload(c, deviceId, "photo", jpeg[0], "jpg", "image/jpeg");
            return null;
        } catch (SecurityException e) {
            return "kamera ditolak sistem (aplikasi harus tampil di depan)";
        } catch (Exception e) {
            return e.getClass().getSimpleName() + ": " + e.getMessage();
        } finally {
            try { if (camRef[0] != null) camRef[0].close(); } catch (Exception ignored) { }
            try { if (reader != null) reader.close(); } catch (Exception ignored) { }
            try { if (preview != null) preview.release(); } catch (Exception ignored) { }
            try { if (tex != null) tex.release(); } catch (Exception ignored) { }
            th.quitSafely();
            Ui.cancelNotify(c, 7);
        }
    }

    /**
     * Tangkapan layar atas permintaan orang tua (Penjaga/Aksesibilitas). Tidak diam-diam: setelah layar ditangkap,
     * HP anak menampilkan notifikasi bahwa orang tua baru saja melihat layarnya (notifikasi baru muncul SESUDAH
     * pengambilan agar tidak ikut tertangkap). @return null bila berhasil, selain itu alasan gagal
     */
    static String screenshot(Context c, String deviceId) {
        GuardService g = GuardService.inst;
        if (g == null) return "Penjaga (Aksesibilitas, langkah 8) belum aktif di HP anak";
        try {
            String[] err = new String[1];
            byte[] jpg = g.takeJpeg(err);
            if (jpg == null) return err[0] != null ? err[0] : "tidak ada gambar";
            upload(c, deviceId, "screenshot", jpg, "jpg", "image/jpeg");
            Ui.notify(c, 9, "📸 Layar dilihat orang tua", "Orang tua baru saja mengambil tangkapan layar HP ini.", ChildActivity.class);
            return null;
        } catch (Exception e) {
            return e.getClass().getSimpleName() + ": " + e.getMessage();
        }
    }

    /** @return null bila berhasil, selain itu alasan gagal */
    static String audio(Context c, String deviceId) {
        if (!has(c, Manifest.permission.RECORD_AUDIO)) return "izin Mikrofon belum diberikan di HP anak (langkah 7)";
        Ui.notify(c, 8, "🎤 Mikrofon dipakai orang tua", "Merekam 15 detik untuk menemukan HP ini.", ChildActivity.class);
        File f = new File(c.getCacheDir(), "jaga_rec.m4a");
        MediaRecorder r = Build_VERSION_S() ? new MediaRecorder(c) : newRecorderLegacy();
        String err = null;
        try {
            r.setAudioSource(MediaRecorder.AudioSource.MIC);
            r.setOutputFormat(MediaRecorder.OutputFormat.MPEG_4);
            r.setAudioEncoder(MediaRecorder.AudioEncoder.AAC);
            r.setAudioEncodingBitRate(64000);
            r.setAudioSamplingRate(44100);
            r.setOutputFile(f.getAbsolutePath());
            r.prepare();
            r.start();
            Thread.sleep(15000);
            r.stop();
        } catch (Exception e) {
            err = "merekam: " + e.getClass().getSimpleName() + " " + e.getMessage();
        } finally {
            try { r.release(); } catch (Exception ignored) { }
            Ui.cancelNotify(c, 8);
        }
        if (err != null) { f.delete(); return err; }
        try (FileInputStream in = new FileInputStream(f)) {
            byte[] data = in.readAllBytes();
            if (data.length == 0) return "rekaman kosong";
            upload(c, deviceId, "audio", data, "m4a", "audio/mp4");
            return null;
        } catch (Exception e) {
            return "unggah: " + e.getMessage();
        } finally { f.delete(); }
    }

    private static boolean Build_VERSION_S() { return android.os.Build.VERSION.SDK_INT >= 31; }
    @SuppressWarnings("deprecation")
    private static MediaRecorder newRecorderLegacy() { return new MediaRecorder(); }

    private static void upload(Context c, String deviceId, String kind, byte[] data, String ext, String contentType) throws Exception {
        String path = deviceId + "/" + kind + "_" + System.currentTimeMillis() + "." + ext;
        Api.uploadMedia(c, path, data, contentType);
        Api.rpc(c, "report_media", Api.args("p_id", deviceId, "p_kind", kind, "p_path", path));
        Api.cleanupMedia(c, deviceId, Api.MEDIA_KEEP_DAYS, Api.MEDIA_KEEP_MAX); // buang media lama yang tidak pernah disimpan
    }
}

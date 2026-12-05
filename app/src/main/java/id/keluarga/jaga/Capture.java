package id.keluarga.jaga;

import android.content.Context;
import android.graphics.ImageFormat;
import android.hardware.camera2.*;
import android.hardware.camera2.params.StreamConfigurationMap;
import android.media.Image;
import android.media.ImageReader;
import android.media.MediaRecorder;
import android.os.Handler;
import android.os.HandlerThread;
import android.util.Size;
import java.io.File;
import java.io.FileInputStream;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

/**
 * Ambil satu foto atau rekam suara singkat lalu unggah ke Supabase, atas permintaan orang tua.
 * SENGAJA TIDAK DIAM-DIAM: kamera/mikrofon memicu ikon privasi bawaan Android (titik hijau/oranye di
 * status bar sejak Android 12, tak bisa disembunyikan aplikasi mana pun) dan notifikasi aplikasi ini
 * sendiri muncul selama proses berlangsung, di semua versi Android.
 */
final class Capture {
    private Capture() { }

    static void photo(Context c, String deviceId, boolean front) {
        Ui.notify(c, 7, "📷 Kamera dipakai orang tua", "Mengambil satu foto untuk menemukan HP ini.", ChildActivity.class);
        HandlerThread th = new HandlerThread("jaga-cam"); th.start();
        Handler h = new Handler(th.getLooper());
        try {
            CameraManager cm = (CameraManager) c.getSystemService(Context.CAMERA_SERVICE);
            String id = null;
            for (String cid : cm.getCameraIdList()) {
                Integer facing = cm.getCameraCharacteristics(cid).get(CameraCharacteristics.LENS_FACING);
                if (facing != null && facing == (front ? CameraCharacteristics.LENS_FACING_FRONT : CameraCharacteristics.LENS_FACING_BACK)) { id = cid; break; }
            }
            if (id == null) id = cm.getCameraIdList()[0];
            StreamConfigurationMap map = cm.getCameraCharacteristics(id).get(CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP);
            Size[] sizes = map.getOutputSizes(ImageFormat.JPEG);
            Size size = sizes[0];
            for (Size s : sizes) if ((long) s.getWidth() * s.getHeight() <= 1600 * 1200
                    && (long) s.getWidth() * s.getHeight() > (long) size.getWidth() * size.getHeight()) size = s;
            ImageReader reader = ImageReader.newInstance(size.getWidth(), size.getHeight(), ImageFormat.JPEG, 1);
            CountDownLatch done = new CountDownLatch(1);
            byte[][] jpeg = new byte[1][];
            reader.setOnImageAvailableListener(r -> {
                try (Image img = r.acquireLatestImage()) {
                    if (img != null) {
                        java.nio.ByteBuffer buf = img.getPlanes()[0].getBuffer();
                        byte[] b = new byte[buf.remaining()]; buf.get(b); jpeg[0] = b;
                    }
                } finally { done.countDown(); }
            }, h);
            final String camId = id;
            cm.openCamera(camId, new CameraDevice.StateCallback() {
                @Override public void onOpened(CameraDevice dev) {
                    try {
                        CaptureRequest.Builder req = dev.createCaptureRequest(CameraDevice.TEMPLATE_STILL_CAPTURE);
                        req.addTarget(reader.getSurface());
                        req.set(CaptureRequest.CONTROL_AF_MODE, CaptureRequest.CONTROL_AF_MODE_CONTINUOUS_PICTURE);
                        dev.createCaptureSession(java.util.Collections.singletonList(reader.getSurface()),
                                new CameraCaptureSession.StateCallback() {
                                    @Override public void onConfigured(CameraCaptureSession s) {
                                        try { s.capture(req.build(), null, h); } catch (Exception e) { done.countDown(); }
                                    }
                                    @Override public void onConfigureFailed(CameraCaptureSession s) { done.countDown(); }
                                }, h);
                    } catch (Exception e) { done.countDown(); dev.close(); }
                }
                @Override public void onDisconnected(CameraDevice dev) { dev.close(); done.countDown(); }
                @Override public void onError(CameraDevice dev, int error) { dev.close(); done.countDown(); }
            }, h);
            done.await(8, TimeUnit.SECONDS);
            reader.close();
            th.quitSafely();
            if (jpeg[0] != null) upload(c, deviceId, "photo", jpeg[0], "jpg", "image/jpeg");
        } catch (Exception e) {
            th.quitSafely();
        } finally {
            Ui.cancelNotify(c, 7);
        }
    }

    static void audio(Context c, String deviceId) {
        Ui.notify(c, 8, "🎤 Mikrofon dipakai orang tua", "Merekam 15 detik untuk menemukan HP ini.", ChildActivity.class);
        File f = new File(c.getCacheDir(), "jaga_rec.m4a");
        MediaRecorder r = Build_VERSION_S() ? new MediaRecorder(c) : newRecorderLegacy();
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
        } catch (Exception ignored) {
        } finally {
            try { r.release(); } catch (Exception ignored) { }
            Ui.cancelNotify(c, 8);
        }
        try (FileInputStream in = new FileInputStream(f)) {
            byte[] data = in.readAllBytes();
            if (data.length > 0) upload(c, deviceId, "audio", data, "m4a", "audio/mp4");
        } catch (Exception ignored) { } finally { f.delete(); }
    }

    private static boolean Build_VERSION_S() { return android.os.Build.VERSION.SDK_INT >= 31; }
    @SuppressWarnings("deprecation")
    private static MediaRecorder newRecorderLegacy() { return new MediaRecorder(); }

    private static void upload(Context c, String deviceId, String kind, byte[] data, String ext, String contentType) throws Exception {
        String path = deviceId + "/" + kind + "_" + System.currentTimeMillis() + "." + ext;
        Api.uploadMedia(c, path, data, contentType);
        Api.rpc(c, "report_media", Api.args("p_id", deviceId, "p_kind", kind, "p_path", path));
    }
}

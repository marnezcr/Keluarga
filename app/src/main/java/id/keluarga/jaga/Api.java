package id.keluarga.jaga;

import android.content.Context;
import android.util.Base64;
import org.json.JSONObject;
import org.json.JSONTokener;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;

/** Klien Supabase (Auth + RPC). Semua metode harus dipanggil di luar UI thread. */
final class Api {
    static String base() {
        String u = BuildConfig.SUPABASE_URL;
        while (u.endsWith("/")) u = u.substring(0, u.length() - 1);
        return u;
    }

    static final class HttpError extends IOException {
        final int code;
        HttpError(int code, String msg) { super(msg); this.code = code; }
    }

    private static String post(String path, String body, String token) throws IOException {
        HttpURLConnection h = (HttpURLConnection) new URL(base() + path).openConnection();
        try {
            h.setConnectTimeout(15000);
            h.setReadTimeout(20000);
            h.setRequestMethod("POST");
            h.setDoOutput(true);
            h.setRequestProperty("apikey", BuildConfig.SUPABASE_ANON_KEY);
            h.setRequestProperty("Content-Type", "application/json");
            if (token != null) h.setRequestProperty("Authorization", "Bearer " + token);
            try (OutputStream o = h.getOutputStream()) { o.write(body.getBytes(StandardCharsets.UTF_8)); }
            int code = h.getResponseCode();
            String text = read(code < 400 ? h.getInputStream() : h.getErrorStream());
            if (code >= 400) {
                String msg = text;
                try {
                    JSONObject j = new JSONObject(text);
                    msg = j.optString("message", j.optString("msg", j.optString("error_description", text)));
                } catch (Exception ignored) { }
                throw new HttpError(code, msg);
            }
            return text;
        } finally {
            // sengaja tanpa disconnect(): koneksi dikembalikan ke kumpulan koneksi agar permintaan berikutnya
            // memakai ulang koneksi (tanpa jabat tangan TLS baru). Badan respons sudah dibaca tuntas di atas.
        }
    }

    private static String read(InputStream in) throws IOException {
        if (in == null) return "";
        try (InputStream i = in; ByteArrayOutputStream b = new ByteArrayOutputStream()) {
            byte[] buf = new byte[4096];
            for (int n; (n = i.read(buf)) > 0; ) b.write(buf, 0, n);
            return new String(b.toByteArray(), StandardCharsets.UTF_8);
        }
    }

    private static synchronized void saveSession(Context c, String text) throws Exception {
        JSONObject j = new JSONObject(text);
        if (!j.has("access_token")) throw new IOException("Sesi tidak diterima. Cek pengaturan Auth Supabase.");
        Store.put(c, "access", j.getString("access_token"));
        Store.put(c, "refresh", j.getString("refresh_token"));
    }

    static void signIn(Context c, String email, String pass) throws Exception {
        String body = new JSONObject().put("email", email).put("password", pass).toString();
        saveSession(c, post("/auth/v1/token?grant_type=password", body, null));
    }

    /** true = akun dibuat dan kode aktivasi dikirim ke email; false = langsung masuk (Confirm email mati di Supabase). */
    static boolean signUp(Context c, String email, String pass) throws Exception {
        String body = new JSONObject().put("email", email).put("password", pass).toString();
        String text = post("/auth/v1/signup", body, null);
        if (new JSONObject(text).has("access_token")) { saveSession(c, text); return false; }
        return true;
    }

    /** Aktivasi akun dengan kode dari email; bila benar, langsung masuk. */
    static void verifySignup(Context c, String email, String code) throws Exception {
        String body = new JSONObject().put("type", "signup").put("email", email).put("token", code).toString();
        saveSession(c, post("/auth/v1/verify", body, null));
    }

    /** Kirim ulang kode aktivasi (Supabase membatasi, bawaan 1 kali per menit). */
    static void resendSignup(String email) throws Exception {
        post("/auth/v1/resend", new JSONObject().put("type", "signup").put("email", email).toString(), null);
    }

    /** Akun anonim untuk HP anak. */
    static void signInAnonymous(Context c) throws Exception {
        saveSession(c, post("/auth/v1/signup", "{}", null));
    }

    private static synchronized void refresh(Context c, String oldToken) throws Exception {
        if (!Store.get(c, "access").equals(oldToken)) return; // sudah diperbarui thread lain
        String body = new JSONObject().put("refresh_token", Store.get(c, "refresh")).toString();
        saveSession(c, post("/auth/v1/token?grant_type=refresh_token", body, null));
    }

    /** Token akses yang masih berlaku (diperbarui otomatis bila sisa waktunya kurang dari 5 menit). */
    static String token(Context c) throws Exception {
        String t = Store.get(c, "access");
        if (t.isEmpty()) throw new IOException("Belum masuk");
        if (secondsLeft(t) < 300) { refresh(c, t); t = Store.get(c, "access"); }
        return t;
    }

    private static long secondsLeft(String jwt) {
        try {
            byte[] b = Base64.decode(jwt.split("\\.")[1], Base64.URL_SAFE | Base64.NO_PADDING | Base64.NO_WRAP);
            return new JSONObject(new String(b, StandardCharsets.UTF_8)).getLong("exp") - System.currentTimeMillis() / 1000;
        } catch (Exception e) { return 0; }
    }

    /** Mengembalikan JSONObject, JSONArray, String, atau JSONObject.NULL. */
    static Object rpc(Context c, String fn, JSONObject args) throws Exception {
        String token = Store.get(c, "access");
        String body = args == null ? "{}" : args.toString();
        String text;
        try {
            text = post("/rest/v1/rpc/" + fn, body, token);
        } catch (HttpError e) {
            if (e.code != 401) throw e;
            refresh(c, token);
            text = post("/rest/v1/rpc/" + fn, body, Store.get(c, "access"));
        }
        if (text.trim().isEmpty()) return JSONObject.NULL;
        return new JSONTokener(text).nextValue();
    }

    /** Unggah bytes ke Supabase Storage (bucket "media"), lewat akun HP anak sendiri (RLS memeriksa pemilik). */
    static void uploadMedia(Context c, String path, byte[] data, String contentType) throws Exception {
        String token = Api.token(c);
        HttpURLConnection h = (HttpURLConnection) new URL(base() + "/storage/v1/object/media/" + path).openConnection();
        try {
            h.setConnectTimeout(15000);
            h.setReadTimeout(30000);
            h.setRequestMethod("POST");
            h.setDoOutput(true);
            h.setRequestProperty("apikey", BuildConfig.SUPABASE_ANON_KEY);
            h.setRequestProperty("Authorization", "Bearer " + token);
            h.setRequestProperty("Content-Type", contentType);
            try (OutputStream o = h.getOutputStream()) { o.write(data); }
            int code = h.getResponseCode();
            if (code >= 400) throw new HttpError(code, read(code < 400 ? h.getInputStream() : h.getErrorStream()));
        } finally { h.disconnect(); }
    }

    /** Unduh bytes dari Supabase Storage lewat akun orang tua sendiri (RLS memeriksa keluarga/kepemilikan). */
    static byte[] downloadMedia(Context c, String path) throws Exception {
        String token = Api.token(c);
        HttpURLConnection h = (HttpURLConnection) new URL(base() + "/storage/v1/object/authenticated/media/" + path).openConnection();
        try {
            h.setConnectTimeout(15000);
            h.setReadTimeout(30000);
            h.setRequestProperty("apikey", BuildConfig.SUPABASE_ANON_KEY);
            h.setRequestProperty("Authorization", "Bearer " + token);
            int code = h.getResponseCode();
            if (code >= 400) throw new HttpError(code, read(h.getErrorStream()));
            try (InputStream i = h.getInputStream(); ByteArrayOutputStream b = new ByteArrayOutputStream()) {
                byte[] buf = new byte[8192];
                for (int n; (n = i.read(buf)) > 0; ) b.write(buf, 0, n);
                return b.toByteArray();
            }
        } finally { h.disconnect(); }
    }

    /** Hapus berkas dari Supabase Storage (bucket "media") lewat akun orang tua; dipakai setelah media disimpan ke HP. */
    static void deleteMedia(Context c, String path) throws Exception {
        String token = Api.token(c);
        HttpURLConnection h = (HttpURLConnection) new URL(base() + "/storage/v1/object/media/" + path).openConnection();
        try {
            h.setConnectTimeout(15000);
            h.setReadTimeout(30000);
            h.setRequestMethod("DELETE");
            h.setRequestProperty("apikey", BuildConfig.SUPABASE_ANON_KEY);
            h.setRequestProperty("Authorization", "Bearer " + token);
            int code = h.getResponseCode();
            if (code >= 400) throw new HttpError(code, read(h.getErrorStream()));
        } finally { h.disconnect(); }
    }

    /** Batas pembersihan media di cloud: simpan paling lama KEEP_DAYS hari dan paling banyak KEEP_MAX berkas per HP anak. */
    static final int MEDIA_KEEP_DAYS = 3, MEDIA_KEEP_MAX = 30;

    /**
     * Bersihkan media lama di folder satu perangkat (Supabase Storage): hapus yang lebih tua dari keepDays hari
     * dan kelebihan di atas keepMax berkas terbaru. Dijalankan sebagai usaha terbaik: kegagalan diabaikan.
     * Panggil dari thread latar. @return jumlah berkas yang dihapus
     */
    static int cleanupMedia(Context c, String deviceId, int keepDays, int keepMax) {
        int removed = 0;
        try {
            String token = Api.token(c);
            HttpURLConnection h = (HttpURLConnection) new URL(base() + "/storage/v1/object/list/media").openConnection();
            String text;
            try {
                h.setConnectTimeout(15000);
                h.setReadTimeout(30000);
                h.setRequestMethod("POST");
                h.setDoOutput(true);
                h.setRequestProperty("apikey", BuildConfig.SUPABASE_ANON_KEY);
                h.setRequestProperty("Authorization", "Bearer " + token);
                h.setRequestProperty("Content-Type", "application/json");
                String body = new JSONObject().put("prefix", deviceId).put("limit", 200).put("offset", 0)
                        .put("sortBy", new JSONObject().put("column", "created_at").put("order", "asc")).toString();
                try (OutputStream o = h.getOutputStream()) { o.write(body.getBytes("UTF-8")); }
                int code = h.getResponseCode();
                if (code >= 400) return 0;
                text = read(h.getInputStream());
            } finally { h.disconnect(); }
            org.json.JSONArray arr = new org.json.JSONArray(text);
            java.util.List<String> names = new java.util.ArrayList<>();
            java.util.List<Long> times = new java.util.ArrayList<>();
            for (int i = 0; i < arr.length(); i++) {
                JSONObject o = arr.getJSONObject(i);
                String n = o.optString("name");
                if (n.isEmpty() || n.startsWith(".") || o.isNull("id")) continue; // lewati penanda folder
                long t = 0;
                try { t = java.time.OffsetDateTime.parse(o.optString("created_at")).toInstant().toEpochMilli(); } catch (Exception ignored) { }
                names.add(n); times.add(t);
            }
            long cutoff = System.currentTimeMillis() - keepDays * 86400000L;
            int excess = names.size() - keepMax;
            for (int i = 0; i < names.size() && removed < 50; i++) {
                boolean old = times.get(i) > 0 && times.get(i) < cutoff;
                if (old || i < excess) {
                    try { deleteMedia(c, deviceId + "/" + names.get(i)); removed++; } catch (Exception ignored) { }
                }
            }
        } catch (Exception ignored) { }
        return removed;
    }

    static JSONObject args(Object... kv) {
        JSONObject j = new JSONObject();
        try {
            for (int i = 0; i < kv.length; i += 2)
                j.put((String) kv[i], kv[i + 1] == null ? JSONObject.NULL : kv[i + 1]);
        } catch (Exception e) { throw new IllegalArgumentException(e); }
        return j;
    }
}

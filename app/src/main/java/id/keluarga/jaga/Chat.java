package id.keluarga.jaga;

import android.content.Context;
import org.json.JSONArray;
import org.json.JSONObject;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

/** Riwayat percakapan orang tua - anak, disimpan di HP masing-masing (per perangkat anak). */
final class Chat {
    private static final int MAX = 100;
    private Chat() { }

    private static String k(String key) { return "chat_" + key; }

    static synchronized void add(Context c, String key, boolean mine, String text) {
        if (key == null || key.isEmpty() || text == null || text.trim().isEmpty()) return;
        try {
            JSONArray old = new JSONArray(Store.p(c).getString(k(key), "[]"));
            JSONArray a = new JSONArray();
            for (int i = Math.max(0, old.length() - (MAX - 1)); i < old.length(); i++) a.put(old.get(i));
            a.put(new JSONObject().put("m", mine).put("t", text.trim()).put("at", System.currentTimeMillis()));
            Store.p(c).edit().putString(k(key), a.toString()).apply();
        } catch (Exception ignored) { }
    }

    static synchronized int count(Context c, String key) {
        try { return new JSONArray(Store.p(c).getString(k(key), "[]")).length(); } catch (Exception e) { return 0; }
    }

    static synchronized JSONArray items(Context c, String key) {
        try { return new JSONArray(Store.p(c).getString(k(key), "[]")); } catch (Exception e) { return new JSONArray(); }
    }

    static synchronized String render(Context c, String key, String meLabel, String themLabel) {
        try {
            JSONArray a = new JSONArray(Store.p(c).getString(k(key), "[]"));
            if (a.length() == 0) return "Belum ada pesan.";
            SimpleDateFormat f = new SimpleDateFormat("dd/MM HH:mm", Locale.getDefault());
            StringBuilder s = new StringBuilder();
            for (int i = 0; i < a.length(); i++) {
                JSONObject o = a.getJSONObject(i);
                s.append(o.optBoolean("m") ? meLabel : themLabel).append(" (")
                        .append(f.format(new Date(o.optLong("at")))).append(")\n")
                        .append(o.optString("t")).append("\n\n");
            }
            return s.toString().trim();
        } catch (Exception e) { return "Belum ada pesan."; }
    }
}

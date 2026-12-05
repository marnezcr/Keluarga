package id.keluarga.jaga;

import android.content.Context;
import org.json.JSONArray;
import org.json.JSONObject;

/** Ruang percakapan satu keluarga (orang tua dan semua anak). Pesan disimpan di Supabase (tabel family_chat). */
final class FamilyChat {
    private FamilyChat() { }

    /** Notifikasi pesan baru dari anggota lain. Panggilan pertama hanya mencatat posisi terakhir (tanpa notifikasi). */
    static void pollAndNotify(Context c) throws Exception {
        long last = Store.p(c).getLong("fchat_last", -1);
        JSONArray a = (JSONArray) Api.rpc(c, "chat_fetch", Api.args("p_after", Math.max(last, 0)));
        long max = Math.max(last, 0);
        for (int i = 0; i < a.length(); i++) {
            JSONObject x = a.getJSONObject(i);
            long id = x.getLong("id");
            max = Math.max(max, id);
            if (last < 0 || x.optBoolean("mine") || FamilyChatActivity.visible) continue;
            boolean urgent = x.optBoolean("urgent");
            Ui.notify(c, 2000 + (int) (id % 1000),
                    (urgent ? "🚨 PENTING • " : "💬 ") + x.optString("name") + " (" + role(x.optString("role")) + ")",
                    x.optString("body"), FamilyChatActivity.class);
        }
        Store.p(c).edit().putLong("fchat_last", max).apply();
    }

    static String role(String r) { return "child".equals(r) ? "anak" : "orang tua"; }

    /** Satu baris ringkas untuk ditampilkan di layar kunci. */
    static String format(JSONObject x) {
        return (x.optBoolean("urgent") ? "🚨 " : "")
                + (x.optBoolean("mine") ? "Saya" : x.optString("name") + " (" + role(x.optString("role")) + ")")
                + ": " + x.optString("body");
    }
}

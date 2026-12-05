package id.keluarga.jaga;

import android.content.Context;
import android.content.SharedPreferences;

/** Penyimpanan lokal. */
final class Store {
    static SharedPreferences p(Context c) { return c.getSharedPreferences("jaga", Context.MODE_PRIVATE); }
    static String get(Context c, String k) { return p(c).getString(k, ""); }
    static void put(Context c, String k, String v) { p(c).edit().putString(k, v).apply(); }
    static void clear(Context c) { p(c).edit().clear().apply(); }
}

package id.keluarga.jaga;

import android.content.Context;
import android.os.SystemClock;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.util.Locale;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;

/**
 * Kode buka kunci offline: 6 angka berbasis waktu (HOTP/RFC 4226 dengan penghitung = menit/30) dari rahasia per HP anak.
 * Orang tua membacanya di aplikasinya (tanpa internet pun bisa, rahasia sudah tersimpan); anak memasukkannya di layar
 * kunci saat HP offline. Satu kode hanya bisa dipakai sekali (penghitung harus naik), dan salah berulang dikenai jeda.
 */
final class OfflineCode {
    static final long STEP = 30 * 60 * 1000L;       // kode berganti tiap 30 menit
    static final long OPEN_MS = 30 * 60 * 1000L;    // lama HP terbuka setelah kode benar

    private OfflineCode() { }

    static String code(String secret, long counter) {
        try {
            Mac m = Mac.getInstance("HmacSHA1");
            m.init(new SecretKeySpec(secret.getBytes(StandardCharsets.UTF_8), "HmacSHA1"));
            byte[] h = m.doFinal(ByteBuffer.allocate(8).putLong(counter).array());
            int o = h[h.length - 1] & 0xf;
            int bin = ((h[o] & 0x7f) << 24) | ((h[o + 1] & 0xff) << 16) | ((h[o + 2] & 0xff) << 8) | (h[o + 3] & 0xff);
            return String.format(Locale.US, "%06d", bin % 1000000);
        } catch (Exception e) { return ""; }
    }

    /** @return null bila kode benar dan HP dibuka; selain itu pesan kesalahan untuk ditampilkan ke anak */
    static String tryUnlock(Context c, String input) {
        String secret = Store.get(c, "usecret");
        if (secret.isEmpty()) return "Kode belum siap di HP ini. Sambungkan ke internet sekali lalu coba lagi.";
        long el = SystemClock.elapsedRealtime(), wall = System.currentTimeMillis();
        long blockEl = LockOverlay.codeBlockUntil, blockWall = Store.p(c).getLong("code_block_wall", 0);
        if (el < blockEl || wall < blockWall) {
            long left = Math.max(blockEl - el, blockWall - wall);
            return "Terlalu banyak percobaan salah. Coba lagi dalam " + Math.max(1, (left + 59999) / 60000) + " menit.";
        }
        String in = input == null ? "" : input.replaceAll("\\s", "");
        if (in.length() != 6) return "Masukkan 6 angka.";
        long now = wall / STEP, last = Store.p(c).getLong("code_last", 0);
        for (long k = -1; k <= 1; k++) {
            long ctr = now + k;
            if (ctr > last && code(secret, ctr).equals(in)) {
                Store.p(c).edit().putLong("code_last", ctr).putInt("code_fail", 0).apply();
                LockOverlay.offlineUnlockUntil = el + OPEN_MS;
                return null;
            }
        }
        int fails = Store.p(c).getInt("code_fail", 0) + 1;
        Store.p(c).edit().putInt("code_fail", fails).apply();
        if (fails % 5 == 0) { // jeda makin lama: 5, 10, 20, 40, 60 menit
            long mins = Math.min(60, 5L << Math.min(4, fails / 5 - 1));
            LockOverlay.codeBlockUntil = el + mins * 60000L;
            Store.p(c).edit().putLong("code_block_wall", wall + mins * 60000L).apply();
            return "Kode salah. Dicoba lagi dalam " + mins + " menit.";
        }
        return "Kode salah (" + (5 - fails % 5) + " percobaan lagi sebelum dijeda).";
    }
}

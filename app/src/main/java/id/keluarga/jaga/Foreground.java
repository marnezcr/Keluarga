package id.keluarga.jaga;

import android.app.AppOpsManager;
import android.app.usage.UsageEvents;
import android.app.usage.UsageStatsManager;
import android.content.Context;
import android.os.Process;

/** Mengetahui aplikasi yang sedang di layar (butuh izin Akses data pemakaian). */
final class Foreground {
    private final Context c;
    private final UsageStatsManager u;
    private long since;
    private String top = "";

    Foreground(Context c) {
        this.c = c;
        u = c.getSystemService(UsageStatsManager.class);
        since = System.currentTimeMillis() - 600000;
    }

    boolean available() {
        AppOpsManager ops = c.getSystemService(AppOpsManager.class);
        return ops.checkOpNoThrow(AppOpsManager.OPSTR_GET_USAGE_STATS, Process.myUid(), c.getPackageName())
                == AppOpsManager.MODE_ALLOWED;
    }

    /** Paket aplikasi yang terakhir tampil di depan (kosong bila belum diketahui). */
    String top() {
        try {
            long now = System.currentTimeMillis();
            if (now - since > 600000) since = now - 600000;
            UsageEvents ev = u.queryEvents(since, now);
            UsageEvents.Event e = new UsageEvents.Event();
            while (ev.hasNextEvent()) {
                ev.getNextEvent(e);
                if (e.getEventType() == UsageEvents.Event.MOVE_TO_FOREGROUND) top = e.getPackageName();
            }
            since = now - 1000; // tumpang tindih sedikit agar tidak ada peristiwa terlewat
        } catch (Exception ignored) { }
        return top;
    }
}

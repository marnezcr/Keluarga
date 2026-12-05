package id.keluarga.jaga;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

public class BootReceiver extends BroadcastReceiver {
    @Override public void onReceive(Context c, Intent i) {
        String a = i.getAction();
        if (!Intent.ACTION_BOOT_COMPLETED.equals(a) && !Intent.ACTION_MY_PACKAGE_REPLACED.equals(a)) return;
        String role = Store.get(c, "role");
        try {
            if (role.equals("child")) c.startForegroundService(new Intent(c, ChildService.class));
            else if (role.equals("parent")) c.startForegroundService(new Intent(c, ParentService.class));
        } catch (Exception ignored) { }
    }
}

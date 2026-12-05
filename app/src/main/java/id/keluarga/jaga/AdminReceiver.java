package id.keluarga.jaga;

import android.app.admin.DeviceAdminReceiver;
import android.content.Context;
import android.content.Intent;

public class AdminReceiver extends DeviceAdminReceiver {
    @Override public CharSequence onDisableRequested(Context c, Intent i) {
        return "Orang tua akan diberi tahu bila admin perangkat dimatikan.";
    }

    @Override public void onDisabled(Context c, Intent i) {
        String id = Store.get(c, "device");
        if (id.isEmpty()) return; // dilepas oleh orang tua
        PendingResult pending = goAsync();
        Ui.IO.execute(() -> {
            try {
                Api.rpc(c, "add_alert", Api.args("p_id", id, "p_kind", "admin_off",
                        "p_body", "⚠️ Admin perangkat dimatikan di HP anak"));
            } catch (Exception ignored) { }
            finally { pending.finish(); }
        });
    }
}

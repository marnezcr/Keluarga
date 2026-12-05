package id.keluarga.jaga;

import android.app.Activity;
import android.app.admin.DevicePolicyManager;
import android.content.Intent;
import android.os.Build;
import android.os.Bundle;

/** Dipanggil Android saat setup lewat QR: minta HP dikelola penuh (Device Owner). */
public class ProvisionModeActivity extends Activity {
    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        Intent r = new Intent();
        if (Build.VERSION.SDK_INT >= 28)
            r.putExtra(DevicePolicyManager.EXTRA_PROVISIONING_MODE,
                    DevicePolicyManager.PROVISIONING_MODE_FULLY_MANAGED_DEVICE);
        setResult(RESULT_OK, r);
        finish();
    }
}

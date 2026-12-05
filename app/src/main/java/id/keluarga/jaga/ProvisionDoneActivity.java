package id.keluarga.jaga;

import android.app.Activity;
import android.os.Bundle;

/** Langkah akhir setup QR: aktifkan perlindungan lalu lanjutkan setup HP. */
public class ProvisionDoneActivity extends Activity {
    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        Owner.harden(this);
        setResult(RESULT_OK);
        finish();
    }
}

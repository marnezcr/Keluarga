package id.keluarga.jaga;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.os.Build;
import android.os.Bundle;
import android.widget.LinearLayout;
import org.json.JSONArray;
import org.json.JSONObject;

/** Daftar perangkat anak. */
public class ParentActivity extends Activity {
    private LinearLayout list, reqs;

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        LinearLayout l = Ui.column(this);
        Ui.text(l, "Perangkat Anak", 24);
        list = new LinearLayout(this);
        list.setOrientation(LinearLayout.VERTICAL);
        Ui.add(l, list);
        reqs = new LinearLayout(this);
        reqs.setOrientation(LinearLayout.VERTICAL);
        Ui.add(l, reqs);
        Ui.button(l, "+ Hubungkan HP anak", this::pairCode);
        Ui.button(l, "Muat ulang", this::load);
        Ui.button(l, "Keluar akun", () -> {
            stopService(new Intent(this, ParentService.class));
            Store.clear(this);
            startActivity(new Intent(this, MainActivity.class));
            finish();
        });
        Ui.page(this, l);
        if (Build.VERSION.SDK_INT >= 33
                && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED)
            requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS}, 1);
        startForegroundService(new Intent(this, ParentService.class));
    }

    @Override protected void onResume() { super.onResume(); load(); }

    private void load() {
        Ui.run(this, () -> {
            JSONArray a = (JSONArray) Api.rpc(this, "list_devices", null);
            JSONArray r = (JSONArray) Api.rpc(this, "get_requests", null);
            runOnUiThread(() -> {
                reqs.removeAllViews();
                for (int i = 0; i < r.length(); i++) {
                    JSONObject q = r.optJSONObject(i);
                    long rid = q.optLong("id");
                    Ui.text(reqs, "⏰ " + q.optString("name") + " meminta tambahan waktu", 16);
                    LinearLayout row = new LinearLayout(this);
                    Ui.add(reqs, row);
                    for (int m : new int[]{15, 30, 0}) {
                        android.widget.Button bt = new android.widget.Button(this);
                        bt.setText(m == 0 ? "Tolak" : "+" + m + " mnt");
                        bt.setAllCaps(false);
                        bt.setOnClickListener(v -> Ui.run(this, () -> {
                            Api.rpc(this, "answer_time", Api.args("p_req", rid, "p_minutes", m));
                            load();
                        }));
                        row.addView(bt);
                    }
                }
                list.removeAllViews();
                if (a.length() == 0) Ui.text(list, "Belum ada perangkat. Tekan tombol hubungkan di bawah.", 15);
                for (int i = 0; i < a.length(); i++) {
                    JSONObject d = a.optJSONObject(i);
                    String id = d.optString("id");
                    int bat = d.optInt("battery", -1);
                    Ui.button(list, d.optString("name") + (bat >= 0 ? "  •  baterai " + bat + "%" : "")
                            + (d.optBoolean("locked") ? "  •  TERKUNCI" : ""),
                            () -> startActivity(new Intent(this, DeviceActivity.class).putExtra("id", id)));
                }
            });
        });
    }

    private void pairCode() {
        Ui.run(this, () -> {
            String code = String.valueOf(Api.rpc(this, "create_pair_code", null));
            runOnUiThread(() -> new AlertDialog.Builder(this)
                    .setTitle("Kode pemasangan")
                    .setMessage(code + "\n\nDi HP anak: pilih \"Ini HP Anak\" lalu masukkan kode ini. Berlaku 10 menit.")
                    .setPositiveButton("Selesai", (d, w) -> load())
                    .show());
        });
    }
}

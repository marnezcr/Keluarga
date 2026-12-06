package id.keluarga.jaga;

import android.app.Activity;
import android.graphics.Color;
import android.os.Bundle;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.View;
import android.view.ViewGroup;
import android.widget.BaseAdapter;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.TextView;
import org.json.JSONArray;
import org.json.JSONObject;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/** Orang tua memilih aplikasi di HP anak yang tetap boleh dibuka saat HP terkunci (mis. WhatsApp). */
public class AppsActivity extends Activity {
    private String id;
    private final List<String[]> all = new ArrayList<>();   // {paket, nama}
    private final List<String[]> shown = new ArrayList<>();
    private final Set<String> checked = new HashSet<>();
    private BaseAdapter adapter;
    private TextView info;
    private EditText search;

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        id = getIntent().getStringExtra("id");
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setFitsSystemWindows(true);
        int p = Ui.dp(this, 12);
        root.setPadding(p, p, p, p);

        TextView t = new TextView(this);
        t.setText("📱 Aplikasi yang boleh dibuka saat terkunci");
        t.setTextSize(20);
        root.addView(t);
        info = new TextView(this);
        info.setTextSize(12);
        info.setTextColor(Color.GRAY);
        info.setText("Memuat daftar aplikasi dari HP anak…");
        root.addView(info);

        search = new EditText(this);
        search.setHint("Cari aplikasi");
        search.setSingleLine(true);
        search.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int a, int b, int c) { }
            @Override public void onTextChanged(CharSequence s, int a, int b, int c) { applyFilter(); }
            @Override public void afterTextChanged(Editable s) { }
        });
        root.addView(search);

        ListView lv = new ListView(this);
        adapter = new BaseAdapter() {
            @Override public int getCount() { return shown.size(); }
            @Override public Object getItem(int i) { return shown.get(i); }
            @Override public long getItemId(int i) { return i; }
            @Override public View getView(int i, View v, ViewGroup parent) {
                CheckBox cb = v instanceof CheckBox ? (CheckBox) v : new CheckBox(AppsActivity.this);
                String[] a = shown.get(i);
                cb.setOnClickListener(null);
                cb.setText(a[1]);
                cb.setTag(a[0]);
                cb.setTextSize(16);
                cb.setPadding(Ui.dp(AppsActivity.this, 4), Ui.dp(AppsActivity.this, 10), 0, Ui.dp(AppsActivity.this, 10));
                cb.setChecked(checked.contains(a[0]));
                cb.setOnClickListener(x -> {
                    String pkg = (String) x.getTag();
                    if (((CheckBox) x).isChecked()) checked.add(pkg); else checked.remove(pkg);
                    updateInfo();
                });
                return cb;
            }
        };
        lv.setAdapter(adapter);
        root.addView(lv, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        Ui.button(root, "Simpan", this::save);
        setContentView(root);
        load();
    }

    private void updateInfo() {
        info.setText("Dicentang = tetap bisa dibuka anak saat HP terkunci (tombolnya muncul di layar kunci). "
                + checked.size() + " dipilih. Butuh izin “Akses data pemakaian” (langkah 5) di HP anak.");
    }

    private void applyFilter() {
        String q = search.getText().toString().trim().toLowerCase(Locale.ROOT);
        shown.clear();
        for (String[] a : all) if (q.isEmpty() || a[1].toLowerCase(Locale.ROOT).contains(q) || a[0].contains(q)) shown.add(a);
        adapter.notifyDataSetChanged();
    }

    private void load() {
        Ui.IO.execute(() -> {
            try {
                JSONObject r = (JSONObject) Api.rpc(this, "get_apps", Api.args("p_id", id));
                JSONArray apps = r.optJSONArray("apps");
                Object d = Api.rpc(this, "get_device", Api.args("p_id", id));
                JSONArray allowed = d instanceof JSONObject ? ((JSONObject) d).optJSONArray("allowed_apps") : null;
                runOnUiThread(() -> {
                    if (isDestroyed()) return;
                    all.clear();
                    if (apps != null) for (int i = 0; i < apps.length(); i++) {
                        JSONObject o = apps.optJSONObject(i);
                        if (o != null) all.add(new String[]{o.optString("p"), o.optString("n", o.optString("p"))});
                    }
                    checked.clear();
                    if (allowed != null) for (int i = 0; i < allowed.length(); i++) checked.add(allowed.optString(i));
                    if (all.isEmpty()) info.setText("Daftar aplikasi belum diterima dari HP anak. Pastikan HP anak online dan memakai aplikasi versi 1.20 atau lebih baru, lalu buka lagi (±5 menit).");
                    else updateInfo();
                    applyFilter();
                });
            } catch (Exception e) {
                runOnUiThread(() -> info.setText("Gagal memuat: " + e.getMessage() + "\nJalankan ulang schema.sql di Supabase bila belum."));
            }
        });
    }

    private void save() {
        JSONArray a = new JSONArray();
        for (String s : checked) a.put(s);
        Ui.run(this, () -> {
            Api.rpc(this, "set_allowed_apps", Api.args("p_id", id, "p_apps", a));
            Ui.toast(this, "Disimpan. HP anak menerapkan dalam ±20 detik.");
            runOnUiThread(this::finish);
        });
    }
}

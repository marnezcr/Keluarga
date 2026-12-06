package id.keluarga.jaga;

import android.app.Activity;
import android.os.Bundle;
import android.text.Editable;
import android.text.InputType;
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
        root.setBackgroundColor(Ui.BG);
        root.setFitsSystemWindows(true);
        Ui.Header hd = Ui.header(this, "Aplikasi saat terkunci", "Pilih yang tetap boleh dibuka anak", this::finish);
        root.addView(hd.view, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        LinearLayout body = new LinearLayout(this);
        body.setOrientation(LinearLayout.VERTICAL);
        int p = Ui.dp(this, 16);
        body.setPadding(p, p, p, p);

        LinearLayout infoCard = Ui.card(body);
        info = Ui.tv(this, "Memuat daftar aplikasi dari HP anak…", 13, Ui.TEXT2, false);
        Ui.add(infoCard, info);

        search = Ui.input(body, "Cari aplikasi", InputType.TYPE_CLASS_TEXT);
        search.setSingleLine(true);
        search.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int a, int b, int c) { }
            @Override public void onTextChanged(CharSequence s, int a, int b, int c) { applyFilter(); }
            @Override public void afterTextChanged(Editable s) { }
        });
        ((LinearLayout.LayoutParams) search.getLayoutParams()).bottomMargin = Ui.dp(this, 12);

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
                cb.setTextSize(15);
                cb.setTextColor(Ui.TEXT);
                cb.setPadding(Ui.dp(AppsActivity.this, 8), Ui.dp(AppsActivity.this, 14), Ui.dp(AppsActivity.this, 12), Ui.dp(AppsActivity.this, 14));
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
        lv.setDivider(new android.graphics.drawable.ColorDrawable(Ui.BORDER));
        lv.setDividerHeight(Math.max(1, Ui.dp(this, 1)));
        lv.setBackground(Ui.shape(this, Ui.SURFACE, Ui.BORDER, 16));
        lv.setClipToOutline(true);
        body.addView(lv, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
        Ui.primaryButton(body, "Simpan", this::save);
        ((LinearLayout.LayoutParams) body.getChildAt(body.getChildCount() - 1).getLayoutParams()).topMargin = Ui.dp(this, 12);
        root.addView(body, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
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

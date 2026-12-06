package id.keluarga.jaga;

import android.app.Activity;
import android.app.AlertDialog;
import android.os.Handler;
import android.os.Looper;
import android.text.InputFilter;
import android.view.ViewGroup;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

/** Jendela percakapan: riwayat di atas, kolom ketik di bawah. Menyegarkan diri tiap 3 detik selagi terbuka. */
final class ChatDialog {
    interface Sender { void send(String text, Runnable onOk); }

    private ChatDialog() { }

    static void show(Activity a, String key, String title, String meLabel, String themLabel, Sender sender) {
        LinearLayout l = new LinearLayout(a);
        l.setOrientation(LinearLayout.VERTICAL);
        int p = Ui.dp(a, 16);
        l.setPadding(p, p / 2, p, 0);
        TextView log = new TextView(a);
        log.setTextSize(14);
        log.setTextColor(Ui.TEXT_MAIN);
        log.setLineSpacing(Ui.dp(a, 2), 1.0f);
        log.setPadding(Ui.dp(a, 12), Ui.dp(a, 10), Ui.dp(a, 12), Ui.dp(a, 10));
        ScrollView sv = new ScrollView(a);
        sv.setBackground(Ui.roundBg(Ui.BG_MAIN, Ui.BORDER_SOFT, Ui.dp(a, 1), Ui.dp(a, 12)));
        sv.addView(log);
        LinearLayout.LayoutParams svlp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, Ui.dp(a, 260));
        svlp.setMargins(0, 0, 0, Ui.dp(a, 10));
        l.addView(sv, svlp);

        EditText et = Ui.input(l, "Tulis pesan…", android.text.InputType.TYPE_CLASS_TEXT | android.text.InputType.TYPE_TEXT_FLAG_CAP_SENTENCES);
        et.setFilters(new InputFilter[]{new InputFilter.LengthFilter(150)});

        final int[] shown = {-1};
        final Handler h = new Handler(Looper.getMainLooper());
        final Runnable[] tick = new Runnable[1];
        Runnable refresh = () -> {
            int n = Chat.count(a, key);
            if (n == shown[0]) return;
            shown[0] = n;
            log.setText(Chat.render(a, key, meLabel, themLabel));
            sv.post(() -> sv.fullScroll(ScrollView.FOCUS_DOWN));
        };
        AlertDialog d = new AlertDialog.Builder(a).setTitle(title).setView(l)
                .setPositiveButton("Kirim", null).setNegativeButton("Tutup", null).create();
        d.setOnDismissListener(x -> h.removeCallbacks(tick[0]));
        d.show();
        refresh.run();
        tick[0] = () -> { if (!a.isDestroyed()) { refresh.run(); h.postDelayed(tick[0], 3000); } };
        h.postDelayed(tick[0], 3000);
        d.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> {
            String t = et.getText().toString().trim();
            if (t.isEmpty()) return;
            sender.send(t, () -> a.runOnUiThread(() -> { et.setText(""); refresh.run(); }));
        });
    }
}

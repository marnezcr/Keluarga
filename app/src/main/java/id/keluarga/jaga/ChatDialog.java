package id.keluarga.jaga;

import android.app.Activity;
import android.app.Dialog;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowManager;
import android.widget.LinearLayout;

/** Percakapan orang tua - anak: layar penuh bergaya chat keluarga (lihat ChatPanel). */
final class ChatDialog {
    interface Sender { void send(String text, Runnable onOk); }

    private ChatDialog() { }

    /** meLabel/themLabel tidak dipakai lagi: pembeda kini warna (orang tua teal, anak kuning). */
    static void show(Activity a, String key, String title, String meLabel, String themLabel, Sender sender) {
        Dialog d = new Dialog(a, android.R.style.Theme_Material_Light_NoActionBar);
        LinearLayout root = new LinearLayout(a);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(Ui.BG);
        root.setFitsSystemWindows(true);
        Ui.Header hd = Ui.header(a, title, "Pesan tersimpan di HP ini", d::dismiss);
        root.addView(hd.view, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        ChatPanel panel = new ChatPanel(a, key, key.equals("child"), sender);
        root.addView(panel.view, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
        d.setContentView(root);
        Window w = d.getWindow();
        if (w != null) {
            w.setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT);
            w.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);
            w.setStatusBarColor(Ui.TEAL);
            w.setNavigationBarColor(Ui.TEAL);
        }
        d.setOnDismissListener(x -> panel.stop());
        d.show();
        panel.start();
    }
}

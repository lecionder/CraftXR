package dev.craftxr.launcher;

import android.app.Activity;
import android.graphics.Bitmap;
import android.os.Handler;
import android.os.Looper;
import android.view.View;
import android.view.inputmethod.EditorInfo;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.TextView;

import com.google.android.material.dialog.MaterialAlertDialogBuilder;

import java.io.File;
import java.io.IOException;
import java.util.concurrent.ExecutorService;

import dev.craftxr.core.Log;
import dev.craftxr.core.net.Transport;
import dev.craftxr.minecraft.auth.Account;
import dev.craftxr.minecraft.auth.SkinLookup;

/** Whole-body skin preview (front and back) of the signed-in player, or of any player looked up by name. */
final class SkinDialog {
    private static final String TAG = "Skin";

    private SkinDialog() {}

    static void show(Activity a, Account account, Transport http, File cacheDir, ExecutorService io) {
        View v = a.getLayoutInflater().inflate(R.layout.dialog_skin, null);
        ImageView front = v.findViewById(R.id.skinFront);
        ImageView back = v.findViewById(R.id.skinBack);
        TextView status = v.findViewById(R.id.skinStatus);
        EditText name = v.findViewById(R.id.skinName);
        Handler main = new Handler(Looper.getMainLooper());
        int scale = Math.max(1, Math.round(6 * a.getResources().getDisplayMetrics().density));

        Runnable lookup = () -> {
            String n = name.getText().toString().trim();
            if (!SkinLookup.validName(n)) {
                status.setText(R.string.skin_enter_name);
                return;
            }
            status.setText(a.getString(R.string.skin_looking_up, n));
            io.execute(() -> {
                try {
                    SkinLookup.Skin s = SkinLookup.byName(http, n);
                    if (s == null) {
                        main.post(() -> status.setText(a.getString(R.string.skin_none_for, n)));
                        return;
                    }
                    render(a, main, s.url, s.slim, s.name + (s.slim ? " · slim arms" : ""), cacheDir, scale, front, back, status);
                } catch (IOException | RuntimeException e) {
                    Log.w(TAG, "Skin lookup failed", e);
                    main.post(() -> status.setText(a.getString(R.string.skin_lookup_failed, e.getMessage())));
                }
            });
        };
        v.findViewById(R.id.skinLookup).setOnClickListener(x -> lookup.run());
        name.setOnEditorActionListener((t, id, ev) -> {
            if (id != EditorInfo.IME_ACTION_SEARCH) return false;
            lookup.run();
            return true;
        });

        if (account != null && account.skinUrl != null) {
            status.setText(a.getString(R.string.skin_loading, account.name));
            io.execute(() -> render(a, main, account.skinUrl, account.skinSlim, a.getString(R.string.skin_yours, account.name),
                    cacheDir, scale, front, back, status));
        } else {
            status.setText(account == null
                    ? a.getString(R.string.skin_signed_out)
                    : a.getString(R.string.skin_default, account.name));
        }

        new MaterialAlertDialogBuilder(a)
                .setTitle(R.string.skin_title)
                .setView(v)
                .setPositiveButton(R.string.close, null)
                .show();
    }

    /** Off the main thread: download (cached), render front and back, show them. */
    private static void render(Activity a, Handler main, String url, boolean slim, String caption, File cacheDir, int scale,
                               ImageView front, ImageView back, TextView status) {
        try {
            Bitmap skin = SkinFace.skin(url, cacheDir);
            if (skin == null) {
                main.post(() -> status.setText(R.string.skin_cannot_show));
                return;
            }
            Bitmap f = SkinRender.body(skin, slim, false, scale);
            Bitmap b = SkinRender.body(skin, slim, true, scale);
            main.post(() -> {
                if (a.isFinishing()) return;
                front.setImageBitmap(f);
                back.setImageBitmap(b);
                status.setText(caption);
            });
        } catch (IOException e) {
            Log.w(TAG, "Skin download failed", e);
            main.post(() -> status.setText(a.getString(R.string.skin_download_failed, e.getMessage())));
        }
    }
}

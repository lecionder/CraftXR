package dev.craftxr.launcher;

import android.app.Activity;
import android.content.ActivityNotFoundException;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.net.Uri;
import android.view.LayoutInflater;
import android.view.View;
import android.widget.ImageView;
import android.widget.ProgressBar;
import android.widget.TextView;

import androidx.appcompat.app.AlertDialog;

import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import com.google.zxing.BarcodeFormat;
import com.google.zxing.WriterException;
import com.google.zxing.common.BitMatrix;
import com.google.zxing.qrcode.QRCodeWriter;

import java.util.concurrent.atomic.AtomicBoolean;

import dev.craftxr.minecraft.auth.Account;
import dev.craftxr.minecraft.auth.AuthException;
import dev.craftxr.minecraft.auth.DeviceCode;

/**
 * Device-code sign-in: shows the code, the link and a QR code for a phone. The player can also
 * open the link in the Quest browser. Polling stops when the dialog is dismissed.
 */
final class SignInDialog {
    interface Done { void onSignedIn(Account account); }

    private SignInDialog() {}

    static void show(Activity a, Accounts accounts, Done done) {
        if (!accounts.isConfigured()) {
            ErrorDialogs.show(a, new AuthException(AuthException.Kind.NOT_CONFIGURED, "Sign-in not configured",
                    "This build has no Microsoft app client ID, so it cannot sign in yet.\n\nDeveloper: register an Azure app "
                            + "(personal accounts, public client flows), get it approved for Minecraft by Mojang, then put "
                            + "craftxr.msaClientId=<id> in android/secrets.properties and rebuild. See docs/MICROSOFT_AUTH.md."), null);
            return;
        }
        View v = LayoutInflater.from(a).inflate(R.layout.dialog_sign_in, null);
        TextView code = v.findViewById(R.id.code);
        TextView url = v.findViewById(R.id.url);
        TextView status = v.findViewById(R.id.status);
        ImageView qr = v.findViewById(R.id.qr);
        ProgressBar spin = v.findViewById(R.id.spinner);
        View openBrowser = v.findViewById(R.id.openBrowser);
        View copyCode = v.findViewById(R.id.copyCode);
        openBrowser.setEnabled(false);
        copyCode.setEnabled(false);

        AtomicBoolean cancel = new AtomicBoolean();
        AlertDialog d = new MaterialAlertDialogBuilder(a)
                .setTitle(R.string.sign_in)
                .setView(v)
                .setNegativeButton(R.string.cancel, null)
                .create();
        d.setOnDismissListener(x -> cancel.set(true));

        accounts.signIn(cancel, new Accounts.SignInCallbacks() {
            @Override
            public void onCode(DeviceCode c) {
                code.setText(c.userCode);
                url.setText(c.verificationUri.replaceFirst("^https?://(www\\.)?", ""));
                status.setText(R.string.sign_in_waiting);
                Bitmap b = qr(c.verificationUri, 360);
                if (b != null) qr.setImageBitmap(b);
                openBrowser.setEnabled(true);
                copyCode.setEnabled(true);
                openBrowser.setOnClickListener(x -> {
                    copy(a, c.userCode);
                    try {
                        a.startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(c.verificationUri)));
                    } catch (ActivityNotFoundException e) {
                        status.setText(R.string.no_browser);
                    }
                });
                copyCode.setOnClickListener(x -> {
                    copy(a, c.userCode);
                    status.setText(R.string.code_copied);
                });
            }

            @Override
            public void onSignedIn(Account account) {
                spin.setVisibility(View.GONE);
                if (d.isShowing()) d.dismiss();
                done.onSignedIn(account);
            }

            @Override
            public void onError(Throwable error) {
                spin.setVisibility(View.GONE);
                if (cancel.get()) return; // dismissed by the player
                if (d.isShowing()) d.dismiss();
                ErrorDialogs.show(a, error, () -> show(a, accounts, done));
            }
        });
        d.show();
    }

    private static void copy(Activity a, String text) {
        ClipboardManager cm = a.getSystemService(ClipboardManager.class);
        if (cm != null) cm.setPrimaryClip(ClipData.newPlainText("Microsoft code", text));
    }

    static Bitmap qr(String text, int size) {
        try {
            BitMatrix m = new QRCodeWriter().encode(text, BarcodeFormat.QR_CODE, size, size);
            int[] px = new int[size * size];
            for (int y = 0; y < size; y++) {
                for (int x = 0; x < size; x++) px[y * size + x] = m.get(x, y) ? Color.BLACK : Color.WHITE;
            }
            return Bitmap.createBitmap(px, size, size, Bitmap.Config.ARGB_8888);
        } catch (WriterException | IllegalArgumentException e) {
            return null;
        }
    }
}

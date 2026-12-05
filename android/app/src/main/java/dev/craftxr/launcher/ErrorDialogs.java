package dev.craftxr.launcher;

import android.app.Activity;
import android.content.Intent;

import com.google.android.material.dialog.MaterialAlertDialogBuilder;

import dev.craftxr.core.Log;
import dev.craftxr.core.error.UserError;

/** Consistent error presentation: what happened, what to do, Retry when it can help, and the log. */
final class ErrorDialogs {
    private ErrorDialogs() {}

    static void show(Activity a, Throwable t, Runnable retry) {
        show(a, UserError.from(t), retry);
    }

    static void show(Activity a, UserError e, Runnable retry) {
        if (a.isFinishing() || a.isDestroyed()) return;
        Log.w("ErrorDialog", e.title + ": " + e.message, e.cause);
        MaterialAlertDialogBuilder b = new MaterialAlertDialogBuilder(a)
                .setTitle(e.title)
                .setMessage(e.message)
                .setNeutralButton(R.string.view_log, (d, w) -> a.startActivity(new Intent(a, DiagnosticsActivity.class)));
        if (e.retryable && retry != null) {
            b.setPositiveButton(R.string.retry, (d, w) -> retry.run());
            b.setNegativeButton(R.string.close, null);
        } else {
            b.setPositiveButton(R.string.close, null);
        }
        b.show();
    }
}

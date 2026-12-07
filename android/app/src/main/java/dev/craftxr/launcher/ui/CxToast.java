package dev.craftxr.launcher.ui;

import android.app.Activity;
import android.content.Context;
import android.content.ContextWrapper;
import android.graphics.Rect;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.animation.DecelerateInterpolator;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.annotation.IdRes;
import androidx.annotation.Nullable;
import androidx.annotation.StringRes;

import dev.craftxr.launcher.R;

/**
 * A short message in a glass pill near the bottom of the panel (above an anchor view if given), fading away
 * by itself. One at a time: a new one replaces the one on screen.
 */
public final class CxToast {
    public static final int SHORT = 2200;
    public static final int LONG = 3800;

    private final View any;
    private final CharSequence text;
    private final int duration;
    @IdRes private int anchorId = View.NO_ID;

    private CxToast(View any, CharSequence text, int duration) {
        this.any = any;
        this.text = text;
        this.duration = duration;
    }

    /** @param any any view of the activity */
    public static CxToast make(View any, CharSequence text, int durationMs) {
        return new CxToast(any, text, durationMs);
    }

    public static CxToast make(View any, @StringRes int res, int durationMs) {
        return new CxToast(any, any.getContext().getText(res), durationMs);
    }

    /** Shows the message just above this view (e.g. a footer it must not cover). */
    public CxToast setAnchorView(@IdRes int id) {
        anchorId = id;
        return this;
    }

    public void show() {
        Activity a = activity(any.getContext());
        ViewGroup content = a != null ? a.findViewById(android.R.id.content) : (ViewGroup) any.getRootView();
        if (content == null) return;
        Context c = content.getContext();
        float dp = c.getResources().getDisplayMetrics().density;

        Object old = content.getTag(R.id.cx_toast);
        if (old instanceof View) content.removeView((View) old);

        LinearLayout pill = new LinearLayout(c);
        pill.setGravity(Gravity.CENTER_VERTICAL);
        pill.setBackgroundResource(R.drawable.cx_toast_bg);
        pill.setPadding(Math.round(18 * dp), Math.round(11 * dp), Math.round(22 * dp), Math.round(11 * dp));
        pill.setElevation(12 * dp);
        View dot = new View(c);
        dot.setBackgroundResource(R.drawable.bg_nav_indicator);
        pill.addView(dot, new LinearLayout.LayoutParams(Math.round(8 * dp), Math.round(8 * dp)));
        TextView t = new TextView(c);
        t.setText(text);
        t.setTextColor(c.getColor(R.color.cx_text));
        t.setTextSize(14);
        t.setMaxLines(3);
        LinearLayout.LayoutParams tl = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        tl.setMarginStart(Math.round(12 * dp));
        pill.addView(t, tl);

        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL);
        int bottom = Math.round(28 * dp);
        View anchor = anchorId == View.NO_ID ? null : content.findViewById(anchorId);
        if (anchor != null && anchor.isShown()) {
            Rect r = new Rect();
            anchor.getDrawingRect(r);
            content.offsetDescendantRectToMyCoords(anchor, r);
            bottom = Math.max(bottom, content.getHeight() - r.top + Math.round(12 * dp));
        }
        lp.bottomMargin = bottom;
        lp.leftMargin = lp.rightMargin = Math.round(32 * dp);
        content.addView(pill, lp);
        content.setTag(R.id.cx_toast, pill);

        pill.setAlpha(0f);
        pill.setTranslationY(16 * dp);
        pill.animate().alpha(1f).translationY(0).setDuration(200).setInterpolator(new DecelerateInterpolator()).start();
        pill.postDelayed(() -> pill.animate().alpha(0f).translationY(8 * dp).setDuration(220).withEndAction(() -> {
            content.removeView(pill);
            if (content.getTag(R.id.cx_toast) == pill) content.setTag(R.id.cx_toast, null);
        }).start(), duration);
    }

    @Nullable
    private static Activity activity(Context c) {
        while (c instanceof ContextWrapper) {
            if (c instanceof Activity) return (Activity) c;
            c = ((ContextWrapper) c).getBaseContext();
        }
        return null;
    }
}

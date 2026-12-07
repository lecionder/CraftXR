package dev.craftxr.launcher.ui;

import android.content.Context;
import android.graphics.Color;
import android.graphics.drawable.ColorDrawable;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.PopupWindow;
import android.widget.ScrollView;
import android.widget.TextView;

import androidx.annotation.StringRes;

import dev.craftxr.launcher.R;

/** A small menu in a glass card below (or above) a view. Items are ids + labels; {@link #addDivider} separates groups. */
public final class CxMenu {
    public interface OnItemClick {
        void onItem(int id);
    }

    private final Context c;
    private final View anchor;
    private final float dp;
    private final LinearLayout list;
    private OnItemClick listener;
    private PopupWindow window;

    public CxMenu(Context c, View anchor) {
        this.c = c;
        this.anchor = anchor;
        dp = c.getResources().getDisplayMetrics().density;
        list = new LinearLayout(c);
        list.setOrientation(LinearLayout.VERTICAL);
        int p = Math.round(6 * dp);
        list.setPadding(p, p, p, p);
    }

    public CxMenu add(int id, @StringRes int res) {
        return add(id, c.getText(res));
    }

    public CxMenu add(int id, CharSequence title) {
        return add(id, title, false);
    }

    /** @param danger shown in red (delete, remove) */
    public CxMenu add(int id, CharSequence title, boolean danger) {
        TextView t = new TextView(c);
        t.setText(title);
        t.setTextSize(15);
        t.setTextColor(c.getColor(danger ? R.color.cx_error : R.color.cx_text));
        t.setGravity(Gravity.CENTER_VERTICAL);
        t.setMinHeight(Math.round(44 * dp));
        t.setPadding(Math.round(14 * dp), 0, Math.round(18 * dp), 0);
        t.setBackgroundResource(R.drawable.cx_menu_item);
        t.setClickable(true);
        t.setFocusable(true);
        t.setSingleLine(true);
        t.setOnClickListener(v -> {
            if (window != null) window.dismiss();
            if (listener != null) listener.onItem(id);
        });
        list.addView(t, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        return this;
    }

    public CxMenu addDivider() {
        View d = new View(c);
        d.setBackgroundColor(c.getColor(R.color.cx_stroke));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, Math.max(1, Math.round(dp)));
        lp.setMargins(Math.round(8 * dp), Math.round(5 * dp), Math.round(8 * dp), Math.round(5 * dp));
        list.addView(d, lp);
        return this;
    }

    public CxMenu setOnItemClickListener(OnItemClick l) {
        listener = l;
        return this;
    }

    public void show() {
        ScrollView sv = new ScrollView(c);
        sv.setOverScrollMode(View.OVER_SCROLL_NEVER);
        sv.setBackgroundResource(R.drawable.cx_menu_bg);
        sv.addView(list);
        int minW = Math.round(220 * dp);
        sv.setMinimumWidth(Math.max(minW, anchor.getWidth()));
        window = new PopupWindow(sv, ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, true);
        window.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
        window.setOutsideTouchable(true);
        window.setElevation(16 * dp);
        window.setAnimationStyle(0);
        int maxH = Math.round(c.getResources().getDisplayMetrics().heightPixels * 0.6f);
        sv.measure(View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED), View.MeasureSpec.makeMeasureSpec(maxH, View.MeasureSpec.AT_MOST));
        if (sv.getMeasuredHeight() >= maxH) window.setHeight(maxH);
        window.showAsDropDown(anchor, 0, Math.round(6 * dp), Gravity.START);
        sv.setAlpha(0f);
        sv.setTranslationY(-8 * dp);
        sv.setPivotY(0);
        sv.setScaleY(0.92f);
        sv.animate().alpha(1f).translationY(0).scaleY(1f).setDuration(180).setInterpolator(Motion.EASE).start();
        Motion.enterChildren(list);
    }
}

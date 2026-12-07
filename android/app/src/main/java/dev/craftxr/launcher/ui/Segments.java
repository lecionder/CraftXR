package dev.craftxr.launcher.ui;

import android.content.res.TypedArray;
import android.widget.TextView;

/** Applies a CX.* style's look to an already-created button (groups restyle their children). */
final class Segments {
    private static final int[] ATTRS = {
            android.R.attr.textColor, android.R.attr.minHeight,
            android.R.attr.paddingStart, android.R.attr.paddingEnd,
            android.R.attr.paddingTop, android.R.attr.paddingBottom};

    private Segments() {}

    static void restyle(TextView b, int styleRes) {
        TypedArray a = b.getContext().obtainStyledAttributes(styleRes, new int[]{android.R.attr.background});
        b.setBackground(a.getDrawable(0));
        a.recycle();
        // obtainStyledAttributes needs the attrs sorted; read them one by one instead.
        int[] values = new int[ATTRS.length];
        android.content.res.ColorStateList color = null;
        for (int k = 0; k < ATTRS.length; k++) {
            TypedArray t = b.getContext().obtainStyledAttributes(styleRes, new int[]{ATTRS[k]});
            if (k == 0) color = t.getColorStateList(0);
            else values[k] = t.getDimensionPixelSize(0, -1);
            t.recycle();
        }
        if (color != null) b.setTextColor(color);
        if (values[1] >= 0) b.setMinHeight(values[1]);
        b.setPaddingRelative(
                values[2] >= 0 ? values[2] : b.getPaddingStart(), values[4] >= 0 ? values[4] : b.getPaddingTop(),
                values[3] >= 0 ? values[3] : b.getPaddingEnd(), values[5] >= 0 ? values[5] : b.getPaddingBottom());
    }
}

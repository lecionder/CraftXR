package dev.craftxr.launcher.ui;

import android.content.Context;
import android.util.AttributeSet;
import android.view.View;
import android.view.ViewGroup;

import androidx.annotation.Nullable;

import dev.craftxr.launcher.R;

/** Pill-shaped choices that wrap onto more lines; exactly one selected. Add chips with {@link #addChip}. */
public class CxChips extends ViewGroup {
    private final int gap;
    private int checkedId = View.NO_ID;

    public CxChips(Context c, @Nullable AttributeSet attrs) {
        super(c, attrs);
        gap = Math.round(8 * getResources().getDisplayMetrics().density);
    }

    /** @return the new chip; its id is generated. */
    public CxButton addChip(CharSequence text, Object tag, boolean checked) {
        CxButton b = new CxButton(getContext(), null, 0, R.style.CX_Chip);
        b.setId(View.generateViewId());
        b.setText(text);
        b.setTag(tag);
        b.setCheckable(true);
        b.setOnClickListener(v -> check(v.getId()));
        addView(b, new LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT));
        if (checked || checkedId == View.NO_ID) check(b.getId());
        return b;
    }

    public int getCheckedId() {
        return checkedId;
    }

    @Nullable
    public Object getCheckedTag() {
        View v = checkedId == View.NO_ID ? null : findViewById(checkedId);
        return v == null ? null : v.getTag();
    }

    public void check(int id) {
        boolean changed = checkedId != id && checkedId != View.NO_ID;
        checkedId = id;
        View picked = findViewById(id);
        if (changed && picked != null && isLaidOut()) Motion.pop(picked);
        for (int k = 0; k < getChildCount(); k++) {
            View v = getChildAt(k);
            if (v instanceof CxButton) ((CxButton) v).setChecked(v.getId() == id);
        }
    }

    @Override
    protected void onMeasure(int wSpec, int hSpec) {
        int maxW = MeasureSpec.getMode(wSpec) == MeasureSpec.UNSPECIFIED ? Integer.MAX_VALUE
                : MeasureSpec.getSize(wSpec) - getPaddingLeft() - getPaddingRight();
        int x = 0, y = 0, rowH = 0, widest = 0;
        for (int k = 0; k < getChildCount(); k++) {
            View v = getChildAt(k);
            if (v.getVisibility() == GONE) continue;
            v.measure(MeasureSpec.makeMeasureSpec(maxW, MeasureSpec.AT_MOST), MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED));
            if (x > 0 && x + v.getMeasuredWidth() > maxW) {
                x = 0;
                y += rowH + gap;
                rowH = 0;
            }
            x += v.getMeasuredWidth() + gap;
            widest = Math.max(widest, x - gap);
            rowH = Math.max(rowH, v.getMeasuredHeight());
        }
        int w = MeasureSpec.getMode(wSpec) == MeasureSpec.EXACTLY ? MeasureSpec.getSize(wSpec) : widest + getPaddingLeft() + getPaddingRight();
        setMeasuredDimension(resolveSize(w, wSpec), resolveSize(y + rowH + getPaddingTop() + getPaddingBottom(), hSpec));
    }

    @Override
    protected void onLayout(boolean changed, int l, int t, int r, int b) {
        int maxW = r - l - getPaddingLeft() - getPaddingRight();
        int x = 0, y = 0, rowH = 0;
        for (int k = 0; k < getChildCount(); k++) {
            View v = getChildAt(k);
            if (v.getVisibility() == GONE) continue;
            if (x > 0 && x + v.getMeasuredWidth() > maxW) {
                x = 0;
                y += rowH + gap;
                rowH = 0;
            }
            int left = getPaddingLeft() + x, top = getPaddingTop() + y;
            v.layout(left, top, left + v.getMeasuredWidth(), top + v.getMeasuredHeight());
            x += v.getMeasuredWidth() + gap;
            rowH = Math.max(rowH, v.getMeasuredHeight());
        }
    }
}

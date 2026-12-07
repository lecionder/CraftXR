package dev.craftxr.launcher.ui;

import android.content.Context;
import android.content.res.TypedArray;
import android.util.AttributeSet;
import android.view.View;
import android.widget.LinearLayout;

import androidx.annotation.Nullable;

import java.util.ArrayList;
import java.util.List;

import dev.craftxr.launcher.R;

/**
 * A row of choices in one rounded track, exactly one of them selected (a segmented control). Children are
 * {@link CxButton}s; the group restyles them as segments. {@code app:cxChecked} picks the initial choice.
 */
public class CxSegmented extends LinearLayout {
    public interface OnButtonCheckedListener {
        /** Called for the choice that was left ({@code isChecked} false) and for the new one (true). */
        void onButtonChecked(CxSegmented group, int checkedId, boolean isChecked);
    }

    private final List<OnButtonCheckedListener> listeners = new ArrayList<>();
    private int checkedId = View.NO_ID;
    private final int initial;

    public CxSegmented(Context c, @Nullable AttributeSet attrs) {
        super(c, attrs);
        setOrientation(HORIZONTAL);
        setBackgroundResource(R.drawable.cx_seg_track);
        int p = Math.round(4 * getResources().getDisplayMetrics().density);
        setPadding(p, p, p, p);
        TypedArray a = c.obtainStyledAttributes(attrs, R.styleable.CxSegmented);
        initial = a.getResourceId(R.styleable.CxSegmented_cxChecked, View.NO_ID);
        a.recycle();
    }

    @Override
    public void onViewAdded(View child) {
        super.onViewAdded(child);
        if (!(child instanceof CxButton)) return;
        CxButton b = (CxButton) child;
        Segments.restyle(b, R.style.CX_Segment);
        b.setCheckable(true);
        b.setOnClickListener(v -> check(v.getId()));
    }

    @Override
    protected void onFinishInflate() {
        super.onFinishInflate();
        if (initial != View.NO_ID && checkedId == View.NO_ID) check(initial);
    }

    public void addOnButtonCheckedListener(OnButtonCheckedListener l) {
        listeners.add(l);
    }

    public int getCheckedButtonId() {
        return checkedId;
    }

    /** No choice selected (e.g. a custom mix of settings that matches no preset). Not reported to listeners. */
    public void clearChecked() {
        checkedId = View.NO_ID;
        for (int k = 0; k < getChildCount(); k++) {
            View v = getChildAt(k);
            if (v instanceof CxButton) ((CxButton) v).setChecked(false);
        }
    }

    /** Selects the choice with this id (no-op if it already is). */
    public void check(int id) {
        if (id == checkedId) return;
        int old = checkedId;
        checkedId = id;
        for (int k = 0; k < getChildCount(); k++) {
            View v = getChildAt(k);
            if (v instanceof CxButton) ((CxButton) v).setChecked(v.getId() == id);
        }
        if (old != View.NO_ID) for (OnButtonCheckedListener l : new ArrayList<>(listeners)) l.onButtonChecked(this, old, false);
        if (checkedId == id) for (OnButtonCheckedListener l : new ArrayList<>(listeners)) l.onButtonChecked(this, id, true);
    }
}

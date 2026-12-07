package dev.craftxr.launcher.ui;

import android.animation.ValueAnimator;
import android.content.Context;
import android.content.res.TypedArray;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.Shader;
import android.util.AttributeSet;
import android.view.View;
import android.widget.LinearLayout;

import androidx.annotation.Nullable;

import java.util.ArrayList;
import java.util.List;

import dev.craftxr.launcher.R;

/**
 * A row of choices in one rounded track, exactly one of them selected (a segmented control). Children are
 * {@link CxButton}s; the group restyles them as segments. The selection is a gradient pill that slides (and
 * stretches) from the old choice to the new one. {@code app:cxChecked} picks the initial choice.
 */
public class CxSegmented extends LinearLayout {
    public interface OnButtonCheckedListener {
        /** Called for the choice that was left ({@code isChecked} false) and for the new one (true). */
        void onButtonChecked(CxSegmented group, int checkedId, boolean isChecked);
    }

    private final List<OnButtonCheckedListener> listeners = new ArrayList<>();
    private int checkedId = View.NO_ID;
    private final int initial;
    private final Paint pill = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF shown = new RectF();
    private final RectF from = new RectF();
    private final RectF to = new RectF();
    private final float radius;
    private final int purple, blue;
    @Nullable private ValueAnimator slide;
    private boolean hasShown;

    public CxSegmented(Context c, @Nullable AttributeSet attrs) {
        super(c, attrs);
        setOrientation(HORIZONTAL);
        setBackgroundResource(R.drawable.cx_seg_track);
        float dp = getResources().getDisplayMetrics().density;
        int p = Math.round(4 * dp);
        setPadding(p, p, p, p);
        radius = 12 * dp;
        purple = c.getColor(R.color.cx_purple);
        blue = c.getColor(R.color.cx_blue);
        setWillNotDraw(false);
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
        b.setPressScale(false); // the pill moves instead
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
        moveTo(null);
    }

    /** Selects the choice with this id (no-op if it already is). */
    public void check(int id) {
        if (id == checkedId) return;
        int old = checkedId;
        checkedId = id;
        View target = null;
        for (int k = 0; k < getChildCount(); k++) {
            View v = getChildAt(k);
            if (v instanceof CxButton) ((CxButton) v).setChecked(v.getId() == id);
            if (v.getId() == id) target = v;
        }
        moveTo(target);
        if (old != View.NO_ID) for (OnButtonCheckedListener l : new ArrayList<>(listeners)) l.onButtonChecked(this, old, false);
        if (checkedId == id) for (OnButtonCheckedListener l : new ArrayList<>(listeners)) l.onButtonChecked(this, id, true);
    }

    private void moveTo(@Nullable View target) {
        if (slide != null) slide.cancel();
        if (target == null) {
            hasShown = false;
            invalidate();
            return;
        }
        if (!isLaidOut() || target.getWidth() == 0) {
            requestLayout(); // placed in onLayout
            return;
        }
        to.set(target.getLeft(), target.getTop(), target.getRight(), target.getBottom());
        if (!hasShown) {
            // first selection: grow in place instead of sliding from nowhere
            from.set(to.centerX() - to.width() * 0.35f, to.top, to.centerX() + to.width() * 0.35f, to.bottom);
        } else {
            from.set(shown);
        }
        hasShown = true;
        slide = ValueAnimator.ofFloat(0f, 1f);
        slide.setDuration(260);
        slide.setInterpolator(Motion.EASE);
        boolean right = to.centerX() >= from.centerX();
        slide.addUpdateListener(a -> {
            float t = (float) a.getAnimatedValue();
            // the leading edge runs ahead and the trailing edge follows: a short stretch, like a liquid pill
            float lead = Math.min(1f, t * 1.35f);
            float tl = right ? t : lead, tr = right ? lead : t;
            shown.set(from.left + (to.left - from.left) * tl, to.top, from.right + (to.right - from.right) * tr, to.bottom);
            invalidate();
        });
        slide.start();
    }

    @Override
    protected void onLayout(boolean changed, int l, int t, int r, int b) {
        super.onLayout(changed, l, t, r, b);
        if (slide != null && slide.isRunning()) return;
        View target = checkedId == View.NO_ID ? null : findViewById(checkedId);
        if (target != null && target.getWidth() > 0) {
            shown.set(target.getLeft(), target.getTop(), target.getRight(), target.getBottom());
            hasShown = true;
            invalidate();
        }
    }

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        if (!hasShown || shown.width() <= 0) return;
        pill.setShader(new LinearGradient(shown.left, 0, shown.right, 0, purple, blue, Shader.TileMode.CLAMP));
        canvas.drawRoundRect(shown, radius, radius, pill);
    }
}

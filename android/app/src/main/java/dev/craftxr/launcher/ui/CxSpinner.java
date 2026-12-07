package dev.craftxr.launcher.ui;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.SweepGradient;
import android.util.AttributeSet;
import android.view.View;
import android.view.animation.LinearInterpolator;

import androidx.annotation.Nullable;

import dev.craftxr.launcher.R;

/** "Working on it": a rotating purple→blue arc (replaces the system's indeterminate spinner). */
public class CxSpinner extends View {
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF rect = new RectF();
    private final int purple, blue;
    private float angle;
    @Nullable private ValueAnimator anim;

    public CxSpinner(Context c, @Nullable AttributeSet attrs) {
        super(c, attrs);
        purple = c.getColor(R.color.cx_purple);
        blue = c.getColor(R.color.cx_cyan);
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeCap(Paint.Cap.ROUND);
    }

    @Override
    protected void onMeasure(int w, int h) {
        int d = Math.round(24 * getResources().getDisplayMetrics().density);
        setMeasuredDimension(resolveSize(d, w), resolveSize(d, h));
    }

    @Override
    protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        anim = ValueAnimator.ofFloat(0, 360);
        anim.setDuration(900);
        anim.setRepeatCount(ValueAnimator.INFINITE);
        anim.setInterpolator(new LinearInterpolator());
        anim.addUpdateListener(a -> {
            angle = (float) a.getAnimatedValue();
            if (isShown()) invalidate();
        });
        anim.start();
    }

    @Override
    protected void onDetachedFromWindow() {
        if (anim != null) anim.cancel();
        anim = null;
        super.onDetachedFromWindow();
    }

    @Override
    protected void onDraw(Canvas canvas) {
        float s = Math.min(getWidth(), getHeight());
        float stroke = Math.max(2f, s / 9f);
        paint.setStrokeWidth(stroke);
        float cx = getWidth() / 2f, cy = getHeight() / 2f, r = s / 2f - stroke;
        rect.set(cx - r, cy - r, cx + r, cy + r);
        paint.setShader(new SweepGradient(cx, cy, new int[]{0x008B5CF6, purple, blue}, new float[]{0f, 0.55f, 1f}));
        canvas.save();
        canvas.rotate(angle, cx, cy);
        canvas.drawArc(rect, 0, 300, false, paint);
        canvas.restore();
    }
}

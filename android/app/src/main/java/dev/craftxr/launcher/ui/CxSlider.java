package dev.craftxr.launcher.ui;

import android.content.Context;
import android.content.res.TypedArray;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.Shader;
import android.util.AttributeSet;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewParent;

import androidx.annotation.Nullable;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

import dev.craftxr.launcher.R;

/**
 * CraftXR's slider: a thin rounded track, filled with the purple→blue gradient up to a round knob. While it
 * is dragged a small bubble shows the value. {@code android:valueFrom}, {@code valueTo}, {@code stepSize}.
 */
public class CxSlider extends View {
    public interface OnChangeListener {
        void onValueChange(CxSlider slider, float value, boolean fromUser);
    }

    public interface LabelFormatter {
        String format(float value);
    }

    private final float dp;
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint text = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF rect = new RectF();
    private final List<OnChangeListener> listeners = new ArrayList<>();
    private final int purple, blue, trackOff, focusColor, bubble;
    private float from, to, step, value;
    private boolean dragging;
    private float grow; // 0 idle → 1 dragged
    @Nullable private android.animation.ValueAnimator growAnim;
    @Nullable private LabelFormatter formatter;

    public CxSlider(Context c, @Nullable AttributeSet attrs) {
        super(c, attrs);
        dp = getResources().getDisplayMetrics().density;
        TypedArray a = c.obtainStyledAttributes(attrs, R.styleable.CxSlider);
        from = a.getFloat(R.styleable.CxSlider_android_valueFrom, 0f);
        to = a.getFloat(R.styleable.CxSlider_android_valueTo, 1f);
        step = a.getFloat(R.styleable.CxSlider_android_stepSize, 0f);
        a.recycle();
        value = from;
        purple = c.getColor(R.color.cx_purple);
        blue = c.getColor(R.color.cx_blue);
        trackOff = 0x26FFFFFF;
        focusColor = c.getColor(R.color.cx_blue);
        bubble = c.getColor(R.color.cx_surface_hi);
        text.setColor(c.getColor(R.color.cx_text));
        text.setTextSize(12 * dp);
        text.setTextAlign(Paint.Align.CENTER);
        text.setFakeBoldText(true);
        setFocusable(true);
        setClickable(true);
    }

    public void addOnChangeListener(OnChangeListener l) {
        listeners.add(l);
    }

    public void setLabelFormatter(@Nullable LabelFormatter f) {
        formatter = f;
    }

    public float getValue() {
        return value;
    }

    public float getValueFrom() {
        return from;
    }

    public float getValueTo() {
        return to;
    }

    public void setValueFrom(float v) {
        from = v;
        setValue(value);
    }

    public void setValueTo(float v) {
        to = v;
        setValue(value);
    }

    public void setStepSize(float s) {
        step = s;
        setValue(value);
    }

    public void setValue(float v) {
        set(v, false);
    }

    private void set(float v, boolean fromUser) {
        float lo = Math.min(from, to), hi = Math.max(from, to);
        v = Math.max(lo, Math.min(hi, v));
        if (step > 0) v = from + Math.round((v - from) / step) * step;
        v = Math.round(v * 10000f) / 10000f; // no 0.15000001
        v = Math.max(lo, Math.min(hi, v));
        if (v == value) return;
        value = v;
        invalidate();
        for (OnChangeListener l : new ArrayList<>(listeners)) l.onValueChange(this, v, fromUser);
    }

    private float fraction() {
        return to == from ? 0 : (value - from) / (to - from);
    }

    private float trackLeft() {
        return getPaddingLeft() + 12 * dp;
    }

    private float trackRight() {
        return getWidth() - getPaddingRight() - 12 * dp;
    }

    @Override
    protected void onMeasure(int w, int h) {
        int height = Math.round(52 * dp) + getPaddingTop() + getPaddingBottom();
        setMeasuredDimension(getDefaultSize(getSuggestedMinimumWidth(), w), resolveSize(height, h));
    }

    @Override
    protected void onDraw(Canvas canvas) {
        float l = trackLeft(), r = trackRight();
        float cy = getPaddingTop() + 32 * dp;
        float th = 6 * dp;
        float x = l + (r - l) * fraction();
        boolean enabled = isEnabled();

        paint.setShader(null);
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(trackOff);
        rect.set(l, cy - th / 2, r, cy + th / 2);
        canvas.drawRoundRect(rect, th / 2, th / 2, paint);
        paint.setShader(new LinearGradient(l, 0, r, 0, purple, blue, Shader.TileMode.CLAMP));
        paint.setAlpha(enabled ? 255 : 90);
        rect.set(l, cy - th / 2, Math.max(l + th, x), cy + th / 2);
        canvas.drawRoundRect(rect, th / 2, th / 2, paint);
        paint.setShader(null);
        paint.setAlpha(255);

        // halo while hovered / dragged / focused
        boolean active = dragging || isHovered() || isFocused();
        if (active && enabled) {
            paint.setColor(isFocused() && !dragging ? (focusColor & 0x00FFFFFF) | 0x55000000 : 0x338B5CF6);
            canvas.drawCircle(x, cy, (15 + 5 * grow) * dp, paint);
        }
        paint.setColor(enabled ? 0xFFFFFFFF : 0xFF62627A);
        canvas.drawCircle(x, cy, (9 + 2.5f * grow) * dp, paint);
        paint.setColor(purple);
        canvas.drawCircle(x, cy, 4 * dp, paint);

        if (grow > 0.05f) {
            text.setAlpha(Math.round(255 * grow));
            String label = formatter != null ? formatter.format(value) : plain(value);
            float w = Math.max(34 * dp, text.measureText(label) + 16 * dp);
            float bx = Math.max(w / 2, Math.min(getWidth() - w / 2, x));
            float lift = (1 - grow) * 6 * dp;
            rect.set(bx - w / 2, cy - 34 * dp + lift, bx + w / 2, cy - 14 * dp + lift);
            paint.setColor(bubble);
            paint.setAlpha(Math.round(255 * grow));
            canvas.drawRoundRect(rect, 10 * dp, 10 * dp, paint);
            canvas.drawText(label, bx, rect.centerY() - (text.descent() + text.ascent()) / 2, text);
        }
    }

    private void animateGrow(float target) {
        if (growAnim != null) growAnim.cancel();
        growAnim = android.animation.ValueAnimator.ofFloat(grow, target);
        growAnim.setDuration(target > grow ? 140 : 220);
        growAnim.setInterpolator(Motion.EASE);
        growAnim.addUpdateListener(a -> {
            grow = (float) a.getAnimatedValue();
            invalidate();
        });
        growAnim.start();
    }

    private static String plain(float v) {
        return v == Math.rint(v) ? String.valueOf((long) v) : String.format(Locale.ROOT, "%.2f", v);
    }

    private void setFromX(float px) {
        float l = trackLeft(), r = trackRight();
        float f = r <= l ? 0 : Math.max(0, Math.min(1, (px - l) / (r - l)));
        set(from + (to - from) * f, true);
    }

    @Override
    public boolean onTouchEvent(MotionEvent e) {
        if (!isEnabled()) return false;
        switch (e.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                ViewParent p = getParent();
                if (p != null) p.requestDisallowInterceptTouchEvent(true);
                dragging = true;
                setPressed(true);
                animateGrow(1f);
                setFromX(e.getX());
                invalidate();
                return true;
            case MotionEvent.ACTION_MOVE:
                setFromX(e.getX());
                return true;
            case MotionEvent.ACTION_UP:
                setFromX(e.getX());
                performClick();
                // fall through
            case MotionEvent.ACTION_CANCEL:
                dragging = false;
                setPressed(false);
                animateGrow(0f);
                invalidate();
                return true;
            default:
                return super.onTouchEvent(e);
        }
    }

    @Override
    public boolean performClick() {
        return super.performClick();
    }

    @Override
    public boolean onHoverEvent(MotionEvent e) {
        boolean r = super.onHoverEvent(e);
        invalidate();
        return r;
    }

    @Override
    public boolean onKeyDown(int keyCode, KeyEvent e) {
        float s = step > 0 ? step : (to - from) / 20f;
        if (keyCode == KeyEvent.KEYCODE_DPAD_LEFT) {
            set(value - s, true);
            return true;
        }
        if (keyCode == KeyEvent.KEYCODE_DPAD_RIGHT) {
            set(value + s, true);
            return true;
        }
        return super.onKeyDown(keyCode, e);
    }

    @Override
    protected void onFocusChanged(boolean gainFocus, int direction, @Nullable android.graphics.Rect previous) {
        super.onFocusChanged(gainFocus, direction, previous);
        invalidate();
    }

    @Override
    public CharSequence getAccessibilityClassName() {
        return android.widget.SeekBar.class.getName();
    }
}

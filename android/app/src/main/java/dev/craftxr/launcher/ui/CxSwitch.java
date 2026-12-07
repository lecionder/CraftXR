package dev.craftxr.launcher.ui;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.Shader;
import android.util.AttributeSet;
import android.view.Gravity;
import android.widget.CompoundButton;

import androidx.annotation.Nullable;

import dev.craftxr.launcher.R;

/**
 * CraftXR's on/off switch: its label on the left, a gradient pill on the right whose knob slides across.
 * The whole row is the touch target (Quest pointers are not precise).
 */
public class CxSwitch extends CompoundButton {
    private final float dp;
    private final float trackW, trackH, gap;
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF rect = new RectF();
    private final int purple, blue, off, offStroke, knobOff, focus;
    private float pos; // 0 = off, 1 = on
    private float lift; // 0 = idle, 1 = hovered or pressed
    @Nullable private ValueAnimator anim, liftAnim;

    public CxSwitch(Context c) {
        this(c, null);
    }

    public CxSwitch(Context c, @Nullable AttributeSet attrs) {
        super(c, attrs);
        dp = getResources().getDisplayMetrics().density;
        trackW = 46 * dp;
        trackH = 26 * dp;
        gap = 16 * dp;
        purple = c.getColor(R.color.cx_purple);
        blue = c.getColor(R.color.cx_blue);
        off = 0x1FFFFFFF;
        offStroke = c.getColor(R.color.cx_stroke);
        knobOff = c.getColor(R.color.cx_text_dim);
        focus = c.getColor(R.color.cx_blue);
        setButtonDrawable(null);
        setBackgroundResource(R.drawable.cx_surface_focus);
        setClickable(true);
        setFocusable(true);
        setGravity(Gravity.CENTER_VERTICAL | Gravity.START);
        setMinHeight(Math.round(48 * dp));
        if (getTextColors() == null || attrs == null) setTextColor(c.getColor(R.color.cx_text));
        int p = Math.round(4 * dp);
        setPaddingRelative(getPaddingStart(), Math.max(getPaddingTop(), p), getPaddingEnd(), Math.max(getPaddingBottom(), p));
        pos = isChecked() ? 1 : 0;
    }

    @Override
    public int getCompoundPaddingRight() {
        return super.getCompoundPaddingRight() + Math.round(trackW + gap);
    }

    @Override
    public void setChecked(boolean on) {
        boolean was = isChecked();
        super.setChecked(on);
        if (was == on) return;
        float target = on ? 1 : 0;
        if (anim != null) anim.cancel();
        if (!isLaidOut() || dp == 0) {
            pos = target;
            invalidate();
            return;
        }
        anim = ValueAnimator.ofFloat(pos, target);
        anim.setDuration(220);
        anim.setInterpolator(Motion.EASE);
        anim.addUpdateListener(a -> {
            pos = (float) a.getAnimatedValue();
            invalidate();
        });
        anim.start();
    }

    @Override
    protected void drawableStateChanged() {
        super.drawableStateChanged();
        float target = isEnabled() && (isPressed() || isHovered()) ? 1f : 0f;
        if (dp == 0 || target == lift && liftAnim == null) return;
        if (liftAnim != null) liftAnim.cancel();
        liftAnim = ValueAnimator.ofFloat(lift, target);
        liftAnim.setDuration(140);
        liftAnim.addUpdateListener(a -> {
            lift = (float) a.getAnimatedValue();
            invalidate();
        });
        liftAnim.start();
    }

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        float right = getWidth() - super.getCompoundPaddingRight();
        float left = right - trackW;
        float top = (getHeight() - trackH) / 2f;
        rect.set(left, top, right, top + trackH);
        float r = trackH / 2f;
        boolean enabled = isEnabled();

        // track: off colour fading into the gradient as the knob moves
        paint.setShader(null);
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(off);
        canvas.drawRoundRect(rect, r, r, paint);
        if (pos > 0) {
            paint.setShader(new LinearGradient(left, 0, right, 0, purple, blue, Shader.TileMode.CLAMP));
            paint.setAlpha(Math.round(255 * pos * (enabled ? 1f : 0.4f)));
            canvas.drawRoundRect(rect, r, r, paint);
            paint.setShader(null);
            paint.setAlpha(255);
        }
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth((isFocused() ? 2 : 1) * dp);
        paint.setColor(isFocused() ? focus : pos >= 1 ? 0x00000000 : offStroke);
        canvas.drawRoundRect(rect, r, r, paint);

        // knob
        float knobR = trackH / 2f - 4 * dp + lift * 1.5f * dp;
        float cx = left + r + (trackW - 2 * r) * pos;
        // while travelling the knob stretches along the track (fastest in the middle)
        float stretch = (float) Math.sin(Math.PI * pos) * 5 * dp * (anim != null && anim.isRunning() ? 1f : 0f);
        paint.setStyle(Paint.Style.FILL);
        if (lift > 0 && enabled) {
            paint.setColor((int) (0x30 * lift) << 24 | 0xFFFFFF);
            canvas.drawCircle(cx, top + r, knobR + 5 * dp * lift, paint);
        }
        int knob = blend(knobOff, 0xFFFFFFFF, pos);
        paint.setColor(enabled ? knob : (knob & 0x00FFFFFF) | 0x66000000);
        rect.set(cx - knobR - stretch / 2, top + r - knobR, cx + knobR + stretch / 2, top + r + knobR);
        canvas.drawRoundRect(rect, knobR, knobR, paint);
    }

    private static int blend(int a, int b, float t) {
        int ar = (a >> 16) & 0xFF, ag = (a >> 8) & 0xFF, ab = a & 0xFF;
        int br = (b >> 16) & 0xFF, bg = (b >> 8) & 0xFF, bb = b & 0xFF;
        return 0xFF000000 | Math.round(ar + (br - ar) * t) << 16 | Math.round(ag + (bg - ag) * t) << 8 | Math.round(ab + (bb - ab) * t);
    }

    @Override
    public CharSequence getAccessibilityClassName() {
        return android.widget.Switch.class.getName();
    }
}

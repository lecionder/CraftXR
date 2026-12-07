package dev.craftxr.launcher.ui;

import android.content.Context;
import android.content.res.ColorStateList;
import android.content.res.TypedArray;
import android.graphics.Canvas;
import android.graphics.drawable.Drawable;
import android.util.AttributeSet;
import android.view.Gravity;
import android.widget.Checkable;
import android.widget.TextView;

import androidx.annotation.DrawableRes;
import androidx.annotation.Nullable;

import dev.craftxr.launcher.R;

/**
 * CraftXR's button: a text view styled by {@code CX.*Button} (or {@code CX.Segment}/{@code CX.Chip} inside a
 * group), with an optional icon drawn right before the centred text, and a checked state for groups.
 */
@android.annotation.SuppressLint("AppCompatCustomView") // CraftXR draws its own look; no AppCompat tinting wanted
public class CxButton extends TextView implements Checkable {
    private static final int[] CHECKED = {android.R.attr.state_checked};

    private boolean checked;
    private boolean checkable;
    @Nullable private Drawable icon;
    @Nullable private ColorStateList iconTint;
    private int iconSize;
    private boolean pressScale = true;

    public CxButton(Context c) {
        this(c, null);
    }

    public CxButton(Context c, @Nullable AttributeSet attrs) {
        this(c, attrs, 0, R.style.CX_GhostButton);
    }

    public CxButton(Context c, @Nullable AttributeSet attrs, int defStyleAttr, int defStyleRes) {
        super(c, attrs, defStyleAttr, defStyleRes);
        TypedArray a = c.obtainStyledAttributes(attrs, R.styleable.CxButton, defStyleAttr, defStyleRes);
        iconTint = a.getColorStateList(R.styleable.CxButton_cxIconTint);
        iconSize = a.getDimensionPixelSize(R.styleable.CxButton_cxIconSize, Math.round(20 * getResources().getDisplayMetrics().density));
        int res = a.getResourceId(R.styleable.CxButton_cxIcon, 0);
        a.recycle();
        if (res != 0) setIconResource(res);
    }

    /** A button styled for code-built screens: {@code R.style.CX_PrimaryButton}, {@code CX_TextButton}... */
    public static CxButton create(Context c, int styleRes, CharSequence text) {
        CxButton b = new CxButton(c, null, 0, styleRes);
        b.setText(text);
        return b;
    }

    public void setIconResource(@DrawableRes int res) {
        setIcon(res == 0 ? null : getContext().getDrawable(res));
    }

    public void setIcon(@Nullable Drawable d) {
        icon = d == null ? null : d.mutate();
        if (icon != null && iconTint != null) icon.setTintList(iconTint);
        if (icon != null) icon.setBounds(0, 0, iconSize, iconSize);
        requestLayout();
        invalidate();
    }

    private int iconSpace() {
        return icon == null ? 0 : iconSize + Math.max(getCompoundDrawablePadding(), Math.round(10 * getResources().getDisplayMetrics().density));
    }

    @Override
    protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
        super.onMeasure(widthMeasureSpec, heightMeasureSpec);
        if (icon != null && MeasureSpec.getMode(widthMeasureSpec) != MeasureSpec.EXACTLY) {
            int w = getMeasuredWidth() + iconSpace();
            if (MeasureSpec.getMode(widthMeasureSpec) == MeasureSpec.AT_MOST) w = Math.min(w, MeasureSpec.getSize(widthMeasureSpec));
            setMeasuredDimension(w, getMeasuredHeight());
        }
    }

    @Override
    protected void onDraw(Canvas canvas) {
        if (icon == null) {
            super.onDraw(canvas);
            return;
        }
        // Icon + text centred together (the text itself is centred by gravity, so shift it by half the icon).
        int space = iconSpace();
        float textW = getText().length() == 0 ? 0 : getPaint().measureText(getText().toString());
        float total = space + textW;
        int innerW = getWidth() - getPaddingLeft() - getPaddingRight();
        float start = (getGravity() & Gravity.HORIZONTAL_GRAVITY_MASK) == Gravity.START
                || (getGravity() & Gravity.HORIZONTAL_GRAVITY_MASK) == Gravity.LEFT
                ? getPaddingLeft() : getPaddingLeft() + (innerW - total) / 2f;
        icon.setState(getDrawableState());
        canvas.save();
        canvas.translate(start + getScrollX(), (getHeight() - iconSize) / 2f);
        icon.draw(canvas);
        canvas.restore();
        canvas.save();
        canvas.translate(space / 2f, 0);
        super.onDraw(canvas);
        canvas.restore();
    }

    /** Off for buttons whose group animates the selection itself (segments). */
    public void setPressScale(boolean on) {
        pressScale = on;
        if (!on) {
            animate().cancel();
            setScaleX(1f);
            setScaleY(1f);
        }
    }

    @Override
    protected void drawableStateChanged() {
        super.drawableStateChanged();
        if (pressScale && isEnabled()) Motion.press(this, isPressed(), isHovered());
    }

    // ---- Checkable (used by CxSegmented and CxChips) ----

    public void setCheckable(boolean on) {
        checkable = on;
    }

    @Override
    public void setChecked(boolean on) {
        if (checked == on) return;
        checked = on;
        refreshDrawableState();
    }

    @Override
    public boolean isChecked() {
        return checked;
    }

    @Override
    public void toggle() {
        setChecked(!checked);
    }

    @Override
    protected int[] onCreateDrawableState(int extraSpace) {
        int[] s = super.onCreateDrawableState(extraSpace + 1);
        if (checked) mergeDrawableStates(s, CHECKED);
        return s;
    }

    @Override
    public void onInitializeAccessibilityNodeInfo(android.view.accessibility.AccessibilityNodeInfo info) {
        super.onInitializeAccessibilityNodeInfo(info);
        info.setClassName(android.widget.Button.class.getName());
        if (checkable) {
            info.setCheckable(true);
            info.setChecked(checked);
        }
    }
}

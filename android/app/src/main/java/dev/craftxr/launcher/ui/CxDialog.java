package dev.craftxr.launcher.ui;

import android.app.Dialog;
import android.content.Context;
import android.content.DialogInterface;
import android.util.DisplayMetrics;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowManager;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import androidx.annotation.Nullable;
import androidx.annotation.StringRes;

import dev.craftxr.launcher.R;

/**
 * CraftXR's dialog: a frameless window holding a dark glass card with a title, a message or a custom view, and
 * up to three buttons (neutral on the left; cancel and the main action on the right). Built with
 * {@link Builder}, which mirrors the usual alert-dialog builder. A button closes the dialog after its listener
 * runs; replace its click listener via {@link #getButton} to keep the dialog open (validation).
 */
public class CxDialog extends Dialog {
    public static final int BUTTON_POSITIVE = DialogInterface.BUTTON_POSITIVE;
    public static final int BUTTON_NEGATIVE = DialogInterface.BUTTON_NEGATIVE;
    public static final int BUTTON_NEUTRAL = DialogInterface.BUTTON_NEUTRAL;

    private final View card;
    private boolean closing;
    private CxButton positive, negative, neutral;

    private CxDialog(Context c, View content, View card) {
        super(c, R.style.CX_DialogWindow);
        this.card = card;
        requestWindowFeature(Window.FEATURE_NO_TITLE);
        setContentView(content);
    }

    /** The button for {@link #BUTTON_POSITIVE}, {@link #BUTTON_NEGATIVE} or {@link #BUTTON_NEUTRAL} (null if unset). */
    @Nullable
    public CxButton getButton(int which) {
        switch (which) {
            case BUTTON_POSITIVE: return positive;
            case BUTTON_NEGATIVE: return negative;
            case BUTTON_NEUTRAL: return neutral;
            default: return null;
        }
    }

    /** Closes with a short fade-and-shrink instead of vanishing. */
    @Override
    public void dismiss() {
        if (closing) return;
        if (!isShowing() || !card.isAttachedToWindow()) {
            super.dismiss();
            return;
        }
        closing = true;
        card.animate().cancel();
        card.animate().alpha(0f).scaleX(0.96f).scaleY(0.96f).setDuration(130).setInterpolator(Motion.EASE)
                .withEndAction(this::reallyDismiss).start();
    }

    private void reallyDismiss() {
        try {
            super.dismiss();
        } catch (IllegalArgumentException ignored) {
            // the activity went away meanwhile
        }
        closing = false;
    }

    @Override
    protected void onStart() {
        super.onStart();
        Window w = getWindow();
        if (w != null) {
            DisplayMetrics m = getContext().getResources().getDisplayMetrics();
            int width = Math.min(Math.round(600 * m.density), m.widthPixels - Math.round(48 * m.density));
            w.setLayout(width, ViewGroup.LayoutParams.WRAP_CONTENT);
            w.setGravity(Gravity.CENTER);
            w.addFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND);
        }
        card.setAlpha(0f);
        card.setScaleX(0.92f);
        card.setScaleY(0.92f);
        card.setTranslationY(12 * getContext().getResources().getDisplayMetrics().density);
        card.animate().alpha(1f).scaleX(1f).scaleY(1f).translationY(0f).setDuration(220).setInterpolator(Motion.EASE).start();
    }

    public static class Builder {
        private final Context c;
        private CharSequence title, message;
        private View view;
        private CharSequence posText, negText, neuText;
        private OnClickListener posL, negL, neuL;
        private boolean cancelable = true;
        private boolean danger;
        private OnDismissListener onDismiss;
        private OnCancelListener onCancel;

        public Builder(Context c) {
            this.c = c;
        }

        public Builder setTitle(@StringRes int res) {
            return setTitle(c.getText(res));
        }

        public Builder setTitle(CharSequence t) {
            title = t;
            return this;
        }

        public Builder setMessage(@StringRes int res) {
            return setMessage(c.getText(res));
        }

        public Builder setMessage(CharSequence m) {
            message = m;
            return this;
        }

        public Builder setView(View v) {
            view = v;
            return this;
        }

        public Builder setPositiveButton(@StringRes int res, @Nullable OnClickListener l) {
            return setPositiveButton(c.getText(res), l);
        }

        public Builder setPositiveButton(CharSequence text, @Nullable OnClickListener l) {
            posText = text;
            posL = l;
            return this;
        }

        public Builder setNegativeButton(@StringRes int res, @Nullable OnClickListener l) {
            return setNegativeButton(c.getText(res), l);
        }

        public Builder setNegativeButton(CharSequence text, @Nullable OnClickListener l) {
            negText = text;
            negL = l;
            return this;
        }

        public Builder setNeutralButton(@StringRes int res, @Nullable OnClickListener l) {
            return setNeutralButton(c.getText(res), l);
        }

        public Builder setNeutralButton(CharSequence text, @Nullable OnClickListener l) {
            neuText = text;
            neuL = l;
            return this;
        }

        /** The main action deletes or removes something: shown in red. */
        public Builder setDestructive(boolean on) {
            danger = on;
            return this;
        }

        public Builder setCancelable(boolean on) {
            cancelable = on;
            return this;
        }

        public Builder setOnDismissListener(@Nullable OnDismissListener l) {
            onDismiss = l;
            return this;
        }

        public Builder setOnCancelListener(@Nullable OnCancelListener l) {
            onCancel = l;
            return this;
        }

        public CxDialog create() {
            float dp = c.getResources().getDisplayMetrics().density;
            FrameLayout root = new FrameLayout(c);
            LinearLayout card = new LinearLayout(c);
            card.setOrientation(LinearLayout.VERTICAL);
            card.setBackgroundResource(R.drawable.cx_dialog_bg);
            card.setPadding(0, px(dp, 22), 0, px(dp, 16));
            root.addView(card, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

            // accent bar + title
            if (title != null) {
                LinearLayout head = new LinearLayout(c);
                head.setGravity(Gravity.CENTER_VERTICAL);
                head.setPadding(px(dp, 24), 0, px(dp, 24), 0);
                View bar = new View(c);
                bar.setBackgroundResource(R.drawable.bg_nav_indicator);
                head.addView(bar, new LinearLayout.LayoutParams(px(dp, 4), px(dp, 22)));
                TextView t = new TextView(c);
                t.setTextAppearance(R.style.CX_Title);
                t.setText(title);
                LinearLayout.LayoutParams tl = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
                tl.setMarginStart(px(dp, 12));
                head.addView(t, tl);
                card.addView(head);
            }
            if (message != null) {
                ScrollView sv = scroll(c);
                TextView m = new TextView(c);
                m.setTextAppearance(R.style.CX_Body);
                m.setTextSize(15);
                m.setLineSpacing(0, 1.15f);
                m.setText(message);
                m.setTextIsSelectable(false);
                m.setPadding(px(dp, 24), px(dp, title != null ? 14 : 0), px(dp, 24), px(dp, 4));
                sv.addView(m);
                card.addView(sv, weighted());
            }
            if (view != null) {
                if (view.getParent() instanceof ViewGroup) ((ViewGroup) view.getParent()).removeView(view);
                View body = view;
                if (!(view instanceof ScrollView) && !(view instanceof androidx.recyclerview.widget.RecyclerView)) {
                    ScrollView sv = scroll(c);
                    sv.addView(view);
                    body = sv;
                }
                body.setPadding(body.getPaddingLeft(), Math.max(body.getPaddingTop(), px(dp, 8)), body.getPaddingRight(), body.getPaddingBottom());
                card.addView(body, weighted());
            }

            LinearLayout buttons = new LinearLayout(c);
            buttons.setGravity(Gravity.CENTER_VERTICAL);
            buttons.setPadding(px(dp, 18), px(dp, 16), px(dp, 18), 0);
            CxDialog d = new CxDialog(c, root, card);
            if (neuText != null) {
                d.neutral = button(c, R.style.CX_TextButton, neuText, d, neuL, BUTTON_NEUTRAL);
                buttons.addView(d.neutral);
            }
            buttons.addView(new View(c), new LinearLayout.LayoutParams(0, 1, 1f));
            if (negText != null) {
                d.negative = button(c, R.style.CX_GhostButton, negText, d, negL, BUTTON_NEGATIVE);
                buttons.addView(d.negative);
            }
            if (posText != null) {
                d.positive = button(c, danger ? R.style.CX_DangerButton : R.style.CX_PrimaryButton, posText, d, posL, BUTTON_POSITIVE);
                LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                lp.setMarginStart(px(dp, 10));
                buttons.addView(d.positive, lp);
            }
            if (neuText != null || negText != null || posText != null) card.addView(buttons);

            d.setCancelable(cancelable);
            d.setCanceledOnTouchOutside(cancelable);
            if (onDismiss != null) d.setOnDismissListener(onDismiss);
            if (onCancel != null) d.setOnCancelListener(onCancel);
            return d;
        }

        public CxDialog show() {
            CxDialog d = create();
            d.show();
            if (d.positive != null) d.positive.requestFocus();
            return d;
        }

        private static CxButton button(Context c, int style, CharSequence text, CxDialog d, @Nullable OnClickListener l, int which) {
            CxButton b = CxButton.create(c, style, text);
            b.setOnClickListener(v -> {
                if (l != null) l.onClick(d, which);
                d.dismiss();
            });
            return b;
        }

        private static ScrollView scroll(Context c) {
            ScrollView sv = new ScrollView(c);
            sv.setOverScrollMode(View.OVER_SCROLL_NEVER);
            sv.setFillViewport(false);
            sv.setScrollbarFadingEnabled(true);
            return sv;
        }

        private static LinearLayout.LayoutParams weighted() {
            // weight lets a long body shrink to fit the screen (then it scrolls) while keeping the buttons visible
            return new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        }

        private static int px(float dp, int v) {
            return Math.round(v * dp);
        }
    }
}

package dev.craftxr.launcher.ui;

import android.animation.ObjectAnimator;
import android.view.View;
import android.view.ViewGroup;
import android.view.animation.AlphaAnimation;
import android.view.animation.AnimationSet;
import android.view.animation.Interpolator;
import android.view.animation.LayoutAnimationController;
import android.view.animation.TranslateAnimation;
import android.view.animation.OvershootInterpolator;
import android.view.animation.PathInterpolator;

/**
 * CraftXR's motion vocabulary, so every screen moves the same way: short (≤ 260 ms), ease-out, nothing that
 * loops while idle. Android's global animator scale (and "remove animations") applies to all of it.
 */
public final class Motion {
    /** Material-like "emphasized decelerate": quick start, soft landing. */
    public static final Interpolator EASE = new PathInterpolator(0.2f, 0f, 0f, 1f);
    public static final Interpolator POP = new OvershootInterpolator(1.6f);

    private Motion() {}

    /** A view (or list row) arriving: fades in while sliding up a little. {@code index} staggers rows. */
    public static void enter(View v, int index) {
        float dp = v.getResources().getDisplayMetrics().density;
        v.animate().cancel();
        v.setAlpha(0f);
        v.setTranslationY(10 * dp);
        v.animate().alpha(1f).translationY(0f).setStartDelay(Math.min(index, 10) * 28L)
                .setDuration(240).setInterpolator(EASE).start();
    }

    /** Every child of a container arriving one after another. */
    public static void enterChildren(ViewGroup g) {
        for (int k = 0; k < g.getChildCount(); k++) enter(g.getChildAt(k), k);
    }

    /** Content replaced in place (a tab switched): a quick fade-and-rise of the new content. */
    public static void swap(View v) {
        float dp = v.getResources().getDisplayMetrics().density;
        v.animate().cancel();
        v.setAlpha(0f);
        v.setTranslationY(6 * dp);
        v.animate().alpha(1f).translationY(0f).setStartDelay(0).setDuration(200).setInterpolator(EASE).start();
    }

    /** "Something happened here": a short bounce in size. */
    public static void pop(View v) {
        v.animate().cancel();
        v.setScaleX(0.9f);
        v.setScaleY(0.9f);
        v.animate().scaleX(1f).scaleY(1f).setStartDelay(0).setDuration(260).setInterpolator(POP).start();
    }

    /** "No": a little side-to-side shake (invalid input). */
    public static void shake(View v) {
        float dp = v.getResources().getDisplayMetrics().density;
        ObjectAnimator a = ObjectAnimator.ofFloat(v, View.TRANSLATION_X, 0, 9 * dp, -7 * dp, 5 * dp, -3 * dp, 0);
        a.setDuration(320);
        a.start();
    }

    /** Pressed / hovered feedback for anything clickable. */
    public static void press(View v, boolean pressed, boolean hovered) {
        float s = pressed ? 0.95f : hovered ? 1.03f : 1f;
        if (v.getScaleX() == s) return;
        v.animate().scaleX(s).scaleY(s).setStartDelay(0).setDuration(pressed ? 70 : 160).setInterpolator(EASE).start();
    }

    /** For a RecyclerView/ListView: rows fade and rise one after another whenever {@code scheduleLayoutAnimation()} runs. */
    public static LayoutAnimationController listIn(View list) {
        float dp = list.getResources().getDisplayMetrics().density;
        AnimationSet set = new AnimationSet(true);
        set.addAnimation(new AlphaAnimation(0f, 1f));
        set.addAnimation(new TranslateAnimation(0, 0, 10 * dp, 0));
        set.setDuration(240);
        set.setInterpolator(EASE);
        LayoutAnimationController c = new LayoutAnimationController(set, 0.12f);
        c.setOrder(LayoutAnimationController.ORDER_NORMAL);
        return c;
    }
}

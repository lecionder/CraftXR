package dev.craftxr.launcher;

import android.app.Activity;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.animation.DecelerateInterpolator;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import dev.craftxr.launcher.ui.CxButton;

/**
 * The first-launch guide: three short pages over the launcher (what CraftXR is; account and first install; playing
 * in VR). Shown once (LauncherConfig.onboardingDone), again from Settings. Back / Skip / Next, dots for the page.
 */
final class GuidePane {
    interface Host {
        boolean signedIn();

        void signIn();

        void done();
    }

    private static final int[] ICONS = {R.drawable.ic_logo, R.drawable.ic_nav_account, R.drawable.ic_nav_cube};
    private static final int[] TITLES = {R.string.guide1_title, R.string.guide2_title, R.string.guide3_title};
    private static final int[][] POINTS = {
            {R.string.guide1_a, R.string.guide1_b, R.string.guide1_c},
            {R.string.guide2_a, R.string.guide2_b, R.string.guide2_c},
            {R.string.guide3_a, R.string.guide3_b, R.string.guide3_c, R.string.guide3_d}};

    private final Activity a;
    private final View overlay;
    private final Host host;
    private final float dp;
    private int page;

    GuidePane(Activity a, View overlay, Host host) {
        this.a = a;
        this.overlay = overlay;
        this.host = host;
        dp = a.getResources().getDisplayMetrics().density;
        overlay.findViewById(R.id.guideSkip).setOnClickListener(v -> finish());
        overlay.findViewById(R.id.guideBack).setOnClickListener(v -> go(page - 1, -1));
        overlay.findViewById(R.id.guideNext).setOnClickListener(v -> {
            if (page == TITLES.length - 1) finish();
            else go(page + 1, 1);
        });
    }

    boolean isShowing() {
        return overlay.getVisibility() == View.VISIBLE;
    }

    void show() {
        page = 0;
        render();
        overlay.setAlpha(0f);
        overlay.setVisibility(View.VISIBLE);
        overlay.animate().alpha(1f).setDuration(260).start();
        overlay.findViewById(R.id.guideNext).requestFocus();
    }

    /** Back key: previous page, or close on the first. */
    void back() {
        if (page > 0) go(page - 1, -1);
        else finish();
    }

    private void finish() {
        overlay.animate().alpha(0f).setDuration(200).withEndAction(() -> overlay.setVisibility(View.GONE)).start();
        host.done();
    }

    private void go(int to, int dir) {
        if (to < 0 || to >= TITLES.length) return;
        page = to;
        View card = overlay.findViewById(R.id.guideBody);
        card.animate().cancel();
        card.setAlpha(0f);
        card.setTranslationX(24 * dp * dir);
        render();
        card.animate().alpha(1f).translationX(0).setDuration(220).setInterpolator(new DecelerateInterpolator()).start();
    }

    private void render() {
        ((ImageView) overlay.findViewById(R.id.guideIcon)).setImageResource(ICONS[page]);
        ((TextView) overlay.findViewById(R.id.guideStep)).setText(a.getString(R.string.guide_step, page + 1, TITLES.length));
        ((TextView) overlay.findViewById(R.id.guideTitle)).setText(TITLES[page]);
        LinearLayout body = overlay.findViewById(R.id.guideBody);
        body.removeAllViews();
        int n = 1;
        for (int res : POINTS[page]) body.addView(point(n++, a.getText(res)));
        if (page == 1 && !host.signedIn()) {
            CxButton sign = CxButton.create(a, R.style.CX_GhostButton, a.getString(R.string.sign_in));
            sign.setOnClickListener(v -> host.signIn());
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            lp.topMargin = Math.round(14 * dp);
            lp.setMarginStart(Math.round(44 * dp));
            body.addView(sign, lp);
        }
        overlay.findViewById(R.id.guideBack).setVisibility(page == 0 ? View.INVISIBLE : View.VISIBLE);
        ((TextView) overlay.findViewById(R.id.guideNext)).setText(page == TITLES.length - 1 ? R.string.guide_start : R.string.guide_next);
        overlay.findViewById(R.id.guideSkip).setVisibility(page == TITLES.length - 1 ? View.INVISIBLE : View.VISIBLE);
        LinearLayout dots = overlay.findViewById(R.id.guideDots);
        dots.removeAllViews();
        for (int k = 0; k < TITLES.length; k++) {
            View d = new View(a);
            d.setBackgroundResource(k == page ? R.drawable.bg_nav_indicator : R.drawable.dot);
            if (k != page) d.setAlpha(0.3f);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(Math.round((k == page ? 22 : 8) * dp), Math.round(8 * dp));
            lp.setMarginEnd(Math.round(6 * dp));
            dots.addView(d, lp);
        }
    }

    /** "1" in a small round badge, then the text. */
    private View point(int n, CharSequence text) {
        LinearLayout row = new LinearLayout(a);
        row.setGravity(Gravity.TOP);
        TextView num = new TextView(a);
        num.setText(String.valueOf(n));
        num.setGravity(Gravity.CENTER);
        num.setTextColor(a.getColor(R.color.cx_text));
        num.setTextSize(13);
        num.setBackgroundResource(R.drawable.bg_avatar);
        row.addView(num, new LinearLayout.LayoutParams(Math.round(28 * dp), Math.round(28 * dp)));
        TextView t = new TextView(a);
        t.setTextAppearance(R.style.CX_Body);
        t.setTextSize(15);
        t.setLineSpacing(0, 1.15f);
        t.setText(text);
        LinearLayout.LayoutParams tl = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        tl.setMarginStart(Math.round(16 * dp));
        tl.topMargin = Math.round(3 * dp);
        row.addView(t, tl);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = Math.round(12 * dp);
        row.setLayoutParams(lp);
        return row;
    }
}

package dev.craftxr.launcher.ui;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.Shader;
import android.util.AttributeSet;
import android.view.View;

import androidx.annotation.Nullable;
import androidx.core.content.ContextCompat;

import java.util.ArrayList;
import java.util.List;

import dev.craftxr.launcher.R;

/**
 * A small latency chart: one point per ping, a purple→blue line with a soft fill, red ticks where the server did
 * not answer, and a dotted line for the player count. Draws itself in from left to right when data arrives.
 */
public final class CxPingChart extends View {
    private final Paint line = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint down = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint players = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint grid = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint text = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path path = new Path();
    private final Path area = new Path();
    private final Path playersPath = new Path();
    private int[] ms = new int[0];
    private int[] online = new int[0];
    private float reveal = 1f;
    private final float dp;

    public CxPingChart(Context c) {
        this(c, null);
    }

    public CxPingChart(Context c, @Nullable AttributeSet attrs) {
        super(c, attrs);
        dp = getResources().getDisplayMetrics().density;
        line.setStyle(Paint.Style.STROKE);
        line.setStrokeWidth(2.2f * dp);
        line.setStrokeCap(Paint.Cap.ROUND);
        line.setStrokeJoin(Paint.Join.ROUND);
        down.setColor(ContextCompat.getColor(c, R.color.cx_error));
        down.setStrokeWidth(2f * dp);
        players.setStyle(Paint.Style.STROKE);
        players.setStrokeWidth(1.4f * dp);
        players.setColor(ContextCompat.getColor(c, R.color.cx_ok));
        players.setPathEffect(new android.graphics.DashPathEffect(new float[]{3 * dp, 3 * dp}, 0));
        grid.setColor(0x22FFFFFF);
        grid.setStrokeWidth(dp);
        text.setColor(ContextCompat.getColor(c, R.color.cx_text_faint));
        text.setTextSize(10 * dp);
    }

    /** @param pingMs one value per sample, -1 = no answer; @param playersOnline same length */
    public void setData(List<Integer> pingMs, List<Integer> playersOnline) {
        ms = toArray(pingMs);
        online = toArray(playersOnline);
        ValueAnimator a = ValueAnimator.ofFloat(0f, 1f);
        a.setDuration(520);
        a.setInterpolator(Motion.EASE);
        a.addUpdateListener(v -> {
            reveal = (float) v.getAnimatedValue();
            invalidate();
        });
        a.start();
    }

    private static int[] toArray(List<Integer> l) {
        int[] out = new int[l == null ? 0 : l.size()];
        for (int k = 0; k < out.length; k++) out[k] = l.get(k);
        return out;
    }

    @Override
    protected void onSizeChanged(int w, int h, int ow, int oh) {
        line.setShader(new LinearGradient(0, 0, w, 0, ContextCompat.getColor(getContext(), R.color.cx_purple),
                ContextCompat.getColor(getContext(), R.color.cx_blue), Shader.TileMode.CLAMP));
        fill.setShader(new LinearGradient(0, 0, 0, h, 0x558B5CF6, 0x003B82F6, Shader.TileMode.CLAMP));
    }

    @Override
    protected void onDraw(Canvas c) {
        float w = getWidth(), h = getHeight();
        float top = 14 * dp, bottom = h - 4 * dp;
        for (int k = 0; k < 3; k++) {
            float y = top + (bottom - top) * k / 2f;
            c.drawLine(0, y, w, y, grid);
        }
        int n = ms.length;
        if (n == 0) return;
        int maxMs = 50;
        int maxPlayers = 1;
        for (int k = 0; k < n; k++) {
            maxMs = Math.max(maxMs, ms[k]);
            if (k < online.length) maxPlayers = Math.max(maxPlayers, online[k]);
        }
        maxMs = (int) (Math.ceil(maxMs / 50.0) * 50);
        c.drawText(maxMs + " ms", 0, 10 * dp, text);
        float step = n == 1 ? 0 : w / (n - 1);
        int shown = Math.max(1, Math.round(n * reveal));
        path.reset();
        area.reset();
        playersPath.reset();
        boolean open = false, pOpen = false;
        float lastX = 0;
        for (int k = 0; k < shown; k++) {
            float x = n == 1 ? w / 2 : k * step;
            if (ms[k] < 0) {
                c.drawLine(x, bottom, x, bottom - 8 * dp, down);
                if (open) {
                    area.lineTo(lastX, bottom);
                    area.close();
                }
                open = false;
                pOpen = false;
                continue;
            }
            float y = bottom - (bottom - top) * ms[k] / (float) maxMs;
            if (!open) {
                path.moveTo(x, y);
                area.moveTo(x, bottom);
                area.lineTo(x, y);
                open = true;
            } else {
                path.lineTo(x, y);
                area.lineTo(x, y);
            }
            lastX = x;
            if (k < online.length) {
                float py = bottom - (bottom - top) * online[k] / (float) maxPlayers;
                if (!pOpen) playersPath.moveTo(x, py);
                else playersPath.lineTo(x, py);
                pOpen = true;
            }
        }
        if (open) {
            area.lineTo(lastX, bottom);
            area.close();
        }
        c.drawPath(area, fill);
        c.drawPath(playersPath, players);
        c.drawPath(path, line);
    }
}

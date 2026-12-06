package dev.craftxr.launcher;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.Rect;

/**
 * Flat front/back view of a whole player from a skin texture (standard skin layout: base parts plus the
 * second "jacket/sleeve/pants/hat" layer on 64x64 skins; 64x32 legacy skins mirror the right limbs).
 * The figure is 16x32 skin pixels, drawn with nearest-neighbour scaling.
 */
final class SkinRender {
    private SkinRender() {}

    static Bitmap body(Bitmap skin, boolean slim, boolean back, int scale) {
        int arm = slim ? 3 : 4;
        Bitmap out = Bitmap.createBitmap(16 * scale, 32 * scale, Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(out);
        Paint p = new Paint();
        p.setFilterBitmap(false);
        boolean modern = skin.getHeight() == 64;

        // Head + hat
        part(c, p, skin, back ? 24 : 8, 8, 8, 8, 4, 0, scale, false);
        part(c, p, skin, back ? 56 : 40, 8, 8, 8, 4, 0, scale, false);
        // Body + jacket
        part(c, p, skin, back ? 32 : 20, 20, 8, 12, 4, 8, scale, false);
        if (modern) part(c, p, skin, back ? 32 : 20, 36, 8, 12, 4, 8, scale, false);

        // From the front the player's right limbs are on the viewer's left; from behind, on the right.
        int rightArmX = back ? 12 : 4 - arm;
        int leftArmX = back ? 4 - arm : 12;
        int rightLegX = back ? 8 : 4;
        int leftLegX = back ? 4 : 8;

        int rArmU = back ? 48 + arm : 44;
        part(c, p, skin, rArmU, 20, arm, 12, rightArmX, 8, scale, false);
        if (modern) part(c, p, skin, rArmU, 36, arm, 12, rightArmX, 8, scale, false);
        part(c, p, skin, back ? 12 : 4, 20, 4, 12, rightLegX, 20, scale, false);
        if (modern) part(c, p, skin, back ? 12 : 4, 36, 4, 12, rightLegX, 20, scale, false);

        if (modern) {
            int lArmU = back ? 40 + arm : 36;
            part(c, p, skin, lArmU, 52, arm, 12, leftArmX, 8, scale, false);
            part(c, p, skin, lArmU + 16, 52, arm, 12, leftArmX, 8, scale, false);
            part(c, p, skin, back ? 28 : 20, 52, 4, 12, leftLegX, 20, scale, false);
            part(c, p, skin, back ? 12 : 4, 52, 4, 12, leftLegX, 20, scale, false);
        } else {
            part(c, p, skin, rArmU, 20, arm, 12, leftArmX, 8, scale, true);
            part(c, p, skin, back ? 12 : 4, 20, 4, 12, leftLegX, 20, scale, true);
        }
        return out;
    }

    private static void part(Canvas c, Paint p, Bitmap skin, int u, int v, int w, int h, int x, int y, int scale, boolean mirror) {
        Rect src = new Rect(u, v, u + w, v + h);
        Rect dst = new Rect(x * scale, y * scale, (x + w) * scale, (y + h) * scale);
        if (!mirror) {
            c.drawBitmap(skin, src, dst, p);
            return;
        }
        c.save();
        Matrix m = new Matrix();
        m.setScale(-1, 1, (dst.left + dst.right) / 2f, 0);
        c.concat(m);
        c.drawBitmap(skin, src, dst, p);
        c.restore();
    }
}

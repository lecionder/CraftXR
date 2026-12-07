package dev.craftxr.tools;

import net.minecraft.class_1921;
import net.minecraft.class_2960;
import net.minecraft.class_327;
import net.minecraft.class_4588;
import net.minecraft.class_4597;

import org.joml.Matrix4f;

/**
 * Flat shapes for panels drawn in the world (wrist panel, camera): rectangles, textured rectangles and text, in a
 * matrix whose units are "panel pixels" (+x right, +y down, like GUI code). Both faces are emitted, so culling
 * never hides a panel seen at an angle.
 *
 * <p>Stacking: all of these layers are translucent, and Minecraft sorts a translucent batch back to front by each
 * quad's centre (distance to the eye) when it is flushed ({@code VertexConsumerProvider.Immediate}). Two shapes that
 * overlap in one batch are therefore drawn in whichever order that sort picks, and for shapes sharing a centre (a
 * rim behind a card) it changes with every tiny head movement and differs between the eyes: a flashing panel. So a
 * shape that must be on top of another goes into a later batch (flush the buffers in between), and shapes inside
 * one batch never overlap.</p>
 */
final class Draw {
    static final int LIGHT = 0xF000F0;

    private Draw() {}

    static void rect(Matrix4f m, class_4597 buffers, float x0, float y0, float x1, float y1, int argb, boolean onTop) {
        class_4588 v = buffers.getBuffer(onTop ? class_1921.method_49046() : class_1921.method_49045());
        quad(v, m, x0, y0, x1, y1, argb, false, 0, 0, 0, 0);
    }

    /** A rectangle with rounded-looking corners (corner squares left out, a 1-step bevel). */
    static void card(Matrix4f m, class_4597 buffers, float x0, float y0, float x1, float y1, float r, int argb, boolean onTop) {
        rect(m, buffers, x0 + r, y0, x1 - r, y1, argb, onTop);
        rect(m, buffers, x0, y0 + r, x0 + r, y1 - r, argb, onTop);
        rect(m, buffers, x1 - r, y0 + r, x1, y1 - r, argb, onTop);
        float h = r * 0.45f;
        rect(m, buffers, x0 + h, y0 + h, x0 + r, y0 + r, argb, onTop);
        rect(m, buffers, x1 - r, y0 + h, x1 - h, y0 + r, argb, onTop);
        rect(m, buffers, x0 + h, y1 - r, x0 + r, y1 - h, argb, onTop);
        rect(m, buffers, x1 - r, y1 - r, x1 - h, y1 - h, argb, onTop);
    }

    /** A texture (u/v 0..1, {@code flipV} for GL framebuffers whose rows start at the bottom). */
    static void image(Matrix4f m, class_4597 buffers, class_2960 texture, float x0, float y0, float x1, float y1,
                      boolean flipV, boolean mirrorU, boolean onTop) {
        class_4588 v = buffers.getBuffer(onTop ? class_1921.method_23030(texture) : class_1921.method_23028(texture));
        float u0 = mirrorU ? 1 : 0, u1 = mirrorU ? 0 : 1;
        float vTop = flipV ? 1 : 0, vBottom = flipV ? 0 : 1;
        quad(v, m, x0, y0, x1, y1, 0xFFFFFFFF, true, u0, vTop, u1, vBottom);
    }

    private static void quad(class_4588 v, Matrix4f m, float x0, float y0, float x1, float y1, int argb, boolean tex,
                             float u0, float v0, float u1, float v1) {
        // front
        vert(v, m, x0, y0, argb, tex, u0, v0);
        vert(v, m, x0, y1, argb, tex, u0, v1);
        vert(v, m, x1, y1, argb, tex, u1, v1);
        vert(v, m, x1, y0, argb, tex, u1, v0);
        // back
        vert(v, m, x1, y0, argb, tex, u1, v0);
        vert(v, m, x1, y1, argb, tex, u1, v1);
        vert(v, m, x0, y1, argb, tex, u0, v1);
        vert(v, m, x0, y0, argb, tex, u0, v0);
    }

    private static void vert(class_4588 v, Matrix4f m, float x, float y, int argb, boolean tex, float u, float vv) {
        class_4588 c = v.method_22918(m, x, y, 0f).method_39415(argb);
        if (tex) c = c.method_22913(u, vv);
        c.method_60803(LIGHT);
    }

    /** Text centred at {@code cx} (one face; callers draw the back with a mirrored matrix if needed). */
    static void textCentered(Matrix4f m, class_4597 buffers, class_327 font, String s, float cx, float y, int argb, boolean onTop) {
        font.method_27521(s, cx - font.method_1727(s) / 2f, y, argb, false, m, buffers,
                onTop ? class_327.class_6415.field_33994 : class_327.class_6415.field_33995, 0, LIGHT);
    }

    static void text(Matrix4f m, class_4597 buffers, class_327 font, String s, float x, float y, int argb, boolean onTop) {
        font.method_27521(s, x, y, argb, false, m, buffers,
                onTop ? class_327.class_6415.field_33994 : class_327.class_6415.field_33995, 0, LIGHT);
    }
}

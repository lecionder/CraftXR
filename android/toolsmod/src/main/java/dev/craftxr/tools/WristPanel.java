package dev.craftxr.tools;

import net.minecraft.class_243;
import net.minecraft.class_310;
import net.minecraft.class_327;
import net.minecraft.class_4184;
import net.minecraft.class_4587;
import net.minecraft.class_4597;
import net.minecraft.class_746;

import org.joml.Matrix4f;
import org.joml.Quaternionfc;
import org.joml.Vector3f;
import org.vivecraft.api.client.VRClientAPI;
import org.vivecraft.api.data.VRBodyPartData;
import org.vivecraft.api.data.VRPose;

import java.time.LocalTime;

/**
 * VR only: turn the off hand's back towards your face (like checking a watch) and a small panel appears above the
 * wrist: real time, the world's day and time, position and facing. It fades in with the angle, faces the eye, and
 * is drawn in the world after it (so blocks in front still hide it). Off with CraftXR Menu → "Wrist panel".
 * Uses Vivecraft's public API (org.vivecraft.api); without Vivecraft it does nothing.
 */
public final class WristPanel {
    private static final int LIGHT = 0xF000F0; // full bright
    /** Metres per font pixel at world scale 1 (a line is ~2 cm). */
    private static final float SCALE = 0.0022f;
    private static boolean broken;

    private WristPanel() {}

    public static void render(class_4184 camera, Matrix4f positionMatrix) {
        if (broken) return;
        try {
            draw(camera, positionMatrix);
        } catch (LinkageError | RuntimeException e) {
            broken = true; // no Vivecraft, or an API change: stay out of the way
            CraftXRTools.log("Wrist panel off: " + e);
        }
    }

    private static void draw(class_4184 camera, Matrix4f positionMatrix) {
        class_310 mc = class_310.method_1551();
        class_746 player = mc.field_1724;
        if (player == null || mc.field_1687 == null || mc.field_1690.field_1842 || !Prefs.get().wristPanel) return;
        VRClientAPI vr = VRClientAPI.instance();
        if (vr == null || !vr.isVRActive()) return;
        VRPose pose = vr.getWorldRenderPose();
        if (pose == null) return;
        VRBodyPartData hand = pose.getOffHand();
        VRBodyPartData head = pose.getHead();
        if (hand == null || head == null) return;
        float s = vr.getWorldScale();

        Quaternionfc rot = hand.getRotation();
        Vector3f up = rot.transform(0f, 1f, 0f, new Vector3f());
        Vector3f back = rot.transform(0f, 0f, 1f, new Vector3f()); // towards the wrist (controllers point along -Z)
        class_243 hp = hand.getPos();
        double px = hp.field_1352 + (back.x * 0.09f + up.x * 0.05f) * s;
        double py = hp.field_1351 + (back.y * 0.09f + up.y * 0.05f) * s;
        double pz = hp.field_1350 + (back.z * 0.09f + up.z * 0.05f) * s;

        class_243 eye = head.getPos();
        double dx = eye.field_1352 - px, dy = eye.field_1351 - py, dz = eye.field_1350 - pz;
        double dist = Math.sqrt(dx * dx + dy * dy + dz * dz);
        if (dist < 1e-4 || dist > 0.9 * s) return;
        double facing = (up.x * dx + up.y * dy + up.z * dz) / dist; // 1 = back of the hand straight at the eye
        if (facing < 0.5) return;
        int alpha = (int) Math.round(Math.min(1.0, (facing - 0.5) / 0.25) * 255);
        if (alpha < 8) return;

        boolean tr = CraftXRTools.turkish(mc);
        long t = mc.field_1687.method_8532();
        long ticks = Math.floorMod(t, 24000L);
        int hour = (int) ((ticks / 1000 + 6) % 24);
        int minute = (int) (ticks % 1000 * 60 / 1000);
        LocalTime now = LocalTime.now();
        String[] lines = {
                String.format("%02d:%02d", now.getHour(), now.getMinute()),
                (tr ? "Gün " : "Day ") + (t / 24000L) + "  ·  " + String.format("%02d:%02d", hour, minute),
                player.method_31477() + ", " + player.method_31478() + ", " + player.method_31479(),
                Hud.facing(tr, player.method_36454())};

        class_327 font = mc.field_1772;
        class_243 cam = camera.method_19326();
        class_4587 m = new class_4587();
        m.method_34425(positionMatrix);
        m.method_22904(px - cam.field_1352, py - cam.field_1351, pz - cam.field_1350);
        m.method_22907(camera.method_23767()); // face the eye, like name tags
        float k = SCALE * s;
        m.method_22905(k, -k, k);
        class_4597.class_4598 buffers = mc.method_22940().method_23000();
        int width = 0;
        for (String l : lines) width = Math.max(width, font.method_1727(l));
        int bg = (Math.min(alpha, 200) << 24) | 0x140F24;
        float y = -lines.length * 10 / 2f;
        for (int i = 0; i < lines.length; i++) {
            String l = lines[i];
            int color = (alpha << 24) | (i == 0 ? 0xFFFFFF : i == 1 ? 0xC4B5FD : 0xD0D0E0);
            // pad every line to the same width so the backgrounds form one card
            float x = -width / 2f;
            Matrix4f mat = m.method_23760().method_23761();
            font.method_27521(pad(font, l, width), x, y, color, false, mat, buffers, class_327.class_6415.field_33993, bg, LIGHT);
            y += 10;
        }
        buffers.method_22993();
    }

    /** The line centred in {@code width} pixels with spaces (backgrounds of all lines then line up). */
    private static String pad(class_327 font, String l, int width) {
        int space = Math.max(1, font.method_1727(" "));
        int missing = Math.max(0, width - font.method_1727(l));
        int left = missing / 2 / space;
        int right = (missing - left * space) / space;
        StringBuilder sb = new StringBuilder(l.length() + left + right);
        for (int i = 0; i < left; i++) sb.append(' ');
        sb.append(l);
        for (int i = 0; i < right; i++) sb.append(' ');
        return sb.toString();
    }
}

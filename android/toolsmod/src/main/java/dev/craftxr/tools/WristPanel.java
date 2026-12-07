package dev.craftxr.tools;

import net.minecraft.class_243;
import net.minecraft.class_310;
import net.minecraft.class_327;
import net.minecraft.class_4184;
import net.minecraft.class_4587;
import net.minecraft.class_4597;
import net.minecraft.class_746;

import org.joml.Matrix4f;
import org.joml.Quaternionf;
import org.joml.Quaternionfc;
import org.joml.Vector3f;
import org.vivecraft.api.client.VRClientAPI;
import org.vivecraft.api.data.VRBodyPartData;
import org.vivecraft.api.data.VRPose;

import java.time.LocalTime;

/**
 * VR only: a small watch strapped to the off-hand wrist. Turn the back of that hand towards your face and it fades
 * in: real time, frame rate (green / amber / red against the headset's refresh rate) and battery, the world's day,
 * time and facing, and your position. It is fixed to the controller like a real watch (no turning towards the eye),
 * hidden while a menu or the inventory is open, and drawn in the world (blocks in front still hide it). Off with CraftXR Menu → "Wrist panel".
 * Uses Vivecraft's public API (org.vivecraft.api); without Vivecraft it does nothing.
 */
public final class WristPanel {
    private static final int LIGHT = 0xF000F0; // full bright
    /** Metres per font pixel at world scale 1: a line is ~9 mm, the panel about watch-strap sized. */
    private static final float SCALE = 0.0011f;
    /**
     * Where a watch sits, from the controller's origin (metres): on the back of the wrist, just behind the hand and
     * just off the skin. Vivecraft's own wrist HUD (hotbar) hangs further up the forearm, so they do not overlap.
     */
    private static final float WRIST_BACK = 0.075f, WRIST_OUT = 0.042f;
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
        if (mc.field_1755 != null) return; // menus / inventory open: stay out of the way
        VRClientAPI vr = VRClientAPI.instance();
        if (vr == null || !vr.isVRActive()) return;
        VRPose pose = vr.getWorldRenderPose();
        if (pose == null) return;
        VRBodyPartData hand = pose.getOffHand();
        VRBodyPartData head = pose.getHead();
        if (hand == null || head == null) return;
        float s = vr.getWorldScale();

        // Controller axes (OpenVR): +X = right, +Y = top (thumb side), +Z = towards the wrist. The back of the hand
        // faces -X on the left hand and +X on the right one: that is where the watch face looks.
        boolean leftWrist = !vr.isLeftHanded();
        float outSign = leftWrist ? -1f : 1f;
        Quaternionfc rot = hand.getRotation();
        Vector3f up = rot.transform(outSign, 0f, 0f, new Vector3f()); // the face normal
        Vector3f back = rot.transform(0f, 0f, 1f, new Vector3f());
        class_243 hp = hand.getPos();
        double px = hp.field_1352 + (back.x * WRIST_BACK + up.x * WRIST_OUT) * s;
        double py = hp.field_1351 + (back.y * WRIST_BACK + up.y * WRIST_OUT) * s;
        double pz = hp.field_1350 + (back.z * WRIST_BACK + up.z * WRIST_OUT) * s;

        class_243 eye = head.getPos();
        double dx = eye.field_1352 - px, dy = eye.field_1351 - py, dz = eye.field_1350 - pz;
        double dist = Math.sqrt(dx * dx + dy * dy + dz * dz);
        double facing = dist < 1e-4 ? 0 : (up.x * dx + up.y * dy + up.z * dz) / dist; // 1 = face straight at the eye
        trace(dist / s, facing);
        if (dist < 1e-4 || dist > 0.8 * s) return;
        if (facing < 0.35) return;
        int alpha = (int) Math.round(Math.min(1.0, (facing - 0.35) / 0.25) * 255);
        if (alpha < 8) return;

        boolean tr = CraftXRTools.turkish(mc);
        long t = mc.field_1687.method_8532();
        long ticks = Math.floorMod(t, 24000L);
        int hour = (int) ((ticks / 1000 + 6) % 24);
        int minute = (int) (ticks % 1000 * 60 / 1000);
        LocalTime now = LocalTime.now();
        int fps = mc.method_47599();
        readDevice();
        String status = fps + " FPS" + (battery >= 0 ? "  " + (tr ? "%" + battery : battery + "%") + (charging ? "+" : "") : "");
        String clock = String.format("%02d:%02d", now.getHour(), now.getMinute());
        String line1 = colourCode(statusColor(fps)) + status;
        String line2 = (tr ? "Gün " : "Day ") + (t / 24000L) + " · " + String.format("%02d:%02d", hour, minute)
                + " · " + Hud.facing(tr, player.method_36454());

        class_327 font = mc.field_1772;
        class_243 cam = camera.method_19326();
        class_4587 m = new class_4587();
        m.method_34425(positionMatrix);
        m.method_22904(px - cam.field_1352, py - cam.field_1351, pz - cam.field_1350);
        // Strapped to the wrist like a watch: follows the controller exactly instead of turning to the eye.
        m.method_22907(new Quaternionf(rot));
        // Turned to read like a watch when the back of the wrist faces you: text runs towards the hand on the left
        // wrist (towards the elbow on the right one), its top points to the little-finger side (away from you).
        double[] local = leftWrist
                ? CameraRig.fromBasis(new double[]{0, 0, -1}, new double[]{0, -1, 0}, new double[]{-1, 0, 0})
                : CameraRig.fromBasis(new double[]{0, 0, 1}, new double[]{0, -1, 0}, new double[]{1, 0, 0});
        m.method_22907(new Quaternionf((float) local[0], (float) local[1], (float) local[2], (float) local[3]));
        float k = SCALE * s;
        class_4597.class_4598 buffers = mc.method_22940().method_23000();
        int w = Math.max(font.method_1727(clock) * 2, Math.max(font.method_1727(line1), font.method_1727(line2))) + 14;
        int h = 46;
        int a8 = Math.min(alpha, 235);
        // Both faces (text is culled from behind), drawn over the arm model so the watch stays readable.
        for (int side = 0; side < 2; side++) {
            m.method_22903();
            if (side == 1) m.method_22907(new Quaternionf(0f, 1f, 0f, 0f)); // 180° about the panel's up axis
            m.method_22905(k, -k, k);
            m.method_22904(-w / 2.0, -h / 2.0, 0);
            Matrix4f mat = m.method_23760().method_23761();
            Draw.card(mat, buffers, -1.5f, -1.5f, w + 1.5f, h + 1.5f, 5, (a8 << 24) | 0x8B5CF6, true); // purple rim
            Draw.card(mat, buffers, 0, 0, w, h, 4, (a8 << 24) | 0x120E1E, true);
            m.method_22903();
            m.method_22904(w / 2.0, 4, 0);
            m.method_22905(2f, 2f, 1f);
            Draw.textCentered(m.method_23760().method_23761(), buffers, font, clock, 0, 0, (alpha << 24) | 0xFFFFFF, true);
            m.method_22909();
            Draw.textCentered(mat, buffers, font, line1, w / 2f, 24, (alpha << 24) | 0xFFFFFF, true);
            Draw.textCentered(mat, buffers, font, line2, w / 2f, 34, (alpha << 24) | 0xC4B5FD, true);
            m.method_22909();
        }
        buffers.method_22993();
    }

    private static long traceAt, traceUntil;

    /** For the first minutes of a session, every 10 s: where the watch is relative to the eye (game log). */
    private static void trace(double distMetres, double facing) {
        long now = System.currentTimeMillis();
        if (traceUntil == 0) traceUntil = now + 180_000;
        if (now > traceUntil || now - traceAt < 10_000) return;
        traceAt = now;
        CraftXRTools.log(String.format(java.util.Locale.ROOT, "wrist panel: eye %.2f m away, facing %.2f (shows above 0.35)", distMetres, facing));
    }

    private static int battery = -1;
    private static boolean charging;
    private static int refreshHz;
    private static long deviceReadAt;

    /** Battery from {@code config/craftxr-device.txt} (written by the launcher's game service), every 10 s. */
    private static void readDevice() {
        long now = System.currentTimeMillis();
        if (now - deviceReadAt < 10_000) return;
        deviceReadAt = now;
        try {
            java.nio.file.Path p = java.nio.file.Paths.get("config", "craftxr-device.txt");
            if (!java.nio.file.Files.isRegularFile(p)) return;
            for (String l : java.nio.file.Files.readAllLines(p, java.nio.charset.StandardCharsets.UTF_8)) {
                if (l.startsWith("battery=")) battery = Integer.parseInt(l.substring(8).trim());
                else if (l.startsWith("charging=")) charging = l.endsWith("1");
                else if (l.startsWith("refresh=")) refreshHz = Integer.parseInt(l.substring(8).trim());
            }
        } catch (java.io.IOException | RuntimeException e) {
            battery = -1;
        }
    }

    private static String colourCode(int rgb) {
        return rgb == 0x34D399 ? "§a" : rgb == 0xFBBF24 ? "§e" : "§c";
    }

    /** Green when the frame rate keeps up with the display, amber when it lags, red when it is far below; red too on low battery. */
    private static int statusColor(int fps) {
        if (battery >= 0 && battery <= 15 && !charging) return 0xF87171;
        int target = refreshHz > 0 ? refreshHz : 72;
        if (fps >= target * 0.9) return 0x34D399;
        if (fps >= target * 0.7) return 0xFBBF24;
        return 0xF87171;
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

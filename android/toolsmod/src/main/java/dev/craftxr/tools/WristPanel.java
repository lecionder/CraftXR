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
 * VR only: a watch on the off-hand wrist. Look at it and it fades in: real time, frame rate (green / amber / red
 * against the headset's refresh rate) and battery, the world's day, time and facing. It is rigid on the arm like a real
 * watch, hidden while a menu or the inventory is open. Off with CraftXR Menu → "Wrist panel".
 * Uses Vivecraft's public API (org.vivecraft.api); without Vivecraft it does nothing.
 *
 * <p>Where it sits is worked out from the arm Vivecraft draws, so there is nothing to set up. Its first-person arm
 * (ItemInHandRendererVRMixin: the vanilla arm cuboid scaled by 0.4 and turned to lie along the controller) is a box in
 * the controller's frame: 10 cm wide (7.5 cm with slim skins), 10 cm deep, from the controller's origin 30 cm back
 * towards the elbow (+Z). Its outer side (-X on the left hand) is the back of the wrist; its top (+Y) is the thumb side,
 * which is what faces you when you raise a controller to look at your wrist, and where Vivecraft's wrist HUD lies
 * (hotbar, health and food along the forearm, about 1 cm above the top). So the watch sits on the edge between the
 * two, at the wrist, its face turned 45° from the back of the wrist towards the top: it faces you whether you look over
 * the top of the arm or turn the back of the wrist to you, and the HUD stays clear beside it.</p>
 */
public final class WristPanel {
    /** Metres per panel pixel at world scale 1: a text line is about 9 mm, the clock digits 14 mm. */
    private static final float SCALE = 0.001f;
    /** Half the arm's width (wide / slim skins) and half its depth in Vivecraft's first-person arm, metres. */
    private static final float ARM_HALF_WIDE = 0.05f, ARM_HALF_SLIM = 0.0375f, ARM_HALF_DEPTH = 0.05f;
    /** The wrist: this far from the controller's origin (the hand end of the arm) towards the elbow. */
    private static final float WRIST_Z = 0.08f;
    /** The face's turn from the back of the wrist towards the top of the arm. */
    private static final double TILT = Math.toRadians(45);
    /** Clear of the arm's edge (and of a skin's sleeve layer, 6 mm out), and slid this far down the outer side, away from the HUD. */
    private static final float GAP = 0.008f, SLIDE = 0.006f;
    private static final int MIN_WIDTH = 84, HEIGHT = 44;

    private static boolean broken;
    /** Whether it is being looked at (with hysteresis), and how far it has faded in (0..1). */
    private static boolean showing;
    private static float shown;
    private static long shownAt;
    private static Quaternionf faceLeft, faceRight;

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
        if (player == null || mc.field_1687 == null || mc.field_1690.field_1842 || !Prefs.get().wristPanel
                || mc.field_1755 != null) { // menus / inventory open: out of the way
            showing = false;
            shown = 0;
            return;
        }
        VRClientAPI vr = VRClientAPI.instance();
        if (vr == null || !vr.isVRActive()) return;
        VRPose pose = vr.getWorldRenderPose();
        if (pose == null) return;
        VRBodyPartData hand = pose.getOffHand();
        VRBodyPartData head = pose.getHead();
        if (hand == null || head == null) return;
        float s = vr.getWorldScale();

        // In the controller's frame (metres at world scale 1): the face's normal n and the axis t across it (towards
        // the top of the arm); the centre is the arm's top outer edge at the wrist, moved out along n, down along t.
        int side = vr.isLeftHanded() ? -1 : 1; // 1: on the left wrist, whose outer side is the controller's -X
        float half = slimArms(player) ? ARM_HALF_SLIM : ARM_HALF_WIDE;
        float c = (float) Math.cos(TILT), sn = (float) Math.sin(TILT);
        float nx = -side * c, ny = sn;
        float tx = side * sn, ty = c;
        Quaternionfc rot = hand.getRotation();
        Vector3f at = rot.transform(-side * half + nx * GAP - tx * SLIDE, ARM_HALF_DEPTH + ny * GAP - ty * SLIDE, WRIST_Z,
                new Vector3f());
        Vector3f normal = rot.transform(nx, ny, 0f, new Vector3f());
        class_243 hp = hand.getPos();
        double px = hp.field_1352 + at.x * s, py = hp.field_1351 + at.y * s, pz = hp.field_1350 + at.z * s;

        class_243 eye = head.getPos();
        double dx = eye.field_1352 - px, dy = eye.field_1351 - py, dz = eye.field_1350 - pz;
        double dist = Math.sqrt(dx * dx + dy * dy + dz * dz);
        double facing = 0, look = 0;
        if (dist > 1e-4) {
            facing = (normal.x * dx + normal.y * dy + normal.z * dz) / dist; // 1 = the face straight at the eye
            Vector3f fwd = head.getRotation().transform(0f, 0f, -1f, new Vector3f());
            look = -(fwd.x * dx + fwd.y * dy + fwd.z * dz) / dist; // 1 = the watch straight ahead
        }
        // Shown while you look at it with its face towards you (never through the arm from behind); on/off thresholds
        // apart so it never flickers at the edge.
        boolean near = dist > 1e-4 && dist < 0.9 * s;
        showing = near && (showing ? look > 0.60 && facing > 0.15 : look > 0.75 && facing > 0.30);
        trace(dist / s, look, facing, half);
        float a = ease(showing);
        if (a < 0.03f) return; // (text with almost no alpha would be drawn opaque)
        int alpha = Math.round(a * 255);

        boolean tr = CraftXRTools.turkish(mc);
        long t = mc.field_1687.method_8532();
        long ticks = Math.floorMod(t, 24000L);
        int hour = (int) ((ticks / 1000 + 6) % 24);
        int minute = (int) (ticks % 1000 * 60 / 1000);
        LocalTime now = LocalTime.now();
        int fps = mc.method_47599();
        readDevice();
        String clock = String.format("%02d:%02d", now.getHour(), now.getMinute());
        String status = colourCode(statusColor(fps)) + fps + " FPS"
                + (battery >= 0 ? "  " + (tr ? "%" + battery : battery + "%") + (charging ? "+" : "") : "");
        String world = (tr ? "Gün " : "Day ") + (t / 24000L) + " · " + String.format("%02d:%02d", hour, minute)
                + " · " + Hud.facing(tr, player.method_36454()).substring(0, 1);

        class_327 font = mc.field_1772;
        int w = Math.max(MIN_WIDTH, Math.max(font.method_1727(clock) * 2, Math.max(font.method_1727(status), font.method_1727(world))) + 12);
        int h = HEIGHT;
        class_243 cam = camera.method_19326();
        class_4587 m = new class_4587();
        m.method_34425(positionMatrix);
        m.method_22904(px - cam.field_1352, py - cam.field_1351, pz - cam.field_1350);
        m.method_22907(new Quaternionf(rot));
        m.method_22907(face(side));
        float k = SCALE * s;
        m.method_22905(k, -k, k);
        m.method_22904(-w / 2.0, -h / 2.0, 0);
        Matrix4f mat = m.method_23760().method_23761();
        class_4597.class_4598 buffers = mc.method_22940().method_23000();
        int a8 = Math.min(alpha, 235);
        // Drawn over the arm model (see-through) so it stays readable. The rim, the face and the text are separate
        // batches, flushed in order (see Draw): in one batch the rim could land on top of the face.
        Draw.card(mat, buffers, -1.5f, -1.5f, w + 1.5f, h + 1.5f, 5, (a8 << 24) | 0x3B2A66, true);
        buffers.method_22993();
        Draw.card(mat, buffers, 0, 0, w, h, 4, (a8 << 24) | 0x120E1E, true);
        buffers.method_22993();
        m.method_22903();
        m.method_22904(w / 2.0, 4, 0);
        m.method_22905(2f, 2f, 1f);
        Draw.textCentered(m.method_23760().method_23761(), buffers, font, clock, 0, 0, (alpha << 24) | 0xFFFFFF, true);
        m.method_22909();
        Draw.textCentered(mat, buffers, font, status, w / 2f, 22, (alpha << 24) | 0xFFFFFF, true);
        Draw.textCentered(mat, buffers, font, world, w / 2f, 32, (alpha << 24) | 0xC4B5FD, true);
        buffers.method_22993();
    }

    /**
     * The face's axes in the controller's frame: text runs towards the hand on the left wrist and towards the elbow on
     * the right one (left to right as you look at it either way), its top points down the outer side of the arm, and
     * the face looks out of the arm's top outer edge.
     */
    private static Quaternionf face(int side) {
        if (side > 0 && faceLeft != null) return faceLeft;
        if (side < 0 && faceRight != null) return faceRight;
        double c = Math.cos(TILT), s = Math.sin(TILT);
        double[] q = CameraRig.fromBasis(new double[]{0, 0, -side}, new double[]{-side * s, -c, 0}, new double[]{-side * c, s, 0});
        Quaternionf f = new Quaternionf((float) q[0], (float) q[1], (float) q[2], (float) q[3]);
        if (side > 0) faceLeft = f;
        else faceRight = f;
        return f;
    }

    /** Eases {@link #shown} towards 1 (looked at) or 0 in about a tenth of a second, so it fades rather than pops. */
    private static float ease(boolean on) {
        long now = System.nanoTime();
        float dt = shownAt == 0 ? 0f : Math.min(0.1f, (now - shownAt) / 1e9f);
        shownAt = now;
        float target = on ? 1f : 0f;
        shown += (target - shown) * (1f - (float) Math.exp(-dt / 0.06f));
        if (Math.abs(target - shown) < 0.02f) shown = target;
        return shown;
    }

    private static int skinOf;
    private static long skinAt;
    private static boolean slim;

    /** Whether the skin has slim arms (Vivecraft's arm is then 7.5 cm wide), read like Vivecraft reads it; every 5 s. */
    private static boolean slimArms(class_746 player) {
        long now = System.currentTimeMillis();
        int id = System.identityHashCode(player);
        if (id == skinOf && now - skinAt < 5_000) return slim;
        skinOf = id;
        skinAt = now;
        try {
            // AbstractClientPlayerEntity.getSkinTextures().model().getName()
            Object skin = player.getClass().getMethod("method_52814").invoke(player);
            Object model = skin.getClass().getMethod("comp_1629").invoke(skin);
            slim = "slim".equals(model.getClass().getMethod("method_52856").invoke(model));
        } catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
            slim = false;
        }
        return slim;
    }

    private static long traceAt, traceUntil;

    /** For the first minutes of a session, every 10 s: where the watch is relative to the eye (game log). */
    private static void trace(double distMetres, double look, double facing, float half) {
        long now = System.currentTimeMillis();
        if (traceUntil == 0) traceUntil = now + 180_000;
        if (now > traceUntil || now - traceAt < 10_000) return;
        traceAt = now;
        CraftXRTools.log(String.format(java.util.Locale.ROOT,
                "wrist watch: eye %.2f m away, look %.2f (shows above 0.75), facing %.2f (above 0.30), %s arm",
                distMetres, look, facing, half < ARM_HALF_WIDE ? "slim" : "wide"));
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
}

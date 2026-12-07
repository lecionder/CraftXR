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
     * Where a watch sits (metres): this far behind the controller's origin along the forearm, and this far out
     * of the controller's top (where Vivecraft's arm model has its surface, about 5.5 cm, plus a gap). Vivecraft's
     * own wrist HUD (hotbar) hangs further up the forearm and off to the side, so they do not overlap.
     */
    private static final float WRIST_BACK = 0.10f, WRIST_OUT = 0.075f;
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

        // Strapped to the wrist, just behind the hand (controller +Z points towards the elbow). Its angle on the arm is
        // learned: while you look at it, the face slowly turns to where your eye usually is in the controller's
        // frame, and is saved. After that it is rigid on the arm, like a real watch.
        Quaternionfc rot = hand.getRotation();
        Quaternionf inv = new Quaternionf(rot).conjugate();
        Vector3f back = rot.transform(0f, 0f, 1f, new Vector3f());
        class_243 hp = hand.getPos();
        class_243 eye = head.getPos();
        float[] at = Prefs.get().wristPos;
        Vector3f off = at != null ? rot.transform(at[0], at[1], at[2], new Vector3f()) : null;
        double wx = hp.field_1352 + (off != null ? off.x : back.x * WRIST_BACK) * s;
        double wy = hp.field_1351 + (off != null ? off.y : back.y * WRIST_BACK) * s;
        double wz = hp.field_1350 + (off != null ? off.z : back.z * WRIST_BACK) * s;
        double dx = eye.field_1352 - wx, dy = eye.field_1351 - wy, dz = eye.field_1350 - wz;
        double dist = Math.sqrt(dx * dx + dy * dy + dz * dz);
        if (dist < 1e-4 || dist > 0.9 * s) {
            showing = false;
            return;
        }
        Vector3f fwd = head.getRotation().transform(0f, 0f, -1f, new Vector3f());
        double look = -(fwd.x * dx + fwd.y * dy + fwd.z * dz) / dist; // 1 = the wrist straight ahead
        // Shown while you look at your wrist; on/off thresholds apart so it never flickers at the edge.
        showing = showing ? look > 0.60 : look > 0.75;
        trace(dist / s, look);
        if (!showing) return;
        Vector3f toEye = new Vector3f();
        toEye.x = (float) (dx / dist);
        toEye.y = (float) (dy / dist);
        toEye.z = (float) (dz / dist);
        learn(inv, toEye,
                head.getRotation().transform(0f, 1f, 0f, new Vector3f()), look);
        Vector3f top = rot.transform(0f, 1f, 0f, new Vector3f());
        double out = (at != null ? 0.012 : WRIST_OUT) * s; // a shown spot is on the skin already: just off it
        Vector3f nW = rot.transform(face[0], face[1], face[2], new Vector3f());
        Vector3f dir = at != null ? nW : top;
        double px = wx + dir.x * out, py = wy + dir.y * out, pz = wz + dir.z * out;
        int alpha = 255;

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
        m.method_22907(new Quaternionf(rot));
        double[] zl = {face[0], face[1], face[2]};
        double[] yl = {up[0], up[1], up[2]};
        double[] xl = cross(yl, zl);
        normalize(xl);
        yl = cross(zl, xl);
        double[] q = CameraRig.fromBasis(xl, yl, zl);
        m.method_22907(new Quaternionf((float) q[0], (float) q[1], (float) q[2], (float) q[3]));
        float k = SCALE * s;
        class_4597.class_4598 buffers = mc.method_22940().method_23000();
        int w = Math.max(font.method_1727(clock) * 2, Math.max(font.method_1727(line1), font.method_1727(line2))) + 14;
        int h = 46;
        int a8 = Math.min(alpha, 235);
        m.method_22905(k, -k, k);
        m.method_22904(-w / 2.0, -h / 2.0, 0);
        Matrix4f mat = m.method_23760().method_23761();
        Draw.lightMapOn(mc);
        // Drawn over the arm model (see-through) so the watch stays readable; the card first, then the text on it.
        Draw.card(mat, buffers, -1.5f, -1.5f, w + 1.5f, h + 1.5f, 5, (a8 << 24) | 0x3B2A66, true); // dark rim
        Draw.card(mat, buffers, 0, 0, w, h, 4, (a8 << 24) | 0x120E1E, true);
        buffers.method_22993();
        m.method_22903();
        m.method_22904(w / 2.0, 4, 0);
        m.method_22905(2f, 2f, 1f);
        Draw.textCentered(m.method_23760().method_23761(), buffers, font, clock, 0, 0, (alpha << 24) | 0xFFFFFF, true);
        m.method_22909();
        Draw.textCentered(mat, buffers, font, line1, w / 2f, 24, (alpha << 24) | 0xFFFFFF, true);
        Draw.textCentered(mat, buffers, font, line2, w / 2f, 34, (alpha << 24) | 0xC4B5FD, true);
        buffers.method_22993();
    }

    private static boolean showing;
    private static long calibrateUntil;

    /** CraftXR Menu → "Place the watch": the next trigger press puts the watch where the main hand's tip is. */
    static void calibrate(class_310 mc) {
        calibrateUntil = System.currentTimeMillis() + 30_000;
        Menus.chat(mc, CraftXRTools.turkish(mc)
                ? "Sağ kumandanın ucunu sol bileğinde saatin duracağı yere koy ve tetiğe bas."
                : "Put your main controller's tip where the watch should sit on your other wrist and pull the trigger.");
    }

    /** MinecraftClient.tick HEAD. */
    static void tick(class_310 mc) {
        if (calibrateUntil == 0 || mc.field_1690 == null || mc.field_1690.field_1886 == null) return;
        if (System.currentTimeMillis() > calibrateUntil) {
            calibrateUntil = 0;
            return;
        }
        boolean pressed = false;
        while (mc.field_1690.field_1886.method_1436()) pressed = true;
        if (!pressed || calibrateUntil - System.currentTimeMillis() > 29_000) return; // not the press that chose the menu entry
        calibrateUntil = 0;
        try {
            VRClientAPI vr = VRClientAPI.instance();
            VRPose pose = vr == null ? null : vr.getWorldRenderPose();
            if (pose == null || pose.getMainHand() == null || pose.getOffHand() == null) return;
            float s = vr.getWorldScale();
            class_243 mp = pose.getMainHand().getPos(), md = pose.getMainHand().getDir(), op = pose.getOffHand().getPos();
            double tx = mp.field_1352 + md.field_1352 * 0.07 * s, ty = mp.field_1351 + md.field_1351 * 0.07 * s,
                    tz = mp.field_1350 + md.field_1350 * 0.07 * s;
            Quaternionf inv = new Quaternionf(pose.getOffHand().getRotation()).conjugate();
            Vector3f local = inv.transform((float) ((tx - op.field_1352) / s), (float) ((ty - op.field_1351) / s),
                    (float) ((tz - op.field_1350) / s), new Vector3f());
            double len = Math.sqrt(local.x * local.x + local.y * local.y + local.z * local.z);
            if (len > 0.35) {
                Menus.chat(mc, CraftXRTools.turkish(mc) ? "Çok uzak: ucu bileğine değdir ve tekrar dene."
                        : "Too far: touch your wrist with the tip and try again.");
                return;
            }
            Prefs.get().setWristPos(new float[]{local.x, local.y, local.z});
            CraftXRTools.log(String.format(java.util.Locale.ROOT, "watch placed at %.3f %.3f %.3f (off-hand frame)", local.x, local.y, local.z));
            Menus.chat(mc, CraftXRTools.turkish(mc) ? "Saat buraya yerleşti." : "The watch is here now.");
        } catch (RuntimeException | LinkageError e) {
            CraftXRTools.log("watch placing failed: " + e);
        }
    }
    /** Face normal and text-up in the controller's frame (unit vectors). */
    private static float[] face, up;
    private static long lastLearn, lastSave;

    /** Turns the face towards the eye (and the text upright) as seen from the controller, slowly, while looked at. */
    private static void learn(Quaternionf inv, Vector3f toEyeWorld, Vector3f headUpWorld, double look) {
        Vector3f e = inv.transform(toEyeWorld.x, toEyeWorld.y, toEyeWorld.z, new Vector3f());
        Vector3f u = inv.transform(headUpWorld.x, headUpWorld.y, headUpWorld.z, new Vector3f());
        Prefs p = Prefs.get();
        if (face == null) {
            if (p.wristFace != null && p.wristUp != null) {
                face = p.wristFace.clone();
                up = p.wristUp.clone();
            } else {
                face = new float[]{e.x, e.y, e.z};
                up = new float[]{u.x, u.y, u.z};
            }
        }
        long now = System.nanoTime();
        double dt = lastLearn == 0 ? 0 : Math.min(0.1, (now - lastLearn) / 1e9);
        lastLearn = now;
        if (look < 0.8 || dt <= 0) return;
        double a = 1 - Math.exp(-dt / 4.0); // ~4 s to settle; afterwards it barely moves
        blend(face, e, a);
        blend(up, u, a);
        if (now - lastSave > 15_000_000_000L) {
            lastSave = now;
            p.setWristAngle(face, up);
        }
    }

    private static void blend(float[] v, Vector3f t, double a) {
        double x = v[0] + (t.x - v[0]) * a, y = v[1] + (t.y - v[1]) * a, z = v[2] + (t.z - v[2]) * a;
        double len = Math.sqrt(x * x + y * y + z * z);
        if (len < 1e-6) return;
        v[0] = (float) (x / len);
        v[1] = (float) (y / len);
        v[2] = (float) (z / len);
    }

    private static double[] cross(double[] a, double[] b) {
        return new double[]{a[1] * b[2] - a[2] * b[1], a[2] * b[0] - a[0] * b[2], a[0] * b[1] - a[1] * b[0]};
    }

    private static void normalize(double[] v) {
        double len = Math.sqrt(v[0] * v[0] + v[1] * v[1] + v[2] * v[2]);
        if (len < 1e-9) {
            v[0] = 1;
            v[1] = v[2] = 0;
            return;
        }
        for (int k = 0; k < 3; k++) v[k] /= len;
    }

    private static long traceAt, traceUntil;

    /** For the first minutes of a session, every 10 s: where the watch is relative to the eye (game log). */
    private static void trace(double distMetres, double facing) {
        long now = System.currentTimeMillis();
        if (traceUntil == 0) traceUntil = now + 180_000;
        if (now > traceUntil || now - traceAt < 10_000) return;
        traceAt = now;
        CraftXRTools.log(String.format(java.util.Locale.ROOT, "wrist panel: eye %.2f m away, look %.2f (shows above 0.75), angle learned %s", distMetres, facing, face != null));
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

package dev.craftxr.tools;

import net.minecraft.class_1044;
import net.minecraft.class_243;
import net.minecraft.class_276;
import net.minecraft.class_2960;
import net.minecraft.class_310;
import net.minecraft.class_327;
import net.minecraft.class_3300;
import net.minecraft.class_4184;
import net.minecraft.class_4587;
import net.minecraft.class_4597;

import org.joml.Matrix4f;
import org.joml.Quaternionf;
import org.joml.Quaternionfc;
import org.joml.Vector3f;
import org.vivecraft.api.client.VRClientAPI;
import org.vivecraft.api.data.VRBodyPart;
import org.vivecraft.api.data.VRBodyPartData;
import org.vivecraft.api.data.VRPose;

import java.lang.reflect.Field;
import java.lang.reflect.Method;

/**
 * The CraftXR Camera: a floating control panel with a live picture, buttons you press by touching them with your
 * main-hand controller, and Vivecraft's camera doing the rendering. Modes: Selfie (lens on the panel, facing
 * you), First person (your view, steadied) and Third person (behind you); Flip turns the lens around. FOV and
 * smoothing have − / + buttons; Photo saves a picture (the launcher's Screenshots), Record films the camera's
 * picture (see {@link Recorder}). Hold carries the panel on the off hand; Release leaves it floating.
 */
final class CameraRig {
    static final int SELFIE = 0, FIRST = 1, THIRD = 2;
    /** Panel size in "panel pixels" ({@link #MM} metres each at world scale 1). */
    static final int W = 260, H = 176;
    private static final float MM = 0.0014f; // 260 x 176 panel pixels = 36 x 25 cm
    private static final double[] RATE = {0, 20, 10, 5, 2.5}; // smoothing levels (0 = off)
    private static final int FOV_MIN = 30, FOV_MAX = 120, FOV_STEP = 10;

    // Buttons: id, x0, y0, x1, y1
    private static final int B_SELFIE = 1, B_FIRST = 2, B_THIRD = 3, B_FOV_MINUS = 4, B_FOV_PLUS = 5, B_SM_MINUS = 6,
            B_SM_PLUS = 7, B_FLIP = 8, B_CLOSE = 9, B_HOLD = 10, B_HD = 11, B_PHOTO = 12, B_RECORD = 13;
    private static final int[][] BUTTONS = {
            {B_SELFIE, 8, 8, 64, 34}, {B_FIRST, 68, 8, 128, 34}, {B_THIRD, 132, 8, 188, 34},
            {B_FOV_MINUS, 197, 24, 215, 44}, {B_FOV_PLUS, 231, 24, 249, 44},
            {B_SM_MINUS, 197, 70, 215, 90}, {B_SM_PLUS, 231, 70, 249, 90},
            {B_FLIP, 194, 100, 252, 118}, {B_CLOSE, 194, 122, 252, 140},
            {B_HOLD, 8, 148, 62, 170}, {B_HD, 66, 148, 100, 170}, {B_PHOTO, 104, 148, 156, 170}, {B_RECORD, 160, 148, 252, 170}};

    private static boolean open, held, flip, hd;
    private static int mode = SELFIE, smooth = 2;
    private static double[] panelPos, panelRot;   // world pose of the panel centre (+Z = face)
    private static double[] camPos, camRot;       // eased camera pose
    private static long lastFrame, lastPress;
    private static int touching;                  // button under the fingertip last frame (0 = none)
    private static boolean broken;

    // Vivecraft (reflection)
    private static Object holder, tracker, settings;
    private static Method isVisible, toggleVis, setPos, setRot;
    private static Field fov, grab, currentPass, vrRenderer, cameraFb;
    private static class_2960 previewId;

    private CameraRig() {}

    static boolean isOpen() {
        return open;
    }

    // ---- Vivecraft --------------------------------------------------------------------------

    private static boolean bind() {
        if (tracker != null) return true;
        if (broken) return false;
        try {
            Class<?> h = Class.forName("org.vivecraft.client_vr.ClientDataHolderVR");
            holder = h.getMethod("getInstance").invoke(null);
            if (holder == null) return false;
            tracker = h.getField("cameraTracker").get(holder);
            settings = h.getField("vrSettings").get(holder);
            if (tracker == null || settings == null) {
                tracker = null;
                return false;
            }
            Class<?> c = tracker.getClass();
            isVisible = c.getMethod("isVisible");
            toggleVis = c.getMethod("toggleVisibility");
            setPos = c.getMethod("setPosition", class_243.class);
            setRot = c.getMethod("setRotation", Quaternionf.class);
            fov = settings.getClass().getField("handCameraFov");
            grab = h.getField("grabScreenShot");
            currentPass = h.getField("currentPass");
            vrRenderer = h.getField("vrRenderer");
            return true;
        } catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
            broken = true;
            tracker = null;
            CraftXRTools.log("camera unavailable: " + e);
            return false;
        }
    }

    static boolean available() {
        return bind();
    }

    private static boolean vivecraftCameraVisible() {
        try {
            return (Boolean) isVisible.invoke(tracker);
        } catch (ReflectiveOperationException | RuntimeException e) {
            return false;
        }
    }

    private static void setVivecraftCamera(boolean on) throws ReflectiveOperationException {
        if (vivecraftCameraVisible() != on) toggleVis.invoke(tracker);
    }

    /** The camera's colour texture (the picture Vivecraft rendered last), or 0. */
    static int cameraTexture() {
        class_276 fb = cameraFramebuffer();
        return fb == null ? 0 : fb.method_30277();
    }

    static class_276 cameraFramebuffer() {
        try {
            Object r = vrRenderer.get(holder);
            if (r == null) return null;
            if (cameraFb == null) cameraFb = r.getClass().getField("cameraFramebuffer");
            return (class_276) cameraFb.get(r);
        } catch (ReflectiveOperationException | RuntimeException e) {
            return null;
        }
    }

    private static String passName() {
        try {
            Object p = currentPass.get(holder);
            return p == null ? "" : ((Enum<?>) p).name();
        } catch (ReflectiveOperationException | RuntimeException e) {
            return "";
        }
    }

    private static int fov() {
        try {
            return Math.round(fov.getFloat(settings));
        } catch (ReflectiveOperationException | RuntimeException e) {
            return 70;
        }
    }

    private static void setFov(int v) {
        try {
            fov.setFloat(settings, Math.max(FOV_MIN, Math.min(FOV_MAX, v)));
            settings.getClass().getMethod("saveOptions").invoke(settings);
        } catch (ReflectiveOperationException | RuntimeException e) {
            CraftXRTools.log("camera fov failed: " + e);
        }
    }

    // ---- Open / close -----------------------------------------------------------------------

    /** CraftXR Menu → Camera. */
    static void toggle(class_310 mc) {
        if (!bind()) {
            Menus.chat(mc, CraftXRTools.turkish(mc) ? "Kamera için VR’da Vivecraft gerekli." : "The camera needs Vivecraft in VR.");
            return;
        }
        try {
            if (open) {
                close();
                return;
            }
            double[][] head = head();
            if (head == null) {
                Menus.chat(mc, CraftXRTools.turkish(mc) ? "Kamera: VR konumu okunamadı." : "Camera: no VR pose.");
                CraftXRTools.log("camera: no head pose");
                return;
            }
            broken = false;
            double s = scale();
            double[] f = flat(head[1]);
            panelPos = new double[]{head[0][0] + f[0] * 0.55 * s, head[0][1] - 0.12 * s, head[0][2] + f[2] * 0.55 * s};
            panelRot = faceTowards(panelPos, head[0]);
            camPos = null;
            camRot = null;
            held = false;
            ensurePreviewTexture();
            setVivecraftCamera(true);
            open = true;
            CraftXRTools.log("camera open at " + Math.round(panelPos[0] * 10) / 10.0 + " " + Math.round(panelPos[1] * 10) / 10.0
                    + " " + Math.round(panelPos[2] * 10) / 10.0 + ", vivecraft camera " + vivecraftCameraVisible());
            Menus.chat(mc, CraftXRTools.turkish(mc) ? "Kamera açıldı: düğmelere kumandanın ucuyla dokun."
                    : "Camera open: touch the buttons with your controller's tip.");
        } catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
            CraftXRTools.log("camera open failed: " + e);
            Menus.chat(mc, (CraftXRTools.turkish(mc) ? "Kamera açılamadı: " : "Camera failed: ") + e);
        }
    }

    private static void close() {
        if (Recorder.isRecording()) Recorder.stop();
        open = false;
        try {
            setVivecraftCamera(false);
        } catch (ReflectiveOperationException | RuntimeException e) {
            CraftXRTools.log("camera close failed: " + e);
        }
    }

    /** A texture id that always resolves to Vivecraft's camera picture. */
    private static void ensurePreviewTexture() {
        if (previewId != null) return;
        previewId = class_2960.method_60655("craftxr_tools", "camera_preview");
        class_310.method_1551().method_1531().method_4616(previewId, new class_1044() {
            @Override
            public int method_4624() {
                return cameraTexture();
            }

            @Override
            public void method_4625(class_3300 manager) {
                // nothing to load: the picture is rendered by Vivecraft every frame
            }
        });
    }

    // ---- Every pass ---------------------------------------------------------------------------

    /** WorldRenderer TAIL, for every pass. Moves things once per frame; draws the panel in the eye passes. */
    static void afterWorld(class_4184 camera, Matrix4f positionMatrix) {
        if (!open || broken) return;
        try {
            if (!vivecraftCameraVisible()) { // Vivecraft switched it off (its own logic or key): the panel owns it
                try {
                    setVivecraftCamera(true);
                } catch (ReflectiveOperationException e) {
                    throw new IllegalStateException(e);
                }
            }
            long now = System.nanoTime();
            double dt = (now - lastFrame) / 1e9;
            if (dt > 0.004) {
                lastFrame = now;
                update(Math.min(dt, 0.1));
                if (Recorder.isRecording()) Recorder.capture(cameraFramebuffer());
            }
            String pass = passName();
            if (pass.equals("LEFT") || pass.equals("RIGHT") || pass.equals("CENTER")) draw(camera, positionMatrix);
        } catch (RuntimeException | LinkageError e) {
            broken = true;
            open = false;
            CraftXRTools.log("camera off: " + e);
            for (StackTraceElement el : e.getStackTrace()) CraftXRTools.log("  at " + el);
            class_310 mc = class_310.method_1551();
            Menus.chat(mc, (CraftXRTools.turkish(mc) ? "Kamera hatası: " : "Camera error: ") + e);
        }
    }

    private static void update(double dt) {
        double[][] head = head();
        if (head == null) return;
        double s = scale();
        VRPose pose = VRClientAPI.instance().getWorldRenderPose();
        if (held && pose != null && (heldHand == 0 ? pose.getMainHand() : pose.getOffHand()) != null) {
            VRBodyPartData hand = heldHand == 0 ? pose.getMainHand() : pose.getOffHand();
            Quaternionfc r = hand.getRotation();
            Vector3f up = r.transform(0f, 1f, 0f, new Vector3f());
            Vector3f fwd = r.transform(0f, 0f, -1f, new Vector3f());
            class_243 p = hand.getPos();
            double lift = H / 2.0 * MM + 0.04; // the panel's bottom edge just above the hand
            panelPos = new double[]{p.field_1352 + (up.x * lift + fwd.x * 0.06) * s, p.field_1351 + (up.y * lift + fwd.y * 0.06) * s,
                    p.field_1350 + (up.z * lift + fwd.z * 0.06) * s};
            panelRot = faceTowards(panelPos, head[0]);
        }
        if (pose != null) interact(pose, s, head[0]);

        double[] target;
        double[] q;
        switch (mode) {
            case FIRST: {
                // Just in front of the face (in the camera pass Vivecraft draws your own head, so a lens at its
                // centre would film the inside of it); flipped, just behind it looking back.
                double sign = flip ? -1 : 1, off = 0.16 * s * sign;
                target = new double[]{head[0][0] + head[1][0] * off, head[0][1] + head[1][1] * off, head[0][2] + head[1][2] * off};
                q = flip ? mul(head[2], Y180) : head[2];
                break;
            }
            case THIRD: {
                double[] f = flat(head[1]);
                double sign = flip ? -1 : 1; // flipped: in front of you
                target = new double[]{head[0][0] - f[0] * 2.2 * s * sign, head[0][1] + 0.6 * s, head[0][2] - f[2] * 2.2 * s * sign};
                q = lookAt(target, new double[]{head[0][0], head[0][1] - 0.1 * s, head[0][2]});
                break;
            }
            default: { // SELFIE: lens at the panel's top edge
                double[] up = rotate(panelRot, 0, 1, 0);
                target = new double[]{panelPos[0] + up[0] * (H / 2.0 + 6) * MM * s, panelPos[1] + up[1] * (H / 2.0 + 6) * MM * s,
                        panelPos[2] + up[2] * (H / 2.0 + 6) * MM * s};
                q = flip ? panelRot : mul(panelRot, Y180); // -Z out of the face (towards you) unless flipped
            }
        }
        double rate = RATE[Math.max(0, Math.min(RATE.length - 1, smooth))];
        if (camPos == null || camRot == null || rate == 0) {
            camPos = target.clone();
            camRot = q.clone();
        } else {
            double a = 1 - Math.exp(-dt * rate);
            for (int k = 0; k < 3; k++) camPos[k] += (target[k] - camPos[k]) * a;
            camRot = nlerp(camRot, q, a);
        }
        try {
            setPos.invoke(tracker, new class_243(camPos[0], camPos[1], camPos[2]));
            setRot.invoke(tracker, new Quaternionf((float) camRot[0], (float) camRot[1], (float) camRot[2], (float) camRot[3]));
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException(e);
        }
    }

    // ---- Touch, pointer, grab -----------------------------------------------------------------

    /** Hand tips over the panel this frame, for the cursors: {x, y, pressing (1/0)} each, or null. */
    private static double[][] cursors = new double[3][];
    /** The panel is under the pointer: trigger presses go to the panel, not the game. */
    private static volatile boolean pointerOnPanel;
    private static boolean triggerWas, dragging;
    private static double dragDist;
    private static double[] dragGrip; // where on the panel (world offset from its centre) the drag started
    private static int heldHand;      // 0 = main hand, 1 = off hand

    /** Panel pixel coordinates {x, y, depth in metres (+ = in front of the face)} of a world point. */
    private static double[] toPanel(double[] world, double s) {
        double[] rel = rotate(conj(panelRot), world[0] - panelPos[0], world[1] - panelPos[1], world[2] - panelPos[2]);
        double k = MM * s;
        return new double[]{rel[0] / k + W / 2.0, -rel[1] / k + H / 2.0, rel[2] / s};
    }

    private static int buttonAt(double x, double y) {
        for (int[] b : BUTTONS) if (x >= b[1] - 2 && x <= b[3] + 2 && y >= b[2] - 2 && y <= b[4] + 2) return b[0];
        return 0;
    }

    private static boolean onHandle(double x, double y) {
        return y >= 30 && y <= 150 && ((x >= -24 && x <= 0) || (x >= W && x <= W + 24));
    }

    /**
     * Three ways to use the panel: touch a button with either controller's tip; point the main hand at it and pull
     * the trigger (on a button: press it; elsewhere: drag the panel while the trigger is held); touch a side handle
     * to pick the panel up with that hand (RELEASE puts it down).
     */
    private static void interact(VRPose pose, double s, double[] eye) {
        cursors = new double[3][];
        int over = 0;
        VRBodyPartData[] hands = {pose.getMainHand(), pose.getOffHand()};
        for (int h = 0; h < 2; h++) {
            VRBodyPartData hand = hands[h];
            if (hand == null) continue;
            class_243 p = hand.getPos();
            class_243 d = hand.getDir();
            double[] tip = {p.field_1352 + d.field_1352 * 0.07 * s, p.field_1351 + d.field_1351 * 0.07 * s, p.field_1350 + d.field_1350 * 0.07 * s};
            double[] c = toPanel(tip, s);
            if (c[0] < -30 || c[0] > W + 30 || c[1] < -10 || c[1] > H + 10 || c[2] < -0.06 || c[2] > 0.12) continue;
            boolean pressing = c[2] < 0.035;
            cursors[h] = new double[]{c[0], c[1], pressing ? 1 : 0};
            if (!pressing) continue;
            int b = buttonAt(c[0], c[1]);
            if (b != 0) over = b;
            else if (!held && onHandle(c[0], c[1])) {
                held = true;
                heldHand = h;
                haptic(h);
            }
        }
        long now = System.currentTimeMillis();
        if (over != 0 && over != touching && now - lastPress > 300) {
            lastPress = now;
            press(over);
            haptic(0);
        }
        touching = over;

        // Pointer: the main hand's ray on the panel's face.
        VRBodyPartData main = hands[0];
        class_310 mc = class_310.method_1551();
        boolean trigger = mc.field_1690 != null && mc.field_1690.field_1886 != null && mc.field_1690.field_1886.method_1434();
        boolean hit = false;
        int pointed = 0;
        double t = 0;
        if (main != null && !(held && heldHand == 0)) {
            class_243 p = main.getPos();
            class_243 d = main.getDir();
            double[] n = rotate(panelRot, 0, 0, 1);
            double denom = d.field_1352 * n[0] + d.field_1351 * n[1] + d.field_1350 * n[2];
            if (denom < -1e-3) {
                t = ((panelPos[0] - p.field_1352) * n[0] + (panelPos[1] - p.field_1351) * n[1] + (panelPos[2] - p.field_1350) * n[2]) / denom;
                if (t > 0.1 * s && t < 6 * s) {
                    double[] c = toPanel(new double[]{p.field_1352 + d.field_1352 * t, p.field_1351 + d.field_1351 * t, p.field_1350 + d.field_1350 * t}, s);
                    if (c[0] >= -24 && c[0] <= W + 24 && c[1] >= 0 && c[1] <= H && cursors[0] == null) {
                        hit = true;
                        pointed = buttonAt(c[0], c[1]);
                        cursors[2] = new double[]{c[0], c[1], trigger ? 1 : 0};
                    }
                }
            }
            if (trigger && !triggerWas && hit) {
                if (pointed != 0) {
                    press(pointed);
                    haptic(0);
                } else {
                    dragging = true;
                    dragDist = t;
                    double[] at = {p.field_1352 + d.field_1352 * t, p.field_1351 + d.field_1351 * t, p.field_1350 + d.field_1350 * t};
                    dragGrip = new double[]{panelPos[0] - at[0], panelPos[1] - at[1], panelPos[2] - at[2]};
                    held = false;
                }
            }
            if (dragging) {
                if (!trigger) dragging = false;
                else {
                    panelPos = new double[]{p.field_1352 + d.field_1352 * dragDist + dragGrip[0], p.field_1351 + d.field_1351 * dragDist + dragGrip[1],
                            p.field_1350 + d.field_1350 * dragDist + dragGrip[2]};
                    panelRot = faceTowards(panelPos, eye);
                }
            }
        }
        triggerWas = trigger;
        pointerOnPanel = hit || dragging;
    }

    /** MinecraftClient.tick HEAD: trigger presses aimed at the panel do not also swing at the world. */
    static void tick(class_310 mc) {
        if (!open || !pointerOnPanel || mc.field_1690 == null || mc.field_1690.field_1886 == null) return;
        while (mc.field_1690.field_1886.method_1436()) {
            // consumed: the press already went to the panel
        }
    }

    private static void haptic(int hand) {
        try {
            VRClientAPI.instance().triggerHapticPulse(hand == 0 ? VRBodyPart.MAIN_HAND : VRBodyPart.OFF_HAND, 0.03f, 160f, 0.6f, 0f);
        } catch (RuntimeException | LinkageError ignored) {
            // no haptics: fine
        }
    }

    private static void press(int b) {
        class_310 mc = class_310.method_1551();
        switch (b) {
            case B_SELFIE: mode = SELFIE; camPos = null; break;
            case B_FIRST: mode = FIRST; camPos = null; break;
            case B_THIRD: mode = THIRD; camPos = null; break;
            case B_FOV_MINUS: setFov(fov() - FOV_STEP); break;
            case B_FOV_PLUS: setFov(fov() + FOV_STEP); break;
            case B_SM_MINUS: smooth = Math.max(0, smooth - 1); break;
            case B_SM_PLUS: smooth = Math.min(RATE.length - 1, smooth + 1); break;
            case B_FLIP: flip = !flip; camPos = null; break;
            case B_CLOSE: close(); break;
            case B_HOLD:
                held = !held;
                heldHand = 1;
                dragging = false;
                break;
            case B_HD: if (!Recorder.isRecording()) hd = !hd; break;
            case B_PHOTO:
                try {
                    grab.setBoolean(holder, true);
                    Menus.chat(mc, CraftXRTools.turkish(mc) ? "Fotoğraf kaydedildi." : "Photo saved.");
                } catch (ReflectiveOperationException e) {
                    CraftXRTools.log("photo failed: " + e);
                }
                break;
            case B_RECORD:
                if (Recorder.isRecording()) {
                    String file = Recorder.stop();
                    if (file != null) Menus.chat(mc, (CraftXRTools.turkish(mc) ? "Video kaydedildi: " : "Video saved: ") + file);
                } else {
                    String err = Recorder.start(hd ? 1920 : 1280, hd ? 1080 : 720);
                    if (err != null) Menus.chat(mc, (CraftXRTools.turkish(mc) ? "Kayıt başlamadı: " : "Recording did not start: ") + err);
                }
                break;
            default:
        }
    }

    // ---- Drawing ----------------------------------------------------------------------------

    private static final int BG = 0xF0120E1E, RIM = 0xFF3B2A66, BTN = 0xFF2A2540, ON = 0xFF8B5CF6, TEXT = 0xFFFFFFFF,
            DIM = 0xFFB9B4D0, RED = 0xFFE5484D;

    private static void draw(class_4184 camera, Matrix4f positionMatrix) {
        class_310 mc = class_310.method_1551();
        boolean tr = CraftXRTools.turkish(mc);
        double s = scale();
        class_243 cam = camera.method_19326();
        class_4587 m = new class_4587();
        m.method_34425(positionMatrix);
        m.method_22904(panelPos[0] - cam.field_1352, panelPos[1] - cam.field_1351, panelPos[2] - cam.field_1350);
        m.method_22907(new Quaternionf((float) panelRot[0], (float) panelRot[1], (float) panelRot[2], (float) panelRot[3]));
        float k = (float) (MM * s);
        m.method_22905(k, -k, k);
        m.method_22904(-W / 2.0, -H / 2.0, 0);
        Matrix4f mat = m.method_23760().method_23761();
        class_4597.class_4598 buf = mc.method_22940().method_23000();
        class_327 font = mc.field_1772;

        Draw.lightMapOn(mc);
        // Four passes, flushed in order, so each layer lands on the one before it: cards, the picture, badges
        // over the picture, text. Everything is see-through like the wrist panel, so blocks never hide it.
        for (phase = 0; phase < 4; phase++) {
            card(mat, buf, -3, -3, W + 3, H + 3, 8, RIM, false);
            card(mat, buf, 0, 0, W, H, 6, BG, false);
            // handles on the sides
            card(mat, buf, -24, 30, -4, 150, 6, 0xFF2A2540, false);
            card(mat, buf, W + 4, 30, W + 24, 150, 6, 0xFF2A2540, false);

            // modes
            button(mat, buf, font, B_SELFIE, tr ? "SELFİE" : "SELFIE", mode == SELFIE);
            button(mat, buf, font, B_FIRST, tr ? "1. ŞAHIS" : "1ST PERSON", mode == FIRST);
            button(mat, buf, font, B_THIRD, tr ? "3. ŞAHIS" : "3RD PERSON", mode == THIRD);

            // preview
            rect(mat, buf, 8, 40, 188, 141, 0xFF000000, false);
            if (cameraTexture() != 0) image(mat, buf, previewId, 8, 40, 188, 141, true, false, false);
            if (Recorder.isRecording()) {
                badge(mat, buf, 12, 44, 64, 56, 3, 0xC0000000);
                badgeRect(mat, buf, 15, 47, 21, 53, (System.currentTimeMillis() / 500 % 2 == 0) ? RED : 0xFF7A1F22, false);
                text(mat, buf, font, Recorder.elapsedText(), 25, 46, TEXT, false);
            }

            // FOV and smoothing
            card(mat, buf, 194, 8, 252, 48, 4, BTN, false);
            text(mat, buf, font, "FOV", 198, 11, DIM, false);
            button(mat, buf, font, B_FOV_MINUS, "-", false);
            button(mat, buf, font, B_FOV_PLUS, "+", false);
            textC(mat, buf, font, String.valueOf(fov()), 223, 30, TEXT, false);
            card(mat, buf, 194, 54, 252, 94, 4, BTN, false);
            text(mat, buf, font, tr ? "YUMUŞAK" : "SMOOTH", 198, 57, DIM, false);
            button(mat, buf, font, B_SM_MINUS, "-", false);
            button(mat, buf, font, B_SM_PLUS, "+", false);
            textC(mat, buf, font, smooth == 0 ? (tr ? "YOK" : "OFF") : String.valueOf(smooth), 223, 76, TEXT, false);
            button(mat, buf, font, B_FLIP, tr ? "ÇEVİR" : "FLIP", flip);
            button(mat, buf, font, B_CLOSE, tr ? "KAPAT" : "CLOSE", false);

            // bottom row
            button(mat, buf, font, B_HOLD, held ? (tr ? "BIRAK" : "RELEASE") : (tr ? "TUT" : "HOLD"), held);
            button(mat, buf, font, B_HD, "HD", hd);
            button(mat, buf, font, B_PHOTO, tr ? "FOTO" : "PHOTO", false);
            boolean rec = Recorder.isRecording();
            int[] r = rectOf(B_RECORD);
            card(mat, buf, r[1], r[2], r[3], r[4], 4, rec ? RED : BTN, false);
            textC(mat, buf, font, rec ? (tr ? "■ DURDUR " : "■ STOP ") + Recorder.elapsedText()
                    : (tr ? "● KAYIT" : "● RECORD"), (r[1] + r[3]) / 2f, (r[2] + r[4]) / 2f - 4, rec ? TEXT : 0xFFFF6B70, false);
            textC(mat, buf, font, "CraftXR Camera", W / 2f, H - 4, 0x80FFFFFF, false);
            // handles (touch one to pick the panel up)
            textC(mat, buf, font, "≡", -12, 86, 0xB0FFFFFF, false);
            textC(mat, buf, font, "≡", W + 12, 86, 0xB0FFFFFF, false);
            if (phase == 3) {
                for (double[] c : cursors) {
                    if (c == null) continue;
                    float cx = (float) c[0], cy = (float) c[1];
                    int col = c[2] > 0 ? 0xFF34D399 : 0xFFFFFFFF;
                    Draw.rect(mat, buf, cx - 4, cy - 4, cx + 4, cy + 4, 0xFF000000, true);
                    Draw.rect(mat, buf, cx - 3, cy - 3, cx + 3, cy + 3, col, true);
                }
            }
            buf.method_22993();
        }
    }

    private static int[] rectOf(int id) {
        for (int[] b : BUTTONS) if (b[0] == id) return b;
        throw new IllegalArgumentException("button " + id);
    }

    private static void button(Matrix4f mat, class_4597 buf, class_327 font, int id, String text, boolean on) {
        int[] b = rectOf(id);
        boolean hover = touching == id;
        card(mat, buf, b[1], b[2], b[3], b[4], 4, on ? ON : hover ? 0xFF3D3660 : BTN, false);
        textC(mat, buf, font, text, (b[1] + b[3]) / 2f, (b[2] + b[4]) / 2f - 4, TEXT, false);
    }

    private static int phase;

    private static void card(Matrix4f m, class_4597 buf, float x0, float y0, float x1, float y1, float r, int argb, boolean unused) {
        if (phase == 0) Draw.card(m, buf, x0, y0, x1, y1, r, argb, true);
    }

    private static void rect(Matrix4f m, class_4597 buf, float x0, float y0, float x1, float y1, int argb, boolean unused) {
        if (phase == 0) Draw.rect(m, buf, x0, y0, x1, y1, argb, true);
    }

    private static void image(Matrix4f m, class_4597 buf, class_2960 tex, float x0, float y0, float x1, float y1,
                              boolean flipV, boolean mirrorU, boolean unused) {
        if (phase == 1) Draw.image(m, buf, tex, x0, y0, x1, y1, flipV, mirrorU, true);
    }

    private static void badge(Matrix4f m, class_4597 buf, float x0, float y0, float x1, float y1, float r, int argb) {
        if (phase == 2) Draw.card(m, buf, x0, y0, x1, y1, r, argb, true);
    }

    private static void badgeRect(Matrix4f m, class_4597 buf, float x0, float y0, float x1, float y1, int argb, boolean unused) {
        if (phase == 2) Draw.rect(m, buf, x0, y0, x1, y1, argb, true);
    }

    private static void text(Matrix4f m, class_4597 buf, class_327 font, String t, float x, float y, int argb, boolean unused) {
        if (phase == 3) Draw.text(m, buf, font, t, x, y, argb, true);
    }

    private static void textC(Matrix4f m, class_4597 buf, class_327 font, String t, float cx, float y, int argb, boolean unused) {
        if (phase == 3) Draw.textCentered(m, buf, font, t, cx, y, argb, true);
    }

    // ---- Math -------------------------------------------------------------------------------

    private static final double[] Y180 = {0, 1, 0, 0};

    private static double scale() {
        try {
            VRClientAPI vr = VRClientAPI.instance();
            return vr == null ? 1 : vr.getWorldScale();
        } catch (RuntimeException | LinkageError e) {
            return 1;
        }
    }

    /** {position, forward, rotation} of the head, or null outside VR. */
    private static double[][] head() {
        VRClientAPI vr = VRClientAPI.instance();
        if (vr == null || !vr.isVRActive()) return null;
        VRPose pose = vr.getWorldRenderPose();
        VRBodyPartData h = pose == null ? null : pose.getHead();
        if (h == null) return null;
        class_243 p = h.getPos();
        Quaternionfc r = h.getRotation();
        Vector3f x = r.transform(1f, 0f, 0f, new Vector3f());
        Vector3f y = r.transform(0f, 1f, 0f, new Vector3f());
        Vector3f z = r.transform(0f, 0f, 1f, new Vector3f());
        return new double[][]{{p.field_1352, p.field_1351, p.field_1350}, {-z.x, -z.y, -z.z},
                fromBasis(new double[]{x.x, x.y, x.z}, new double[]{y.x, y.y, y.z}, new double[]{z.x, z.y, z.z})};
    }

    private static double[] flat(double[] f) {
        double len = Math.sqrt(f[0] * f[0] + f[2] * f[2]);
        return len < 1e-4 ? new double[]{0, 0, -1} : new double[]{f[0] / len, 0, f[2] / len};
    }

    /** Upright rotation whose +Z (the panel face) points from {@code at} towards {@code eye}. */
    static double[] faceTowards(double[] at, double[] eye) {
        return lookAt(at, new double[]{2 * at[0] - eye[0], 2 * at[1] - eye[1], 2 * at[2] - eye[2]});
    }

    /** Rotation whose -Z points from {@code from} to {@code to}, +Y as close to up as possible. */
    static double[] lookAt(double[] from, double[] to) {
        double[] f = {to[0] - from[0], to[1] - from[1], to[2] - from[2]};
        double len = Math.sqrt(f[0] * f[0] + f[1] * f[1] + f[2] * f[2]);
        if (len < 1e-6) return new double[]{0, 0, 0, 1};
        double[] z = {-f[0] / len, -f[1] / len, -f[2] / len};
        double[] x = cross(new double[]{0, 1, 0}, z);
        double xl = Math.sqrt(x[0] * x[0] + x[1] * x[1] + x[2] * x[2]);
        x = xl < 1e-6 ? new double[]{1, 0, 0} : new double[]{x[0] / xl, x[1] / xl, x[2] / xl};
        return fromBasis(x, cross(z, x), z);
    }

    private static double[] cross(double[] a, double[] b) {
        return new double[]{a[1] * b[2] - a[2] * b[1], a[2] * b[0] - a[0] * b[2], a[0] * b[1] - a[1] * b[0]};
    }

    static double[] fromBasis(double[] x, double[] y, double[] z) {
        double m00 = x[0], m10 = x[1], m20 = x[2], m01 = y[0], m11 = y[1], m21 = y[2], m02 = z[0], m12 = z[1], m22 = z[2];
        double tr = m00 + m11 + m22, qx, qy, qz, qw;
        if (tr > 0) {
            double s = Math.sqrt(tr + 1) * 2;
            qw = 0.25 * s; qx = (m21 - m12) / s; qy = (m02 - m20) / s; qz = (m10 - m01) / s;
        } else if (m00 > m11 && m00 > m22) {
            double s = Math.sqrt(1 + m00 - m11 - m22) * 2;
            qw = (m21 - m12) / s; qx = 0.25 * s; qy = (m01 + m10) / s; qz = (m02 + m20) / s;
        } else if (m11 > m22) {
            double s = Math.sqrt(1 + m11 - m00 - m22) * 2;
            qw = (m02 - m20) / s; qx = (m01 + m10) / s; qy = 0.25 * s; qz = (m12 + m21) / s;
        } else {
            double s = Math.sqrt(1 + m22 - m00 - m11) * 2;
            qw = (m10 - m01) / s; qx = (m02 + m20) / s; qy = (m12 + m21) / s; qz = 0.25 * s;
        }
        return new double[]{qx, qy, qz, qw};
    }

    static double[] mul(double[] a, double[] b) {
        return new double[]{
                a[3] * b[0] + a[0] * b[3] + a[1] * b[2] - a[2] * b[1],
                a[3] * b[1] - a[0] * b[2] + a[1] * b[3] + a[2] * b[0],
                a[3] * b[2] + a[0] * b[1] - a[1] * b[0] + a[2] * b[3],
                a[3] * b[3] - a[0] * b[0] - a[1] * b[1] - a[2] * b[2]};
    }

    static double[] conj(double[] q) {
        return new double[]{-q[0], -q[1], -q[2], q[3]};
    }

    /** Rotates vector (x, y, z) by quaternion q. */
    static double[] rotate(double[] q, double x, double y, double z) {
        double[] r = mul(mul(q, new double[]{x, y, z, 0}), conj(q));
        return new double[]{r[0], r[1], r[2]};
    }

    static double[] nlerp(double[] a, double[] b, double t) {
        double dot = a[0] * b[0] + a[1] * b[1] + a[2] * b[2] + a[3] * b[3];
        double sign = dot < 0 ? -1 : 1;
        double[] r = new double[4];
        double len = 0;
        for (int k = 0; k < 4; k++) {
            r[k] = a[k] + (sign * b[k] - a[k]) * t;
            len += r[k] * r[k];
        }
        len = Math.sqrt(len);
        for (int k = 0; k < 4; k++) r[k] /= len;
        return r;
    }
}

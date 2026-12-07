package dev.craftxr.tools;

import net.minecraft.class_304;
import net.minecraft.class_309;
import net.minecraft.class_310;
import net.minecraft.class_3675;

import java.lang.reflect.Method;
import java.util.Arrays;

/**
 * CraftXR Tools: one unbound key binding, "CraftXR Menu", that opens the CraftXR Menu ({@link Menus}): the F3
 * functions, quick commands, game rules and a Bedrock-style coordinates / day counter. VR controllers have no
 * F keys, so the binding is meant for Vivecraft's radial menu (CraftXR puts it there once, see {@link RadialSlot}). Everything that touches Vivecraft goes through reflection, so the mod also
 * loads without it.
 */
public final class CraftXRTools {
    /** Shown as is in Minecraft's Controls list and in Vivecraft's radial menu (no lang file needed). */
    public static final String KEY_NAME = "CraftXR Menu";
    /** The name of version 1 (F3 menu only); {@link RadialSlot} renames it in the radial menu. */
    static final String OLD_KEY_NAME = "CraftXR F3";
    private static final String CATEGORY = "key.categories.misc"; // unknown categories break the Controls sort

    private static class_304 key;
    private static Method processF3;
    private static boolean processF3Missing;

    private CraftXRTools() {}

    static void log(String msg) {
        System.out.println("[CraftXR Tools] " + msg);
    }

    private static synchronized class_304 key() {
        if (key == null) key = new class_304(KEY_NAME, class_3675.class_307.field_1668, -1, CATEGORY);
        return key;
    }

    /** GameOptions.load HEAD: adds the binding once, so the game loads and saves it like its own. */
    public static class_304[] withKey(class_304[] keys) {
        class_304 k = key();
        for (class_304 x : keys) {
            if (x == k) return keys;
        }
        class_304[] out = Arrays.copyOf(keys, keys.length + 1);
        out[keys.length] = k;
        return out;
    }

    /** WorldRenderer.render TAIL (each eye / camera pass). */
    public static void afterWorld(net.minecraft.class_4184 camera, org.joml.Matrix4f positionMatrix) {
        CameraRig.afterWorld(camera, positionMatrix);
        WristPanel.render(camera, positionMatrix);
    }

    /** Whether the CraftXR Camera is open (Vivecraft's own camera model is hidden then). */
    public static boolean cameraOpen() {
        return CameraRig.isOpen();
    }

    private static int keptOnLogged;

    /** Vivecraft tried to switch the camera off while the CraftXR Camera is open: logged (a few times) with the caller. */
    public static void cameraKeptOn(String what) {
        if (keptOnLogged >= 3) return;
        keptOnLogged++;
        StringBuilder b = new StringBuilder("camera: Vivecraft " + what + " while open");
        StackTraceElement[] st = new Throwable().getStackTrace();
        for (int k = 1; k < Math.min(st.length, 9); k++) b.append(" <- ").append(st[k]);
        log(b.toString());
    }

    /** MinecraftClient.tick HEAD. */
    public static void tick(class_310 mc) {
        PerfLog.tick(mc);
        CameraRig.tick(mc);
        WristPanel.tick(mc);
        if (key == null) return;
        RadialSlot.tick();
        boolean pressed = false;
        while (key.method_1436()) pressed = true;
        if (!pressed) return;
        releaseVivecraftHold();
        if (mc.field_1724 == null) return; // the menu acts on the world
        if (mc.field_1755 instanceof RadialScreen) return;
        mc.method_1507(Menus.main(mc));
    }

    /**
     * Vivecraft's radial menu "holds" a binding until it is pressed again; a menu opener should act like a
     * button, so let go of it right away (otherwise the next radial press would only release it).
     */
    private static void releaseVivecraftHold() {
        try {
            Class<?> mcvr = Class.forName("org.vivecraft.client_vr.provider.MCVR");
            Object vr = mcvr.getMethod("get").invoke(null);
            if (vr != null) {
                Object action = mcvr.getMethod("getInputAction", class_304.class).invoke(vr, key);
                if (action != null) action.getClass().getMethod("stopHoldingBinding", int.class).invoke(action, 0);
            }
        } catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
            // no Vivecraft (flat) or a different version: nothing is held
        }
        key.method_23481(false);
    }

    /** Runs a vanilla F3 + key combination (Keyboard.processF3), with the game's own chat feedback. */
    static void f3(class_310 mc, int glfwKey) {
        try {
            if (processF3 == null && !processF3Missing) {
                processF3 = class_309.class.getDeclaredMethod("method_1468", int.class);
                processF3.setAccessible(true);
            }
            if (processF3 != null) processF3.invoke(mc.field_1774, glfwKey);
        } catch (ReflectiveOperationException | RuntimeException e) {
            processF3Missing = true;
            log("F3 + " + glfwKey + " failed: " + e);
        }
    }

    static void command(class_310 mc, String command) {
        if (mc.field_1724 != null && mc.field_1724.field_3944 != null) mc.field_1724.field_3944.method_45730(command);
    }

    static boolean turkish(class_310 mc) {
        String lang = mc.field_1690 != null ? mc.field_1690.field_1883 : null;
        return lang != null && lang.startsWith("tr");
    }
}

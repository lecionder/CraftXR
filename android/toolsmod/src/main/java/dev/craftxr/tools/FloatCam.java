package dev.craftxr.tools;

import net.minecraft.class_243;
import net.minecraft.class_310;

import org.joml.Quaternionf;
import org.joml.Quaternionfc;
import org.joml.Vector3f;
import org.vivecraft.api.client.VRClientAPI;
import org.vivecraft.api.data.VRBodyPartData;
import org.vivecraft.api.data.VRPose;

import java.lang.reflect.Field;
import java.lang.reflect.Method;

/**
 * CraftXR Camera: drives Vivecraft's own floating camera (the one you grab with grip, with its live picture on its
 * back) so it can film you: <b>Fixed</b> (stays where you leave it), <b>Follow</b> (behind and above you),
 * <b>Selfie</b> (in front, looking at you) and <b>Steady</b> (your own view, with the shaking smoothed out).
 * Moves are eased every frame; grabbing the camera switches it to Fixed. Photos go to the instance's screenshots
 * (the launcher's gallery). Vivecraft internals are reached by reflection; without them this does nothing.
 */
final class FloatCam {
    static final int FIXED = 0, FOLLOW = 1, SELFIE = 2, STEADY = 3;
    static final int[] FOVS = {50, 70, 90, 110};
    /** Ease rates (1/s) for low / medium / high smoothing. */
    private static final double[] RATE = {14, 6, 2.5};
    private static final double[][] DIST = {{1.6, 0.5}, {2.6, 0.8}, {4.0, 1.3}}; // follow: back, up (metres)
    private static final double[] SELFIE_DIST = {0.9, 1.4, 2.2};

    private static Object tracker, settings, holder;
    private static Method isVisible, toggle, getPos, setPos, getRot, setRot, isMoving;
    private static Field fov, grab;
    private static boolean broken;
    private static long lastFrame;
    private static double[] pos;      // eased position
    private static double[] rot;      // eased rotation (x, y, z, w)

    private FloatCam() {}

    private static boolean bind() {
        if (tracker != null) return true;
        if (broken) return false;
        try {
            Class<?> h = Class.forName("org.vivecraft.client_vr.ClientDataHolderVR");
            holder = h.getMethod("getInstance").invoke(null);
            if (holder == null) return false;
            Object t = h.getField("cameraTracker").get(holder);
            settings = h.getField("vrSettings").get(holder);
            if (t == null || settings == null) return false;
            Class<?> c = t.getClass();
            isVisible = c.getMethod("isVisible");
            toggle = c.getMethod("toggleVisibility");
            getPos = c.getMethod("getPosition");
            setPos = c.getMethod("setPosition", class_243.class);
            getRot = c.getMethod("getRotation");
            setRot = c.getMethod("setRotation", Quaternionf.class);
            isMoving = c.getMethod("isMoving");
            fov = settings.getClass().getField("handCameraFov");
            grab = h.getField("grabScreenShot");
            tracker = t;
            return true;
        } catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
            broken = true;
            CraftXRTools.log("camera unavailable: " + e);
            return false;
        }
    }

    static boolean available() {
        return bind();
    }

    static boolean visible() {
        try {
            return bind() && (Boolean) isVisible.invoke(tracker);
        } catch (ReflectiveOperationException | RuntimeException e) {
            return false;
        }
    }

    /** Shows / hides the camera; a newly shown camera appears in front of you. */
    static void toggle(class_310 mc) {
        if (!bind()) return;
        try {
            boolean was = visible();
            toggle.invoke(tracker);
            if (!was) {
                pos = null;
                rot = null;
                bringHere();
            }
        } catch (ReflectiveOperationException | RuntimeException e) {
            CraftXRTools.log("camera toggle failed: " + e);
        }
    }

    /** Puts the camera 0.9 m in front of your face, looking at you, and switches to Fixed. */
    static void bringHere() {
        double[][] head = head();
        if (head == null || !bind()) return;
        double s = scale();
        double[] f = flat(head[1]);
        double[] p = {head[0][0] + f[0] * 0.9 * s, head[0][1] - 0.05 * s, head[0][2] + f[2] * 0.9 * s};
        Prefs.get().setCam(FIXED, Prefs.get().camSmooth, Prefs.get().camDist);
        apply(p, lookAt(p, head[0]));
        pos = null;
        rot = null;
    }

    static int fov() {
        try {
            return bind() ? Math.round(fov.getFloat(settings)) : 70;
        } catch (ReflectiveOperationException | RuntimeException e) {
            return 70;
        }
    }

    static void setFov(int degrees) {
        if (!bind()) return;
        try {
            fov.setFloat(settings, degrees);
            settings.getClass().getMethod("saveOptions").invoke(settings);
        } catch (ReflectiveOperationException | RuntimeException e) {
            CraftXRTools.log("camera fov failed: " + e);
        }
    }

    static void photo() {
        if (!visible()) return;
        try {
            grab.setBoolean(holder, true);
        } catch (ReflectiveOperationException | RuntimeException e) {
            CraftXRTools.log("camera photo failed: " + e);
        }
    }

    /** Every rendered pass (several per frame in VR): moves the camera once per frame. */
    static void frame() {
        if (broken || Prefs.get().camMode == FIXED || !bind()) return; // Fixed = Vivecraft's camera as it is
        long now = System.nanoTime();
        double dt = (now - lastFrame) / 1e9;
        if (dt < 0.004) return; // another pass of the same frame
        lastFrame = now;
        dt = Math.min(dt, 0.1);
        Prefs p = Prefs.get();
        try {
            if (!(Boolean) isVisible.invoke(tracker)) {
                pos = null;
                rot = null;
                return;
            }
            if ((Boolean) isMoving.invoke(tracker)) {
                if (p.camMode != FIXED) p.setCam(FIXED, p.camSmooth, p.camDist); // grabbed: it stays where you leave it
                pos = null;
                rot = null;
                return;
            }
            if (p.camMode == FIXED) return;
            double[][] head = head();
            if (head == null) return;
            double s = scale();
            double[] target;
            double[] q;
            double[] f = flat(head[1]);
            switch (p.camMode) {
                case FOLLOW: {
                    double[] d = DIST[clamp(p.camDist)];
                    target = new double[]{head[0][0] - f[0] * d[0] * s, head[0][1] + d[1] * s, head[0][2] - f[2] * d[0] * s};
                    q = lookAt(target, new double[]{head[0][0], head[0][1] - 0.15 * s, head[0][2]});
                    break;
                }
                case SELFIE: {
                    double d = SELFIE_DIST[clamp(p.camDist)];
                    target = new double[]{head[0][0] + f[0] * d * s, head[0][1] + 0.05 * s, head[0][2] + f[2] * d * s};
                    q = lookAt(target, head[0]);
                    break;
                }
                default: // STEADY: your view, smoothed
                    target = head[0];
                    q = head[2];
            }
            double a = 1 - Math.exp(-dt * RATE[clamp(p.camSmooth)]);
            if (pos == null || rot == null) {
                pos = target.clone();
                rot = q.clone();
            } else {
                for (int k = 0; k < 3; k++) pos[k] += (target[k] - pos[k]) * a;
                rot = nlerp(rot, q, a);
            }
            apply(pos, rot);
        } catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
            broken = true;
            CraftXRTools.log("camera control off: " + e);
        }
    }

    private static int clamp(int i) {
        return Math.max(0, Math.min(2, i));
    }

    private static void apply(double[] p, double[] q) {
        try {
            setPos.invoke(tracker, new class_243(p[0], p[1], p[2]));
            setRot.invoke(tracker, new Quaternionf((float) q[0], (float) q[1], (float) q[2], (float) q[3]));
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException(e);
        }
    }

    private static double scale() {
        try {
            VRClientAPI vr = VRClientAPI.instance();
            return vr == null ? 1 : vr.getWorldScale();
        } catch (RuntimeException | LinkageError e) {
            return 1;
        }
    }

    /** {position, forward direction, rotation (x,y,z,w)} of the head, or null outside VR. */
    private static double[][] head() {
        VRClientAPI vr = VRClientAPI.instance();
        if (vr == null || !vr.isVRActive()) return null;
        VRPose pose = vr.getWorldRenderPose();
        VRBodyPartData h = pose == null ? null : pose.getHead();
        if (h == null) return null;
        class_243 p = h.getPos();
        Quaternionfc r = h.getRotation();
        Vector3f fwd = r.transform(0f, 0f, -1f, new Vector3f());
        Vector3f x = r.transform(1f, 0f, 0f, new Vector3f());
        Vector3f y = r.transform(0f, 1f, 0f, new Vector3f());
        Vector3f z = r.transform(0f, 0f, 1f, new Vector3f());
        return new double[][]{{p.field_1352, p.field_1351, p.field_1350}, {fwd.x, fwd.y, fwd.z},
                fromBasis(new double[]{x.x, x.y, x.z}, new double[]{y.x, y.y, y.z}, new double[]{z.x, z.y, z.z})};
    }

    /** The direction on the ground plane (so the camera does not dive when you look down). */
    private static double[] flat(double[] f) {
        double len = Math.sqrt(f[0] * f[0] + f[2] * f[2]);
        return len < 1e-4 ? new double[]{0, 0, -1} : new double[]{f[0] / len, 0, f[2] / len};
    }

    /** Rotation whose -Z points from {@code from} to {@code to}, +Y as close to up as possible. */
    static double[] lookAt(double[] from, double[] to) {
        double[] f = {to[0] - from[0], to[1] - from[1], to[2] - from[2]};
        double len = Math.sqrt(f[0] * f[0] + f[1] * f[1] + f[2] * f[2]);
        if (len < 1e-6) return new double[]{0, 0, 0, 1};
        double[] z = {-f[0] / len, -f[1] / len, -f[2] / len};
        double[] x = cross(new double[]{0, 1, 0}, z);
        double xl = Math.sqrt(x[0] * x[0] + x[1] * x[1] + x[2] * x[2]);
        if (xl < 1e-6) x = new double[]{1, 0, 0};
        else x = new double[]{x[0] / xl, x[1] / xl, x[2] / xl};
        double[] y = cross(z, x);
        return fromBasis(x, y, z);
    }

    private static double[] cross(double[] a, double[] b) {
        return new double[]{a[1] * b[2] - a[2] * b[1], a[2] * b[0] - a[0] * b[2], a[0] * b[1] - a[1] * b[0]};
    }

    /** Quaternion (x, y, z, w) of the rotation matrix with columns x, y, z. */
    static double[] fromBasis(double[] x, double[] y, double[] z) {
        double m00 = x[0], m10 = x[1], m20 = x[2];
        double m01 = y[0], m11 = y[1], m21 = y[2];
        double m02 = z[0], m12 = z[1], m22 = z[2];
        double tr = m00 + m11 + m22, qx, qy, qz, qw;
        if (tr > 0) {
            double s = Math.sqrt(tr + 1) * 2;
            qw = 0.25 * s;
            qx = (m21 - m12) / s;
            qy = (m02 - m20) / s;
            qz = (m10 - m01) / s;
        } else if (m00 > m11 && m00 > m22) {
            double s = Math.sqrt(1 + m00 - m11 - m22) * 2;
            qw = (m21 - m12) / s;
            qx = 0.25 * s;
            qy = (m01 + m10) / s;
            qz = (m02 + m20) / s;
        } else if (m11 > m22) {
            double s = Math.sqrt(1 + m11 - m00 - m22) * 2;
            qw = (m02 - m20) / s;
            qx = (m01 + m10) / s;
            qy = 0.25 * s;
            qz = (m12 + m21) / s;
        } else {
            double s = Math.sqrt(1 + m22 - m00 - m11) * 2;
            qw = (m10 - m01) / s;
            qx = (m02 + m20) / s;
            qy = (m12 + m21) / s;
            qz = 0.25 * s;
        }
        return new double[]{qx, qy, qz, qw};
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

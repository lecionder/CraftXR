package dev.craftxr.tools;

import net.minecraft.class_276;
import net.minecraft.class_310;

import org.lwjgl.opengl.GL30;

import java.io.File;
import java.nio.ByteBuffer;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

/**
 * Films the CraftXR Camera's picture to {@code <instance>/recordings/*.mp4} (H.264, no sound). Each captured frame
 * is scaled into our own framebuffer, read back through two pixel-pack buffers (the read lags one frame, so the
 * GPU never stalls the game) and handed to {@code libcraftxrrec.so}, which converts and encodes it with Android's
 * hardware encoder on its own thread.
 */
final class Recorder {
    private static final int FPS = 30;
    private static boolean loaded, loadFailed;
    private static boolean recording;
    private static int width, height;
    private static int fbo, rbo;
    private static final int[] pbo = new int[2];
    private static int frameIndex;
    private static long startNanos, lastCapture;
    private static String file;
    private static long pendingPts; // time of the frame waiting in the other pixel buffer

    private Recorder() {}

    private static native String nStart(String path, int width, int height, int fps, int bitrate);

    /** Hands over one RGBA frame (rows bottom-up); false if the encoder is still busy (the frame is dropped). */
    private static native boolean nFrame(ByteBuffer rgba, long ptsUs);

    private static native String nStop();

    static boolean isRecording() {
        return recording;
    }

    static String elapsedText() {
        long s = recording ? (System.nanoTime() - startNanos) / 1_000_000_000L : 0;
        return String.format(Locale.ROOT, "%d:%02d", s / 60, s % 60);
    }

    private static boolean load() {
        if (loaded) return true;
        if (loadFailed) return false;
        String dir = System.getProperty("org.lwjgl.librarypath", System.getProperty("java.library.path", ""));
        for (String d : dir.split(File.pathSeparator)) {
            File f = new File(d, "libcraftxrrec.so");
            if (!f.isFile()) continue;
            try {
                System.load(f.getAbsolutePath());
                loaded = true;
                return true;
            } catch (UnsatisfiedLinkError e) {
                CraftXRTools.log("recorder: " + e);
            }
        }
        loadFailed = true;
        return false;
    }

    /** Starts a recording; returns null, or why it could not start. */
    static String start(int w, int h) {
        if (recording) return null;
        if (!load()) return "libcraftxrrec.so";
        File dir = new File(class_310.method_1551().field_1697, "recordings");
        if (!dir.isDirectory() && !dir.mkdirs()) return "recordings/";
        File out = new File(dir, new SimpleDateFormat("yyyy-MM-dd_HH.mm.ss", Locale.ROOT).format(new Date()) + ".mp4");
        String err = nStart(out.getAbsolutePath(), w, h, FPS, w >= 1920 ? 16_000_000 : 8_000_000);
        if (err != null) return err;
        try {
            setUpGl(w, h);
        } catch (RuntimeException | LinkageError e) {
            nStop();
            out.delete();
            freeGl();
            return e.toString();
        }
        width = w;
        height = h;
        file = out.getName();
        frameIndex = 0;
        startNanos = System.nanoTime();
        lastCapture = 0;
        recording = true;
        CraftXRTools.log("recording " + w + "x" + h + " → " + out);
        return null;
    }

    /** Stops; returns the file name (in recordings/), or null if nothing was written. */
    static String stop() {
        if (!recording) return null;
        recording = false;
        freeGl();
        String err = nStop();
        if (err != null) {
            CraftXRTools.log("recording failed: " + err);
            return null;
        }
        CraftXRTools.log("recording saved: " + file);
        return file;
    }

    private static void setUpGl(int w, int h) {
        int prevRead = GL30.glGetInteger(GL30.GL_READ_FRAMEBUFFER_BINDING);
        int prevDraw = GL30.glGetInteger(GL30.GL_DRAW_FRAMEBUFFER_BINDING);
        try {
            rbo = GL30.glGenRenderbuffers();
            GL30.glBindRenderbuffer(GL30.GL_RENDERBUFFER, rbo);
            GL30.glRenderbufferStorage(GL30.GL_RENDERBUFFER, GL30.GL_RGBA8, w, h);
            GL30.glBindRenderbuffer(GL30.GL_RENDERBUFFER, 0);
            fbo = GL30.glGenFramebuffers();
            GL30.glBindFramebuffer(GL30.GL_FRAMEBUFFER, fbo);
            GL30.glFramebufferRenderbuffer(GL30.GL_FRAMEBUFFER, GL30.GL_COLOR_ATTACHMENT0, GL30.GL_RENDERBUFFER, rbo);
            int status = GL30.glCheckFramebufferStatus(GL30.GL_FRAMEBUFFER);
            if (status != GL30.GL_FRAMEBUFFER_COMPLETE) throw new IllegalStateException("framebuffer 0x" + Integer.toHexString(status));
            int prevPack = GL30.glGetInteger(GL30.GL_PIXEL_PACK_BUFFER_BINDING);
            for (int k = 0; k < 2; k++) {
                pbo[k] = GL30.glGenBuffers();
                GL30.glBindBuffer(GL30.GL_PIXEL_PACK_BUFFER, pbo[k]);
                GL30.glBufferData(GL30.GL_PIXEL_PACK_BUFFER, (long) w * h * 4, GL30.GL_STREAM_READ);
            }
            GL30.glBindBuffer(GL30.GL_PIXEL_PACK_BUFFER, prevPack);
        } finally {
            GL30.glBindFramebuffer(GL30.GL_READ_FRAMEBUFFER, prevRead);
            GL30.glBindFramebuffer(GL30.GL_DRAW_FRAMEBUFFER, prevDraw);
        }
    }

    private static void freeGl() {
        try {
            if (fbo != 0) GL30.glDeleteFramebuffers(fbo);
            if (rbo != 0) GL30.glDeleteRenderbuffers(rbo);
            for (int k = 0; k < 2; k++) if (pbo[k] != 0) GL30.glDeleteBuffers(pbo[k]);
        } catch (RuntimeException | LinkageError e) {
            CraftXRTools.log("recorder cleanup: " + e);
        }
        fbo = rbo = 0;
        pbo[0] = pbo[1] = 0;
    }

    /** Once per frame, on the render thread: films the camera's latest picture (at most {@value #FPS} per second). */
    static void capture(class_276 source) {
        if (!recording || source == null) return;
        long now = System.nanoTime();
        if (lastCapture != 0 && now - lastCapture < 1_000_000_000L / FPS - 2_000_000L) return;
        lastCapture = now;
        int prevRead = GL30.glGetInteger(GL30.GL_READ_FRAMEBUFFER_BINDING);
        int prevDraw = GL30.glGetInteger(GL30.GL_DRAW_FRAMEBUFFER_BINDING);
        int prevPack = GL30.glGetInteger(GL30.GL_PIXEL_PACK_BUFFER_BINDING);
        int prevAlign = GL30.glGetInteger(GL30.GL_PACK_ALIGNMENT);
        boolean scissor = GL30.glIsEnabled(GL30.GL_SCISSOR_TEST);
        try {
            if (scissor) GL30.glDisable(GL30.GL_SCISSOR_TEST);
            GL30.glBindFramebuffer(GL30.GL_READ_FRAMEBUFFER, source.field_1476);
            GL30.glBindFramebuffer(GL30.GL_DRAW_FRAMEBUFFER, fbo);
            // fit the camera picture into width x height, keeping its shape (centre crop)
            int sw = source.field_1482, sh = source.field_1481;
            int cw = sw, ch = sh;
            if ((long) sw * height > (long) sh * width) cw = (int) ((long) sh * width / height);
            else ch = (int) ((long) sw * height / width);
            int sx = (sw - cw) / 2, sy = (sh - ch) / 2;
            GL30.glBlitFramebuffer(sx, sy, sx + cw, sy + ch, 0, 0, width, height, GL30.GL_COLOR_BUFFER_BIT, GL30.GL_LINEAR);

            GL30.glBindFramebuffer(GL30.GL_READ_FRAMEBUFFER, fbo);
            GL30.glPixelStorei(GL30.GL_PACK_ALIGNMENT, 4);
            int write = frameIndex & 1, read = write ^ 1;
            GL30.glBindBuffer(GL30.GL_PIXEL_PACK_BUFFER, pbo[write]);
            GL30.glReadPixels(0, 0, width, height, GL30.GL_RGBA, GL30.GL_UNSIGNED_BYTE, 0L);
            if (frameIndex > 0) {
                GL30.glBindBuffer(GL30.GL_PIXEL_PACK_BUFFER, pbo[read]);
                ByteBuffer px = GL30.glMapBufferRange(GL30.GL_PIXEL_PACK_BUFFER, 0, (long) width * height * 4, GL30.GL_MAP_READ_BIT);
                if (px != null) {
                    nFrame(px, pendingPts);
                    GL30.glUnmapBuffer(GL30.GL_PIXEL_PACK_BUFFER);
                }
            }
            pendingPts = (now - startNanos) / 1000L;
            frameIndex++;
        } catch (RuntimeException | LinkageError e) {
            CraftXRTools.log("recording stopped: " + e);
            stop();
        } finally {
            GL30.glBindBuffer(GL30.GL_PIXEL_PACK_BUFFER, prevPack);
            GL30.glPixelStorei(GL30.GL_PACK_ALIGNMENT, prevAlign);
            GL30.glBindFramebuffer(GL30.GL_READ_FRAMEBUFFER, prevRead);
            GL30.glBindFramebuffer(GL30.GL_DRAW_FRAMEBUFFER, prevDraw);
            if (scissor) GL30.glEnable(GL30.GL_SCISSOR_TEST);
        }
    }
}

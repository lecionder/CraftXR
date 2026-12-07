// Compile-time stub (never packaged): the LWJGL 3 OpenGL calls CraftXR Tools uses; the game brings LWJGL.
package org.lwjgl.opengl;

import java.nio.ByteBuffer;

public class GL30 {
    public static final int GL_RGBA = 0x1908, GL_UNSIGNED_BYTE = 0x1401, GL_LINEAR = 0x2601, GL_COLOR_BUFFER_BIT = 0x4000,
            GL_SCISSOR_TEST = 0x0C11, GL_RGBA8 = 0x8058, GL_FRAMEBUFFER = 0x8D40, GL_READ_FRAMEBUFFER = 0x8CA8,
            GL_DRAW_FRAMEBUFFER = 0x8CA9, GL_READ_FRAMEBUFFER_BINDING = 0x8CAA, GL_DRAW_FRAMEBUFFER_BINDING = 0x8CA6,
            GL_RENDERBUFFER = 0x8D41, GL_COLOR_ATTACHMENT0 = 0x8CE0, GL_FRAMEBUFFER_COMPLETE = 0x8CD5,
            GL_PIXEL_PACK_BUFFER = 0x88EB, GL_PIXEL_PACK_BUFFER_BINDING = 0x88ED, GL_STREAM_READ = 0x88E1,
            GL_MAP_READ_BIT = 0x0001, GL_READ_BUFFER = 0x0C02, GL_PACK_ALIGNMENT = 0x0D05;

    public static int glGenFramebuffers() { throw new AssertionError(); }
    public static void glDeleteFramebuffers(int fb) { throw new AssertionError(); }
    public static void glBindFramebuffer(int target, int fb) { throw new AssertionError(); }
    public static int glCheckFramebufferStatus(int target) { throw new AssertionError(); }
    public static int glGenRenderbuffers() { throw new AssertionError(); }
    public static void glDeleteRenderbuffers(int rb) { throw new AssertionError(); }
    public static void glBindRenderbuffer(int target, int rb) { throw new AssertionError(); }
    public static void glRenderbufferStorage(int target, int format, int w, int h) { throw new AssertionError(); }
    public static void glFramebufferRenderbuffer(int target, int attachment, int rbTarget, int rb) { throw new AssertionError(); }
    public static void glBlitFramebuffer(int sx0, int sy0, int sx1, int sy1, int dx0, int dy0, int dx1, int dy1, int mask, int filter) { throw new AssertionError(); }
    public static int glGetInteger(int pname) { throw new AssertionError(); }
    public static boolean glIsEnabled(int cap) { throw new AssertionError(); }
    public static void glEnable(int cap) { throw new AssertionError(); }
    public static void glDisable(int cap) { throw new AssertionError(); }
    public static void glReadBuffer(int mode) { throw new AssertionError(); }
    public static void glPixelStorei(int pname, int value) { throw new AssertionError(); }
    public static void glReadPixels(int x, int y, int w, int h, int format, int type, long offset) { throw new AssertionError(); }
    public static int glGenBuffers() { throw new AssertionError(); }
    public static void glDeleteBuffers(int b) { throw new AssertionError(); }
    public static void glBindBuffer(int target, int b) { throw new AssertionError(); }
    public static void glBufferData(int target, long size, int usage) { throw new AssertionError(); }
    public static ByteBuffer glMapBufferRange(int target, long offset, long length, int access) { throw new AssertionError(); }
    public static boolean glUnmapBuffer(int target) { throw new AssertionError(); }
}

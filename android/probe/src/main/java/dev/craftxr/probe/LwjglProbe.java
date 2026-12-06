package dev.craftxr.probe;

import org.lwjgl.Version;
import org.lwjgl.glfw.GLFWErrorCallback;
import org.lwjgl.opengl.GL;
import org.lwjgl.opengl.GLCapabilities;
import org.lwjgl.stb.STBEasyFont;
import org.lwjgl.system.MemoryStack;
import org.lwjgl.system.MemoryUtil;

import java.nio.ByteBuffer;
import java.util.Map;

import static org.lwjgl.glfw.GLFW.*;
import static org.lwjgl.opengl.GL32C.*;

/**
 * The window/GL path Minecraft takes at startup, through LWJGL 3.3.3:
 * GLFW (CraftXR's libglfw.so) -> EGL/desktop GL (MobileGlues) -> LWJGL capabilities -> draw + read back.
 * Also exercises libffi upcalls (GLFW error callback) and a second JNI module (stb).
 */
final class LwjglProbe {
    private LwjglProbe() {}

    static Object run(Map<String, Object> out) {
        out.put("lwjglVersion", Version.getVersion());
        final int[] callbackErrors = {0};
        GLFWErrorCallback cb = GLFWErrorCallback.create((code, desc) -> {
            callbackErrors[0]++;
            System.out.println("[probe] GLFW error 0x" + Integer.toHexString(code) + ": " + MemoryUtil.memUTF8(desc));
        });
        glfwSetErrorCallback(cb);
        long window = 0;
        try {
            if (!glfwInit()) throw new IllegalStateException("glfwInit failed");
            out.put("glfwVersion", glfwGetVersionString());

            // Invalid hint on purpose: native GLFW calls back into Java through a libffi closure.
            glfwWindowHint(0x7FFF_0001, 0);
            if (callbackErrors[0] != 1) throw new IllegalStateException("error callback did not fire");

            glfwDefaultWindowHints();
            glfwWindowHint(GLFW_CONTEXT_VERSION_MAJOR, 3);
            glfwWindowHint(GLFW_CONTEXT_VERSION_MINOR, 2);
            glfwWindowHint(GLFW_OPENGL_PROFILE, GLFW_OPENGL_CORE_PROFILE);
            glfwWindowHint(GLFW_OPENGL_FORWARD_COMPAT, GLFW_TRUE);
            window = glfwCreateWindow(854, 480, "CraftXR probe", 0, 0);
            if (window == 0) throw new IllegalStateException("glfwCreateWindow failed");
            glfwMakeContextCurrent(window);
            glfwSwapInterval(0);

            GLCapabilities caps = GL.createCapabilities();
            if (!caps.OpenGL32) throw new IllegalStateException("OpenGL 3.2 not reported");
            out.put("lwjglGlVersion", glGetString(GL_VERSION));
            out.put("lwjglGlRenderer", glGetString(GL_RENDERER));

            int[] fb = new int[2];
            try (MemoryStack s = MemoryStack.stackPush()) {
                java.nio.IntBuffer w = s.mallocInt(1), h = s.mallocInt(1);
                glfwGetFramebufferSize(window, w, h);
                fb[0] = w.get(0);
                fb[1] = h.get(0);
            }
            glViewport(0, 0, fb[0], fb[1]);
            glClearColor(0.2f, 0.6f, 1.0f, 1.0f);
            glClear(GL_COLOR_BUFFER_BIT);
            ByteBuffer px = MemoryUtil.memAlloc(4);
            try {
                glReadPixels(fb[0] / 2, fb[1] / 2, 1, 1, GL_RGBA, GL_UNSIGNED_BYTE, px);
                String pixel = (px.get(0) & 0xFF) + "," + (px.get(1) & 0xFF) + "," + (px.get(2) & 0xFF);
                out.put("lwjglPixel", pixel);
                if (!"51,153,255".equals(pixel)) throw new IllegalStateException("unexpected pixel " + pixel);
            } finally {
                MemoryUtil.memFree(px);
            }
            int err = glGetError();
            if (err != GL_NO_ERROR) throw new IllegalStateException("GL error 0x" + Integer.toHexString(err));
            glfwSwapBuffers(window);
            glfwPollEvents();

            ByteBuffer verts = MemoryUtil.memAlloc(270 * 16);
            try {
                int quads = STBEasyFont.stb_easy_font_print(0, 0, "CraftXR", null, verts);
                if (quads <= 0) throw new IllegalStateException("stb produced no quads");
                out.put("lwjglStbQuads", quads);
            } finally {
                MemoryUtil.memFree(verts);
            }
            return "GLFW " + fb[0] + "x" + fb[1] + ", " + glGetString(GL_VERSION) + ", callbacks ok";
        } finally {
            if (window != 0) {
                glfwMakeContextCurrent(0);
                glfwDestroyWindow(window);
            }
            glfwTerminate();
            glfwSetErrorCallback(null);
            cb.free();
        }
    }
}

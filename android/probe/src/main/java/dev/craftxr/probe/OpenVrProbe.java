package dev.craftxr.probe;

import org.lwjgl.openvr.OpenVR;
import org.lwjgl.openvr.Texture;
import org.lwjgl.openvr.TrackedDevicePose;
import org.lwjgl.opengl.GL;
import org.lwjgl.system.MemoryStack;

import java.nio.IntBuffer;
import java.util.Map;

import static org.lwjgl.glfw.GLFW.*;
import static org.lwjgl.opengl.GL32C.*;
import static org.lwjgl.openvr.VR.*;
import static org.lwjgl.openvr.VRCompositor.*;
import static org.lwjgl.openvr.VRSystem.*;

/**
 * The VR path Vivecraft's OpenVR backend (MCOpenVR / OpenVRStereoRenderer) takes, through LWJGL openvr:
 * VR_InitInternal -> OpenVR.create -> recommended eye size -> GL eye textures on the MobileGlues context
 * -> EGL handles to OpenComposite (same hook as Vivecraft's VLoader.setEGLGlobal) -> WaitGetPoses +
 * Submit per eye for a few seconds -> VR_ShutdownInternal.
 * OpenComposite turns that into an OpenXR session on the Quest runtime.
 */
final class OpenVrProbe {
    static {
        // JNI methods bind only to libraries loaded through System.load/loadLibrary (LWJGL's dlopen does not
        // count). Same library instance LWJGL uses; Vivecraft's VLoader does System.loadLibrary("openvr_api").
        System.load(System.getProperty("org.lwjgl.openvr.libname"));
    }

    private OpenVrProbe() {}

    /** In libopenvr_api.so (CraftXR glue): captures the current EGL display/config/context for OpenXR. */
    static native int nativeBindEgl();

    /** In libopenvr_api.so: centre pixel of a GL texture read through native GLES (0xRRGGBBAA). */
    static native int nativeGlesPixel(int texture, int width, int height);

    static Object run(Map<String, Object> out, int seconds) {
        long window = 0;
        boolean vrUp = false;
        int[] textures = new int[2];
        int fbo = 0;
        try (MemoryStack s = MemoryStack.stackPush()) {
            // Same window/context setup as Minecraft (and LwjglProbe).
            if (!glfwInit()) throw new IllegalStateException("glfwInit failed");
            glfwDefaultWindowHints();
            glfwWindowHint(GLFW_CONTEXT_VERSION_MAJOR, 3);
            glfwWindowHint(GLFW_CONTEXT_VERSION_MINOR, 2);
            glfwWindowHint(GLFW_OPENGL_PROFILE, GLFW_OPENGL_CORE_PROFILE);
            glfwWindowHint(GLFW_OPENGL_FORWARD_COMPAT, GLFW_TRUE);
            window = glfwCreateWindow(854, 480, "CraftXR OpenVR probe", 0, 0);
            if (window == 0) throw new IllegalStateException("glfwCreateWindow failed");
            glfwMakeContextCurrent(window);
            GL.createCapabilities();

            long t0 = System.nanoTime();
            IntBuffer err = s.mallocInt(1);
            int token = VR_InitInternal(err, EVRApplicationType_VRApplication_Scene);
            if (err.get(0) != 0) {
                throw new IllegalStateException("VR_InitInternal: " + VR_GetVRInitErrorAsEnglishDescription(err.get(0)));
            }
            vrUp = true;
            OpenVR.create(token);
            out.put("openvrInitMs", (System.nanoTime() - t0) / 1_000_000);
            if (OpenVR.VRSystem == null || OpenVR.VRCompositor == null) {
                throw new IllegalStateException("IVRSystem/IVRCompositor missing");
            }

            IntBuffer w = s.mallocInt(1), h = s.mallocInt(1);
            VRSystem_GetRecommendedRenderTargetSize(w, h);
            int width = w.get(0), height = h.get(0);
            out.put("openvrEyeSize", width + "x" + height);
            if (width <= 0 || height <= 0) throw new IllegalStateException("bad eye size " + width + "x" + height);

            // Eye textures exactly like OpenVRStereoRenderer: GL_RGBA8, linear filtering.
            glGenTextures(textures);
            for (int tex : textures) {
                glBindTexture(GL_TEXTURE_2D, tex);
                glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MIN_FILTER, GL_LINEAR);
                glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MAG_FILTER, GL_LINEAR);
                glTexImage2D(GL_TEXTURE_2D, 0, GL_RGBA8, width, height, 0, GL_RGBA, GL_UNSIGNED_BYTE, (java.nio.ByteBuffer) null);
            }
            glBindTexture(GL_TEXTURE_2D, 0);
            fbo = glGenFramebuffers();

            // OpenComposite copies eye textures by name with native GLES. Check that a texture made through
            // MobileGlues is the same object under that name: clear it, read it back through GLES.
            glBindFramebuffer(GL_FRAMEBUFFER, fbo);
            glFramebufferTexture2D(GL_FRAMEBUFFER, GL_COLOR_ATTACHMENT0, GL_TEXTURE_2D, textures[0], 0);
            glViewport(0, 0, width, height);
            glClearColor(0.2f, 0.6f, 1.0f, 1.0f);
            glClear(GL_COLOR_BUFFER_BIT);
            glBindFramebuffer(GL_FRAMEBUFFER, 0);
            glFinish();
            int px = nativeGlesPixel(textures[0], width, height);
            String pixel = ((px >>> 24) & 0xFF) + "," + ((px >>> 16) & 0xFF) + "," + ((px >>> 8) & 0xFF);
            out.put("openvrTexturePixel", pixel);
            if (!"51,153,255".equals(pixel)) {
                throw new IllegalStateException("eye texture differs through native GLES: " + pixel
                        + " (MobileGlues texture names do not match GLES)");
            }

            int bind = nativeBindEgl();
            if (bind != 0) throw new IllegalStateException("EGL bind failed (" + bind + ")");

            Texture[] eyeTex = { Texture.calloc(s), Texture.calloc(s) };
            for (int i = 0; i < 2; i++) {
                eyeTex[i].handle(textures[i]);
                eyeTex[i].eType(ETextureType_TextureType_OpenGL);
                eyeTex[i].eColorSpace(EColorSpace_ColorSpace_Gamma);
            }
            TrackedDevicePose.Buffer poses = TrackedDevicePose.calloc(k_unMaxTrackedDeviceCount, s);

            int frames = 0, poseErrors = 0, submitErrors = 0, lastSubmitError = 0, validPoses = 0;
            long start = System.nanoTime(), end = start + seconds * 1_000_000_000L;
            while (System.nanoTime() < end) {
                if (VRCompositor_WaitGetPoses(poses, null) != 0) poseErrors++;
                if (poses.get(k_unTrackedDeviceIndex_Hmd).bPoseIsValid()) validPoses++;
                float t = (System.nanoTime() - start) / 1e9f;
                for (int eye = 0; eye < 2; eye++) {
                    glBindFramebuffer(GL_FRAMEBUFFER, fbo);
                    glFramebufferTexture2D(GL_FRAMEBUFFER, GL_COLOR_ATTACHMENT0, GL_TEXTURE_2D, textures[eye], 0);
                    glViewport(0, 0, width, height);
                    // Green -> teal pulse, the right eye slightly brighter (shows both eyes arrive).
                    float pulse = 0.5f + 0.5f * (float) Math.sin(t * 3.0);
                    glClearColor(0.1f, 0.55f + 0.25f * pulse, 0.35f + 0.1f * eye, 1f);
                    glClear(GL_COLOR_BUFFER_BIT);
                    glBindFramebuffer(GL_FRAMEBUFFER, 0);
                    int e = VRCompositor_Submit(eye == 0 ? EVREye_Eye_Left : EVREye_Eye_Right, eyeTex[eye], null, 0);
                    if (e != 0) {
                        submitErrors++;
                        lastSubmitError = e;
                    }
                }
                VRCompositor_PostPresentHandoff();
                frames++;
            }
            double secs = (System.nanoTime() - start) / 1e9;
            int glErr = glGetError();
            out.put("openvrFrames", frames);
            out.put("openvrFps", Math.round(frames / secs * 10) / 10.0);
            out.put("openvrHmdPosesValid", validPoses);
            out.put("openvrPoseErrors", poseErrors);
            out.put("openvrSubmitErrors", submitErrors);
            if (glErr != GL_NO_ERROR) throw new IllegalStateException("GL error 0x" + Integer.toHexString(glErr));
            if (frames < 30) throw new IllegalStateException("only " + frames + " frames");
            if (submitErrors > 0) throw new IllegalStateException(submitErrors + " submit errors, last " + lastSubmitError);
            return width + "x" + height + " per eye, texture names shared with GLES, " + frames + " frames in " + Math.round(secs * 10) / 10.0
                    + " s, HMD pose valid in " + validPoses + " frames";
        } finally {
            if (vrUp) {
                OpenVR.destroy();
                VR_ShutdownInternal();
            }
            if (fbo != 0) glDeleteFramebuffers(fbo);
            if (textures[0] != 0) glDeleteTextures(textures);
            if (window != 0) {
                glfwMakeContextCurrent(0);
                glfwDestroyWindow(window);
            }
            glfwTerminate();
        }
    }
}

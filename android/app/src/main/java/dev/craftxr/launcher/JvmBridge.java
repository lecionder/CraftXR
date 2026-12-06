package dev.craftxr.launcher;

/**
 * Java side of {@code libcraftxr.so} (src/main/jni/jvm_launcher.c). Used only in the ":game"
 * process: it loads HotSpot from the downloaded runtime and runs a main class there.
 */
final class JvmBridge {
    static {
        System.loadLibrary("craftxr");
    }

    private JvmBridge() {}

    /**
     * Boots a Java VM and runs {@code mainClass.main(args)} on a dedicated 8 MB-stack thread,
     * blocking until the VM is destroyed. JVM stdout/stderr go to logcat ({@code CraftXR/JVM})
     * and {@code logFile}. If Java code calls {@code System.exit}, this process ends.
     *
     * @param errorOut length-1 array that receives a boot error message, if any
     * @return 0 success, &gt;0 main threw, &lt;0 the VM could not be started
     */
    static native int nativeRun(String javaHome, String libraryPath, String[] vmOptions, String mainClass,
                                String[] args, String logFile, String[] errorOut);

    /**
     * Loads MobileGlues, creates an OpenGL 3.2 core context on an offscreen surface, compiles
     * GLSL 150 shaders, draws into a framebuffer and reads a pixel back. Returns flat JSON
     * ({@code glOk}, {@code glVersion}, {@code glRenderer}, {@code glError}, ...).
     */
    static native String nativeGlProbe(String mobileGluesDir);

    /**
     * chdir() for the whole process. Minecraft resolves config/, logs/, saves/ … against the working
     * directory, so the game process must be in the instance folder before the JVM starts.
     * @return 0 on success, otherwise errno
     */
    static native int nativeChdir(String dir);
}

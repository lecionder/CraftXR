package dev.craftxr.probe;

import org.lwjgl.PointerBuffer;
import org.lwjgl.openal.AL;
import org.lwjgl.openal.ALC;
import org.lwjgl.openal.ALCCapabilities;
import org.lwjgl.system.MemoryStack;
import org.lwjgl.system.MemoryUtil;
import org.lwjgl.util.freetype.FT_Bitmap;
import org.lwjgl.util.freetype.FT_Face;

import java.io.File;
import java.nio.ByteBuffer;
import java.nio.IntBuffer;
import java.nio.ShortBuffer;
import java.nio.file.Files;
import java.util.Map;

import static org.lwjgl.openal.AL10.*;
import static org.lwjgl.openal.ALC10.*;
import static org.lwjgl.util.freetype.FreeType.*;

/** FreeType (Minecraft's TTF fonts) and OpenAL Soft (all game audio) through LWJGL 3.3.3. */
final class MediaProbe {
    private MediaProbe() {}

    private static final String[] FONTS = {"/system/fonts/Roboto-Regular.ttf", "/system/fonts/DroidSans.ttf"};

    /** Loads a system TTF from memory (as Minecraft does) and renders one glyph. */
    static Object freetype(Map<String, Object> out) throws Exception {
        File font = null;
        for (String f : FONTS) if (new File(f).isFile()) { font = new File(f); break; }
        if (font == null) {
            File[] any = new File("/system/fonts").listFiles((d, n) -> n.endsWith(".ttf"));
            if (any == null || any.length == 0) throw new IllegalStateException("no system .ttf font");
            font = any[0];
        }
        byte[] bytes = Files.readAllBytes(font.toPath());
        ByteBuffer data = MemoryUtil.memAlloc(bytes.length).put(bytes);
        data.flip();
        long lib = 0, face = 0;
        try (MemoryStack s = MemoryStack.stackPush()) {
            PointerBuffer p = s.mallocPointer(1);
            check(FT_Init_FreeType(p), "FT_Init_FreeType");
            lib = p.get(0);
            IntBuffer ma = s.mallocInt(1), mi = s.mallocInt(1), pa = s.mallocInt(1);
            FT_Library_Version(lib, ma, mi, pa);
            String version = ma.get(0) + "." + mi.get(0) + "." + pa.get(0);
            out.put("freetypeVersion", version);
            check(FT_New_Memory_Face(lib, data, 0, p), "FT_New_Memory_Face");
            face = p.get(0);
            FT_Face f = FT_Face.create(face);
            check(FT_Set_Pixel_Sizes(f, 0, 32), "FT_Set_Pixel_Sizes");
            check(FT_Load_Char(f, 'A', FT_LOAD_RENDER), "FT_Load_Char");
            FT_Bitmap bmp = f.glyph().bitmap();
            if (bmp.width() <= 0 || bmp.rows() <= 0) throw new IllegalStateException("empty glyph bitmap");
            String glyph = "'A' " + bmp.width() + "x" + bmp.rows() + " px";
            out.put("freetypeGlyph", glyph);
            return "FreeType " + version + ", " + font.getName() + ", " + glyph;
        } finally {
            if (face != 0) FT_Done_Face(FT_Face.create(face));
            if (lib != 0) FT_Done_FreeType(lib);
            MemoryUtil.memFree(data);
        }
    }

    private static void check(int err, String what) {
        if (err != 0) throw new IllegalStateException(what + " failed: FreeType error " + err);
    }

    /** Opens the default device and plays 0.25 s of silence to completion (proves the output stream runs). */
    static Object openal(Map<String, Object> out) throws Exception {
        long device = alcOpenDevice((ByteBuffer) null);
        if (device == 0) throw new IllegalStateException("alcOpenDevice failed");
        long context = 0;
        int source = 0, buffer = 0;
        try {
            ALCCapabilities alcCaps = ALC.createCapabilities(device);
            context = alcCreateContext(device, (IntBuffer) null);
            if (context == 0 || !alcMakeContextCurrent(context)) throw new IllegalStateException("ALC context failed");
            AL.createCapabilities(alcCaps);
            String deviceName = alcGetString(device, ALC_DEVICE_SPECIFIER);
            out.put("openalDevice", deviceName);
            out.put("openalVersion", alGetString(AL_VERSION));
            out.put("openalRenderer", alGetString(AL_RENDERER));

            int rate = 44100;
            ShortBuffer pcm = MemoryUtil.memAllocShort(rate / 4); // zeros = silence
            try {
                MemoryUtil.memSet(pcm, 0);
                buffer = alGenBuffers();
                alBufferData(buffer, AL_FORMAT_MONO16, pcm, rate);
            } finally {
                MemoryUtil.memFree(pcm);
            }
            source = alGenSources();
            alSourcei(source, AL_BUFFER, buffer);
            long t0 = System.nanoTime();
            alSourcePlay(source);
            int state = alGetSourcei(source, AL_SOURCE_STATE);
            if (state != AL_PLAYING && state != AL_STOPPED) throw new IllegalStateException("source did not start");
            while ((state = alGetSourcei(source, AL_SOURCE_STATE)) == AL_PLAYING) {
                if (System.nanoTime() - t0 > 3_000_000_000L) throw new IllegalStateException("playback did not finish in 3 s");
                Thread.sleep(10);
            }
            long ms = (System.nanoTime() - t0) / 1_000_000;
            int err = alGetError();
            if (err != AL_NO_ERROR) throw new IllegalStateException("AL error 0x" + Integer.toHexString(err));
            out.put("openalPlaybackMs", ms);
            return alGetString(AL_RENDERER) + " " + alGetString(AL_VERSION) + " on \"" + deviceName + "\", 250 ms buffer played in " + ms + " ms";
        } finally {
            if (source != 0) alDeleteSources(source);
            if (buffer != 0) alDeleteBuffers(buffer);
            if (context != 0) {
                alcMakeContextCurrent(0);
                alcDestroyContext(context);
            }
            alcCloseDevice(device);
        }
    }
}

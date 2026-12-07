package dev.craftxr.minecraft.launch;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.io.File;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.Reader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

/**
 * After Minecraft stops with an error: recognises common causes in the game's logs (Fabric dependency and mixin
 * errors, memory, graphics, disk, damaged files) so the launcher can suggest a fix. Pure Java, unit-tested.
 */
public final class CrashAdvisor {
    public enum Kind { MISSING_DEPENDENCY, INCOMPATIBLE_MOD, MIXIN_FAILURE, DUPLICATE_MOD, OUT_OF_MEMORY, KILLED, GRAPHICS, DISK_FULL, CORRUPT_FILE }

    /** One finding. {@code modId}: the mod to disable (when known); {@code other}: the missing/conflicting mod. */
    public static final class Advice {
        public final Kind kind;
        public final String modId;
        public final String other;

        Advice(Kind kind, String modId, String other) {
            this.kind = kind;
            this.modId = modId;
            this.other = other;
        }
    }

    /** Mods CraftXR itself needs; never offered for disabling. */
    public static final Set<String> PROTECTED = new HashSet<>(Arrays.asList("minecraft", "java", "fabricloader", "vivecraft"));

    private static final Pattern MOD_REF = Pattern.compile("Mod '([^']+)' \\(([a-z0-9_.\\-]+)\\)");
    private static final Pattern MISSING = Pattern.compile("requires (?:any version|version [^,]*?)?\\s*(?:of )?(?:mod )?'?([^',()]+?)'?(?: \\(([a-z0-9_.\\-]+)\\))?, which is missing");
    private static final Pattern CONFLICT = Pattern.compile("is incompatible with (?:any version|version [^,]*?)?\\s*(?:of )?(?:mod )?'?([^',()]+?)'?(?: \\(([a-z0-9_.\\-]+)\\))?,");
    private static final Pattern MIXIN_MOD = Pattern.compile("(?:Mixin apply for mod ([a-z0-9_.\\-]+) failed|from mod ([a-z0-9_.\\-]+)\\])");

    private CrashAdvisor() {}

    /** Findings for the combined log text and the game's exit code, most specific first, without duplicates. */
    public static List<Advice> analyze(String text, int exitCode) {
        Map<String, Advice> out = new LinkedHashMap<>();
        String t = text == null ? "" : text;
        for (String line : t.split("\n")) {
            Matcher who = MOD_REF.matcher(line);
            String modId = who.find() ? who.group(2) : null;
            Matcher m;
            if (modId != null && (m = MISSING.matcher(line)).find()) {
                String dep = m.group(2) != null ? m.group(2) : m.group(1).trim();
                put(out, new Advice(Kind.MISSING_DEPENDENCY, modId, dep));
            } else if (modId != null && (m = CONFLICT.matcher(line)).find()) {
                String other = m.group(2) != null ? m.group(2) : m.group(1).trim();
                put(out, new Advice(Kind.INCOMPATIBLE_MOD, modId, other));
            }
            if (line.contains("Mixin") || line.contains("mixin")) {
                Matcher mx = MIXIN_MOD.matcher(line);
                if (mx.find() && (line.contains("fail") || line.contains("Error") || line.contains("Exception"))) {
                    String id = mx.group(1) != null ? mx.group(1) : mx.group(2);
                    put(out, new Advice(Kind.MIXIN_FAILURE, id, null));
                }
            }
        }
        String lower = t.toLowerCase(Locale.ROOT);
        if (lower.contains("duplicate mod") || lower.contains("duplicate mods") || lower.contains("present multiple times")) {
            put(out, new Advice(Kind.DUPLICATE_MOD, null, null));
        }
        if (t.contains("java.lang.OutOfMemoryError")) put(out, new Advice(Kind.OUT_OF_MEMORY, null, null));
        if (exitCode == 137 || exitCode == -9 || lower.contains("lowmemorykiller") || lower.contains("killed by signal 9")) {
            put(out, new Advice(Kind.KILLED, null, null));
        }
        if (lower.contains("no space left on device") || lower.contains("enospc")) put(out, new Advice(Kind.DISK_FULL, null, null));
        if (t.contains("ZipException") || lower.contains("zip end header") || lower.contains("invalid or corrupt jarfile")
                || lower.contains("unexpected end of zlib")) {
            put(out, new Advice(Kind.CORRUPT_FILE, null, null));
        }
        if (lower.contains("glfw error") || t.contains("GL_OUT_OF_MEMORY") || lower.contains("failed to create the opengl")
                || lower.contains("no opengl context") || lower.contains("shader compilation failed")) {
            put(out, new Advice(Kind.GRAPHICS, null, null));
        }
        return new ArrayList<>(out.values());
    }

    private static void put(Map<String, Advice> out, Advice a) {
        if (a.modId != null && PROTECTED.contains(a.modId) && a.kind != Kind.MISSING_DEPENDENCY) return;
        out.putIfAbsent(a.kind + "/" + a.modId + "/" + a.other, a);
    }

    /** Fabric mod id → jar in {@code modsDir} (from each jar's fabric.mod.json); unreadable jars are skipped. */
    public static Map<String, File> modFiles(File modsDir) {
        Map<String, File> out = new LinkedHashMap<>();
        File[] jars = modsDir.listFiles((d, n) -> n.endsWith(".jar"));
        if (jars == null) return out;
        Arrays.sort(jars);
        for (File jar : jars) {
            try (ZipFile z = new ZipFile(jar)) {
                ZipEntry e = z.getEntry("fabric.mod.json");
                if (e == null) continue;
                try (Reader r = new InputStreamReader(z.getInputStream(e), StandardCharsets.UTF_8)) {
                    JsonObject o = JsonParser.parseReader(r).getAsJsonObject();
                    if (o.has("id")) out.put(o.get("id").getAsString(), jar);
                }
            } catch (IOException | RuntimeException ignored) {
                // not a Fabric mod or damaged: nothing to offer
            }
        }
        return out;
    }

    /**
     * The mod the player added most recently (newest *.jar in {@code modsDir} that CraftXR did not install itself):
     * the usual suspect when the game stops right after a mod was added. Null if there is none.
     * @param managedFiles file names CraftXR manages (install marker's managedMods, CraftXR Tools)
     */
    public static File newestUserMod(File modsDir, Set<String> managedFiles) {
        File[] jars = modsDir.listFiles((d, n) -> n.endsWith(".jar") && !managedFiles.contains(n));
        File best = null;
        if (jars != null) for (File j : jars) if (best == null || j.lastModified() > best.lastModified()) best = j;
        return best;
    }

    /** Disables a mod reversibly: Fabric only loads *.jar, so the file gets a ".disabled" suffix. */
    public static File disable(File jar) throws IOException {
        File to = new File(jar.getPath() + ".disabled");
        if (!jar.getName().endsWith(".jar") || to.exists() || !jar.renameTo(to)) {
            throw new IOException("Could not disable " + jar.getName());
        }
        return to;
    }

    /** The last {@code maxBytes} of a text file ("" if missing). */
    public static String tail(File f, int maxBytes) {
        if (f == null || !f.isFile()) return "";
        try (java.io.RandomAccessFile raf = new java.io.RandomAccessFile(f, "r")) {
            long len = raf.length();
            long from = Math.max(0, len - maxBytes);
            byte[] buf = new byte[(int) (len - from)];
            raf.seek(from);
            raf.readFully(buf);
            return new String(buf, StandardCharsets.UTF_8);
        } catch (IOException e) {
            return "";
        }
    }
}

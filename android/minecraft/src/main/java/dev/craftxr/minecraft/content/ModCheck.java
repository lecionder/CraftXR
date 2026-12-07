package dev.craftxr.minecraft.content;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;
import java.util.zip.ZipInputStream;

/**
 * Looks at the Fabric mods of an instance the way Fabric Loader will ({@code fabric.mod.json} of every
 * {@code mods/*.jar}, including the jars nested inside them) and reports, before the game starts, what would make
 * it refuse to load: a mod twice, a required mod missing, or two mods that declared they break each other.
 * Version ranges are understood in Fabric's usual forms; anything unusual counts as satisfied (no false alarms).
 */
public final class ModCheck {
    /** Provided by the game / loader itself, never a jar in mods/. */
    static final Set<String> BUILT_IN = new HashSet<>(Arrays.asList(
            "minecraft", "java", "fabricloader", "fabric-loader", "mixinextras"));
    private static final int MAX_NESTING = 3;

    public static final class Mod {
        public File file;            // the top-level jar in mods/
        public String id;
        public String version;
        public String name;
        public boolean nested;       // shipped inside another jar
        public final Map<String, List<String>> depends = new LinkedHashMap<>();
        public final Map<String, List<String>> breaks = new LinkedHashMap<>();
        public final List<String> provides = new ArrayList<>();

        public String label() {
            return name != null && !name.isEmpty() ? name : id;
        }
    }

    public enum Kind { DUPLICATE, MISSING, BREAKS }

    public static final class Problem {
        public final Kind kind;
        /** The mod that has the problem (for MISSING: the one that needs something). */
        public final Mod mod;
        /** DUPLICATE: the other copy; BREAKS: the mod it breaks; MISSING: null. */
        public final Mod other;
        /** MISSING: the mod id that is needed. */
        public final String missingId;
        /** MISSING: the needed version range, or null when any version (or the found one is too old/new). */
        public final String wanted;

        Problem(Kind kind, Mod mod, Mod other, String missingId, String wanted) {
            this.kind = kind;
            this.mod = mod;
            this.other = other;
            this.missingId = missingId;
            this.wanted = wanted;
        }

        @Override
        public String toString() {
            switch (kind) {
                case DUPLICATE: return mod.label() + " twice: " + mod.file.getName() + ", " + other.file.getName();
                case MISSING: if (missingId.equals("minecraft")) return mod.label() + " is made for Minecraft " + wanted;
                    return mod.label() + " needs " + missingId + (wanted != null ? " " + wanted : "");
                default: return mod.label() + " does not work with " + other.label();
            }
        }
    }

    private ModCheck() {}

    /** Every mod in {@code modsDir} (only *.jar: Fabric ignores ".disabled" files). */
    public static List<Mod> scan(File modsDir) {
        List<Mod> out = new ArrayList<>();
        File[] jars = modsDir.listFiles((d, n) -> n.toLowerCase(Locale.ROOT).endsWith(".jar"));
        if (jars == null) return out;
        Arrays.sort(jars);
        for (File jar : jars) {
            try (ZipFile z = new ZipFile(jar)) {
                ZipEntry e = z.getEntry("fabric.mod.json");
                if (e == null) continue;
                byte[] json;
                try (InputStream in = z.getInputStream(e)) {
                    json = readAll(in);
                }
                Mod m = parse(json, jar, false);
                if (m == null) continue;
                out.add(m);
                nested(z, json, jar, out, 1);
            } catch (IOException | RuntimeException ignored) {
                // not a readable mod jar: Fabric reports it itself
            }
        }
        return out;
    }

    private static void nested(ZipFile z, byte[] json, File top, List<Mod> out, int depth) throws IOException {
        for (String path : jarsOf(json)) {
            ZipEntry e = z.getEntry(path);
            if (e == null) continue;
            try (InputStream in = z.getInputStream(e)) {
                nestedStream(readAll(in), top, out, depth);
            }
        }
    }

    private static void nestedStream(byte[] jarBytes, File top, List<Mod> out, int depth) throws IOException {
        if (depth > MAX_NESTING) return;
        Map<String, byte[]> entries = new HashMap<>();
        byte[] json = null;
        try (ZipInputStream zin = new ZipInputStream(new ByteArrayInputStream(jarBytes))) {
            for (ZipEntry e; (e = zin.getNextEntry()) != null; ) {
                if (e.getName().equals("fabric.mod.json")) json = readAll(zin);
                else if (e.getName().endsWith(".jar")) entries.put(e.getName(), readAll(zin));
            }
        }
        if (json == null) return;
        Mod m = parse(json, top, true);
        if (m == null) return;
        out.add(m);
        for (String path : jarsOf(json)) {
            byte[] inner = entries.get(path);
            if (inner != null) nestedStream(inner, top, out, depth + 1);
        }
    }

    private static List<String> jarsOf(byte[] json) {
        List<String> out = new ArrayList<>();
        try {
            JsonObject o = JsonParser.parseString(new String(json, StandardCharsets.UTF_8)).getAsJsonObject();
            if (o.has("jars")) for (JsonElement j : o.getAsJsonArray("jars")) {
                if (j.isJsonObject() && j.getAsJsonObject().has("file")) out.add(j.getAsJsonObject().get("file").getAsString());
            }
        } catch (RuntimeException ignored) {
            // no nested jars
        }
        return out;
    }

    static Mod parse(byte[] json, File file, boolean nested) {
        try {
            JsonObject o = JsonParser.parseString(new String(json, StandardCharsets.UTF_8)).getAsJsonObject();
            if (!o.has("id")) return null;
            Mod m = new Mod();
            m.file = file;
            m.nested = nested;
            m.id = o.get("id").getAsString();
            m.version = o.has("version") ? o.get("version").getAsString() : "0";
            m.name = o.has("name") ? o.get("name").getAsString() : null;
            relations(o, "depends", m.depends);
            relations(o, "breaks", m.breaks);
            if (o.has("provides")) for (JsonElement p : o.getAsJsonArray("provides")) m.provides.add(p.getAsString());
            return m;
        } catch (RuntimeException e) {
            return null;
        }
    }

    private static void relations(JsonObject o, String key, Map<String, List<String>> into) {
        if (!o.has(key) || !o.get(key).isJsonObject()) return;
        for (Map.Entry<String, JsonElement> e : o.getAsJsonObject(key).entrySet()) {
            List<String> ranges = new ArrayList<>();
            if (e.getValue().isJsonArray()) {
                JsonArray a = e.getValue().getAsJsonArray();
                for (JsonElement r : a) ranges.add(r.getAsString());
            } else {
                ranges.add(e.getValue().getAsString());
            }
            into.put(e.getKey(), ranges);
        }
    }

    /**
     * What would stop Fabric from starting.
     * @param mcVersion the instance's Minecraft version (mods made for another one are reported), or null
     */
    public static List<Problem> check(List<Mod> mods, String mcVersion) {
        List<Problem> out = new ArrayList<>();
        Map<String, Mod> topById = new HashMap<>();
        Map<String, List<Mod>> byId = new HashMap<>();
        for (Mod m : mods) {
            byId.computeIfAbsent(m.id, k -> new ArrayList<>()).add(m);
            for (String p : m.provides) byId.computeIfAbsent(p, k -> new ArrayList<>()).add(m);
            if (m.nested) continue;
            Mod first = topById.get(m.id);
            if (first != null && first.file != m.file) out.add(new Problem(Kind.DUPLICATE, first, m, null, null));
            else topById.put(m.id, m);
        }
        Set<String> reported = new HashSet<>();
        for (Mod m : mods) {
            for (Map.Entry<String, List<String>> d : m.depends.entrySet()) {
                String id = d.getKey();
                if (id.equals("minecraft") && mcVersion != null) {
                    if (!matchesAny(mcVersion, d.getValue(), true) && reported.add(m.id + ">minecraft")) {
                        out.add(new Problem(Kind.MISSING, m, null, id, String.join(" or ", d.getValue())));
                    }
                    continue;
                }
                if (BUILT_IN.contains(id)) continue;
                List<Mod> have = byId.get(id);
                boolean ok = false;
                if (have != null) for (Mod h : have) if (h.id.equals(id) ? matchesAny(h.version, d.getValue(), true) : true) ok = true;
                if (!ok && reported.add(m.id + ">" + id)) {
                    String wanted = have == null ? null : String.join(" or ", d.getValue());
                    out.add(new Problem(Kind.MISSING, m, null, id, wanted));
                }
            }
            for (Map.Entry<String, List<String>> b : m.breaks.entrySet()) {
                List<Mod> have = byId.get(b.getKey());
                if (have == null) continue;
                for (Mod h : have) {
                    if (h.file == m.file) continue;
                    if (matchesAny(h.version, b.getValue(), false) && reported.add(m.id + "!" + h.id)) {
                        out.add(new Problem(Kind.BREAKS, m, h, null, null));
                    }
                }
            }
        }
        return out;
    }

    /** Fabric's mod-id → Modrinth project slug for a missing dependency (usually the same). */
    public static String modrinthSlug(String modId) {
        if (modId.equals("fabric") || modId.startsWith("fabric-") && modId.endsWith("-api") || modId.startsWith("fabric-api")) return "fabric-api";
        if (modId.equals("cloth-config2") || modId.equals("cloth_config")) return "cloth-config";
        if (modId.equals("modmenu")) return "modmenu";
        return modId.replace('_', '-');
    }

    // ---- Versions ---------------------------------------------------------------------------

    /** @param lenient result for a range this parser does not understand */
    static boolean matchesAny(String version, List<String> ranges, boolean lenient) {
        for (String r : ranges) {
            Boolean m = matches(version, r);
            if (m == null ? lenient : m) return true;
        }
        return false;
    }

    /** Null when the range (or version) is not in a form understood here. */
    static Boolean matches(String version, String range) {
        range = range.trim();
        if (range.isEmpty() || range.equals("*")) return true;
        for (String part : range.split("\\s+")) {
            Boolean m = matchOne(version, part);
            if (m == null) return null;
            if (!m) return false;
        }
        return true;
    }

    private static Boolean matchOne(String version, String c) {
        String op = "";
        for (String o : new String[]{">=", "<=", ">", "<", "=", "~", "^"}) {
            if (c.startsWith(o)) {
                op = o;
                break;
            }
        }
        String v = c.substring(op.length());
        int[] have = nums(version);
        if (have == null) return null;
        if (v.endsWith(".x") || v.endsWith(".X") || v.endsWith(".*")) {
            int[] prefix = nums(v.substring(0, v.length() - 2));
            if (prefix == null) return null;
            for (int k = 0; k < prefix.length; k++) if (part(have, k) != prefix[k]) return false;
            return true;
        }
        int[] want = nums(v);
        if (want == null) return null;
        int cmp = compare(have, want);
        switch (op) {
            case ">=": return cmp >= 0;
            case "<=": return cmp <= 0;
            case ">": return cmp > 0;
            case "<": return cmp < 0;
            case "~": return cmp >= 0 && part(have, 0) == part(want, 0) && part(have, 1) == part(want, 1);
            case "^": return cmp >= 0 && part(have, 0) == part(want, 0);
            default: return cmp == 0;
        }
    }

    /** "0.5.3+mc1.21" → [0,5,3]; null when it does not start with a number. */
    static int[] nums(String v) {
        int cut = v.length();
        for (int k = 0; k < v.length(); k++) {
            char ch = v.charAt(k);
            if (ch == '-' || ch == '+') {
                cut = k;
                break;
            }
        }
        String core = v.substring(0, cut);
        if (core.isEmpty() || !Character.isDigit(core.charAt(0))) return null;
        String[] parts = core.split("\\.");
        int[] out = new int[parts.length];
        for (int k = 0; k < parts.length; k++) {
            String p = parts[k].replaceAll("[^0-9].*$", "");
            if (p.isEmpty()) return null;
            try {
                out[k] = Integer.parseInt(p);
            } catch (NumberFormatException e) {
                return null;
            }
        }
        return out;
    }

    /** Numeric comparison of two mod versions; 0 when either is not numeric. */
    public static int compareVersions(String a, String b) {
        int[] x = nums(a), y = nums(b);
        return x == null || y == null ? 0 : compare(x, y);
    }

    private static int part(int[] v, int k) {
        return k < v.length ? v[k] : 0;
    }

    private static int compare(int[] a, int[] b) {
        for (int k = 0; k < Math.max(a.length, b.length); k++) {
            int d = Integer.compare(part(a, k), part(b, k));
            if (d != 0) return d;
        }
        return 0;
    }

    private static byte[] readAll(InputStream in) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        byte[] buf = new byte[16384];
        for (int n; (n = in.read(buf)) > 0; ) out.write(buf, 0, n);
        return out.toByteArray();
    }
}

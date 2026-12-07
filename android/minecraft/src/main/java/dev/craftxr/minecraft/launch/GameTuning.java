package dev.craftxr.minecraft.launch;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.google.gson.reflect.TypeToken;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import dev.craftxr.core.LauncherConfig;

/**
 * Launcher settings that live in the game's own config files: Vivecraft's {@code vivecraft-client-config.json}
 * (comfort, render scale) and Minecraft's {@code options.txt} (render/simulation distance, particles).
 *
 * <p>A value is written only when it differs from what the launcher wrote last time (recorded in
 * {@link #RECORD}), so a change the player makes in the game stays until they change that setting here.
 */
public final class GameTuning {
    public static final String RECORD = ".craftxr-tuning.json";
    static final String OPTIONS = "options.txt";
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();

    private GameTuning() {}

    /** Vivecraft config keys and values (Vivecraft stores every value as a string). */
    public static Map<String, String> vivecraft(LauncherConfig c) {
        Map<String, String> m = new LinkedHashMap<>();
        m.put("renderScaleFactor", String.format(Locale.US, "%.2f", c.renderScale));
        m.put("vrWorldRotationIncrement", String.format(Locale.US, "%.1f", (float) c.turnDegrees));
        m.put("seated", String.valueOf(c.seated));
        m.put("seatedFreeMove", String.valueOf(c.freeMoveOnly));
        m.put("forceStandingFreeMove", String.valueOf(c.freeMoveOnly));
        m.put("vrFreeMoveMode", c.moveWithHead ? "HMD" : "CONTROLLER");
        m.put("fovReduction", String.valueOf(c.comfortVignette));
        m.put("reverseHands", String.valueOf(c.leftHanded));
        m.put("menuWorldSelection", c.menuWorld ? "BOTH" : "NONE");
        return m;
    }

    /** Minecraft options.txt keys and values. */
    public static Map<String, String> options(LauncherConfig c) {
        Map<String, String> m = new LinkedHashMap<>();
        m.put("renderDistance", String.valueOf(c.renderDistance));
        m.put("simulationDistance", String.valueOf(c.simulationDistance));
        m.put("particles", c.reducedParticles ? "1" : "0"); // 0 all, 1 decreased, 2 minimal
        // A language picked in the launcher also applies in game; "system" leaves Minecraft's own choice alone.
        if ("tr".equals(c.language)) m.put("lang", "tr_tr");
        else if ("en".equals(c.language)) m.put("lang", "en_us");
        return m;
    }

    private static final class Record {
        Map<String, String> vivecraft = new LinkedHashMap<>();
        Map<String, String> options = new LinkedHashMap<>();
    }

    /**
     * Writes the values that changed since the last launch into the game's config files.
     *
     * @return the keys written (for the log)
     */
    public static List<String> apply(File gameDir, Map<String, String> vivecraft, Map<String, String> options) throws IOException {
        File recordFile = new File(gameDir, RECORD);
        Record last = readRecord(recordFile);
        List<String> written = new ArrayList<>();

        Map<String, String> v = changed(vivecraft, last.vivecraft);
        if (!v.isEmpty()) {
            VivecraftDefaults.ensure(gameDir);
            File cfg = new File(gameDir, VivecraftDefaults.CONFIG);
            JsonObject json;
            try {
                JsonElement e = JsonParser.parseString(new String(Files.readAllBytes(cfg.toPath()), StandardCharsets.UTF_8));
                json = e.isJsonObject() ? e.getAsJsonObject() : null;
            } catch (RuntimeException e) {
                json = null;
            }
            if (json == null) throw new IOException("Vivecraft config is not readable: " + cfg);
            for (Map.Entry<String, String> e : v.entrySet()) json.addProperty(e.getKey(), e.getValue());
            Files.write(cfg.toPath(), GSON.toJson(json).getBytes(StandardCharsets.UTF_8));
            written.addAll(v.keySet());
        }

        Map<String, String> o = changed(options, last.options);
        if (!o.isEmpty()) {
            File f = new File(gameDir, OPTIONS);
            List<String> lines = f.isFile() ? Files.readAllLines(f.toPath(), StandardCharsets.UTF_8) : new ArrayList<>();
            Map<String, String> todo = new LinkedHashMap<>(o);
            for (int i = 0; i < lines.size(); i++) {
                String line = lines.get(i);
                int colon = line.indexOf(':');
                if (colon <= 0) continue;
                String key = line.substring(0, colon);
                if (todo.containsKey(key)) lines.set(i, key + ":" + todo.remove(key));
            }
            for (Map.Entry<String, String> e : todo.entrySet()) lines.add(e.getKey() + ":" + e.getValue());
            Files.write(f.toPath(), lines, StandardCharsets.UTF_8);
            written.addAll(o.keySet());
        }

        Record now = new Record();
        if (vivecraft != null) now.vivecraft.putAll(vivecraft);
        if (options != null) now.options.putAll(options);
        Files.write(recordFile.toPath(), GSON.toJson(now).getBytes(StandardCharsets.UTF_8));
        return written;
    }

    private static Map<String, String> changed(Map<String, String> wanted, Map<String, String> last) {
        Map<String, String> out = new LinkedHashMap<>();
        if (wanted == null) return out;
        for (Map.Entry<String, String> e : wanted.entrySet()) {
            if (last == null || !e.getValue().equals(last.get(e.getKey()))) out.put(e.getKey(), e.getValue());
        }
        return out;
    }

    private static Record readRecord(File f) {
        if (!f.isFile()) return new Record();
        try {
            Record r = GSON.fromJson(new String(Files.readAllBytes(f.toPath()), StandardCharsets.UTF_8),
                    new TypeToken<Record>() {}.getType());
            return r != null ? r : new Record();
        } catch (IOException | RuntimeException e) {
            return new Record();
        }
    }
}

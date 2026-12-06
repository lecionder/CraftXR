package dev.craftxr.minecraft.launch;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.Arrays;
import java.util.List;

import dev.craftxr.core.LauncherConfig;
import dev.craftxr.core.PerfProfile;

public class GameTuningTest {
    @Rule public TemporaryFolder tmp = new TemporaryFolder();

    private static JsonObject vivecraft(File dir) throws Exception {
        return JsonParser.parseString(new String(Files.readAllBytes(new File(dir, VivecraftDefaults.CONFIG).toPath()),
                StandardCharsets.UTF_8)).getAsJsonObject();
    }

    @Test
    public void firstLaunchWritesEverythingAndKeepsOtherKeys() throws Exception {
        File dir = tmp.newFolder("game");
        Files.write(new File(dir, "options.txt").toPath(), Arrays.asList("version:3955", "renderDistance:12", "fov:0.0"));
        LauncherConfig c = new LauncherConfig();
        c.turnDegrees = 0;
        c.leftHanded = true;
        GameTuning.apply(dir, GameTuning.vivecraft(c), GameTuning.options(c));
        JsonObject v = vivecraft(dir);
        assertEquals("true", v.get("vrEnabled").getAsString());
        assertEquals("0.0", v.get("vrWorldRotationIncrement").getAsString());
        assertEquals("true", v.get("reverseHands").getAsString());
        assertEquals("1.00", v.get("renderScaleFactor").getAsString());
        List<String> opts = Files.readAllLines(new File(dir, "options.txt").toPath());
        assertEquals(Arrays.asList("version:3955", "renderDistance:8", "fov:0.0", "simulationDistance:6", "particles:0"), opts);
    }

    @Test
    public void unchangedSettingsLeaveInGameChangesAlone() throws Exception {
        File dir = tmp.newFolder("game");
        LauncherConfig c = new LauncherConfig();
        GameTuning.apply(dir, GameTuning.vivecraft(c), GameTuning.options(c));
        // The player changes things in the game.
        Files.write(new File(dir, VivecraftDefaults.CONFIG).toPath(),
                "{\"vrEnabled\":\"true\",\"reverseHands\":\"true\",\"seated\":\"true\"}".getBytes(StandardCharsets.UTF_8));
        Files.write(new File(dir, "options.txt").toPath(), Arrays.asList("renderDistance:4"));
        assertTrue(GameTuning.apply(dir, GameTuning.vivecraft(c), GameTuning.options(c)).isEmpty());
        assertEquals("true", vivecraft(dir).get("reverseHands").getAsString());

        // Then a profile changes in the launcher: only its keys are written.
        PerfProfile.apply(c, PerfProfile.BATTERY);
        List<String> written = GameTuning.apply(dir, GameTuning.vivecraft(c), GameTuning.options(c));
        assertTrue(written.contains("renderScaleFactor"));
        assertTrue(written.contains("renderDistance"));
        JsonObject v = vivecraft(dir);
        assertEquals("0.80", v.get("renderScaleFactor").getAsString());
        assertEquals("true", v.get("seated").getAsString());
        assertEquals(Arrays.asList("renderDistance:6", "simulationDistance:5", "particles:1"),
                Files.readAllLines(new File(dir, "options.txt").toPath()));
    }

    @Test
    public void profilesRoundTrip() {
        LauncherConfig c = new LauncherConfig();
        assertEquals(PerfProfile.BALANCED, PerfProfile.match(c));
        PerfProfile.apply(c, PerfProfile.QUALITY);
        assertEquals(PerfProfile.QUALITY, PerfProfile.match(c));
        c.renderDistance = 3;
        assertEquals(PerfProfile.CUSTOM, PerfProfile.match(c));
        assertEquals(50, PerfProfile.xrLevel(c));
        PerfProfile.apply(c, PerfProfile.BATTERY);
        assertEquals(25, PerfProfile.xrLevel(c));
    }

    @Test
    public void languageFollowsTheLauncherOnlyWhenPicked() {
        LauncherConfig c = new LauncherConfig();
        org.junit.Assert.assertFalse(GameTuning.options(c).containsKey("lang"));
        c.language = "tr";
        org.junit.Assert.assertEquals("tr_tr", GameTuning.options(c).get("lang"));
        c.language = "en";
        org.junit.Assert.assertEquals("en_us", GameTuning.options(c).get("lang"));
    }
}
